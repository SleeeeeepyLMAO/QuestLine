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
import kotlinx.coroutines.sync.withLock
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
    /** The people of each community you opened. */
    val crowd = MutableStateFlow<Map<String, List<Person>>>(emptyMap())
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
        drafts.clear(); ready.clear(); typing.value = emptyMap(); scope.launch(Dispatchers.IO) { Files.clear() }; world.value = World(); crowd.value = emptyMap(); notes.value = emptyMap(); whole.value = emptySet(); Server.store.edit().remove("world").apply(); LineService.stop(context); Games.stop()
    }

    fun refresh() {
        if (refreshing?.isActive == true) { again = true; return }
        refreshing = scope.launch {
            do { again = false; try {
                val w = json.decodeFromJsonElement<World>(Api.rpc("home"))
                world.value = w.copy(chats = w.chats.map { if (it.id == looking && Screen.visible) it.copy(unread = 0) else it }.inOrder(), communities = w.communities.map { k -> k.copy(channels = k.channels.map { if (it.id == looking && Screen.visible) it.copy(unread = 0) else it }) }); known.value = true
                // Something may have come into the open chat while the line was down.
                looking?.let { l -> val last = w.chats.firstOrNull { it.id == l }?.last?.id ?: w.communities.firstNotNullOfOrNull { k -> k.channels.firstOrNull { it.id == l } }?.last; if (last != null && notes.value[l]?.none { it.id == last } == true) scope.launch { pull(l) } }
                Server.store.edit().putString("world", json.encodeToString(w)).apply()
                w.me?.let { listen(it.id) }
                if (ringing.value != null && w.calls.none { it.id == ringing.value?.id && it.people.any { p -> p.who.id == w.me?.id && p.state == "ringing" } }) stopRinging()
                w.calls.firstOrNull { c -> c.people.any { it.who.id == w.me?.id && it.state == "ringing" } && c.id != Room.ui.value.call?.id && System.currentTimeMillis() - ms(c.started) < 40_000 }?.let(::ring)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is Refused) Phone.log("Refresh: ${e.code}") } } while (again)
        }
    }

    /** An answer that is already on its way may be older than what just happened, so ask once more. */
    private fun stale() { if (refreshing?.isActive == true) again = true }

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
                val raw = json.decodeFromJsonElement<Raw>(d); val n = raw.note(); quiet(chat, from.id)
                val seen = looking == chat && Screen.visible
                val home = world.value.home(chat)
                if (home != null) { put(n); if (!seen) channel(chat) { it.copy(unread = it.unread + 1, last = n.id) }
                    val c = home.channels.first { it.id == chat }; val loud = rankOf(crowd.value[home.id]?.firstOrNull { it.id == from.id }?.role ?: if (from.id == home.owner) "owner" else null) > 0
                    // A busy channel would never stop buzzing. Only being named makes a pop-up.
                    if (seen) read(chat) else if (!c.muted && named(n.body, loud)) Pop.message(context, from, home.talk(c.copy(name = "${c.name}, ${home.name}"), emptyList()), words(n.body, n.media?.kind))
                    if (crowd.value[home.id]?.none { it.id == from.id } == true) people(home.id); stale(); return }
                put(n); world.update { w -> w.copy(chats = w.chats.map { if (it.id == chat) it.copy(last = Last(n.id, n.body, raw.at, from.id, n.media?.kind), at = raw.at, unread = if (seen) 0 else it.unread + 1) else it }.inOrder()) }
                if (world.value.chats.none { it.id == chat }) refresh()
                if (seen) read(chat) else { val t = world.value.chats.firstOrNull { it.id == chat }; if (t?.muted != true) Pop.message(context, from, t, words(n.body, n.media?.kind)) }
                stale()
            }
            // A message changed: edited, unsent, or someone reacted.
            "note" -> { val n = json.decodeFromJsonElement<Raw>(d).note(); if (world.value.blocked.any { it.id == n.from }) return; swap(n); refresh()
                (d["reacted"] as? JsonObject)?.let { r -> val by = json.decodeFromJsonElement<Person>(r.getValue("who")); val t = world.value.chats.firstOrNull { it.id == n.chat }
                    if (n.from == me?.id && t?.muted != true && !(looking == n.chat && Screen.visible)) Pop.message(context, by, t, "${r.getValue("emoji").jsonPrimitive.content} to \"${words(n.body, n.media?.kind).take(80)}\"") } }
            "read" -> { val c = d.getValue("chat").jsonPrimitive.content; val who = d.getValue("who").jsonPrimitive.content; val at = d.getValue("at").jsonPrimitive.content
                world.update { w -> w.copy(chats = w.chats.map { if (it.id == c) it.copy(reads = it.reads.orEmpty() + (who to at)) else it }) } }
            "typing" -> { val c = d.getValue("chat").jsonPrimitive.content; val who = d.getValue("who").jsonPrimitive.content; if (world.value.blocked.any { it.id == who }) return
                val key = c to who; typing.update { it + (key to System.currentTimeMillis()) }; scope.launch { delay(6000); typing.update { m -> if (System.currentTimeMillis() - (m[key] ?: 0) >= 5900) m - key else m } } }
            "community" -> { refresh(); d["community"]?.jsonPrimitive?.contentOrNull?.let { if (it in crowd.value) people(it) } }
            "voice" -> { val v = json.decodeFromJsonElement<Voice>(d); channel(v.chat) { it.copy(voice = v) }; stale() }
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

    // ---- communities ----
    private fun channel(id: String, change: (Channel) -> Channel) = world.update { w -> if (w.home(id) == null) w else w.copy(communities = w.communities.map { k -> if (k.channels.none { it.id == id }) k else k.copy(channels = k.channels.map { if (it.id == id) change(it) else it }) }) }
    fun named(text: String, loud: Boolean): Boolean { val u = me?.username ?: return false; return Regex("(?<![\\w.])@" + Regex.escape(u) + "(?![\\w])", RegexOption.IGNORE_CASE).containsMatchIn(text) || loud && Regex("(?<![\\w.])@everyone\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) }
    fun people(c: String) { scope.launch { runCatching { val l = json.decodeFromJsonElement<List<Person>>(Api.rpc("community_people") { put("community", c) }); crowd.update { it + (c to l) } } } }
    fun mute(c: Channel) { channel(c.id) { it.copy(muted = !c.muted) }; quietly { Api.rpc("chat_options") { put("chat", c.id); put("muted", !c.muted); put("pinned", false) } } }
    fun takeDown(n: Note) = change(n) { Api.rpc("take_down") { put("id", n.id) } }
    /** Anything a person who runs a community can do. Says so if it didn't work. */
    fun manage(name: String, args: JsonObjectBuilder.() -> Unit) = quietly { Api.rpc(name, args) }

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
    private fun read(chat: String) { world.update { w -> w.copy(chats = w.chats.map { if (it.id == chat) it.copy(unread = 0) else it }) }; channel(chat) { it.copy(unread = 0) }; scope.launch { runCatching { Api.rpc("mark_read") { put("chat", chat) } }; stale() } }

    suspend fun pull(chat: String, older: Boolean = false) {
        val have = notes.value[chat].orEmpty(); if (older && (have.isEmpty() || chat in whole.value)) return
        val before = if (older) java.time.Instant.ofEpochMilli((have.firstOrNull { it.sent == Sent.Yes } ?: return).at).toString() else null
        val got = runCatching { Api.rpc("messages_of") { put("chat", chat); if (before != null) put("before", before) }.jsonArray.map { json.decodeFromJsonElement<Raw>(it).note() } }.getOrElse { if (have.isEmpty()) problem.value = Api.words(it); return }
        // A lot came in while you were away: what's older here no longer joins up, so it's fetched again when you scroll.
        val first = got.lastOrNull(); val gap = !older && got.size == 50 && first != null && have.none { it.id == first.id }
        if (got.size < 50) whole.update { it + chat } else if (gap) whole.update { it - chat }
        val no = world.value.blocked.map { it.id }.toSet()
        notes.update { all -> val l = all[chat].orEmpty().filter { !gap || it.sent != Sent.Yes || it.at >= first!!.at }; val ids = got.map { it.id }.toSet(); all + (chat to (l.filter { it.id !in ids } + got.filter { it.from !in no }.map { n -> l.firstOrNull { it.id == n.id }?.let { n.copy(local = it.local, source = it.source) } ?: n }).sortedBy { it.at }) }
    }

    /** Changes a message that's already here, and leaves the rest alone. */
    private fun swap(n: Note) = notes.update { all -> val l = all[n.chat] ?: return@update all; all + (n.chat to l.map { x -> if (x.id == n.id) n.copy(at = x.at, local = if (n.gone) null else x.local, source = if (n.gone) null else x.source) else if (x.reply?.id == n.id) x.copy(reply = n.quote) else x }) }

    /** Who is typing, by chat and person. */
    val typing = MutableStateFlow<Map<Pair<String, String>, Long>>(emptyMap())
    private fun quiet(chat: String, who: String) = typing.update { it - (chat to who) }
    private var typed = 0L
    fun type(chat: String) { val now = System.currentTimeMillis(); if (now - typed < 4000) return; typed = now; scope.launch { runCatching { Api.rpc("typing") { put("chat", chat) } } } }

    fun send(chat: String, text: String, reply: Quote? = null) { val t = text.trim().take(if (me?.plus == true) 4000 else 2000); if (t.isNotEmpty()) push(Note(UUID.randomUUID().toString(), chat, me?.id, t, System.currentTimeMillis(), Sent.Going, reply = reply)) }
    /** Files go out one after another. Videos take longer, so nothing else waits for them. */
    fun send(chat: String, files: List<Draft>, text: String = "", reply: Quote? = null) { val now = System.currentTimeMillis()
        files.forEachIndexed { i, f -> push(Note(UUID.randomUUID().toString(), chat, me?.id, if (i == 0) text.trim().take(2000) else "", now + i, Sent.Going, Media(f.kind, "", null, f.w, f.h, f.seconds), if (i == 0) reply else null, local = f.show, part = 0f, source = f.from.takeIf { it.scheme == "content" }), f) } }
    fun retry(n: Note) = push(n.copy(sent = Sent.Going), drafts[n.id])
    /** Takes a message that never went out off the screen. */
    fun drop(n: Note) { drafts.remove(n.id); ready.remove(n.id)?.let { m -> scope.launch { Files.remove(listOfNotNull(m.path, m.thumb)) } }; notes.update { all -> all + (n.chat to all[n.chat].orEmpty().filter { it.id != n.id }) } }

    fun edit(n: Note, text: String) = change(n) { Api.rpc("edit_note") { put("id", n.id); put("body", text.trim()) } }
    fun unsend(n: Note) = change(n) { Api.rpc("unsend") { put("id", n.id) }.also { n.media?.let { m -> scope.launch { Files.remove(listOfNotNull(m.path, m.thumb)) } } } }
    fun react(n: Note, emoji: String) { val my = me?.id ?: return
        // Shown right away, and put right by the server's answer.
        swap(n.copy(reactions = n.reactions.filter { it.who != my } + if (n.reactions.any { it.who == my && it.emoji == emoji }) emptyList() else listOf(Reaction(emoji, my))))
        change(n) { Api.rpc("react") { put("id", n.id); put("emoji", emoji) } } }
    private fun change(n: Note, what: suspend () -> JsonElement) { scope.launch { runCatching { swap(json.decodeFromJsonElement<Raw>(what()).note()); refresh() }.onFailure { problem.value = Api.words(it); swap(n) } } }

    fun options(c: Talk, muted: Boolean = c.muted, pinned: Boolean = c.pinned) { world.update { w -> w.copy(chats = w.chats.map { if (it.id == c.id) it.copy(muted = muted, pinned = pinned) else it }.inOrder()) }
        quietly { Api.rpc("chat_options") { put("chat", c.id); put("muted", muted); put("pinned", pinned) } } }

    suspend fun find(words: String): List<Note> = runCatching { Api.rpc("find_notes") { put("words", words) }.jsonArray.map { json.decodeFromJsonElement<Raw>(it).note() } }.getOrDefault(emptyList())
    /** Loads back until a message is here. */
    suspend fun reach(chat: String, id: String): Boolean { repeat(12) { val l = notes.value[chat]; if (l?.any { it.id == id } == true) return true; if (chat in whole.value) return false; pull(chat, older = l != null) }; return false }

    private val drafts = HashMap<String, Draft>()
    /** Files that are on the server already, in case only the last step failed. */
    private val ready = HashMap<String, Media>()
    /** Texts don't wait for a video. */
    private val line = kotlinx.coroutines.sync.Mutex(); private val quick = kotlinx.coroutines.sync.Mutex(); private val files = kotlinx.coroutines.sync.Mutex()
    private fun push(n: Note, f: Draft? = null) { if (f != null) drafts[n.id] = f; notes.update { if (n.chat in it) it else it + (n.chat to emptyList()) }; put(n); scope.launch {
        val r = runCatching { (if (f == null) quick else if (f.kind == "video") line else files).withLock {
            val m = f?.let { d -> ready[n.id] ?: Files.send(n.chat, d) { p -> scope.launch { notes.update { all -> all + (n.chat to all[n.chat].orEmpty().map { if (it.id == n.id && it.sent == Sent.Going) it.copy(part = p) else it }) } } }.also { ready[n.id] = it } }
            json.decodeFromJsonElement<Raw>(Api.rpc("send_note") { put("id", n.id); put("chat", n.chat); put("body", n.body); m?.let { put("media", json.encodeToJsonElement(it)) }; n.reply?.let { put("reply", it.id) } }).note() } }
        r.exceptionOrNull()?.let { if (it is CancellationException) throw it; if (it !is Refused) Phone.log("Sending: ${it.javaClass.simpleName} ${it.message}"); problem.value = if (it is Trouble) it.message else Api.words(it) }
        if (r.isSuccess) { drafts.remove(n.id); ready.remove(n.id); stale() }
        val now = r.getOrNull()?.copy(local = n.local, source = n.source) ?: n.copy(sent = Sent.No); put(now)
        if (r.isSuccess) world.update { w -> w.copy(chats = w.chats.map { if (it.id == n.chat) it.copy(last = Last(now.id, now.body, java.time.Instant.ofEpochMilli(now.at).toString(), now.from, now.media?.kind), at = java.time.Instant.ofEpochMilli(now.at).toString()) else it }.inOrder()) }
    } }
}
