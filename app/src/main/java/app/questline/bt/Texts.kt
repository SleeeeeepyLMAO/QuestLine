package app.questline.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import app.questline.proto.Contact
import app.questline.proto.ContactLink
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

@Serializable data class Msg(val id: String, val text: String, val time: Long, val state: Delivery, val handle: String = "")
@Serializable data class Chat(val key: String, val address: String, val name: String = "", val messages: List<Msg> = emptyList(), val unread: Int = 0) {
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
    private class Out(val key: String, val address: String, val text: String, val id: String)

    private lateinit var context: Context
    private val json = Json { ignoreUnknownKeys = true }
    private val queue = LinkedBlockingQueue<Out>()
    @Volatile private var device: BluetoothDevice? = null
    @Volatile private var socket: BluetoothSocket? = null
    private var worker: Thread? = null

    @Synchronized fun load(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext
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
                        val got = guard(s, 40) { link.inbox(if (first) 60 else 15) }
                        if (first) Phone.log("Inbox has ${got.size} texts to show")
                        take(got, first) { h -> guard(s, 20) { runCatching { link.body(h) }.getOrElse { e -> if (e is app.questline.proto.Obex.Refused) null else throw e } } }
                        ui.update { it.copy(ready = true, problem = null) }
                        if (first) { first = false; if (!names) { names = true; contacts(d) } }
                        var o = queue.poll(4, TimeUnit.SECONDS)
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
        }.onSuccess { list -> Phone.log("${list.size} contacts"); if (list.isNotEmpty()) keep(list) }.onFailure { Phone.log("Contacts: ${it.message}") }
    }

    private fun keep(list: List<Contact>) {
        val book = list.flatMap { c -> c.numbers.map { Book(c.name, it) } }.sortedBy { it.name.lowercase() }
        runCatching { file("contacts").writeText(json.encodeToString(book)) }
        ui.update { u -> u.copy(book = book, chats = u.chats.map { c -> nameIn(book, c.address)?.let { c.copy(name = it) } ?: c }) }
        save()
    }

    private fun nameIn(book: List<Book>, address: String): String? { val k = numberKey(address); return book.firstOrNull { numberKey(it.number) == k }?.name }
    fun nameFor(address: String): String? = if (address.isEmpty()) null else nameIn(ui.value.book, address)

    private fun take(got: List<Received>, first: Boolean, body: (String) -> String?) {
        val known = ui.value.chats.flatMap { c -> c.messages.map { it.id } }.toHashSet()
        val empty = known.isEmpty()
        var changed = false
        got.reversed().forEach { m ->
            val id = m.handle + "|" + m.time
            if (id in known) return@forEach
            val text = if (m.complete) m.text else body(m.handle)?.ifBlank { null } ?: m.text.ifEmpty { "Photo or attachment (open it on your iPhone)" }
            val new = !m.read && !(first && empty)
            add(m.address, m.name, Msg(id, text, time(m.time), Delivery.Received, m.handle), new); changed = true
            if (new) { val k = numberKey(m.address); if (!(ui.value.open == k && Screen.visible)) Alerts.text(context, ui.value.chats.first { it.key == k }, text) }
        }
        if (changed) save()
    }

    private fun add(address: String, name: String, m: Msg, unread: Boolean) = ui.update { u ->
        val k = numberKey(address)
        val old = u.chats.firstOrNull { it.key == k } ?: Chat(k, address)
        val best = nameIn(u.book, address) ?: name.takeIf { it.isNotBlank() && numberKey(it) != k } ?: old.name
        val c = old.copy(name = best, messages = (old.messages + m).sortedBy { it.time }, unread = if (unread && !(u.open == k && Screen.visible)) old.unread + 1 else old.unread)
        u.copy(chats = (u.chats.filter { it.key != k } + c).sortedByDescending { it.last })
    }

    private fun time(s: String): Long = runCatching {
        LocalDateTime.parse(s.take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrDefault(System.currentTimeMillis())

    fun send(address: String, text: String) {
        if (text.isBlank()) return
        val m = Msg(UUID.randomUUID().toString(), text.trim(), System.currentTimeMillis(), Delivery.Sending)
        add(address, "", m, false); save()
        if (ui.value.ready) queue.add(Out(numberKey(address), address, m.text, m.id)) else mark(numberKey(address), m.id, Delivery.Failed)
    }

    fun retry(c: Chat, m: Msg) { ui.update { u -> u.copy(chats = u.chats.map { x -> if (x.key == c.key) x.copy(messages = x.messages.filter { it.id != m.id }) else x }) }; send(c.address, m.text) }

    private fun deliver(s: BluetoothSocket, link: TextLink, o: Out) {
        // Never re-sent by itself: a dropped reply can hide a text that did go out.
        try { guard(s, 30) { link.send(o.address, o.text) }; mark(o.key, o.id, Delivery.Sent); Phone.log("Text sent") }
        catch (e: Exception) { mark(o.key, o.id, Delivery.Failed); Phone.log("Text not sent: ${e.message}"); if (e !is app.questline.proto.Obex.Refused) throw e }
    }

    private fun mark(key: String, id: String, d: Delivery) {
        ui.update { u -> u.copy(chats = u.chats.map { c -> if (c.key == key) c.copy(messages = c.messages.map { if (it.id == id) it.copy(state = d) else it }) else c }) }; save()
    }

    fun open(key: String?) {
        ui.update { u -> u.copy(open = key, chats = u.chats.map { if (it.key == key) it.copy(unread = 0) else it }) }
        if (key != null) { Alerts.clear(context, key); save() }
    }

    /** Whether a text like this one already came in through Messages. */
    fun has(text: String): Boolean { val s = text.trim().take(40); return ui.value.chats.any { c -> c.messages.takeLast(10).any { it.state == Delivery.Received && it.text.trim().startsWith(s) } } }

    fun clear() { ui.update { it.copy(chats = emptyList(), open = null) }; save() }
}

/** Whether QuestLine is in front of you right now. If it isn't, new texts pop up as notifications. */
object Screen { @Volatile var visible = false }
