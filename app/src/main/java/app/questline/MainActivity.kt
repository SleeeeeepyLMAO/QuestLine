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
import app.questline.ui.*
import org.lsposed.hiddenapibypass.HiddenApiBypass

class MainActivity : ComponentActivity() {
    private var allowed by mutableStateOf(false)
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
        setContent {
            QuestLineTheme {
                if (!allowed) Permission(onAsk = { ask.launch(need.toTypedArray()) }) {
                    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
                } else {
                    val p by Phone.ui.collectAsStateWithLifecycle(); val t by Texts.ui.collectAsStateWithLifecycle()
                    val f by Notices.ui.collectAsStateWithLifecycle(); val s by Prefs.now.collectAsStateWithLifecycle()
                    val r by Recents.list.collectAsStateWithLifecycle(); val at by Recents.since.collectAsStateWithLifecycle()
                    if (demo != null) { LaunchedEffect(Unit) { Texts.ui.value = Demo.texts(demo, Texts.ui.value) }; Home(Demo.phone(demo, p), t, Demo.feed(demo), if (demo == "empty") emptyList() else Demo.past(), remember { System.currentTimeMillis() - 83_000 }, s, tab) { tab = it } }
                    else Home(p, t, f, r, at, s, tab) { tab = it }
                }
            }
        }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); go(i) }
    override fun onResume() { super.onResume(); Screen.visible = true; check() }
    override fun onPause() { Screen.visible = false; super.onPause() }

    private fun go(i: Intent) { i.getStringExtra("chat")?.let { Texts.open(it); tab = Tab.Messages }; i.getStringExtra("tab")?.let { n -> Tab.entries.firstOrNull { it.name == n }?.let { tab = it } } }

    private fun check() {
        allowed = need.take(2).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (allowed) Phone.start(this)
    }
}
