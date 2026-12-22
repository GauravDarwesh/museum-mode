package app.anytvart

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * A modern, minimal home screen. The painting fills the screen in 4K (files/home/NN.mp4, made by
 * art/make_home.py, with a dark gradient top and bottom baked in). Over it, in one sans font:
 * a thin clock with the date and weather, Inputs and Settings top right, the apps as one row of
 * words with a sliding underline, and the painting's caption bottom right.
 *
 * Remote: the app row is home base. Up goes to Inputs/Settings, Down to the painting caption (where
 * Left/Right change the painting). Back always returns to the app row.
 */
class GalleryHome : Activity(), SurfaceHolder.Callback {
    private enum class Zone { TOP, APPS, ART }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val white = Color.WHITE
    private val w70 = Color.argb(185, 255, 255, 255)
    private val w45 = Color.argb(120, 255, 255, 255)

    private lateinit var files: File
    private lateinit var root: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var veil: View
    private lateinit var shade: View
    private lateinit var clock: TextView
    private lateinit var dateText: TextView
    private lateinit var weatherText: TextView
    private lateinit var topBox: LinearLayout
    private lateinit var rowTitle: TextView
    private lateinit var row: LinearLayout
    private lateinit var underline: View
    private lateinit var caption: TextView
    private lateinit var nameLabel: TextView
    private var rowTx = 0f
    private lateinit var thin: Typeface
    private lateinit var regular: Typeface
    private var u = 1f
    private var screenW = 1920
    private var rowLeft = 96
    private val lineBase = 200   // the underline view's own width; it is scaled to each word

    private var player: MediaPlayer? = null
    private var surfaceReady = false
    private var painting: String? = null
    private var config = Config()
    private var weather: String? = null

    private class Item(val label: String, val run: () -> Unit)
    private var items: List<Item> = emptyList()
    private var inputsMode = false
    private var zone = Zone.APPS
    private var sel = 0
    private var topSel = 0
    private var appSel = 0
    private var appsSignature = ""

    private val preferred = listOf(
        "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.google.android.youtube.tv", "in.startv.hotstar",
        "com.jio.jioplay.tv", "com.spotify.tv.android", "com.google.android.youtube.tvmusic",
    )
    private val hidden = setOf("app.anytvart", "com.gathin.tvhome")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // no FLAG_KEEP_SCREEN_ON here: the screensaver must still start after 10 idle minutes on home
        files = getExternalFilesDir(null) ?: filesDir
        screenW = resources.displayMetrics.widthPixels
        u = screenW / 1920f
        thin = jost(200)
        regular = jost(400)
        rowLeft = (96 * u).toInt()

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(this)
        surface.holder.addCallback(this)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        // Indian miniatures are bright and busy right to the edges, so the words get a soft shade behind them there
        shade = View(this).apply {
            alpha = 0f
            background = object : android.graphics.drawable.Drawable() {
                private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.DITHER_FLAG)
                override fun draw(c: android.graphics.Canvas) {
                    val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
                    fun band(from: Float, to: Float, strong: Int) {
                        p.shader = android.graphics.LinearGradient(0f, from, 0f, to, intArrayOf(Color.argb(strong, 0, 0, 0), Color.argb(strong * 3 / 4, 0, 0, 0), 0),
                            floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP)
                        c.drawRect(0f, minOf(from, to), w, maxOf(from, to), p)
                    }
                    band(0f, h * 0.36f, 190); band(h, h * 0.70f, 200)
                }
                override fun setAlpha(a: Int) {}
                override fun setColorFilter(f: android.graphics.ColorFilter?) {}
                @Deprecated("needed by Drawable") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
            }
        }
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        veil = View(this).apply { setBackgroundColor(Color.BLACK); alpha = 1f }
        root.addView(veil, FrameLayout.LayoutParams(-1, -1))

        // Clock, with the date and weather stacked beside it.
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        clock = text(thin, 112f, white)
        val dateBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dateText = text(regular, 26f, w70)
        weatherText = text(regular, 26f, w45)
        dateBox.addView(dateText)
        dateBox.addView(weatherText, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (8 * u).toInt() })
        head.addView(clock)
        head.addView(dateBox, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (24 * u).toInt() })
        root.addView(head, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = rowLeft - (4 * u).toInt(); topMargin = (58 * u).toInt() })

        // Inputs and Settings.
        topBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, word) in listOf("Art", "Inputs", "Settings").withIndex()) {
            topBox.addView(text(regular, 24f, w70).apply { text = word },
                LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = (44 * u).toInt() })
        }
        root.addView(topBox, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { rightMargin = rowLeft; topMargin = (92 * u).toInt() })

        // The row of apps (or inputs). The title only shows for inputs.
        rowTitle = text(regular, 18f, w45).apply { letterSpacing = 0.14f; alpha = 0f }
        root.addView(rowTitle, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = rowLeft; topMargin = (904 * u).toInt() })
        row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(row, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = rowLeft; topMargin = (948 * u).toInt() })

        underline = View(this).apply {
            background = GradientDrawable().apply { setColor(white); cornerRadius = 2 * u }
            pivotX = 0f; alpha = 0f
        }
        root.addView(underline, FrameLayout.LayoutParams(lineBase, maxOf(2, (3 * u).toInt())))
        nameLabel = text(regular, 18f, w70).apply { alpha = 0f; letterSpacing = 0.04f }
        root.addView(nameLabel, FrameLayout.LayoutParams(-2, -2))

        caption = text(regular, 18f, w45).apply { gravity = Gravity.END }
        caption.visibility = View.GONE   // no switcher: paintings change by themselves
        root.addView(caption, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { rightMargin = rowLeft; bottomMargin = (52 * u).toInt() })
        setContentView(root)
    }

    private fun jost(weight: Int): Typeface = try {
        Typeface.Builder(assets, "art/fonts/Jost-Variable.ttf").setFontVariationSettings("'wght' $weight").build()
    } catch (e: Exception) { Typeface.SANS_SERIF }

    private fun text(face: Typeface, size: Float, color: Int) = TextView(this).apply {
        typeface = face; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u); includeFontPadding = false
    }

    // Lifecycle

    override fun onResume() {
        super.onResume()
        AirPlayKeeper.wake(this)   // home always starts with the TV; the AirPlay receiver is not allowed to
        config = Config.parse(try { File(files, "config.json").readText() } catch (e: Exception) { null })
        // a fresh painting each time you come back home (unless it changed in the last 2 minutes)
        val prefs = getSharedPreferences("still", Context.MODE_PRIVATE)
        val since = System.currentTimeMillis() - prefs.getLong("at", 0)
        val before = painting
        painting = Curator.pick(this, files, config, "home", if (since >= 2 * 60_000L) 1 else 0)
        val changed = painting != before
        showApps()
        zone = Zone.APPS
        tick.run()
        main.removeCallbacks(rotate)
        main.postDelayed(rotate, if (changed) rotateMs() else (rotateMs() - since).coerceIn(1000L, rotateMs()))
        // a side panel (like TV Settings) only pauses us, so the painting is still playing then
        if (surfaceReady && player == null) play(fade = false)
        else if (changed && player != null) play(fade = true)   // back from a side panel after a while
        else showCaption()
        row.animate().alpha(1f).setDuration(220).start()
        if (inputsMode) rowTitle.animate().alpha(1f).setDuration(220).start()
        row.post { focus(animate = false) }
    }

    // When something opens over home (the assistant, a side panel), the row steps aside; it comes back on resume.
    override fun onPause() {
        for (v in listOf(row, underline, rowTitle, nameLabel)) v.animate().alpha(0f).setDuration(120).start()
        super.onPause()
    }

    // Stop the painting only when something covers the whole screen, not for side panels.
    override fun onStop() {
        main.removeCallbacksAndMessages(null)
        player?.release(); player = null
        veil.alpha = 1f
        super.onStop()
    }

    override fun onDestroy() { io.shutdown(); super.onDestroy() }

    override fun surfaceCreated(holder: SurfaceHolder) { surfaceReady = true; play(fade = false) }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { surfaceReady = false; player?.release(); player = null }

    // The painting

    private fun rotateMs() = 5 * 60_000L
    private val rotate = object : Runnable { override fun run() { step(1); main.postDelayed(this, rotateMs()) } }

    private fun step(d: Int) {
        painting = Curator.pick(this, files, config, "home", d) ?: return
        main.removeCallbacks(rotate); main.postDelayed(rotate, rotateMs())
        play(fade = true)
    }

    private fun play(fade: Boolean) {
        val name = painting
        if (!surfaceReady || name == null) { showCaption(); return }
        val go = Runnable {
            shade.alpha = if (Curator.isIndian(files, name)) 1f else 0f
            try {
                val p = player ?: MediaPlayer().also { player = it }
                p.reset()
                p.setDisplay(surface.holder)
                p.setDataSource(File(File(files, "home"), "$name.mp4").path)
                p.isLooping = true
                p.setVolume(0f, 0f)
                var shown = false
                val reveal = Runnable { if (!shown) { shown = true; veil.animate().alpha(0f).setDuration(700).start() } }
                p.setOnInfoListener { _, what, _ -> if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) main.postDelayed(reveal, 100); false }
                p.setOnPreparedListener { it.start(); main.postDelayed(reveal, 1500) }
                p.prepareAsync()
            } catch (e: Exception) { veil.animate().alpha(0f).setDuration(500).start() }
            showCaption()
        }
        if (fade) veil.animate().alpha(1f).setDuration(250).withEndAction(go).start() else go.run()
    }

    private fun showCaption() {
        val name = painting
        if (name == null) { caption.text = ""; return }
        val meta = try { JSONObject(File(File(files, "home"), "$name.json").readText()) } catch (e: Exception) { JSONObject() }
        val words = listOf(meta.optString("artist"), meta.optString("title")).filter { it.isNotBlank() }.joinToString("  ·  ")
        caption.text = if (zone == Zone.ART) "‹    $words    ›" else words
        caption.setTextColor(if (zone == Zone.ART) white else w45)
    }

    // Clock, date, weather

    private val tick = object : Runnable { override fun run() { refreshTime(); io.execute { Curator.refreshRain(files, config) }; main.postDelayed(this, 15_000L) } }

    private fun zoneId(): ZoneId = try { if (config.timezone.isNotEmpty()) ZoneId.of(config.timezone) else ZoneId.systemDefault() } catch (e: Exception) { ZoneId.systemDefault() }

    private fun refreshTime() {
        val now = LocalTime.now(zoneId())
        val date = LocalDate.now(zoneId())
        val h = if (now.hour % 12 == 0) 12 else now.hour % 12
        clock.text = String.format("%d:%02d", h, now.minute)
        val day = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[date.dayOfWeek.value - 1]
        val mon = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")[date.monthValue - 1]
        dateText.text = "${if (now.hour < 12) "AM" else "PM"}  ·  $day, ${date.dayOfMonth} $mon"
        weatherText.text = weather ?: config.placeName
        if (weather == null) io.execute { val w = fetchWeather(date); if (w != null) main.post { weather = w; weatherText.text = w } }
    }

    private fun fetchWeather(date: LocalDate): String? {
        val lat = config.latitude ?: return null
        val lon = config.longitude ?: return null
        val unit = if (config.units == "fahrenheit") "F" else "C"
        val cache = File(files, "cache").apply { mkdirs() }
        val f = File(cache, "weather-$date-$unit.json")
        return try {
            val text = if (f.isFile) f.readText() else {
                val c = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1" +
                    if (unit == "F") "&temperature_unit=fahrenheit" else "").openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                val t = try { c.inputStream.use { String(it.readBytes()) } } finally { c.disconnect() }
                cache.listFiles { x -> x.name.startsWith("weather-") }?.forEach { it.delete() }
                f.writeText(t); t
            }
            val d = JSONObject(text).getJSONObject("daily")
            val hi = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0))
            val lo = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0))
            val place = config.placeName.takeIf { it.isNotBlank() }?.let { "$it  ·  " } ?: ""
            "$place$hi° / $lo°  ${Wmo.text(d.getJSONArray("weather_code").getInt(0))}"
        } catch (e: Exception) { null }
    }

    // The row

    private fun showApps() {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val seen = HashSet<String>()
        val apps = ArrayList<Pair<String, String>>()
        for (ri in pm.queryIntentActivities(q, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg in hidden || !seen.add(pkg)) continue
            val raw = ri.loadLabel(pm).toString().trim()
            // tidy shouting labels ("BROWSER") into normal words
            val label = if (raw.length > 3 && raw == raw.uppercase()) raw.lowercase().replaceFirstChar { it.uppercase() } else raw
            apps.add(label to pkg)
        }
        val sorted = apps.sortedWith(compareBy({ preferred.indexOf(it.second).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.first.lowercase() }))
        val sig = sorted.joinToString(",") { it.second }
        val wasInputs = inputsMode
        inputsMode = false
        rowTitle.animate().alpha(0f).setDuration(200).start()
        if (!wasInputs && sig == appsSignature && row.childCount > 0) { sel = appSel.coerceIn(0, row.childCount - 1); return }
        appsSignature = sig
        val favs = sorted.filter { it.second in preferred }
        val rest = if (favs.isEmpty()) emptyList() else sorted.filter { it.second !in preferred }
        others = rest.map { (label, pkg) -> Item(label) { open(pkg) } }   // utilities: plain names, no blobby icons
        items = (if (favs.isEmpty()) sorted else favs).map { (label, pkg) -> Item(label) { open(pkg) } } +
            (if (rest.isNotEmpty()) listOf(Item("More") { showMore() }) else emptyList())
        rebuildRow()
        sel = appSel.coerceIn(0, maxOf(0, items.size - 1))
    }

    private var others: List<Item> = emptyList()

    /** Everything that is not a favourite, as one row, the same way Inputs works. Back returns. */
    private fun showMore() {
        appSel = sel
        inputsMode = true
        rowTitle.text = "ALL APPS"
        rowTitle.animate().alpha(1f).setDuration(250).start()
        items = others
        appsSignature = ""
        rebuildRow()
        sel = 0
        zone = Zone.APPS
        row.post { focus() }
    }

    private fun showInputs() {
        val tim = getSystemService(TV_INPUT_SERVICE) as? TvInputManager
        val inputs = try { tim?.tvInputList?.filter { !it.isHidden(this) } ?: emptyList() } catch (e: Exception) { emptyList() }
        inputsMode = true
        rowTitle.text = "INPUTS"
        rowTitle.animate().alpha(1f).setDuration(250).start()
        items = inputs.sortedBy { it.loadLabel(this).toString() }.map { info ->
            val label = (info.loadCustomLabel(this) ?: info.loadLabel(this)).toString()
            Item(label) {
                val uri = if (info.isPassthroughInput) TvContract.buildChannelUriForPassthroughInput(info.id) else TvContract.buildChannelsUriForInput(info.id)
                try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { try { startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) {} }
            }
        }
        if (items.isEmpty()) items = listOf(Item("No inputs found") {})
        appsSignature = ""
        rebuildRow()
        sel = 0
        zone = Zone.APPS
        row.post { focus() }
    }

    private fun rebuildRow() {
        row.removeAllViews()
        row.animate().cancel()
        row.translationX = 0f
        rowTx = 0f
        val markH = (50 * u).toInt()
        var total = 0
        items.forEachIndexed { i, item ->
            val v: View = text(regular, 34f, w45).apply {
                text = item.label; isSingleLine = true; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(paint.measureText(item.label).toInt() + 4, markH)
            }
            val lp = v.layoutParams as LinearLayout.LayoutParams
            if (i > 0) lp.leftMargin = (72 * u).toInt()
            total += lp.width + lp.leftMargin
            row.addView(v)
        }
        (row.layoutParams as FrameLayout.LayoutParams).width = maxOf(1, total)
        row.requestLayout()
    }

    /** Where the row should sit so the selected word is inside the screen margins. */
    private fun rowShift(v: View): Float {
        val margin = 96 * u
        var tx = rowTx
        val absRight = rowLeft + v.right + tx
        val absLeft = rowLeft + v.left + tx
        if (absRight > screenW - margin) tx -= absRight - (screenW - margin)
        if (absLeft < margin) tx += margin - absLeft
        return minOf(0f, tx)
    }

    /** Light up what is selected in the current zone and slide the underline to it. */
    private var quick = false   // a button is being held: follow fast
    private fun focus(animate: Boolean = true) {
        val d = if (!animate) 0L else if (quick) 70L else 220L
        for (i in 0 until row.childCount) {
            val c = row.getChildAt(i); val on = zone == Zone.APPS && i == sel
            if (c is TextView) c.setTextColor(if (on) white else w45)
            else c.animate().alpha(if (on) 1f else 0.42f).scaleX(if (on) 1.08f else 1f).scaleY(if (on) 1.08f else 1f).setDuration(if (animate) 200 else 0).start()
        }
        for (i in 0 until topBox.childCount) (topBox.getChildAt(i) as TextView).setTextColor(
            if (zone != Zone.TOP) w70 else if (i == topSel) white else w45)
        showCaption()

        val target = row.getChildAt(sel)
        var tx = rowTx
        if (target != null && target.width > 0) {
            tx = rowShift(target); rowTx = tx
            row.animate().translationX(tx).setDuration(d).start()
        }
        // the selected app's name, small, under its logo
        if (zone == Zone.APPS && target != null && target !is TextView && target.width > 0) {
            nameLabel.text = items.getOrNull(sel)?.label ?: ""
            nameLabel.animate().translationX(rowLeft + target.left + tx).translationY((row.layoutParams as FrameLayout.LayoutParams).topMargin + target.bottom + 30 * u)
                .alpha(1f).setDuration(d).start()
        } else nameLabel.animate().alpha(0f).setDuration(d).start()
        val x: Float; val y: Float; val w: Float
        when (zone) {
            Zone.APPS -> {
                if (target == null || target.width == 0) { underline.animate().alpha(0f).setDuration(d).start(); return }
                x = rowLeft + target.left + tx
                y = (row.layoutParams as FrameLayout.LayoutParams).topMargin + target.bottom + 14 * u
                w = target.width.toFloat()
            }
            Zone.TOP -> {
                // no underline up here: it just fades where it is; the selected word turns white
                underline.animate().alpha(0f).setDuration(d).start(); return
            }
            Zone.ART -> { underline.animate().alpha(0f).setDuration(d).start(); return }
        }
        underline.animate().translationX(x).translationY(y).scaleX(w / lineBase).alpha(1f).setDuration(d).start()
    }

    private fun open(pkg: String) {
        val pm = packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return
        appSel = sel
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!down) return true
                val d = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                quick = event.repeatCount > 0
                when (zone) {
                    Zone.APPS -> { sel = (sel + d).coerceIn(0, maxOf(0, items.size - 1)); if (!inputsMode) appSel = sel }
                    Zone.TOP -> topSel = (topSel + d).coerceIn(0, 2)
                    Zone.ART -> step(d)
                }
                focus(); return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!down) return true
                zone = when (zone) { Zone.ART -> Zone.APPS; else -> Zone.TOP }
                focus(); return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!down) return true
                zone = Zone.APPS
                focus(); return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (!up) return true
                when (zone) {
                    Zone.APPS -> items.getOrNull(sel)?.run?.invoke()
                    Zone.TOP -> when (topSel) {
                        0 -> ArtNow.start(this)
                        1 -> showInputs()
                        else -> try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                    }
                    Zone.ART -> step(1)
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (!up) return true
                if (inputsMode) { showApps(); zone = Zone.APPS; row.post { focus() } }
                else if (zone != Zone.APPS) { zone = Zone.APPS; focus() }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
