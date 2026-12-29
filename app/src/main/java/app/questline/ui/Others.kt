package app.questline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.questline.BuildConfig
import app.questline.bt.*
import kotlinx.coroutines.launch

@Composable
fun NoticesScreen(f: Feed, s: Settings) = Column(Modifier.fillMaxSize()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Notifications", style = ty.headlineLarge, modifier = Modifier.weight(1f))
        if (f.items.any { it.canClear }) Soft("Clear all", icon = Icons.Rounded.DoneAll) { f.items.forEach { Notices.clear(it) } }
    }
    Spacer(Modifier.height(16.dp))
    if (f.items.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (f.ready) Empty("All caught up", "New notifications from any app on your iPhone show up here and pop up in your game.")
        else LinkHelp(f)
    } else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(f.items, { it.uid }) { n ->
        val muted = n.app in s.muted
        Row(Modifier.fillMaxWidth().animateItem(Motion.base(), Motion.slow(), Motion.quick()).clip(RoundedCornerShape(20.dp)).glass(20.dp, C.Surface).padding(18.dp), verticalAlignment = Alignment.Top) {
            Face(n.appName); Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("${n.appName}, ${short(n.time)}", style = ty.bodyMedium, color = C.Muted)
                if (n.title.isNotEmpty() && n.title != n.appName) Text(n.title, style = ty.titleMedium)
                if (n.text.isNotEmpty()) Text(n.text, style = ty.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ Prefs.set { copy(muted = if (muted) this.muted - n.app else this.muted + n.app) } }, Modifier.size(52.dp)) { Icon(if (muted) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive, if (muted) "Allow pop-ups from ${n.appName}" else "Stop pop-ups from ${n.appName}", tint = if (muted) C.End else C.Muted) }
            if (n.canClear) IconButton({ Notices.clear(n) }, Modifier.size(52.dp)) { Icon(Icons.Rounded.Close, "Clear on the iPhone too", tint = C.Muted) }
        }
    } }
}

/** Says which step is stuck, so nobody gets told to turn on something that already is. */
@Composable
private fun LinkHelp(f: Feed) = Column(Modifier.widthIn(max = 620.dp).padding(24.dp)) {
    val (title, text) = when (f.step) {
        LinkStep.Asking -> "Your iPhone needs to say yes" to "Unlock the iPhone. If it asks to pair or to allow notifications, accept it."
        LinkStep.Hidden, LinkStep.Answered -> "Connected, but not sharing yet" to "The iPhone answered and hasn't shared its notifications so far. QuestLine asks again every few seconds."
        LinkStep.Off -> "Not connected" to "Connect your iPhone first. Notifications follow a few seconds later."
        else -> "Looking for your iPhone" to "Texts use one Bluetooth link and notifications use a second one. The second one isn't up yet."
    }
    Text(title, style = ty.headlineMedium); Spacer(Modifier.height(8.dp)); Text(text, style = ty.bodyLarge, color = C.Muted)
    if (f.step != LinkStep.Off) {
        Spacer(Modifier.height(18.dp)); Text("If Show Notifications is already on:", style = ty.titleMedium); Spacer(Modifier.height(10.dp))
        listOf("On the iPhone, open Settings, then Bluetooth. Your Quest can be listed twice, so check the (i) of each one.", "If your Quest also shows under Other Devices, tap it there and accept.", "Turn Show Notifications off and on again, then press Try again.").forEachIndexed { n, x -> Row(Modifier.padding(bottom = 10.dp)) { Text("${n + 1}.", style = ty.bodyLarge, color = C.Line, modifier = Modifier.width(28.dp)); Text(x, style = ty.bodyLarge) } }
        Spacer(Modifier.height(10.dp)); Big("Try again", icon = Icons.Rounded.Refresh) { Notices.again() }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface).padding(horizontal = 24.dp, vertical = 18.dp)) { Text(title, style = ty.headlineMedium); Spacer(Modifier.height(8.dp)); content() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(u: Ui, t: Inbox, f: Feed, s: Settings, popups: Boolean, doors: Doors) {
    var report by remember { mutableStateOf(false) }; var wipe by remember { mutableStateOf(false) }
    if (report) { Column(Modifier.fillMaxSize()) { Soft("Back to Settings", icon = Icons.Rounded.ArrowBackIosNew) { report = false }; Spacer(Modifier.height(14.dp)); Report(u, t, f) }; return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Group("Pop-ups") {
            Toggle("Other iPhone apps", "Mute a single app from the Notifications list. Calls, texts and quiet mode are in the main Settings.", s.appPopups, !s.quiet) { Prefs.set { copy(appPopups = it) } }
        }
        Group("Texts") { Toggle("Group texts (BETA)", "Off keeps it to texts between you and one person. Group texts don't show up or pop up, and stay on your iPhone.", s.groups) { Prefs.set { copy(groups = it) } } }
        Group("FaceTime from VR") { FaceSetup(t, s); Spacer(Modifier.height(8.dp)); Toggle("Accept calls in the headset", "Accept moves a call to FaceTime, where your Quest's mic and speakers work.", s.inVr) { Prefs.set { copy(inVr = it) } }; Toggle("Sharper screen sharing", "More detail, less smooth. Off is best for fast games.", s.sharp) { Prefs.set { copy(sharp = it) } } }
        Group("Quick replies") {
            Text("One press sends these from any conversation.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { s.quick.forEach { q -> Row(Modifier.clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Raised).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) { Text(q, style = ty.bodyLarge); IconButton({ Prefs.set { copy(quick = quick - q) } }, Modifier.size(50.dp)) { Icon(Icons.Rounded.Close, "Remove $q", Modifier.size(20.dp), tint = C.Muted) } } } }
            Spacer(Modifier.height(12.dp)); var n by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(n, { n = it.take(120) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Add your own", style = ty.bodyLarge) }, textStyle = ty.bodyLarge, shape = RoundedCornerShape(16.dp))
                Soft("Add", enabled = n.isNotBlank()) { Prefs.set { copy(quick = (quick + n.trim()).distinct()) }; n = "" }
            }
        }
        Group("iPhone") {
            Toggle("Connect when QuestLine opens", null, s.autoConnect) { Prefs.set { copy(autoConnect = it) } }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (u.connected != null || t.ready) Soft("Disconnect", icon = Icons.Rounded.LinkOff) { Phone.disconnect() }
                Soft("Connection report", icon = Icons.Rounded.Troubleshoot) { report = true }
                if (!wipe) Soft("Erase history", icon = Icons.Rounded.Delete) { wipe = true } else { Soft("Erase texts and calls from this headset", color = C.Bg) { Texts.clear(); Recents.clear(); wipe = false }; Soft("Keep them") { wipe = false } }
            }
            Spacer(Modifier.height(14.dp))
            Text("QuestLine ${BuildConfig.VERSION_NAME}. Your iPhone's texts, contacts and call history stay on this headset and never go to QuestLine's server.", style = ty.bodyMedium, color = C.Muted)
        }
    }
}

@Composable
private fun Report(u: Ui, t: Inbox, f: Feed) = Column(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface).padding(22.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(Modifier.weight(1f)) {
            Check("Call controls", if (u.call.ready) "connected" else "not connected", if (u.call.ready) true else null)
            Check("Voice channel", u.voiceReady?.let { if (it) "ready" else "refused" } ?: "checking", u.voiceReady)
            Check("Call sound", if (u.voiceOpen) "in the headset" else if (u.voiceDropped) "dropped" else "not open", if (u.voiceOpen) true else if (u.voiceDropped) false else null)
        }
        Column(Modifier.weight(1f)) {
            val c = androidx.compose.ui.platform.LocalContext.current; val pop = remember { Alerts.state(c) }
            Check("Pop-ups", pop, pop == "allowed")
            Check("Texts", if (t.ready) "connected" else "not connected", if (t.ready) true else null)
            Check("Contacts", if (t.book.isEmpty()) "none yet" else "${t.book.size} numbers", if (t.book.isEmpty()) null else true)
            Check("Notifications", when (f.step) { LinkStep.On -> "connected"; LinkStep.Asking -> "waiting for the iPhone's OK"; LinkStep.Hidden, LinkStep.Answered -> "linked, not shared"; else -> "not linked" }, if (f.ready) true else null)
        }
    }
    Text("Version ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}. This list can show phone numbers, but never what a text says.", style = ty.bodySmall, color = C.Muted)
    Spacer(Modifier.height(12.dp)); val list = rememberLazyListState()
    LaunchedEffect(u.log.size) { if (u.log.isNotEmpty()) list.scrollToItem(u.log.lastIndex) }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), list) { items(u.log) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp, color = C.Muted) } }
}

@Composable
private fun Check(label: String, value: String, good: Boolean?) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(label, style = ty.bodyMedium, modifier = Modifier.weight(1f)); Text(value, style = ty.bodyMedium, color = when (good) { true -> C.Answer; false -> C.End; null -> C.Muted })
}
