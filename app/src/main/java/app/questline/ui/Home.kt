package app.questline.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.bt.*
import app.questline.call.LinkState
import app.questline.call.Stage
import app.questline.proto.Phase

/** Things only the activity can open. */
class Doors(val window: () -> Unit = {}, val share: () -> Unit, val popups: () -> Unit)

enum class Tab(val icon: ImageVector) { Messages(Icons.Rounded.ChatBubble), Calls(Icons.Rounded.Call), Contacts(Icons.Rounded.Group), Notifications(Icons.Rounded.Notifications), Settings(Icons.Rounded.Settings) }

@Composable
fun Permission(onAsk: () -> Unit, onSettings: () -> Unit) = Surface(Modifier.fillMaxSize(), color = C.Bg) {
    Row(Modifier.fillMaxSize().padding(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
        Column(Modifier.weight(1f).widthIn(max = 560.dp)) {
            Text("Your iPhone, without taking the headset off", style = ty.headlineLarge); Spacer(Modifier.height(14.dp))
            Text("QuestLine needs three things from your Quest first.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(28.dp))
            Big("Allow access", onClick = onAsk); Spacer(Modifier.height(12.dp)); Soft("I already said no, open settings", onClick = onSettings)
        }
        Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(C.Surface).padding(28.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Why(Icons.Rounded.Bluetooth, "Nearby devices", "To reach your iPhone over Bluetooth.")
            Why(Icons.Rounded.Mic, "Microphone", "To talk on calls from the headset.")
            Why(Icons.Rounded.Notifications, "Notifications", "So calls and texts can pop up in a game.")
        }
    }
}

@Composable
private fun Why(icon: ImageVector, title: String, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(30.dp), tint = C.Line); Spacer(Modifier.width(18.dp)); Column { Text(title, style = ty.titleMedium); Text(text, style = ty.bodyLarge, color = C.Muted) }
}

@Composable
fun Home(u: Ui, t: Inbox, f: Feed, past: List<Past>, since: Long?, s: Settings, l: LinkState, popups: Boolean, doors: Doors, tab: Tab, onTab: (Tab) -> Unit) = Surface(Modifier.fillMaxSize(), color = C.Bg) {
    LaunchedEffect(u.call.phase) { if (u.call.phase == Phase.Incoming) onTab(Tab.Calls) }
    LaunchedEffect(s.accent) { C.Line = Accents.getOrElse(s.accent) { Accents[0] }.second }
    val linked = u.connected != null || t.ready
    Row(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.width(216.dp).fillMaxHeight().padding(start = 18.dp, top = 24.dp, bottom = 22.dp)) {
            Tab.entries.forEach { x -> Rail(x, x == tab, when (x) { Tab.Messages -> t.chats.sumOf { it.unread }; else -> 0 }, x == Tab.Calls && (u.call.phase != Phase.Idle || l.stage != Stage.Off)) { onTab(x) }; Spacer(Modifier.height(6.dp)) }
            Spacer(Modifier.weight(1f)); Status(u, t)
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp, end = 26.dp, top = 24.dp, bottom = 24.dp)) {
        AnimatedVisibility(!popups) { Row(Modifier.padding(bottom = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Raised).padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsOff, null, tint = C.End); Spacer(Modifier.width(14.dp))
            Text("Your Quest is blocking QuestLine's pop-ups", style = ty.titleMedium, modifier = Modifier.weight(1f)); Spacer(Modifier.width(12.dp)); Soft("Allow", color = C.Surface, onClick = doors.popups)
        } }
        AnimatedContent(tab, Modifier.weight(1f).fillMaxWidth(), label = "tab",
            transitionSpec = { val d = if (targetState.ordinal > initialState.ordinal) 1 else -1; (fadeIn(tween(180)) + slideInVertically(tween(260)) { d * it / 24 }) togetherWith fadeOut(tween(90)) using SizeTransform(false) }) { x ->
            when (x) {
                Tab.Messages -> if (t.chats.isEmpty() && !linked) Connect(u) else Messages(t, s) { onTab(Tab.Calls) }
                Tab.Calls -> if (l.local) FaceTimeScreen(l, doors.share) else if (l.stage != Stage.Off && u.call.phase == Phase.Idle) LinkScreen(l, t, doors.share) else if (u.connected == null) Column { Column(Modifier.weight(1f)) { Connect(u) }; Spacer(Modifier.height(16.dp)); LinkCard(l, t, s) } else Calls(u, past, since, l, t, s, doors.share)
                Tab.Contacts -> Contacts(t, linked) { onTab(it) }
                Tab.Notifications -> if (!linked && f.items.isEmpty()) Connect(u) else NoticesScreen(f, s)
                Tab.Settings -> SettingsScreen(u, t, f, s, popups, doors)
            }
        }
        }
    }
}

@Composable
private fun Rail(x: Tab, on: Boolean, unread: Int, live: Boolean, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (on) C.Raised else C.Bg, tween(180), label = "rail"); val fg by animateColorAsState(if (on) C.Text else C.Muted, tween(180), label = "rail")
    Row(Modifier.fillMaxWidth().touch(i).clip(RoundedCornerShape(16.dp)).background(hovered(bg, i)).selectable(on, i, ripple(), role = Role.Tab, onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(x.icon, null, Modifier.size(24.dp), tint = if (on) C.Line else C.Muted); Spacer(Modifier.width(12.dp))
        Text(x.name, style = ty.bodyLarge, color = fg, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
        AnimatedVisibility(unread > 0, enter = scaleIn(spring()) + fadeIn(), exit = scaleOut() + fadeOut()) { Count(unread) }
        if (live) Box(Modifier.size(11.dp).clip(CircleShape).background(C.Answer))
    }
}

@Composable
private fun Status(u: Ui, t: Inbox) = Column(Modifier.padding(horizontal = 16.dp)) {
    val live = u.connected != null || t.ready
    Row(verticalAlignment = Alignment.CenterVertically) {
        val dot by animateColorAsState(if (live) C.Answer else if (u.connecting != null) C.Line else C.Muted, label = "dot")
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(9.dp))
        Text(if (u.connected != null) "Connected" else if (t.ready) "Texts only" else if (u.connecting != null) "Connecting" else "Not connected", style = ty.bodyMedium)
    }
    u.connected?.let { Text(it, style = ty.bodySmall, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    u.call.battery?.let { Text("iPhone battery $it of 5", style = ty.bodySmall, color = C.Muted) }
}

@Composable
fun Connect(u: Ui) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).widthIn(max = 780.dp)) {
    if (!u.bluetoothOn) {
        Text("Bluetooth is off", style = ty.headlineLarge); Spacer(Modifier.height(8.dp))
        Text("Turn it on in the headset's settings, then come back.", style = ty.bodyLarge, color = C.Muted); return@Column
    }
    Text("Connect your iPhone", style = ty.headlineLarge); Spacer(Modifier.height(18.dp))
    AnimatedContent(u.connecting, label = "connecting", transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(100)) }) { name ->
        if (name != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Pulse(C.Line, 64.dp) { Box(Modifier.size(64.dp).clip(CircleShape).background(C.Raised), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PhoneIphone, null, Modifier.size(30.dp), tint = C.Line) } }
            Spacer(Modifier.width(12.dp))
            Column { Text("Connecting to $name", style = ty.headlineMedium); Text("If either screen asks to pair, accept it.", style = ty.bodyLarge, color = C.Muted) }
        } else Column {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Surface).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Step(1, "On the iPhone, open Settings, then Bluetooth. Leave that screen open.")
                Step(2, "Press Find my iPhone here and pick it from the list.")
                Step(3, "Accept pairing on both screens. Then tap the (i) next to your Quest on the iPhone and turn on Show Notifications and Sync Contacts.")
            }
            Spacer(Modifier.height(22.dp))
            Big(if (u.searching) "Searching…" else "Find my iPhone", icon = Icons.Rounded.Search, enabled = !u.searching) { Phone.search() }
        }
    }
    u.problem?.let { Spacer(Modifier.height(16.dp)); Text(it, style = ty.bodyLarge, color = C.End) }
    Spacer(Modifier.height(20.dp))
    val phones = u.devices.filter { it.phone }; val others = u.devices.size - phones.size
    var all by remember { mutableStateOf(false) }
    if (u.connecting == null) (if (all) u.devices else phones).forEach { d ->
        key(d.address) {
            val i = remember { MutableInteractionSource() }
            Row(Modifier.padding(bottom = 10.dp).fillMaxWidth().touch(i).clip(RoundedCornerShape(18.dp)).background(hovered(C.Surface, i)).clickable(i, ripple(), role = Role.Button) { Phone.connect(d.address) }.heightIn(min = 68.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (d.phone) Icons.Rounded.PhoneIphone else Icons.Rounded.Bluetooth, null, tint = C.Line); Spacer(Modifier.width(14.dp))
                Text(d.name, style = ty.titleMedium, modifier = Modifier.weight(1f)); Text(if (d.paired) "Paired" else "Not paired yet", style = ty.bodyMedium, color = C.Muted)
            }
        }
    }
    if (others > 0 && !all && u.connecting == null) Soft("My iPhone isn't here, show everything ($others)") { all = true }
}

@Composable
private fun Step(n: Int, text: String) = Row {
    Box(Modifier.size(30.dp).clip(CircleShape).background(C.Raised), contentAlignment = Alignment.Center) { Text("$n", style = ty.bodyMedium, color = C.Line) }
    Spacer(Modifier.width(16.dp)); Text(text, style = ty.bodyLarge, modifier = Modifier.padding(top = 2.dp))
}
