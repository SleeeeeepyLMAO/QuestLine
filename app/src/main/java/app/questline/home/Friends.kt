package app.questline.home

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.net.Api
import app.questline.social.*
import app.questline.talk.Room
import app.questline.ui.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

@Composable
fun Friends(w: World, onChat: (String) -> Unit, onAdd: () -> Unit, onGroup: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val now = rememberNow(); val scope = rememberCoroutineScope(); var about by remember { mutableStateOf<Person?>(null) }
    val list = w.friends.sortedWith(compareByDescending<Person> { it.online(now) }.thenBy { it.name.lowercase() }); val on = list.count { it.online(now) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Title("Friends"); if (list.isNotEmpty()) Text(if (on == 0) "Nobody's online right now" else "$on online", style = ty.bodyLarge, color = if (on > 0) C.Answer else C.Muted) }
        if (list.size > 1) { Soft("New group", icon = Icons.Rounded.GroupAdd, onClick = onGroup); Spacer(Modifier.width(12.dp)) }; Big("Add friend", icon = Icons.Rounded.PersonAdd, onClick = onAdd)
    }
    Spacer(Modifier.height(10.dp))
    w.calls.filter { it.id != Room.ui.value.call?.id }.forEach { c -> key(c.id) { Box(Modifier.arrive(Unit, 8.dp)) { Going(c, w) } } }
    w.asks.forEach { p -> key(p.id) { Row(Modifier.arrive(Unit, 8.dp).padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Raised).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Disc(p, 52.dp); Spacer(Modifier.width(16.dp)); Column(Modifier.weight(1f)) { Text(p.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("@${p.username} wants to be friends", style = ty.bodyMedium, color = C.Muted) }
        Soft("No", color = C.Surface) { Social.answer(p, false) }; Spacer(Modifier.width(10.dp)); Big("Accept", C.Answer) { Social.answer(p, true) } } } }
    if (list.isEmpty()) { Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Add your first friend", style = ty.headlineMedium); Spacer(Modifier.height(8.dp)); Text("Type their username, or give them yours:", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(16.dp))
        Text("@${w.me?.username.orEmpty()}", style = ty.headlineLarge, color = C.Line, modifier = Modifier.clip(RoundedCornerShape(20.dp)).glass(20.dp, C.Surface).padding(horizontal = 28.dp, vertical = 14.dp)); if (w.asked.isNotEmpty()) { Spacer(Modifier.height(18.dp)); Text("Waiting for ${w.asked.joinToString { it.name }} to accept", style = ty.bodyLarge, color = C.Muted) } } } }
    else LazyVerticalGrid(GridCells.Adaptive(214.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 12.dp)) {
        val playing = list.filter { it.online(now) && it.game != null }; val rest = list - playing.toSet()
        items(playing, { "g" + it.id }, span = { GridItemSpan(minOf(2, maxLineSpan)) }, contentType = { "game" }) { p -> Box(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick())) { InGame(p, p.game!!, { scope.launch { Social.dm(p)?.let { Room.start(it, p.name) } } }, { scope.launch { Social.dm(p)?.let(onChat) } }) { about = p } } }
        items(rest, { it.id }, contentType = { "tile" }) { p -> Box(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick())) { Tile(p, now, { scope.launch { Social.dm(p)?.let { Room.start(it, p.name) } } }, { scope.launch { Social.dm(p)?.let(onChat) } }) { about = p } } }
        items(w.asked, { "a" + it.id }, contentType = { "asked" }) { p -> Column(Modifier.animateItem(Motion.base(), Motion.slow(), Motion.quick()).clip(RoundedCornerShape(28.dp)).border(1.5.dp, C.Raised, RoundedCornerShape(28.dp)).padding(18.dp).fillMaxWidth().heightIn(min = 226.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Disc(p, 84.dp, dim = true); Spacer(Modifier.height(12.dp)); Text(p.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Asked", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(12.dp)); Soft("Cancel", color = C.Surface) { Social.answer(p, false) } } }
    }
    about?.let { p -> androidx.compose.ui.window.Dialog({ about = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { About(p, w) { about = null } } }
}

/** A friend in a game: the biggest thing on the page, because it's the reason to call. */
@Composable
private fun InGame(p: Person, g: Playing, onCall: () -> Unit, onText: () -> Unit, onMore: () -> Unit) {
    val i = remember { MutableInteractionSource() }; val c = androidx.compose.ui.platform.LocalContext.current; val all by Games.mine.collectAsState(); val here = all.any { it.pkg == g.pkg }; val mine by Games.now.collectAsState()
    Row(Modifier.touch(i).trim(p.id.hashCode(), 28.dp).edge(28.dp, hue(p.color)).clip(RoundedCornerShape(28.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(C.Surface, hue(p.color), 0.42f), C.Surface))).clickable(i, ripple(), role = Role.Button, onClickLabel = "Call ${p.name}", onClick = onCall).padding(20.dp).fillMaxWidth().heightIn(min = 222.dp), verticalAlignment = Alignment.CenterVertically) {
        Box { GameIcon(g.pkg, g.name, 124.dp); Box(Modifier.align(Alignment.BottomEnd).offset(12.dp, 12.dp).size(68.dp).clip(CircleShape).background(C.Surface), contentAlignment = Alignment.Center) { Disc(p, 58.dp, Modifier.hat(true)) } }
        Spacer(Modifier.width(30.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Name(p, ty.headlineMedium, Modifier.weight(1f)); Dot(Icons.Rounded.MoreHoriz, "More about ${p.name}", 40.dp, C.Raised, C.Muted, onClick = onMore) }
            Text(if (mine?.pkg == g.pkg) "Also in ${g.name}" else "Playing ${g.name}", style = ty.bodyLarge, color = C.Answer, maxLines = 2, overflow = TextOverflow.Ellipsis); Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Dot(Icons.Rounded.Call, "Call ${p.name}", 54.dp, C.Answer, C.Bg, onClick = onCall); Dot(Icons.Rounded.ChatBubble, "Text ${p.name}", 54.dp, C.Raised, onClick = onText); if (mine?.pkg != g.pkg) Soft(if (here) "Join" else "Get it", icon = if (here) Icons.Rounded.SportsEsports else Icons.Rounded.Search) { Games.join(c, g) } }
        }
    }
}

@Composable
private fun Tile(p: Person, now: Long, onCall: () -> Unit, onText: () -> Unit, onMore: () -> Unit) {
    val i = remember { MutableInteractionSource() }; val on = p.online(now); val hover = i.collectIsHoveredAsState(); val tint = hue(p.color)
    Box(Modifier.touch(i).trim(p.id.hashCode(), 28.dp).edge(28.dp, if (on) tint else androidx.compose.ui.graphics.Color.White).clip(RoundedCornerShape(28.dp)).paint(lit(C.Surface, i)).clickable(i, ripple(), role = Role.Button, onClickLabel = "Call ${p.name}", onClick = onCall).fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(74.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tint.copy(alpha = if (on) 0.42f else 0.14f), tint.copy(alpha = 0f)))))
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 24.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(100.dp).background(C.Surface, CircleShape), contentAlignment = Alignment.Center) { Disc(p, 90.dp, Modifier.hat(on), loud = { if (hover.value) 0.18f else 0f }, dot = if (on) C.Answer else null, dim = !on, smooth = true) }; Spacer(Modifier.height(10.dp))
            Name(p, ty.titleMedium); Text(ago(ms(p.seen), now), style = ty.bodyMedium, color = if (on) C.Answer else C.Muted); Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Dot(Icons.Rounded.Call, "Call ${p.name}", 54.dp, if (on) C.Answer else C.Raised, if (on) C.Bg else C.Text, onClick = onCall); Dot(Icons.Rounded.ChatBubble, "Text ${p.name}", 54.dp, onClick = onText) }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { Dot(Icons.Rounded.MoreHoriz, "More about ${p.name}", 40.dp, C.Surface.copy(alpha = 0.6f), C.Text, onClick = onMore) }
    }
}

/** A call that's already happening in one of your chats. */
@Composable
fun Going(c: CallCard, w: World) = Row(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Raised).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
    val here = c.here; Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) { here.take(4).forEach { Disc(it, 48.dp) } }; Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) { Text(w.chats.firstOrNull { it.id == c.chat }?.title(w.me?.id) ?: c.title, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (here.size == 1) "${here[0].name} is in the call" else "${here.size} people in the call", style = ty.bodyMedium, color = C.Answer) }
    Big("Join", C.Answer, Icons.Rounded.Call) { Room.join(c) }
}

@Composable
fun AddFriend(w: World, onClose: () -> Unit) = Sheet("Add a friend", onClose) {
    var name by remember { mutableStateOf("") }; var said by remember { mutableStateOf<Pair<Boolean, String>?>(null) }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    fun go() { if (name.length < 3 || busy) return; busy = true; scope.launch { said = Social.addFriend(name); if (said?.first == true) name = ""; busy = false } }
    Field(name, "Their username", { name = it.lowercase().filter { x -> x in 'a'..'z' || x in '0'..'9' || x == '_' || x == '.' }; said = null }, max = 20, lead = "@", onDone = ::go)
    val told = rememberLast(said); Reveal(said != null) { val (ok, t) = told ?: (true to ""); Text(t, style = ty.bodyLarge, color = if (ok) C.Answer else C.End, modifier = Modifier.padding(top = 12.dp)) }
    Spacer(Modifier.height(16.dp)); Wide(if (busy) "Looking" else "Send request", !busy && name.length >= 3) { go() }
    Spacer(Modifier.height(20.dp)); Text("Yours is @${w.me?.username}. Friends can add you with it.", style = ty.bodyLarge, color = C.Muted)
}

@Composable
fun About(p: Person, w: World, onClose: () -> Unit) = Sheet(p.name, onClose) {
    var sure by remember { mutableStateOf("") }; var why by remember { mutableStateOf("") }; val scope = rememberCoroutineScope(); val friend = w.friends.any { it.id == p.id }; val blocked = w.blocked.any { it.id == p.id }
    glow(p.style?.banner)?.takeIf { p.plus }?.let { g -> Box(Modifier.padding(bottom = 16.dp).fillMaxWidth().height(84.dp).clip(RoundedCornerShape(20.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(g))) }
    Row(verticalAlignment = Alignment.CenterVertically) { Disc(p, 72.dp); Spacer(Modifier.width(18.dp)); Column { Name(p, ty.titleMedium, text = "@${p.username}"); Text(if (blocked) "Blocked" else if (friend) (w.friends.firstOrNull { it.id == p.id }?.game?.let { "Playing " + it.name } ?: ago(ms(p.seen), System.currentTimeMillis())) else "Not on your friends list", style = ty.bodyLarge, color = C.Muted) } }
    if (p.about.isNotBlank()) Text(p.about, style = ty.bodyLarge, modifier = Modifier.padding(top = 16.dp))
    Spacer(Modifier.height(22.dp))
    when (sure) {
        "" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!friend && !blocked && p.id != w.me?.id) Big("Add friend", icon = Icons.Rounded.PersonAdd) { scope.launch { Social.problem.value = Social.addFriend(p.username).second }; onClose() }
            if (friend) Soft("Remove friend", icon = Icons.Rounded.PersonRemove) { sure = "remove" }
            if (blocked) Soft("Unblock") { Social.block(p, false); onClose() } else Soft("Block", icon = Icons.Rounded.Block) { sure = "block" }
            Soft("Report", icon = Icons.Rounded.Flag) { sure = "report" }
        }
        "report" -> { Field(why, "What happened?", { why = it }, max = 500); Spacer(Modifier.height(14.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Big("Send report", enabled = why.isNotBlank()) { scope.launch { Social.problem.value = Social.attempt(false) { Api.rpc("report") { put("person", p.id); put("reason", why) } } ?: "Report sent."; onClose() } }; Soft("Cancel") { sure = "" } } }
        else -> { Text(if (sure == "block") "${p.name} won't be able to call you, text you or add you. They aren't told." else "You won't be able to call or text each other until you're friends again.", style = ty.bodyLarge); Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Big(if (sure == "block") "Block" else "Remove", C.End) { if (sure == "block") Social.block(p, true) else Social.unfriend(p); onClose() }; Soft("Cancel") { sure = "" } } }
    }
}

/** Makes a group, or adds people to one when [to] is set. */
@Composable
fun MakeGroup(w: World, to: Talk?, onClose: () -> Unit, onMade: (String) -> Unit) = Sheet(if (to == null) "New group" else "Add people", onClose, 620.dp) {
    var name by remember { mutableStateOf("") }; var on by remember { mutableStateOf(emptySet<String>()) }; var busy by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    val room = 50 - (to?.people?.size ?: 1); val pick = w.friends.filter { f -> to?.people?.none { it.id == f.id } ?: true }.sortedBy { it.name.lowercase() }
    if (to == null) { Field(name, "Group name", { name = it }, max = 40); Spacer(Modifier.height(12.dp)) }
    Text("${on.size + 50 - room} of 50 people", style = ty.bodyMedium, color = if (on.size >= room) C.End else C.Muted); Spacer(Modifier.height(8.dp))
    if (pick.isEmpty()) Text("All your friends are already here.", style = ty.bodyLarge, modifier = Modifier.padding(vertical = 18.dp))
    LazyColumn(Modifier.weight(1f, false).heightIn(max = 340.dp)) { items(pick, { it.id }) { p -> val sel = p.id in on
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(sel || on.size < room, role = Role.Checkbox) { on = if (sel) on - p.id else on + p.id }.padding(horizontal = 10.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Disc(p, 44.dp); Spacer(Modifier.width(14.dp)); Text(p.name, style = ty.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.size(30.dp).clip(CircleShape).paint(shade(if (sel) C.Line else C.Raised)), contentAlignment = Alignment.Center) { Reveal(sel, enter = Motion.show, exit = Motion.hide) { Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = C.Bg) } } } } }
    val oops = rememberLast(wrong); Reveal(wrong != null) { Text(oops.orEmpty(), style = ty.bodyMedium, color = C.End, modifier = Modifier.padding(top = 10.dp)) }; Spacer(Modifier.height(14.dp))
    Wide(if (busy) "One moment" else if (to == null) "Create group" else "Add", !busy && on.isNotEmpty() && (to != null || name.isNotBlank())) { busy = true; scope.launch { var id = to?.id.orEmpty()
        wrong = Social.attempt { if (to == null) id = Social.group(name.trim(), on.toList()) else Api.rpc("add_people") { put("chat", to.id); putJsonArray("people") { on.forEach { add(it) } } } }; busy = false; if (wrong == null) { onMade(id); onClose() } } }
}
