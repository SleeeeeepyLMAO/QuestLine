package app.questline

import app.questline.proto.Ancs
import org.junit.Assert.*
import org.junit.Test

class AncsTest {
    private fun attr(id: Int, s: String) = s.toByteArray().let { byteArrayOf(id.toByte(), it.size.toByte(), (it.size shr 8).toByte()) + it }

    @Test fun readsAnEvent() {
        val e = Ancs.event(byteArrayOf(0, 0x14, 4, 1, 0x78, 0x56, 0x34, 0x92.toByte()))!!
        assertEquals(Ancs.Kind.Added, e.kind); assertEquals(0x92345678L, e.uid); assertTrue(e.old); assertTrue(e.canClear); assertFalse(e.silent)
        assertNull(Ancs.event(byteArrayOf(0, 1))); assertNull(Ancs.event(ByteArray(8) { 9 }))
    }

    @Test fun joinsPieces() {
        val whole = byteArrayOf(0, 0x78, 0x56, 0x34, 0x92.toByte()) + attr(0, "com.burbn.instagram") + attr(1, "Jake 😀") + attr(2, "") + attr(3, "sent you a post ".repeat(20)) + attr(5, "20261226T201500")
        val a = Ancs.Assembler(); var out: Any? = null
        whole.toList().chunked(17).forEach { assertNull(out); out = a.feed(it.toByteArray()) }
        val n = out as Ancs.Notice
        assertEquals(0x92345678L, n.uid); assertEquals("com.burbn.instagram", n.app); assertEquals("Jake 😀", n.title); assertEquals(320, n.message.length); assertEquals("20261226T201500", n.date)
        assertEquals("com.x" to "X", a.feed(byteArrayOf(1) + "com.x".toByteArray() + 0 + attr(0, "X")))
    }

    @Test fun asksForTheRightThing() {
        assertArrayEquals(byteArrayOf(0, 4, 3, 2, 1, 0, 1, 128.toByte(), 0, 2, 128.toByte(), 0, 3, 0, 4, 5), Ancs.askNotice(0x01020304))
        assertArrayEquals(byteArrayOf(2, 4, 3, 2, 1, 1), Ancs.clear(0x01020304))
    }
}
