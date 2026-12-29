package app.questline.home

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.questline.BuildConfig
import app.questline.bt.Prefs
import app.questline.bt.Settings
import app.questline.net.Api
import app.questline.net.Refused
import app.questline.net.json
import app.questline.social.*
import app.questline.ui.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** QuestLine Plus. The server decides who has it, so nothing here can hand it out. */
object Shop {
    /** What a month costs, in words. Null means it isn't on sale. */
    var price by mutableStateOf<String?>(null); private set
    private suspend fun ask(what: String) = json.parseToJsonElement(Api.post("/functions/v1/plus", buildJsonObject { put("action", what) }, Api.token())).jsonObject
    suspend fun look() { if (!BuildConfig.STORE) runCatching { price = (ask("info")["price"] as? JsonPrimitive)?.contentOrNull } }
    /** Opens the pay page, or the page where you change or stop it, in the headset's browser. */
    suspend fun open(c: android.content.Context, what: String) { val u = ask(what)["url"]?.jsonPrimitive?.contentOrNull ?: throw Refused("try_again"); c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** A whole date, because this can be years away. */
internal fun date(at: Long): String = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG))

private val PERKS = listOf<Triple<ImageVector, String, String>>(
    Triple(Icons.Rounded.Palette, "16 more themes", "Neon City, Galaxy, Synthwave and the rest, plus one you mix yourself"),
    Triple(Icons.Rounded.AutoAwesome, "Stand out", "A glowing ring, a colored name and a banner that everyone sees"),
    Triple(Icons.Rounded.EmojiEmotions, "Any reaction", "28 more one press away, instead of 8"),
    Triple(Icons.Rounded.PhotoLibrary, "Three times the space", "300 MB for photos, clips and voice messages"),
    Triple(Icons.Rounded.Forum, "Bigger rooms", "Up to 500 people in yours, and you can join 100"),
    Triple(Icons.Rounded.Notes, "Longer messages", "4,000 letters instead of 2,000"))

@Composable
fun PlusSheet(onClose: () -> Unit) = Sheet("QuestLine Plus", onClose, 640.dp) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val w by Social.world.collectAsState(); val me = w.me; var busy by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Shop.look() }
    fun go(what: String) { busy = true; scope.launch { wrong = Social.attempt { Shop.open(c, what) }; busy = false } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) { PERKS.forEach { (i, t, h) -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(50.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(glow("galaxy")!!)), contentAlignment = Alignment.Center) { Icon(i, null, Modifier.size(26.dp), Color(0xFF171230)) }; Spacer(Modifier.width(18.dp)); Column { Text(t, style = ty.titleMedium); Text(h, style = ty.bodyMedium, color = C.Muted) } } } }
    Spacer(Modifier.height(22.dp))
    if (me?.plus == true) { Text(if (me.plusRenews) "You have Plus. It renews on ${date(ms(me.plusUntil))}." else "You have Plus until ${date(ms(me.plusUntil))}.", style = ty.titleMedium, color = C.Answer); if (me.plusRenews) { Spacer(Modifier.height(12.dp)); Soft("Change or stop it", icon = Icons.Rounded.CreditCard, enabled = !busy) { go("manage") } } }
    else if (Shop.price != null) { Big(if (busy) "Opening the pay page" else "Get Plus for ${Shop.price} a month", icon = Icons.Rounded.AutoAwesome, enabled = !busy) { go("buy") }; Text("Opens in the headset's browser. It renews every month until you stop it, and you can stop any time.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 10.dp)) }
    else Text("Not on sale yet. Everything else in QuestLine stays free.", style = ty.bodyLarge, color = C.Muted)
    wrong?.let { Text(it, style = ty.bodyLarge, color = C.End, modifier = Modifier.padding(top = 10.dp)) }
}

/** Every theme as a small picture of itself. */
@Composable
internal fun Looks(s: Settings, plus: Boolean, onPlus: () -> Unit) = Column {
    val saved = if (s.look in Look.entries.indices && (plus || !Look.entries[s.look].plus)) s.look else -1
    @Composable fun row(title: String, all: List<Int>) { Text(title, style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { all.forEach { k -> key(k) { val look = Look.pick(k); Pick(if (k == -1) "Automatic" else look.label, if (k == -1) "Now ${look.label}" else null, look, if (look == Look.Custom) Look.mix(s.mixA, s.mixB) else look.skin, k == saved, look.plus && k != -1 && !plus) { if (look.plus && k != -1 && !plus) onPlus() else Prefs.set { copy(look = k) } } } } } }
    row("Follows the calendar", listOf(-1) + (Look.seasons + Look.days).map { it.ordinal })
    row("For everyone", Look.entries.filter { !it.plus && it !in Look.seasons && it !in Look.days }.map { it.ordinal })
    row("Plus", Look.entries.filter { it.plus }.map { it.ordinal })
    if (saved == Look.Custom.ordinal) { Spacer(Modifier.height(18.dp)); Text("Your two colors", style = ty.titleMedium); Spacer(Modifier.height(10.dp))
        Inks(s.mixA) { Prefs.set { copy(mixA = it) } }; Spacer(Modifier.height(10.dp)); Inks(s.mixB) { Prefs.set { copy(mixB = it) } }; Spacer(Modifier.height(16.dp)); Text("What drifts through it", style = ty.titleMedium); Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Bits.entries.forEach { b -> Soft(if (b == Bits.None) "Nothing" else b.name, color = if (s.mixBits == b.ordinal) C.Line.copy(alpha = 0.34f) else C.Raised) { Prefs.set { copy(mixBits = b.ordinal) } } } } }
}

@Composable
private fun Pick(title: String, note: String?, look: Look, k: Skin, on: Boolean, locked: Boolean, onClick: () -> Unit) { val i = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }; val rim by shade(if (on) C.Line else Color.White.copy(alpha = 0.16f)); val shape = RoundedCornerShape(20.dp)
    Box(Modifier.size(164.dp, 104.dp).touch(i).clip(shape).border(if (on) 3.dp else 1.dp, rim, shape).selectable(on, i, ripple(), role = Role.RadioButton, onClick = onClick)) {
        Preview(look, k, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.40f to Color.Transparent, 1f to Color(k.bg).copy(alpha = 0.90f)))); Box(Modifier.align(Alignment.TopStart).padding(12.dp).size(20.dp, 8.dp).clip(CircleShape).background(Color(k.accent)))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp, vertical = 9.dp)) { Text(title, style = ty.titleMedium, maxLines = 1); note?.let { Text(it, style = ty.bodySmall, color = C.Muted, maxLines = 1) } }
        if (on) Icon(Icons.Rounded.CheckCircle, "Chosen", Modifier.align(Alignment.TopEnd).padding(9.dp).size(24.dp), tint = Color(k.accent)) else if (locked) Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) { PlusMark(20.dp) }
    } }

@Composable
private fun Inks(on: Int, onPick: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Look.inks.forEachIndexed { n, c -> Box(Modifier.size(46.dp).clip(CircleShape).background(Color(c)).border(if (n == on) 3.dp else 1.dp, if (n == on) C.Text else Color.White.copy(alpha = 0.25f), CircleShape).selectable(n == on, role = Role.RadioButton) { onPick(n) }.semantics { contentDescription = "Color ${n + 1}" }) } }

/** How others see you with Plus. */
@Composable
internal fun Styles(me: Me) { val now = me.style ?: me.kept ?: Style(); var mine by remember(now) { mutableStateOf(now) }; val scope = rememberCoroutineScope()
    fun set(n: Style) { mine = n; if (!me.plus) return; scope.launch { Social.attempt { Api.rpc("set_style") { put("ring", n.ring); put("name", n.name); put("banner", n.banner) } }?.let { Social.problem.value = it; mine = now } } }
    @Composable fun line(title: String, on: String, onPick: (String) -> Unit) { Text(title, style = ty.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp)); FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { (listOf("") + Glows.keys).forEach { g -> val sel = g == on
        Box(Modifier.size(46.dp).clip(CircleShape).then(if (g.isEmpty()) Modifier.background(C.Raised) else Modifier.background(Brush.linearGradient(glow(g)!!))).border(if (sel) 3.dp else 1.dp, if (sel) C.Text else Color.White.copy(alpha = 0.25f), CircleShape).selectable(sel, role = Role.RadioButton) { onPick(g) }.semantics { contentDescription = g.ifEmpty { "None" } }, contentAlignment = Alignment.Center) { if (g.isEmpty()) Icon(Icons.Rounded.Block, null, Modifier.size(20.dp), C.Muted) } } } }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(glow(mine.banner)?.let { Brush.linearGradient(it) } ?: Brush.linearGradient(listOf(C.Raised, C.Raised))).padding(22.dp), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.clip(RoundedCornerShape(20.dp)).background(C.Solid.copy(alpha = 0.90f)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) { val p = me.person.copy(plus = true, style = mine); Disc(p, 64.dp, Modifier.padding(4.dp)); Spacer(Modifier.width(18.dp)); Name(p, ty.headlineMedium) } }
    line("Ring", mine.ring) { set(mine.copy(ring = it)) }; line("Name", mine.name) { set(mine.copy(name = it)) }; line("Banner", mine.banner) { set(mine.copy(banner = it)) }
    if (!me.plus && mine != now) Text("Only you see this. With Plus, everyone does.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 14.dp)) }
