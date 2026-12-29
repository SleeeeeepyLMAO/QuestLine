package app.questline.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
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
    var view by remember { mutableStateOf<Note?>(null) }; var spot by remember { mutableStateOf<Pair<String, String>?>(null) }; var look by remember { mutableStateOf<String?>(null) }; var found by remember { mutableStateOf<List<Note>>(emptyList()) }
    LaunchedEffect(look) { val q = look?.trim().orEmpty(); if (q.length < 2) found = emptyList() else { delay(300); found = Social.find(q) } }
    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(0.38f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) { Title("Chats", Modifier.weight(1f)); Dot(if (look == null) Icons.Rounded.Search else Icons.Rounded.Close, if (look == null) "Search" else "Stop searching") { look = if (look == null) "" else null }; Spacer(Modifier.width(8.dp)); Dot(Icons.Rounded.GroupAdd, "New group") { onGroup(null) } }; Spacer(Modifier.height(14.dp))
            AnimatedVisibility(look != null) { Field(look.orEmpty(), "Search chats and messages", { look = it }, Modifier.padding(bottom = 12.dp)) }
            val q = look?.trim().orEmpty(); val show = if (q.isEmpty()) w.chats else w.chats.filter { c -> c.title(me).contains(q, true) || c.people.any { it.id != me && (it.name.contains(q, true) || it.username.contains(q, true)) } }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (q.length >= 2) { if (found.isEmpty() && show.isEmpty()) item("none") { Text("Nothing found", style = ty.bodyLarge, color = C.Muted, modifier = Modifier.padding(12.dp)) }
                    items(found, { "f" + it.id }) { n -> val c = w.chats.firstOrNull { it.id == n.chat }; Column(Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { spot = null; onOpen(n.chat); spot = n.chat to n.id }.padding(12.dp)) {
                        Row { Text((if (n.from == me) "You" else w.person(n.from)?.name ?: "Someone") + (c?.let { if (it.group) " in ${it.name}" else if (n.from == me) " to ${it.title(me)}" else "" }.orEmpty()), style = ty.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Text(short(n.at), style = ty.bodySmall, color = C.Muted) }; Text(n.body.replace('\n', ' '), style = ty.bodyMedium, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) } } }
                items(show, { it.id }) { c ->
                val i = remember { MutableInteractionSource() }; val live = w.calls.any { it.chat == c.id }
                Row(Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(20.dp)).background(hovered(if (c.id == open) C.Raised else C.Bg, i)).clickable(i, ripple(), role = Role.Button) { spot = null; onOpen(c.id) }.padding(horizontal = 12.dp).heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically) {
                    TalkDisc(c, me, 52.dp, now); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row { Text(c.title(me), style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); c.last?.let { Spacer(Modifier.width(8.dp)); Text(short(ms(it.at)), style = ty.bodySmall, color = C.Muted) } }
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(if (live) "Call going on" else c.last?.let { l -> (if (l.from == me) "You: " else if (c.group) c.people.firstOrNull { it.id == l.from }?.let { it.name + ": " }.orEmpty() else "") + l.words } ?: if (c.group) "${c.people.size} people" else "Say hi", style = ty.bodyMedium, color = if (live) C.Answer else if (c.unread > 0) C.Text else C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); if (c.muted) { Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.NotificationsOff, "Muted", Modifier.size(16.dp), C.Muted) }; if (c.pinned) { Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.PushPin, "Pinned", Modifier.size(16.dp), C.Muted) }; if (c.unread > 0) { Spacer(Modifier.width(8.dp)); Count(c.unread) } }
                    }
                } } }
        }
        Column(Modifier.weight(0.62f).fillMaxHeight().clip(RoundedCornerShape(30.dp)).glass(30.dp, C.Surface)) { if (chat == null) Empty("Pick a chat", "Or call someone from the Friends page.", Modifier.align(Alignment.CenterHorizontally).padding(top = 180.dp)) else key(chat.id) { Conversation(chat, w, now, spot?.takeIf { it.first == chat.id }?.second, onGroup, { onOpen(null) }) { view = it } } }
    }
    view?.let { n -> Viewer(n, if (n.from == me) "You" else w.person(n.from)?.name.orEmpty()) { view = null } }
    }
}

/** "Today", "Yesterday" or the date. */
fun day(at: Long): String { val z = java.time.ZoneId.systemDefault(); val d = java.time.Instant.ofEpochMilli(at).atZone(z).toLocalDate(); val now = java.time.LocalDate.now(z)
    return when { d == now -> "Today"; d == now.minusDays(1) -> "Yesterday"; d.isAfter(now.minusDays(7)) -> d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()); else -> d.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)) } }

private val LINK = Regex("https?://[^\\s<>\"]+[^\\s<>\".,!?)]")
/** An invite somebody pasted or sent. */
private val INVITE = Regex("QuestLine invite: ([a-z2-9]{8})", RegexOption.IGNORE_CASE)
private fun linked(text: String, color: Color, me: String? = null): AnnotatedString = buildAnnotatedString { var at = 0
    LINK.findAll(text).forEach { m -> append(text.substring(at, m.range.first)); withLink(LinkAnnotation.Url(m.value, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))) { append(m.value) }; at = m.range.last + 1 }; append(text.substring(at))
    if (me != null) Regex("@(" + Regex.escape(me) + "|everyone)(?![\\w])", RegexOption.IGNORE_CASE).findAll(text).forEach { addStyle(SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight(600), background = color.copy(alpha = 0.18f)), it.range.first, it.range.last + 1) } }

/** What you were writing, kept while you look at another chat. */
private val unsent = mutableStateMapOf<String, String>()
/** Any reaction works with Plus. These are one press away. */
private val MORE = listOf("🤣", "😭", "💀", "👀", "🙏", "👏", "💯", "🎉", "😎", "🤔", "😡", "🥶", "🤯", "😴", "🙌", "💪", "🫡", "🤝", "✨", "⚡", "🏆", "🦍", "🍌", "🎁", "🎄", "❄️", "🚀", "🐐")
private val EMOJI = listOf("❤️", "😂", "👍", "👎", "😮", "😢", "🔥", "🎮")

@Composable
internal fun Conversation(c: Talk, w: World, now: Long, spot: String?, onAdd: (Talk?) -> Unit, onGone: () -> Unit, onSide: (() -> Unit)? = null, onEdit: (() -> Unit)? = null, onView: (Note) -> Unit) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    val me = w.me?.id; val all by Social.notes.collectAsState(); val whole by Social.whole.collectAsState(); val list = all[c.id]; var info by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope(); val call = w.calls.firstOrNull { it.chat == c.id }
    val friend = c.group || w.friends.any { it.id == c.other(me)?.id }; val typing by Social.typing.collectAsState(); val writers = typing.keys.filter { it.first == c.id }.mapNotNull { k -> c.people.firstOrNull { it.id == k.second }?.name }
    var chosen by remember { mutableStateOf<String?>(null) }; var reply by remember { mutableStateOf<Note?>(null) }; var editing by remember { mutableStateOf<Note?>(null) }; var gallery by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (c.community != null) Icon(if (c.mods) Icons.Rounded.Campaign else Icons.Rounded.Tag, null, Modifier.size(30.dp), C.Line) else TalkDisc(c, me, 54.dp, now); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(c.title(me), style = ty.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AnimatedContent(when { writers.isEmpty() -> null; !c.group -> "Typing"; writers.size == 1 -> "${writers[0]} is typing"; else -> "${writers.size} people are typing" }, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "typing") { t ->
                if (t != null) Row(verticalAlignment = Alignment.CenterVertically) { Text(t, style = ty.bodyMedium, color = C.Line); Spacer(Modifier.width(8.dp)); Dots() } else Text(if (c.community != null) c.topic.ifEmpty { if (c.people.size > 1) "${c.people.size} people" else "" } else if (c.group) "${c.people.size} people" else c.other(me)?.let { ago(ms(it.seen), now) }.orEmpty(), style = ty.bodyMedium, color = C.Muted) } }
        if (c.community != null) { onEdit?.let { Dot(Icons.Rounded.Tune, "Channel settings", onClick = it); Spacer(Modifier.width(10.dp)) }; onSide?.let { Dot(Icons.Rounded.Group, "People", onClick = it) } } else { Dot(Icons.Rounded.Info, "About this chat") { info = !info }; Spacer(Modifier.width(10.dp)); Big(if (call != null) "Join" else "Call", C.Answer, Icons.Rounded.Call, friend) { if (call != null) Room.join(call) else Room.start(c.id, c.title(me)) } }
    }
    Spacer(Modifier.height(14.dp))
    // Editing borrows the text field. Your own draft comes back afterwards.
    var kept by remember { mutableStateOf("") }
    fun stop() { if (editing != null) { editing = null; if (kept.isEmpty()) unsent.remove(c.id) else unsent[c.id] = kept } }
    DisposableEffect(Unit) { onDispose { stop() } }
    if (info) { Details(c, w, onAdd, onGone); return@Column }
    val state = rememberLazyListState()
    LaunchedEffect(list?.lastOrNull()?.id) { if (!list.isNullOrEmpty() && ((spot == null && state.firstVisibleItemIndex <= 2) || (list.last().from == me && (spot == null || list.last().sent == Sent.Going)))) state.animateScrollToItem(0) }
    LaunchedEffect(state, list?.size) { snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.distinctUntilChanged().collect { if (list != null && it >= list.size - 6 && list.size >= 50 && c.id !in whole) Social.pull(c.id, older = true) } }
    var lit by remember { mutableStateOf<String?>(null) }
    suspend fun jump(id: String) { if (Social.reach(c.id, id)) { val at = Social.notes.value[c.id].orEmpty().asReversed().indexOfFirst { it.id == id }; if (at >= 0) { delay(80); state.scrollToItem(at, -200); lit = id; delay(1600); lit = null } } }
    LaunchedEffect(spot) { if (spot != null) jump(spot) }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (list == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = C.Line)
        else if (list.isEmpty()) Text("No messages yet. Say hi.", style = ty.bodyLarge, color = C.Muted, modifier = Modifier.align(Alignment.Center))
        else { val back = remember(list) { list.asReversed() }; val mineLast = remember(list) { list.lastOrNull { it.from == me && !it.gone }?.id }
            LazyColumn(Modifier.fillMaxSize(), state, reverseLayout = true) { itemsIndexed(back, { _, n -> n.id }, { _, n -> n.media?.kind ?: "text" }) { i, n ->
                val above = back.getOrNull(i + 1); val below = back.getOrNull(i - 1); val fresh = above == null || day(above.at) != day(n.at); val opens = fresh || above == null || above.from != n.from || n.at - above.at > 600_000; val closes = below == null || below.from != n.from || below.at - n.at > 600_000
                val read = if (n.id == mineLast && n.sent == Sent.Yes) { val r = c.reads.orEmpty().filterValues { ms(it) >= n.at }.keys; val others = c.people.count { it.id != me }; if (r.isEmpty() || c.community != null) "Sent" else if (!c.group) "Read" else if (r.size >= others) "Read by everyone" else "Read by ${r.size}" } else null
                Column(Modifier.fillMaxWidth().animateItem()) {
                    if (fresh) Text(day(n.at), style = ty.bodySmall, color = C.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 18.dp, bottom = 4.dp))
                    Bubble(n, c, me, opens, closes, read, chosen == n.id, lit == n.id, friend, { chosen = if (chosen == n.id) null else n.id }, { onView(n) }, { scope.launch { jump(it) } }, { stop(); reply = n; chosen = null }, { if (editing == null) kept = unsent[c.id].orEmpty(); editing = n; reply = null; chosen = null; unsent[c.id] = n.body })
                }
            } } }
        androidx.compose.animation.AnimatedVisibility(remember { derivedStateOf { state.firstVisibleItemIndex > 6 } }.value, Modifier.align(Alignment.BottomEnd).padding(8.dp), fadeIn(tween(160)) + scaleIn(tween(160), 0.8f), fadeOut(tween(120)) + scaleOut(tween(120), 0.8f)) { Dot(Icons.Rounded.ArrowDownward, "Newest message") { scope.launch { state.scrollToItem(0) } } }
    }
    Spacer(Modifier.height(12.dp))
    if (c.mods && c.rank < 1) Text("Only the people who run this room can post here.", style = ty.bodyLarge, color = C.Muted)
    else if (!friend) Text("You need to be friends to text each other.", style = ty.bodyLarge, color = C.Muted)
    else Writer(c, me, reply, editing, { reply = null; stop() }, { gallery = true })
    if (gallery) Dialog({ gallery = false }, DialogProperties(usePlatformDefaultWidth = false)) { Gallery({ gallery = false }) { l, t -> Social.send(c.id, l, t, reply?.quote); reply = null } }
}

@Composable
private fun Dots() { val t = rememberInfiniteTransition(label = "dots"); Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(3) { n -> val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(480), RepeatMode.Reverse, StartOffset(n * 160)), label = "dot"); Box(Modifier.size(6.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(C.Line)) } } }

/** One message, with everything you can do to it. */
@Composable
private fun Bubble(n: Note, c: Talk, me: String?, opens: Boolean, closes: Boolean, read: String?, chosen: Boolean, lit: Boolean, may: Boolean, onChoose: () -> Unit, onView: () -> Unit, onQuote: (String) -> Unit, onReply: () -> Unit, onEdit: () -> Unit) {
    val mine = n.from == me; val who = c.people.firstOrNull { it.id == n.from }; val i = remember { MutableInteractionSource() }; val over by i.collectIsHoveredAsState(); val clip = LocalClipboardManager.current
    val glow by animateFloatAsState(if (lit) 0.35f else 0f, tween(300), label = "found"); val more by animateFloatAsState(if (over || chosen) 1f else 0f, tween(140), label = "more"); val done = n.sent == Sent.Yes && !n.gone
    val r = 20.dp; val t = 7.dp; val shape = if (mine) RoundedCornerShape(r, if (opens) r else t, if (closes) r else t, r) else RoundedCornerShape(if (opens) r else t, r, r, if (closes) r else t)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Line.copy(alpha = glow)).hoverable(i).padding(top = if (opens) 10.dp else 3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
            if (!mine && c.group) { if (closes) Disc(who ?: Person("", name = "?", color = 7), 34.dp) else Spacer(Modifier.width(34.dp)); Spacer(Modifier.width(10.dp)) }
            if (mine && done) More(more, onChoose)
            Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (opens && !mine && c.group) Name(who ?: Person("", name = "Someone who left"), ty.bodySmall, Modifier.padding(start = 14.dp, bottom = 3.dp), who?.let { hue(it.color) } ?: C.Muted)
                n.reply?.let { q -> val by = if (q.from == me) "You" else c.people.firstOrNull { it.id == q.from }?.name ?: "Someone who left"
                    Row(Modifier.padding(bottom = 3.dp).widthIn(max = 380.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(C.Raised.copy(alpha = 0.6f)).clickable(role = Role.Button) { onQuote(q.id) }) { Box(Modifier.width(4.dp).fillMaxHeight().background(C.Line)); Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) { Text(by, style = ty.bodySmall, color = C.Line); Text(words(q.body, q.kind, q.gone), style = ty.bodyMedium, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) } } }
                val ink = if (mine) C.Bg else C.Text; val back = remember(mine, C.look, C.Mine) { if (mine) androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(C.Line, androidx.compose.ui.graphics.Color.White, 0.28f), C.Line)) else androidx.compose.ui.graphics.SolidColor(C.Raised) }
                if (n.gone) Text(if (mine) "You unsent a message" else "Unsent a message", style = ty.bodyLarge, color = C.Muted, modifier = Modifier.clip(shape).border(1.dp, C.Raised, shape).padding(horizontal = 16.dp, vertical = 10.dp))
                else {
                    if (n.media != null && n.media.kind != "voice") Picture(n, if (n.body.isEmpty()) shape else RoundedCornerShape(r), onView)
                    if (n.media?.kind == "voice") Box(Modifier.clip(shape).background(back).padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) { VoiceNote(n, ink) }
                    if (n.body.isNotEmpty()) { if (n.media != null) Spacer(Modifier.height(3.dp)); Text(remember(n.body, ink) { linked(n.body, ink, if (c.community != null) Social.me?.username else null) }, style = ty.bodyLarge, color = ink, modifier = Modifier.widthIn(max = 430.dp).clip(shape).background(back).clickable { if (n.sent == Sent.No) Social.retry(n) else if (done) onChoose() }.padding(horizontal = 16.dp, vertical = 10.dp)) }
                }
                if (!n.gone) INVITE.find(n.body)?.let { m -> Spacer(Modifier.height(6.dp)); Soft("See the room", icon = Icons.Rounded.Forum) { Here.invite = m.groupValues[1].lowercase() } }
                if (n.reactions.isNotEmpty()) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { n.reactions.groupBy { it.emoji }.forEach { (e, l) -> val on = l.any { it.who == me }
                    Row(Modifier.clip(CircleShape).background(if (on) C.Line.copy(alpha = 0.3f) else C.Raised).clickable(may, role = Role.Button) { Social.react(n, e) }.padding(horizontal = 10.dp, vertical = 4.dp)) { Text(e, style = ty.bodyMedium); if (l.size > 1) { Spacer(Modifier.width(5.dp)); Text("${l.size}", style = ty.bodyMedium) } } } }
                if (n.sent == Sent.No) Row(verticalAlignment = Alignment.CenterVertically) { Text("Not sent", style = ty.bodySmall, color = C.End); TextButton({ Social.retry(n) }) { Text("Try again", color = C.Line) }; TextButton({ Social.drop(n) }) { Text("Remove", color = C.Muted) } }
                else if (closes || read != null || n.edited) Text(listOfNotNull(if (n.sent == Sent.Going) (if (n.media != null) "Sending ${(n.part * 100).toInt()}%" else "Sending") else short(n.at), "Edited".takeIf { n.edited }, read).joinToString("  "), style = ty.bodySmall, color = C.Muted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
            if (!mine && done) More(more, onChoose)
        }
        AnimatedVisibility(chosen && done, Modifier.align(if (mine) Alignment.End else Alignment.Start), fadeIn(tween(140)) + expandVertically(tween(180)), fadeOut(tween(100)) + shrinkVertically(tween(150))) {
            Column(Modifier.padding(top = 6.dp, bottom = 6.dp, start = if (!mine && c.group) 44.dp else 0.dp).clip(RoundedCornerShape(20.dp)).background(C.Bg).padding(8.dp)) {
                if (may) Row { EMOJI.forEach { e -> val h = remember { MutableInteractionSource() }; Box(Modifier.size(46.dp).touch(h).clip(CircleShape).background(hovered(if (n.reactions.any { it.who == me && it.emoji == e }) C.Line.copy(alpha = 0.35f) else C.Bg, h)).clickable(h, ripple(), role = Role.Button) { Social.react(n, e); onChoose() }, contentAlignment = Alignment.Center) { Text(e, style = ty.titleLarge) } } }
                if (may && Social.me?.plus == true) Row(Modifier.widthIn(max = 400.dp).horizontalScroll(rememberScrollState())) { MORE.forEach { e -> Box(Modifier.size(46.dp).clip(CircleShape).clickable(role = Role.Button) { Social.react(n, e); onChoose() }, contentAlignment = Alignment.Center) { Text(e, style = ty.titleLarge) } } }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!mine && c.community != null && c.rank > rankOf(who?.role)) Soft("Take down", icon = Icons.Rounded.Delete) { Social.takeDown(n); onChoose() }
                    if (may) Soft("Reply", icon = Icons.AutoMirrored.Rounded.Reply, onClick = onReply)
                    if (n.body.isNotEmpty()) Soft("Copy", icon = Icons.Rounded.ContentCopy) { clip.setText(AnnotatedString(n.body)); onChoose() }
                    if (mine && may) { if (n.body.isNotEmpty() && System.currentTimeMillis() - n.at < 14 * 60_000) Soft("Edit", icon = Icons.Rounded.Edit, onClick = onEdit); Soft("Unsend", icon = Icons.Rounded.Delete) { Social.unsend(n); onChoose() } }
                } } }
    }
}

@Composable
private fun RowScope.More(show: Float, onClick: () -> Unit) = Box(Modifier.align(Alignment.CenterVertically).padding(horizontal = 6.dp).size(36.dp).graphicsLayer { alpha = show }.clip(CircleShape).background(C.Raised).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "React or reply" }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MoreHoriz, null, Modifier.size(20.dp), C.Muted) }

/** Where you write, talk, or pick something to send. */
@Composable
private fun Writer(c: Talk, me: String?, reply: Note?, editing: Note?, onDone: () -> Unit, onGallery: () -> Unit) {
    val x = LocalContext.current; val scope = rememberCoroutineScope(); val text = unsent[c.id].orEmpty(); val voice = remember { Voice(x) }; var talking by remember { mutableStateOf(false) }; var secs by remember { mutableIntStateOf(0) }; var loud by remember { mutableFloatStateOf(0f) }
    fun go() { if (text.isBlank()) return; if (editing != null) Social.edit(editing, text) else Social.send(c.id, text, reply?.quote); unsent.remove(c.id); onDone() }
    fun talk() { if (voice.start()) { talking = true; secs = 0 } else Social.problem.value = "The mic didn't start. Another app may be using it." }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) talk() else Social.problem.value = "QuestLine needs the microphone for voice messages." }
    fun finish() { val v = voice.done(); talking = false; if (v != null) { Social.send(c.id, listOf(v), "", reply?.quote); onDone() } }
    DisposableEffect(c.id) { onDispose { if (talking) voice.drop() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (talking) { voice.drop(); talking = false } }
    LaunchedEffect(talking) { while (talking) { secs = voice.seconds; loud = voice.loud(); if (secs >= 180) finish(); delay(90) } }
    AnimatedVisibility(reply != null || editing != null, enter = fadeIn(tween(140)) + expandVertically(tween(180)), exit = fadeOut(tween(100)) + shrinkVertically(tween(150))) {
        val q = remember { mutableStateOf<Pair<String, String>?>(null) }; (editing?.let { "Editing" to it.body } ?: reply?.let { ("Reply to " + if (it.from == me) "yourself" else c.people.firstOrNull { p -> p.id == it.from }?.name.orEmpty()) to words(it.body, it.media?.kind) })?.let { q.value = it }
        Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).glass(16.dp, C.Raised).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(q.value?.first.orEmpty(), style = ty.bodySmall, color = C.Line); Text(q.value?.second.orEmpty().replace('\n', ' '), style = ty.bodyMedium, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Dot(Icons.Rounded.Close, "Cancel", 40.dp) { onDone() } } }
    if (talking) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).glass(28.dp, C.Raised).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(Icons.Rounded.Delete, "Throw away", 48.dp, C.Bg) { voice.drop(); talking = false }; Spacer(Modifier.width(16.dp)); val l by animateFloatAsState(loud, tween(90), label = "loud")
        Box(Modifier.size(18.dp).graphicsLayer { scaleX = 0.7f + l * 0.7f; scaleY = scaleX }.clip(CircleShape).background(C.End)); Spacer(Modifier.width(14.dp)); Text("Recording  ${clock(secs.toLong())}", style = ty.titleMedium, modifier = Modifier.weight(1f)); Dot(Icons.AutoMirrored.Rounded.Send, "Send voice message", 52.dp, C.Line, C.Bg) { finish() } }
    else Row(verticalAlignment = Alignment.Bottom) {
        if (editing == null) { Dot(Icons.Rounded.AddPhotoAlternate, "Send photos, videos or GIFs", 56.dp, onClick = onGallery); Spacer(Modifier.width(10.dp)) }
        OutlinedTextField(text, { unsent[c.id] = it.take(if (Social.me?.plus == true) 4000 else 2000); if (it.isNotBlank() && editing == null) Social.type(c.id) }, Modifier.weight(1f), maxLines = 4, placeholder = { Text("Message", style = ty.bodyLarge, color = C.Muted) }, textStyle = ty.bodyLarge, shape = RoundedCornerShape(22.dp), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions { go() }, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Line, unfocusedBorderColor = C.Raised, cursorColor = C.Line))
        Spacer(Modifier.width(10.dp))
        AnimatedContent(text.isBlank() && editing == null, transitionSpec = { (fadeIn(tween(140)) + scaleIn(tween(140), 0.8f)) togetherWith (fadeOut(tween(90)) + scaleOut(tween(90), 0.8f)) }, label = "send") { empty ->
            if (empty) Dot(Icons.Rounded.Mic, "Record a voice message", 56.dp) { if (x.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) talk() else ask.launch(android.Manifest.permission.RECORD_AUDIO) }
            else Dot(if (editing != null) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.Send, "Send", 56.dp, if (text.isBlank()) C.Raised else C.Line, if (text.isBlank()) C.Muted else C.Bg, text.isNotBlank()) { go() } }
    }
}

@Composable
private fun ColumnScope.Details(c: Talk, w: World, onAdd: (Talk?) -> Unit, onGone: () -> Unit) {
    val me = w.me?.id; val scope = rememberCoroutineScope(); var about by remember { mutableStateOf<Person?>(null) }; var leaving by remember { mutableStateOf(false) }; var name by remember(c.name) { mutableStateOf(c.name.orEmpty()) }
    fun run(what: suspend () -> Unit) { scope.launch { Social.attempt { what() }?.let { Social.problem.value = it } } }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Soft(if (c.pinned) "Unpin" else "Pin to top", icon = Icons.Rounded.PushPin) { Social.options(c, pinned = !c.pinned) }; Soft(if (c.muted) "Unmute" else "Mute pop-ups", icon = if (c.muted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff) { Social.options(c, muted = !c.muted) } }; Spacer(Modifier.height(12.dp))
    if (c.group) {
        Row(verticalAlignment = Alignment.CenterVertically) { Field(name, "Group name", { name = it }, Modifier.weight(1f), max = 40); if (name.isNotBlank() && name != c.name) { Spacer(Modifier.width(10.dp)); Big("Save") { run { Api.rpc("rename_group") { put("chat", c.id); put("name", name.trim()) } } } } }; Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (c.people.size < 50) Soft("Add people", icon = Icons.Rounded.PersonAdd) { onAdd(c) }; if (!leaving) Soft("Leave group", icon = Icons.Rounded.Logout) { leaving = true } else { Big("Leave ${c.name}", C.End) { run { Api.rpc("remove_person") { put("chat", c.id); put("person", me) } }; onGone() }; Soft("Stay") { leaving = false } } }; Spacer(Modifier.height(10.dp))
    }
    LazyColumn(Modifier.weight(1f)) { items(c.people, { it.id }) { p -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(p.id != me) { about = p }.padding(horizontal = 8.dp).heightIn(min = 66.dp), verticalAlignment = Alignment.CenterVertically) {
        Disc(p, 46.dp, dot = if (p.online()) C.Answer else null); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(if (p.id == me) "${p.name} (you)" else p.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("@${p.username}" + if (c.owner == p.id) ", made this group" else "", style = ty.bodyMedium, color = C.Muted) }
        if (c.group && c.owner == me && p.id != me) Soft("Remove") { run { Api.rpc("remove_person") { put("chat", c.id); put("person", p.id) } } } } } }
    about?.let { p -> androidx.compose.ui.window.Dialog({ about = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { About(p, w) { about = null } } }
}
