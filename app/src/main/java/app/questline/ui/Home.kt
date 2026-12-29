package app.questline.ui

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
fun Permission(onAsk: () -> Unit, onSettings: () -> Unit) = Column(Modifier.widthIn(max = 620.dp)) {
    Text("Connect your iPhone", style = ty.headlineLarge); Spacer(Modifier.height(10.dp))
    Text("QuestLine talks to your iPhone over Bluetooth, the way a car does.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(24.dp))
    Why(Icons.Rounded.Bluetooth, "Nearby devices", "Lets your Quest find and reach the iPhone."); Spacer(Modifier.height(26.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Big("Allow Bluetooth", onClick = onAsk); Soft("I said no before", onClick = onSettings) }
}

@Composable
private fun Why(icon: ImageVector, title: String, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(30.dp), tint = C.Line); Spacer(Modifier.width(18.dp)); Column { Text(title, style = ty.titleMedium); Text(text, style = ty.bodyLarge, color = C.Muted) }
}

/** Everything that needs the iPhone, in one place. */
@Composable
fun PhoneHome(allowed: Boolean, onAsk: () -> Unit, onSettings: () -> Unit, u: Ui, t: Inbox, f: Feed, past: List<Past>, since: Long?, s: Settings, l: LinkState, popups: Boolean, doors: Doors, tab: Tab, onTab: (Tab) -> Unit) = Column(Modifier.fillMaxSize()) {
    LaunchedEffect(u.call.phase) { if (u.call.phase == Phase.Incoming) onTab(Tab.Calls) }
    val linked = u.connected != null || t.ready
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("iPhone Connection", style = ty.headlineLarge); Spacer(Modifier.width(14.dp)); Beta(); Spacer(Modifier.weight(1f)); Status(u, t)
        }
        Text("Still being worked on. Some of it doesn't fully work on every Quest.", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(14.dp))
        if (!allowed) { Spacer(Modifier.height(18.dp)); Permission(onAsk, onSettings); return@Column }
        Row(Modifier.horizontalScroll(rememberScrollState()).clip(RoundedCornerShape(18.dp)).glass(18.dp, C.Surface).padding(5.dp)) {
            Tab.entries.forEach { x -> Pill(x, x == tab, if (x == Tab.Messages) t.chats.sumOf { it.unread } else 0, x == Tab.Calls && (u.call.phase != Phase.Idle || l.stage != Stage.Off)) { onTab(x) } }
        }
        Spacer(Modifier.height(16.dp))
        val step = travel()
        AnimatedContent(tab, Modifier.weight(1f).fillMaxWidth(), label = "tab",
            transitionSpec = { val d = if (targetState.ordinal > initialState.ordinal) 1 else -1; Motion.page(d * step) using SizeTransform(false) }) { x ->
            when (x) {
                Tab.Messages -> if (t.chats.isEmpty() && !linked) Connect(u) else Messages(t, s, { onTab(Tab.Notifications) }) { onTab(Tab.Calls) }
                Tab.Calls -> if (l.local) FaceTimeScreen(l, doors.share) else if (l.stage != Stage.Off && u.call.phase == Phase.Idle) LinkScreen(l, t, doors.share) else if (u.connected == null) Column { Column(Modifier.weight(1f)) { Connect(u) }; Spacer(Modifier.height(16.dp)); LinkCard(l, t, s) } else Calls(u, past, since, l, t, s, doors.share)
                Tab.Contacts -> Contacts(t, linked) { onTab(it) }
                Tab.Notifications -> if (!linked && f.items.isEmpty()) Connect(u) else NoticesScreen(f, s)
                Tab.Settings -> SettingsScreen(u, t, f, s, popups, doors)
            }
        }
}

@Composable
fun Beta() = Text("BETA", style = ty.bodySmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = C.Bg, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.Line).padding(horizontal = 9.dp, vertical = 2.dp))

@Composable
private fun Pill(x: Tab, on: Boolean, unread: Int, live: Boolean, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }
    val ink by shade(if (on) C.Line else C.Muted); val word by shade(if (on) C.Text else C.Muted); val count = rememberLast(unread.takeIf { it > 0 }) ?: 0
    Row(Modifier.clip(RoundedCornerShape(14.dp)).paint(lit(if (on) C.Raised else C.Surface, i)).selectable(on, i, ripple(), role = Role.Tab, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(x.icon, null, Modifier.size(20.dp), tint = ink); Spacer(Modifier.width(9.dp)); Text(x.name, style = ty.titleMedium, color = word, maxLines = 1)
        Reveal(unread > 0, enter = fadeIn(Motion.base()) + expandHorizontally(Motion.base()), exit = fadeOut(Motion.quick()) + shrinkHorizontally(Motion.base())) { Row { Spacer(Modifier.width(8.dp)); Count(count) } }
        Reveal(live, enter = fadeIn(Motion.base()) + expandHorizontally(Motion.base()), exit = fadeOut(Motion.quick()) + shrinkHorizontally(Motion.base())) { Row { Spacer(Modifier.width(8.dp)); Box(Modifier.size(10.dp).clip(CircleShape).background(C.Answer)) } }
    }
}

@Composable
private fun Status(u: Ui, t: Inbox) = Column(Modifier.padding(horizontal = 16.dp)) {
    val live = u.connected != null || t.ready
    Row(verticalAlignment = Alignment.CenterVertically) {
        val dot = shade(if (live) C.Answer else if (u.connecting != null) C.Line else C.Muted)
        Box(Modifier.size(10.dp).clip(CircleShape).paint(dot)); Spacer(Modifier.width(9.dp))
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
    AnimatedContent(u.connecting, label = "connecting", transitionSpec = { fadeIn(Motion.base()) togetherWith fadeOut(Motion.quick()) }) { name ->
        if (name != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Pulse(C.Line, 64.dp) { Box(Modifier.size(64.dp).clip(CircleShape).background(C.Raised), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PhoneIphone, null, Modifier.size(30.dp), tint = C.Line) } }
            Spacer(Modifier.width(12.dp))
            Column { Text("Connecting to $name", style = ty.headlineMedium); Text("If either screen asks to pair, accept it.", style = ty.bodyLarge, color = C.Muted) }
        } else Column {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).glass(22.dp, C.Surface).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
            Row(Modifier.arrive(Unit, 8.dp).padding(bottom = 10.dp).fillMaxWidth().touch(i).clip(RoundedCornerShape(18.dp)).paint(lit(C.Surface, i)).clickable(i, ripple(), role = Role.Button) { Phone.connect(d.address) }.heightIn(min = 68.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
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
