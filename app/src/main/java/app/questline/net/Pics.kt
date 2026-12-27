package app.questline.net

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Request
import java.io.File

/** Profile pictures. Each one has its own address that never changes, so once it's here it can stay. */
object Pics {
    /** Goes up when a picture arrives, so the screen looks again. */
    val version = MutableStateFlow(0)
    private val near = LruCache<String, Bitmap>(80)
    private val busy = HashSet<String>()
    private val tried = HashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(3))
    private var folder: File? = null
    private val shape = Regex("[0-9a-f-]{36}/[0-9a-f-]{36}\\.jpg")

    fun load(c: Context) { if (folder == null) folder = File(c.cacheDir, "faces").apply { mkdirs() } }
    fun ready(path: String?): Bitmap? = path?.let { near.get(it) }

    fun of(path: String?): Bitmap? {
        if (path == null || !shape.matches(path)) return null
        near.get(path)?.let { return it }
        synchronized(busy) { if (path in busy || System.currentTimeMillis() - (tried[path] ?: 0) < 30_000) return null; busy += path; tried[path] = System.currentTimeMillis() }
        scope.launch {
            try {
                val f = File(folder ?: return@launch, path.replace('/', '_'))
                val bytes = if (f.length() > 0) f.readBytes() else Server.http.newCall(Request.Builder().url(Server.now.value.url + "/storage/v1/object/public/faces/" + path).build()).execute().use { r -> if (r.isSuccessful) r.body!!.bytes().also { f.writeBytes(it) } else return@launch }
                val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: run { f.delete(); return@launch }
                near.put(path, b); version.update { it + 1 }; trim()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { synchronized(busy) { busy -= path } }
        }
        return null
    }
    fun keep(path: String, b: Bitmap) { near.put(path, b); version.update { it + 1 } }
    private fun trim() { val all = folder?.listFiles() ?: return; if (all.size > 300) all.sortedBy { it.lastModified() }.take(100).forEach { it.delete() } }
}
