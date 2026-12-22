package app.anytvart

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * True 4K art. The TV draws apps at 1920x1080 but its video layer at the panel's 3840x2160, so each
 * matted painting is a short looping 4K HEVC clip (files/videos/NN.mp4, made by art/make.py) on a
 * SurfaceView. The date, weather and title are drawn on top in the app layer. NN.json says where the
 * painting sits in 4K pixels, and its title and artist.
 */
class StillView(context: Context, private val root: File, private val home: Boolean = false) : FrameLayout(context), SurfaceHolder.Callback {
    companion object {
        fun available(root: File): Boolean = videos(root).isNotEmpty()
        private fun videos(root: File): List<File> =
            File(root, "videos").listFiles { f -> f.name.endsWith(".mp4") }?.sortedBy { it.name } ?: emptyList()

        /** Back and Home close the art; Left and Right change the painting; volume goes to the TV; the rest do nothing. */
        fun handleKey(e: KeyEvent, view: StillView?, close: () -> Unit, passOn: (KeyEvent) -> Boolean): Boolean {
            return when (e.keyCode) {
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_ESCAPE -> {
                    if (e.action == KeyEvent.ACTION_UP) close(); true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (e.action == KeyEvent.ACTION_DOWN) view?.step(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (e.action == KeyEvent.ACTION_DOWN) view?.step(1); true }
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
                KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP -> passOn(e)
                else -> true
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val prefs = context.getSharedPreferences("still", Context.MODE_PRIVATE)
    private val surface = SurfaceView(context)
    private val left = TextView(context)
    private val right = TextView(context)
    private val nowPlaying = TextView(context)
    // The caption under the painting: the radio's piece, or the song your phone is playing (with its cover).
    private val board = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val cover = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; visibility = GONE; alpha = 0f }
    private var externalPlaying = false
    private var boardBudget = 0f     // width the centre caption may use, cover included
    private var coverSpace = 0f      // the cover's width plus its gap
    private var extKey = ""
    private val externalTick = object : Runnable {
        override fun run() { checkExternal(); main.postDelayed(this, 3_000L) }
    }
    private var italicFace: Typeface = Typeface.SERIF
    private var trackTitle: String? = null
    private val trackTick = object : Runnable {
        override fun run() {
            if (music != null && playingUrl != config.indianMusicUrl) io.execute { fetchTrack() }
            main.postDelayed(this, 45_000L)
        }
    }
    // Evening light, like the original picture: a black cover for dim and an amber one for warmth, over everything.
    private val dimCover = android.view.View(context).apply { setBackgroundColor(Color.BLACK); alpha = 0f }
    private val warmCover = android.view.View(context).apply { setBackgroundColor(Color.rgb(255, 150, 60)); alpha = 0f }
    private var light = 0.0 to 0.0
    // Background music: an internet radio stream (config music_url), quieter as the evening dims, silent at night.
    private var music: MediaPlayer? = null
    private var musicReady = false
    private var musicVol = 0f
    private var musicTarget = 0f
    private var musicError: String? = null
    private val fade = object : Runnable {
        override fun run() {
            val p = music ?: return
            musicVol = if (musicVol < musicTarget) minOf(musicTarget, musicVol + 0.02f) else maxOf(musicTarget, musicVol - 0.02f)
            try { p.setVolume(musicVol, musicVol) } catch (e: Exception) {}
            if (musicVol != musicTarget) main.postDelayed(this, 100)
        }
    }
    private val musicRetry = Runnable { stopMusic(); updateMusic() }
    // Indian paintings play the Indian classical station; if that is down, the usual one carries on.
    private var playingUrl = ""
    private var changing = false
    private var indianFails = 0
    private var indianRestUntil = 0L
    private val musicFollow = Runnable { updateMusic() }
    private val musicChange = Runnable { changing = false; stopMusic(); updateMusic() }
    private val musicSlow = Runnable { if (music != null && !musicReady) { musicError = "music: no answer"; musicFailed() } }
    private fun wantedUrl(): String {
        val n = name
        return if (n != null && config.indianMusicUrl.isNotEmpty() && System.currentTimeMillis() > indianRestUntil && Curator.isIndian(root, n)) config.indianMusicUrl
        else config.musicUrl
    }
    private fun musicFailed() {
        if (playingUrl == config.indianMusicUrl && ++indianFails >= 2) { indianFails = 0; indianRestUntil = System.currentTimeMillis() + 30 * 60_000L; stopMusic(); updateMusic() }
        else retryMusic()
    }
    private var player: MediaPlayer? = null
    private var ready = false
    private var config = Config()
    private var name: String? = null     // the painting on screen
    private var count = 0
    private var showing = ""             // the exhibition, festival or rain it belongs to
    private var weatherText: String? = null
    private var lastError: String? = null

    private val rotate = object : Runnable {
        override fun run() { step(1); main.postDelayed(this, intervalMs()) }
    }
    private val labelTick = object : Runnable {
        override fun run() { refreshLabel(); refreshLight(); io.execute { Curator.refreshRain(root, config) }; main.postDelayed(this, 5 * 60_000L) }
    }

    init {
        setBackgroundColor(if (home) Color.rgb(24, 23, 21) else Color.BLACK)
        surface.holder.addCallback(this)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val serif = font("art/fonts/CormorantGaramond-Medium.ttf")
        val italic = font("art/fonts/CormorantGaramond-MediumItalic.ttf")
        for ((t, f) in listOf(left to serif, right to italic)) {
            t.setTextColor(Color.rgb(205, 199, 186))
            t.typeface = f
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f)
            t.includeFontPadding = false
            addView(t, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        right.gravity = Gravity.END
        italicFace = italic
        nowPlaying.typeface = serif
        nowPlaying.setTextColor(Color.rgb(160, 154, 142))
        nowPlaying.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f)
        nowPlaying.gravity = Gravity.CENTER_HORIZONTAL
        nowPlaying.includeFontPadding = false
        nowPlaying.alpha = 0f
        cover.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) { outline.setRoundRect(0, 0, view.width, view.height, view.width * 0.06f) }
        }
        cover.clipToOutline = true
        board.addView(cover, android.widget.LinearLayout.LayoutParams(64, 64))
        board.addView(nowPlaying, android.widget.LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(board, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(warmCover, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dimCover, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun font(path: String): Typeface =
        try { Typeface.createFromAsset(context.assets, path) } catch (e: Exception) { Typeface.SERIF }

    private fun intervalMs(): Long = (config.rotateMinutes.coerceIn(1, 24 * 60)) * 60_000L

    fun start() {
        config = Config.parse(try { File(root, "config.json").readText() } catch (e: Exception) { null })
        count = videos(root).size
        if (count == 0) return
        val due = System.currentTimeMillis() - prefs.getLong("at", 0) >= intervalMs()
        name = Curator.pick(context, root, config, "videos", if (due) 1 else 0)
        if (ready) play()
        main.postDelayed(rotate, intervalMs())
        main.post(labelTick)
        if (home) main.post(clockTick) else { main.postDelayed(trackTick, 3_000L); main.post(externalTick) }
    }

    // Home mode: a clock in the label, no music, no dimming.
    private val clockTick = object : Runnable {
        override fun run() { refreshLabel(); main.postDelayed(this, 15_000L) }
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        stopMusic()
        player?.release(); player = null
    }

    fun release() { stop(); io.shutdown() }

    fun step(d: Int) {
        if (count == 0) return
        name = Curator.pick(context, root, config, "videos", d)
        main.removeCallbacks(rotate)
        main.postDelayed(rotate, intervalMs())
        play()
    }

    override fun surfaceCreated(holder: SurfaceHolder) { ready = true; if (name != null) play() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { ready = false; player?.release(); player = null }

    private fun play() {
        val n = name
        if (!ready || n == null) return
        val f = File(File(root, "videos"), "$n.mp4")
        showing = if (home) "" else Curator.labelFor(root, config, n)
        try {
            val p = player ?: MediaPlayer().also { player = it }
            p.reset()
            p.setDisplay(surface.holder)
            p.setDataSource(f.path)
            p.isLooping = true
            p.setVolume(0f, 0f)
            p.setOnPreparedListener { it.start() }
            p.setOnErrorListener { _, what, extra -> lastError = "video $what/$extra ${f.name}"; writeStatus(); true }
            p.prepareAsync()
            lastError = null
        } catch (e: Exception) {
            lastError = "video: $e"
        }
        placeLabel(f)
        main.removeCallbacks(musicFollow); main.postDelayed(musicFollow, 2_500L)   // not while someone is flicking through
        writeStatus()
    }

    private fun placeLabel(video: File) {
        val meta = try { JSONObject(File(video.path.removeSuffix(".mp4") + ".json").readText()) } catch (e: Exception) { JSONObject() }
        // 4K pixels in the clip, halved for the 1920x1080 app layer, scaled to whatever this view really is.
        val sx = (width.takeIf { it > 0 } ?: 1920) / 3840f
        val sy = (height.takeIf { it > 0 } ?: 1080) / 2160f
        val y = meta.optInt("y", 150); val h = meta.optInt("h", 1680)
        // a tall painting is too narrow for three captions side by side, so they spread out beyond its edges
        val pw = meta.optInt("w", 3440); val w = if (pw < 2000) 2200 else pw
        val x = meta.optInt("x", 200) - (w - pw) / 2
        val ts = (width.takeIf { it > 0 } ?: 1920) / 1920f
        left.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f * ts)
        right.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f * ts)
        nowPlaying.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f * ts)
        val top = ((y + h) * sy + 26 * ts).toInt()
        (left.layoutParams as LayoutParams).apply { leftMargin = (x * sx).toInt(); topMargin = top; gravity = Gravity.TOP or Gravity.START }
        (right.layoutParams as LayoutParams).apply {
            rightMargin = ((3840 - x - w) * sx).toInt(); topMargin = top + 4; gravity = Gravity.TOP or Gravity.END
        }
        val title = meta.optString("title", ""); val artist = meta.optString("artist", "")
        right.maxWidth = (w * sx * 0.30f).toInt()
        // one line each for title and artist, trimmed with "…" to fit, so a long title never runs off the bottom
        val fit = { t: String -> android.text.TextUtils.ellipsize(t, right.paint, right.maxWidth.toFloat(), android.text.TextUtils.TruncateAt.END).toString() }
        right.text = listOf(title, artist).filter { it.isNotBlank() }.joinToString("\n") { fit(it) }
        right.maxLines = 2
        val cs = (58 * ts).toInt()
        (cover.layoutParams as android.widget.LinearLayout.LayoutParams).apply { width = cs; height = cs; rightMargin = (16 * ts).toInt() }
        // three columns that never touch: date (left), caption (centre, 34%), painting title (right, 30%)
        boardBudget = w * sx * 0.34f
        coverSpace = cs + 16 * ts
        (board.layoutParams as LayoutParams).apply {
            topMargin = top - (4 * ts).toInt(); gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            leftMargin = ((x + w / 2f - 1920) * sx * 2).toInt().coerceAtLeast(0)
            rightMargin = ((1920 - x - w / 2f) * sx * 2).toInt().coerceAtLeast(0)
        }
        nowPlaying.maxWidth = boardBudget.toInt()
        requestLayout()
        refreshLabel()
    }

    private fun zone(): ZoneId = try { if (config.timezone.isNotEmpty()) ZoneId.of(config.timezone) else ZoneId.systemDefault() } catch (e: Exception) { ZoneId.systemDefault() }

    private fun refreshLight() {
        if (home) return
        val now = java.time.ZonedDateTime.now(zone())
        val lat = config.latitude; val lon = config.longitude
        val sun = if (lat != null && lon != null) SunTimes.compute(now.toLocalDate(), lat, lon) else null
        light = AloneLight.at(now.toInstant(), sun)
        dimCover.alpha = light.first.toFloat()
        warmCover.alpha = (light.second * 0.12).toFloat()
        updateMusic()
        writeStatus()
    }

    /** Full volume by day, fading with the dim after sunset, off once fully dim, back after sunrise. */
    private fun updateMusic() {
        if (externalPlaying) { stopMusic(); return }   // your phone is playing: the radio stays quiet
        if (home || changing) return
        val url = wantedUrl()
        val night = (light.first / 0.6).coerceIn(0.0, 1.0)
        val target = (config.musicVolume * (1.0 - night)).toFloat()
        if (url.isEmpty() || target < 0.02f) { stopMusic(); return }
        if (music != null && url != playingUrl) {   // fade one station out, then the other in
            changing = true; musicTarget = 0f
            main.removeCallbacks(fade); main.post(fade)
            main.postDelayed(musicChange, 3_000L)
            return
        }
        musicTarget = if (url == config.indianMusicUrl) (target * config.indianMusicGain).toFloat() else target   // same loudness for both stations
        val p = music
        if (p == null) {
            val m = MediaPlayer()
            music = m; musicReady = false; musicVol = 0f; playingUrl = url
            main.removeCallbacks(musicSlow); main.postDelayed(musicSlow, 30_000L)
            try {
                m.setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                m.setDataSource(url)
                m.setVolume(0f, 0f)
                m.setOnPreparedListener { it.start(); musicReady = true; musicError = null; if (url == config.indianMusicUrl) indianFails = 0; main.post(fade)
                    if (url == config.indianMusicUrl && config.indianMusicName.isNotEmpty()) showTrack(config.indianMusicName)   // this station sends no titles
                    else { main.removeCallbacks(trackTick); main.post(trackTick) }
                    writeStatus() }
                m.setOnErrorListener { _, what, extra -> musicError = "music $what/$extra"; writeStatus(); musicFailed(); true }
                m.setOnCompletionListener { retryMusic() }   // a live stream only ends when it drops
                m.prepareAsync()
            } catch (e: Exception) { musicError = "music: $e"; musicFailed() }
        } else if (musicReady) {
            main.removeCallbacks(fade); main.post(fade)
        }
    }

    private fun retryMusic() { main.removeCallbacks(musicRetry); main.postDelayed(musicRetry, 30_000L) }

    private fun stopMusic() {
        main.removeCallbacks(fade); main.removeCallbacks(musicRetry); main.removeCallbacks(musicSlow); main.removeCallbacks(musicChange); changing = false
        music?.let { try { it.release() } catch (e: Exception) {} }
        music = null; musicReady = false; musicVol = 0f
        trackTitle = null
        if (!externalPlaying) nowPlaying.animate().alpha(0f).setDuration(800).start()
    }

    /** Is another app (AirPlay from your phone, Spotify, YouTube Music...) playing? Then show its song, not the radio's. */
    private fun checkExternal() {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? android.media.session.MediaSessionManager ?: return
        val sessions = try {
            msm.getActiveSessions(android.content.ComponentName(context, MediaListener::class.java))
        } catch (e: SecurityException) { return }   // listener access not granted: radio as before
        val c = sessions.firstOrNull { it.packageName != context.packageName && it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
        if (c != null) {
            val md = c.metadata
            val title = md?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = (md?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
                ?: md?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
            val art = md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
                ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (!externalPlaying) { externalPlaying = true; stopMusic() }
            val key = "$title|$artist|${art?.generationId}"
            if (key != extKey) { extKey = key; showExternal(title, artist, art) }
            else if (nowPlaying.alpha < 0.99f && nowPlaying.animation == null) {
                // self-heal: if a fade was ever cut short, bring the caption back
                nowPlaying.animate().alpha(1f).setDuration(600).start()
                if (cover.visibility == VISIBLE) cover.animate().alpha(1f).setDuration(600).start()
            }
        } else if (externalPlaying) {
            externalPlaying = false; extKey = ""
            cover.animate().alpha(0f).setDuration(600).withEndAction { cover.visibility = GONE }.start()
            nowPlaying.animate().alpha(0f).setDuration(600).start()
            main.postDelayed({ if (!externalPlaying) updateMusic() }, 4_000L)   // radio back after a short pause
        }
        writeStatus()
    }

    private fun showExternal(title: String, artist: String, art: android.graphics.Bitmap?) {
        val budget = if (boardBudget > 0f) boardBudget else width * 0.3f
        val avail = (budget - if (art != null) coverSpace else 0f).coerceAtLeast(160f)
        val capPaint = android.text.TextPaint(nowPlaying.paint).apply { textSize = nowPlaying.textSize * 0.72f; textScaleX = 1.08f }
        val tPaint = android.text.TextPaint(nowPlaying.paint).apply { typeface = italicFace }
        val who = android.text.TextUtils.ellipsize(artist.ifBlank { "Now playing" }.uppercase(), capPaint, avail - capPaint.measureText("\u266A  "),
            android.text.TextUtils.TruncateAt.END).toString()
        val what = android.text.TextUtils.ellipsize(title, tPaint, avail, android.text.TextUtils.TruncateAt.END).toString()
        val sb = android.text.SpannableStringBuilder()
        sb.append("\u266A  ").append(who)
        sb.setSpan(android.text.style.RelativeSizeSpan(0.72f), 0, sb.length, 0)
        sb.setSpan(android.text.style.ScaleXSpan(1.08f), 0, sb.length, 0)
        if (what.isNotBlank()) {
            val start = sb.length + 1
            sb.append("\n").append(what)
            if (android.os.Build.VERSION.SDK_INT >= 28) sb.setSpan(android.text.style.TypefaceSpan(italicFace), start, sb.length, 0)
            else sb.setSpan(android.text.style.StyleSpan(Typeface.ITALIC), start, sb.length, 0)
        }
        // set everything first, then fade in from nothing (no end-action that a busy start-up could skip)
        nowPlaying.animate().cancel(); cover.animate().cancel()
        nowPlaying.maxWidth = avail.toInt()
        nowPlaying.text = sb
        nowPlaying.maxLines = 2
        nowPlaying.setLineSpacing(6f, 1f)
        nowPlaying.gravity = if (art != null) Gravity.START else Gravity.CENTER_HORIZONTAL
        nowPlaying.alpha = 0f
        if (art != null) { cover.setImageBitmap(art); cover.visibility = VISIBLE; cover.alpha = 0f; cover.animate().alpha(1f).setDuration(900).start() }
        else { cover.visibility = GONE }
        nowPlaying.animate().alpha(1f).setDuration(900).start()
    }

    /** Reads the station's "StreamTitle" (ICY metadata): skip one audio block, read the metadata after it. */
    private fun fetchTrack() {
        var url = config.musicUrl.takeIf { it.isNotEmpty() } ?: return
        try {
            // Follow redirects by hand: radio streams often redirect https to http, which Android will not follow.
            var c: HttpURLConnection
            var hops = 0
            while (true) {
                c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.setRequestProperty("Icy-MetaData", "1")
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                val loc = if (c.responseCode in 300..399) c.getHeaderField("Location") else null
                if (loc == null || ++hops > 4) break
                c.disconnect()
                url = URL(URL(url), loc).toString()
            }
            try {
                val metaint = c.getHeaderField("icy-metaint")?.toIntOrNull() ?: return
                val inp = java.io.DataInputStream(c.inputStream.buffered())
                inp.skipBytes(metaint)
                val len = inp.read() * 16
                if (len <= 0) return
                val buf = ByteArray(len); inp.readFully(buf)
                val meta = String(buf, Charsets.UTF_8)
                val t = Regex("StreamTitle='(.*?)';").find(meta)?.groupValues?.get(1)?.trim() ?: return
                if (t.isNotEmpty() && t != trackTitle) main.post { if (playingUrl == config.musicUrl) showTrack(t) }
            } finally { c.disconnect() }
        } catch (e: Exception) { /* the caption is a nicety */ }
    }

    private fun english(piece: String): String {
        var p = " $piece "
        val words = listOf(
            " aus dem " to " from the ", " aus der " to " from the ", " aus den " to " from the ", " aus " to " from ", " zwei " to " two ", " drei " to " three ", " vier " to " four ", "Romanzen" to "Romances",
            "Violinkonzert" to "Violin Concerto", "Klavierkonzert" to "Piano Concerto", "Cellokonzert" to "Cello Concerto",
            "Flötenkonzert" to "Flute Concerto", "Oboenkonzert" to "Oboe Concerto", "Hornkonzert" to "Horn Concerto",
            "Trompetenkonzert" to "Trumpet Concerto", "Klarinettenkonzert" to "Clarinet Concerto", "Konzert" to "Concerto",
            "Sinfonie" to "Symphony", "Klaviersonate" to "Piano Sonata", "Violinsonate" to "Violin Sonata", "Sonate" to "Sonata",
            "Streichquartett" to "String Quartet", "Klaviertrio" to "Piano Trio", "Ouvertüre" to "Overture", "Suite" to "Suite",
            "Satz" to "movement", " für " to " for ", " und " to " and ", " Nr. " to " No. ",
            " zur Oper " to " to the opera ", " zum " to " to the ", " zur " to " to the ", " Oper " to " opera ",
            "Arie" to "Aria", "Messe" to "Mass", "Variationen" to "Variations", "Tänze" to "Dances", "Tanz" to "Dance",
            "Klavierstück" to "Piano Piece", "Klavier" to "piano", "Orgel" to "organ", "Orchester" to "orchestra",
            "Streicher" to "strings", "Bearbeitung" to "arrangement", "Ballett" to "Ballet", "Lieder" to "Songs", "Lied" to "Song",
            "Konzertstück" to "Concert Piece", "Romanze" to "Romance", "Fantasie" to "Fantasia", "Ständchen" to "Serenade",
            " op. " to " Op. ",
        )
        for ((a, b) in words) p = p.replace(a, b)
        p = p.replace(Regex("\\bNr\\.\\s*"), "No. ")   // "Nr.6" and "Nr. 6" both become "No. 6"
        // Keys: "A-Dur" is A major, "c-Moll" C minor; German H is B, B is B-flat, -es/-is are flat/sharp.
        val names = mapOf("h" to "B", "b" to "B-flat", "es" to "E-flat", "as" to "A-flat", "des" to "D-flat", "ges" to "G-flat",
            "fis" to "F-sharp", "cis" to "C-sharp", "gis" to "G-sharp", "dis" to "D-sharp", "ais" to "A-sharp")
        p = p.replace(Regex(" (?:in )?([A-Ha-h](?:es|is|s)?)[- ](Dur|Moll|dur|moll)\\b")) { m ->
            val n = m.groupValues[1].lowercase()
            " in " + (names[n] ?: n.uppercase()) + if (m.groupValues[2].lowercase() == "dur") " major" else " minor"
        }
        p = p.replace(Regex("\"([^\"]*)\"")) { "\u201C" + it.groupValues[1] + "\u201D" }
        return p.trim().replace(Regex("\\s+"), " ")
    }

    /** Drops catalogue numbers and bracketed notes: "Symphony No. 5 in C minor, op. 67 (excerpt)" -> "Symphony No. 5 in C minor". */
    private fun shorten(piece: String): String {
        var p = piece.replace(Regex("\\s*[\\(\\[][^)\\]]*[)\\]]"), "")
        p = p.replace(Regex("[,;]?\\s*\\b(op\\.|Op\\.|opus|BWV|KV|K\\.|Hob\\.|RV|D\\.|HWV|WoO|S\\.|L\\.|TWV|FWV|Sz\\.?)\\s*[IVX\\d].*$"), "")
        return p.trim().trimEnd(',', ';', ':', '-').trim()
    }

    private fun showTrack(raw: String) {
        trackTitle = raw
        val parts = raw.split(" - ", limit = 2)
        // Two lines at most, each fitted to the caption's width: composer, then the piece (shortened).
        val avail = (if (nowPlaying.maxWidth in 1 until Int.MAX_VALUE) nowPlaying.maxWidth else (width * 0.3f).toInt()).toFloat().coerceAtLeast(200f)
        val capPaint = android.text.TextPaint(nowPlaying.paint).apply { textSize = nowPlaying.textSize * 0.72f; textScaleX = 1.08f }
        val piecePaint = android.text.TextPaint(nowPlaying.paint).apply { typeface = italicFace }
        val composer = android.text.TextUtils.ellipsize(parts[0].trim().uppercase(), capPaint, avail - capPaint.measureText("\u266A  "),
            android.text.TextUtils.TruncateAt.END).toString()
        val piece = parts.getOrNull(1)?.let { shorten(english(it.trim())) }?.let {
            android.text.TextUtils.ellipsize(it, piecePaint, avail, android.text.TextUtils.TruncateAt.END).toString()
        }
        val sb = android.text.SpannableStringBuilder()
        sb.append("\u266A  ").append(composer)
        sb.setSpan(android.text.style.RelativeSizeSpan(0.72f), 0, sb.length, 0)
        sb.setSpan(android.text.style.ScaleXSpan(1.08f), 0, sb.length, 0)
        if (piece != null) {
            val start = sb.length + 1
            sb.append("\n").append(piece)
            if (android.os.Build.VERSION.SDK_INT >= 28) sb.setSpan(android.text.style.TypefaceSpan(italicFace), start, sb.length, 0)
            else sb.setSpan(android.text.style.StyleSpan(Typeface.ITALIC), start, sb.length, 0)
        }
        if (externalPlaying) return
        nowPlaying.animate().alpha(0f).setDuration(600).withEndAction {
            cover.visibility = GONE; nowPlaying.gravity = Gravity.CENTER_HORIZONTAL
            if (boardBudget > 0f) nowPlaying.maxWidth = boardBudget.toInt()
            nowPlaying.text = sb
            nowPlaying.maxLines = 2
            nowPlaying.setLineSpacing(6f, 1f)
            nowPlaying.animate().alpha(1f).setDuration(1200).start()
        }.start()
        writeStatus()
    }

    private fun refreshLabel() {
        val date = LocalDate.now(zone())
        left.text = labelText(date)
        if (weatherText == null) io.execute {
            val w = weather(date)
            if (w != null) main.post { weatherText = w; left.text = labelText(date) }
        }
    }

    private fun labelText(date: LocalDate): CharSequence {
        val day = DateText.format(date, config.dateOrder)
        if (!home) {
            val t = android.text.SpannableStringBuilder(day)
            weatherText?.let { t.append("\n").append(it) }
            if (showing.isNotEmpty()) {
                val a = t.length + 1
                t.append("\n").append(showing)
                t.setSpan(android.text.style.ForegroundColorSpan(Color.rgb(160, 154, 142)), a, t.length, 0)
                t.setSpan(android.text.style.RelativeSizeSpan(0.8f), a, t.length, 0)
                if (android.os.Build.VERSION.SDK_INT >= 28) t.setSpan(android.text.style.TypefaceSpan(italicFace), a, t.length, 0)
            }
            return t
        }
        val now = java.time.LocalTime.now(zone())
        val h = if (now.hour % 12 == 0) 12 else now.hour % 12
        val sb = android.text.SpannableStringBuilder()
        sb.append(String.format("%d:%02d", h, now.minute))
        sb.setSpan(android.text.style.RelativeSizeSpan(2.1f), 0, sb.length, 0)
        val ampm = sb.length
        sb.append(if (now.hour < 12) " am" else " pm")
        sb.setSpan(android.text.style.RelativeSizeSpan(0.9f), ampm, sb.length, 0)
        sb.append("\n").append(day)
        weatherText?.let { sb.append("   \u00B7   ").append(it) }
        return sb
    }

    private fun weather(date: LocalDate): String? {
        val lat = config.latitude ?: return null
        val lon = config.longitude ?: return null
        val unit = if (config.units == "fahrenheit") "F" else "C"
        val cache = File(root, "cache").apply { mkdirs() }
        val f = File(cache, "weather-$date-$unit.json")
        val text = try {
            if (f.isFile) f.readText() else {
                val u = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1" +
                    if (unit == "F") "&temperature_unit=fahrenheit" else ""
                val c = URL(u).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                val t = try {
                    if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
                    c.inputStream.use { String(it.readBytes()) }
                } finally { c.disconnect() }
                cache.listFiles { x -> x.name.startsWith("weather-") }?.forEach { it.delete() }
                f.writeText(t); t
            }
        } catch (e: Exception) { lastError = "weather: $e"; writeStatus(); return null }
        return try {
            val d = JSONObject(text).getJSONObject("daily")
            val hi = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0))
            val lo = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0))
            val place = config.placeName.takeIf { it.isNotBlank() }?.let { "$it  ·  " } ?: ""
            "$place${Wmo.text(d.getJSONArray("weather_code").getInt(0))}, $hi° / $lo°"
        } catch (e: Exception) { null }
    }

    private fun writeStatus() {
        try {
            File(root, "status.json").writeText(JSONObject()
                .put("mode", "still4k").put("video", name ?: JSONObject.NULL)
                .put("showing", showing).put("count", count).put("weather", weatherText ?: JSONObject.NULL).put("dim", light.first).put("music", if (musicReady) musicVol.toDouble() else JSONObject.NULL).put("station", playingUrl).put("music_error", musicError ?: JSONObject.NULL).put("track", trackTitle ?: JSONObject.NULL).put("external", if (externalPlaying) extKey else JSONObject.NULL)
                .put("last_error", lastError ?: JSONObject.NULL).toString())
        } catch (e: Exception) {}
    }
}
