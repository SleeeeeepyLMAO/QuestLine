package app.questline.home

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.StopScreenShare
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.social.*
import app.questline.talk.*
import app.questline.ui.*
import kotlinx.coroutines.launch

/** The whole app in a window small enough to leave open next to a game. */
@Composable
fun Mini(onShare: () -> Unit, onClose: (() -> Unit)? = null, onFull: (String?) -> Unit) = Surface(Modifier.fillMaxSize(), color = C.Bg, contentColor = C.Text) {
    val w by Social.world.collectAsState(); val r by Room.ui.collectAsState(); val ring by Social.ringing.collectAsState()
    LaunchedEffect(w.me?.color) { w.me?.let { C.Mine = hue(it.color) } }
    val call = ring
    Scene(move = false, dim = 0.25f); Column(Modifier.fillMaxSize().padding(18.dp)) {
        when { call != null -> Ringing(call); r.on -> Talking(r, w, onShare, onClose, onFull); else -> Online(w, onClose, onFull) }
    }
}

@Composable
private fun ColumnScope.Ringing(c: CallCard) {
    Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { c.caller?.let { Pulse(hue(it.color), 112.dp) { Disc(it, 112.dp) }; Text(if (c.isGroup) c.group.orEmpty() else it.name, style = ty.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (c.isGroup) "${it.name} started a group call" else "is calling you", style = ty.bodyLarge, color = C.Muted) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pad("Decline", Icons.Rounded.CallEnd, C.End, C.Bg, Modifier.weight(1f)) { Social.decline() }; Pad("Accept", Icons.Rounded.Call, C.Answer, C.Bg, Modifier.weight(1f)) { Room.join(c) } }
}

@Composable
private fun ColumnScope.Talking(r: RoomState, w: World, onShare: () -> Unit, onClose: (() -> Unit)?, onFull: (String?) -> Unit) {
    val loud by Room.loud.collectAsState(); val videos by Room.videos.collectAsState(); val me = w.me?.person; val star = r.guests.firstOrNull { it.sharing && videos[it.who.id] != null }
    Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(r.title.ifEmpty { "Call" }, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); CallTime(r.since, if (r.guests.isEmpty()) "Ringing" else "Connecting", color = if (r.since == null) C.Line else C.Muted) }; Dot(Icons.Rounded.OpenInFull, "Open the full app", 44.dp) { onFull(null) }; onClose?.let { Spacer(Modifier.width(8.dp)); Dot(Icons.Rounded.Close, "Close", 44.dp, onClick = it) } }
    Spacer(Modifier.height(12.dp))
    if (star != null) { Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(18.dp)).background(Color.Black)) { videos[star.who.id]?.let { t -> key(star.who.id, t) { Shared(t) } } }; Spacer(Modifier.height(12.dp)) }
    val mine by Room.mine.collectAsState()
    if (star == null) mine.takeIf { r.sharing }?.let { t -> Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(18.dp)).background(Color.Black)) { key(t) { Shared(t, own = true) } }; Text("What they see", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)) }
    FlowRow(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp, if (star == null) Alignment.CenterVertically else Alignment.Top)) {
        (r.guests + listOfNotNull(me?.let { Guest(it, true, r.muted, r.sharing) })).forEach { g -> Column(Modifier.width(106.dp).padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { Disc(g.who, 66.dp, loud = { loud[g.who.id] ?: 0f }, dim = !g.live, smooth = true); Spacer(Modifier.height(12.dp)); Row(verticalAlignment = Alignment.CenterVertically) { if (g.muted) { Icon(Icons.Rounded.MicOff, "Muted", Modifier.size(15.dp), tint = C.End); Spacer(Modifier.width(4.dp)) }; Text(if (g.who.id == me?.id) "You" else g.who.name, style = ty.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
    }
    if (r.micTaken) Text("The game is using the mic. Restart the game to be heard.", style = ty.bodyMedium, color = C.Line, modifier = Modifier.padding(vertical = 8.dp))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pad(if (r.muted) "Unmute" else "Mute", if (r.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (r.muted) C.Text else C.Raised, if (r.muted) C.Bg else C.Text, Modifier.weight(1f)) { Room.mute() }
        Pad(if (r.sharing) "Stop" else "Share game", if (r.sharing) Icons.AutoMirrored.Rounded.StopScreenShare else Icons.AutoMirrored.Rounded.ScreenShare, if (r.sharing) C.Line else C.Raised, if (r.sharing) C.Bg else C.Text, Modifier.weight(1f)) { if (r.sharing) Room.stopSharing() else onShare() } }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { if (r.sharing) Pad(if (r.gameSound) "Sound on" else "Sound off", if (r.gameSound) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, C.Raised, C.Text, Modifier.weight(1f)) { Room.setGameSound(!r.gameSound) } else Pad("Chat", Icons.Rounded.ChatBubble, C.Raised, C.Text, Modifier.weight(1f)) { onFull(r.chat) }
        Pad("Leave", Icons.Rounded.CallEnd, C.End, C.Bg, Modifier.weight(1f)) { Room.hangUp() } }
}

@Composable
private fun ColumnScope.Online(w: World, onClose: (() -> Unit)?, onFull: (String?) -> Unit) {
    val now = rememberNow(); val c = androidx.compose.ui.platform.LocalContext.current; val scope = rememberCoroutineScope(); val list = w.friends.sortedWith(compareByDescending<Person> { it.online(now) }.thenByDescending { it.game != null }.thenBy { it.name.lowercase() }); val news = w.chats.filter { it.unread > 0 }
    Row(verticalAlignment = Alignment.CenterVertically) { Text("Friends", style = ty.headlineMedium, modifier = Modifier.weight(1f)); Dot(Icons.Rounded.OpenInFull, "Open the full app", 44.dp) { onFull(null) }; onClose?.let { Spacer(Modifier.width(8.dp)); Dot(Icons.Rounded.Close, "Close", 44.dp, onClick = it) } }; Spacer(Modifier.height(12.dp))
    if (w.me == null) { Empty("Sign in first", "Open the full app to sign in."); return }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(w.calls.filter { it.id != Room.ui.value.call?.id }, { "c" + it.id }, contentType = { "row" }) { k -> Box(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick())) { Line(k.caller ?: Person("", name = "?"), w.chats.firstOrNull { it.id == k.chat }?.title(w.me.id) ?: k.title, "Call going on", true, { Room.join(k) }) { Dot(Icons.Rounded.Call, "Join", 46.dp, C.Answer, C.Bg) { Room.join(k) } } } }
        items(news, { "n" + it.id }, contentType = { "row" }) { t -> Box(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick())) { Line(t.other(w.me.id) ?: Person("", name = t.title(w.me.id)), t.title(w.me.id), t.last?.body?.replace('\n', ' ').orEmpty(), false, { onFull(t.id) }) { Count(t.unread) } } }
        items(list, { it.id }, contentType = { "row" }) { p -> val on = p.online(now); fun call() { scope.launch { Social.dm(p)?.let { Room.start(it, p.name) } } }
            Box(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick())) { Line(p, p.name, if (on) p.game?.let { "Playing ${it.name}" } ?: "Online" else ago(ms(p.seen), now), on, ::call) { if (on && p.game != null) { Dot(Icons.Rounded.SportsEsports, "Join ${p.name}'s game", 46.dp) { Games.join(c, p.game) }; Spacer(Modifier.width(8.dp)) }; Dot(Icons.Rounded.Call, "Call ${p.name}", 46.dp, if (on) C.Answer else C.Raised, if (on) C.Bg else C.Text) { call() } } } }
    }
}

@Composable
private fun Line(p: Person, title: String, text: String, on: Boolean, onClick: () -> Unit, end: @Composable RowScope.() -> Unit) { val i = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).paint(lit(C.Surface, i)).clickable(i, ripple(), role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Disc(p, 46.dp, dim = !on && text != "" && text.endsWith("ago")); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(title, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(text, style = ty.bodyMedium, color = if (on) C.Answer else C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Spacer(Modifier.width(8.dp)); end() } }

/** A wide button you can hit without aiming carefully mid-game. */
@Composable
private fun Pad(label: String, icon: ImageVector, color: Color, tint: Color, modifier: Modifier, onClick: () -> Unit) { val i = remember { MutableInteractionSource() }
    Row(modifier.touch(i).clip(RoundedCornerShape(20.dp)).paint(lit(color, i)).clickable(i, ripple(), role = Role.Button, onClick = onClick).height(66.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) { Icon(icon, null, Modifier.size(24.dp), tint = tint); Spacer(Modifier.width(10.dp)); Text(label, style = ty.labelLarge, color = tint, maxLines = 1) } }
