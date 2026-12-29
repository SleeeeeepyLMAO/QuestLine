package app.questline.net

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.view.ViewGroup
import android.webkit.*
import app.questline.bt.Phone
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The square picture a game has in Meta's store. Links to those pictures stop working after a few days, so the
 * current one is read from the store's own search page and kept on the headset. One page per game every two weeks.
 */
@SuppressLint("StaticFieldLeak")
object StoreArt {
    /** Goes up when a picture arrives, so the screen looks again. */
    val version = MutableStateFlow(0)
    private val near = LruCache<String, Bitmap>(40)
    private val busy = HashSet<String>(); private val tried = HashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val one = Mutex()
    private var context: Context? = null
    private val folder get() = context?.let { File(it.filesDir, "games").apply { mkdirs() } }
    private val shape = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
    private const val FRESH = 14L * 86_400_000

    fun load(c: Context) { context = c.applicationContext }

    fun of(pkg: String, name: String): Bitmap? {
        if (pkg.length > 150 || !shape.matches(pkg)) return null
        val have = near.get(pkg); val now = System.currentTimeMillis()
        synchronized(busy) { if (pkg in busy || now - (tried[pkg] ?: 0) < 1_800_000) return have; busy += pkg; tried[pkg] = now }
        scope.launch {
            try {
                val f = File(folder ?: return@launch, pkg); if (near.get(pkg) == null && f.length() > 0) show(pkg, f.readBytes())
                if (f.length() > 0 && now - f.lastModified() < FRESH) return@launch
                val bytes = one.withLock { fetch(pkg, name) }
                if (bytes != null && show(pkg, bytes)) { f.writeBytes(bytes); trim() } else Phone.log("No store picture for $pkg")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Phone.log("Store picture for $pkg: ${e.message}") } finally { synchronized(busy) { busy -= pkg } }
        }
        return have
    }
    private fun show(pkg: String, b: ByteArray): Boolean { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth !in 32..4096 || o.outHeight !in 32..4096) return false
        val pic = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = if (o.outWidth > 1000) 2 else 1 }) ?: return false; near.put(pkg, pic); version.update { it + 1 }; return true }
    private fun trim() { val all = folder?.listFiles() ?: return; if (all.size > 120) all.sortedBy { it.lastModified() }.take(40).forEach { it.delete() } }

    private suspend fun fetch(pkg: String, name: String): ByteArray? {
        // A public list says which number a game has in the store. Without it, the name has to match exactly.
        val about = runCatching { get("https://raw.githubusercontent.com/threethan/MetaMetadata/main/data/oculus_public/$pkg.json", 400_000)?.let { json.parseToJsonElement(String(it)).jsonObject } }.getOrNull()
        val id = (about?.get("id") as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotEmpty() && s.all { it.isDigit() } }.orEmpty(); val title = (about?.get("display_name") as? JsonPrimitive)?.contentOrNull ?: name
        val link = look(id, title.take(80)) ?: return null
        return if (official(link)) get(link, 4_000_000) else null
    }
    /** Only Meta's own picture server counts. */
    fun official(link: String): Boolean { val u = link.toHttpUrlOrNull() ?: return false; return u.isHttps && (u.host.endsWith(".oculuscdn.com") || u.host.endsWith(".fbcdn.net")) }
    private suspend fun get(url: String, most: Int): ByteArray? = withContext(Dispatchers.IO) { Server.http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (!r.isSuccessful) null else r.body!!.byteStream().use { s -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384)
        while (true) { val n = s.read(b); if (n < 0) break; o.write(b, 0, n); if (o.size() > most) return@withContext null }; o.toByteArray() } } }

    /** Opens the store's search page out of sight and reads the picture's address from it. Everything but the page itself is left out. */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun look(id: String, name: String): String? = withContext(Dispatchers.Main) {
        val done = CompletableDeferred<String?>(); val c = context ?: return@withContext null; val v = try { WebView(c) } catch (e: Exception) { Phone.log("No browser for store pictures: ${e.message}"); return@withContext null }
        try {
            v.settings.javaScriptEnabled = true; v.settings.blockNetworkImage = true
            v.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(w: WebView, r: WebResourceRequest): WebResourceResponse? = if (r.isForMainFrame) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                override fun shouldOverrideUrlLoading(w: WebView, r: WebResourceRequest) = !(r.url.scheme == "https" && (r.url.host == "www.meta.com" || r.url.host == "meta.com"))
                override fun onReceivedError(w: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) { Phone.log("Store page: ${e.description}"); done.complete(null) } }
                override fun onReceivedHttpError(w: WebView, r: WebResourceRequest, a: WebResourceResponse) { if (r.isForMainFrame) { Phone.log("Store page: answer ${a.statusCode}"); done.complete(null) } }
                override fun onRenderProcessGone(w: WebView, d: RenderProcessGoneDetail): Boolean { done.complete(null); return true }
            }
            v.loadUrl("https://www.meta.com/experiences/search/?q=" + Uri.encode(name))
            // The page says it's finished at odd moments, so it's asked every second until the picture is there.
            var last = ""
            withTimeoutOrNull(if (app.questline.BuildConfig.BUILD_TYPE == "emulator") 90_000 else 20_000) { while (!done.isCompleted) { delay(1000)
                v.evaluateJavascript("document.title+'\\n'+" + PICK + "(${JsonPrimitive(id)},${JsonPrimitive(name)})") { a -> val o = runCatching { json.parseToJsonElement(a).jsonPrimitive.contentOrNull }.getOrNull().orEmpty(); last = o.substringBefore('\n'); o.substringAfter('\n', "").ifEmpty { null }?.let { done.complete(it) } } } }
            if (!done.isCompleted) { Phone.log("Store page without a picture: ${last.take(80)}"); null } else done.await()
        } finally { v.stopLoading(); (v.parent as? ViewGroup)?.removeView(v); v.destroy() }
    }
    private const val PICK = "(function(id,name){var best=null,same=null;function n(x){return String(x).toLowerCase().replace(/[^\\p{L}\\p{N}]/gu,'')}function walk(o){if(!o||typeof o!=='object')return;var a=o.assets,s=a&&a.cover_square_image;" +
        "if(s&&s.uri&&o.display_name){if(id&&String(o.id)===id&&!best)best=s.uri;if(!same&&n(name)&&n(o.display_name)===n(name))same=s.uri}for(var k in o)walk(o[k])}" +
        "for(var i=0;i<document.scripts.length;i++){var t=document.scripts[i].textContent;if(t.indexOf('cover_square_image')>=0)try{walk(JSON.parse(t))}catch(e){}}return best||same||''})"
}
