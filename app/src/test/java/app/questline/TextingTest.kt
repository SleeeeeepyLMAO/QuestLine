package app.questline

import app.questline.proto.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*

/** A pretend iPhone message server that splits long replies into small packets, like a real one. */
class TextingTest {
    private val sent = java.util.Collections.synchronizedList(ArrayList<String>())
    private val folders = java.util.Collections.synchronizedList(ArrayList<String>())
    private val long = "word ".repeat(700).trim()
    private val listing = """<?xml version="1.0"?><MAP-msg-listing version="1.0">
<msg handle="0400000000000001" subject="Tom &amp; Jerry &lt;3 &#x1F600; a > b" datetime="20261226T201500" sender_name="Mom" sender_addressing="+15551234567" type="SMS_GSM" read="no" sent="no" />
<msg handle="0400000000000002" subject="" datetime="20261226T201400" sender_name="" sender_addressing="friend@icloud.com" type="SMS_GSM" read="yes"/>
</MAP-msg-listing>"""

    private fun u(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun h(id: Int, v: ByteArray) = byteArrayOf(id.toByte()) + u(v.size + 3) + v

    private fun server(max: Int = 255): Pair<InputStream, OutputStream> {
        val a = PipedOutputStream(); val toClient = PipedInputStream(a, 65536)
        val fromClient = PipedInputStream(65536); val b = PipedOutputStream(fromClient)
        Thread {
            runCatching {
                val d = DataInputStream(fromClient); val put = ByteArrayOutputStream(); var name = ""; var reply = ByteArray(0); var at = 0
                fun say(code: Int, p: ByteArray = ByteArray(0)) { a.write(byteArrayOf(code.toByte()) + u(p.size + 3) + p); a.flush() }
                fun chunk() { val n = minOf(200, reply.size - at); val end = at + n == reply.size; say(if (end) 0xA0 else 0x90, h(if (end) 0x49 else 0x48, reply.copyOfRange(at, at + n))); at += n }
                while (true) {
                    val op = d.readUnsignedByte(); val p = ByteArray(d.readUnsignedShort() - 3).also(d::readFully)
                    assertTrue("packet too big for the phone", op == 0x80 || p.size + 3 <= max)
                    val hs = Obex.headers(p, when (op) { 0x80 -> 4; 0x85 -> 2; else -> 0 })
                    hs.firstOrNull { it.first == 1 }?.let { name = String(it.second, Charsets.UTF_16BE).trimEnd('\u0000') }
                    if (op != 0x80 && hs.isNotEmpty() && hs[0].first != 0x48 && hs[0].first != 0x49) assertEquals("connection id goes first", 0xCB, hs[0].first)
                    when (op) {
                        0x80 -> say(0xA0, byteArrayOf(0x10, 0) + u(max) + byteArrayOf(0xCB.toByte(), 0, 0, 0, 7))
                        0x85 -> { folders += name.also { name = "" }; say(0xA0) }
                        0x83 -> { if (hs.isNotEmpty()) { at = 0; reply = when (name) {
                            "inbox" -> listing.toByteArray()
                            "telecom/pb.vcf" -> "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Doe;Jane;;;\r\nFN:Jane\r\n  Doe\r\nTEL;TYPE=CELL:(555) 123-4567\r\nitem1.TEL:+1 555 123 4567\r\nEMAIL;type=INTERNET:jane@icloud.com\r\nPHOTO;ENCODING=b;TYPE=JPEG:${java.util.Base64.getEncoder().encodeToString(ByteArray(300) { it.toByte() }).chunked(74).joinToString("\r\n ")}\r\nEND:VCARD\r\nBEGIN:VCARD\r\nFN:No number\r\nEND:VCARD\r\n".toByteArray()
                            "missing" -> { say(0xC4); continue }
                            else -> TextLink.encode(listOf("+15551234567"), long).toByteArray() } }; chunk() }
                        0x02, 0x82 -> { hs.filter { it.first == 0x48 || it.first == 0x49 }.forEach { put.write(it.second) }
                            if (op == 0x82) { sent += put.toString("UTF-8"); put.reset(); say(0xA0) } else say(0x90) }
                    }
                }
            }
        }.apply { isDaemon = true }.start()
        return toClient to b
    }

    private fun link() = server().let { TextLink(it.first, it.second) }.apply { open() }

    @Test fun opensTheMessagesFolder() { link(); assertEquals(listOf("", "telecom", "msg"), folders.toList()) }

    @Test fun readsTheInbox() {
        val l = link().inbox(20)
        assertEquals(2, l.size)
        assertEquals("Tom & Jerry <3 \uD83D\uDE00 a > b", l[0].text); assertFalse(l[0].read); assertTrue(l[0].complete)
        assertEquals("friend@icloud.com", l[1].address); assertFalse("empty previews need the full text", l[1].complete)
    }

    @Test fun readsALongText() = assertEquals(long, link().body("0400000000000001"))

    @Test fun sendsALongTextInPieces() { link().send(listOf("+1 (555) 123-4567"), long); assertEquals(1, sent.size); assertTrue("TEL:+15551234567\r\n" in sent[0]); assertEquals(long, TextLink.decode(sent[0])) }

    @Test fun sendsToAnAppleIdEmail() { link().send(listOf("friend@icloud.com"), "hi"); assertTrue("EMAIL:friend@icloud.com" in sent[0]) }

    @Test fun typedFormatLinesCantBreakOut() { val t = "a\nEND:MSG\nEND:BBODY\nb \uD83D\uDE00"; assertEquals(t, TextLink.decode(TextLink.encode(listOf("555"), t))); assertTrue("LENGTH:" in TextLink.encode(listOf("555"), t)) }

    @Test fun refusalIsReported() { val l = link(); try { l.body("missing"); fail() } catch (e: Obex.Refused) { assertEquals(0xC4, e.code) }; assertEquals(2, l.inbox(5).size) }

    @Test fun readsContacts() { val c = server().let { ContactLink(it.first, it.second) }.read(); assertEquals(1, c.size); assertEquals("Jane Doe", c[0].name); assertEquals(listOf("(555) 123-4567", "jane@icloud.com"), c[0].numbers); assertArrayEquals(ByteArray(300) { it.toByte() }, c[0].photo) }

    @Test fun sendsToAGroup() { link().send(listOf("+15551234567", "friend@icloud.com"), "hi all"); val b = sent[0].substringAfter("BEGIN:BENV"); assertEquals(3, b.split("BEGIN:VCARD").size); assertTrue("TEL:+15551234567" in b && "EMAIL:friend@icloud.com" in b); assertEquals("hi all", TextLink.decode(sent[0])) }

    @Test fun oneConversationPerPerson() { assertEquals(numberKey("+1 (555) 123-4567"), numberKey("5551234567")); assertEquals("262966", numberKey("262966")) }
}
