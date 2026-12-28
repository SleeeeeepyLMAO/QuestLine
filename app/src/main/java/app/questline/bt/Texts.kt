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
    val confirmed: Boolean = false) {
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
)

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
        if (h.place.isNotBlank()) regroup(h)
        // The iPhone's text list has gaps. What the notification says fills them.
        timer.postDelayed({ thread(isDaemon = true) { fill(h) } }, if (h.old) 15_000 else 12_000)
    }

    private fun take(got: List<Received>, first: Boolean, body: (String) -> String?) {
        // Slow Bluetooth reads happen here, before anything the screen might wait for.
        val have = ui.value.chats.flatMap { c -> c.messages.map { it.id } }.toHashSet()
        got.forEach { m -> val id = m.handle + "|" + m.time; if (id !in have && id !in bodies) bodies[id] = if (m.complete) m.text else body(m.handle)?.ifBlank { null } ?: m.text }
        file(got, first)
    }

    @Synchronized private fun file(got: List<Received>, first: Boolean) {
        val known = ui.value.chats.flatMap { c -> c.messages.map { it.id } }.toHashSet()
        val empty = known.isEmpty()
        val now = System.currentTimeMillis(); var changed = false; val opened = HashSet<String>()
        got.reversed().forEach { m ->
            val id = m.handle + "|" + m.time
            if (id in known) { if (m.read) opened += id; return@forEach }
            val raw = bodies[id] ?: m.text
            val at = time(m.time); val who = nameFor(m.address) ?: m.name
            val hint = synchronized(hints) { Groups.pick(hints, listOf(who, m.name, m.address), raw, at) }
            // Give the notification a few seconds, so a group text doesn't land in the wrong chat first.
            if (hint == null && Notices.ui.value.ready && now - at < 90_000 && now - waiting.getOrPut(id) { now } < 6_000) return@forEach
            waiting.remove(id); bodies.remove(id)
            val text = raw.ifBlank { hint?.text.orEmpty() }.ifBlank { "Photo or attachment (open it on your iPhone)" }
            val msg = Msg(id, text, at, Delivery.Received, m.handle, who.ifBlank { m.address }, m.address, m.read, hint == null)
            changed = true
            if (adopt(msg)) return@forEach
            val new = !m.read && !(first && empty)
            val k = if (hint != null && hint.place.isNotBlank()) group(hint, msg, new) else { add(m.address, m.name, msg, new); numberKey(m.address) }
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
        group(h, m.copy(from = c.title, fromAddress = c.address, loose = false), c.unread > 0); save()
    }
    private fun belongs(c: Chat, m: Msg, h: Hint) = m.state == Delivery.Received && kotlin.math.abs(m.time - h.time) < 120_000 && Groups.same(h.text, m.text)
    private fun named(c: Chat, h: Hint) = h.from.equals(c.title, true) || numberKey(h.from) == c.key

    @Synchronized private fun fill(h: Hint) {
        if (h.text.isBlank() || !::context.isInitialized) return
        if (ui.value.chats.any { c -> c.messages.any { kotlin.math.abs(it.time - h.time) < 180_000 && Groups.same(h.text, it.text) } }) return
        val address = resolve(h.from)
        val m = Msg("a|${h.time}|${h.from}|${h.text.hashCode()}", h.text, h.time, Delivery.Received, "", h.from, address)
        if (h.place.isNotBlank()) group(h, m, !h.old) else if (address.isNotEmpty()) add(address, h.from, m, !h.old) else return
        save()
    }

    /** Files a text in its group chat, making the chat if it's new. Returns the chat's key. */
    private fun group(h: Hint, m: Msg, unread: Boolean): String {
        val k = Groups.key(h); val people = Groups.people(h.place)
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
            val c = old.copy(name = name, members = members, confirmed = sure, messages = (old.messages + m).sortedBy { it.time }, unread = if (unread && !(u.open == k && Screen.visible)) old.unread + 1 else old.unread)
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
