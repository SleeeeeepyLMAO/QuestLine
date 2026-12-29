package app.questline.home

import androidx.compose.animation.*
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

enum class Place(val label: String, val icon: ImageVector) { Friends("Friends", Icons.Rounded.Group), Chats("Chats", Icons.Rounded.ChatBubble), Community("Rooms", Icons.Rounded.Forum), Calls("Calls", Icons.Rounded.Call), Play("Games", Icons.Rounded.SportsEsports), Phone("iPhone", Icons.Rounded.PhoneIphone), You("You", Icons.Rounded.Person), Dev("Developer", Icons.Rounded.Code) }

@Composable
fun Shell(place: Place, onPlace: (Place) -> Unit, chat: String?, onChat: (String?) -> Unit, s: Settings, popups: Boolean, onAllow: () -> Unit, onWindow: () -> Unit, onShare: () -> Unit, onMini: () -> Unit, phoneLive: Boolean, phoneOnly: Boolean, onPhoneOnly: (Boolean) -> Unit, phone: @Composable () -> Unit) {
    val session by Api.session.collectAsState(); val w by Social.world.collectAsState(); val known by Social.known.collectAsState(); val r by Room.ui.collectAsState(); val ring by Social.ringing.collectAsState(); val problem by Social.problem.collectAsState(); val trial by app.questline.dev.Trial.ui.collectAsState()
    var code by remember { mutableStateOf<String?>(null) }; var finish by remember { mutableStateOf(false) }; var small by remember { mutableStateOf(false) }; var add by remember { mutableStateOf(false) }; var group by remember { mutableStateOf(false) }; var to by remember { mutableStateOf<Talk?>(null) }
    LaunchedEffect(w.me?.color, session == null) { val t = w.me?.color ?: if (session == null) 0 else s.tint; C.Mine = hue(t); if (t != s.tint) app.questline.bt.Prefs.set { copy(tint = t) } }
    // A voice channel stays in the background, so you can keep reading while you talk.
    LaunchedEffect(r.chat, r.voice) { small = r.voice }
    LaunchedEffect(problem) { if (problem != null) { delay(4500); Social.problem.value = null } }
    Surface(Modifier.fillMaxSize(), color = C.Bg, contentColor = C.Text) { Box(Modifier.fillMaxSize()) {
        val stage = when { session == null && phoneOnly -> 0; session == null -> 1; code != null -> 2; w.me == null && !known -> 3; w.me == null -> 4; finish -> 5; r.on && !small && !(trial.on && place == Place.Dev) -> 6; else -> 7 }; val step = travel()
        val dark by androidx.compose.animation.core.animateFloatAsState(if (stage == 6) 0.52f else 0f, Motion.slow(), label = "dark"); Scene(move = s.moving, dim = dark, many = if (stage == 6) 30 else 64, lights = s.deco && stage != 6)
        Box(Modifier.fillMaxSize()) { when (stage) {
            0 -> Column(Modifier.fillMaxSize().padding(26.dp)) { Soft("Back to sign in", icon = Icons.Rounded.ArrowBackIosNew) { onPhoneOnly(false) }; Spacer(Modifier.height(12.dp)); Box(Modifier.weight(1f)) { phone() } }
            1 -> { Welcome { code = it }; if (!app.questline.BuildConfig.STORE && !WindowInsets.isImeVisible) Box(Modifier.align(Alignment.BottomStart).padding(start = 36.dp, bottom = 18.dp)) { TextButton({ onPhoneOnly(true) }) { Icon(Icons.Rounded.PhoneIphone, null, tint = C.Muted); Spacer(Modifier.width(8.dp)); Text("Only connect my iPhone", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.width(8.dp)); Beta() } } }
            2 -> CodeScreen(code.orEmpty()) { code = null; finish = true }
            3 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Line) }
            4 -> MakeProfile()
            5 -> FinishProfile { finish = false }
            6 -> InCall(r, w, onShare, onMini) { small = true }
            else -> Row(Modifier.fillMaxSize().imePadding()) {
                Column(Modifier.padding(start = 16.dp, top = 18.dp, bottom = 18.dp).width(106.dp).fillMaxHeight().trim(3, 30.dp).clip(RoundedCornerShape(30.dp)).glass(30.dp).padding(8.dp)) {
                    Place.entries.filter { it != Place.Dev && (it != Place.Phone || !app.questline.BuildConfig.STORE) }.forEach { p -> if (p == Place.You) { Spacer(Modifier.weight(1f)); Mini(onMini) }; Stop(p, p == place || p == Place.You && place == Place.Dev, when (p) { Place.Chats -> w.chats.sumOf { it.unread }; Place.Friends -> w.asks.size; Place.Community -> w.communities.sumOf { it.unread }; else -> 0 }, p == Place.Phone && phoneLive, w) { onPlace(p) }; Spacer(Modifier.height(4.dp)) }
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp, end = 26.dp, top = 24.dp, bottom = 22.dp)) {
                    Reveal(r.on && !(r.voice && place == Place.Community)) { Row(Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Answer).clickable(role = Role.Button) { small = false }.padding(start = 20.dp, end = 8.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Call, null, tint = C.Bg); Spacer(Modifier.width(14.dp)); CallTime(r.since, "", if (r.since != null) r.title + ", " else r.title, Modifier.weight(1f), ty.titleMedium, C.Bg); Dot(if (r.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (r.muted) "Unmute" else "Mute", 46.dp, C.Bg) { Room.mute() }; Spacer(Modifier.width(8.dp)); Dot(Icons.Rounded.CallEnd, "Leave", 46.dp, C.Bg, C.End) { Room.hangUp() } } }
                    Reveal(!popups) { Row(Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).glass(22.dp, C.Raised).padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.NotificationsOff, null, tint = C.End); Spacer(Modifier.width(14.dp)); Text("Your Quest is blocking QuestLine's pop-ups", style = ty.titleMedium, modifier = Modifier.weight(1f)); Soft("Allow", color = C.Surface, onClick = onAllow) } }
                    AnimatedContent(place, Modifier.weight(1f).fillMaxWidth(), label = "place", transitionSpec = { val d = if (targetState.ordinal > initialState.ordinal) 1 else -1; Motion.page(d * step) using SizeTransform(false) }) { p -> when (p) {
                        Place.Friends -> Friends(w, { onChat(it); onPlace(Place.Chats) }, { add = true }, { to = null; group = true })
                        Place.Chats -> Chats(w, chat, onChat) { to = it; group = true }
                        Place.Community -> Communities(w) { onChat(it); onPlace(Place.Chats) }
                        Place.Calls -> Past(w) { onChat(it); onPlace(Place.Chats) }
                        Place.Play -> Play(w)
                        Place.Phone -> phone()
                        Place.You -> You(w, s, popups, onAllow, onWindow) { onPlace(Place.Dev) }
                        Place.Dev -> Developer(w, s, { onPlace(Place.You) }, { onPlace(Place.Friends) }) { onChat(it); onPlace(Place.Chats) }
                    } }
                }
            }
        } }
        Here.invite?.let { code -> androidx.compose.ui.window.Dialog({ Here.invite = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Invited(code, { Here.invite = null; onPlace(Place.Community) }) { Here.invite = null } } }
        Reveal(add, enter = EnterTransition.None, exit = fadeOut(Motion.quick())) { AddFriend(w) { add = false } }
        Reveal(group, enter = EnterTransition.None, exit = fadeOut(Motion.quick())) { MakeGroup(w, to, { group = false }) { if (it.isNotEmpty()) { onChat(it); onPlace(Place.Chats) } } }
        val caller = rememberLast(ring); Reveal(ring != null, enter = fadeIn(Motion.base()), exit = fadeOut(Motion.quick())) { caller?.let { Incoming(it, r.on, ring != null) } }
        AnimatedVisibility(problem != null, Modifier.align(Alignment.TopCenter).padding(top = 18.dp), enter = slideInVertically(Motion.slow()) { -it / 2 } + fadeIn(Motion.base()), exit = slideOutVertically(Motion.base()) { -it / 2 } + fadeOut(Motion.quick())) { var last by remember { mutableStateOf("") }; problem?.let { last = it }; Text(last, style = ty.titleMedium, color = C.Bg, modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(C.Text).padding(horizontal = 22.dp, vertical = 14.dp)) }
    } }
}

@Composable
private fun Stop(p: Place, on: Boolean, n: Int, live: Boolean, w: World, onClick: () -> Unit) {
    val i = remember { MutableInteractionSource() }; val fill = lit(if (on) C.Line else C.Line.copy(alpha = 0f), i, on); val ink by shade(if (on) C.Bg else C.Muted); val word by shade(if (on) C.Bg else C.Muted); val count = rememberLast(n.takeIf { it > 0 }) ?: 0
    Column(Modifier.fillMaxWidth().touch(i).gloss(fill, 22.dp, if (on) 0.7f else 0f).clip(RoundedCornerShape(22.dp)).selectable(on, i, ripple(), role = Role.Tab, onClick = onClick).padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box { if (p == Place.You && w.me != null) Disc(w.me.person, 32.dp) else Icon(p.icon, null, Modifier.size(28.dp), tint = ink)
            Reveal(n > 0, Modifier.align(Alignment.TopEnd).offset(16.dp, (-7).dp), fadeIn(Motion.base()), Motion.hide) { Count(count) }; Reveal(n == 0 && live, Modifier.align(Alignment.TopEnd).offset(5.dp, (-2).dp), Motion.show, Motion.hide) { Box(Modifier.size(11.dp).clip(CircleShape).background(C.Answer)) } }
        Spacer(Modifier.height(4.dp)); Text(p.label, style = ty.bodySmall, color = word, maxLines = 1); if (p == Place.Phone) { Spacer(Modifier.height(3.dp)); Beta() }
    }
}

/** Opens the small window you can keep next to a game. */
@Composable
private fun Mini(onClick: () -> Unit) { val i = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().touch(i).clip(RoundedCornerShape(22.dp)).clickable(i, ripple(), role = Role.Button, onClickLabel = "Open the small window", onClick = onClick).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Rounded.PictureInPictureAlt, null, Modifier.size(26.dp), tint = C.Muted); Spacer(Modifier.height(4.dp)); Text("In game", style = ty.bodySmall, color = C.Muted, maxLines = 1) } }
