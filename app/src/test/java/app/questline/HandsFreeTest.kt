package app.questline

import app.questline.proto.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*

/** A pretend iPhone: answers each command the way a phone does. */
class HandsFreeTest {
    private val toHeadset = PipedOutputStream()
    private val headsetIn = PipedInputStream(toHeadset, 8192)
    private val toPhone = PipedOutputStream()
    private val phoneIn = PipedInputStream(toPhone, 8192)
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    private val hf = HandsFree(headsetIn, toPhone, {}, {})

    private fun say(s: String) { toHeadset.write("\r\n$s\r\n".toByteArray()); toHeadset.flush() }

    private fun start() {
        Thread {
            runCatching {
                val r = phoneIn.bufferedReader(); val b = StringBuilder()
                while (true) {
                    val c = r.read(); if (c < 0) break
                    if (c.toChar() != '\r') { b.append(c.toChar()); continue }
                    val cmd = b.toString(); b.clear(); asked += cmd
                    when {
                        cmd.startsWith("AT+BRSF") -> say("+BRSF: 879")
                        cmd == "AT+CIND=?" -> say("+CIND: (\"service\",(0-1)),(\"call\",(0,1)),(\"callsetup\",(0-3)),(\"battchg\",(0-5)),(\"signal\",(0-5)),(\"roam\",(0,1)),(\"callheld\",(0-2))")
                        cmd == "AT+CIND?" -> say("+CIND: 1,0,0,4,3,0,0")
                        cmd == "AT+COPS?" -> say("+COPS: 0,0,\"T-Mobile\"")
                        cmd == "AT+CHLD=?" -> say("+CHLD: (0,1,1x,2,2x,3)")
                        cmd == "AT+COPS=3,0" -> { say("+CME ERROR: 3"); null }
                        cmd == "ATA" -> { say("OK"); say("+CIEV: 2,1"); say("+CIEV: 3,0"); null }
                        cmd == "AT+CHUP" -> { say("OK"); say("+CIEV: 2,0"); null }
                        else -> Unit
                    } ?: continue
                    say("OK")
                }
            }
        }.apply { isDaemon = true }.start()
        Thread { runCatching { hf.run() } }.apply { isDaemon = true }.start()
        until { hf.state.ready && asked.contains("AT+CLCC") }
    }

    private fun until(ms: Long = 4000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { if (System.currentTimeMillis() > end) fail("timed out, state=${hf.state} asked=$asked"); Thread.sleep(5) }
    }

    @Test fun connectsAndReadsPhone() {
        start()
        until { hf.state.carrier == "T-Mobile" }
        assertEquals(4, hf.state.battery); assertEquals(3, hf.state.bars); assertEquals(Phase.Idle, hf.state.phase)
    }

    @Test fun refusedCommandDoesNotBlockTheRest() { start(); assertTrue(asked.contains("AT+VGM=15")) }

    @Test fun ringAnswerHangUp() {
        start()
        say("+CIEV: 3,1"); say("RING"); say("+CLIP: \"+15551234567\",145,,,\"Mom, home\"")
        until { hf.state.phase == Phase.Incoming && hf.state.number == "+15551234567" }
        assertEquals("Mom, home", hf.state.name)
        hf.answer(); until { hf.state.phase == Phase.Active }
        assertEquals("+15551234567", hf.state.number)
        hf.hangUp(); until { hf.state.phase == Phase.Idle }
        assertEquals("", hf.state.number)
    }

    @Test fun callWaiting() {
        start()
        say("+CIEV: 2,1"); say("+CIEV: 3,1"); say("+CCWA: \"5550001\",129")
        until { hf.state.waiting == "5550001" }
        say("+CIEV: 3,0"); until { hf.state.waiting == null }
        assertEquals(Phase.Active, hf.state.phase)
    }

    @Test fun dialKeepsOnlyDialableCharacters() {
        start(); hf.dial("(555) 123-4567;AT+X"); until { asked.any { it.startsWith("ATD") } }
        assertTrue(asked.contains("ATD5551234567;"))
    }
}
