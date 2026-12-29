package app.questline.home

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.questline.bt.Prefs
import app.questline.social.*
import app.questline.talk.*
import app.questline.ui.*
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.ceil
import kotlin.math.sqrt

/** FaceTime's idea with cameras that are always off: a dark room, everyone's circle, and the game when someone shares it. */
@Composable
fun InCall(r: RoomState, w: World, onShare: () -> Unit, onMini: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    val loud by Room.loud.collectAsState(); val videos by Room.videos.collectAsState(); val s by Prefs.now.collectAsState(); val me = w.me?.person ?: return@Column
    val shown = r.guests.filter { it.sharing }; var pick by remember { mutableStateOf<String?>(null) }; val star = shown.firstOrNull { it.who.id == pick } ?: shown.firstOrNull()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(Icons.Rounded.CloseFullscreen, "Back to the app", 48.dp, C.Surface, onClick = onBack); Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) { Text(r.title.ifEmpty { "Call" }, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            CallTime(r.since.takeIf { !r.starting }, if (r.call?.community != null || r.voice) (if (r.guests.isEmpty()) "You're the first one here" else "Connecting") else if (r.starting) "Calling" else if (r.guests.isEmpty()) "Ringing" else "Connecting", color = if (r.since == null) C.Line else C.Muted) }
        if (r.picture.isNotEmpty()) Text(r.picture, style = ty.bodySmall, color = C.Muted)
        Spacer(Modifier.width(14.dp)); Soft("Small window", icon = Icons.Rounded.PictureInPictureAlt, color = C.Surface, onClick = onMini)
    }
    Spacer(Modifier.height(14.dp))
    val mine by Room.mine.collectAsState(); val own = mine.takeIf { r.sharing }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (star != null || own != null) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(Color.Black), contentAlignment = Alignment.Center) { if (star != null) videos[star.who.id]?.let { t -> key(star.who.id, t) { Shared(t) } } else own?.let { t -> key(t) { Shared(t, own = true) } }; Text(if (star != null) "${star.who.name}'s game" else "What they see", style = ty.bodyMedium, modifier = Modifier.align(Alignment.BottomStart).padding(14.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xB30B0F15)).padding(horizontal = 12.dp, vertical = 6.dp)) }
            Column(Modifier.width(132.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { r.guests.forEach { g -> Seat(g.who, 58.dp, Modifier.fillMaxWidth().height(124.dp).then(if (g.sharing) Modifier.clickable { pick = g.who.id } else Modifier), { loud[g.who.id] ?: 0f }, g.muted, g.live, g.sharing) }; if (star != null && own != null) Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black)) { key(own) { Shared(own, own = true) } }; Seat(me, 58.dp, Modifier.fillMaxWidth().height(124.dp), { loud[me.id] ?: 0f }, r.muted, true, r.sharing, true) }
        } else if (r.guests.size <= 1) {
            val g = r.guests.firstOrNull(); val waiting = r.call?.people?.firstOrNull { it.who.id != me.id }?.who ?: w.chats.firstOrNull { it.id == r.chat }?.takeIf { !it.group }?.other(me.id)
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                val who = g?.who ?: waiting
                if (who != null) { if (g == null) Pulse(hue(who.color), 176.dp) { Disc(who, 176.dp, Modifier.hat(true)) } else { Disc(who, 206.dp, Modifier.hat(true), loud = { loud[who.id] ?: 0f }, dim = !g.live, smooth = true); Spacer(Modifier.height(46.dp)) }; Text(who.name, style = ty.headlineLarge) }
                else { Text("Waiting for someone to join", style = ty.headlineMedium) }
                if (g?.muted == true) Text("Muted", style = ty.bodyLarge, color = C.Muted) else if (g != null && !g.live && r.since != null) Text("Reconnecting", style = ty.bodyLarge, color = C.Line)
            }
            Seat(me, 56.dp, Modifier.align(Alignment.BottomEnd).size(164.dp, 122.dp), { loud[me.id] ?: 0f }, r.muted, true, r.sharing, true)
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            val n = r.guests.size + 1; val cols = ceil(sqrt(n * 1.5)).toInt().coerceIn(2, 4); val rows = ceil(n / cols.toDouble()).toInt(); val h = (maxHeight - 14.dp * (rows - 1)) / rows; val d = minOf(h * 0.44f, 130.dp)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { (r.guests + Guest(me, true, r.muted, r.sharing)).chunked(cols).forEach { line -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) { line.forEach { g -> Seat(g.who, d, Modifier.width((this@BoxWithConstraints.maxWidth - 14.dp * (cols - 1)) / cols).height(h), { loud[g.who.id] ?: 0f }, g.muted, g.live, g.sharing, g.who.id == me.id) } } } }
        }
        Reveal(r.micTaken, Modifier.align(Alignment.TopCenter), Motion.show, Motion.hide) { Text("The game is using the mic, so nobody hears you. Close and reopen the game after the call starts.", style = ty.bodyLarge, color = C.Bg, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(C.Line).padding(horizontal = 18.dp, vertical = 10.dp)) }
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Round(if (r.muted) "Unmute" else "Mute", if (r.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (r.muted) C.Text else C.Raised, if (r.muted) C.Bg else C.Text, 70.dp) { Room.mute() }
        Round(if (r.sharing) "Stop sharing" else "Share game", if (r.sharing) Icons.AutoMirrored.Rounded.StopScreenShare else Icons.AutoMirrored.Rounded.ScreenShare, if (r.sharing) C.Line else C.Raised, if (r.sharing) C.Bg else C.Text, 70.dp, r.call != null) { if (r.sharing) Room.stopSharing() else onShare() }
        if (r.sharing) Round(if (r.gameSound) "Sound on" else "Sound off", if (r.gameSound) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, if (r.gameSound) C.Raised else C.Surface, C.Text, 70.dp) { Room.setGameSound(!r.gameSound) }
        else Round(Quality.of(s.quality).label, Icons.Rounded.HighQuality, C.Raised, C.Text, 70.dp) { Prefs.set { copy(quality = (quality + 1) % Quality.entries.size) } }
        Round("Leave", Icons.Rounded.CallEnd, C.End, C.Bg, 70.dp) { Room.hangUp() }
    }
}

@Composable
private fun Seat(p: Person, size: Dp, modifier: Modifier, loud: () -> Float, muted: Boolean, live: Boolean, sharing: Boolean, you: Boolean = false) = Box(modifier.arrive(p.id).clip(RoundedCornerShape(24.dp)).background(androidx.compose.ui.graphics.lerp(C.Stage, hue(p.color), 0.16f).copy(alpha = 0.78f)).edge(24.dp, hue(p.color)), contentAlignment = Alignment.Center) {
    Disc(p, size, Modifier.offset(y = (-10).dp), loud, dim = !live, smooth = true)
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp, start = 10.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) { if (muted) { Icon(Icons.Rounded.MicOff, "Muted", Modifier.size(16.dp), tint = C.End); Spacer(Modifier.width(5.dp)) }; if (sharing) { Icon(Icons.AutoMirrored.Rounded.ScreenShare, "Sharing", Modifier.size(16.dp), tint = C.Line); Spacer(Modifier.width(5.dp)) }; Text(if (you) "You" else p.name, style = ty.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/**
 * A shared screen. It takes nothing while the window is closed or minimized. [own] is the preview of your
 * own screen: full speed while you look at it, and a few pictures a second when something else is in front.
 */
@Composable
internal fun Shared(t: VideoTrack, egl: org.webrtc.EglBase? = Room.egl, own: Boolean = false) {
    val life = androidx.compose.ui.platform.LocalLifecycleOwner.current; var view by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    AndroidView({ c -> SurfaceViewRenderer(c).apply { init(egl?.eglBaseContext, null); setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT); setEnableHardwareScaler(true); view = this } }, Modifier.fillMaxSize(), onRelease = { v -> runCatching { t.removeSink(v) }; v.release() })
    DisposableEffect(view, life) {
        val v = view; var on = false
        fun fit(s: androidx.lifecycle.Lifecycle.State) { if (v == null) return; val see = s.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            if (own) { if (s.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) v.disableFpsReduction() else v.setFpsReduction(8f) }
            if (see != on) { on = see; runCatching { if (see) t.addSink(v) else t.removeSink(v) } } }
        val watch = androidx.lifecycle.LifecycleEventObserver { o, _ -> fit(o.lifecycle.currentState) }
        life.lifecycle.addObserver(watch); fit(life.lifecycle.currentState)
        onDispose { life.lifecycle.removeObserver(watch); if (on && v != null) runCatching { t.removeSink(v) } }
    }
}

/** Someone is calling. Covers everything, because it only lasts a few seconds. */
@Composable
fun Incoming(c: CallCard, busy: Boolean, live: Boolean = true) = Box(Modifier.fillMaxSize().background(C.Stage).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
    Scene(dim = 0.18f)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        c.caller?.let { Pulse(hue(it.color), 168.dp) { Disc(it, 168.dp, Modifier.hat(true)) }; Text(if (c.isGroup) c.group.orEmpty() else it.name, style = ty.headlineLarge.copy(fontSize = androidx.compose.ui.unit.TextUnit(40f, androidx.compose.ui.unit.TextUnitType.Sp))) ; Spacer(Modifier.height(6.dp)); Text(if (c.isGroup) "${it.name} started a group call" else "is calling you", style = ty.bodyLarge, color = C.Muted) }
        if (busy) Text("Accepting ends the call you're in.", style = ty.bodyMedium, color = C.Line, modifier = Modifier.padding(top = 8.dp)); Spacer(Modifier.height(36.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) { Round("Decline", Icons.Rounded.CallEnd, C.End, C.Bg, 92.dp) { if (live) Social.decline() }; Round("Accept", Icons.Rounded.Call, C.Answer, C.Bg, 92.dp) { if (live) Room.join(c) } }
    }
}
