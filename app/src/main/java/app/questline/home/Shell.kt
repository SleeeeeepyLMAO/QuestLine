package app.questline.home

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import app.questline.bt.Settings
import app.questline.net.Api
import app.questline.social.*
import app.questline.talk.Room
import app.questline.ui.*
import kotlinx.coroutines.delay

enum class Place(val label: String, val icon: ImageVector) { Friends("Friends", Icons.Rounded.Group), Chats("Chats", Icons.Rounded.ChatBubble), Calls("Calls", Icons.Rounded.Call), Play("Games", Icons.Rounded.SportsEsports), Phone("iPhone", Icons.Rounded.PhoneIphone), You("You", Icons.Rounded.Person), Dev("Developer", Icons.Rounded.Code) }

@Composable
fun Shell(place: Place, onPlace: (Place) -> Unit, chat: String?, onChat: (String?) -> Unit, s: Settings, popups: Boolean, onAllow: () -> Unit, onWindow: () -> Unit, onShare: () -> Unit, onMini: () -> Unit, phoneLive: Boolean, phoneOnly: Boolean, onPhoneOnly: (Boolean) -> Unit, phone: @Composable () -> Unit) {
    val session by Api.session.collectAsState(); val w by Social.world.collectAsState(); val known by Social.known.collectAsState(); val r by Room.ui.collectAsState(); val ring by Social.ringing.collectAsState(); val problem by Social.problem.collectAsState(); val trial by app.questline.dev.Trial.ui.collectAsState()
    var code by remember { mutableStateOf<String?>(null) }; var finish by remember { mutableStateOf(false) }; var small by remember { mutableStateOf(false) }; var add by remember { mutableStateOf(false) }; var group by remember { mutableStateOf(false) }; var to by remember { mutableStateOf<Talk?>(null) }
    LaunchedEffect(w.me?.color, session == null) { val t = w.me?.color ?: if (session == null) 0 else s.tint; C.Line = hue(t); if (t != s.tint) app.questline.bt.Prefs.set { copy(tint = t) } }
    LaunchedEffect(r.chat) { small = false }
    LaunchedEffect(problem) { if (problem != null) { delay(4500); Social.problem.value = null } }
    Surface(Modifier.fillMaxSize(), color = C.Bg, contentColor = C.Text) { Box(Modifier.fillMaxSize()) {
        when {
            session == null && phoneOnly -> Column(Modifier.fillMaxSize().padding(26.dp)) { Soft("Back to sign in", icon = Icons.Rounded.ArrowBackIosNew) { onPhoneOnly(false) }; Spacer(Modifier.height(12.dp)); Box(Modifier.weight(1f)) { phone() } }
            session == null -> { Welcome { code = it }; if (!app.questline.BuildConfig.STORE && !WindowInsets.isImeVisible) Box(Modifier.align(Alignment.BottomStart).padding(start = 36.dp, bottom = 18.dp)) { TextButton({ onPhoneOnly(true) }) { Icon(Icons.Rounded.PhoneIphone, null, tint = C.Muted); Spacer(Modifier.width(8.dp)); Text("Only connect my iPhone", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.width(8.dp)); Beta() } } }
            code != null -> CodeScreen(code!!) { code = null; finish = true }
            w.me == null && !known -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Line) }
            w.me == null -> MakeProfile()
            finish -> FinishProfile { finish = false }
            r.on && !small && !(trial.on && place == Place.Dev) -> InCall(r, w, onShare, onMini) { small = true }
            else -> Row(Modifier.fillMaxSize().glow(C.Line).imePadding()) {
                Column(Modifier.padding(start = 16.dp, top = 18.dp, bottom = 18.dp).width(106.dp).fillMaxHeight().clip(RoundedCornerShape(30.dp)).background(C.Surface.copy(alpha = 0.82f)).padding(8.dp)) {
                    Place.entries.filter { it != Place.Dev && (it != Place.Phone || !app.questline.BuildConfig.STORE) }.forEach { p -> if (p == Place.You) { Spacer(Modifier.weight(1f)); Mini(onMini) }; Stop(p, p == place || p == Place.You && place == Place.Dev, when (p) { Place.Chats -> w.chats.sumOf { it.unread }; Place.Friends -> w.asks.size; else -> 0 }, p == Place.Phone && phoneLive, w) { onPlace(p) }; Spacer(Modifier.height(6.dp)) }
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp, end = 26.dp, top = 24.dp, bottom = 22.dp)) {
                    AnimatedVisibility(r.on) { Row(Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Answer).clickable(role = Role.Button) { small = false }.padding(start = 20.dp, end = 8.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Call, null, tint = C.Bg); Spacer(Modifier.width(14.dp)); val now = rememberNow(1000); Text(r.title + (r.since?.let { ", " + clock((now - it).coerceAtLeast(0) / 1000) } ?: ""), style = ty.titleMedium, color = C.Bg, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Dot(if (r.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (r.muted) "Unmute" else "Mute", 46.dp, C.Bg) { Room.mute() }; Spacer(Modifier.width(8.dp)); Dot(Icons.Rounded.CallEnd, "Leave", 46.dp, C.Bg, C.End) { Room.hangUp() } } }
                    AnimatedVisibility(!popups) { Row(Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Raised).padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.NotificationsOff, null, tint = C.End); Spacer(Modifier.width(14.dp)); Text("Your Quest is blocking QuestLine's pop-ups", style = ty.titleMedium, modifier = Modifier.weight(1f)); Soft("Allow", color = C.Surface, onClick = onAllow) } }
                    AnimatedContent(place, Modifier.weight(1f).fillMaxWidth(), label = "place", transitionSpec = { val d = if (targetState.ordinal > initialState.ordinal) 1 else -1; (fadeIn(tween(180)) + slideInVertically(tween(280)) { d * it / 28 }) togetherWith fadeOut(tween(90)) using SizeTransform(false) }) { p -> when (p) {
                        Place.Friends -> Friends(w, { onChat(it); onPlace(Place.Chats) }, { add = true }, { to = null; group = true })
                        Place.Chats -> Chats(w, chat, onChat) { to = it; group = true }
                        Place.Calls -> Past(w) { onChat(it); onPlace(Place.Chats) }
                        Place.Play -> Play(w)
                        Place.Phone -> phone()
                        Place.You -> You(w, s, popups, onAllow, onWindow) { onPlace(Place.Dev) }
                        Place.Dev -> Developer(w, s, { onPlace(Place.You) }, { onPlace(Place.Friends) }) { onChat(it); onPlace(Place.Chats) }
                    } }
                }
            }
        }
        if (add) AddFriend(w) { add = false }
        if (group) MakeGroup(w, to, { group = false }) { if (it.isNotEmpty()) { onChat(it); onPlace(Place.Chats) } }
        ring?.let { Incoming(it, r.on) }
        AnimatedVisibility(problem != null, Modifier.align(Alignment.TopCenter).padding(top = 18.dp), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) { var last by remember { mutableStateOf("") }; problem?.let { last = it }; Text(last, style = ty.titleMedium, color = C.Bg, modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(C.Text).padding(horizontal = 22.dp, vertical = 14.dp)) }
    } }
}

@Composable
private fun Stop(p: Place, on: Boolean, n: Int, live: Boolean, w: World, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }; val bg by animateColorAsState(if (on) C.Raised else C.Bg, tween(180), label = "stop")
    Column(Modifier.fillMaxWidth().touch(i).clip(RoundedCornerShape(22.dp)).background(if (on) hovered(bg, i) else Color.Transparent).selectable(on, i, ripple(), role = Role.Tab, onClick = onClick).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box { if (p == Place.You && w.me != null) Disc(w.me.person, 32.dp) else Icon(p.icon, null, Modifier.size(28.dp), tint = if (on) C.Line else C.Muted)
            if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset(16.dp, (-7).dp)) { Count(n) } else if (live) Box(Modifier.align(Alignment.TopEnd).offset(5.dp, (-2).dp).size(11.dp).clip(CircleShape).background(C.Answer)) }
        Spacer(Modifier.height(5.dp)); Text(p.label, style = ty.bodySmall, color = if (on) C.Text else C.Muted, maxLines = 1); if (p == Place.Phone) { Spacer(Modifier.height(3.dp)); Beta() }
    }
}

/** Opens the small window you can keep next to a game. */
@Composable
private fun Mini(onClick: () -> Unit) { val i = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().touch(i).clip(RoundedCornerShape(22.dp)).clickable(i, ripple(), role = Role.Button, onClickLabel = "Open the small window", onClick = onClick).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Rounded.PictureInPictureAlt, null, Modifier.size(26.dp), tint = C.Muted); Spacer(Modifier.height(4.dp)); Text("In game", style = ty.bodySmall, color = C.Muted, maxLines = 1) } }
