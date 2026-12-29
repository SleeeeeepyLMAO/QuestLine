package app.questline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Videocam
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
import app.questline.bt.*
import app.questline.proto.numberKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun Messages(t: Inbox, s: Settings, onNotices: () -> Unit = {}, onCall: () -> Unit) = Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
    var writing by remember { mutableStateOf(false) }
    val open = t.chats.firstOrNull { it.key == t.open }
    Column(Modifier.weight(0.38f).widthIn(max = 420.dp).fillMaxHeight()) {
        var gathering by remember { mutableStateOf(false) }; if (gathering) androidx.compose.ui.window.Dialog({ gathering = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Gather(t) { gathering = false } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Soft("New text", Modifier.weight(1f), Icons.Rounded.Edit) { Texts.open(null); writing = true }; if (s.groups) Soft("Group", Modifier.weight(1f), Icons.Rounded.GroupAdd) { gathering = true } }
        Spacer(Modifier.height(12.dp))
        t.problem?.let { Problem(it) }
        val feed by Notices.ui.collectAsState()
        if (t.ready && !feed.ready) Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Surface).padding(16.dp)) {
            Text(if (s.groups) "Group chats need iPhone notifications" else "Connect iPhone notifications", style = ty.titleMedium); Spacer(Modifier.height(6.dp))
            Text(if (s.groups) "They aren't connected yet, so group texts show up under each person." else "Without them, QuestLine can't tell group texts apart, so they show up under each person.", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(10.dp))
            Soft("Connect them", icon = Icons.Rounded.Notifications, color = C.Raised) { onNotices() }
        }
        if (t.hidden) Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Surface).padding(16.dp)) {
            Text("Your iPhone hides its previews", style = ty.titleMedium); Spacer(Modifier.height(6.dp))
            Text((if (s.groups) "That's why groups split up." else "So group texts still show up under each person.") + " On the iPhone: Settings, Notifications, Show Previews, Always.", style = ty.bodyMedium, color = C.Muted)
        }
        val guess = remember(t.chats) { Texts.guess(t.chats) }
        guess?.let { g -> Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Raised).padding(16.dp)) {
            Text(g.people.joinToString(" and ") { it.title.substringBefore(' ') } + " answer each other", style = ty.titleMedium); Spacer(Modifier.height(4.dp)); Text("Is that a group chat?", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Big("Yes, put it together") { Texts.gather(g.people.map { it.title to it.address }, "", g.ids) }; Soft("No") { Texts.notGroup(g) } } } }
        LazyColumn(Modifier.weight(1f)) {
            items(t.chats, { it.key }) { c ->
                Row(Modifier.fillMaxWidth().animateItem(Motion.base(), Motion.slow(), Motion.quick()).clip(RoundedCornerShape(18.dp)).paint(shade(if (c.key == t.open) C.Raised else C.Bg))
                    .clickable(role = Role.Button) { writing = false; Texts.open(c.key) }.heightIn(min = 76.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChatFace(c); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row { Text(c.title, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Text(short(c.last), style = ty.bodySmall, color = C.Muted) }
                        Text(c.messages.lastOrNull()?.let { if (it.state != Delivery.Received) "You: ${it.text}" else if (c.group && it.from.isNotEmpty()) "${it.from.substringBefore(' ')}: ${it.text}" else it.text }.orEmpty().replace('\n', ' '), style = ty.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (c.unread > 0) C.Text else C.Muted)
                    }
                    if (c.unread > 0) { Spacer(Modifier.width(10.dp)); Count(c.unread) }
                }
            }
            if (!s.groups && t.left > 0) item("left") { Text(if (t.left == 1) "1 group text left out. You can turn group texts on in Settings." else "${t.left} group texts left out. You can turn group texts on in Settings.", style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) }
            if (t.chats.isNotEmpty()) item("note") { Text("Your iPhone only hands over recent texts. QuestLine keeps every one it gets, so this list grows from here.", style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(12.dp)) }
        }
    }
    Box(Modifier.weight(0.62f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface)) {
        Box(Modifier.fillMaxSize().arrive(open?.key ?: writing, 8.dp)) { when {
            open != null -> key(open.key) { Thread(open, t.chats.filter { it.group }, s, onCall) }
            writing -> NewText(t) { writing = false }
            else -> Column(Modifier.align(Alignment.Center).padding(32.dp).widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (t.chats.isEmpty()) "No texts yet" else "Pick a conversation", style = ty.headlineMedium); Spacer(Modifier.height(8.dp))
                Text("Texts you send from the iPhone itself don't show up here. Apple only shares the ones you receive.", style = ty.bodyLarge, color = C.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } }
    }
}

@Composable
private fun Problem(text: String) = Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Surface).padding(16.dp)) {
    Text(text, style = ty.titleMedium); Spacer(Modifier.height(6.dp))
    Text("On the iPhone, open Settings, then Bluetooth, and tap the (i) next to your Quest. Turn on Show Notifications and Sync Contacts. It retries by itself.", style = ty.bodyMedium, color = C.Muted)
}

@Composable
private fun Thread(c: Chat, groups: List<Chat>, s: Settings, onCall: () -> Unit) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    var editing by remember(c.key) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChatFace(c, 52.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, style = ty.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.group) Text(c.members.joinToString(", ") { it.name }.ifEmpty { "Group chat" }, style = ty.bodyMedium, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) else if (c.name.isNotEmpty()) Text(c.address, style = ty.bodyMedium, color = C.Muted)
        }
        Spacer(Modifier.width(10.dp))
        if (c.group) Soft(if (editing) "Back" else "People", icon = Icons.Rounded.Group) { editing = !editing }
        else if (editing) Soft("Back") { editing = false }
        else { Soft("Group", icon = Icons.Rounded.GroupAdd) { editing = true }; Spacer(Modifier.width(10.dp)); Soft("FaceTime", icon = Icons.Rounded.Videocam) { faceTime(c.address, "I'm in VR, hop on FaceTime with me:"); onCall() }
            if ('@' !in c.address) { Spacer(Modifier.width(10.dp)); Soft("Call", icon = Icons.Rounded.Call) { Phone.dial(c.address) } } }
    }
    Spacer(Modifier.height(12.dp))
    if (editing) { if (c.group) People(c) { editing = false } else Sort(c, groups) { editing = false }; return@Column }
    val list = rememberLazyListState()
    LaunchedEffect(c.key, c.messages.size) { if (c.messages.isNotEmpty()) { if (list.layoutInfo.totalItemsCount <= 1) list.scrollToItem(c.messages.lastIndex) else list.animateScrollToItem(c.messages.lastIndex) } }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        itemsIndexed(c.messages, { _, it -> it.id }) { i, m ->
            val mine = m.state != Delivery.Received; val before = c.messages.getOrNull(i - 1)
            val opens = c.group && !mine && (before == null || before.state != Delivery.Received || before.from != m.from)
            Row(Modifier.fillMaxWidth().animateItem(Motion.base(), Motion.slow(), Motion.quick()), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                if (c.group && !mine) { if (opens) Face(m.from, 38.dp, address = m.fromAddress) else Spacer(Modifier.width(38.dp)); Spacer(Modifier.width(10.dp)) }
                Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    if (opens) Text(m.from, style = ty.bodySmall, color = C.Line, modifier = Modifier.padding(start = 6.dp, bottom = 3.dp))
                    Text(m.text, style = ty.bodyLarge, color = if (mine) C.Bg else C.Text, modifier = Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(18.dp)).background(if (mine) C.Line else C.Raised)
                        .then(if (m.state == Delivery.Failed) Modifier.clickable { Texts.retry(c, m) } else Modifier).padding(horizontal = 16.dp, vertical = 10.dp))
                    app.questline.call.FaceTime.find(m.text)?.let { url -> Spacer(Modifier.height(6.dp)); Soft("Join FaceTime from VR", icon = Icons.Rounded.Videocam, color = C.Raised) { join(url); onCall() } }
                    Text(when (m.state) { Delivery.Sending -> "Sending"; Delivery.Failed -> "Not sent. Press the text to try again."; else -> short(m.time) }, style = ty.bodySmall, color = if (m.state == Delivery.Failed) C.End else C.Muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
    c.messages.lastOrNull()?.takeIf { it.state == Delivery.Received && it.seen }?.let {
        Text("Opened on your iPhone. If you answered there, Apple doesn't share that with QuestLine.", style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
    }
    Spacer(Modifier.height(12.dp))
    if (!c.ready) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).glass(18.dp, C.Raised).padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Check who's in this group before you reply.", style = ty.bodyLarge, modifier = Modifier.weight(1f)); Spacer(Modifier.width(12.dp)); Soft("Check people", color = C.Surface) { editing = true }
    } else {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { s.quick.forEach { q -> Soft(q) { Texts.send(c, q) } } }
        Spacer(Modifier.height(10.dp))
        Compose(c.key) { Texts.send(c, it) }
    }
}

/** You know who is in your groups, even when the iPhone doesn't say. */
@Composable
private fun Gather(t: Inbox, onDone: () -> Unit) = app.questline.home.Sheet("iPhone group", onDone, 620.dp) {
    var name by remember { mutableStateOf("") }; var on by remember { mutableStateOf(emptyMap<String, Pair<String, String>>()) }; var find by remember { mutableStateOf("") }
    Text("Pick everyone in the group except you. Their texts land in it from now on, unless the iPhone says one was only for you.", style = ty.bodyLarge, color = C.Muted); Spacer(Modifier.height(14.dp))
    app.questline.home.Field(name, "Group name, like on your iPhone", { name = it }, max = 60); Spacer(Modifier.height(8.dp)); app.questline.home.Field(find, "Search", { find = it }); Spacer(Modifier.height(8.dp))
    val all = remember(t.chats, t.book) { (t.chats.filter { !it.group && it.address.isNotEmpty() }.map { it.title to it.address } + t.book.map { it.name to it.number }).distinctBy { numberKey(it.second) } }
    LazyColumn(Modifier.weight(1f, false).heightIn(max = 300.dp)) { items(all.filter { find.isBlank() || it.first.contains(find.trim(), true) || find.trim() in it.second }.take(60), { numberKey(it.second) }) { p -> val k = numberKey(p.second); val sel = k in on
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Checkbox) { on = if (sel) on - k else on + (k to p) }.padding(horizontal = 10.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) { Face(p.first, 42.dp, address = p.second); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(p.first, style = ty.titleMedium, maxLines = 1); Text(p.second, style = ty.bodySmall, color = C.Muted) }; Icon(if (sel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (sel) C.Line else C.Muted) } } }
    Spacer(Modifier.height(16.dp)); Big(if (on.size < 2) "Pick at least two" else "Make the group", enabled = on.size >= 2) { Texts.gather(on.values.toList(), name); onDone() }
}

/** Texts that came in without a notification don't say they're from a group. Here you say it. */
@Composable
private fun ColumnScope.Sort(c: Chat, groups: List<Chat>, onDone: () -> Unit) {
    var picked by remember { mutableStateOf(setOf<String>()) }; var name by remember { mutableStateOf("") }
    val texts = remember(c.messages) { c.messages.filter { it.state == Delivery.Received }.takeLast(60).reversed() }
    Text("Which of these were sent in a group?", style = ty.titleMedium); Spacer(Modifier.height(10.dp))
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(texts, { it.id }) { m -> val on = m.id in picked
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Raised).clickable(role = Role.Checkbox) { picked = if (on) picked - m.id else picked + m.id }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (on) C.Line else C.Muted); Spacer(Modifier.width(12.dp))
                Text(m.text.replace('\n', ' '), style = ty.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp)); Text(short(m.time), style = ty.bodySmall, color = C.Muted)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    if (picked.isEmpty()) { Text("Press the texts that belong in a group.", style = ty.bodyMedium, color = C.Muted); return }
    if (groups.isNotEmpty()) { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { groups.forEach { g -> Soft(g.title, icon = Icons.Rounded.Group) { Texts.move(c, picked, g.key); onDone() } } }; Spacer(Modifier.height(10.dp)) }
    Text("New group? Type its name exactly as on your iPhone, so new texts land there too.", style = ty.bodySmall, color = C.Muted); Spacer(Modifier.height(6.dp))
    Compose("group", hint = "Group name", button = "Move") { n -> Texts.move(c, picked, "", n); onDone() }
}

/** iPhones name a group but not everyone in it, and a reply to the wrong list starts a new chat. So you check it once. */
@Composable
private fun ColumnScope.People(c: Chat, onDone: () -> Unit) {
    val t by Texts.ui.collectAsState(); var list by remember(c.key) { mutableStateOf(c.members) }; var find by remember { mutableStateOf("") }
    Text("Everyone in the group except you", style = ty.titleMedium); Spacer(Modifier.height(4.dp))
    Text("It has to match the group on your iPhone exactly. If someone is missing or extra, your reply starts a new chat instead.", style = ty.bodyMedium, color = C.Muted); Spacer(Modifier.height(12.dp))
    LazyColumn(Modifier.weight(1f)) {
        items(list, { "m" + it.name + it.address }) { m ->
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(m.name, 40.dp, address = m.address); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(m.name, style = ty.titleMedium, maxLines = 1); Text(m.address.ifEmpty { "Find them below, then remove this one" }, style = ty.bodyMedium, color = if (m.address.isEmpty()) C.End else C.Muted) }
                IconButton({ list = list - m }, Modifier.size(52.dp)) { Icon(Icons.Rounded.Close, "Remove ${m.name}", tint = C.Muted) }
            }
        }
        item("find") { Spacer(Modifier.height(6.dp)); OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Add someone from your contacts") }, textStyle = ty.titleMedium, shape = RoundedCornerShape(16.dp)); Spacer(Modifier.height(6.dp)) }
        if (find.isNotBlank()) items(t.book.filter { b -> (b.name.contains(find.trim(), true) || b.number.contains(find.trim())) && list.none { it.address.isNotEmpty() && numberKey(it.address) == numberKey(b.number) } }.take(20), { "b" + it.name + it.number }) { b ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { list = list.filterNot { it.address.isEmpty() && it.name.equals(b.name, true) } + Member(b.name, b.number); find = "" }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(b.name, 40.dp, address = b.number); Spacer(Modifier.width(12.dp)); Text(b.name, style = ty.titleMedium, modifier = Modifier.weight(1f), maxLines = 1); Text(b.number, style = ty.bodyMedium, color = C.Muted)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    val good = list.isNotEmpty() && list.all { it.address.isNotEmpty() }
    Toggle("Their texts land here", "When the iPhone doesn't say where a text belongs.", c.catches) { Texts.catches(c.key, it) }; Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Big("This is everyone", enabled = good) { Texts.setMembers(c.key, list, true); onDone() }; var sure by remember { mutableStateOf(false) }; Soft(if (sure) "Delete it here" else "Delete group", icon = Icons.Rounded.Delete) { if (sure) Texts.forget(c.key) else sure = true } }
}

@Composable
private fun Compose(key: String, enabled: Boolean = true, hint: String = "Text", button: String = "Send", onSend: (String) -> Unit) {
    var s by remember(key) { mutableStateOf("") }
    val go = { if (s.isNotBlank() && enabled) { onSend(s); s = "" } }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(s, { s = it }, Modifier.weight(1f), placeholder = { Text(hint, style = ty.bodyLarge) }, textStyle = ty.bodyLarge, maxLines = 4, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { go() }))
        Big(button, enabled = s.isNotBlank() && enabled) { go() }
    }
}

@Composable
private fun NewText(t: Inbox, onDone: () -> Unit) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    var to by remember { mutableStateOf("") }; var pick by remember { mutableStateOf<Book?>(null) }
    val typed = to.trim(); val number = pick?.number ?: typed.takeIf { x -> '@' in x || (x.count { it.isDigit() } >= 3 && x.none { it.isLetter() }) }
    Text("New text", style = ty.headlineMedium); Spacer(Modifier.height(12.dp))
    OutlinedTextField(pick?.name ?: to, { to = it; pick = null }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name, number or Apple ID email") }, textStyle = ty.titleMedium, shape = RoundedCornerShape(16.dp))
    Spacer(Modifier.height(10.dp))
    LazyColumn(Modifier.weight(1f)) {
        if (pick == null) items(t.book.filter { typed.isEmpty() || it.name.contains(typed, true) || (typed.any(Char::isDigit) && numberKey(it.number).contains(numberKey(typed))) }) { b ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { pick = b }.heightIn(min = 60.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(b.name, 40.dp, address = b.number); Spacer(Modifier.width(12.dp)); Text(b.name, style = ty.titleMedium, modifier = Modifier.weight(1f), maxLines = 1); Text(b.number, style = ty.bodyMedium, color = C.Muted)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Compose("new", number != null) { s -> number?.let { Texts.send(it, s); Texts.open(numberKey(it)); onDone() } }
}

fun short(ms: Long): String {
    if (ms == 0L) return ""
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return when {
        d.toLocalDate() == LocalDate.now() -> d.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        d.toLocalDate().isAfter(LocalDate.now().minusDays(6)) -> d.format(DateTimeFormatter.ofPattern("EEE"))
        else -> d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
    }
}
