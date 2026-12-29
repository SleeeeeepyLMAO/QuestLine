package app.questline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.questline.bt.Inbox
import app.questline.bt.Phone
import app.questline.bt.Texts
import app.questline.proto.numberKey
import kotlinx.coroutines.launch

private data class Person(val name: String, val ways: List<String>) { val letter = name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#' }
private sealed interface Line { data class Head(val c: Char) : Line; data class One(val p: Person) : Line }

@OptIn(ExperimentalLayoutApi::class)
/** Everyone from the iPhone, A to Z, with a strip of letters to jump by. */
@Composable
fun Contacts(t: Inbox, linked: Boolean, onTab: (Tab) -> Unit) {
    if (t.book.isEmpty()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Empty("No contacts yet", if (linked) "On the iPhone, open Settings, then Bluetooth, and tap the (i) next to your Quest. Turn on Sync Contacts." else "Connect your iPhone and they show up here.") }; return }
    var find by remember { mutableStateOf("") }; var pick by remember { mutableStateOf<Person?>(null) }
    val people = remember(t.book) { t.book.groupBy { it.name }.map { (n, l) -> Person(n, l.map { it.number }.distinctBy(::numberKey)) }.sortedWith(compareBy({ it.letter == '#' }, { it.name.lowercase() })) }
    val lines = remember(people, find) {
        val f = find.trim(); val got = if (f.isEmpty()) people else people.filter { p -> p.name.contains(f, true) || (f.any(Char::isDigit) && p.ways.any { numberKey(it).contains(f.filter(Char::isDigit)) }) }
        got.groupBy { it.letter }.flatMap { (c, l) -> listOf(Line.Head(c)) + l.map { Line.One(it) } }
    }
    val list = rememberLazyListState(); val scope = rememberCoroutineScope()
    LaunchedEffect(find) { list.scrollToItem(0) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(0.56f).fillMaxHeight()) {
            OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null, tint = C.Muted) }, placeholder = { Text("Search ${people.size} contacts", style = ty.bodyLarge) }, textStyle = ty.bodyLarge, shape = RoundedCornerShape(16.dp))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.weight(1f)) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), list) {
                    items(lines, { if (it is Line.One) "p" + it.p.name else "h" + (it as Line.Head).c }, contentType = { it is Line.One }) { x -> when (x) {
                        is Line.Head -> Text("${x.c}", style = ty.titleMedium, color = C.Line, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp))
                        is Line.One -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).paint(shade(if (x.p.name == pick?.name) C.Raised else C.Bg)).clickable(role = Role.Button) { pick = x.p }.heightIn(min = 64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Face(x.p.name, 44.dp, address = x.p.ways[0]); Spacer(Modifier.width(14.dp)); Text(x.p.name, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } }
                }
                val heads = remember(lines) { lines.mapIndexedNotNull { i, x -> (x as? Line.Head)?.let { it.c to i } } }
                if (heads.size > 4) Column(Modifier.width(40.dp).fillMaxHeight().padding(start = 6.dp), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
                    heads.forEach { (c, i) -> Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { scope.launch { list.scrollToItem(i) } }.semantics { contentDescription = "Jump to $c" }, contentAlignment = Alignment.Center) { Text("$c", style = ty.bodySmall, color = C.Muted) } }
                }
            }
        }
        Box(Modifier.weight(0.44f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).glass(24.dp, C.Surface)) {
            val p = pick
            if (p == null) Empty("Pick someone", "Then text, call or FaceTime them.", Modifier.align(Alignment.Center))
            else Column(Modifier.fillMaxSize().arrive(p.name, 8.dp).verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(10.dp)); Face(p.name, 112.dp, address = p.ways[0]); Spacer(Modifier.height(14.dp))
                Text(p.name, style = ty.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Spacer(Modifier.height(20.dp))
                p.ways.forEach { a -> Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Bg).padding(16.dp)) {
                    Text(a, style = ty.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Soft("Text", icon = Icons.Rounded.ChatBubble) { Texts.begin(a); onTab(Tab.Messages) }
                        if ('@' !in a) Soft("Call", icon = Icons.Rounded.Call) { Phone.dial(a); onTab(Tab.Calls) }
                        Soft("FaceTime", icon = Icons.Rounded.Videocam) { faceTime(a, "I'm in VR, hop on FaceTime with me:"); onTab(Tab.Calls) }
                    }
                } }
            }
        }
    }
}
