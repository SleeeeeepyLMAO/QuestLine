package app.questline.home

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.questline.net.Api
import app.questline.net.json
import app.questline.social.*
import app.questline.talk.Room
import app.questline.ui.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** Where you are in Communities. Kept while you look at other pages. */
object Here {
    var community by mutableStateOf<String?>(null)
    val channels = mutableStateMapOf<String, String>()
    /** An invite somebody pressed, waiting to be looked at. */
    var invite by mutableStateOf<String?>(null)
}

@Composable
private fun Window(onClose: () -> Unit, content: @Composable () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) { content() }

@Composable
fun Communities(w: World, onChat: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }; var side by remember { mutableStateOf(true) }; var view by remember { mutableStateOf<Note?>(null) }; val now = rememberNow(); val all by Social.crowd.collectAsState()
    val k = w.communities.firstOrNull { it.id == Here.community } ?: w.communities.firstOrNull()
    LaunchedEffect(k?.id) { k?.let { Here.community = it.id; Social.people(it.id) } }
    if (adding) Window({ adding = false }) { Add { adding = false } }
    if (k == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Empty("No rooms yet", "A place for your team, your lobby or your friends, with text and voice channels."); Big("Make or join one", icon = Icons.Rounded.Add) { adding = true } } }; return }
    val people = all[k.id].orEmpty(); val open = k.channels.firstOrNull { it.id == Here.channels[k.id] && it.kind == "text" } ?: k.channels.firstOrNull { it.kind == "text" && !it.mods } ?: k.channels.firstOrNull { it.kind == "text" }
    var editing by remember(k.id) { mutableStateOf<Channel?>(null) }; var making by remember(k.id) { mutableStateOf<String?>(null) }; var settings by remember(k.id) { mutableStateOf(false) }; var inviting by remember(k.id) { mutableStateOf(false) }
    DisposableEffect(open?.id) { Social.look(open?.id); onDispose { Social.look(null) } }
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Your communities
            LazyColumn(Modifier.width(66.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                items(w.communities, { it.id }) { c -> val i = remember { MutableInteractionSource() }; val on = c.id == k.id
                    Box(Modifier.touch(i)) { Badge(c, 58.dp, Modifier.then(if (on) Modifier.border(3.dp, C.Line, RoundedCornerShape(20.dp)) else Modifier).clip(RoundedCornerShape(20.dp)).selectable(on, i, ripple(), role = Role.Tab) { Here.community = c.id }); if (c.unread > 0 && !on) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-5).dp)) { Count(c.unread) } } }
                item("add") { Dot(Icons.Rounded.Add, "Make or join a room", 58.dp) { adding = true } }
            }
            // Its channels
            Column(Modifier.width(252.dp).fillMaxHeight().trim(4, 28.dp).clip(RoundedCornerShape(28.dp)).glass(28.dp).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(start = 6.dp)) { Text(k.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${k.online} online, ${k.count} in total", style = ty.bodySmall, color = C.Muted) }; Dot(Icons.Rounded.Settings, "Room settings", 42.dp) { settings = true } }
                Spacer(Modifier.height(10.dp)); Soft("Invite people", Modifier.fillMaxWidth(), Icons.Rounded.PersonAdd) { inviting = true }; Spacer(Modifier.height(6.dp))
                val r by Room.ui.collectAsState()
                LazyColumn(Modifier.weight(1f)) {
                    for ((kind, title) in listOf("text" to "Text", "voice" to "Voice")) { val list = k.channels.filter { it.kind == kind }
                        item(kind) { Row(Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp).heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) { Text(title, style = ty.bodySmall, color = C.Muted, modifier = Modifier.weight(1f)); if (k.rank > 0) Dot(Icons.Rounded.Add, "Add a ${title.lowercase()} channel", 34.dp) { making = kind } } }
                        items(list, { it.id }) { c -> if (kind == "text") Line(c, c.id == open?.id) { Here.channels[k.id] = c.id } else Talking(c, k, r.chat == c.id, k.rank > 0, { editing = c }) }
                    }
                }
                if (r.on && r.voice && k.channels.any { it.id == r.chat }) Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Soft(if (r.muted) "Unmute" else "Mute", Modifier.weight(1f), if (r.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic) { Room.mute() }; Dot(Icons.Rounded.CallEnd, "Leave voice", 52.dp, C.End, C.Bg) { Room.hangUp() } }
            }
            // What's being said
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp)).glass(28.dp)) {
                if (open == null) Empty("No text channels", "Whoever runs this room can add one.", Modifier.align(Alignment.CenterHorizontally).padding(top = 180.dp))
                else key(open.id) { Conversation(k.talk(open, people), w, now, null, {}, {}, { side = !side }, if (k.rank > 0) ({ editing = open }) else null) { view = it } }
            }
            // Who is here
            AnimatedVisibility(side, enter = fadeIn(Motion.base()) + expandHorizontally(Motion.base()), exit = fadeOut(Motion.quick()) + shrinkHorizontally(Motion.base())) { People(k, people, w, now) }
        }
        view?.let { n -> Viewer(n, if (n.from == w.me?.id) "You" else people.firstOrNull { it.id == n.from }?.name.orEmpty()) { view = null } }
    }
    making?.let { kind -> Window({ making = null }) { ChannelSheet(k, null, kind) { making = null } } }
    editing?.let { c -> Window({ editing = null }) { ChannelSheet(k, c, c.kind) { editing = null } } }
    if (settings) Window({ settings = false }) { SettingsSheet(k, w) { settings = false } }
    if (inviting) Window({ inviting = false }) { InviteSheet(k, w, people) { inviting = false } }
}

/** A community's picture, or its first letters. A rounded square, so it never looks like a person. */
@Composable
fun Badge(c: Community, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) = Sign(c.name, c.color, c.photo, size, modifier)

@Composable
private fun Sign(name: String, color: Int, photo: String?, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) = Box(modifier.size(size).clip(RoundedCornerShape(size * 0.34f)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(hue(color), androidx.compose.ui.graphics.Color.White, 0.22f), hue(color)))).semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
    val v by app.questline.net.Pics.version.collectAsState(); val pic = remember(photo, v) { app.questline.net.Pics.of(photo)?.also { it.setHasMipMap(true) }?.asImageBitmap() }
    if (pic != null) Image(pic, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
    else Text(name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }, style = ty.titleMedium.copy(fontSize = androidx.compose.ui.unit.TextUnit(size.value * 0.36f, androidx.compose.ui.unit.TextUnitType.Sp)), color = ink(color))
}

@Composable
private fun Line(c: Channel, on: Boolean, onClick: () -> Unit) { val i = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).paint(lit(if (on) C.Raised else C.Raised.copy(alpha = 0f), i, on)).hoverable(i).selectable(on, i, ripple(), role = Role.Tab, onClick = onClick).padding(horizontal = 10.dp).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (c.mods) Icons.Rounded.Campaign else Icons.Rounded.Tag, null, Modifier.size(20.dp), if (on) C.Line else C.Muted); Spacer(Modifier.width(10.dp)); Text(c.name, style = ty.bodyLarge, color = if (on || c.unread > 0 && !c.muted) C.Text else C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (c.muted) Icon(Icons.Rounded.NotificationsOff, "Muted", Modifier.size(16.dp), C.Muted) else if (c.unread > 0) Count(c.unread) } }

/** A voice channel with everyone in it. Press it and you're in, nobody has to pick up. */
@Composable
private fun Talking(c: Channel, k: Community, on: Boolean, run: Boolean, onEdit: () -> Unit) { val i = remember { MutableInteractionSource() }; val here = c.voice?.people.orEmpty()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).paint(lit(if (on) C.Answer.copy(alpha = 0.16f) else C.Raised.copy(alpha = 0f), i, on)).clickable(i, ripple(), role = Role.Button, onClickLabel = "Join ${c.name}") { if (!on) Room.enterVoice(c.id, "${c.name}, ${k.name}") }.padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.VolumeUp, null, Modifier.size(20.dp), if (here.isNotEmpty()) C.Answer else C.Muted); Spacer(Modifier.width(10.dp)); Text(c.name, style = ty.bodyLarge, color = if (here.isNotEmpty()) C.Text else C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); if (here.isNotEmpty()) Text("${here.size} of 8", style = ty.bodySmall, color = C.Muted); if (run) { Spacer(Modifier.width(6.dp)); Dot(Icons.Rounded.Tune, "Settings for ${c.name}", 34.dp, onClick = onEdit) } }
        here.forEach { p -> Row(Modifier.padding(start = 26.dp, top = 5.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) { Disc(p, 28.dp); Spacer(Modifier.width(10.dp)); Name(p, ty.bodyMedium) } } } }

@Composable
private fun People(k: Community, people: List<Person>, w: World, now: Long) = Column(Modifier.width(222.dp).fillMaxHeight().clip(RoundedCornerShape(28.dp)).glass(28.dp).padding(12.dp)) {
    var about by remember { mutableStateOf<Person?>(null) }; about?.let { p -> Window({ about = null }) { Member(people.firstOrNull { it.id == p.id } ?: p, k, w) { about = null } } }
    val here = { p: Person -> p.id == Social.me?.id || p.online(now) }; val on = people.filter(here); val run = on.filter { rankOf(it.role) > 0 }; val rest = on.filter { rankOf(it.role) == 0 }; val off = people.filterNot(here)
    LazyColumn(Modifier.weight(1f)) { listOf("Running it" to run, "Online" to rest, "Offline" to off).forEach { (title, l) -> if (l.isNotEmpty()) { item(title) { Text("$title, ${l.size}", style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 6.dp)) }
        items(l, { it.id }) { p -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { about = p }.padding(horizontal = 8.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) { Disc(p, 36.dp, dot = if (title != "Offline") C.Answer else null, dim = title == "Offline"); Spacer(Modifier.width(12.dp)); Name(p, ty.bodyLarge, color = if (title == "Offline") C.Muted else C.Text) } } } } }
}

/** Somebody in a community: who they are, and what you can do about them if you run it. */
@Composable
private fun Member(p: Person, k: Community, w: World, onClose: () -> Unit) { var more by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf("") }
    if (more || k.rank <= rankOf(p.role) || p.id == w.me?.id) { About(p, w, onClose); return }
    Sheet(p.name, onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) { Disc(p, 72.dp); Spacer(Modifier.width(18.dp)); Column { Text("@${p.username}", style = ty.titleMedium); Text(if (p.role == "mod") "Helps run ${k.name}" else "In ${k.name}", style = ty.bodyLarge, color = C.Muted) } }; if (p.about.isNotBlank()) Text(p.about, style = ty.bodyLarge, modifier = Modifier.padding(top = 14.dp)); Spacer(Modifier.height(22.dp))
        if (sure.isEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (k.rank == 2) Soft(if (p.role == "mod") "Take away mod" else "Make mod", icon = Icons.Rounded.Shield) { Social.manage("set_role") { put("community", k.id); put("person", p.id); put("role", if (p.role == "mod") "member" else "mod") }; onClose() }
            Soft("Remove", icon = Icons.Rounded.PersonRemove) { sure = "kick" }; Soft("Ban", icon = Icons.Rounded.Block) { sure = "ban" }; Soft("More", icon = Icons.Rounded.MoreHoriz) { more = true } }
        else { Text(if (sure == "ban") "${p.name} is taken out and can't come back with an invite." else "${p.name} is taken out. They can come back with an invite.", style = ty.bodyLarge); Spacer(Modifier.height(16.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Big(if (sure == "ban") "Ban" else "Remove", C.End) { Social.manage("kick") { put("community", k.id); put("person", p.id); put("ban", sure == "ban") }; onClose() }; Soft("Cancel") { sure = "" } } }
    } }

@Composable
private fun Add(onClose: () -> Unit) = Sheet("Rooms", onClose) {
    var name by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope(); val me = Social.me
    Text("Join one", style = ty.titleMedium); Spacer(Modifier.height(8.dp)); Row(verticalAlignment = Alignment.CenterVertically) { Field(code, "Invite code", { code = it.lowercase().filter { x -> x in 'a'..'z' || x in '2'..'9' } }, Modifier.weight(1f), max = 8); Spacer(Modifier.width(12.dp)); Big("Look", enabled = code.length == 8) { Here.invite = code; onClose() } }
    Spacer(Modifier.height(24.dp)); Text("Make your own", style = ty.titleMedium); Spacer(Modifier.height(8.dp)); Field(name, "Name", { name = it }, max = 40); Spacer(Modifier.height(14.dp))
    Big(if (busy) "Making it" else "Make it", enabled = name.isNotBlank() && !busy) { busy = true; scope.launch { val wrong = Social.attempt { val id = Api.rpc("make_community") { put("name", name.trim()); put("about", ""); put("color", me?.color ?: 0) }.jsonPrimitive.content; Here.community = id; onClose() }; busy = false; wrong?.let { Social.problem.value = it } } }
    Spacer(Modifier.height(12.dp)); Text("It starts with a few channels. You can change everything later.", style = ty.bodyMedium, color = C.Muted)
}

/** What you see after pressing an invite, before you're in. */
@Composable
fun Invited(code: String, onIn: () -> Unit, onClose: () -> Unit) = Sheet("You're invited", onClose) {
    var k by remember { mutableStateOf<JsonObject?>(null) }; var wrong by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope(); fun s(n: String) = (k?.get(n) as? JsonPrimitive)?.contentOrNull
    LaunchedEffect(code) { wrong = Social.attempt(false) { k = Api.rpc("peek_community") { put("code", code) }.jsonObject } }
    if (k == null) Text(wrong ?: "Looking", style = ty.bodyLarge, color = if (wrong != null) C.End else C.Muted) else {
        Row(verticalAlignment = Alignment.CenterVertically) { Sign(s("name").orEmpty(), s("color")?.toIntOrNull() ?: 0, s("photo"), 84.dp); Spacer(Modifier.width(20.dp)); Column { Text(s("name").orEmpty(), style = ty.headlineMedium); Text("${s("count")} people", style = ty.bodyLarge, color = C.Muted) } }
        s("about")?.takeIf { it.isNotBlank() }?.let { Text(it, style = ty.bodyLarge, modifier = Modifier.padding(top = 16.dp)) }; Spacer(Modifier.height(22.dp))
        if (s("joined") == "true") Big("Open it") { Here.community = s("id"); onIn() } else Big("Join", C.Answer, Icons.Rounded.Check) { scope.launch { wrong = Social.attempt { Here.community = Api.rpc("join_community") { put("code", code) }.jsonPrimitive.content; onIn() } } }
        wrong?.let { Text(it, style = ty.bodyLarge, color = C.End, modifier = Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun InviteSheet(k: Community, w: World, people: List<Person>, onClose: () -> Unit) = Sheet("Invite people", onClose) {
    val clip = LocalClipboardManager.current; val scope = rememberCoroutineScope(); var asked by remember { mutableStateOf(emptySet<String>()) }; val inn = people.map { it.id }.toSet(); val free = w.friends.filter { it.id !in inn }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Bg).padding(start = 22.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) { Text(k.invite, style = ty.headlineMedium, color = C.Line, modifier = Modifier.weight(1f)); Soft("Copy", icon = Icons.Rounded.ContentCopy) { clip.setText(AnnotatedString("QuestLine invite: ${k.invite}")) } }
    Text("Anyone with this code can join.", style = ty.bodyMedium, color = C.Muted, modifier = Modifier.padding(top = 8.dp)); if (free.isNotEmpty()) { Spacer(Modifier.height(18.dp)); Text("Or send it to a friend", style = ty.titleMedium); Spacer(Modifier.height(6.dp)) }
    LazyColumn(Modifier.weight(1f, false).heightIn(max = 300.dp)) { items(free, { it.id }) { p -> Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) { Disc(p, 42.dp); Spacer(Modifier.width(14.dp)); Name(p, ty.titleMedium, Modifier.weight(1f)); Soft(if (p.id in asked) "Sent" else "Send", enabled = p.id !in asked) { asked = asked + p.id; scope.launch { Social.dm(p)?.let { Social.send(it, "Join ${k.name}! QuestLine invite: ${k.invite}") } } } } } }
    if (k.rank > 0) { Spacer(Modifier.height(14.dp)); Soft("Make a new code", icon = Icons.Rounded.Refresh) { Social.manage("new_invite") { put("community", k.id) } } }
}

@Composable
private fun ChannelSheet(k: Community, c: Channel?, kind: String, onClose: () -> Unit) = Sheet(if (c == null) (if (kind == "voice") "New voice channel" else "New text channel") else c.name, onClose) {
    var name by remember { mutableStateOf(c?.name.orEmpty()) }; var topic by remember { mutableStateOf(c?.topic.orEmpty()) }; var mods by remember { mutableStateOf(c?.mods ?: false) }; var sure by remember { mutableStateOf(false) }
    Field(name, "Name", { name = it }, max = 30); if (kind == "text") { Spacer(Modifier.height(8.dp)); Field(topic, "What it's about", { topic = it }, max = 120); Spacer(Modifier.height(8.dp)); Toggle("For announcements", "Everyone can read, only the people who run the room can write.", mods) { mods = it } }; Spacer(Modifier.height(16.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Big(if (c == null) "Add it" else "Save", enabled = name.isNotBlank()) { if (c == null) Social.manage("add_channel") { put("community", k.id); put("name", name.trim()); put("kind", kind); put("topic", topic.trim()); put("mods_only", mods) } else Social.manage("edit_channel") { put("chat", c.id); put("name", name.trim()); put("topic", topic.trim()); put("mods_only", mods) }; onClose() }
        if (c != null) { val same = k.channels.filter { it.kind == kind }; val at = same.indexOfFirst { it.id == c.id }; fun move(by: Int) { val l = same.map { it.id }.toMutableList(); l.add(at + by, l.removeAt(at)); Social.manage("order_channels") { put("community", k.id); putJsonArray("ids") { (l + k.channels.filter { it.kind != kind }.map { it.id }).forEach { add(it) } } } }
            if (at > 0) Dot(Icons.Rounded.ArrowUpward, "Move up") { move(-1) }; if (at in 0 until same.lastIndex) Dot(Icons.Rounded.ArrowDownward, "Move down") { move(1) }
            if (kind == "text") Soft(if (c.muted) "Unmute" else "Mute", icon = if (c.muted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff) { Social.mute(c); onClose() }
            if (!sure) Soft("Delete", icon = Icons.Rounded.Delete) { sure = true } else Big("Delete it and everything in it", C.End) { Social.manage("remove_channel") { put("chat", c.id) }; onClose() } } }
}

@Composable
private fun SettingsSheet(k: Community, w: World, onClose: () -> Unit) = Sheet(k.name, onClose, 640.dp) {
    var name by remember { mutableStateOf(k.name) }; var about by remember { mutableStateOf(k.about) }; var color by remember { mutableIntStateOf(k.color) }; var photo by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf("") }; var banned by remember { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(k.id) { if (k.rank > 0) runCatching { banned = json.decodeFromJsonElement(Api.rpc("community_banned") { put("community", k.id) }) } }
    fun save(p: String? = k.photo) = Social.manage("edit_community") { put("community", k.id); put("name", name.trim()); put("about", about.trim()); put("color", color); put("photo", p) }
    if (photo) Window({ photo = false }) { PhotoSheet(k.photo, { photo = false }) { save(it) } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        if (k.rank > 0) { Row(verticalAlignment = Alignment.CenterVertically) { Badge(k, 92.dp); Spacer(Modifier.width(20.dp)); Column(Modifier.weight(1f)) { Field(name, "Name", { name = it }, max = 40); Spacer(Modifier.height(8.dp)); Soft("Change picture", icon = Icons.Rounded.PhotoCamera) { photo = true } } }
            Spacer(Modifier.height(10.dp)); Field(about, "What it's about", { about = it }, max = 200); Spacer(Modifier.height(14.dp)); Swatches(color) { color = it }; if (name.trim() != k.name || about.trim() != k.about || color != k.color) { Spacer(Modifier.height(14.dp)); Big("Save", enabled = name.isNotBlank()) { save(); onClose() } } }
        else { Row(verticalAlignment = Alignment.CenterVertically) { Badge(k, 84.dp); Spacer(Modifier.width(20.dp)); Column { Text("${k.count} people", style = ty.titleMedium); if (k.about.isNotBlank()) Text(k.about, style = ty.bodyLarge, color = C.Muted) } } }
        if (banned.isNotEmpty()) { Spacer(Modifier.height(20.dp)); Text("Banned", style = ty.titleMedium); banned.forEach { p -> Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) { Disc(p, 38.dp); Spacer(Modifier.width(12.dp)); Text(p.name, style = ty.titleMedium, modifier = Modifier.weight(1f)); Soft("Let back in") { banned = banned - p; Social.manage("unban") { put("community", k.id); put("person", p.id) } } } } }
        Spacer(Modifier.height(20.dp)); Text("${k.count} of ${k.size} places used, ${k.channels.size} of 30 channels", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(14.dp))
        if (sure.isEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Soft("Leave", icon = Icons.Rounded.Logout) { sure = "leave" }; if (k.rank == 2) Soft("Delete room", icon = Icons.Rounded.Delete) { sure = "delete" } }
        else { Text(if (sure == "delete") "This deletes ${k.name}, every channel and every message, for everyone." else if (k.rank == 2 && k.count > 1) "Someone else will run it from then on." else "You need an invite to come back.", style = ty.bodyLarge); Spacer(Modifier.height(12.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Big(if (sure == "delete") "Delete for good" else "Leave", C.End) { Social.manage(if (sure == "delete") "delete_community" else "leave_community") { put("community", k.id) }; Here.community = null; onClose() }; Soft("Stay") { sure = "" } } }
    }
}
