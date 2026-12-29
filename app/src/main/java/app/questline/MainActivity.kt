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
import app.questline.home.Place
import app.questline.home.Shell
import app.questline.net.Api
import app.questline.net.Backend
import app.questline.net.Server
import app.questline.social.LineService
import app.questline.social.Social
import app.questline.talk.Room
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** The iPhone part is the only thing that needs Bluetooth, so it asks for it by itself. */
    private var near by mutableStateOf(false)
    private var popups by mutableStateOf(true)
    private var tab by mutableStateOf(Tab.Messages)
    private var place by mutableStateOf(Place.Friends)
    private var chat by mutableStateOf<String?>(null)
    private var phoneOnly by mutableStateOf(false)
    private var asked = false
    private var after: (() -> Unit)? = null
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.takeIf { r.resultCode == RESULT_OK }?.let { if (Room.ui.value.on) Room.share(it) else Link.share(it) } }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { check(); after?.invoke(); after = null }
    private val bluetooth = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private val testing = BuildConfig.BUILD_TYPE == "emulator"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // In a call Android would move the volume buttons to another sound, and friends would stay quiet.
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        runCatching { Bypass.open() }.onFailure { Phone.log("System access: ${it.message}") }
        Prefs.load(this); Texts.load(this); Recents.load(this); Server.load(this); Room.load(this); app.questline.net.StoreArt.load(this); app.questline.net.Pics.load(this); app.questline.net.Files.load(this); app.questline.social.Games.load(this)
        if (testing) intent.getStringExtra("server")?.let { Server.pin(Backend(it, intent.getStringExtra("key").orEmpty(), intent.getStringExtra("meta").orEmpty())) }
        Social.load(this); app.questline.social.Keep.load(this); app.questline.dev.Bots.load(this); app.questline.dev.Trial.leftover(applicationContext); check()
        val demo = if (testing) intent.getStringExtra("demo") else null
        if (testing && intent.hasExtra("texts")) lifecycleScope.launch { kotlinx.coroutines.delay(6000); app.questline.bt.Texts.rehearse() }
        if (testing) intent.getStringExtra("place")?.let { n -> place = Place.valueOf(n) }
        if (testing && intent.hasExtra("mini")) lifecycleScope.launch { kotlinx.coroutines.delay(6000); MiniActivity.open(this@MainActivity) }
        if (testing) intent.getStringExtra("bot")?.let { k -> lifecycleScope.launch { while (Social.me == null) kotlinx.coroutines.delay(500); kotlinx.coroutines.delay(4000); if (k.startsWith("lend:")) app.questline.dev.Bots.lend(k.split(":")[1], k.split(":")[2]) else if (k == "auto") app.questline.dev.Trial.start(this@MainActivity) else if (k == "again") { app.questline.dev.Bots.accept(); kotlinx.coroutines.delay(15_000); repeat(3) { n -> app.questline.dev.Bots.call(); while (Room.ui.value.since == null) kotlinx.coroutines.delay(500); app.questline.bt.Phone.log("Again: call ${n + 1} connected"); app.questline.Do.run(this@MainActivity, "share"); kotlinx.coroutines.delay(12_000); app.questline.bt.Phone.log("Again: sharing ${Room.ui.value.sharing}"); Room.hangUp(); kotlinx.coroutines.delay(9_000) } } else if (k == "group") app.questline.dev.Bots.groupCall() else app.questline.dev.Bots.later(app.questline.dev.Bots.Later.valueOf(k)) } }
        demo?.let { tab = Demo.tab(it); place = Place.Phone; phoneOnly = true }
        if (testing) intent.getStringExtra("as")?.let { n -> lifecycleScope.launch { if (Api.session.value == null) runCatching { Api.enter("signin") { put("username", kotlinx.serialization.json.JsonPrimitive(n)); put("password", kotlinx.serialization.json.JsonPrimitive("correct horse 9")) } }; Social.begin() } }
        if (testing) intent.getStringExtra("room")?.let { k -> lifecycleScope.launch { while (Social.world.value.chats.isEmpty()) kotlinx.coroutines.delay(300)
            val w = Social.world.value; val c = w.chats.first { it.group == (k != "one") }; val n = if (k == "one") 1 else if (k == "share") 3 else 5; val g = c.people.filter { it.id != w.me?.id }.take(n)
            val talk = g.mapIndexed { i, x -> x.id to if (i % 2 == 0) 0.75f else 0f }.toMap(); Room.loud.value = talk
            Room.ui.value = app.questline.talk.RoomState(c.id, app.questline.social.CallCard(id = "demo", chat = c.id), c.title(w.me?.id), since = System.currentTimeMillis() - 754_000, guests = g.mapIndexed { i, x -> app.questline.talk.Guest(x, true, i == 1, k == "share" && i == 0) }, picture = if (k == "share") "1600 × 900, 40 fps" else "") } }
        go(intent)
        if (!has(Manifest.permission.RECORD_AUDIO) || (Build.VERSION.SDK_INT >= 33 && !has("android.permission.POST_NOTIFICATIONS"))) ask.launch(listOfNotNull(Manifest.permission.RECORD_AUDIO, "android.permission.POST_NOTIFICATIONS".takeIf { Build.VERSION.SDK_INT >= 33 }).toTypedArray())
        C.Mine = app.questline.home.hue(Prefs.now.value.tint)
        setContent {
            QuestLineTheme {
                val p by Phone.ui.collectAsStateWithLifecycle(); val s by Prefs.now.collectAsStateWithLifecycle(); val l by Link.ui.collectAsStateWithLifecycle()
                LaunchedEffect(p.call.phase) { if (p.call.phase == app.questline.proto.Phase.Incoming) { place = Place.Phone; if (Api.session.value == null) phoneOnly = true } }
                val doors = remember { Doors(window = ::allowWindow, share = ::share, popups = ::allowPopups) }
                Shell(place, { place = it }, chat, { chat = it }, s, popups, ::allowPopups, ::allowWindow, ::share, { app.questline.social.Keep.open(this) }, p.connected != null, phoneOnly, { phoneOnly = it }) {
                    val every by Texts.ui.collectAsStateWithLifecycle(); val t = if (s.groups) every else remember(every) { every.alone() }; val f by Notices.ui.collectAsStateWithLifecycle(); val r by Recents.list.collectAsStateWithLifecycle(); val at by Recents.since.collectAsStateWithLifecycle()
                    if (demo != null) LaunchedEffect(Unit) { Texts.ui.value = Demo.texts(demo, Texts.ui.value) }
                    if (demo != null) PhoneHome(demo != "ask", {}, {}, Demo.phone(demo, p), t, Demo.feed(demo), Demo.past(), remember { System.currentTimeMillis() - 83_000 }, s, if (demo.startsWith("link")) Demo.link(demo) else l, true, doors, tab) { tab = it }
                    else PhoneHome(near, { ask.launch(bluetooth) }, ::appSettings, p, t, f, r, at, s, l, popups, doors, tab) { tab = it }
                }
            }
        }
    }

    private fun appSettings() { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } }
    private fun allowWindow() { if (!Alerts.canWindow(this)) runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } }
    private fun allowPopups() { if (Build.VERSION.SDK_INT >= 33 && !asked) { asked = true; ask.launch(arrayOf("android.permission.POST_NOTIFICATIONS")) } else runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }.onFailure { appSettings() } }
    private fun share() = capture.launch(getSystemService(android.media.projection.MediaProjectionManager::class.java).createScreenCaptureIntent())
    /** A call without a microphone is no use, so it asks first when it has to. */
    private fun withMic(go: () -> Unit) { if (has(Manifest.permission.RECORD_AUDIO)) go() else { after = { if (has(Manifest.permission.RECORD_AUDIO)) go() else Social.problem.value = "QuestLine needs the microphone for calls." }; ask.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) } }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); go(i) }
    override fun onResume() { super.onResume(); popups = Alerts.allowed(this); check(); app.questline.net.Line.nudge(); if (Api.session.value != null) Social.refresh() }
    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); Screen.visible = f; popups = Alerts.allowed(this)
        // Whatever came into the open chat while you looked elsewhere counts as read now.
        if (f) Social.looking?.let { Social.look(it) } }
    override fun onPause() { Screen.visible = false; super.onPause() }

    private fun go(i: Intent) {
        val u = i.data; i.data = null
        if (u?.scheme == "questline") when (u.host) {
            "auth" -> { val code = u.getQueryParameter("code"); if (code != null) lifecycleScope.launch { Social.attempt(false) { Api.finish(code); Social.begin() }?.let { Social.problem.value = it } } else Social.problem.value = "Signing in was cancelled." }
            // Only ever answers the call that is ringing right now, whatever the link says.
            "call" -> Social.ringing.value?.takeIf { it.id == u.lastPathSegment }?.let { c -> withMic { Room.join(c); if (app.questline.social.Games.now.value != null) { app.questline.social.Keep.open(this); moveTaskToBack(true) } } }
            "chat" -> { val id = u.lastPathSegment; val k = Social.world.value.home(id); if (k != null) { app.questline.home.Here.community = k.id; app.questline.home.Here.channels[k.id] = id.orEmpty(); place = Place.Community } else { place = Place.Chats; chat = id } }
            "invite" -> app.questline.home.Here.invite = u.lastPathSegment?.lowercase()
            "join" -> Social.world.value.friends.firstOrNull { it.id == u.lastPathSegment }?.game?.let { app.questline.social.Games.join(this, it) }
            "do" -> { if (u.lastPathSegment == "mute" && Room.ui.value.on) Room.mute(); moveTaskToBack(true) }
            "friends" -> place = Place.Friends
            "settings" -> place = Place.You
            "phone" -> { place = Place.Phone; if (u.lastPathSegment == "answer") { tab = Tab.Calls; if (Phone.ui.value.call.phase == app.questline.proto.Phase.Incoming) accept() } else { u.getQueryParameter("chat")?.let { Texts.open(it) }; Tab.entries.firstOrNull { it.name == u.lastPathSegment }?.let { tab = it } } }
        }
        i.getStringExtra("facetime")?.takeIf { FaceTime.valid(it) }?.let { FaceTime.open(this, it); place = Place.Phone; tab = Tab.Calls; i.removeExtra("facetime"); return }
        if (i.getBooleanExtra("accept", false)) { i.removeExtra("accept"); place = Place.Phone; tab = Tab.Calls; if (Phone.ui.value.call.phase == app.questline.proto.Phase.Incoming) accept(); return }
        i.getStringExtra("chat")?.let { Texts.open(it); place = Place.Phone; tab = Tab.Messages }; i.getStringExtra("tab")?.let { n -> Tab.entries.firstOrNull { it.name == n }?.let { place = Place.Phone; tab = it } }
    }

    private fun check() {
        popups = Alerts.allowed(this)
        near = !BuildConfig.STORE && bluetooth.take(2).all(::has)
        if (near) Phone.start(this)
    }
}
