package app.questline.dev

import android.annotation.SuppressLint
import android.content.Context
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.net.*
import app.questline.social.*
import app.questline.talk.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.webrtc.*
import java.util.UUID
import kotlin.math.roundToInt

/** A bot's own account. It's a real one on the real server, so nothing about the test is pretend. */
@Serializable data class Robot(val owner: String, val id: String, val username: String, val name: String, val password: String, val color: Int = 0, val session: Session? = null)

data class BotsUi(
    val bots: List<Robot> = emptyList(), val up: Boolean = false, val busy: String? = null, val said: String? = null,
    val inCall: Int = 0, val sharing: Boolean = false, val game: String? = null, val sees: String = "", val route: String = "", val waiting: String? = null,
)

/**
 * Up to three test friends that live inside your own headset. They sign in, text, call, share and
 * play like anyone else, so one person can try everything.
 */
@SuppressLint("StaticFieldLeak")
object Bots {
    val ui = MutableStateFlow(BotsUi())
    /** What you're sharing, the way it arrives at the bot. */
    val view = MutableStateFlow<VideoTrack?>(null)
    /** Sends the call the long way around, through the relay that strict home routers need. */
    val relay = MutableStateFlow(false)
    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val live = ArrayList<Bot>()
    private val making = Mutex()
    private var on = false
    private val names = listOf("Test Bot", "Bot Two", "Bot Three")

    fun load(c: Context) {
        if (on) return; on = true; context = c.applicationContext
        val kept = runCatching { json.decodeFromString<List<Robot>>(Server.store.getString("bots", "[]")!!) }.getOrDefault(emptyList())
        ui.value = BotsUi(kept); Watching.start(scope)
        if (kept.isNotEmpty()) scope.launch { while (Social.me == null) delay(500); wake() }
    }
    private fun save(l: List<Robot>) { ui.update { it.copy(bots = l) }; Server.store.edit().putString("bots", json.encodeToString(l)).apply() }
    internal fun keep(id: String, s: Session) = save(ui.value.bots.map { if (it.id == id) it.copy(session = s) else it })
    internal fun has(id: String?) = ui.value.bots.any { it.id == id }
    internal fun note(change: BotsUi.() -> BotsUi) = ui.update { it.change() }

    private fun wake() { val me = Social.me?.id
        ui.value.bots.filter { it.owner != me }.takeIf { it.isNotEmpty() }?.let { old -> save(ui.value.bots - old.toSet()); old.forEach { r -> scope.launch { runCatching { Bot(r, context, 9).delete() } } } }
        ui.value.bots.forEachIndexed { i, r -> if (live.none { it.me.id == r.id }) live += Bot(r, context, i).also { it.begin() } } }

    /** Makes sure there are [n] bots and that they're your friends. */
    private suspend fun need(n: Int, friends: Boolean = true) = making.withLock {
        val me = Social.me ?: throw Refused("signed_out")
        while (ui.value.bots.size < n) { val i = ui.value.bots.size; note { copy(busy = if (n == 1) "Making the bot" else "Making bot ${i + 1} of $n") }
            val user = "bot_" + UUID.randomUUID().toString().take(8); val pass = UUID.randomUUID().toString()
            val t = json.decodeFromString<Tokens>(Api.post("/functions/v1/account", buildJsonObject { put("action", "signup"); put("username", user); put("password", pass); put("name", names[i]); put("color", listOf(1, 3, 5)[i]) }, Server.now.value.key))
            val id = json.parseToJsonElement(String(android.util.Base64.decode(t.access_token.split('.')[1], android.util.Base64.URL_SAFE))).jsonObject.getValue("sub").jsonPrimitive.content
            save(ui.value.bots + Robot(me.id, id, user, names[i], pass, listOf(1, 3, 5)[i], Session(t.access_token, t.refresh_token, System.currentTimeMillis() + t.expires_in * 1000))) }
        wake()
        if (friends) live.take(n).forEach { befriend(it) }
    }
    /** The first bot asks like anyone would, and you answer. The other two are only there to fill a group. */
    private suspend fun ask(b: Bot) { if (Social.world.value.friends.any { it.id == b.me.id }) return; Watching.askedAt = System.currentTimeMillis()
        try { b.rpc("add_friend") { put("username", Social.me!!.username) } } catch (e: Refused) { if (e.code != "already_friends") throw e }; Social.refresh() }
    private suspend fun befriend(b: Bot) { if (Social.world.value.friends.any { it.id == b.me.id }) return; Watching.askedAt = 0; note { copy(busy = "Adding ${b.me.name} as a friend") }
        try { b.rpc("add_friend") { put("username", Social.me!!.username) } } catch (e: Refused) { if (e.code != "already_friends") throw e }
        Api.rpc("answer_friend") { put("person", b.me.id); put("yes", true) }; Social.refresh() }

    /** Runs something and puts words on the page if it goes wrong. */
    private fun go(what: suspend () -> Unit) = scope.launch { note { copy(said = null) }; try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { Phone.log("Bot: ${e.message}"); note { copy(said = Api.words(e)) } } finally { note { copy(busy = null) } } }

    fun make() = go { need(1, false); note { copy(busy = "Waiting for its friend request") }; ask(live[0]) }
    fun accept() = go { need(1) }
    suspend fun chat(): String? { need(1); note { copy(busy = null) }; return Social.dm(live[0].me.person()) }
    fun call() = go { need(1); note { copy(busy = null) }; chat()?.let { Room.start(it, live[0].me.name) } }
    fun groupCall() = go { need(3); note { copy(busy = "Making the group") }; val ids = ui.value.bots.map { it.id }.toSet()
        val c = Social.world.value.chats.firstOrNull { t -> t.group && t.people.map { it.id }.toSet().containsAll(ids) }?.id ?: Social.group("Bot group", ids.toList()).also { Social.refresh() }; note { copy(busy = null) }; Room.start(c, "Bot group") }

    /** Something the bot does in ten seconds, so there's time to open a game first. */
    fun later(what: Later) = go { need(1); val b = live[0]
        if (what == Later.Friend) { runCatching { Api.rpc("remove_friend") { put("person", b.me.id) } }; Social.refresh() }
        note { copy(busy = null) }; for (i in 10 downTo 1) { note { copy(waiting = "${what.label} in $i") }; delay(1000) }; note { copy(waiting = null) }
        when (what) { Later.Text -> b.text("Hey! This is a test message from the bot."); Later.Call -> b.ring(); Later.Friend -> { Watching.askedAt = System.currentTimeMillis(); b.rpc("add_friend") { put("username", Social.me!!.username) } }; Later.Game -> b.play(true) } }
    fun play() = go { need(1); live[0].play(ui.value.game == null) }
    fun share() { live.firstOrNull()?.share(!ui.value.sharing) }
    fun say() = Studio.greet()
    fun remove() = go { note { copy(busy = "Removing the bots") }; val all = live.toList(); live.clear(); all.forEach { it.delete() }; save(emptyList()); ui.value = BotsUi(said = "The bots and their accounts are gone."); Social.refresh() }

    /** Emulator only: a bot for someone on another computer, so the call isn't both ends on one slow processor. */
    fun lend(owner: String, username: String) = scope.launch { if (app.questline.BuildConfig.BUILD_TYPE != "emulator") return@launch
        val user = "bot_" + UUID.randomUUID().toString().take(8); val t = json.decodeFromString<Tokens>(Api.post("/functions/v1/account", buildJsonObject { put("action", "signup"); put("username", user); put("password", user + user); put("name", "Test Bot") }, Server.now.value.key))
        val id = json.parseToJsonElement(String(android.util.Base64.decode(t.access_token.split('.')[1], android.util.Base64.URL_SAFE))).jsonObject.getValue("sub").jsonPrimitive.content
        val b = Bot(Robot(owner, id, user, "Test Bot", user + user, 0, Session(t.access_token, t.refresh_token, System.currentTimeMillis() + 3_500_000)), context, 0); live.clear(); live += b; b.begin(); b.rpc("add_friend") { put("username", username) }; Phone.log("Lent $user") }

    enum class Later(val label: String) { Text("Texts me"), Call("Calls me"), Friend("Friend request"), Game("Starts a game") }

    /** The emulator on a PC without a graphics card needs far longer than a headset. */
    private val SLOW = if (app.questline.BuildConfig.BUILD_TYPE == "emulator") 10 else 1

    /** Tries everything that needs no hands. Takes about half a minute. */
    fun auto() = go {
        fun step(s: String) = note { copy(busy = s) }
        suspend fun wait(ms: Long, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms * SLOW; while (System.currentTimeMillis() < end) { if (ok()) return true; delay(50) }; return ok() }
        step("Asking the server"); var t = System.currentTimeMillis(); try { Api.rpc("home"); Checks.pass(Check.Server, "${System.currentTimeMillis() - t} ms") } catch (e: Exception) { Checks.fail(Check.Server, Api.words(e)); throw e }
        if (wait(8000) { Line.up.value }) Checks.pass(Check.Live) else Checks.fail(Check.Live, "Not connected")
        need(1); val b = live[0]; val chat = Social.dm(b.me.person()) ?: throw Refused("try_again"); if (!wait(15_000) { b.ready }) { Checks.fail(Check.Live, "The bot can't connect"); throw Refused("try_again") }
        step("Bot texts you"); t = System.currentTimeMillis(); val hi = "Test at ${t % 1_000_000}"; b.text(hi)
        if (wait(10_000) { Social.world.value.chats.firstOrNull { it.id == chat }?.last?.body == hi }) Checks.pass(Check.TextIn, "${System.currentTimeMillis() - t} ms") else Checks.fail(Check.TextIn, "Nothing after 10 s")
        step("You text the bot"); t = System.currentTimeMillis(); b.heardText = 0; Social.send(chat, "Hello bot")
        if (wait(10_000) { b.heardText > 0 }) Checks.pass(Check.TextOut, "${b.heardText - t} ms") else Checks.fail(Check.TextOut, "The bot got nothing in 10 s")
        step("Bot starts a game"); if (ui.value.game == null) b.play(true); if (wait(10_000) { Social.world.value.friends.firstOrNull { it.id == b.me.id }?.game != null }) Checks.pass(Check.TheirGame) else Checks.fail(Check.TheirGame, "Its game didn't show up")
        if (Room.ui.value.on) return@go
        step("Calling the bot"); Room.start(chat, b.me.name)
        if (!wait(25_000) { Room.ui.value.guests.any { it.live } }) { Checks.fail(Check.CallOut, Room.ui.value.problem ?: "Didn't connect in 25 s"); Room.hangUp(); return@go }
        step("Listening to the bot"); if (!wait(9000) { Watching.voice }) Checks.fail(Check.Speaker, "No sound arrived from the bot")
        step("Bot shares its screen"); if (!ui.value.sharing) b.share(true); if (!wait(15_000) { Checks.done.value[Check.See] != null }) Checks.fail(Check.See, "No picture arrived")
        delay(1500); Room.hangUp()
        // Calls have to keep working after the first one, and after a share.
        for (i in 1..2) { step("Calling again, $i of 2"); delay(2500); Room.start(chat, b.me.name); if (!wait(25_000) { Room.ui.value.guests.any { it.live } }) { Checks.fail(Check.Again, "Call ${i + 1} didn't connect"); Room.hangUp(); return@go }; if (i == 1) { b.share(true); delay(2500) } else delay(800); Room.hangUp() }
        Checks.pass(Check.Again, "Three in a row"); note { copy(said = "Done. Look at the list for anything red, then try the rest by hand.") }
    }
}
private fun Robot.person() = Person(id, username, name, color, java.time.Instant.now().toString())

/** Ticks things off by itself while you use the app. */
internal object Watching {
    @Volatile var askedAt = 0L
    /** The bot's voice arrived during this call. */
    @Volatile var voice = false; private set
    private val sinks = HashMap<VideoTrack, VideoSink>()
    fun start(s: CoroutineScope) {
        s.launch { Room.ui.collect { r -> val c = r.call; if (!r.on) { voice = false; sinks.clear() }
            if (r.since != null && c != null && r.guests.any { Bots.has(it.who.id) && it.live }) { Checks.pass(if (c.caller?.id == Social.me?.id) Check.CallOut else Check.CallIn); if (c.isGroup && r.guests.count { it.live } >= 2) Checks.pass(Check.Group, "${r.guests.count { it.live } + 1} people") } } }
        s.launch { Room.loud.collect { l -> if (!voice && l.any { Bots.has(it.key) && it.value > 0.04f }) { voice = true; if (Checks.done.value[Check.Speaker] == null) Checks.failed.update { it - Check.Speaker } } } }
        s.launch { Room.videos.collect { v -> v.filter { Bots.has(it.key) && it.value !in sinks }.forEach { (_, t) -> var n = 0; val k = VideoSink { f -> if (++n == 15) Checks.pass(Check.See, "${f.rotatedWidth} × ${f.rotatedHeight}") }; sinks[t] = k; runCatching { t.addSink(k) } } } }
        s.launch { Games.now.collect { g -> if (g != null) Checks.pass(Check.MyGame, g.name) } }
        s.launch { Social.world.collect { w -> if (w.me?.photo != null) Checks.pass(Check.Picture); if (askedAt > 0 && w.friends.any { Bots.has(it.id) }) { askedAt = 0; Checks.pass(Check.Friend, "You accepted it") }; if (w.friends.any { Bots.has(it.id) && it.game != null }) Checks.pass(Check.TheirGame) } }
        // Talk while you're muted: the bot has to hear nothing at all.
        s.launch { var clean = 0; while (isActive) { delay(500); val r = Room.ui.value; if (!r.muted || r.since == null || !Bots.has(r.guests.firstOrNull()?.who?.id)) { clean = 0; Studio.parrot.peak = 0f; continue }
            if (clean == 0) { delay(900); Studio.parrot.peak = 0f; Room.unheard = 0f; clean = 1; continue }
            if (Studio.parrot.peak > 0.03f) { Checks.fail(Check.Mute, "Your voice got through"); clean = 0 } else if (Room.unheard > 0.12f && ++clean > 4) Checks.pass(Check.Mute, "You talked, it heard nothing") } }
        s.launch { while (isActive) { delay(700); if (Studio.parrot.repeats > 0) Checks.pass(Check.Mic, "Repeated you ${Studio.parrot.repeats} times") } }
    }
}

/** One test friend, with its own sign-in, its own line to the server and its own end of the call. */
class Bot(val me: Robot, private val context: Context, private val n: Int) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private var pass = me.session
    private val line = Wire(me.name) { token() }
    private val lead = n == 0
    @Volatile var ready = false; private set
    @Volatile var heardText = 0L
    private var dm: String? = null

    private suspend fun token(): String = lock.withLock {
        pass?.takeIf { it.until - System.currentTimeMillis() > 90_000 }?.let { return it.access }
        val key = Server.now.value.key
        val t = json.decodeFromString<Tokens>(try { Api.post("/auth/v1/token?grant_type=refresh_token", buildJsonObject { put("refresh_token", pass?.refresh.orEmpty()) }, key) } catch (e: Refused) { if (e.code == "try_again") throw e; Api.post("/functions/v1/account", buildJsonObject { put("action", "signin"); put("username", me.username); put("password", me.password) }, key) })
        Session(t.access_token, t.refresh_token, System.currentTimeMillis() + t.expires_in * 1000).also { pass = it; Bots.keep(me.id, it) }.access
    }
    suspend fun rpc(name: String, args: JsonObjectBuilder.() -> Unit = {}): JsonElement { val t = Api.post("/rest/v1/rpc/$name", buildJsonObject(args), token()); return if (t.isBlank()) JsonNull else json.parseToJsonElement(t) }

    fun begin() {
        line.open(); line.join("user:${me.id}", { ready = true; if (lead) Bots.note { copy(up = true) } }) { e, d -> scope.launch { runCatching { hear(e, d) }.onFailure { Phone.log("${me.name}, $e: ${it.message}") } } }
        // Signing in once a minute is what makes a friend show as online.
        scope.launch { while (isActive) { runCatching { rpc("home") }; delay(60_000) } }
    }
    suspend fun delete() { leave(); line.close(); scope.cancel(); runCatching { Api.post("/functions/v1/account", buildJsonObject { put("action", "delete") }, token()) } }

    private suspend fun room() = dm ?: rpc("open_dm") { put("person", me.owner) }.jsonPrimitive.content.also { dm = it }
    suspend fun text(body: String, chat: String? = null) { val to = chat ?: room(); rpc("send_message") { put("id", UUID.randomUUID().toString()); put("chat", to); put("body", body) } }
    suspend fun ring() { val chat = room(); enter { rpc("start_call") { put("chat", chat) } } }
    suspend fun play(yes: Boolean) { rpc("playing") { put("pkg", if (yes) "com.AnotherAxiom.GorillaTag" else null); put("name", if (yes) "Gorilla Tag" else null) }; Bots.note { copy(game = if (yes) "Gorilla Tag" else null) } }

    private suspend fun hear(event: String, d: JsonObject) { when (event) {
        "message" -> { if (d.getValue("from").jsonObject.getValue("id").jsonPrimitive.content != me.owner || !lead) return
            heardText = System.currentTimeMillis(); Checks.pass(Check.TextOut); val said = d.getValue("body").jsonPrimitive.content; val chat = d.getValue("chat").jsonPrimitive.content; val low = said.lowercase(); delay(900)
            when { "call me" in low -> { text("Calling you now.", chat); ring() }; "game" in low -> { play(Bots.ui.value.game == null); text(if (Bots.ui.value.game != null) "I'm in Gorilla Tag now. Look at your friends list." else "I stopped playing.", chat) }
                "share" in low -> { if (id == null) text("Call me first, then I'll show you my screen.", chat) else { share(true); text("Sharing now.", chat) } }
                "help" in low -> text("Try: call me, game, share. Anything else and I repeat it.", chat); else -> text("You said: ${said.take(300)}", chat) } }
        // Like a friend who takes a moment to notice.
        "call" -> { val c = json.decodeFromJsonElement<CallCard>(d); // Your newest call always wins, whatever is left of an older one.
            if (id != c.id && coming != c.id) { coming = c.id; if (id != null) leave(); delay(1800L + n * 900); if (coming == c.id && id == null) enter { rpc("join_call") { put("call", c.id) } }; if (coming == c.id) coming = null } }
        "call_people" -> here(json.decodeFromJsonElement(d))
        "call_ended" -> { if (d["call"]?.jsonPrimitive?.content == coming) coming = null; if (d["call"]?.jsonPrimitive?.content == id) leave(false) }
    } }

    // ---- its end of a call ----
    private var id: String? = null
    /** The call it's about to pick up. */
    private var coming: String? = null
    private var alone = 0
    private var topic = ""
    private var pc: PeerConnection? = null
    private var sess = ""
    private var offered: String? = null
    private var sender: RtpSender? = null
    private var set = false
    private var answered = false
    private val early = ArrayList<IceCandidate>()
    private var beat: Job? = null
    private var met = false
    @Volatile private var linked = false
    private var frames = 0

    private suspend fun enter(ask: suspend () -> JsonElement) {
        val c = try { json.decodeFromJsonElement<CallCard>(ask()) } catch (e: Refused) { if (e.code != "call_over") throw e; return }
        id = c.id; topic = "call:${c.id}"; met = false; linked = false; alone = 0; Bots.note { copy(inCall = inCall + 1) }; Phone.log("${me.name} picked up")
        Studio.awake(); if (id != c.id) return
        Studio.run { runCatching { Studio.open(context, n) }.onFailure { Phone.log("Bot call: ${it.message}") } }
        var first = true
        line.join(topic, { Studio.run { if (id == c.id && first) { first = false; if (c.here.any { it.id == me.owner }) offer() } } }) { _, d -> Studio.run { if (id == c.id) runCatching { signal(d) }.onFailure { Phone.log("Bot call: ${it.message}") } } }
        scope.launch { delay(15_000); if (id == c.id && !linked) { Studio.awake(false); Studio.run { Phone.log("${me.name} still connecting: line ${line.up.value}, answered $answered, ${runCatching { "${pc?.signalingState()} ${pc?.iceConnectionState()}" }.getOrNull()}") } } }
        beat = scope.launch { while (isActive) { delay(3000); if (tick++ % 5 == 4) runCatching { rpc("beat_call") { put("call", c.id) } }.onSuccess { if (it is JsonNull) leave(false) else here(json.decodeFromJsonElement(it)) }; if (lead) look() } }
    }
    private var tick = 0
    /** Bots don't stay in a call by themselves. */
    private suspend fun here(c: CallCard) { if (c.id != id) return; if (c.here.any { it.id == me.owner }) { met = true; alone = 0 } else if (met || ++alone > 2) leave() }

    suspend fun leave(tell: Boolean = true) { val old = id ?: return; id = null; beat?.cancel(); line.leave(topic); val left = (Bots.ui.value.inCall - 1).coerceAtLeast(0)
        Bots.note { copy(inCall = left, sees = "", route = "", sharing = if (lead) false else sharing) }; if (lead) Bots.view.value = null
        Studio.run { val p = pc; pc = null; sender = null; set = false; early.clear(); offered = null; Studio.drop(p); if (lead) Studio.hide(); Studio.close(n) }
        if (tell) runCatching { rpc("leave_call") { put("call", old) } } }

    private fun make(s: String): PeerConnection { Studio.drop(pc); pc = null; sess = s; set = false; answered = false; early.clear(); sender = null
        val ice = Server.now.value.relays.ifEmpty { listOf(Relay(listOf("turn:eu-0.turn.peerjs.com:3478", "turn:us-0.turn.peerjs.com:3478"), "peerjs", "peerjsp")) }.map { PeerConnection.IceServer.builder(it.urls).setUsername(it.username).setPassword(it.password).createIceServer() } + PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        val config = PeerConnection.RTCConfiguration(ice).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY; bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE; if (Bots.relay.value) iceTransportsType = PeerConnection.IceTransportsType.RELAY }
        return Studio.factory!!.createPeerConnection(config, watch(s))!!.also { pc = it } }
    private fun say(kind: String, more: JsonObjectBuilder.() -> Unit) = line.say(topic, "signal", buildJsonObject { put("to", me.owner); put("from", me.id); put("kind", kind); put("sess", sess); more() })
    private fun prefer(t: RtpTransceiver) { runCatching { t.setCodecPreferences(Studio.factory!!.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs.sortedBy { if (it.mimeType.equals("video/H264", true)) 0 else 1 }) } }

    private fun offer() { val p = make(UUID.randomUUID().toString().take(8)); val both = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf("q"))
        val a = p.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, both); if (lead) a.sender.setTrack(Studio.voice, false); val v = p.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, both); prefer(v); sender = v.sender
        p.createOffer(done { s -> p.setLocalDescription(done { offered = p.localDescription.description; again(p, 0) }, s) }, MediaConstraints()) }
    private fun again(p: PeerConnection, tries: Int) { if (pc !== p || answered || tries > 5) return; say("offer") { put("sdp", offered); put("who", json.encodeToJsonElement(Person.serializer(), me.person())) }; Studio.work.postDelayed({ again(p, tries + 1) }, 4000) }

    private fun signal(d: JsonObject) { fun s(k: String) = (d[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (s("from") != me.owner || (s("to") != me.id && s("to") != "*")) return
        when (s("kind")) {
            "offer" -> { if (sess == s("sess") && pc != null) { pc?.localDescription?.let { l -> say("answer") { put("sdp", l.description) } }; return }
                val p = make(s("sess")); p.setRemoteDescription(done { p.transceivers.forEach { t -> t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV; if (t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) { if (lead) t.sender.setTrack(Studio.voice, false) } else { prefer(t); sender = t.sender } }
                    p.createAnswer(done { a -> p.setLocalDescription(done { say("answer") { put("sdp", p.localDescription.description) }; settle(p) }, a) }, MediaConstraints()) }, SessionDescription(SessionDescription.Type.OFFER, s("sdp"))) }
            "answer" -> { val p = pc; if (p != null && sess == s("sess") && !answered) { answered = true; p.setRemoteDescription(done { settle(p) }, SessionDescription(SessionDescription.Type.ANSWER, s("sdp"))) } }
            "ice" -> { val c = IceCandidate(s("mid"), d["line"]?.jsonPrimitive?.intOrNull ?: 0, s("cand")); if (set && sess == s("sess")) pc?.addIceCandidate(c) else early += c }
        } }
    private fun settle(p: PeerConnection) { if (pc !== p) return; set = true; early.forEach { p.addIceCandidate(it) }; early.clear(); if (!lead) return
        frames = 0; p.transceivers.forEach { t -> if (t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) sender = t.sender; when (val k = t.receiver.track()) {
            is AudioTrack -> k.addSink { b, _, rate, channels, _, _ -> runCatching { val s = b.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer(); val one = ShortArray(s.remaining() / channels) { s.get(it * channels) }; Studio.parrot.hear(resample(one, rate, 48_000)) } }
            is VideoTrack -> { k.addSink { f -> if (++frames == 15) { Checks.pass(Check.Share, "${f.rotatedWidth} × ${f.rotatedHeight}"); Bots.view.value = k } } }
            else -> Unit } } }
    fun share(yes: Boolean) { if (id == null) return; Studio.run { if (id == null) return@run; if (yes) Studio.show(me.name)?.let { sender?.setTrack(it, false) } else { sender?.setTrack(null, false); Studio.hide() }
        sender?.let { s -> runCatching { val x = s.parameters; x.encodings.forEach { it.maxBitrateBps = 4_000_000; it.maxFramerate = 30 }; s.parameters = x } }; Bots.note { copy(sharing = yes) }; state() } }
    private fun state() = line.say(topic, "signal", buildJsonObject { put("to", "*"); put("from", me.id); put("kind", "state"); put("muted", !lead); put("sharing", lead && Bots.ui.value.sharing) })

    /** The numbers that say whether sharing is any good at the other end. */
    private fun look() = Studio.run { pc?.getStats { r -> val all = r.statsMap.values; val v = all.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "video" }; val w = v?.members?.get("frameWidth"); val f = (v?.members?.get("framesPerSecond") as? Double)?.roundToInt()
        val pair = all.filter { it.type == "candidate-pair" && it.members["nominated"] == true }.maxByOrNull { (it.members["bytesReceived"] as? java.math.BigInteger)?.toLong() ?: 0 }; val kind = pair?.members?.get("localCandidateId")?.let { r.statsMap[it] }?.members?.get("candidateType"); val rtt = ((pair?.members?.get("currentRoundTripTime") as? Double ?: 0.0) * 1000).roundToInt()
        if (w != null && f != null && f > 0 && Checks.done.value[Check.Share] != null) Checks.pass(Check.Share, "$w × ${v.members["frameHeight"]}, $f fps"); Bots.note { copy(sees = if (w != null && f != null) "$w × ${v.members["frameHeight"]}, $f fps" else "", route = if (kind == null) "" else (if (kind == "relay") "through the relay" else "straight") + ", $rtt ms") } } }

    private fun watch(s: String) = object : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) { Studio.run { if (sess == s) say("ice") { put("cand", c.sdp); put("mid", c.sdpMid); put("line", c.sdpMLineIndex) } } }
        override fun onConnectionChange(x: PeerConnection.PeerConnectionState) { Studio.run { if (sess != s) return@run; if (x == PeerConnection.PeerConnectionState.CONNECTED) { met = true; linked = true; state(); if (lead) { Studio.greet(); Studio.work.postDelayed({ if (id != null && !Studio.talks) Phone.log("Bot call: this headset gave the bot no way to talk") }, if (app.questline.BuildConfig.BUILD_TYPE == "emulator") 60_000 else 6000) } } else if (x == PeerConnection.PeerConnectionState.FAILED) Phone.log("${me.name}: the connection failed") } }
        override fun onSignalingChange(x: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(x: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(b: Boolean) = Unit
        override fun onIceGatheringChange(x: PeerConnection.IceGatheringState?) = Unit
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) = Unit
        override fun onAddStream(x: MediaStream?) = Unit
        override fun onRemoveStream(x: MediaStream?) = Unit
        override fun onDataChannel(c: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }
    private fun done(ok: (SessionDescription) -> Unit) = object : SdpObserver {
        private val none = SessionDescription(SessionDescription.Type.OFFER, ""); private val p = pc
        private fun run(s: SessionDescription) { Studio.run { if (pc != null && pc === p) runCatching { ok(s) }.onFailure { Phone.log("Bot call: ${it.message}") } } }
        override fun onCreateSuccess(s: SessionDescription) = run(s)
        override fun onSetSuccess() = run(none)
        override fun onCreateFailure(e: String?) = Phone.log("Bot call: $e")
        override fun onSetFailure(e: String?) = Phone.log("Bot call: $e")
    }
}
