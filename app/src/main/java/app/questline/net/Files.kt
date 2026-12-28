package app.questline.net

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import app.questline.bt.Phone
import app.questline.social.Media
import app.questline.social.Social
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** Something went wrong, in words you can read. */
class Trouble(words: String) : Exception(words)

/** A file you picked. [show] is what the screen shows while it's on its way. */
class Draft(val kind: String, val from: Uri, val w: Int = 0, val h: Int = 0, val seconds: Int = 0, val show: File? = null)

/** Photos, GIFs, videos and voice messages: made small enough, sent, fetched once and kept. */
@SuppressLint("StaticFieldLeak")
object Files {
    private const val MOST = 24_000_000L
    private lateinit var context: Context
    private val folder by lazy { File(context.cacheDir, "media").apply { mkdirs() } }
    private val work by lazy { File(context.cacheDir, "out").apply { mkdirs() } }
    private val http by lazy { Server.http.newBuilder().writeTimeout(60, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val shape = Regex("[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\\.[a-z0-9]{3,4}")
    fun load(c: Context) { if (!::context.isInitialized) { context = c.applicationContext; CoroutineScope(Dispatchers.IO).launch { runCatching { work.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }; trim() } } } }

    fun here(path: String): File? = File(folder, path.replace('/', '_')).takeIf { shape.matches(path) && it.length() > 0 }

    /** The file on this headset, fetched first if it isn't here yet. */
    suspend fun get(path: String): File? {
        if (!shape.matches(path)) return null
        return locks.getOrPut(path) { Mutex() }.withLock { here(path) ?: runCatching {
            val t = Api.token(); val to = File(folder, path.replace('/', '_')); val part = File(to.path + ".part")
            withContext(Dispatchers.IO) { http.newCall(Request.Builder().url(Server.now.value.url + "/storage/v1/object/authenticated/media/" + path).header("apikey", Server.now.value.key).header("Authorization", "Bearer $t").build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                part.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }; if (part.renameTo(to)) to else null } }
        }.getOrElse { if (it is CancellationException) throw it; null } }
    }

    /** A picture from KLIPY, kept for a while so looking around stays quick. */
    suspend fun web(url: String): File? {
        if (!url.startsWith("https://static.klipy.com/") && !(app.questline.BuildConfig.BUILD_TYPE == "emulator" && url.startsWith("http://10.0.2.2:"))) return null
        val to = File(folder, "web-" + url.hashCode().toUInt().toString(16) + "-" + url.substringAfterLast('/').takeLast(40)); if (to.length() > 0) return to
        return locks.getOrPut(url) { Mutex() }.withLock { if (to.length() > 0) to else try { withContext(Dispatchers.IO) { http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (!r.isSuccessful) return@use null
            val part = File(to.path + ".part"); part.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }; if (part.renameTo(to)) to else null } } } catch (e: CancellationException) { throw e } catch (e: Exception) { null } }
    }

    private suspend fun put(chat: String, f: File, type: String, onPart: (Float) -> Unit = {}): String {
        val me = Social.me?.id ?: throw Refused("signed_out"); val ext = mapOf("image/jpeg" to "jpg", "image/gif" to "gif", "image/webp" to "webp", "video/mp4" to "mp4", "audio/mp4" to "m4a").getValue(type)
        val path = "$chat/$me/${UUID.randomUUID()}.$ext"; val t = Api.token()
        withContext(Dispatchers.IO) { http.newCall(Request.Builder().url(Server.now.value.url + "/storage/v1/object/media/" + path).header("apikey", Server.now.value.key).header("Authorization", "Bearer $t").post(object : RequestBody() {
            override fun contentType() = type.toMediaType()
            override fun contentLength() = f.length()
            override fun writeTo(sink: BufferedSink) { f.source().use { s -> var done = 0L; var told = 0L; while (true) { val n = s.read(sink.buffer, 65_536); if (n < 0) break; sink.emitCompleteSegments(); done += n; if (done - told > f.length() / 40) { told = done; onPart(done / f.length().toFloat()) } } } }
        }).build()).execute().use { r -> if (!r.isSuccessful) { Phone.log("Sending a file: ${r.code} ${r.body?.string()?.take(160)}"); if (r.code == 413) throw Trouble("That file is too big to send."); throw Refused("try_again") } } }
        runCatching { f.copyTo(File(folder, path.replace('/', '_')), overwrite = true) }
        return path
    }

    suspend fun remove(paths: List<String>) { if (paths.isEmpty()) return; runCatching { Api.post("/storage/v1/object/media", buildJsonObject { putJsonArray("prefixes") { paths.forEach { add(it) } } }, Api.token(), "DELETE") } }

    /** Gets a file ready, sends it, and says where it went. */
    suspend fun send(chat: String, d: Draft, onPart: (Float) -> Unit): Media {
        // Everyone has a share of the server. The oldest files make room for new ones.
        runCatching { val old = Api.rpc("old_files").jsonArray.map { it.jsonPrimitive.content }; if (old.isNotEmpty()) remove(old.take(100)) }
        val me = Media(d.kind, "", null, d.w, d.h, d.seconds)
        return when (d.kind) {
            "photo" -> { val (f, w, h) = photo(d.from); me.copy(path = put(chat, f, "image/jpeg", onPart), w = w, h = h).also { f.delete() } }
            "gif" -> { val f = copy(d.from); if (f.length() > 12_000_000) throw Trouble("That GIF is bigger than 12 MB. Pick a smaller one."); val webp = f.inputStream().use { s -> ByteArray(12).also { s.read(it) } }.let { String(it, 8, 4, Charsets.ISO_8859_1) == "WEBP" }
                me.copy(path = put(chat, f, if (webp) "image/webp" else "image/gif", onPart)).also { f.delete() } }
            "voice" -> { val f = copy(d.from); me.copy(path = put(chat, f, "audio/mp4", onPart)).also { f.delete() } }
            else -> { val f = video(d) { onPart(it * 0.5f) }; val (still, wh) = withContext(Dispatchers.IO) { still(Uri.fromFile(f)) to size(Uri.fromFile(f)) }; val (w, h) = wh
                val thumb = still?.let { b -> val j = File(work, "${UUID.randomUUID()}.jpg"); withContext(Dispatchers.IO) { j.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) } }; put(chat, j, "image/jpeg").also { j.delete() } }
                me.copy(path = put(chat, f, "video/mp4") { onPart(0.5f + it * 0.5f) }, thumb = thumb, w = w, h = h).also { f.delete() } }
        }
    }

    private suspend fun copy(u: Uri): File = withContext(Dispatchers.IO) { val f = File(work, UUID.randomUUID().toString()); (runCatching { context.contentResolver.openInputStream(u) }.getOrNull() ?: throw Trouble("That file can't be opened anymore.")).use { i -> f.outputStream().use { i.copyTo(it) } }; f }

    /** Redrawn, so it's small and nothing hidden in the file goes along. */
    private suspend fun photo(u: Uri): Triple<File, Int, Int> = withContext(Dispatchers.IO) {
        val b = try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, u)) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val k = 1920f / max(i.size.width, i.size.height); if (k < 1) d.setTargetSize((i.size.width * k).roundToInt().coerceAtLeast(1), (i.size.height * k).roundToInt().coerceAtLeast(1)) } } catch (e: Exception) { throw Trouble("That picture can't be opened.") }
        val flat = if (b.hasAlpha()) Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { o -> android.graphics.Canvas(o).run { drawColor(0xFF161B24.toInt()); drawBitmap(b, 0f, 0f, null) } } else b
        val f = File(work, "${UUID.randomUUID()}.jpg"); f.outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, 84, it) }; Triple(f, flat.width, flat.height)
    }

    fun size(u: Uri): Pair<Int, Int> = about(u).let { it.first to it.second }
    /** Width, height and length in seconds, the way it's meant to be seen. */
    fun about(u: Uri): Triple<Int, Int, Int> = MediaMetadataRetriever().run { try { setDataSource(context, u); fun n(k: Int) = extractMetadata(k)?.toLongOrNull() ?: 0
        val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(); val s = ((n(MediaMetadataRetriever.METADATA_KEY_DURATION) + 500) / 1000).toInt(); if (n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 == 90L) Triple(h, w, s) else Triple(w, h, s) } catch (e: Exception) { Triple(0, 0, 0) } finally { runCatching { release() } } }
    fun still(u: Uri): Bitmap? = MediaMetadataRetriever().run { try { setDataSource(context, u); getScaledFrameAtTime(400_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720) ?: frameAtTime } catch (e: Exception) { null } finally { runCatching { release() } } }

    /** Headset recordings are huge, so a video is made smaller first. Short ones that already fit go as they are. */
    @androidx.annotation.OptIn(UnstableApi::class)
    private suspend fun video(d: Draft, onPart: (Float) -> Unit): File {
        val raw = withContext(Dispatchers.IO) { context.contentResolver.openAssetFileDescriptor(d.from, "r")?.use { it.length } ?: 0 }; val mp4 = withContext(Dispatchers.IO) { context.contentResolver.getType(d.from) } == "video/mp4"
        if (mp4 && raw in 1..8_000_000) return copy(d.from)
        val (w, h, s) = withContext(Dispatchers.IO) { about(d.from) }
        if (s > 300) throw Trouble("Videos can be 5 minutes at most. Trim it first.")
        val out = File(work, "${UUID.randomUUID()}.mp4"); val rate = (19_000_000L * 8 / max(s, 1)).coerceIn(350_000, 3_500_000).toInt(); val short = if (rate < 900_000) 480 else 720
        val end = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            val t = Transformer.Builder(context).setVideoMimeType("video/avc").setAudioMimeType("audio/mp4a-latm")
                .setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(rate).build()).build())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, r: ExportResult) { end.complete(Unit) }
                    override fun onError(c: Composition, r: ExportResult, e: ExportException) { end.completeExceptionally(e) }
                }).build()
            val item = EditedMediaItem.Builder(MediaItem.fromUri(d.from)).setEffects(Effects(emptyList(), if (minOf(w, h) > short && w > 0) listOf(Presentation.createForHeight(if (w >= h) short else (h * short / w) / 2 * 2)) else emptyList())).build()
            try { t.start(item, out.path); val p = ProgressHolder(); var last = -1; var still = 0
                while (end.isActive) { delay(250); val now = if (t.getProgress(p) == Transformer.PROGRESS_STATE_AVAILABLE) p.progress else last; if (now != last) { last = now; still = 0; onPart(now / 100f) } else if (++still > 240) throw Trouble("Making the video smaller got stuck.") }
                end.await()
            } catch (e: CancellationException) { t.cancel(); throw e } catch (e: Exception) { runCatching { t.cancel() }; out.delete(); Phone.log("Video: ${e.message}"); if (!(mp4 && raw in 1..MOST)) throw if (e is Trouble) e else Trouble("This headset can't make that video smaller. Try a shorter one.") }
        }
        if (out.length() == 0L) return copy(d.from)
        if (out.length() > MOST) { out.delete(); throw Trouble("That video is still too big. Try a shorter one.") }
        return out
    }

    /** Whether a picture file moves. */
    fun moves(u: Uri): Boolean = runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, u)) { d, _, _ -> d.setTargetSize(8, 8) } is AnimatedImageDrawable }.getOrDefault(false)

    /** Puts a file from a chat into this headset's gallery. */
    suspend fun save(m: Media, f: File): Boolean = withContext(Dispatchers.IO) { runCatching {
        val video = m.kind == "video"; val ext = m.path.substringAfterLast('.').ifEmpty { if (video) "mp4" else if (m.kind == "gif") "gif" else "jpg" }; val type = if (video) "video/mp4" else "image/" + if (ext == "jpg") "jpeg" else ext
        val v = android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "QuestLine ${System.currentTimeMillis()}.$ext"); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type); put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/QuestLine" else "Pictures/QuestLine"); put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1) }
        val r = context.contentResolver; val u = r.insert(if (video) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        r.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }; r.update(u, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null); true }.getOrElse { Phone.log("Saving to the gallery: ${it.message}"); false } }

    private fun trim() { val all = folder.listFiles()?.sortedByDescending { it.lastModified() } ?: return; var sum = 0L; all.forEach { sum += it.length(); if (sum > 400_000_000) it.delete() } }
    fun clear() { runCatching { folder.listFiles()?.forEach { it.delete() }; work.listFiles()?.forEach { it.delete() } } }
    fun work(name: String) = File(work, name)
}
