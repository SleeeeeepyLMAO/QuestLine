package app.questline.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import app.questline.proto.Contact
import app.questline.proto.ContactLink
import app.questline.proto.Groups
import app.questline.proto.Hint
import app.questline.proto.Received
import app.questline.proto.TextLink
import app.questline.proto.numberKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

enum class Delivery { Received, Sending, Sent, Failed }

@Serializable data class Msg(val id: String, val text: String, val time: Long, val state: Delivery, val handle: String = "",
    /** Who wrote it, in a group. */
    val from: String = "", val fromAddress: String = "",
    /** You opened it on the iPhone. */
    val seen: Boolean = false,
    /** No notification came with it, so it may be from a group. */
    val loose: Boolean = false)
/** Someone in a group. The address stays empty until QuestLine knows exactly who it is. */
@Serializable data class Member(val name: String, val address: String = "")
@Serializable data class Chat(val key: String, val address: String, val name: String = "", val messages: List<Msg> = emptyList(), val unread: Int = 0,
    val group: Boolean = false, val members: List<Member> = emptyList(),
    /** You checked that the members are right, so replies are safe to send. */
    val confirmed: Boolean = false,
    /** A group you made here: texts from its people land in it whenever the iPhone doesn't say where they belong. */
    val catches: Boolean = false,
    /** The iPhone's own names for this group, once it told them. */
    val also: Set<String> = emptySet()) {
    val people get() = if (group) members.map { it.address } else listOf(address)
    val ready get() = !group || (confirmed && members.isNotEmpty() && members.all { it.address.isNotEmpty() })
    val title get() = name.ifEmpty { address }.ifEmpty { "Unknown" }
    val last get() = messages.maxOfOrNull { it.time } ?: 0
}
@Serializable data class Book(val name: String, val number: String)

data class Inbox(
    val ready: Boolean = false,
    val problem: String? = null,
    val chats: List<Chat> = emptyList(),
    val book: List<Book> = emptyList(),
    val open: String? = null,
    /** The iPhone hides what notifications say while it's locked. */
    val hidden: Boolean = false,
    /** Group texts that were left out since QuestLine opened. */
    val left: Int = 0,
) {
    /** Without group chats. They stay saved, for when you turn them on again. */
    fun alone() = copy(chats = chats.filter { !it.group }, open = open?.takeIf { o -> chats.none { it.key == o && it.group } })
}
/** People whose texts look like one group chat. */
data class Guess(val people: List<Chat>, val ids: Set<String>)

/** Texts and contacts. Checks the iPhone every few seconds, and keeps history on the headset only. */
@SuppressLint("MissingPermission", "StaticFieldLeak")
object Texts {
    val ui = MutableStateFlow(Inbox())
    private val MESSAGES: UUID = UUID.fromString("00001132-0000-1000-8000-00805f9b34fb")
    private val CONTACTS: UUID = UUID.fromString("0000112f-0000-1000-8000-00805f9b34fb")
    private class Out(val key: String, val to: List<String>, val text: String, val id: String)
    private val hints = ArrayList<Hint>()
    private val waiting = HashMap<String, Long>()
    private val bodies = HashMap<String, String>()
    private val timer by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private lateinit var context: Context
    private val json = Json { ignoreUnknownKeys = true }
    private val queue = LinkedBlockingQueue<Out>()
    @Volatile private var device: BluetoothDevice? = null
    @Volatile private var socket: BluetoothSocket? = null
    private var worker: Thread? = null

    @Synchronized fun load(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext; Faces.load(context)
        val chats = runCatching { json.decodeFromString<List<Chat>>(file("chats").readText()) }.getOrDefault(emptyList())
            .map { c2 -> c2.copy(messages = c2.messages.map { if (it.state == Delivery.Sending) it.copy(state = Delivery.Failed) else it }) }
        val book = runCatching { json.decodeFromString<List<Book>>(file("contacts").readText()) }.getOrDefault(emptyList())
        ui.update { it.copy(chats = chats, book = book) }
    }

    private val groups get() = Prefs.now.value.groups
    /** Texts that were left out because they're from a group. The iPhone keeps listing them, so they're remembered. */
    private val left by lazy { LinkedHashSet(context.getSharedPreferences("phone", Context.MODE_PRIVATE).getString("left", "").orEmpty().split('\n').filter { it.isNotEmpty() }) }
    @Synchronized private fun leave(id: String) {
        if (!left.add(id)) return
        while (left.size > 1500) left.remove(left.first())
        context.getSharedPreferences("phone", Context.MODE_PRIVATE).edit().putString("left", left.joinToString("\n")).apply(); ui.update { it.copy(left = it.left + 1) }
    }

    private fun file(n: String) = File(context.filesDir, "$n.json")
    @Synchronized private fun save() {
        val f = file("chats"); val t = File(f.path + ".new")
        runCatching { t.writeText(json.encodeToString(ui.value.chats.map { it.copy(messages = it.messages.takeLast(300)) })); t.renameTo(f) }.onFailure { Phone.log("Saving texts: ${it.message}") }
    }

    @Synchronized fun start(d: BluetoothDevice) {
        device = d
        if (worker?.isAlive == true) return
        worker = thread(name = "texts", isDaemon = true) { run() }
    }

    @Synchronized fun stop() { device = null; runCatching { socket?.close() }; worker?.interrupt(); worker = null; ui.update { it.copy(ready = false) } }

    private fun run() {
        var wait = 5L; var names = false
        while (true) {
            val d = device ?: return
            try {
                val s = connect(d, MESSAGES); socket = s
                s.use {
                    val link = TextLink(s.inputStream, s.outputStream)
                    guard(s, 40) { link.open() }
                    Phone.log("Texts are connected"); wait = 5
                    var first = true
                    while (device != null) {
                        val got = guard(s, 40) { link.inbox(if (first) 1000 else 25) }
                        if (first) Phone.log("The iPhone shared ${got.size} texts from ${got.map { numberKey(it.address) }.distinct().size} people" + (got.minOfOrNull { it.time }?.let { ", oldest $it" } ?: ""))
                        take(got, first) { h -> guard(s, 20) { runCatching { link.body(h) }.getOrElse { e -> if (e is app.questline.proto.Obex.Refused) null else throw e } } }
                        ui.update { it.copy(ready = true, problem = null) }
                        if (first) { first = false; if (!names) { names = true; contacts(d) } }
                        var o = queue.poll(if (waiting.isEmpty()) 4 else 1, TimeUnit.SECONDS)
                        while (o != null) { deliver(s, link, o); o = queue.poll() }
                    }
                }
            } catch (e: InterruptedException) { return } catch (e: Exception) {
                if (device == null) return
                Phone.log("Texts: ${e.message}")
                ui.update { it.copy(ready = false, problem = if (e is app.questline.proto.Obex.Refused) "Your iPhone hasn't let QuestLine see texts yet." else "QuestLine can't reach your iPhone's texts yet.") }
            }
            socket = null
            try { Thread.sleep(wait * 1000) } catch (e: InterruptedException) { return }
            wait = (wait * 2).coerceAtMost(30)
        }
    }

    private fun connect(d: BluetoothDevice, u: UUID): BluetoothSocket {
        val s = d.createRfcommSocketToServiceRecord(u)
        try { guard(s, 25) { s.connect() } } catch (e: Exception) { runCatching { s.close() }; throw e }
        return s
    }

    /** Bluetooth reads have no time limit of their own, so a silent phone would freeze this forever. */
    private fun <T> guard(s: BluetoothSocket, seconds: Long, work: () -> T): T {
        val t = thread(isDaemon = true) { try { Thread.sleep(seconds * 1000); Phone.log("The iPhone took too long, reconnecting"); s.close() } catch (_: InterruptedException) { } }
        try { return work() } finally { t.interrupt() }
    }

    private fun contacts(d: BluetoothDevice) = thread(name = "contacts", isDaemon = true) {
        runCatching {
            connect(d, CONTACTS).use { s -> guard(s, 90) { ContactLink(s.inputStream, s.outputStream).read() } }
        }.onSuccess { list -> Phone.log("${list.size} contacts"); if (list.isNotEmpty()) keep(list) }.onFailure { Phone.log("Contacts: ${it.message}"); return@thread }
        // Photos can take a minute, so names come first and photos follow once a day.
        val saved = context.getSharedPreferences("phone", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - saved.getLong("photos", 0) < 86_400_000) return@thread
        runCatching {
            Thread.sleep(3000)
            connect(d, CONTACTS).use { s -> guard(s, 400) { ContactLink(s.inputStream, s.outputStream).read(photos = true) } }
        }.onSuccess { list -> Phone.log("${Faces.keep(list)} contact photos"); saved.edit().putLong("photos", System.currentTimeMillis()).apply() }.onFailure { Phone.log("Contact photos: ${it.message}") }
    }

    private fun keep(list: List<Contact>) {
        val book = list.flatMap { c -> c.numbers.map { Book(c.name, it) } }.sortedBy { it.name.lowercase() }
        runCatching { file("contacts").writeText(json.encodeToString(book)) }
        ui.update { u -> u.copy(book = book, chats = u.chats.map { c -> if (c.group) c else nameIn(book, c.address)?.let { c.copy(name = it) } ?: c }) }
        save()
    }

    private fun nameIn(book: List<Book>, address: String): String? { val k = numberKey(address); return book.firstOrNull { numberKey(it.number) == k }?.name }
    fun nameFor(address: String): String? = if (address.isEmpty()) null else nameIn(ui.value.book, address)

    /** A notification about a text arrived. It says whether the text belongs to a group. */
    fun hint(h: Hint) {
        synchronized(hints) { hints.removeAll { it.uid == h.uid }; hints += h; while (hints.size > 200) hints.removeAt(0) }
        if (!h.old) ui.update { it.copy(hidden = h.text.isNotBlank() && h.hidden) }
        if (h.place.isNotBlank()) regroup(h)
        // The iPhone's text list has gaps. What the notification says fills them.
        timer.postDelayed({ thread(isDaemon = true) { fill(h) } }, if (h.old) 15_000 else 12_000)
    }

    private fun take(got: List<Received>, first: Boolean, body: (String) -> String?) {
        // Slow Bluetooth reads happen here, before anything the screen might wait for.
        val have = ui.value.chats.flatMap { c -> c.messages.map { it.id } }.toHashSet()
        got.forEach { m -> val id = m.handle + "|" + m.time; if (id !in have && id !in bodies && (groups || id !in left)) bodies[id] = if (m.complete) m.text else body(m.handle)?.ifBlank { null } ?: m.text }
        file(got, first)
    }

    @Synchronized private fun file(got: List<Received>, first: Boolean) {
        val known = ui.value.chats.flatMap { c -> c.messages.map { it.id } }.toHashSet()
        val empty = known.isEmpty()
        val now = System.currentTimeMillis(); var changed = false; val opened = HashSet<String>()
        got.reversed().forEach { m ->
            val id = m.handle + "|" + m.time
            if (id in known) { if (m.read) opened += id; return@forEach }
            if (!groups && id in left) return@forEach
            val raw = bodies[id] ?: m.text
            val at = time(m.time); val who = nameFor(m.address) ?: m.name
            val hint = synchronized(hints) { Groups.pick(hints, listOf(who, m.name, m.address), raw, at, if (first) 0 else now) }
            // Give the notification a few seconds, so a group text doesn't land in the wrong chat first.
            if (hint == null && Notices.ui.value.ready && now - at < 90_000 && now - waiting.getOrPut(id) { now } < 6_000) return@forEach
            waiting.remove(id); bodies.remove(id)
            if (!groups && hint != null && hint.place.isNotBlank()) { leave(id); return@forEach }
            val text = raw.ifBlank { hint?.takeIf { !it.hidden }?.text.orEmpty() }.ifBlank { "Photo or attachment (open it on your iPhone)" }
            val msg = Msg(id, text, at, Delivery.Received, m.handle, who.ifBlank { m.address }, m.address, m.read, hint == null)
            changed = true
            if (adopt(msg)) return@forEach
            val new = !m.read && !(first && empty)
            val home = if (hint == null && groups) ui.value.chats.filter { c -> c.catches && c.members.any { it.address.isNotEmpty() && numberKey(it.address) == numberKey(m.address) } }.singleOrNull() else null
            val k = if (hint != null && hint.place.isNotBlank()) group(hint, msg, new) else if (home != null) into(home.key, msg, new) else { add(m.address, m.name, msg, new); numberKey(m.address) }
            if (new) tell(k, msg)
        }
        waiting.keys.removeAll { now - (waiting[it] ?: 0) > 60_000 }
        if (seen(opened) || changed) save()
    }

    /** Texts you opened on the iPhone. Apple never shares what you answered there, so this is the only sign of it. */
    private fun seen(ids: Set<String>): Boolean {
        val hit = ui.value.chats.filter { c -> c.messages.any { it.id in ids && !it.seen } }.map { it.key }.toSet()
        if (hit.isEmpty()) return false
        ui.update { u -> u.copy(chats = u.chats.map { c -> if (c.key !in hit) c else {
            // Opening a chat on the iPhone reads everything in it up to then.
            val upTo = c.messages.filter { it.id in ids }.maxOf { it.time }
            val l = c.messages.map { if (it.state == Delivery.Received && it.time <= upTo) it.copy(seen = true) else it }
            c.copy(messages = l, unread = minOf(c.unread, l.count { it.state == Delivery.Received && !it.seen }))
        } }) }
        ui.value.chats.filter { it.key in hit && it.unread == 0 }.forEach { Alerts.clear(context, it.key) }
        return true
    }

    private fun into(k: String, m: Msg, unread: Boolean): String { ui.update { u -> u.copy(chats = u.chats.map { c -> if (c.key != k) c else c.copy(messages = (c.messages + m.copy(loose = false)).sortedBy { it.time }, unread = if (unread && !(u.open == k && Screen.visible)) c.unread + 1 else c.unread) }.sortedByDescending { it.last }) }; return k }

    /** A group the iPhone never told us about, found by how people answer each other. */
    fun guess(chats: List<Chat>): Guess? {
        if (!groups) return null
        val no = context.getSharedPreferences("phone", Context.MODE_PRIVATE).getStringSet("not_groups", emptySet()).orEmpty()
        val made = chats.filter { it.group }.map { g -> g.members.map { numberKey(it.address) }.toSet() }
        val b = Groups.burst(chats.filter { !it.group }.flatMap { c -> c.messages.filter { it.loose && it.state == Delivery.Received }.takeLast(120).map { Groups.Loose(c.key, it.id, it.time) } }) ?: return null
        if (b.people.sorted().joinToString("|") in no || b.people in made) return null
        return Guess(chats.filter { it.key in b.people }, b.ids)
    }
    fun notGroup(g: Guess) { val p = context.getSharedPreferences("phone", Context.MODE_PRIVATE); p.edit().putStringSet("not_groups", p.getStringSet("not_groups", emptySet()).orEmpty() + g.people.map { it.key }.sorted().joinToString("|")).apply(); ui.update { it.copy(chats = it.chats.toList()) } }

    /** Makes a group out of people. Their texts in [ids] move into it, and later ones follow. */
    @Synchronized fun gather(people: List<Pair<String, String>>, name: String, ids: Set<String> = emptySet()) {
        val who = people.distinctBy { numberKey(it.second) }; if (who.size < 2) return
        val title = name.trim().ifEmpty { who.joinToString(", ") { it.first.substringBefore(' ') } }; val k = "g:$title"; val keys = who.map { numberKey(it.second) }.toSet()
        ui.update { u ->
            val go = u.chats.filter { !it.group && it.key in keys }.flatMap { c -> c.messages.filter { it.id in ids && it.state == Delivery.Received }.map { it.copy(from = c.title, fromAddress = c.address, loose = false) } }; val moved = go.map { it.id }.toSet()
            val old = u.chats.firstOrNull { it.key == k } ?: Chat(k, "", title, group = true)
            val g = old.copy(members = (old.members + who.map { Member(it.first, it.second) }).distinctBy { it.address.ifEmpty { it.name } }, catches = true, messages = (old.messages + go).distinctBy { it.id }.sortedBy { it.time })
            u.copy(open = k, chats = (u.chats.filter { it.key != k }.mapNotNull { c -> if (c.group || c.key !in keys) c else c.copy(messages = c.messages.filter { it.id !in moved }).takeIf { it.messages.isNotEmpty() } } + g).sortedByDescending { it.last })
        }
        save()
    }
    fun catches(key: String, on: Boolean) { ui.update { u -> u.copy(chats = u.chats.map { if (it.key == key) it.copy(catches = on) else it }) }; save() }
    fun forget(key: String) { ui.update { u -> u.copy(open = null, chats = u.chats.filter { it.key != key }) }; save() }
    /** For the test report: how the notifications did, without a word of what anyone wrote. */
    fun score(): String { val h = synchronized(hints) { hints.toList() }; return "${h.size} notifications about texts, ${h.count { it.place.isNotBlank() }} from groups, ${h.count { it.hidden }} hidden, ${h.count { it.old }} from before" }

    /** Puts texts from one person into the group they were really sent in. [to] is a group's key, or empty for a new group called [name]. */
    @Synchronized fun move(c: Chat, ids: Set<String>, to: String, name: String = "") {
        val k = to.ifEmpty { "g:" + name.trim() }
        val go = c.messages.filter { it.id in ids && it.state == Delivery.Received }.map { it.copy(from = it.from.ifBlank { c.title }, fromAddress = it.fromAddress.ifBlank { c.address }, loose = false) }
        if (go.isEmpty() || c.group || k == "g:") return
        ui.update { u ->
            val g = u.chats.firstOrNull { it.key == k } ?: Chat(k, "", name.trim(), group = true)
            val i = g.members.indexOfFirst { it.name.equals(c.title, true) || it.address.isNotEmpty() && numberKey(it.address) == c.key }
            val people = if (i < 0) g.members + Member(c.title, c.address) else g.members.mapIndexed { n, m -> if (n == i && m.address.isEmpty()) m.copy(address = c.address) else m }
            val full = g.copy(members = people, confirmed = g.confirmed && i >= 0, messages = (g.messages + go).distinctBy { it.id }.sortedBy { it.time })
            u.copy(open = k, chats = (u.chats.filter { it.key != k }.mapNotNull { x -> if (x.key != c.key) x else x.copy(messages = x.messages.filter { m -> go.none { it.id == m.id } }).takeIf { it.messages.isNotEmpty() } } + full).sortedByDescending { it.last })
        }
        save()
    }

    private fun tell(k: String, m: Msg) { if (!(ui.value.open == k && Screen.visible)) ui.value.chats.firstOrNull { it.key == k }?.let { Alerts.text(context, it, if (it.group) "${m.from}: ${m.text}" else m.text, m.fromAddress) } }

    /** The same text came in through a notification earlier. Keeps that one and gives it its real id. */
    private fun adopt(m: Msg): Boolean {
        val c = ui.value.chats.firstOrNull { c -> c.messages.any { twin(it, m) } } ?: return false
        ui.update { u -> u.copy(chats = u.chats.map { x -> if (x.key != c.key) x else { var done = false; x.copy(messages = x.messages.map { if (!done && twin(it, m)) { done = true; m } else it }) } }) }
        return true
    }
    private fun twin(old: Msg, m: Msg) = old.id.startsWith("a|") && kotlin.math.abs(old.time - m.time) < 120_000 && Groups.same(old.text, m.text) && (old.from.equals(m.from, true) || old.fromAddress.isNotEmpty() && numberKey(old.fromAddress) == numberKey(m.fromAddress))

    /** Moves a text that was filed under one person before its group was known. */
    @Synchronized private fun regroup(h: Hint) {
        val alone = ui.value.chats.filter { !it.group }
        val c = alone.firstOrNull { c -> c.messages.any { belongs(c, it, h) && named(c, h) } }
            ?: alone.filter { c -> c.messages.any { it.loose && kotlin.math.abs(it.time - h.time) < 15_000 && belongs(c, it, h) } }.singleOrNull() ?: return
        val m = c.messages.last { belongs(c, it, h) }
        ui.update { u -> u.copy(chats = u.chats.mapNotNull { x -> if (x.key != c.key) x else x.copy(messages = x.messages.filter { it.id != m.id }, unread = (x.unread - 1).coerceAtLeast(0)).takeIf { it.messages.isNotEmpty() } }) }
        Alerts.clear(context, c.key)
        if (!groups) { leave(m.id); save(); return }
        group(h, m.copy(from = c.title, fromAddress = c.address, loose = false), c.unread > 0); save()
    }
    private fun belongs(c: Chat, m: Msg, h: Hint) = m.state == Delivery.Received && (if (h.hidden) kotlin.math.abs(m.time - h.time) < 20_000 && m.loose && named(c, h) else kotlin.math.abs(m.time - h.time) < 120_000 && Groups.same(h.text, m.text))
    private fun named(c: Chat, h: Hint) = h.from.equals(c.title, true) || numberKey(h.from) == c.key

    @Synchronized private fun fill(h: Hint) {
        if (h.hidden || !::context.isInitialized || h.place.isNotBlank() && !groups) return
        if (ui.value.chats.any { c -> c.messages.any { kotlin.math.abs(it.time - h.time) < 180_000 && Groups.same(h.text, it.text) } }) return
        val address = resolve(h.from)
        val m = Msg("a|${h.time}|${h.from}|${h.text.hashCode()}", h.text, h.time, Delivery.Received, "", h.from, address)
        if (h.place.isNotBlank()) group(h, m, !h.old) else if (address.isNotEmpty()) add(address, h.from, m, !h.old) else return
        save()
    }

    /** Files a text in its group chat, making the chat if it's new. Returns the chat's key. */
    private fun group(h: Hint, m: Msg, unread: Boolean): String {
        val told = Groups.key(h); val people = Groups.people(h.place)
        // The first time the iPhone names a group you made here yourself, that name belongs to it.
        val now = ui.value.chats; val same = now.firstOrNull { it.group && (it.key == told || told in it.also) }
            ?: now.filter { c -> c.catches && c.also.isEmpty() && (if (people != null && !people.more) c.members.size == people.names.size + 1 else true) && c.members.any { it.name.equals(m.from, true) || it.name.equals(h.from, true) || it.address.isNotEmpty() && numberKey(it.address) == numberKey(m.fromAddress) } }.singleOrNull()
        val k = same?.key ?: told
        ui.update { u ->
            val old = u.chats.firstOrNull { it.key == k } ?: Chat(k, "", group = true)
            val writer = Member(m.from.ifBlank { h.from }, m.fromAddress)
            fun isWriter(x: Member) = x.name.equals(writer.name, true) || x.name.equals(h.from, true) || (x.address.isNotEmpty() && writer.address.isNotEmpty() && numberKey(x.address) == numberKey(writer.address))
            var members = old.members; var sure = old.confirmed
            if (people == null || old.confirmed) {
                val i = members.indexOfFirst(::isWriter)
                // Someone new wrote here, so the list needs another look before you reply.
                if (i < 0) { members = members + writer; sure = false } else if (members[i].address.isEmpty()) members = members.toMutableList().also { it[i] = writer }
            } else members = (people.names + h.from).distinctBy { it.lowercase() }.map { n -> if (n.equals(h.from, true)) writer.copy(name = n) else old.members.firstOrNull { it.name.equals(n, true) && it.address.isNotEmpty() } ?: Member(n, resolve(n)) } + if (people.more) listOf(Member("Others")) else emptyList()
            val name = if (people == null) h.place.trim() else (people.names + h.from).map { it.trim() }.distinctBy { it.lowercase() }.sorted().joinToString(", ") + if (people.more) " and others" else ""
            val c = old.copy(name = if (k != told && people != null) old.name else name, members = if (k != told && people != null) old.members else members, also = if (k == told) old.also else old.also + told, confirmed = sure, messages = (old.messages + m).sortedBy { it.time }, unread = if (unread && !(u.open == k && Screen.visible)) old.unread + 1 else old.unread)
            u.copy(chats = (u.chats.filter { it.key != k } + c).sortedByDescending { it.last })
        }
        return k
    }

    /** One name, one address. Anything less certain stays empty and you choose. */
    fun resolve(name: String): String {
        val n = name.trim()
        if ('@' in n || (n.count { it.isDigit() } >= 5 && n.none { it.isLetter() })) return n
        val u = ui.value
        val exact = u.book.filter { it.name.equals(n, true) }.ifEmpty { u.book.filter { it.name.substringBefore(' ').equals(n, true) }.takeIf { l -> l.map { it.name }.distinct().size == 1 } ?: emptyList() }.distinctBy { numberKey(it.number) }
        if (exact.size == 1) return exact[0].number
        return exact.filter { b -> u.chats.any { !it.group && it.key == numberKey(b.number) } }.singleOrNull()?.number ?: exact.filter { '@' !in it.number }.singleOrNull()?.number.orEmpty()
    }

    fun setMembers(key: String, members: List<Member>, sure: Boolean) { ui.update { u -> u.copy(chats = u.chats.map { if (it.key == key) it.copy(members = members, confirmed = sure) else it }) }; save() }

    private fun add(address: String, name: String, m: Msg, unread: Boolean) = ui.update { u ->
        val k = numberKey(address)
        val old = u.chats.firstOrNull { it.key == k } ?: Chat(k, address)
        val best = nameIn(u.book, address) ?: name.takeIf { it.isNotBlank() && numberKey(it) != k } ?: old.name
        val c = old.copy(name = best, messages = (old.messages + m).sortedBy { it.time }, unread = if (unread && !(u.open == k && Screen.visible)) old.unread + 1 else old.unread)
        u.copy(chats = (u.chats.filter { it.key != k } + c).sortedByDescending { it.last })
    }

    fun stamp(s: String) = time(s)

    /** Emulator only: runs pretend texts through the real filing code. */
    fun rehearse() {
        if (app.questline.BuildConfig.BUILD_TYPE != "emulator") return
        val now = LocalDateTime.now(); fun at(s: Long) = now.minusSeconds(s).format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
        fun got(n: Int, a: String, who: String, t: String, s: Long) = Received("$n", a, who, t, at(s), false, true)
        ui.update { Inbox(ready = true, book = listOf(Book("Mom", "+15551234567"), Book("Jake Smith", "+15559876543"), Book("Sam", "+15550001111"), Book("Sam", "sam@icloud.com"))) }
        val a = "+15551234567"; val b = "+15559876543"; val c = "+15550001111"
        hint(Hint(1, "Mom", "To you & Jake Smith", "dinner?", time(at(80))))
        take(listOf(got(3, a, "Mom", "just us two", 60), got(1, a, "Mom", "dinner?", 80)), false) { null }
        take(listOf(got(4, b, "Jake", "filed too early", 100)), false) { null }
        hint(Hint(2, "Jake Smith", "To you & Mom", "filed too early", time(at(100))))
        hint(Hint(5, "Jakey", "Game night", "nickname text", time(at(35))))
        take(listOf(got(7, b, "Jake", "nickname text", 34)), false) { null }
        take(listOf(got(8, a, "Mom", "read this on your phone", 30)), false) { null }
        take(listOf(got(8, a, "Mom", "read this on your phone", 30).copy(read = true)), false) { null }
        hint(Hint(3, "Sam", "Game night", "lol", time(at(40))))
        take(listOf(got(5, c, "Sam", "lol", 40)), false) { null }
        fill(Hint(4, "Jake Smith", "Game night", "from the notification only", time(at(20))))
        take(listOf(got(6, b, "Jake", "from the notification only", 20)), false) { null }
        ui.value.chats.forEach { x -> android.util.Log.i("Rehearse", "${x.key} | ${x.title} | group=${x.group} ready=${x.ready} unread=${x.unread} seen=${x.messages.count { it.seen }} | ${x.members.joinToString { m -> m.name + "=" + m.address }} | ${x.messages.joinToString { m -> m.id.take(6) + ":" + m.from + ":" + m.text }}") }
    }
    private fun time(s: String): Long = runCatching {
        LocalDateTime.parse(s.take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrDefault(System.currentTimeMillis())

    fun send(address: String, text: String) {
        if (text.isBlank()) return
        val m = Msg(UUID.randomUUID().toString(), text.trim(), System.currentTimeMillis(), Delivery.Sending)
        add(address, "", m, false); save()
        go(numberKey(address), listOf(address), m)
    }

    fun send(c: Chat, text: String) {
        if (!c.group) { send(c.address, text); return }
        if (text.isBlank() || !c.ready) return
        val m = Msg(UUID.randomUUID().toString(), text.trim(), System.currentTimeMillis(), Delivery.Sending)
        ui.update { u -> u.copy(chats = u.chats.map { if (it.key == c.key) it.copy(messages = it.messages + m) else it }.sortedByDescending { it.last }) }; save()
        go(c.key, c.people, m)
    }

    private fun go(key: String, to: List<String>, m: Msg) { if (ui.value.ready) queue.add(Out(key, to, m.text, m.id)) else mark(key, m.id, Delivery.Failed) }

    fun retry(c: Chat, m: Msg) { ui.update { u -> u.copy(chats = u.chats.map { x -> if (x.key == c.key) x.copy(messages = x.messages.filter { it.id != m.id }) else x }) }; send(c, m.text) }

    private fun deliver(s: BluetoothSocket, link: TextLink, o: Out) {
        // Never re-sent by itself: a dropped reply can hide a text that did go out.
        try { guard(s, 30) { link.send(o.to, o.text) }; mark(o.key, o.id, Delivery.Sent); Phone.log("Text sent") }
        catch (e: Exception) { mark(o.key, o.id, Delivery.Failed); Phone.log("Text not sent: ${e.message}"); if (e !is app.questline.proto.Obex.Refused) throw e }
    }

    private fun mark(key: String, id: String, d: Delivery) {
        ui.update { u -> u.copy(chats = u.chats.map { c -> if (c.key == key) c.copy(messages = c.messages.map { if (it.id == id) it.copy(state = d) else it }) else c }) }; save()
    }

    /** Opens the chat with someone, even if you never texted before. */
    fun begin(address: String) {
        val k = numberKey(address)
        ui.update { u -> if (u.chats.any { it.key == k }) u else u.copy(chats = u.chats + Chat(k, address, nameIn(u.book, address).orEmpty())) }
        open(k)
    }

    fun open(key: String?) {
        ui.update { u -> u.copy(open = key, chats = u.chats.filter { it.messages.isNotEmpty() || it.key == key }.map { if (it.key == key) it.copy(unread = 0) else it }) }
        if (key != null) { Alerts.clear(context, key); save() }
    }

    /** Whether a text like this one already came in through Messages. */
    fun has(text: String): Boolean { val s = text.trim().take(40); return ui.value.chats.any { c -> c.messages.takeLast(10).any { it.state == Delivery.Received && it.text.trim().startsWith(s) } } }

    fun clear() { Faces.clear(); context.getSharedPreferences("phone", Context.MODE_PRIVATE).edit().remove("photos").apply(); ui.update { it.copy(chats = emptyList(), open = null) }; save() }
}

/** Whether QuestLine is in front of you right now. If it isn't, new texts pop up as notifications. */
object Screen { @Volatile var visible = false }
