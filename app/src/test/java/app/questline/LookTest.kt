package app.questline

import app.questline.ui.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LookTest {
    private fun at(d: String, zone: String = "America/Chicago") = Look.of(LocalDate.parse(d), zone)
    @Test fun `the year at home`() {
        assertEquals(Look.Fall, at("2026-11-30")); assertEquals(Look.Christmas, at("2026-12-01")); assertEquals(Look.Christmas, at("2026-12-28")); assertEquals(Look.Christmas, at("2027-01-06")); assertEquals(Look.Winter, at("2027-01-07")); assertEquals(Look.Winter, at("2027-02-28"))
        assertEquals(Look.Spring, at("2027-03-01")); assertEquals(Look.Summer, at("2027-06-01")); assertEquals(Look.Summer, at("2027-08-31")); assertEquals(Look.Fall, at("2027-09-01"))
        assertEquals(Look.NewYear, at("2026-12-31")); assertEquals(Look.NewYear, at("2027-01-01")); assertEquals(Look.Christmas, at("2027-01-02")); assertEquals(Look.Valentine, at("2027-02-14")); assertEquals(Look.Winter, at("2027-02-15")); assertEquals(Look.Halloween, at("2027-10-31")); assertEquals(Look.Fall, at("2027-10-17"))
    }
    @Test fun `below the equator`() {
        assertEquals(Look.Summer, at("2027-01-20", "Australia/Sydney")); assertEquals(Look.Fall, at("2027-04-10", "Pacific/Auckland")); assertEquals(Look.Winter, at("2027-07-04", "America/Sao_Paulo")); assertEquals(Look.Spring, at("2027-10-01", "Africa/Johannesburg")); assertEquals(Look.Christmas, at("2027-12-25", "Australia/Sydney"))
    }
    @Test fun `a chosen theme stays`() { assertEquals(Look.Fall, Look.pick(Look.Fall.ordinal)); assertEquals(Look.today(), Look.pick(-1)); assertEquals(Look.today(), Look.pick(99)) }
    @Test fun `plus themes wait`() { assertEquals(Look.Galaxy, Look.pick(Look.Galaxy.ordinal, true)); assertEquals(Look.today(), Look.pick(Look.Galaxy.ordinal, false)); assertEquals(Look.Ocean, Look.pick(Look.Ocean.ordinal, false)) }
    @Test fun `words stay readable`() { fun lum(c: Long): Double { fun f(s: Int): Double { val v = ((c shr s) and 255) / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }; return 0.2126 * f(16) + 0.7152 * f(8) + 0.0722 * f(0) }
        fun ratio(a: Long, b: Long): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }
        val own = Look.inks.indices.flatMap { i -> Look.inks.indices.map { j -> "mix $i $j" to Look.mix(i, j) } }
        (Look.entries.map { it.label to it.skin } + own).forEach { (n, k) -> assertTrue("$n muted ${ratio(k.muted, k.solid)}", ratio(k.muted, k.solid) >= 4.5); assertTrue("$n button ${ratio(k.accent, k.bg)}", ratio(k.accent, k.bg) >= 4.5); assertTrue("$n words", ratio(0xFFF6F8FF, k.raised) >= 4.5); k.sky.forEach { assertTrue("$n sky ${ratio(0xFFF6F8FF, it)}", ratio(0xFFF6F8FF, it) >= 3.0) } } }
}
