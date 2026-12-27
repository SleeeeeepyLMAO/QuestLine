package app.questline

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.questline.bt.*
import app.questline.call.FaceTime
import app.questline.call.Link
import app.questline.ui.*
import org.lsposed.hiddenapibypass.HiddenApiBypass

class MainActivity : ComponentActivity() {
    private var allowed by mutableStateOf(false)
    private var popups by mutableStateOf(true)
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.takeIf { r.resultCode == RESULT_OK }?.let { Link.share(it) } }
    private var tab by mutableStateOf(Tab.Messages)
    private val need = buildList {
        add(Manifest.permission.BLUETOOTH_CONNECT); add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.RECORD_AUDIO); add(Manifest.permission.BLUETOOTH_ADVERTISE)
        if (Build.VERSION.SDK_INT >= 33) add("android.permission.POST_NOTIFICATIONS")
    }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { check() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        runCatching { HiddenApiBypass.addHiddenApiExemptions("") }.onFailure { Phone.log("System access: ${it.message}") }
        Prefs.load(this); Texts.load(this); Recents.load(this)
        check(); go(intent)
        val demo = if (BuildConfig.BUILD_TYPE == "emulator") intent.getStringExtra("demo") else null
        demo?.let { tab = Demo.tab(it) }
        if (BuildConfig.BUILD_TYPE == "emulator" && intent.hasExtra("pop")) android.os.Handler(mainLooper).postDelayed({ Screen.visible = false; Alerts.test(this); startActivity(PopActivity.intent(this, "Mom", "Dinner is in 20 minutes", "Messages", "5551234567", intent.getStringExtra("pop") == "call")) }, 6000)
        if (BuildConfig.BUILD_TYPE == "emulator" && intent.hasExtra("rehearse")) kotlin.concurrent.thread { Texts.rehearse() }
        if (BuildConfig.BUILD_TYPE == "emulator") intent.getStringExtra("broker")?.let { Link.testBroker = it }
        if (BuildConfig.BUILD_TYPE == "emulator") intent.getStringExtra("fthome")?.let { FaceTime.testHome = it; if (allowed) FaceTime.open(this, "$it/ft.html"); tab = Tab.Calls }
        setContent {
            QuestLineTheme {
                if (!allowed) Permission(onAsk = { ask.launch(need.toTypedArray()) }) {
                    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
                } else {
                    val p by Phone.ui.collectAsStateWithLifecycle(); val t by Texts.ui.collectAsStateWithLifecycle()
                    val f by Notices.ui.collectAsStateWithLifecycle(); val s by Prefs.now.collectAsStateWithLifecycle()
                    val r by Recents.list.collectAsStateWithLifecycle(); val at by Recents.since.collectAsStateWithLifecycle()
                    val l by Link.ui.collectAsStateWithLifecycle()
                    val doors = remember { Doors(window = { if (!Alerts.canWindow(this)) runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } }, share = { capture.launch(getSystemService(android.media.projection.MediaProjectionManager::class.java).createScreenCaptureIntent()) }, popups = { if (Build.VERSION.SDK_INT >= 33 && !asked) { asked = true; ask.launch(arrayOf("android.permission.POST_NOTIFICATIONS")) } else runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } } }) }
                    if (demo != null) { LaunchedEffect(Unit) { Texts.ui.value = Demo.texts(demo, Texts.ui.value) }; Home(Demo.phone(demo, p), t, Demo.feed(demo), if (demo == "empty") emptyList() else Demo.past(), remember { System.currentTimeMillis() - 83_000 }, s, if (demo.startsWith("link")) Demo.link(demo) else l, popups && demo != "blocked", doors, tab) { tab = it } }
                    else Home(p, t, f, r, at, s, l, popups, doors, tab) { tab = it }
                }
            }
        }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); go(i) }
    override fun onResume() { super.onResume(); popups = Alerts.allowed(this); check() }
    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); Screen.visible = f; popups = Alerts.allowed(this) }
    override fun onPause() { Screen.visible = false; super.onPause() }

    private fun go(i: Intent) { i.getStringExtra("facetime")?.takeIf { FaceTime.valid(it) }?.let { if (allowed) FaceTime.open(this, it); tab = Tab.Calls; i.removeExtra("facetime"); return }
        if (i.getBooleanExtra("accept", false)) { i.removeExtra("accept"); tab = Tab.Calls; if (Phone.ui.value.call.phase == app.questline.proto.Phase.Incoming) accept(); return }
        i.getStringExtra("chat")?.let { Texts.open(it); tab = Tab.Messages }; i.getStringExtra("tab")?.let { n -> Tab.entries.firstOrNull { it.name == n }?.let { tab = it } } }

    private var asked = false
    private fun check() {
        popups = Alerts.allowed(this)
        allowed = need.take(2).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (allowed) Phone.start(this)
    }
}
