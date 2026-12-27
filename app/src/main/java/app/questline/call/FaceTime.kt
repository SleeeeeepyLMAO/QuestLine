package app.questline.call

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.questline.bt.Phone
import app.questline.bt.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * FaceTime on the web, opened inside QuestLine so it can keep going behind a game. Apple's page does
 * the calling. QuestLine only plays the part of its camera and microphone.
 */
@SuppressLint("StaticFieldLeak", "SetJavaScriptEnabled")
object FaceTime {
    val link = MutableStateFlow<String?>(null)
    private const val HOME = "https://facetime.apple.com"
    /** The emulator build can open a stand-in page, since it has no internet. */
    var testHome: String? = null
    private val home get() = testHome ?: HOME
    private val FIND = Regex("https://facetime\\.apple\\.com/join[^\\s\"<>]+")
    var web: WebView? = null; private set

    fun find(text: String): String? = FIND.find(text)?.value

    /** False if this headset's web engine is too old for it. */
    fun open(c: Context, url: String): Boolean {
        val app = c.applicationContext
        val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) { Phone.log("FaceTime: the web engine is too old"); return false }
        close()
        Link.openLocal(app)
        val v = Always(MutableContextWrapper(app)).also { web = it }
        v.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false
            // Apple's page looks for Chrome by name. This engine is Chrome, it just introduces itself differently.
            userAgentString = userAgentString.replace("; wv", "").replace(Regex("Version/[0-9.]+ "), "")
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        val origins = setOf(home)
        WebViewCompat.addWebMessageListener(v, "questline", origins) { _, message, _, main, reply: JavaScriptReplyProxy ->
            if (main) runCatching { val m = JSONObject(message.data ?: "{}"); Link.fromPage(m.getString("type"), m.getJSONObject("payload")) { t -> v.post { runCatching { reply.postMessage(t) } } } }
        }
        val script = app.assets.open("facetime.js").bufferedReader().use { it.readText() }.replace("'__NAME__'", JSONObject.quote(Prefs.now.value.name.trim()))
        if (early) WebViewCompat.addDocumentStartJavaScript(v, script, origins)
        v.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(r: PermissionRequest) { if (r.origin.host == Uri.parse(home).host && PermissionRequest.RESOURCE_AUDIO_CAPTURE in r.resources) r.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else r.deny() }
        }
        v.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(w: WebView, r: WebResourceRequest) = !(r.url.scheme == "https" && (r.url.host == "apple.com" || r.url.host.orEmpty().endsWith(".apple.com")))
            override fun onPageStarted(w: WebView, url: String, icon: android.graphics.Bitmap?) { if (!early && url.startsWith("$home/")) w.evaluateJavascript(script, null) }
            override fun onRenderProcessGone(w: WebView, d: RenderProcessGoneDetail): Boolean { Phone.log("FaceTime's page stopped"); close(); v.postDelayed({ Link.say("FaceTime's page stopped working. Try joining again.") }, 900); return true }
        }
        Phone.log("Opening FaceTime (${WebViewCompat.getCurrentWebViewPackage(app)?.versionName})")
        v.loadUrl(url); link.value = url
        return true
    }

    fun close() {
        val v = web ?: return; web = null; link.value = null
        (v.parent as? ViewGroup)?.removeView(v); v.stopLoading(); v.loadUrl("about:blank"); v.destroy(); Link.hangUp()
    }

    fun valid(s: String) = find(s.trim())?.let { Uri.parse(it).host == "facetime.apple.com" } == true

    /** FaceTime pauses your video when its page is hidden, and a game hides it. */
    private class Always(c: Context) : WebView(c) { override fun onWindowVisibilityChanged(v: Int) = super.onWindowVisibilityChanged(View.VISIBLE) }
}
