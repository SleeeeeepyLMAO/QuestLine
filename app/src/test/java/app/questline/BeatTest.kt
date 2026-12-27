package app.questline

import app.questline.call.Beat
import org.junit.Assert.*
import org.junit.Test

class BeatTest {
    private fun run(hz: Int): Pair<Int, Int> {
        val b = Beat(); val kept = ArrayList<Int>()
        repeat(hz * 3) { if (b.keep(1 + it * 1_000_000_000L / hz)) kept += it }
        val gaps = kept.filter { it > hz * 2 }.zipWithNext { x, y -> y - x }.distinct()
        assertEquals("even gaps at $hz", 1, gaps.size)
        return hz / gaps[0] to b.kept
    }
    @Test fun keepsAnEvenRhythm() { assertEquals(36, run(72).first); assertEquals(30, run(90).first); assertEquals(30, run(120).first); assertEquals(30, run(60).first); assertEquals(30, run(30).first); assertTrue(run(72).second in 34..38) }
}
