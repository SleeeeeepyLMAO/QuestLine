package app.questline.home

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.net.Api
import app.questline.social.*
import app.questline.talk.Room
import app.questline.ui.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

@Composable
fun Chats(w: World, open: String?, onOpen: (String?) -> Unit, onGroup: (Talk?) -> Unit) {
    val now = rememberNow(); val me = w.me?.id; val chat = w.chats.firstOrNull { it.id == open }
    DisposableEffect(chat?.id) { Social.look(chat?.id); onDispose { Social.look(null) } }
    if (w.chats.isEmpty()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Empty("No chats yet", if (w.friends.isEmpty()) "Add a friend first, then text them from here." else "Text a friend from the Friends page, or start a group."); if (w.friends.isNotEmpty()) Big("New group", icon = Icons.Rounded.GroupAdd) { onGroup(null) } } }; return }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(0.38f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Chats", style = ty.headlineLarge, modifier = Modifier.weight(1f)); Dot(Icons.Rounded.GroupAdd, "New group") { onGroup(null) } }; Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { items(w.chats, { it.id }) { c ->
                val i = remember { MutableInteractionSource() }; val live = w.calls.any { it.chat == c.id }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(hovered(if (c.id == open) C.Raised else C.Bg, i)).clickable(i, ripple(), role = Role.Button) { onOpen(c.id) }.padding(horizontal = 12.dp).heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically) {
                    TalkDisc(c, me, 52.dp, now); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row { Text(c.title(me), style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); c.last?.let { Spacer(Modifier.width(8.dp)); Text(short(ms(it.at)), style = ty.bodySmall, color = C.Muted) } }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(if (live) "Call going on" else c.last?.let { l -> (if (l.from == me) "You: " else if (c.group) c.people.firstOrNull { it.id == l.from }?.let { it.name + ": " }.orEmpty() else "") + l.body.replace('\n', ' ') } ?: if (c.group) "${c.people.size} people" else "Say hi", style = ty.bodyMedium, color = if (live) C.Answer else if (c.unread > 0) C.Text else C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); if (c.unread > 0) { Spacer(Modifier.width(8.dp)); Count(c.unread) } }
                    }
                } } }
        }
        Column(Modifier.weight(0.62f).fillMaxHeight().clip(RoundedCornerShape(30.dp)).background(C.Surface)) { if (chat == null) Empty("Pick a chat", "Or call someone from the Friends page.", Modifier.align(Alignment.CenterHorizontally).padding(top = 180.dp)) else key(chat.id) { Conversation(chat, w, now, onGroup) { onOpen(null) } } }
    }
}

@Composable
private fun Conversation(c: Talk, w: World, now: Long, onAdd: (Talk?) -> Unit, onGone: () -> Unit) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    val me = w.me?.id; val all by Social.notes.collectAsState(); val whole by Social.whole.collectAsState(); val list = all[c.id]; var info by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope(); val call = w.calls.firstOrNull { it.chat == c.id }
    val friend = c.group || w.friends.any { it.id == c.other(me)?.id }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TalkDisc(c, me, 54.dp, now); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(c.title(me), style = ty.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (c.group) "${c.people.size} people" else c.other(me)?.let { ago(ms(it.seen), now) }.orEmpty(), style = ty.bodyMedium, color = C.Muted) }
        Dot(Icons.Rounded.Info, "About this chat") { info = !info }; Spacer(Modifier.width(10.dp)); Big(if (call != null) "Join" else "Call", C.Answer, Icons.Rounded.Call, friend) { if (call != null) Room.join(call) else Room.start(c.id, c.title(me)) }
    }
    Spacer(Modifier.height(14.dp))
    if (info) { Details(c, w, onAdd, onGone); return@Column }
    val state = rememberLazyListState()
    LaunchedEffect(list?.lastOrNull()?.id) { if (!list.isNullOrEmpty()) { if (state.firstVisibleItemIndex <= 2) state.scrollToItem(0) } }
    LaunchedEffect(state, list?.size) { snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.distinctUntilChanged().collect { if (list != null && it >= list.size - 6 && list.size >= 50 && c.id !in whole) Social.pull(c.id, older = true) } }
    if (list == null) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Line) }
    else if (list.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("No messages yet. Say hi.", style = ty.bodyLarge, color = C.Muted) }
    else { val back = remember(list) { list.asReversed() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, reverseLayout = true) { itemsIndexed(back, { _, n -> n.id }) { i, n ->
            val mine = n.from == me; val above = back.getOrNull(i + 1); val below = back.getOrNull(i - 1); val opens = above == null || above.from != n.from || n.at - above.at > 600_000; val closes = below == null || below.from != n.from || below.at - n.at > 600_000; val who = c.people.firstOrNull { it.id == n.from }
            Row(Modifier.fillMaxWidth().padding(top = if (opens) 12.dp else 3.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
                if (!mine && c.group) { if (closes) Disc(who ?: Person("", name = "?", color = 7), 34.dp) else Spacer(Modifier.width(34.dp)); Spacer(Modifier.width(10.dp)) }
                Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    if (opens && !mine && c.group) Text(who?.name ?: "Someone who left", style = ty.bodySmall, color = who?.let { hue(it.color) } ?: C.Muted, modifier = Modifier.padding(start = 14.dp, bottom = 3.dp))
                    val r = 20.dp; val t = 7.dp
                    Text(n.body, style = ty.bodyLarge, color = if (mine) C.Bg else C.Text, modifier = Modifier.widthIn(max = 430.dp).clip(if (mine) RoundedCornerShape(r, if (opens) r else t, if (closes) r else t, r) else RoundedCornerShape(if (opens) r else t, r, r, if (closes) r else t)).background(if (mine) C.Line else C.Raised).then(if (n.sent == Sent.No) Modifier.clickable { Social.retry(n) } else Modifier).padding(horizontal = 16.dp, vertical = 10.dp))
                    if (n.sent == Sent.No) Text("Not sent. Press it to try again.", style = ty.bodySmall, color = C.End, modifier = Modifier.padding(4.dp)) else if (closes) Text(if (n.sent == Sent.Going) "Sending" else short(n.at), style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            } } } }
    Spacer(Modifier.height(12.dp))
    if (!friend) Text("You need to be friends to text each other.", style = ty.bodyLarge, color = C.Muted) else { var text by remember { mutableStateOf("") }; fun go() { if (text.isNotBlank()) { Social.send(c.id, text); text = "" } }
        Row(verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(text, { text = it.take(2000) }, Modifier.weight(1f), maxLines = 4, placeholder = { Text("Message", style = ty.bodyLarge, color = C.Muted) }, textStyle = ty.bodyLarge, shape = RoundedCornerShape(22.dp), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions { go() }, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Line, unfocusedBorderColor = C.Raised, cursorColor = C.Line))
            Spacer(Modifier.width(10.dp)); Dot(Icons.AutoMirrored.Rounded.Send, "Send", 56.dp, if (text.isBlank()) C.Raised else C.Line, if (text.isBlank()) C.Muted else C.Bg, text.isNotBlank()) { go() } } }
}

@Composable
private fun ColumnScope.Details(c: Talk, w: World, onAdd: (Talk?) -> Unit, onGone: () -> Unit) {
    val me = w.me?.id; val scope = rememberCoroutineScope(); var about by remember { mutableStateOf<Person?>(null) }; var leaving by remember { mutableStateOf(false) }; var name by remember(c.name) { mutableStateOf(c.name.orEmpty()) }
    fun run(what: suspend () -> Unit) { scope.launch { Social.attempt { what() }?.let { Social.problem.value = it } } }
    if (c.group) {
        Row(verticalAlignment = Alignment.CenterVertically) { Field(name, "Group name", { name = it }, Modifier.weight(1f), max = 40); if (name.isNotBlank() && name != c.name) { Spacer(Modifier.width(10.dp)); Big("Save") { run { Api.rpc("rename_group") { put("chat", c.id); put("name", name.trim()) } } } } }; Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (c.people.size < 50) Soft("Add people", icon = Icons.Rounded.PersonAdd) { onAdd(c) }; if (!leaving) Soft("Leave group", icon = Icons.Rounded.Logout) { leaving = true } else { Big("Leave ${c.name}", C.End) { run { Api.rpc("remove_person") { put("chat", c.id); put("person", me) } }; onGone() }; Soft("Stay") { leaving = false } } }; Spacer(Modifier.height(10.dp))
    }
    LazyColumn(Modifier.weight(1f)) { items(c.people, { it.id }) { p -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(p.id != me) { about = p }.padding(horizontal = 8.dp).heightIn(min = 66.dp), verticalAlignment = Alignment.CenterVertically) {
        Disc(p, 46.dp, dot = if (p.online()) C.Answer else null); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(if (p.id == me) "${p.name} (you)" else p.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("@${p.username}" + if (c.owner == p.id) ", made this group" else "", style = ty.bodyMedium, color = C.Muted) }
        if (c.group && c.owner == me && p.id != me) Soft("Remove") { run { Api.rpc("remove_person") { put("chat", c.id); put("person", p.id) } } } } } }
    about?.let { p -> androidx.compose.ui.window.Dialog({ about = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { About(p, w) { about = null } } }
}
