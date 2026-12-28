package app.questline.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.questline.net.Api
import app.questline.net.Server
import app.questline.social.Person
import app.questline.social.Social
import app.questline.ui.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put
import kotlin.math.sin

/** A few friends mid-conversation. Shows what the app is before you read a word. */
@Composable
fun Crowd(modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "crowd").animateFloat(0f, 6.2832f, infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "talk")
    Box(modifier.size(430.dp, 330.dp)) {
        listOf(Triple(Person("1", name = "Q", color = 0), 176, 120 to 70), Triple(Person("2", name = "M", color = 2), 118, 4 to 22), Triple(Person("3", name = "J", color = 4), 104, 306 to 4), Triple(Person("4", name = "S", color = 1), 92, 34 to 206), Triple(Person("5", name = "K", color = 3), 122, 292 to 186)).forEachIndexed { i, (p, size, at) ->
            Disc(p, size.dp, Modifier.offset(at.first.dp, at.second.dp).graphicsLayer { translationY = sin(t + i * 1.7f) * 5.dp.toPx() }, loud = { val v = sin(t * (2 + i % 3) + i * 2.1f); if (sin(t + i * 1.26f) > 0.25f) (v * v * 0.8f) else 0f })
        }
    }
}

@Composable
fun Welcome(onCode: (String) -> Unit) = Row(Modifier.fillMaxSize().background(C.Bg).padding(horizontal = 44.dp, vertical = 28.dp).imePadding(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(48.dp)) {
    Column(Modifier.weight(1f)) {
        if (!WindowInsets.isImeVisible) { Crowd(); Spacer(Modifier.height(26.dp)) }
        Text("Call your friends\nfrom inside any game", style = ty.headlineLarge.copy(fontSize = 38.sp, lineHeight = 45.sp)); Spacer(Modifier.height(10.dp))
        Text("Talk, text and show them what you're playing.", style = ty.bodyLarge, color = C.Muted)
    }
    var new by remember { mutableStateOf(true) }; var name by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }; var code by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope(); val c = LocalContext.current; val at by Server.now.collectAsState()
    val others by produceState(emptyList<String>(), at) { if (at.ready) value = Api.others() }
    fun go() {
        if (busy || name.isBlank() || pass.isBlank()) return
        busy = true; wrong = null
        scope.launch {
            Server.refresh()
            wrong = Social.attempt(false) { val r = Api.enter(if (code != null) "recover" else if (new) "signup" else "signin") { put("username", name.trim()); put("password", pass); code?.let { put("code", it) }; if (new && code == null) put("name", name.trim()) }; if (r != null) onCode(r); Social.begin() }
            busy = false
        }
    }
    Column(Modifier.width(430.dp).verticalScroll(rememberScrollState()).clip(RoundedCornerShape(30.dp)).background(C.Surface).padding(28.dp)) {
        if (code == null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Bg).padding(5.dp)) { listOf(true to "Create account", false to "Sign in").forEach { (v, label) ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).paint(shade(if (new == v) C.Raised else C.Bg)).selectable(new == v, role = Role.Tab) { new = v; wrong = null }.heightIn(min = 50.dp), contentAlignment = Alignment.Center) { Text(label, style = ty.titleMedium, color = if (new == v) C.Text else C.Muted) } } }
        else { Text("Get back in", style = ty.headlineMedium); Spacer(Modifier.height(4.dp)); Text("Use the recovery code you saved when you made your account.", style = ty.bodyMedium, color = C.Muted) }
        Spacer(Modifier.height(18.dp))
        Field(name, "Username", { name = it.lowercase().filter { x -> x in 'a'..'z' || x in '0'..'9' || x == '_' || x == '.' } }, max = 20, done = ImeAction.Next)
        code?.let { Spacer(Modifier.height(10.dp)); Field(it, "Recovery code", { v -> code = v.uppercase() }, max = 24, done = ImeAction.Next) }
        Spacer(Modifier.height(10.dp)); Field(pass, if (code != null) "New password" else "Password", { pass = it }, secret = true, max = 72, onDone = ::go)
        val oops = rememberLast(wrong); Reveal(wrong != null) { Text(oops.orEmpty(), style = ty.bodyMedium, color = C.End, modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(16.dp))
        Wide(if (busy) "One moment" else if (code != null) "Save new password" else if (new) "Create account" else "Sign in", enabled = !busy && name.length >= 3 && pass.length >= (if (new) 8 else 1)) { go() }
        if (!new || code != null) { Spacer(Modifier.height(4.dp)); TextButton({ code = if (code == null) "" else null; wrong = null }) { Text(if (code == null) "Forgot your password?" else "Back to sign in", style = ty.bodyMedium, color = C.Line) } }
        else Text("Your password needs at least 8 characters.", style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(top = 10.dp))
        if (others.isNotEmpty() && code == null) {
            Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { HorizontalDivider(Modifier.weight(1f), color = C.Raised); Text("or", Modifier.padding(horizontal = 14.dp), style = ty.bodyMedium, color = C.Muted); HorizontalDivider(Modifier.weight(1f), color = C.Raised) }
            others.forEach { p -> Soft("Continue with " + when (p) { "google" -> "Google"; "azure" -> "Microsoft"; else -> "Discord" }, Modifier.fillMaxWidth().padding(bottom = 10.dp)) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Api.startWith(p)))) }.onFailure { wrong = "The headset's browser didn't open." } } }
        }
        if (!at.ready) { Spacer(Modifier.height(12.dp)); Text("QuestLine's server isn't switched on yet. The iPhone part works without an account.", style = ty.bodyMedium, color = C.Line) }
        if (new && code == null) { Spacer(Modifier.height(10.dp)); Text("QuestLine is for people 13 and older. By making an account you agree to the rules.", style = ty.bodySmall, color = C.Muted); Row { Page("Rules", "terms"); Spacer(Modifier.width(18.dp)); Page("Privacy", "privacy") } }
    }
}

@Composable
fun Wide(text: String, enabled: Boolean = true, onClick: () -> Unit) { Box(Modifier.fillMaxWidth()) { val i = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(18.dp) }; val fill = lit(if (enabled) C.Line else C.Raised, i, enabled); val ink by shade(if (enabled) C.Bg else C.Muted)
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 60.dp).touch(i).paint(fill, shape), enabled, shape, clearButton(ink), elevation = null, interactionSource = i) { Text(text, style = ty.labelLarge) } } }

/** Shown once. There's no email to fall back on, so this is the only spare key. */
@Composable
fun CodeScreen(code: String, onDone: () -> Unit) = Box(Modifier.fillMaxSize().background(C.Bg).padding(28.dp), contentAlignment = Alignment.Center) {
    val c = LocalContext.current; var copied by remember { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 600.dp).clip(RoundedCornerShape(30.dp)).background(C.Surface).padding(34.dp)) {
        Text("Save your recovery code", style = ty.headlineLarge); Spacer(Modifier.height(10.dp))
        Text("If you forget your password, this code is the only way back into your account. Take a picture of it or write it down.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Bg).padding(vertical = 24.dp), contentAlignment = Alignment.Center) { Text(code, style = ty.headlineLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.sp), color = C.Line) }
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Big("I saved it", onClick = onDone); Soft(if (copied) "Copied" else "Copy", icon = Icons.Rounded.ContentCopy) { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QuestLine recovery code", code)); copied = true } }
    }
}

@Composable
fun Swatches(on: Int, onPick: (Int) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Hues.indices.forEach { i ->
    Box(Modifier.size(48.dp).clip(CircleShape).then(if (i == on) Modifier.border(3.dp, C.Text, CircleShape) else Modifier).padding(6.dp).clip(CircleShape).background(hue(i)).selectable(i == on, role = Role.RadioButton) { onPick(i) }.semantics { contentDescription = HueNames[i] }) } }

/** For people who came in with Google or Microsoft and have no username yet. */
@Composable
fun MakeProfile() = Box(Modifier.fillMaxSize().background(C.Bg).padding(28.dp).imePadding(), contentAlignment = Alignment.Center) {
    var user by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }; var color by remember { mutableIntStateOf((0..7).random()) }; var wrong by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    Row(Modifier.widthIn(max = 860.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Disc(Person("", name = name.ifBlank { user }.ifBlank { "You" }, color = color), 190.dp, loud = { 0.35f }); Spacer(Modifier.height(30.dp)); Text(name.ifBlank { "Your name" }, style = ty.headlineMedium, maxLines = 1) }
        Column(Modifier.weight(1f)) {
            Text("How should friends see you?", style = ty.headlineLarge); Spacer(Modifier.height(20.dp))
            Field(name, "Display name", { name = it }, max = 32, done = ImeAction.Next); Spacer(Modifier.height(10.dp))
            Field(user, "Username", { user = it.lowercase().filter { x -> x in 'a'..'z' || x in '0'..'9' || x == '_' || x == '.' } }, max = 20, lead = "@")
            Text("Friends add you with your username.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)); Swatches(color) { color = it }
            val oops = rememberLast(wrong); Reveal(wrong != null) { Text(oops.orEmpty(), style = ty.bodyMedium, color = C.End, modifier = Modifier.padding(top = 12.dp)) }; Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Big(if (busy) "One moment" else "Start", enabled = !busy && user.length >= 3 && name.isNotBlank()) { busy = true; scope.launch { wrong = Social.attempt { Api.rpc("make_profile") { put("username", user); put("name", name.trim()); put("color", color) } }; busy = false } }; Soft("Sign out") { scope.launch { Api.signOut() } } }
        }
    }
}

/** After signing up with a password the username is set, so this only asks for the rest. */
@Composable
fun FinishProfile(onDone: () -> Unit) = Box(Modifier.fillMaxSize().background(C.Bg).padding(28.dp).imePadding(), contentAlignment = Alignment.Center) {
    val w by Social.world.collectAsState(); val me = w.me ?: return@Box; var name by remember { mutableStateOf("") }; var color by remember { mutableIntStateOf((0..7).random()) }; var busy by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    Row(Modifier.widthIn(max = 860.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Disc(Person("", name = name.ifBlank { me.username }, color = color), 190.dp, loud = { 0.35f }); Spacer(Modifier.height(30.dp)); Text(name.ifBlank { me.username }, style = ty.headlineMedium, maxLines = 1); Text("@${me.username}", style = ty.bodyLarge, color = C.Muted) }
        Column(Modifier.weight(1f)) {
            Text("How should friends see you?", style = ty.headlineLarge); Spacer(Modifier.height(20.dp)); Field(name, "Display name", { name = it }, max = 32)
            Text("This is what shows in calls and chats. You can change it every 7 days.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)); Swatches(color) { color = it }
            val oops = rememberLast(wrong); Reveal(wrong != null) { Text(oops.orEmpty(), style = ty.bodyMedium, color = C.End, modifier = Modifier.padding(top = 12.dp)) }; Spacer(Modifier.height(22.dp))
            Big(if (busy) "One moment" else "Start", enabled = !busy) { busy = true; scope.launch { wrong = Social.attempt { Api.rpc("set_color") { put("color", color) }; if (name.isNotBlank()) Api.rpc("first_name") { put("name", name.trim()) } }; busy = false; if (wrong == null) onDone() } }
        }
    }
}

/** A page on QuestLine's site, in the headset's browser. */
@Composable
fun Page(text: String, page: String) { val c = LocalContext.current; Text(text, style = ty.bodyMedium, color = C.Line, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sleeeeeepylmao.github.io/QuestLine/docs/$page.html"))) } }.padding(vertical = 8.dp)) }
