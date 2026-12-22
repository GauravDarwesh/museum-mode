package app.anytvart

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Runs the painting chooser on the real catalogue, for every day of three years. */
class CuratorTest {
    private val cat = JSONObject(generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "art/catalogue.json") }.first { it.isFile }.readText())
    private val all = cat.getJSONObject("paintings").keys().asSequence().toList().sorted()
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun times(n: String) = cat.getJSONObject("paintings").getString(n)
    private fun part(h: Int, m: Int, d: LocalDate = LocalDate.of(2026, 12, 22)) =
        Curator.partOfDay(LocalDateTime.of(d.year, d.month, d.dayOfMonth, h, m).atZone(zone).toInstant(), SunTimes.compute(d, 28.61, 77.21), zone)
    private fun on(d: String, p: Char, rain: Boolean = false) = Curator.build(cat, all, LocalDate.parse(d), p, rain, "Delhi")

    @Test fun timeOfDay() {
        assertEquals("nmdenn", listOf(part(3, 0), part(8, 0), part(13, 0), part(18, 0), part(21, 0), part(23, 59)).joinToString(""))
        for (m in 1..12) { val d = LocalDate.of(2027, m, 15); assertEquals('m', part(9, 0, d)); assertEquals('d', part(14, 0, d)); assertEquals('n', part(22, 0, d)) }
    }

    @Test fun everyDayHasPaintingsThatFit() {
        var d = LocalDate.of(2026, 12, 21)
        while (d < LocalDate.of(2029, 12, 31)) {
            for (p in "mden") for (r in listOf(false, true)) {
                val x = Curator.build(cat, all, d, p, r, "Delhi")
                assertTrue("$d $p", x.list.size >= 20)
                assertTrue(x.list.all { it in all })
                for (n in x.list) if (n !in x.featured) assertTrue("$n at $p", p in times(n))
                for (i in 1 until x.list.size) assertNotEquals("$d $p twice in a row", x.list[i - 1], x.list[i])
            }
            d = d.plusDays(1)
        }
    }

    @Test fun exhibitionsChangeEachMondayAndRespectTheHour() {
        assertEquals("This week: Winter", on("2026-12-22", 'm').label)
        assertEquals("This week: Winter", on("2026-12-27", 'm').label)
        assertEquals("This week: Courts of India", on("2026-12-28", 'm').label)
        assertTrue(on("2026-12-22", 'm').featured.all { 'm' in times(it) })
    }

    @Test fun festivalsThenRain() {
        assertEquals("Diwali", on("2027-10-29", 'n', rain = true).label)
        assertTrue("c146192" in on("2027-10-29", 'n').featured)
        assertEquals("Holi", on("2027-03-23", 'd').label)
        assertEquals("Christmas", on("2026-12-25", 'd').label)
        assertEquals("Rain over Delhi", on("2027-07-10", 'd', rain = true).label)
        assertFalse(on("2027-07-10", 'd').label.startsWith("Rain"))
        assertTrue(Curator.isRain(61) && Curator.isRain(95) && !Curator.isRain(3) && !Curator.isRain(45) && !Curator.isRain(71))
    }

    @Test fun indianPaintingsHangTogether() {
        val indian = cat.getJSONArray("indian").let { a -> (0 until a.length()).map { a.getString(it) } }.toSet()
        assertTrue("rv1" in indian && "c154759" in indian && "01c" !in indian)
        for (d in listOf("2026-12-22", "2026-12-28", "2027-03-23", "2027-08-24")) for (p in "mden") {
            val l = on(d, p).list
            val changes = (1 until l.size).count { (l[it] in indian) != (l[it - 1] in indian) }
            assertTrue("$d $p: $changes music changes in ${l.size}", changes <= 2 * (l.size / 11 + 1))
        }
    }

    @Test fun worksWithNothingSetUp() {
        assertEquals(listOf("a", "b"), Curator.build(null, listOf("a", "b"), LocalDate.now(), 'd', false, "").list)
        assertTrue(Curator.build(cat, listOf("zz"), LocalDate.now(), 'd', false, "").list.isNotEmpty())
    }
}
