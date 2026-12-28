package app.questline.proto

import kotlin.math.abs

/**
 * What Apple's notification says about a text. The text itself comes with a sender and nothing else,
 * so this is the only place a group chat shows up: [place] is empty for a normal chat, the group's
 * own name for a named group, or "To you & Mom, Jake" for one without a name.
 */
data class Hint(val uid: Long, val from: String, val place: String, val text: String, val time: Long, val old: Boolean = false)

object Groups {
    /** Who is in a group without a name. [more] counts people the iPhone left out ("& 2 others"). */
    data class People(val names: List<String>, val more: Boolean)

    private val TO_YOU = Regex("^To you\\s*(?:,|&|and\\b)\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val OTHERS = Regex("^(?:\\d+|many) (?:others?|more)$", RegexOption.IGNORE_CASE)

    fun people(place: String): People? {
        val rest = TO_YOU.find(place.trim())?.groupValues?.get(1) ?: return null
        val all = rest.split(',', '&').map { it.trim().removePrefix("and ").trim() }.filter { it.isNotEmpty() }
        return People(all.filterNot { OTHERS.matches(it) }, all.any { OTHERS.matches(it) })
    }

    /** The same group gives the same key whoever wrote the text. */
    fun key(h: Hint): String {
        val p = people(h.place) ?: return "g:" + h.place.trim()
        return "p:" + (p.names + h.from).map { it.trim().lowercase() }.distinct().sorted().joinToString("|") + if (p.more) "|+" else ""
    }

    private fun flat(s: String) = s.replace(Regex("\\s+"), " ").trim()

    /** Notifications cut long texts short, so a long enough beginning counts. */
    fun same(notice: String, text: String): Boolean {
        val n = flat(notice).trimEnd('…', '\uFFFD').trim(); val t = flat(text)
        return n == t || (n.length >= 40 && t.startsWith(n))
    }

    /** Notifications can use a nickname the contact list doesn't have. The same words at the same moment are enough, if only one chat fits. */
    private fun byText(hints: List<Hint>, text: String, time: Long): Hint? = if (text.isBlank()) null else
        hints.filter { abs(it.time - time) < 15_000 && same(it.text, text) }.takeIf { l -> l.map { it.place.trim() to it.from }.distinct().size == 1 }?.first()

    /** The notification that belongs to a text, or null if there is none or it could be either of two chats. */
    fun pick(hints: List<Hint>, names: List<String>, text: String, time: Long): Hint? {
        val who = names.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val near = hints.filter { h -> abs(h.time - time) < 180_000 && (who.isEmpty() || h.from.trim().lowercase() in who || numberKey(h.from) in who.map(::numberKey)) &&
            (if (text.isBlank()) abs(h.time - time) < 30_000 else same(h.text, text)) }
        if (near.isEmpty()) return byText(hints, text, time)
        if (near.map { it.place.trim() }.distinct().size <= 1) return near.minByOrNull { abs(it.time - time) }
        val best = near.sortedBy { abs(it.time - time) }
        return best[0].takeIf { abs(best[0].time - time) < 5_000 && best.first { b -> b.place != best[0].place }.let { b -> abs(b.time - time) > 20_000 } }
    }
}
