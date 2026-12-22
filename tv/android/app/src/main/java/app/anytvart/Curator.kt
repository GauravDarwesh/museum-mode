package app.anytvart

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Chooses what hangs on the wall. files/catalogue.json (made by art/collection.py) says which paintings suit
 * the morning, day, evening and night, which belong to each week's exhibition, which suit rain, and when the
 * festivals are. The list alternates paintings for this time of day with the "featured" ones: a festival first,
 * else rain if it is raining now, else this week's exhibition. Home and the screensaver share one place in it.
 */
object Curator {
    class Programme(val key: String, val list: List<String>, val featured: Set<String>, val label: String)

    /** m morning, d day, e evening (golden hour and dusk), n night. */
    fun partOfDay(now: Instant, sun: Pair<Instant, Instant>?, zone: ZoneId): Char {
        val day = now.atZone(zone).toLocalDate().atStartOfDay(zone)
        val rise = (sun?.first ?: day.plusMinutes(390).toInstant()).epochSecond
        val set = (sun?.second ?: day.plusMinutes(1110).toInstant()).epochSecond
        val s = now.epochSecond
        return when {
            s < rise - 45 * 60 -> 'n'
            s < rise + 4 * 3600 -> 'm'
            s < set - 105 * 60 -> 'd'
            s < set + 90 * 60 -> 'e'
            else -> 'n'
        }
    }

    fun isRain(code: Int) = code in 51..67 || code in 80..82 || code in 95..99

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }

    fun build(cat: JSONObject?, available: List<String>, date: LocalDate, part: Char, raining: Boolean, place: String): Programme {
        val times = cat?.optJSONObject("paintings") ?: return Programme("all", available, emptySet(), "")
        val have = available.toSet()
        val fits = { n: String -> part in times.optString(n, "mden") }
        var label = ""
        var featured = emptyList<String>()
        val fests = cat.optJSONArray("festivals")
        if (fests != null) for (i in 0 until fests.length()) {
            val f = fests.getJSONObject(i)
            val d = date.toString()
            if (d >= f.getString("from") && d <= f.getString("to")) {
                featured = strings(f.getJSONArray("art")).filter { it in have }; label = f.getString("name")
                if (featured.isNotEmpty()) break
            }
        }
        if (featured.isEmpty() && raining) {
            featured = strings(cat.optJSONArray("rain")).filter { it in have }
            label = if (place.isBlank()) "Rain outside" else "Rain over $place"
        }
        val shows = cat.optJSONArray("exhibitions")
        if (featured.isEmpty() && shows != null && shows.length() > 0) {
            val week = Math.floorDiv(ChronoUnit.DAYS.between(LocalDate.parse(cat.getString("first_monday")), date), 7L)
            val show = shows.getJSONObject(Math.floorMod(week, shows.length().toLong()).toInt())
            featured = strings(show.getJSONArray("art")).filter { it in have && fits(it) }   // a sunny picture still waits for daytime
            label = "This week: " + show.getString("name")
        }
        val key = "$date|$part|$label"
        val rnd = java.util.Random(key.hashCode().toLong())
        val special = featured.shuffled(rnd)
        val usual = available.filter { fits(it) && it !in special }.shuffled(rnd)
        if (special.isEmpty()) return Programme(key, together(usual.ifEmpty { available }, strings(cat.optJSONArray("indian")).toSet()), emptySet(), "")
        if (usual.isEmpty()) return Programme(key, special, special.toSet(), label)
        val gap = if (special.size < 5) 3 else 1      // a small set comes round less often
        val out = ArrayList<String>()
        var k = 0
        usual.forEachIndexed { i, n -> if (i % gap == 0) out.add(special[k++ % special.size]); out.add(n) }
        while (k < special.size) out.add(special[k++])
        return Programme(key, together(out, strings(cat.optJSONArray("indian")).toSet()), special.toSet(), label)
    }

    /** Indian paintings bring Indian music, so in every dozen they hang one after another: a raga is not cut off each time. */
    private fun together(list: List<String>, indian: Set<String>): List<String> {
        val out = ArrayList<String>()
        for (dozen in list.chunked(12)) for (n in dozen.filter { it in indian } + dozen.filter { it !in indian }) if (out.lastOrNull() != n) out.add(n)
        return out
    }

    // The part that touches the TV

    fun isIndian(files: File, name: String): Boolean = name in strings(catalogue(files)?.optJSONArray("indian"))

    private var catText: JSONObject? = null
    private var catStamp = -1L

    private fun catalogue(files: File): JSONObject? {
        val f = File(files, "catalogue.json")
        if (f.lastModified() != catStamp) {
            catStamp = f.lastModified()
            catText = try { JSONObject(f.readText()) } catch (e: Exception) { null }
        }
        return catText
    }

    private fun zone(c: Config): ZoneId = try { if (c.timezone.isNotEmpty()) ZoneId.of(c.timezone) else ZoneId.systemDefault() } catch (e: Exception) { ZoneId.systemDefault() }

    private fun names(dir: File): List<String> = dir.list { _, n -> n.endsWith(".mp4") && !n.endsWith(".part.mp4") }?.map { it.removeSuffix(".mp4") }?.sorted() ?: emptyList()

    fun programme(files: File, c: Config): Programme {
        val z = zone(c)
        val now = Instant.now()
        val date = now.atZone(z).toLocalDate()
        val sun = if (c.latitude != null && c.longitude != null) SunTimes.compute(date, c.latitude, c.longitude) else null
        // curator-test.json lets me try any day without touching the TV's clock
        val t = try { JSONObject(File(files, "curator-test.json").readText()) } catch (e: Exception) { null }
        return build(catalogue(files), names(File(files, "videos")),
            t?.optString("date")?.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) } ?: date,
            t?.optString("part")?.firstOrNull() ?: partOfDay(now, sun, z),
            t?.takeIf { it.has("rain") }?.getBoolean("rain") ?: raining(files), c.placeName)
    }

    /** The painting to show now, moved on by [d]. [folder] is "videos" or "home"; home has no tall paintings, so those are skipped there. */
    @Synchronized
    fun pick(ctx: Context, files: File, c: Config, folder: String, d: Int): String? {
        val here = names(File(files, folder)).toSet()
        if (here.isEmpty()) return null
        val p = programme(files, c)
        val prefs = ctx.getSharedPreferences("still", Context.MODE_PRIVATE)
        val current = prefs.getString("name", null)
        // Same programme: carry on from where it was. New one (evening came, rain began): start it.
        val same = prefs.getString("programme", "") == p.key
        if (d == 0 && same && current != null && current in here) return current
        var i = if (same) prefs.getInt("pos", 0) + d else 0
        val step = if (d < 0) -1 else 1
        var n = p.list.size
        while (n-- > 0) {
            val name = p.list[i.mod(p.list.size)]
            if (name in here && (name != current || p.list.size == 1)) break
            i += step
        }
        val name = p.list[i.mod(p.list.size)].takeIf { it in here } ?: here.first()
        prefs.edit().putString("programme", p.key).putInt("pos", i.mod(p.list.size)).putString("name", name).putLong("at", System.currentTimeMillis()).apply()
        return name
    }

    /** "This week: Winter", "Diwali", "Rain over Delhi": only for a painting that is part of it. */
    fun labelFor(files: File, c: Config, name: String): String = try { programme(files, c).let { if (name in it.featured) it.label else "" } } catch (e: Exception) { "" }

    private fun raining(files: File): Boolean {
        val f = File(File(files, "cache"), "now.json")
        if (System.currentTimeMillis() - f.lastModified() > 90 * 60_000L) return false
        return try { isRain(JSONObject(f.readText()).getJSONObject("current").getInt("weather_code")) } catch (e: Exception) { false }
    }

    private var asked = 0L

    /** Asks for the weather right now, at most every 20 minutes. Call from a background thread. */
    fun refreshRain(files: File, c: Config) {
        val lat = c.latitude ?: return
        val lon = c.longitude ?: return
        synchronized(this) {
            if (System.currentTimeMillis() - asked < 20 * 60_000L) return
            asked = System.currentTimeMillis()
        }
        try {
            val u = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code").openConnection() as HttpURLConnection
            u.connectTimeout = 10_000; u.readTimeout = 10_000
            val t = try { if (u.responseCode != 200) return; u.inputStream.use { String(it.readBytes()) } } finally { u.disconnect() }
            File(files, "cache").mkdirs()
            File(File(files, "cache"), "now.json").writeText(t)
        } catch (e: Exception) { /* no answer: carry on as if dry */ }
    }
}
