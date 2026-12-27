package app.questline

import app.questline.call.FaceTime
import app.questline.call.GameSound
import org.junit.Assert.*
import org.junit.Test
import java.nio.ShortBuffer

class CallTest {
    @Test fun findsFaceTimeLinks() {
        val u = "https://facetime.apple.com/join#v=1&p=AbC-12_x&k=Zz9"
        assertEquals(u, FaceTime.find("hop on\n$u\nbring snacks")); assertNull(FaceTime.find("https://facetime.apple.com.evil.io/join#v=1")); assertNull(FaceTime.find("https://example.com/facetime.apple.com/join#x"))
    }

    @Test fun gameSoundIsMixedUnderTheVoiceWithoutWrapping() {
        val mic = ShortBuffer.wrap(shortArrayOf(100, 30000, -30000, 5)); GameSound.add(mic, shortArrayOf(100, 30000, -30000), 3, 1)
        assertArrayEquals(shortArrayOf(160, 32767, -32768, 5), mic.array())
    }

    @Test fun ringFollowsTheVoice() {
        val quiet = ShortBuffer.wrap(ShortArray(480) { if (it % 2 == 0) 20 else -20 }); val loud = ShortBuffer.wrap(ShortArray(480) { if (it % 2 == 0) 9000 else -9000 })
        assertEquals(0f, app.questline.call.Card.loudness(quiet), 0.01f); assertTrue(app.questline.call.Card.loudness(loud) > 0.9f)
        var v = 0f; repeat(6) { v = app.questline.call.Card.follow(v, 1f) }; assertTrue(v > 0.95f); repeat(30) { v = app.questline.call.Card.follow(v, 0f) }; assertEquals(0f, v, 0f)
    }
}
