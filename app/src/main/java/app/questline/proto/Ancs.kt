package app.questline.proto

/** Apple's notification service over Bluetooth LE: which notifications exist, and what they say. */
object Ancs {
    enum class Kind { Added, Changed, Removed }
    data class Event(val kind: Kind, val uid: Long, val category: Int, val old: Boolean, val silent: Boolean, val canClear: Boolean)
    data class Notice(val uid: Long, val app: String, val title: String, val subtitle: String, val message: String, val date: String = "")

    const val INCOMING_CALL = 1

    fun event(b: ByteArray): Event? {
        if (b.size < 8) return null
        val kind = Kind.entries.getOrNull(b[0].toInt()) ?: return null
        val f = b[1].toInt()
        return Event(kind, le(b, 4, 4), b[2].toInt() and 255, f and 4 != 0, f and 1 != 0, f and 16 != 0)
    }

    fun askNotice(uid: Long) = byteArrayOf(0) + id(uid) + byteArrayOf(0) + sized(1, 128) + sized(2, 128) + sized(3, 1024) + byteArrayOf(5)
    fun askAppName(app: String) = byteArrayOf(1) + app.toByteArray() + byteArrayOf(0, 0)
    fun clear(uid: Long) = byteArrayOf(2) + id(uid) + byteArrayOf(1)

    private fun id(u: Long) = ByteArray(4) { (u shr (8 * it)).toByte() }
    private fun sized(a: Int, n: Int) = byteArrayOf(a.toByte(), n.toByte(), (n shr 8).toByte())
    private fun le(b: ByteArray, at: Int, n: Int): Long { var v = 0L; for (i in n - 1 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 255); return v }

    /** Replies arrive in small pieces. Feeds them in and hands back a result when one is whole. */
    class Assembler {
        private var buf = ByteArray(0)
        fun reset() { buf = ByteArray(0) }

        /** A [Notice], or an app id paired with its name, or null while more is coming. */
        fun feed(piece: ByteArray): Any? {
            buf += piece
            if (buf.isEmpty()) return null
            return (if (buf[0].toInt() == 1) appName() else notice())?.also { reset() }
        }

        private fun notice(): Notice? {
            if (buf.size < 5) return null
            var i = 5; val got = HashMap<Int, String>()
            repeat(5) {
                if (i + 3 > buf.size) return null
                val n = le(buf, i + 1, 2).toInt()
                if (i + 3 + n > buf.size) return null
                got[buf[i].toInt()] = String(buf, i + 3, n, Charsets.UTF_8); i += 3 + n
            }
            return Notice(le(buf, 1, 4), got[0].orEmpty(), got[1].orEmpty(), got[2].orEmpty(), got[3].orEmpty(), got[5].orEmpty())
        }

        private fun appName(): Pair<String, String>? {
            val z = (1 until buf.size).firstOrNull { buf[it].toInt() == 0 } ?: return null
            if (z + 4 > buf.size) return null
            val n = le(buf, z + 2, 2).toInt()
            if (z + 4 + n > buf.size) return null
            return String(buf, 1, z - 1, Charsets.UTF_8) to String(buf, z + 4, n, Charsets.UTF_8)
        }
    }
}
