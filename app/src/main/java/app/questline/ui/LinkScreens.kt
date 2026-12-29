package app.questline.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.view.ViewGroup
import app.questline.bt.Inbox
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.bt.Settings
import app.questline.bt.Texts
import app.questline.call.FaceTime
import app.questline.call.Link
import app.questline.call.LinkState
import app.questline.call.Stage
import kotlinx.coroutines.delay

/** Opens a headset call and texts its link to someone. */
fun invite(address: String, name: String) { val url = Link.open(Phone.appContext, name); if (address.isNotEmpty()) Texts.send(address, "I'm in VR. Tap to talk with me there: $url") }

fun join(url: String) { if (!FaceTime.open(Phone.appContext, url)) Link.say("This headset's web engine is too old for FaceTime.") }

/** Texts them your own FaceTime link and joins it from here. */
fun faceTime(address: String, words: String): Boolean {
    val mine = Prefs.now.value.faceTime
    if (mine.isEmpty()) { Link.say("Save your FaceTime link first. Settings shows how."); return false }
    if (address.isNotEmpty()) Texts.send(address, "$words $mine")
    join(mine); return FaceTime.web != null
}

/** One press: the call moves to FaceTime and you're talking through the headset. */
fun accept() {
    val u = Phone.ui.value; val who = Phone.caller(u)
    if (!Prefs.now.value.inVr || !Phone.canVr(u)) { Phone.answer(); return }
    Phone.hangUp(); faceTime(who, "I'm in VR, tap to talk:"); Link.invited(Texts.nameFor(who) ?: u.face?.name ?: who)
}

private fun newest(t: Inbox) = t.chats.flatMap { c -> c.messages.mapNotNull { m -> FaceTime.find(m.text)?.let { Triple(it, c.title, m.time) } } }.maxByOrNull { it.third }

@Composable
fun LinkCard(l: LinkState, t: Inbox, s: Settings) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface).padding(20.dp)) {
    val got = remember(t.chats) { newest(t) }; val theirs = got?.takeIf { it.first != s.faceTime }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Videocam, null, Modifier.size(34.dp), tint = C.Answer); Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text("FaceTime", style = ty.titleMedium)
            Text(l.problem ?: theirs?.let { "Link from ${it.second}, ${short(it.third)}" } ?: if (s.faceTime.isEmpty()) "Talk through your Quest and show your game." else "Your link is ready.", style = ty.bodyMedium, color = if (l.problem != null) C.End else C.Muted)
        }
        Spacer(Modifier.width(14.dp))
        if (theirs != null) Big("Join", C.Answer) { join(theirs.first) } else if (s.faceTime.isNotEmpty()) Big("Start", C.Answer) { faceTime("", "") }
    }
    if (s.faceTime.isEmpty()) { Spacer(Modifier.height(12.dp)); FaceSetup(t, s) }
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Friend without an iPhone?", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.weight(1f)); Soft("Make a web link", icon = Icons.Rounded.Link) { Link.open(Phone.appContext, "") }
    }
}

/** Your link and your letter. Only needed once. */
@Composable
fun FaceSetup(t: Inbox, s: Settings) = Column {
    val got = remember(t.chats) { newest(t) }; var typed by remember { mutableStateOf("") }
    if (s.faceTime.isEmpty()) {
        Text("One-time setup: on your iPhone, open FaceTime, press New, then Create Link, and text it to yourself. It shows up here.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(12.dp))
        if (got != null) Big("Use the link from ${got.second}", C.Answer, Icons.Rounded.Check) { Prefs.set { copy(faceTime = got.first) } }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Or paste your FaceTime link", style = ty.bodyLarge) }, textStyle = ty.bodyLarge, shape = RoundedCornerShape(16.dp))
            Soft("Save", enabled = FaceTime.valid(typed)) { Prefs.set { copy(faceTime = FaceTime.find(typed).orEmpty()) } }
        }
    } else Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.CheckCircle, null, tint = C.Answer); Spacer(Modifier.width(10.dp)); Text("Your FaceTime link is saved", style = ty.titleMedium, modifier = Modifier.weight(1f)); Soft("Remove it") { Prefs.set { copy(faceTime = "") } } }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(s.name, { n -> Prefs.set { copy(name = n.take(40)) } }, Modifier.width(420.dp), singleLine = true, label = { Text("Your name, for the letter they see") }, textStyle = ty.bodyLarge, shape = RoundedCornerShape(16.dp))
}

@Composable
fun FaceTimeScreen(l: LinkState, onShare: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val url by FaceTime.link.collectAsStateWithLifecycle()
    Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface)) {
        key(url) { FaceTime.web?.let { w -> AndroidView({ (w.parent as? ViewGroup)?.removeView(w); w }, Modifier.fillMaxSize()) } }
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (l.sharing) Soft("Stop sharing", icon = Icons.Rounded.StopScreenShare) { Link.stopSharing() } else Big("Share screen", icon = Icons.Rounded.ScreenShare, onClick = onShare)
        val sharp = Prefs.now.collectAsStateWithLifecycle().value.sharp
        if (!l.sharing) Soft(if (sharp) "Sharper" else "Smoother", icon = if (sharp) Icons.Rounded.HighQuality else Icons.Rounded.Speed) { Prefs.set { copy(sharp = !this.sharp) } }
        Soft(if (l.gameSound) "Game sound on" else "Game sound off", icon = if (l.gameSound) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff) { Link.setGameSound(!l.gameSound) }
        Text(if (l.micTaken) "Your game is using the mic." else l.problem ?: if (l.sharing) "They see what you see, pop-ups too." else "They see your letter until you share. Leave the camera on in FaceTime.", style = ty.bodyMedium, color = if (l.micTaken || l.problem != null) C.End else C.Muted, modifier = Modifier.weight(1f))
        Soft("Close", icon = Icons.Rounded.Close) { FaceTime.close() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkScreen(l: LinkState, t: Inbox, onShare: () -> Unit) = Column(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).glass(28.dp, C.Surface).verticalScroll(rememberScrollState()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    val who = l.invited.ifEmpty { "your friend" }
    if (l.stage == Stage.Live) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(l.since) { while (true) { now = System.currentTimeMillis(); delay(500) } }
        Face(l.invited, 112.dp); Spacer(Modifier.height(16.dp))
        Text(l.invited.ifEmpty { "Headset call" }, style = ty.headlineLarge)
        val s = ((now - (l.since ?: now)) / 1000).coerceAtLeast(0)
        Text("%d:%02d".format(s / 60, s % 60) + if (l.theyMuted) ", they're muted" else "", style = ty.titleMedium, color = C.Muted)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Round(if (l.muted) "Unmute" else "Mute", if (l.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (l.muted) C.Text else C.Raised, if (l.muted) C.Bg else C.Text) { Link.mute() }
            Round(if (l.sharing) "Stop sharing" else "Share my view", if (l.sharing) Icons.Rounded.StopScreenShare else Icons.Rounded.ScreenShare, if (l.sharing) C.Line else C.Raised, if (l.sharing) C.Bg else C.Text) { if (l.sharing) Link.stopSharing() else onShare() }
            Round("Game sound", if (l.gameSound) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, if (l.gameSound) C.Raised else C.Text, if (l.gameSound) C.Text else C.Bg) { Link.setGameSound(!l.gameSound) }
            Round("End", Icons.Rounded.CallEnd, C.End, C.Bg) { Link.hangUp() }
        }
        Spacer(Modifier.height(20.dp))
        Text(if (l.micTaken) "Your game is using the mic, so they can't hear you right now." else if (l.sharing) "They can see everything you see, including menus and pop-ups." else "Open any game. The call keeps going.", style = ty.bodyLarge, color = if (l.micTaken) C.End else C.Muted, textAlign = TextAlign.Center)
    } else {
        Pulse(C.Line, 84.dp) { Box(Modifier.size(84.dp).clip(CircleShape).background(C.Raised), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Headset, null, Modifier.size(38.dp), tint = C.Line) } }
        Text(when (l.stage) { Stage.Opening -> "Getting your link ready"; Stage.Joining -> "Connecting"; else -> "Waiting for $who" }, style = ty.headlineLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp)); Text("You can open a game now. You'll hear a chime when they join.", style = ty.bodyLarge, color = C.Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Text(l.url.removePrefix("https://"), fontFamily = FontFamily.Monospace, style = ty.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = C.Text, textAlign = TextAlign.Center, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(C.Bg).padding(horizontal = 18.dp, vertical = 12.dp))
        Spacer(Modifier.height(16.dp)); val c = LocalContext.current; var copied by remember { mutableStateOf(false) }
        LaunchedEffect(copied) { if (copied) { delay(2000); copied = false } }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Soft(if (copied) "Copied" else "Copy link", icon = Icons.Rounded.ContentCopy) { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QuestLine", l.url)); copied = true }
            Soft("Cancel", icon = Icons.Rounded.Close) { Link.hangUp() }
        }
        AnimatedVisibility(t.ready && t.chats.isNotEmpty() && l.invited.isEmpty()) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp)); Text("Or text it to", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp)) { t.chats.take(6).forEach { x -> Soft(x.title) { Link.invited(x.title); Texts.send(x.address, "I'm in VR. Tap to talk with me there: ${l.url}") } } }
        } }
        l.problem?.let { Spacer(Modifier.height(18.dp)); Text(it, style = ty.bodyLarge, color = C.End, textAlign = TextAlign.Center) }
    }
}
