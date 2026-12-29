package app.questline

import app.questline.proto.Groups
import app.questline.proto.Hint
import org.junit.Assert.*
import org.junit.Test

class GroupsTest {
    private fun h(from: String, place: String, text: String, time: Long = 1000) = Hint(text.hashCode().toLong(), from, place, text, time)

    @Test fun tellsGroupsApart() {
        assertNull("a named group", Groups.people("Game night"))
        assertEquals(listOf("Mom", "Jake Smith"), Groups.people("To you, Mom & Jake Smith")!!.names)
        assertEquals(listOf("Mom"), Groups.people("To you & Mom")!!.names)
        Groups.people("To you, Mom, Jake & 2 others")!!.let { assertEquals(listOf("Mom", "Jake"), it.names); assertTrue(it.more) }
        assertNull("not a list of people", Groups.people("To youth club"))
    }

    @Test fun oneChatWhoeverWrites() {
        assertEquals(Groups.key(h("Jake", "To you & Mom", "a")), Groups.key(h("Mom", "To you & Jake", "b")))
        assertEquals("g:Game night", Groups.key(h("Jake", "Game night", "a")))
        assertNotEquals(Groups.key(h("Jake", "To you & Mom", "a")), Groups.key(h("Jake", "To you, Mom & Sam", "a")))
    }

    @Test fun findsTheRightNotification() {
        val group = h("Jake", "Game night", "lol"); val alone = h("Jake", "", "yo")
        assertSame(group, Groups.pick(listOf(alone, group), listOf("Jake"), "lol", 3000))
        assertSame(alone, Groups.pick(listOf(alone, group), listOf("Jake"), "yo", 3000))
        assertNull("someone else wrote it", Groups.pick(listOf(group), listOf("Mom"), "lol", 30_000))
        assertNull("too long ago", Groups.pick(listOf(group), listOf("Jake"), "lol", 900_000))
        assertNull("could be either chat", Groups.pick(listOf(group, h("Jake", "Family", "lol", 2000)), listOf("Jake"), "lol", 1500))
    }

    @Test fun nicknamesStillMatch() {
        val g = h("Jakey", "Game night", "see you at eight", 5000)
        assertSame("same words, same moment", g, Groups.pick(listOf(g), listOf("Jake Smith"), "see you at eight", 6000))
        assertNull("too far apart", Groups.pick(listOf(g), listOf("Jake Smith"), "see you at eight", 30_000))
        assertNull("two people said it", Groups.pick(listOf(g, h("Mom", "", "see you at eight", 5500)), listOf("Jake Smith"), "see you at eight", 6000))
    }

    @Test fun matchesCutOffText() {
        val long = "word ".repeat(300).trim()
        assertTrue(Groups.same(long.take(1024), long)); assertTrue(Groups.same("a\nb", "a b")); assertFalse(Groups.same("ok", "okay then"))
        assertTrue(Groups.same(long.take(200) + "\uFFFD", long))
    }

    @Test fun hiddenPreviewsStillMatch() {
        val g = Hint(1, "Jake", "Game night", "iMessage", 100_000, got = 100_500)
        assertTrue(g.hidden); assertFalse(h("Jake", "", "message me back").hidden)
        assertSame("same person, same moment", g, Groups.pick(listOf(g), listOf("Jake"), "where are you", 104_000))
        assertNull("someone else", Groups.pick(listOf(g), listOf("Mom"), "where are you", 104_000))
        assertNull("much later", Groups.pick(listOf(g), listOf("Jake"), "where are you", 200_000))
        assertNull("two chats at once", Groups.pick(listOf(g, Hint(2, "Jake", "", "iMessage", 101_000)), listOf("Jake"), "where are you", 101_000))
        val clear = h("Jake", "", "where are you", 100_000); assertSame("clear words win", clear, Groups.pick(listOf(g, clear), listOf("Jake"), "where are you", 100_000))
    }

    @Test fun clocksThatDisagree() {
        val g = Hint(1, "Jake", "Game night", "yo", 5_000_000, got = 90_000_000)
        assertNotNull("an hour apart, but they arrived together", Groups.pick(listOf(g), listOf("Jake"), "yo", 8_600_000, 90_010_000)); assertNull(Groups.pick(listOf(g), listOf("Jake"), "yo", 8_600_000))
    }

    @Test fun groupFirst() { val g = Hint(1, "Game night", "Jake", "yo", 1000); assertEquals("Game night", Groups.pick(listOf(g), listOf("Jake"), "yo", 1000)!!.place) }

    @Test fun findsGroupsByHowPeopleAnswer() {
        fun t(w: String, m: Int) = Groups.Loose(w, "$w$m", m * 60_000L)
        val b = Groups.burst(listOf(t("mom", 0), t("jake", 1), t("mom", 2), t("sam", 500), t("mom", 900), t("jake", 902), t("mom", 903)))!!
        assertEquals(setOf("mom", "jake"), b.people); assertEquals(6, b.ids.size)
        assertNull("one after the other is not a talk", Groups.burst(listOf(t("mom", 0), t("jake", 1)))); assertNull("hours apart", Groups.burst(listOf(t("mom", 0), t("jake", 60), t("mom", 120))))
    }
}
