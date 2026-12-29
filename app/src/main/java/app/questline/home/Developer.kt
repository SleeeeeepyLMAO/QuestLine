package app.questline.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as Android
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.BuildConfig
import app.questline.MiniActivity
import app.questline.bt.*
import app.questline.dev.*
import app.questline.social.*
import app.questline.talk.Room
import app.questline.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything one person needs to try QuestLine without a second headset. */
@Composable
fun Developer(w: World, s: Settings, onBack: () -> Unit, onFriends: () -> Unit, onChat: (String) -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val u by Bots.ui.collectAsState(); val done by Checks.done.collectAsState(); val bad by Checks.failed.collectAsState(); val r by Room.ui.collectAsState(); val bot = u.bots.firstOrNull(); val tr by Trial.ui.collectAsState(); val free = u.busy == null && u.waiting == null && !tr.on
    LaunchedEffect(Unit) { Bots.load(c) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) { Dot(Icons.Rounded.ArrowBackIosNew, "Back", 48.dp, onClick = onBack); Spacer(Modifier.width(16.dp)); Text("Developer", style = ty.headlineLarge, modifier = Modifier.weight(1f)); Text("${done.size} of ${Check.entries.size} work", style = ty.titleMedium, color = if (done.size == Check.entries.size) C.Answer else C.Muted) }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1.25f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Block("Every test") {
                    if (tr.on) { Text(tr.step, style = ty.titleMedium, color = C.Line); Spacer(Modifier.height(14.dp)); LinearProgressIndicator({ tr.at / tr.of.toFloat() }, Modifier.fillMaxWidth().height(10.dp).clip(CircleShape), color = C.Line, trackColor = C.Raised); Spacer(Modifier.height(16.dp)); Soft("Stop", icon = Icons.Rounded.Stop) { Trial.stop() } }
                    else if (tr.asks.isNotEmpty()) { val a = tr.asks.first(); Text(a.text, style = ty.titleLarge); Spacer(Modifier.height(16.dp)); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Big("Yes") { Trial.answer(c, a, true) }; Soft("No") { Trial.answer(c, a, false) } } }
                    else { Text("Takes about four minutes and does everything by itself. You press Share once when Quest asks, and near the end it opens a game and comes back.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(16.dp)); Big("Run every test", icon = Icons.Rounded.PlayArrow, enabled = free) { Trial.start(c) } }
                    tr.sent?.let { Text(it, style = ty.bodyLarge, color = C.Muted, modifier = Modifier.padding(top = 14.dp)) }
                }
                Block("Test bot") {
                    if (bot == null) { Text("A friend that lives in your headset. It has a real account on the real server, so you can text it, call it and share with it like with anyone.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(14.dp)); Big(u.busy ?: "Make the bot", enabled = free) { Bots.make() } }
                    else {
                        val p = w.friends.firstOrNull { it.id == bot.id }
                        Row(verticalAlignment = Alignment.CenterVertically) { Disc(p ?: Person(bot.id, bot.username, bot.name, bot.color), 58.dp); Spacer(Modifier.width(16.dp)); Column(Modifier.weight(1f)) { Text(bot.name, style = ty.titleMedium); Text(when { u.inCall > 0 -> "In a call" + if (u.route.isEmpty()) "" else ", ${u.route}"; u.game != null -> "Playing ${u.game}"; u.up -> "Online"; else -> "Connecting" }, style = ty.bodyMedium, color = if (u.up) C.Answer else C.Muted) }
                            if (u.busy != null) CircularProgressIndicator(Modifier.size(26.dp), color = C.Line, strokeWidth = 3.dp) }
                        if (p == null && !tr.on) { Spacer(Modifier.height(14.dp)); Text(if (u.busy != null) u.busy!! else "It asks to be your friend. Accept it under Friends, then come back.", style = ty.bodyLarge, color = C.Line); Spacer(Modifier.height(12.dp)); Flow { Soft("Open Friends", icon = Icons.Rounded.People, enabled = free) { onFriends() }; Soft("Ask me again", enabled = free) { Bots.make() }; Soft("Skip this", enabled = free) { Bots.accept() } } }
                        u.busy?.let { Text(it, style = ty.bodyLarge, color = C.Line, modifier = Modifier.padding(top = 14.dp)) }
                        Spacer(Modifier.height(12.dp)); Flow { Soft("Call the bot", icon = Icons.Rounded.Call, enabled = free && !r.on) { Bots.call() }; Soft("Group call with three bots", icon = Icons.Rounded.Groups, enabled = free && !r.on) { Bots.groupCall() }; Soft("Text the bot", icon = Icons.Rounded.ChatBubble, enabled = free) { scope.launch { runCatching { Bots.chat() }.getOrNull()?.let(onChat) } }
                            Soft(if (u.game == null) "Bot starts a game" else "Bot stops its game", icon = Icons.Rounded.SportsEsports, enabled = free) { Bots.play() } }
                    }
                    u.said?.let { Text(it, style = ty.bodyLarge, color = C.Line, modifier = Modifier.padding(top = 14.dp)) }
                }
                if (bot != null) Block("In 10 seconds") { Text(u.waiting ?: "Press one, open a game, and wait for it there.", style = ty.bodyLarge, color = if (u.waiting != null) C.Line else C.Muted); Spacer(Modifier.height(12.dp)); Flow { Bots.Later.entries.forEach { l -> Soft(l.label, enabled = free) { Bots.later(l) } } } }
                if (bot != null) Block("During a call") {
                    Text("Say something and stop. The bot says it back, so you know both your mic and your speakers work.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(12.dp))
                    if (r.on) Hearing()
                    Flow { Soft("I heard it", icon = Icons.Rounded.VolumeUp, enabled = r.since != null) { Checks.pass(Check.Speaker, "You heard it") }; Soft("Say hello again", enabled = u.inCall > 0) { Bots.say() }; Soft(if (u.sharing) "Bot stops sharing" else "Bot shares", icon = if (u.sharing) Icons.AutoMirrored.Rounded.StopScreenShare else Icons.AutoMirrored.Rounded.ScreenShare, enabled = u.inCall > 0) { Bots.share() } }
                    val v by Bots.view.collectAsState(); v?.takeIf { r.sharing }?.let { t -> Spacer(Modifier.height(14.dp)); Text("What the bot sees" + if (u.sees.isEmpty()) "" else ": ${u.sees}", style = ty.titleMedium); Spacer(Modifier.height(8.dp)); Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(18.dp)).background(Color.Black)) { key(t) { Shared(t, Studio.egl) } } }
                    val far by Bots.relay.collectAsState(); Spacer(Modifier.height(6.dp)); Toggle("Take the long way", "Sends the next call through the relay. Friends on strict Wi-Fi need it, so it has to work too.", far, u.inCall == 0) { Bots.relay.value = it }
                }
                Block("Window in games") { Text("Quest decides which windows it shows over a game. Try each one: press it, then go into a game within 10 seconds.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(12.dp)); InGameTests(s) }
                Block("Pop-ups and vibration") { var wait by remember { mutableIntStateOf(0) }; val meta by Pop.meta.collectAsState(); Text("Meta's pop-ups: $meta. Motors this app can reach: ${Buzz.count(c)}.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(12.dp))
                    Flow { Soft(if (wait > 0) "Pop-up in $wait" else "Pop-up in 10 s", enabled = wait == 0) { scope.launch { for (i in 10 downTo 1) { wait = i; delay(1000) }; wait = 0; Pop.test(c.applicationContext) } }; Soft("I saw it in a game") { Checks.pass(Check.Popup, "You saw it") }; Soft("Vibrate") { Buzz.once(c) } } }
                Block("What just happened") { val log = Phone.ui.collectAsState().value.log.takeLast(12); Text("If something goes wrong, a screenshot of this helps the most.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(10.dp)); log.forEach { Text(it, style = ty.bodySmall, color = C.Muted) } }
                if (bot != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Soft("Remove the bots", icon = Icons.Rounded.Delete, enabled = free && !r.on) { Bots.remove() }; Soft("Hide this page") { Prefs.set { copy(dev = false) }; onBack() } } else Soft("Hide this page") { Prefs.set { copy(dev = false) }; onBack() }
            }
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp)).glass(26.dp, C.Surface).padding(horizontal = 20.dp, vertical = 18.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Check.entries.forEach { k -> val ok = done[k]; val no = bad[k]
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (ok != null) Icons.Rounded.CheckCircle else if (no != null) Icons.Rounded.Cancel else Icons.Rounded.RadioButtonUnchecked, if (ok != null) "Works" else if (no != null) "Failed" else "Not tried", Modifier.size(24.dp), tint = if (ok != null) C.Answer else if (no != null) C.End else C.Muted); Spacer(Modifier.width(14.dp)); Column { Text(k.title, style = ty.titleMedium); Text((ok ?: no)?.ifEmpty { "Works" } ?: k.how, style = ty.bodyMedium, color = if (no != null) C.End else C.Muted) } } } }
                Spacer(Modifier.height(12.dp)); var copied by remember { mutableStateOf(false) }; Flow { Soft("Send report", icon = Icons.Rounded.CloudUpload, enabled = !tr.on) { Trial.report(c) }; Soft(if (copied) "Copied" else "Copy", icon = Icons.Rounded.ContentCopy) { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QuestLine report", Checks.report(c))); copied = true }; Soft("Start over") { Checks.reset(); copied = false } }
            }
        }
    }
}

@Composable private fun Flow(content: @Composable FlowRowScope.() -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

/** Moves when your voice reaches the bot. */
@Composable private fun Hearing() { var l by remember { mutableFloatStateOf(0f) }; var talks by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { while (true) { l = maxOf(Studio.parrot.level, l * 0.8f); talks = Studio.parrot.speaking; delay(60) } }
    Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (talks) "The bot is talking" else "The bot hears", style = ty.bodyMedium, modifier = Modifier.width(150.dp), maxLines = 1); Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(C.Raised)) { Box(Modifier.fillMaxHeight().fillMaxWidth((l * 3).coerceIn(0.02f, 1f)).clip(CircleShape).background(C.Answer)) } } }

@Composable private fun InGameTests(s: Settings) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); var wait by remember { mutableStateOf<String?>(null) }; val over by Keep.overlay.collectAsState()
    fun soon(name: String, what: () -> Unit) { scope.launch { for (i in 10 downTo 1) { wait = "$name in $i"; delay(1000) }; wait = null; what() } }
    wait?.let { Text(it, style = ty.titleMedium, color = C.Line, modifier = Modifier.padding(bottom = 10.dp)) }
    fun over(name: String, what: () -> Unit) { if (!Keep.canOverlay(c)) runCatching { c.startActivity(Intent(Android.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))) } else soon(name) { Over.hide(); what() } }
    Flow { if (!BuildConfig.STORE) { Soft("1. Card that stays", enabled = wait == null) { over("Card") { Keep.card(true) } }; Soft("2. Card for 6 seconds", enabled = wait == null) { over("Card") { Keep.card(false) } }; Soft("3. Overlay with buttons", enabled = wait == null) { over("Overlay") { Over.show(c.applicationContext) } } }
        Soft("4. Pop-up with a button", enabled = wait == null) { soon("Pop-up") { Pop.controls(c.applicationContext) } }; Soft("5. Window", enabled = wait == null) { soon("Window") { MiniActivity.open(c.applicationContext) } }
        if (over != "not tried") Soft("Put it away") { Keep.shut() }; Soft("I could see it and play") { Checks.pass(Check.Mini, "With " + over.substringBefore(' ')) } }
    if (!BuildConfig.STORE) Text(if (!Keep.canOverlay(c)) "The overlay needs a permission first. Pressing it opens the page." else "Last overlay: $over. Pick what you want to keep under You, In game window.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 12.dp))
}
