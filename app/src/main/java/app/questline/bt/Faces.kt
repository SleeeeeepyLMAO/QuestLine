package app.questline.bt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.util.LruCache
import app.questline.proto.Contact
import app.questline.proto.numberKey
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** Contact photos from the iPhone, kept as small files on the headset. */
object Faces {
    /** Goes up when photos change, so screens draw again. */
    val version = MutableStateFlow(0)
    private var dir: File? = null
    private val cache = LruCache<String, Bitmap>(120)

    fun load(c: Context) { dir = File(c.filesDir, "faces").apply { mkdirs() } }
    private fun file(key: String) = dir?.let { File(it, key.replace(Regex("[^a-z0-9@.]"), "_").take(100)) }

    fun keep(list: List<Contact>): Int {
        var n = 0
        list.forEach { c -> c.photo?.let { p ->
            val b = runCatching { small(p) }.getOrNull() ?: return@let
            val bytes = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
            c.numbers.forEach { runCatching { file(numberKey(it))?.writeBytes(bytes) } }; n++
        } }
        cache.evictAll(); version.value++
        return n
    }

    private fun small(p: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(p, 0, p.size, o)
        if (o.outWidth <= 0) return null
        val b = BitmapFactory.decodeByteArray(p, 0, p.size, BitmapFactory.Options().apply { inSampleSize = (minOf(o.outWidth, o.outHeight) / 256).coerceAtLeast(1) }) ?: return null
        val s = minOf(b.width, b.height)
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s), 256, 256, true)
    }

    fun of(address: String): Bitmap? {
        if (address.isEmpty()) return null
        val k = numberKey(address)
        cache.get(k)?.let { return it }
        val f = file(k)?.takeIf { it.exists() } ?: return null
        return BitmapFactory.decodeFile(f.path)?.also { cache.put(k, it) }
    }

    /** Cut to a circle for a pop-up. */
    fun round(address: String): Bitmap? = of(address)?.let { b ->
        Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { Canvas(it).drawCircle(b.width / 2f, b.height / 2f, b.width / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }) }
    }

    fun clear() { dir?.listFiles()?.forEach { it.delete() }; cache.evictAll(); version.value++ }
}
