package app.questline.home

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.BuildConfig
import app.questline.bt.*
import app.questline.net.Api
import app.questline.net.Line
import app.questline.social.*
import app.questline.talk.Quality
import app.questline.talk.Room
import app.questline.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun Past(w: World, onChat: (String) -> Unit) = Column(Modifier.fillMaxSize()) {
    Title("Calls"); Spacer(Modifier.height(16.dp)); w.calls.filter { it.id != Room.ui.value.call?.id }.forEach { Going(it, w) }
    if (w.past.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Empty("No calls yet", "Press the green button on a friend to call them.") }
    else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { items(w.past, { it.id }) { p -> val c = w.chats.firstOrNull { it.id == p.chat }; val lost = !p.mine && !p.answered || p.state == "missed"
        Row(Modifier.fillMaxWidth().animateItem(Motion.base(), Motion.slow(), Motion.quick()).clip(RoundedCornerShape(22.dp)).glass(22.dp, C.Surface).padding(horizontal = 16.dp).heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically) {
            if (c != null) TalkDisc(c, w.me?.id, 48.dp); Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) { Text(c?.title(w.me?.id) ?: "A chat you left", style = ty.titleMedium, color = if (lost) C.End else C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (p.state == "declined") "Declined" else if (lost) "Missed" else if (!p.answered) "No answer" else (if (p.mine) "You called" else "They called") + (p.seconds?.let { ", " + clock(it.toLong()) } ?: ""), style = ty.bodyMedium, color = C.Muted) }
            Text(short(ms(p.at)), style = ty.bodyMedium, color = C.Muted); if (c != null) { Spacer(Modifier.width(16.dp)); Dot(Icons.Rounded.ChatBubble, "Open chat", 48.dp) { onChat(c.id) }; Spacer(Modifier.width(10.dp)); Dot(Icons.Rounded.Call, "Call again", 48.dp, C.Answer, C.Bg) { Room.start(c.id, c.title(w.me?.id)) } } } } }
}

@Composable
internal fun Block(title: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().trim(title.length, 26.dp).clip(RoundedCornerShape(26.dp)).glass(26.dp, C.Surface).padding(horizontal = 24.dp, vertical = 20.dp)) { Text(title, style = ty.headlineMedium); Spacer(Modifier.height(10.dp)); content() }
/** Every theme as a small picture of itself. The first one follows the calendar. */
@Composable
private fun Looks(saved: Int) = FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    (listOf(-1) + listOf(Look.Christmas, Look.Winter, Look.Spring, Look.Summer, Look.Fall, Look.Classic).map { it.ordinal }).forEach { k ->
        val look = Look.pick(k); val on = k == saved || k == -1 && saved !in Look.entries.indices; val i = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }; val rim by shade(if (on) C.Line else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f))
        Box(Modifier.size(172.dp, 108.dp).touch(i).clip(RoundedCornerShape(20.dp)).background(androidx.compose.ui.graphics.Color(look.solid)).border(if (on) 3.dp else 1.dp, rim, RoundedCornerShape(20.dp)).selectable(on, i, ripple(), role = Role.RadioButton) { Prefs.set { copy(look = k) } }) {
            look.art?.let { Image(androidx.compose.ui.res.painterResource(it), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.BottomCenter) }
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.45f to androidx.compose.ui.graphics.Color.Transparent, 1f to androidx.compose.ui.graphics.Color(look.bg).copy(alpha = 0.88f))))
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp, vertical = 10.dp)) { Text(if (k == -1) "Automatic" else look.label, style = ty.titleMedium, maxLines = 1); if (k == -1) Text("Now ${look.label}", style = ty.bodySmall, color = C.Muted, maxLines = 1) }
            if (on) Icon(Icons.Rounded.CheckCircle, "Chosen", Modifier.align(Alignment.TopEnd).padding(10.dp).size(24.dp), tint = C.Line)
        }
    }
}
private fun day(s: String) = DateTimeFormatter.ofPattern("MMMM d").format(Instant.ofEpochMilli(ms(s)).atZone(ZoneId.systemDefault()))

@Composable
fun You(w: World, s: Settings, popups: Boolean, onAllow: () -> Unit, onWindow: () -> Unit, onDev: () -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val now = System.currentTimeMillis(); val me = w.me; var said by remember { mutableStateOf<String?>(null) }; var code by remember { mutableStateOf<String?>(null) }; var bye by remember { mutableStateOf(false) }; var report by remember { mutableStateOf(false) }
    fun run(ok: String, what: suspend () -> Unit) { scope.launch { said = Social.attempt { what() } ?: ok } }
    Title("You")
    if (me != null) Block("Profile") {
        var name by remember(me.name) { mutableStateOf(me.name) }; var user by remember(me.username) { mutableStateOf(me.username) }; val nameWait = me.nameFree?.takeIf { ms(it) > now }; val userWait = me.usernameFree?.takeIf { ms(it) > now }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            var photo by remember { mutableStateOf(false) }; if (photo) androidx.compose.ui.window.Dialog({ photo = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { PhotoSheet(me.photo) { photo = false } }
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Disc(me.person.copy(name = name.ifBlank { me.name }), 132.dp, Modifier.padding(6.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable { photo = true }); Spacer(Modifier.height(12.dp)); Soft(if (me.photo == null) "Add picture" else "Change picture", icon = Icons.Rounded.PhotoCamera) { photo = true } }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Field(name, "Display name", { name = it }, Modifier.weight(1f), max = 32); if (name.isNotBlank() && name.trim() != me.name) { Spacer(Modifier.width(12.dp)); Big("Save", enabled = nameWait == null) { run("Display name changed.") { Api.rpc("rename_me") { put("name", name.trim()) } } } } }
                Text(if (nameWait != null) "You can change this again on ${day(nameWait)}." else "You can change this every 7 days.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { Field(user, "Username", { user = it.lowercase().filter { x -> x in 'a'..'z' || x in '0'..'9' || x == '_' || x == '.' } }, Modifier.weight(1f), max = 20, lead = "@"); if (user.length >= 3 && user != me.username) { Spacer(Modifier.width(12.dp)); Big("Save", enabled = userWait == null) { run("Username changed.") { Api.rpc("change_username") { put("username", user) } } } } }
                Text(if (userWait != null) "You can change this again on ${day(userWait)}." else "You can change this every 30 days.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                Swatches(me.color) { i -> run("Color changed.") { Api.rpc("set_color") { put("color", i) } } }
            }
        }
        val told = rememberLast(said); Reveal(said != null) { Text(told.orEmpty(), style = ty.bodyLarge, color = C.Line, modifier = Modifier.padding(top = 14.dp)) }
    }
    Block("Theme") {
        Looks(s.look); Spacer(Modifier.height(8.dp))
        Toggle("Moving picture", "Snow, petals, fireflies or leaves drifting behind the app. It stops when the window is closed.", s.moving) { Prefs.set { copy(moving = it) } }
        Toggle("Decorations", "Snow on the buttons, hats at Christmas, flowers and leaves.", s.deco) { Prefs.set { copy(deco = it) } }
    }
    Block("Pop-ups") {
        val meta by Pop.meta.collectAsState(); var wait by remember { mutableIntStateOf(0) }
        Toggle("Quiet mode", "No pop-ups, ringing or vibration. Everything still arrives here.", s.quiet) { Prefs.set { copy(quiet = it) } }
        Toggle("Calls", null, s.callPopups, !s.quiet) { Prefs.set { copy(callPopups = it) } }; Toggle("Messages", null, s.textPopups, !s.quiet) { Prefs.set { copy(textPopups = it) } }
        Toggle("Hide what they say", "Shows who it's from, not the message. Good for recording or casting.", s.hideWords, !s.quiet) { Prefs.set { copy(hideWords = it) } }
        Toggle("Plain message as a backup", "Used when Meta's pop-up doesn't work.", s.backup, !s.quiet) { Prefs.set { copy(backup = it) } }
        Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!popups) Big("Allow pop-ups", onClick = onAllow)
            Soft(if (wait > 0) "Pop-up in $wait" else "Send a test in 10 seconds", icon = Icons.Rounded.NotificationsActive, enabled = wait == 0) { val app = c.applicationContext; android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Pop.test(app) }, 10_000); scope.launch { for (i in 10 downTo 1) { wait = i; delay(1000) }; wait = 0 } }
            Text(if (wait > 0) "Open a game and wait for it." else "Meta's pop-ups: $meta", style = ty.bodyMedium, color = C.Muted) }
    }
    Block("Games") {
        Toggle("Show friends what I'm playing", "Only friends see it, and only while the headset is on.", s.showGame) { Prefs.set { copy(showGame = it) }; Games.changed() }
        Toggle("Tell me when a friend starts a game", null, s.gamePopups, !s.quiet) { Prefs.set { copy(gamePopups = it) } }
        if (!BuildConfig.STORE) Toggle("Notice games by itself", if (Games.allowed(c)) "On. You can switch it off in Android's Usage access page." else "Needs Usage access. Without it, only games started from the Games page show.", Games.allowed(c)) { Games.askAccess(c) }
    }
    Block("In game window") {
        Toggle("Open it when a game starts", "The small window with your friends and your call. Close it once and it stays away until the next game.", s.miniOn) { Prefs.set { copy(miniOn = it) } }
        if (!BuildConfig.STORE) { Toggle("Show the call over your game", if (Keep.canOverlay(c)) "A card with who's talking, for a few seconds when something changes. You keep your controllers." else "Needs Android's permission to show over other apps.", s.overlay && Keep.canOverlay(c)) { if (it && !Keep.canOverlay(c)) onWindow() else { Prefs.set { copy(overlay = it, overlayTouch = false) }; if (!it) Over.hide() } }
            if (s.overlay) Toggle("Keep the card there", "For the whole game, instead of a few seconds.", s.overlayStays) { Prefs.set { copy(overlayStays = it) } } }
        Toggle("Mute with the volume buttons", "In a call, press volume down, then up. A low sound means you're muted, a high one means they hear you.", s.knob) { Prefs.set { copy(knob = it) } }
    }
    Block("Screen sharing") {
        Quality.entries.forEachIndexed { i, q -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).selectable(i == s.quality, role = Role.RadioButton) { Prefs.set { copy(quality = i) } }.heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(i == s.quality, null, colors = RadioButtonDefaults.colors(selectedColor = C.Line, unselectedColor = C.Muted)); Spacer(Modifier.width(14.dp)); Column { Text(q.label, style = ty.titleMedium); Text(when (q) { Quality.Smooth -> "720p, up to 72 pictures a second. Best for fast games."; Quality.Balanced -> "900p, about 36 a second."; Quality.Sharp -> "1080p, about 36 a second. Needs strong Wi-Fi." }, style = ty.bodyMedium, color = C.Muted) } } }
    }
    Block("Sound and vibration") {
        Toggle("Ring for calls", null, s.ring) { Prefs.set { copy(ring = it) } }
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Volume", style = ty.titleMedium, modifier = Modifier.width(92.dp)); Slider(s.ringVolume.toFloat(), { v -> Prefs.set { copy(ringVolume = v.toInt()) } }, Modifier.weight(1f), s.ring, 1f..10f, 8, colors = SliderDefaults.colors(thumbColor = C.Line, activeTrackColor = C.Line, inactiveTrackColor = C.Raised, activeTickColor = C.Line, inactiveTickColor = C.Raised)); Spacer(Modifier.width(18.dp)); var on by remember { mutableStateOf(false) }; LaunchedEffect(on) { if (on) { Ringer.start(s.ringVolume); delay(2500); Ringer.stop(); on = false } }; Soft("Listen", icon = Icons.Rounded.VolumeUp, enabled = s.ring && !on) { on = true } }
        val n = remember { Buzz.count(c) }; Toggle("Vibrate", if (n > 0) "Once for a message, on and off for a call. If nothing shakes, your Quest is keeping the motors to itself." else "This headset doesn't let apps reach the controllers' motors yet.", s.buzz, n > 0) { Prefs.set { copy(buzz = it) } }
        if (n > 0) Soft("Try it") { Buzz.once(c) }
    }
    if (w.blocked.isNotEmpty()) Block("Blocked people") { w.blocked.forEach { p -> Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) { Disc(p, 42.dp); Spacer(Modifier.width(14.dp)); Text(p.name, style = ty.titleMedium, modifier = Modifier.weight(1f)); Soft("Unblock") { Social.block(p, false) } } } }
    Block("Account") {
        code?.let { Text(it, style = ty.headlineMedium, color = C.Line); Text("Your old code no longer works. Save this one.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Soft("New recovery code", icon = Icons.Rounded.Key) { scope.launch { said = Social.attempt(false) { code = Api.newCode() } } }; Soft("Sign out", icon = Icons.Rounded.Logout) { scope.launch { Api.signOut() } }; Soft(if (report) "Hide report" else "Connection report", icon = Icons.Rounded.Troubleshoot) { report = !report }
            if (!bye) Soft("Delete account", icon = Icons.Rounded.Delete) { bye = true } else { Big("Delete everything for good", C.End) { run("Account deleted.") { Api.deleteAccount() } }; Soft("Keep it") { bye = false } } }
        if (report) { val up by Line.up.collectAsState(); val meta by Pop.meta.collectAsState(); val phone by Phone.ui.collectAsState(); val lines = phone.log
            Column(Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Bg).padding(18.dp)) { Text("Server: ${if (up) "connected" else "not connected"}\nMeta pop-ups: $meta\nAndroid pop-ups: ${Alerts.state(c)}\nVibration motors: ${Buzz.count(c)}\nGames found: ${Games.mine.value.size}, open: ${Games.now.value?.name ?: "none"}, usage access: ${Games.allowed(c)}\nHorizon OS / Android: ${android.os.Build.DISPLAY}, ${android.os.Build.VERSION.SDK_INT}\n\n" + lines.takeLast(16).joinToString("\n"), style = ty.bodySmall) } }
        Spacer(Modifier.height(14.dp)); Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) { Page("Help", "support"); Page("Rules", "terms"); Page("Privacy", "privacy") }; Spacer(Modifier.height(6.dp)); Text("Calls go straight between headsets. Messages are stored on QuestLine's server so they reach every group member.", style = ty.bodyMedium, color = C.Muted)
        var taps by remember { mutableIntStateOf(0) }; Spacer(Modifier.height(10.dp)); Row(verticalAlignment = Alignment.CenterVertically) {
            Text("QuestLine ${BuildConfig.VERSION_NAME}" + if (taps in 3..6) ", ${7 - taps} more" else "", style = ty.titleMedium, color = C.Muted, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { if (s.dev) onDev() else if (++taps >= 7) { taps = 0; Prefs.set { copy(dev = true) }; onDev() } }.padding(vertical = 10.dp, horizontal = 4.dp))
            if (s.dev) { Spacer(Modifier.width(18.dp)); Soft("Developer", icon = Icons.Rounded.Code) { onDev() } } }
    }
}
