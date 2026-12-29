package app.questline

import app.questline.ui.Look
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class LookTest {
    private fun at(d: String, zone: String = "America/Chicago") = Look.of(LocalDate.parse(d), zone)
    @Test fun `the year at home`() {
        assertEquals(Look.Fall, at("2026-11-30")); assertEquals(Look.Christmas, at("2026-12-01")); assertEquals(Look.Christmas, at("2026-12-28")); assertEquals(Look.Christmas, at("2027-01-06")); assertEquals(Look.Winter, at("2027-01-07")); assertEquals(Look.Winter, at("2027-02-28"))
        assertEquals(Look.Spring, at("2027-03-01")); assertEquals(Look.Summer, at("2027-06-01")); assertEquals(Look.Summer, at("2027-08-31")); assertEquals(Look.Fall, at("2027-09-01"))
    }
    @Test fun `below the equator`() {
        assertEquals(Look.Summer, at("2027-01-20", "Australia/Sydney")); assertEquals(Look.Fall, at("2027-04-10", "Pacific/Auckland")); assertEquals(Look.Winter, at("2027-07-04", "America/Sao_Paulo")); assertEquals(Look.Spring, at("2027-10-01", "Africa/Johannesburg")); assertEquals(Look.Christmas, at("2027-12-25", "Australia/Sydney"))
    }
    @Test fun `a chosen theme stays`() { assertEquals(Look.Fall, Look.pick(Look.Fall.ordinal)); assertEquals(Look.today(), Look.pick(-1)); assertEquals(Look.today(), Look.pick(99)) }
}
