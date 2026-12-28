package app.questline.social

import android.annotation.SuppressLint
import android.content.Context
import app.questline.bt.Buzz
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.bt.Ringer
import app.questline.bt.Screen
import app.questline.net.*
import app.questline.talk.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.util.UUID

/** You, your friends, your chats and who's calling. The server is the truth, this keeps a copy close by. */
@SuppressLint("StaticFieldLeak")
object Social {
    val world = MutableStateFlow(World())
    val notes = MutableStateFlow<Map<String, List<Note>>>(emptyMap())
    /** Chats whose oldest message is already here. */
    val whole = MutableStateFlow<Set<String>>(emptySet())
    val ringing = MutableStateFlow<CallCard?>(null)
    /** True once the server answered at least once since signing in. */
    val known = MutableStateFlow(false)
    @Volatile var looking: String? = null; private set
    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refreshing: Job? = null
    private var again = false
    private var ticking: Job? = null
    private var ringer: Job? = null
    private var mailbox: String? = null
    val me get() = world.value.me

    fun load(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext; Server.load(context); Pics.load(context); Api.load()
        if (Api.session.value != null) Server.store.getString("world", null)?.let { s -> runCatching { world.value = json.decodeFromString<World>(s).copy(calls = emptyList()) } }
        scope.launch { Server.refresh(); if (Api.session.value != null) begin() }
        scope.launch { Api.session.collect { s -> if (s == null && (mailbox != null || world.value.me != null)) forget() } }
        scope.launch { Line.up.collect { if (it) refresh() } }
    }

    /** Signed in: open the line and stay reachable. */
    fun begin() {
        if (Api.session.value == null) return
        Line.open(); refresh(); Games.start(context)
        if (ticking == null) ticking = scope.launch { while (isActive) { delay(if (mailbox?.let { "user:$it" in Line.hears.value } == true) 60_000 else 10_000); refresh() } }
    }

    private fun forget() {
        ticking?.cancel(); ticking = null; stopRinging(); Room.hangUp(); mailbox = null; Line.close(); known.value = false
        world.value = World(); notes.value = emptyMap(); whole.value = emptySet(); Server.store.edit().remove("world").apply(); LineService.stop(context); Games.stop()
    }

    fun refresh() {
        if (refreshing?.isActive == true) { again = true; return }
        refreshing = scope.launch {
            do { again = false; try {
                val w = json.decodeFromJsonElement<World>(Api.rpc("home"))
                world.value = w.copy(chats = w.chats.map { if (it.id == looking && Screen.visible) it.copy(unread = 0) else it }); known.value = true
                Server.store.edit().putString("world", json.encodeToString(w)).apply()
                w.me?.let { listen(it.id) }
                if (ringing.value != null && w.calls.none { it.id == ringing.value?.id && it.people.any { p -> p.who.id == w.me?.id && p.state == "ringing" } }) stopRinging()
                w.calls.firstOrNull { c -> c.people.any { it.who.id == w.me?.id && it.state == "ringing" } && c.id != Room.ui.value.call?.id && System.currentTimeMillis() - ms(c.started) < 40_000 }?.let(::ring)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is Refused) Phone.log("Refresh: ${e.code}") } } while (again)
        }
    }

    private fun listen(id: String) {
        if (mailbox == id) return
        mailbox = id; LineService.start(context)
        // Whatever came while the line was down, a ringing call too, is picked up as soon as it's back.
        Line.join("user:$id", { scope.launch { refresh() } }) { event, data -> scope.launch { runCatching { hear(event, data) }.onFailure { Phone.log("$event: ${it.message}") } } }
    }

    private fun hear(event: String, d: JsonObject) {
        fun who() = json.decodeFromJsonElement<Person>(d)
        when (event) {
            "message" -> {
                val from = json.decodeFromJsonElement<Person>(d.getValue("from")); val chat = d.getValue("chat").jsonPrimitive.content
                if (world.value.blocked.any { it.id == from.id }) return
                val n = Note(d.getValue("id").jsonPrimitive.content, chat, from.id, d.getValue("body").jsonPrimitive.content, ms(d.getValue("at").jsonPrimitive.content))
                val seen = looking == chat && Screen.visible
                put(n); world.update { w -> w.copy(chats = w.chats.map { if (it.id == chat) it.copy(last = Last(n.id, n.body, d.getValue("at").jsonPrimitive.content, from.id), at = d.getValue("at").jsonPrimitive.content, unread = if (seen) 0 else it.unread + 1) else it }.sortedByDescending { ms(it.at) }) }
                if (world.value.chats.none { it.id == chat }) refresh()
                if (seen) read(chat) else { val t = world.value.chats.firstOrNull { it.id == chat }; Pop.message(context, from, t, n.body) }
            }
            "friend_request" -> { Pop.friend(context, who(), false); refresh() }
            "friend_accepted" -> { Pop.friend(context, who(), true); refresh() }
            "added" -> { Pop.added(context, json.decodeFromJsonElement(d.getValue("by")), d.getValue("name").jsonPrimitive.content, d.getValue("chat").jsonPrimitive.content); refresh() }
            "call" -> { ring(json.decodeFromJsonElement(d)); refresh() }
            "playing" -> { val p = who(); val old = world.value.friends.firstOrNull { it.id == p.id }; world.update { w -> w.copy(friends = w.friends.map { if (it.id == p.id) p else it }) }; if (p.game != null && old?.game?.pkg != p.game.pkg) Pop.playing(context, p) }
            "call_people" -> { val c = json.decodeFromJsonElement<CallCard>(d); Room.people(c); world.update { w -> w.copy(calls = w.calls.map { if (it.id == c.id) c else it }) } }
            "call_answered" -> if (ringing.value?.id == d["call"]?.jsonPrimitive?.content) stopRinging()
            "call_ended" -> { val id = d.getValue("call").jsonPrimitive.content; Room.over(id); ringing.value?.takeIf { it.id == id }?.let { c -> stopRinging(); Pop.missed(context, c) }; world.update { w -> w.copy(calls = w.calls.filter { it.id != id }) }; refresh() }
            else -> refresh()
        }
    }

    // ---- ringing ----
    private fun ring(c: CallCard) {
        if (ringing.value?.id == c.id || Room.ui.value.call?.id == c.id) return
        ringing.value = c; val s = Prefs.now.value
        if (!s.quiet) { Pop.call(context, c); if (s.ring && Room.ui.value.call == null) Ringer.start(s.ringVolume); Buzz.ring(context) }
        ringer?.cancel(); ringer = scope.launch { delay(40_000); if (ringing.value?.id == c.id) { stopRinging(); Pop.missed(context, c); refresh() } }
    }
    fun stopRinging() { if (ringing.value == null) return; ringing.value = null; ringer?.cancel(); Ringer.stop(); Buzz.stop(); if (::context.isInitialized) Pop.stopCall(context) }
    fun decline() { val c = ringing.value ?: return; stopRinging(); scope.launch { runCatching { Api.rpc("leave_call") { put("call", c.id) } }; refresh() } }

    // ---- doing things. Each returns words for the screen if it didn't work. ----
    suspend fun attempt(refresh: Boolean = true, what: suspend () -> Unit): String? = try { what(); if (refresh) refresh(); null } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e !is Refused) Phone.log("${e.javaClass.simpleName}: ${e.message}"); Api.words(e) }

    suspend fun addFriend(username: String): Pair<Boolean, String> = try { val r = Api.rpc("add_friend") { put("username", username.trim().removePrefix("@")) }.jsonObject; refresh()
        val n = json.decodeFromJsonElement<Person>(r.getValue("who")).name; true to if (r.getValue("state").jsonPrimitive.content == "friends") "You and $n are friends now." else "Asked $n. You'll get a pop-up when they accept." } catch (e: CancellationException) { throw e } catch (e: Exception) { false to Api.words(e) }
    fun answer(p: Person, yes: Boolean) = quietly { Api.rpc("answer_friend") { put("person", p.id); put("yes", yes) } }
    fun unfriend(p: Person) = quietly { Api.rpc("remove_friend") { put("person", p.id) } }
    fun block(p: Person, yes: Boolean) = quietly { Api.rpc("block") { put("person", p.id); put("yes", yes) } }
    private fun quietly(what: suspend () -> Unit) { scope.launch { attempt { what() }?.let { problem.value = it } } }
    /** Something to show at the top of the screen for a moment. */
    val problem = MutableStateFlow<String?>(null)

    suspend fun dm(p: Person): String? = world.value.chats.firstOrNull { !it.group && it.people.any { x -> x.id == p.id } }?.id ?: runCatching { Api.rpc("open_dm") { put("person", p.id) }.jsonPrimitive.content.also { refresh() } }.getOrElse { problem.value = Api.words(it); null }
    suspend fun group(name: String, people: List<String>): String = Api.rpc("make_group") { put("name", name); putJsonArray("people") { people.forEach { add(it) } } }.jsonPrimitive.content

    // ---- messages ----
    private fun put(n: Note) = notes.update { all -> val l = all[n.chat] ?: return@update all; all + (n.chat to (l.filter { it.id != n.id } + n).sortedBy { it.at }) }

    fun look(chat: String?) { looking = chat; if (chat != null) { Pop.clear(context, chat); read(chat); scope.launch { pull(chat) } } }
    private fun read(chat: String) { world.update { w -> w.copy(chats = w.chats.map { if (it.id == chat) it.copy(unread = 0) else it }) }; scope.launch { runCatching { Api.rpc("mark_read") { put("chat", chat) } } } }

    suspend fun pull(chat: String, older: Boolean = false) {
        val have = notes.value[chat].orEmpty(); if (older && (have.isEmpty() || chat in whole.value)) return
        val before = if (older) "&sent_at=lt." + java.net.URLEncoder.encode(java.time.Instant.ofEpochMilli(have.first().at).toString(), "UTF-8") else ""
        val got = runCatching { json.parseToJsonElement(Api.get("/rest/v1/messages?select=id,sender,body,sent_at&chat=eq.$chat$before&order=sent_at.desc&limit=50")).jsonArray.map { m -> m.jsonObject.let { o -> Note(o.getValue("id").jsonPrimitive.content, chat, o["sender"]?.jsonPrimitive?.contentOrNull, o.getValue("body").jsonPrimitive.content, ms(o.getValue("sent_at").jsonPrimitive.content)) } } }.getOrElse { if (have.isEmpty()) problem.value = Api.words(it); return }
        if (got.size < 50) whole.update { it + chat }
        val no = world.value.blocked.map { it.id }.toSet()
        notes.update { all -> val l = all[chat].orEmpty(); val ids = got.map { it.id }.toSet(); all + (chat to (l.filter { it.id !in ids } + got.filter { it.from !in no }).sortedBy { it.at }) }
    }

    fun send(chat: String, text: String) { val t = text.trim().take(2000); if (t.isNotEmpty()) push(Note(UUID.randomUUID().toString(), chat, me?.id, t, System.currentTimeMillis(), Sent.Going)) }
    fun retry(n: Note) = push(n.copy(sent = Sent.Going))
    private fun push(n: Note) { notes.update { if (n.chat in it) it else it + (n.chat to emptyList()) }; put(n); scope.launch {
        val r = runCatching { ms(Api.rpc("send_message") { put("id", n.id); put("chat", n.chat); put("body", n.body) }.jsonPrimitive.content) }
        put(n.copy(sent = if (r.isSuccess) Sent.Yes else Sent.No, at = r.getOrNull() ?: n.at)); r.exceptionOrNull()?.let { problem.value = Api.words(it) }
        world.update { w -> w.copy(chats = w.chats.map { if (it.id == n.chat) it.copy(last = Last(n.id, n.body, java.time.Instant.ofEpochMilli(n.at).toString(), n.from), at = java.time.Instant.ofEpochMilli(n.at).toString()) else it }.sortedByDescending { ms(it.at) }) }
    } }
}
