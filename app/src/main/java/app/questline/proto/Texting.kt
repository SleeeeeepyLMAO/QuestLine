package app.questline.proto

import java.io.InputStream
import java.io.OutputStream

data class Received(val handle: String, val address: String, val name: String, val text: String, val time: String, val read: Boolean, val complete: Boolean)
class Contact(val name: String, val numbers: List<String>, val photo: ByteArray? = null)

/** Two ways of writing one number should land in one conversation. */
fun numberKey(a: String): String {
    if ('@' in a) return a.trim().lowercase()
    val d = a.filter { it.isDigit() }
    return if (d.length >= 10) d.takeLast(10) else d.ifEmpty { a.trim().lowercase() }
}

/** Reads and sends texts on the phone (Bluetooth MAP). */
class TextLink(input: InputStream, output: OutputStream) {
    private val obex = Obex(input, output)

    fun open() {
        obex.connect(Obex.uuid("bb582b40-420c-11db-b0de-0800200c9a66"))
        obex.folder(""); obex.folder("telecom"); obex.folder("msg")
    }

    fun inbox(max: Int): List<Received> = listing(String(obex.get("x-bt/MAP-msg-listing", "inbox",
        Obex.param(0x01, max shr 8, max and 255) + Obex.param(0x13, 255)).body, Charsets.UTF_8))

    fun body(handle: String): String? = decode(String(obex.get("x-bt/message", handle, Obex.param(0x0A, 0) + Obex.param(0x14, 1)).body, Charsets.UTF_8))

    /** Several addresses reach a group chat, as long as they are exactly the people in it. */
    fun send(to: List<String>, text: String) { obex.put("x-bt/message", "outbox", Obex.param(0x0B, 0) + Obex.param(0x0C, 1) + Obex.param(0x14, 1), encode(to, text).toByteArray()) }

    fun markRead(handle: String) { obex.put("x-bt/messageStatus", handle, Obex.param(0x17, 0) + Obex.param(0x18, 1), byteArrayOf(0x30)) }

    companion object {
        private val MSG = Regex("<msg\\s+((?:[\\w:-]+\\s*=\\s*\"[^\"]*\"\\s*)+)")
        private val ATTR = Regex("([\\w:-]+)\\s*=\\s*\"([^\"]*)\"")

        fun listing(xml: String): List<Received> = MSG.findAll(xml).map { m ->
            val a = ATTR.findAll(m.groupValues[1]).associate { it.groupValues[1] to plain(it.groupValues[2]) }
            val subject = a["subject"].orEmpty()
            Received(a["handle"].orEmpty(), a["sender_addressing"].orEmpty(), a["sender_name"].orEmpty(), subject, a["datetime"].orEmpty(), a["read"] == "yes",
                // iPhones cut previews at 127 bytes without saying so.
                complete = subject.isNotEmpty() && subject.toByteArray().size < 120)
        }.filter { it.handle.isNotEmpty() }.toList()

        private fun plain(s: String) = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").replace(s) {
            when (val e = it.groupValues[1]) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                else -> runCatching { String(Character.toChars(if (e[1] == 'x') e.drop(2).toInt(16) else e.drop(1).toInt())) }.getOrDefault("")
            }
        }

        private fun structural(l: String) = l.trimStart().uppercase().let { it.startsWith("BEGIN:") || it.startsWith("END:") }

        private fun address(to: String): String {
            val clean = to.filter { it != '\r' && it != '\n' }.trim()
            return if ('@' in clean) "EMAIL:$clean" else "TEL:" + (if (clean.startsWith("+")) "+" else "") + clean.filter { it.isDigit() }
        }

        fun encode(to: List<String>, text: String): String {
            // A typed line that looks like part of the format is indented, so it can't end the message early.
            val body = "BEGIN:MSG\r\n" + text.replace("\r\n", "\n").replace('\r', '\n').split('\n').joinToString("\r\n") { if (structural(it)) " $it" else it } + "\r\nEND:MSG\r\n"
            return "BEGIN:BMSG\r\nVERSION:1.0\r\nSTATUS:UNREAD\r\nTYPE:SMS_GSM\r\nFOLDER:telecom/msg/outbox\r\nBEGIN:VCARD\r\nVERSION:2.1\r\nN:\r\nTEL:\r\nEND:VCARD\r\n" +
                "BEGIN:BENV\r\n" + to.joinToString("") { "BEGIN:VCARD\r\nVERSION:2.1\r\nN:\r\n${address(it)}\r\nEND:VCARD\r\n" } +
                "BEGIN:BBODY\r\nCHARSET:UTF-8\r\nLENGTH:${body.toByteArray().size}\r\n${body}END:BBODY\r\nEND:BENV\r\nEND:BMSG\r\n"
        }

        fun decode(b: String): String? {
            val l = b.split('\n').map { it.removeSuffix("\r") }
            val s = l.indexOf("BEGIN:MSG"); val e = l.lastIndexOf("END:MSG")
            return if (s < 0 || e <= s) null else l.subList(s + 1, e).joinToString("\n") { if (it.startsWith(" ") && structural(it)) it.drop(1) else it }
        }
    }
}

/** Reads the phone's contacts (Bluetooth PBAP). */
class ContactLink(input: InputStream, output: OutputStream) {
    private val obex = Obex(input, output)
    fun read(photos: Boolean = false): List<Contact> {
        obex.connect(Obex.uuid("796135f0-f0c5-11d8-0966-0800200c9a66"))
        val r = obex.get("x-bt/phonebook", "telecom/pb.vcf", Obex.param(0x04, 0xFF, 0xFF) + Obex.param(0x06, 0, 0, 0, 0, 0, 0, 1, if (photos) 0x8F else 0x87) + Obex.param(0x07, 1))
        return cards(String(r.body, Charsets.UTF_8))
    }

    companion object {
        fun cards(s: String): List<Contact> {
            val out = ArrayList<Contact>(); var fn = ""; var n = ""; var tel = ArrayList<String>(); var photo: ByteArray? = null
            for (l in s.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").split('\n')) {
                val head = l.substringBefore(':').uppercase(); val v = l.substringAfter(':', "")
                val key = head.substringBefore(';').substringAfterLast('.')
                fun value() = (if ("QUOTED-PRINTABLE" in head) quoted(v) else v).replace("\\,", ",").replace("\\;", ";").replace("\\n", " ").trim()
                when (key) {
                    "BEGIN" -> { fn = ""; n = ""; tel = ArrayList(); photo = null }
                    "FN" -> fn = value()
                    "N" -> n = v.split(';').let { p -> listOf(p.getOrElse(1) { "" }, p.getOrElse(0) { "" }).joinToString(" ").trim() }
                    "TEL" -> if (value().any { it.isDigit() }) tel += value()
                    "EMAIL" -> if ('@' in v) tel += value()
                    "PHOTO" -> if ("ENCODING" in head || "BASE64" in head) photo = runCatching { java.util.Base64.getMimeDecoder().decode(v) }.getOrNull()?.takeIf { it.size > 60 }
                    "END" -> { val name = fn.ifEmpty { n }; if (name.isNotEmpty() && tel.isNotEmpty()) out += Contact(name, tel.distinctBy(::numberKey), photo) }
                }
            }
            return out
        }

        private fun quoted(s: String): String {
            val b = java.io.ByteArrayOutputStream(); var i = 0
            while (i < s.length) {
                val x = if (s[i] == '=' && i + 2 < s.length + 0) s.substring(i + 1, minOf(i + 3, s.length)).toIntOrNull(16) else null
                if (x != null) { b.write(x); i += 3 } else { b.write(s[i].toString().toByteArray()); i++ }
            }
            return b.toString("UTF-8")
        }
    }
}
