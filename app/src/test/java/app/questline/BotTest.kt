package app.questline

import app.questline.dev.Parrot
import app.questline.dev.resample
import app.questline.social.Keep
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class BotTest {
    private val ten = 480
    private fun tone(at: Int) = ShortArray(ten) { (8000 * sin((at * ten + it) * 0.05)).toInt().toShort() }
    private val quiet = ShortArray(ten)
    private fun Parrot.next() = ShortArray(ten).also { speak(it) }

    @Test fun saysBackWhatYouSaid() {
        val p = Parrot(); repeat(50) { p.hear(quiet) }; repeat(100) { p.hear(tone(it)) }
        assertFalse(p.speaking); repeat(75) { p.hear(quiet) }; assertTrue(p.speaking); assertEquals(1, p.repeats)
        var loud = 0; repeat(400) { if (p.next().any { x -> x > 4000 }) loud++ }
        assertTrue("$loud", loud in 98..102); assertFalse(p.speaking)
    }
    @Test fun ignoresAClick() { val p = Parrot(); repeat(3) { p.hear(tone(it)) }; repeat(200) { p.hear(quiet) }; assertFalse(p.speaking) }
    @Test fun neverAnswersItself() {
        val p = Parrot(); p.say(ShortArray(48_000) { 9000 }); repeat(200) { p.hear(p.next()) }
        assertFalse(p.speaking); assertEquals(0, p.repeats)
    }
    @Test fun longTalkingGetsCut() { val p = Parrot(); repeat(1100) { p.hear(tone(it)) }; assertTrue(p.speaking) }
    @Test fun resampling() { val s = ShortArray(160) { (it * 100).toShort() }; val r = resample(s, 16_000, 48_000); assertEquals(480, r.size); assertEquals(s[80], r[240]); assertEquals(0, resample(ShortArray(0), 16_000, 48_000, 0).size); assertSame(s, resample(s, 48_000, 48_000)) }
    @Test fun windowDoesntFightYou() { assertTrue(Keep.again(100_000, 0)); assertFalse(Keep.again(100_000, 95_000)) }

    @Test fun volumeDownThenUpMutes() {
        val t = app.questline.talk.Turn(); assertFalse(t.moved(8, 7, 1000)); assertFalse(t.moved(8, 7, 1010)); assertTrue(t.moved(7, 8, 1500)); assertFalse(t.moved(7, 8, 1510))
        assertFalse(t.moved(8, 9, 5000)); assertFalse(t.moved(9, 10, 5400)); assertFalse(t.moved(10, 9, 5800))   // just turning it up, then back a bit
        assertFalse(t.moved(9, 8, 9000)); assertFalse(t.moved(8, 7, 9300)); assertFalse(t.moved(7, 8, 9600))   // looking for the right volume
        assertFalse(t.moved(9, 8, 20_000)); assertFalse(t.moved(8, 9, 22_000)); assertFalse(t.moved(5, 5, 30_000)); assertFalse(t.moved(-1, 5, 30_100))
    }
}
