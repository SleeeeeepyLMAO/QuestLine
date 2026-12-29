package app.questline.ui

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.bt.*
import app.questline.call.LinkState
import app.questline.proto.Phase
import kotlinx.coroutines.delay

@Composable
fun Calls(u: Ui, past: List<Past>, since: Long?, l: LinkState, t: Inbox, s: Settings, onShare: () -> Unit) = AnimatedContent(u.call.phase == Phase.Idle, label = "call", transitionSpec = { Motion.show togetherWith fadeOut(Motion.quick()) }) { idle ->
    if (idle) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) { Pad(Modifier.width(340.dp).fillMaxHeight()); Column(Modifier.weight(1f).fillMaxHeight()) { LinkCard(l, t, s); Spacer(Modifier.height(16.dp)); History(past, Modifier.weight(1f).fillMaxWidth()) } }
    else Live(u, since, s, onShare)
}

@Composable
private fun Pad(modifier: Modifier) = Column(modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    var n by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(n.ifEmpty { "Dial a number" }, style = if (n.isEmpty()) ty.titleMedium else ty.headlineMedium, color = if (n.isEmpty()) C.Muted else C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Texts.nameFor(n.takeIf { it.length >= 7 }.orEmpty())?.let { Text(it, style = ty.bodySmall, color = C.Line) }
        }
        if (n.isNotEmpty()) IconButton({ n = n.dropLast(1) }, Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete a digit", tint = C.Muted) }
    }
    Spacer(Modifier.height(8.dp)); Keys { n += it }; Spacer(Modifier.height(14.dp))
    Round("Call", Icons.Rounded.Call, C.Answer, C.Bg, enabled = n.any { it.isDigit() }) { Phone.dial(n) }
}

@Composable
private fun Keys(onKey: (Char) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    listOf("123", "456", "789", "*0#").forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { row.forEach { k ->
        val i = remember { MutableInteractionSource() }
        Box(Modifier.size(width = 98.dp, height = 62.dp).touch(i).clip(RoundedCornerShape(20.dp)).paint(lit(C.Surface, i)).clickable(i, ripple(), role = Role.Button) { onKey(k) }, contentAlignment = Alignment.Center) { Text("$k", style = ty.headlineMedium) }
    } } }
}

@Composable
private fun History(past: List<Past>, modifier: Modifier) = Column(modifier.clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface).padding(vertical = 18.dp)) {
    Text("Recent", style = ty.headlineMedium, modifier = Modifier.padding(horizontal = 22.dp)); Spacer(Modifier.height(8.dp))
    if (past.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Empty("No calls yet", "Calls that come in while your iPhone is connected are listed here.") }
    else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp)) { items(past, { it.time }) { p ->
        val missed = !p.answered && !p.outgoing; val name = Texts.nameFor(p.number) ?: p.number.ifEmpty { "Unknown number" }
        Row(Modifier.fillMaxWidth().animateItem(Motion.base(), Motion.slow(), Motion.quick()).clip(RoundedCornerShape(16.dp)).clickable(p.number.isNotEmpty(), role = Role.Button) { Phone.dial(p.number) }.heightIn(min = 68.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (p.outgoing) Icons.AutoMirrored.Rounded.CallMade else if (missed) Icons.AutoMirrored.Rounded.CallMissed else Icons.AutoMirrored.Rounded.CallReceived, if (p.outgoing) "Outgoing" else if (missed) "Missed" else "Incoming", tint = if (missed) C.End else C.Muted)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) { Text(name, style = ty.titleMedium, color = if (missed) C.End else C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (p.answered) clock(p.seconds) else if (missed) "Missed" else "No answer", style = ty.bodyMedium, color = C.Muted) }
            Text(short(p.time), style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.width(14.dp)); Icon(Icons.Rounded.Call, "Call back", Modifier.size(22.dp), tint = C.Line)
        }
    } }
}

private fun clock(s: Long) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

/** The line that counts. On its own, so the rest of the call isn't built again twice a second. */
@Composable
private fun Counting(since: Long?, text: (Long) -> String) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) { while (since != null) { now = System.currentTimeMillis(); delay(500) } }
    Text(text(now), style = ty.titleMedium, color = C.Muted)
}

@Composable
private fun Live(u: Ui, since: Long?, s: Settings, onShare: () -> Unit) = Column(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).glass(28.dp, C.Surface).verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    val c = u.call; val who = Texts.nameFor(c.number) ?: u.face?.name?.ifEmpty { null } ?: c.name.ifEmpty { c.number }.ifEmpty { "Unknown number" }; val vr = Phone.canVr(u); val named = who != c.number && c.number.isNotEmpty()
    var pad by remember { mutableStateOf(false) }; var typed by remember { mutableStateOf("") }
    val ringing = c.phase != Phase.Active
    if (!pad) { if (ringing) Pulse(if (c.phase == Phase.Incoming) C.Answer else C.Line, 112.dp) { Face(who, 112.dp, address = c.number) } else Face(who, 112.dp, Modifier.padding(bottom = 18.dp), c.number) }
    Text(who, style = ty.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (named) Text(c.number, style = ty.bodyLarge, color = C.Muted)
    Counting(since) { now -> when { pad && typed.isNotEmpty() -> typed; c.phase == Phase.Incoming -> if (u.face == null) "is calling your iPhone" else if (u.face.video) "FaceTime video" else "FaceTime audio"; c.phase == Phase.Dialing -> "Calling…"; c.held -> "On hold"; since != null -> clock(((now - since) / 1000).coerceAtLeast(0)); else -> "" } }
    Spacer(Modifier.height(22.dp))
    if (c.phase == Phase.Incoming) Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Round("Decline", Icons.Rounded.CallEnd, C.End, C.Bg, 88.dp) { Phone.hangUp() }; Round("Accept", if (u.face?.video == true) Icons.Rounded.Videocam else Icons.Rounded.Call, C.Answer, C.Bg, 88.dp) { accept() }
        if (vr && s.inVr) Round("On iPhone", Icons.Rounded.PhoneIphone, C.Raised, C.Text, 88.dp) { Phone.answer() }
    }
    if (c.phase == Phase.Incoming) { Spacer(Modifier.height(18.dp)); Text(if (vr && s.inVr) "Accept puts you on FaceTime in the headset. They tap the text they get." else if (s.faceTime.isEmpty()) "To talk through the headset, save your FaceTime link in Settings." else "The sound stays on your iPhone for this one.", style = ty.bodyMedium, color = C.Muted) } else {
        if (pad) { Keys { typed += it; Phone.key(it) }; Spacer(Modifier.height(18.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (u.voiceOpen) Round(if (u.muted) "Unmute" else "Mute", if (u.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (u.muted) C.Text else C.Raised, if (u.muted) C.Bg else C.Text) { Phone.mute() }
            Round(if (pad) "Hide keys" else "Keypad", Icons.Rounded.Dialpad, if (pad) C.Text else C.Raised, if (pad) C.Bg else C.Text) { pad = !pad; typed = "" }
            if (c.phase == Phase.Active) Round(if (c.held) "Resume" else "Hold", if (c.held) Icons.Rounded.PlayArrow else Icons.Rounded.Pause) { Phone.swap() }
            Round(if (u.voiceOpen) "Use iPhone" else "Use headset", if (u.voiceOpen) Icons.Rounded.PhoneIphone else Icons.Rounded.Headset) { Phone.moveSound() }
            Round("Share screen", Icons.Rounded.ScreenShare, C.Line, C.Bg, enabled = vr) { Phone.hangUp(); if (faceTime(Phone.caller(u), "Switch to FaceTime with me so I can show you my screen:")) onShare() }
            Round("End", Icons.Rounded.CallEnd, C.End, C.Bg) { Phone.hangUp() }
        }
        if (u.voiceOpen) { Spacer(Modifier.height(16.dp)); Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ Phone.volume(-1) }, Modifier.size(52.dp), u.volume > 0) { Icon(Icons.AutoMirrored.Rounded.VolumeDown, "Quieter", tint = C.Muted) }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { (1..CallAudio.LEVELS.lastIndex).forEach { Box(Modifier.size(width = 30.dp, height = 8.dp).clip(CircleShape).paint(shade(if (it <= u.volume) C.Line else C.Raised))) } }
            IconButton({ Phone.volume(1) }, Modifier.size(52.dp), u.volume < CallAudio.LEVELS.lastIndex) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, "Louder", tint = C.Muted) }
        } }
        Text(if (vr) "Share screen moves this call to FaceTime and texts them your link." else "Save your FaceTime link in Settings to share your screen from here.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 16.dp))
        Reveal(u.voiceDropped && !u.voiceOpen) { Column(Modifier.padding(top = 18.dp).widthIn(max = 560.dp).clip(RoundedCornerShape(18.dp)).glass(18.dp, C.Raised).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("The headset couldn't keep the call's sound", style = ty.titleMedium); Text("Talk on your iPhone, or press Share screen to move this to FaceTime in VR.", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Soft("Use the iPhone", icon = Icons.Rounded.PhoneIphone, color = C.Surface) { Phone.talkOnPhone() }
            }
        } }
    }
    c.waiting?.let { w -> Spacer(Modifier.height(18.dp)); Row(Modifier.arrive(w, 8.dp).clip(RoundedCornerShape(18.dp)).glass(18.dp, C.Raised).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${Texts.nameFor(w) ?: w} is calling too", style = ty.bodyLarge); Spacer(Modifier.width(18.dp)); Soft("Hold and answer", color = C.Surface) { Phone.swap() }
    } }
}
