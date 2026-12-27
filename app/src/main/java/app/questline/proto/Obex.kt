package app.questline.proto

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The file-transfer language Bluetooth uses for texts and contacts. Client side only, one request at a time. */
class Obex(input: InputStream, private val out: OutputStream) {
    class Refused(val code: Int, what: String) : IOException("$what: " + when (code) {
        0xC1, 0xC3 -> "the iPhone hasn't allowed it"
        0xC4 -> "not found on the iPhone"
        0xD3 -> "the iPhone isn't ready"
        else -> "the iPhone answered 0x%02X".format(code)
    })

    class Reply(val code: Int, val body: ByteArray, val name: String?)

    private val inp = DataInputStream(input.buffered())
    private var peerMax = 255
    private var id: ByteArray? = null

    fun connect(target: ByteArray, params: ByteArray? = null) {
        val head = byteArrayOf(0x10, 0x00) + short(MAX) + bytes(0x46, target) + (params?.let { bytes(0x4C, it) } ?: ByteArray(0))
        send(0x80, head)
        val (code, data) = read()
        if (code != 0xA0) throw Refused(code, "Connecting")
        if (data.size < 4) throw IOException("short reply")
        peerMax = (((data[2].toInt() and 255) shl 8) or (data[3].toInt() and 255)).coerceIn(255, MAX)
        id = headers(data, 4).firstOrNull { it.first == 0xCB }?.second
    }

    /** Empty name goes to the top folder. */
    fun folder(name: String) {
        send(0x85, byteArrayOf(0x02, 0x00) + conn() + text(0x01, name))
        val (code, _) = read()
        if (code != 0xA0) throw Refused(code, "Opening $name")
    }

    fun get(type: String, name: String?, params: ByteArray): Reply {
        send(0x83, conn() + type(type) + (name?.let { text(0x01, it) } ?: ByteArray(0)) + bytes(0x4C, params))
        val body = java.io.ByteArrayOutputStream(); var got: String? = null
        while (true) {
            val (code, data) = read()
            headers(data, 0).forEach { (h, v) -> if (h == 0x48 || h == 0x49) body.write(v); if (h == 0x01) got = unicode(v) }
            if (code == 0xA0) return Reply(code, body.toByteArray(), got)
            if (code != 0x90) throw Refused(code, "Reading")
            if (body.size() > 32_000_000) throw IOException("reply too long")
            send(0x83, ByteArray(0))
        }
    }

    fun put(type: String, name: String, params: ByteArray, body: ByteArray): Reply {
        var head = conn() + type(type) + text(0x01, name) + bytes(0x4C, params)
        var at = 0
        while (true) {
            val room = peerMax - 3 - head.size - 3
            val n = minOf(room.coerceAtLeast(0), body.size - at)
            val last = at + n == body.size
            send(if (last) 0x82 else 0x02, head + bytes(if (last) 0x49 else 0x48, body.copyOfRange(at, at + n)))
            at += n; head = ByteArray(0)
            val (code, data) = read()
            if (code == 0xA0 && last) return Reply(code, ByteArray(0), headers(data, 0).firstOrNull { it.first == 0x01 }?.let { unicode(it.second) })
            if (code != 0x90 || last) throw Refused(code, "Sending")
        }
    }

    private fun conn() = id?.let { byteArrayOf(0xCB.toByte()) + it } ?: ByteArray(0)
    private fun send(op: Int, payload: ByteArray) { out.write(byteArrayOf(op.toByte()) + short(payload.size + 3) + payload); out.flush() }

    private fun read(): Pair<Int, ByteArray> {
        val code = inp.readUnsignedByte(); val len = inp.readUnsignedShort()
        if (len < 3) throw IOException("bad reply")
        return code to ByteArray(len - 3).also { inp.readFully(it) }
    }

    companion object {
        private const val MAX = 0x4000
        fun short(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
        private fun bytes(id: Int, v: ByteArray) = byteArrayOf(id.toByte()) + short(v.size + 3) + v
        private fun type(s: String) = bytes(0x42, s.toByteArray(Charsets.US_ASCII) + 0)
        private fun text(id: Int, s: String) = bytes(id, if (s.isEmpty()) ByteArray(0) else (s + "\u0000").toByteArray(Charsets.UTF_16BE))
        private fun unicode(b: ByteArray) = String(b, Charsets.UTF_16BE).trimEnd('\u0000')
        fun param(tag: Int, vararg v: Int) = byteArrayOf(tag.toByte(), v.size.toByte()) + ByteArray(v.size) { v[it].toByte() }
        fun uuid(hex: String) = hex.replace("-", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        fun headers(b: ByteArray, from: Int): List<Pair<Int, ByteArray>> {
            val out = ArrayList<Pair<Int, ByteArray>>(); var i = from
            while (i < b.size) {
                val h = b[i].toInt() and 255
                val (start, end) = when (h and 0xC0) {
                    0x80 -> i + 1 to i + 2
                    0xC0 -> i + 1 to i + 5
                    else -> { if (i + 3 > b.size) return out; i + 3 to i + (((b[i + 1].toInt() and 255) shl 8) or (b[i + 2].toInt() and 255)) }
                }
                if (end > b.size || end < start) return out
                out += h to b.copyOfRange(start, end); i = end
            }
            return out
        }
    }
}
