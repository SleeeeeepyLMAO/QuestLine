package app.questline.talk

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.bt.Ringer
import app.questline.call.*
import app.questline.net.*
import app.questline.social.CallCard
import app.questline.social.Person
import app.questline.social.Social
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class Guest(val who: Person, val live: Boolean = false, val muted: Boolean = false, val sharing: Boolean = false)
data class RoomState(
    val chat: String? = null, val call: CallCard? = null, val title: String = "", val starting: Boolean = false, val since: Long? = null,
    val guests: List<Guest> = emptyList(), val muted: Boolean = false, val sharing: Boolean = false, val gameSound: Boolean = true,
    /** Android gave the mic to the game. */
    val micTaken: Boolean = false, val problem: String? = null, val picture: String = "",
    /** A community's voice channel: nobody is rung, and it stays open while you wait. */
    val voice: Boolean = false,
) { val on get() = starting || call != null }

/** How the picture is made. More detail means fewer pictures a second, because the headset can only do so much next to a game. */
enum class Quality(val label: String, val w: Int, val h: Int, val rate: Int, val bits: Int) {
    Smooth("Smooth", 1280, 720, 66, 7_000_000), Balanced("Balanced", 1600, 900, 40, 10_000_000), Sharp("Sharp", 1920, 1080, 33, 15_000_000);
    companion object { fun of(i: Int) = entries.getOrElse(i) { Balanced } }
}

/**
 * A call between Quests. Everyone connects straight to everyone else, and the server only introduces
 * them. Whoever joins makes the offers, so two sides never try at once.
 */
@SuppressLint("StaticFieldLeak")
object Room {
    val ui = MutableStateFlow(RoomState())
    /** How loud each person is right now, from 0 to 1. Your own is under your id. */
    val loud = MutableStateFlow<Map<String, Float>>(emptyMap())
    val videos = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())
    /** Your own screen while you share it, so you can see what they see. */
    val mine = MutableStateFlow<VideoTrack?>(null)
    /** How loud you are while muted. Nobody gets this, it only proves that muting works. */
    @Volatile var unheard = 0f
    /** How loud the mic really is, before muting. Zero means the headset gives silence. */
    @Volatile var raw = 0f
    /** Only for tests: talks for you, in place of the mic. */
    @Volatile var stand: ((Int, Int, ByteBuffer) -> Unit)? = null
    /** Every call gets its own thread, so nothing left over from the last one can hold it up. */
    @Volatile private var work = fresh()
    @Volatile private var closed = CountDownLatch(0)
    private fun fresh() = Handler(HandlerThread("room").apply { start() }.looper)
    private fun where(t: Thread) = t.stackTrace.take(7).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var context: Context
    var egl: EglBase? = null; private set
    private var factory: PeerConnectionFactory? = null
    private var device: JavaAudioDeviceModule? = null
    private var voiceSource: AudioSource? = null
    private var voice: AudioTrack? = null
    private var sound: GameSound? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var helper: SurfaceTextureHelper? = null
    private var screenSource: VideoSource? = null
    private var screen: VideoTrack? = null
    private var pacer: Pace? = null
    private var cleaner = Cleaner("call")
    private var knob: Knob? = null
    private var silent = 0
    private var beat: Job? = null
    private var before = AudioManager.MODE_NORMAL
    private val levels = java.util.concurrent.ConcurrentHashMap<String, Float>()
    private var me = ""
    private var topic = ""
    @Volatile private var turn = 0

    private class Peer(val who: Person, val sess: String, val mine: Boolean, val pc: PeerConnection) { var sender: RtpSender? = null; var ready = false; val early = ArrayList<IceCandidate>(); var offer: String? = null; var tries = 0; var gone = false; var sink: AudioTrackSink? = null; var heard: AudioTrack? = null }
    private val peers = LinkedHashMap<String, Peer>()
    private val strays = HashMap<String, ArrayList<IceCandidate>>()

    fun load(c: Context) { context = c.applicationContext }
    /** Where sound goes and how loud, for reports. */
    fun soundNow(c: Context): String { val a = c.getSystemService(AudioManager::class.java); fun v(s: Int) = "${a.getStreamVolume(s)}/${a.getStreamMaxVolume(s)}"
        return "volume ${v(AudioManager.STREAM_MUSIC)}, call volume ${v(AudioManager.STREAM_VOICE_CALL)}, mode ${a.mode}, mic off ${a.isMicrophoneMute}, out " + a.getDevices(AudioManager.GET_DEVICES_OUTPUTS).joinToString { "${it.type}" } + ", in " + a.getDevices(AudioManager.GET_DEVICES_INPUTS).joinToString { "${it.type}" } }
    private fun log(s: String) = Phone.log(s)

    /** Calls a chat, or joins the call that's already going there. */
    fun enterVoice(chat: String, title: String) = enter(chat, title, true) { Api.rpc("start_call") { put("chat", chat) } }
    fun start(chat: String, title: String) = enter(chat, title) { Api.rpc("start_call") { put("chat", chat) } }
    fun join(c: CallCard) { Social.stopRinging(); enter(c.chat, c.title) { Api.rpc("join_call") { put("call", c.id) } } }

    private fun enter(chat: String, title: String, voice: Boolean = false, ask: suspend () -> JsonElement) {
        if (ui.value.on) { if (ui.value.chat == chat) return; hangUp() }
        if (Link.ui.value.local) FaceTime.close() else if (Link.ui.value.stage != Stage.Off) Link.hangUp()
        val id = Social.me?.id ?: return; val mine = ++turn; me = id
        ui.value = RoomState(chat, title = title, starting = true, gameSound = ui.value.gameSound, voice = voice)
        val carry = scope.async { withTimeoutOrNull(2500) { Relays.fresh() } }
        scope.launch {
            val card = try { json.decodeFromJsonElement<CallCard>(ask()) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (mine == turn) { ui.value = RoomState(problem = Api.words(e), gameSound = ui.value.gameSound); Social.problem.value = Api.words(e) }; Social.refresh(); return@launch }
            if (mine != turn) { runCatching { Api.rpc("leave_call") { put("call", card.id) } }; return@launch }
            carry.await()
            LinkService.start(context)
            val before = closed; val last = work.looper.thread; closed = CountDownLatch(1); work = fresh()
            work.post { if (!before.await(2, TimeUnit.SECONDS)) { log("The last call never finished: " + where(last)); forget() }; if (!cleaner.gone(3500)) log("The last call is still being put away") }
            work.post { runCatching { prepare(); log("Sound: " + soundNow(context)) }.onFailure { log("Call: ${it.message}"); scope.launch { quit("The call couldn't start.") } } }
            ui.update { it.copy(call = card, starting = false, guests = card.people.filter { p -> p.who.id != id && p.state == "in" }.map { p -> Guest(p.who) }, title = card.title.takeIf { card.isGroup && card.community == null } ?: title, voice = card.community != null) }
            if (card.here.size <= 1 && card.community == null && Prefs.now.value.ring) Ringer.start(2)
            topic = "call:${card.id}"; var first = true
            Line.join(topic, ready = { work.post { if (mine == turn) { if (first) { first = false; card.here.filter { it.id != id }.forEach(::call) } else tell() } } }) { _, d -> work.post { if (mine == turn) runCatching { hear(d) }.onFailure { log("Call: ${it.message}") } } }
            silent = 0; beat?.cancel(); beat = launch { while (isActive) { delay(15_000); runCatching { Api.rpc("beat_call") { put("call", card.id) } }.onSuccess { if (it is JsonNull) over(card.id) else people(json.decodeFromJsonElement(it)) } } }
            launch { while (mine == turn && ui.value.on) { delay(80); val now = levels.toMap(); loud.update { old -> now.mapValues { (k, v) -> Card.follow(old[k] ?: 0f, v) } }; levels.keys.forEach { levels[it] = 0f } } }
            launch { while (mine == turn && ui.value.on) { delay(3000); work.post { check() } } }
            launch { delay(15_000); if (mine == turn && ui.value.since == null && ui.value.guests.isNotEmpty()) { val t = work.looper.thread; var free = false; work.post { free = true; log("Still connecting: live line ${Line.up.value}, " + peers.values.joinToString { p -> "${p.who.name} ${if (p.mine) "asked ${p.tries}x" else "was asked"}, answered ${p.ready}, ${runCatching { "${p.pc.signalingState()} ${p.pc.iceConnectionState()}" }.getOrNull()}" }.ifEmpty { "nobody to connect to" }) }; delay(2500); if (!free) log("The call is stuck: " + where(t)) } }
        }
    }

    /** Drops everything without putting it away. Only for a call that hangs, because this can't. */
    private fun forget() { capturer = null; helper = null; screen = null; screenSource = null; voice = null; voiceSource = null; factory = null; device = null; egl = null; sound = null; pacer = null; peers.clear(); strays.clear(); mine.value = null; videos.value = emptyMap() }

    private fun prepare() {
        if (factory != null) return
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        cleaner = Cleaner("call"); val e = EglBase.create(); egl = e; sound = GameSound(context.applicationInfo.uid, ::log)
        device = JavaAudioDeviceModule.builder(context).setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            // Media, so it follows the headset's normal volume and mixes with the game.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .createAudioDeviceModule()
        if (app.questline.BuildConfig.BUILD_TYPE == "emulator") Tap.pretend(device!!)   // its sound service crashes during calls
        Tap.set(device!!) { channels, rate, buffer ->
            raw = maxOf(raw, Card.loudness(buffer.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer())); stand?.invoke(channels, rate, buffer)
            if (ui.value.muted) { unheard = maxOf(unheard * 0.98f, Card.loudness(buffer.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer())); val z = buffer.duplicate(); z.clear(); while (z.hasRemaining()) z.put(0) } else hear(me, buffer)
            if (ui.value.sharing && ui.value.gameSound) sound?.mix(rate, channels, buffer)
        }
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(device).setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true)).setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext)).createPeerConnectionFactory()
        voiceSource = factory!!.createAudioSource(MediaConstraints()); voice = factory!!.createAudioTrack("voice", voiceSource)
        val am = context.getSystemService(AudioManager::class.java); before = am.mode; am.mode = AudioManager.MODE_IN_COMMUNICATION
        knob = Knob(context) { if (app.questline.dev.Trial.ui.value.on) return@Knob; mute(); log(if (ui.value.muted) "Muted with the volume buttons" else "Unmuted with the volume buttons"); if (ui.value.muted) Ringer.low() else Ringer.chirp() }.also { it.start() }
    }
    private fun hear(id: String, b: ByteBuffer) { val l = Card.loudness(b.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer()); if (l > (levels[id] ?: 0f)) levels[id] = l }

    private fun relays() = listOf(PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478")).createIceServer()) +
        Relays.now.ifEmpty { Server.now.value.relays }.map { PeerConnection.IceServer.builder(it.urls).setUsername(it.username).setPassword(it.password).createIceServer() }

    private fun make(who: Person, sess: String, mine: Boolean): Peer {
        peers[who.id]?.let(::drop)
        val config = PeerConnection.RTCConfiguration(relays()).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY; bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE }
        val pc = factory!!.createPeerConnection(config, Watch(who.id, sess)) ?: throw IllegalStateException("no connection")
        val p = Peer(who, sess, mine, pc); peers[who.id] = p; strays.remove(sess)?.let { p.early += it }
        ui.update { u -> if (u.guests.any { it.who.id == who.id }) u else u.copy(guests = u.guests + Guest(who)) }
        return p
    }

    private fun call(who: Person) {
        val f = factory ?: return; val p = make(who, UUID.randomUUID().toString().take(8), true)
        p.pc.addTransceiver(voice, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf("q")))
        // A place for the screen from the start, so sharing begins without a new handshake.
        val v = p.pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf("q")))
        prefer(f, v); p.sender = v.sender; screen?.let { v.sender.setTrack(it, false) }
        p.pc.createOffer(object : Done("offer", {}) { override fun onCreateSuccess(s: SessionDescription) { work.post { if (!p.gone) p.pc.setLocalDescription(Done("offer") { if (p.gone) return@Done; p.offer = s.description; offer(p) }, s) } } }, MediaConstraints())
    }
    private fun offer(p: Peer) { if (peers[p.who.id] !== p || p.ready) return; if (p.tries++ > 5) return; send(p, "offer") { put("sdp", p.offer); put("who", json.encodeToJsonElement(Person.serializer(), Social.me!!.person)) }; work.postDelayed({ offer(p) }, 4000) }

    /** H.264 first: the Quest's chip makes it, so the game keeps its processor time. */
    private fun prefer(f: PeerConnectionFactory, t: RtpTransceiver) { runCatching { val all = f.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs; t.setCodecPreferences(all.sortedBy { if (it.mimeType.equals("video/H264", true)) 0 else 1 }) } }

    private fun send(p: Peer, kind: String, more: JsonObjectBuilder.() -> Unit) = Line.say(topic, "signal", buildJsonObject { put("to", p.who.id); put("from", me); put("kind", kind); put("sess", p.sess); more() })
    private fun tell() = Line.say(topic, "signal", buildJsonObject { put("to", "*"); put("from", me); put("kind", "state"); put("muted", ui.value.muted); put("sharing", ui.value.sharing) })

    private fun hear(d: JsonObject) {
        fun s(k: String) = (d[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val from = s("from"); if (from == me || (s("to") != me && s("to") != "*")) return
        val p = peers[from]
        when (s("kind")) {
            "offer" -> { if (p?.sess == s("sess")) { if (p.ready) p.pc.localDescription?.let { l -> send(p, "answer") { put("sdp", l.description) } }; return }
                val who = ui.value.call?.people?.firstOrNull { it.who.id == from }?.who ?: json.decodeFromJsonElement(d.getValue("who")); answer(make(who.copy(id = from), s("sess"), false), s("sdp")) }
            "answer" -> if (p != null && p.sess == s("sess") && !p.ready) { p.ready = true; p.pc.setRemoteDescription(Done("answer") { settle(p) }, SessionDescription(SessionDescription.Type.ANSWER, s("sdp"))) }
            "ice" -> { val c = IceCandidate(s("mid"), d["line"]?.jsonPrimitive?.intOrNull ?: 0, s("cand")); if (p != null && p.sess == s("sess")) { if (p.ready && p.pc.remoteDescription != null) p.pc.addIceCandidate(c) else p.early += c } else strays.getOrPut(s("sess")) { ArrayList() } += c }
            "state" -> ui.update { u -> u.copy(guests = u.guests.map { if (it.who.id == from) it.copy(muted = d["muted"]?.jsonPrimitive?.booleanOrNull ?: false, sharing = d["sharing"]?.jsonPrimitive?.booleanOrNull ?: false) else it }) }
        }
    }

    private fun answer(p: Peer, sdp: String) = p.pc.setRemoteDescription(Done("offer") {
        if (p.gone) return@Done
        p.pc.transceivers.forEach { t -> t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
            if (t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) t.sender.setTrack(voice, false) else { factory?.let { prefer(it, t) }; p.sender = t.sender; screen?.let { t.sender.setTrack(it, false) } } }
        p.ready = true
        p.pc.createAnswer(object : Done("answer", {}) { override fun onCreateSuccess(s: SessionDescription) { work.post { if (!p.gone) p.pc.setLocalDescription(Done("answer") { if (p.gone) return@Done; send(p, "answer") { put("sdp", s.description) }; settle(p) }, s) } } }, MediaConstraints())
    }, SessionDescription(SessionDescription.Type.OFFER, sdp))

    private fun settle(p: Peer) {
        if (p.gone) return
        p.early.forEach { p.pc.addIceCandidate(it) }; p.early.clear()
        // Asking for the list throws away every sender handed out before, so the one for the screen has to be taken from here.
        p.pc.transceivers.forEach { t -> if (t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) p.sender = t.sender; when (val k = t.receiver.track()) {
            is AudioTrack -> if (p.heard == null) { val s = AudioTrackSink { b, _, _, _, _, _ -> runCatching { hear(p.who.id, b) } }; k.addSink(s); p.sink = s; p.heard = k }
            is VideoTrack -> videos.update { it + (p.who.id to k) }
            else -> Unit
        } }
        tune()
    }

    private class Watch(val id: String, val sess: String) : PeerConnection.Observer {
        private fun mine() = peers[id]?.takeIf { it.sess == sess }
        override fun onIceCandidate(c: IceCandidate) { work.post { mine()?.let { p -> send(p, "ice") { put("cand", c.sdp); put("mid", c.sdpMid); put("line", c.sdpMLineIndex) } } } }
        override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { work.post { val p = mine() ?: return@post; when (s) {
            PeerConnection.PeerConnectionState.CONNECTED -> { Ringer.stop(); if (ui.value.since == null) { Ringer.chirp(); log("Call connected") }; ui.update { u -> u.copy(since = u.since ?: System.currentTimeMillis(), guests = u.guests.map { if (it.who.id == id) it.copy(live = true) else it }) }; tell(); tune() }
            PeerConnection.PeerConnectionState.DISCONNECTED -> ui.update { u -> u.copy(guests = u.guests.map { if (it.who.id == id) it.copy(live = false) else it }) }
            PeerConnection.PeerConnectionState.FAILED -> { log("A connection in the call failed"); ui.update { u -> u.copy(guests = u.guests.map { if (it.who.id == id) it.copy(live = false) else it }) }; if (p.mine) work.postDelayed({ if (mine() === p && ui.value.call != null) call(p.who) }, 1500) }
            else -> Unit
        } } }
        override fun onSignalingChange(s: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(b: Boolean) = Unit
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) = Unit
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) = Unit
        override fun onAddStream(s: MediaStream?) = Unit
        override fun onRemoveStream(s: MediaStream?) = Unit
        override fun onDataChannel(c: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }
    private open class Done(private val what: String, private val ok: () -> Unit) : SdpObserver {
        override fun onCreateSuccess(s: SessionDescription) = Unit
        override fun onSetSuccess() { work.post { runCatching(ok).onFailure { log("Call, $what: ${it.message}") } } }
        override fun onCreateFailure(e: String?) = log("Call, $what: $e")
        override fun onSetFailure(e: String?) = log("Call, $what: $e")
    }

    private fun drop(p: Peer) { if (p.gone) return; p.gone = true; p.heard?.let { h -> p.sink?.let { runCatching { h.removeSink(it) } } }; videos.update { it - p.who.id }; cleaner.add("connection") { p.pc.dispose() }; peers.remove(p.who.id, p); levels.remove(p.who.id) }

    /** Who the server says is in this call. */
    fun people(c: CallCard) {
        if (ui.value.call?.id != c.id) return
        ui.update { it.copy(call = c) }
        work.post { val here = c.here.map { it.id }.toSet(); peers.values.filter { it.who.id !in here }.forEach(::drop); ui.update { u -> u.copy(guests = u.guests.filter { it.who.id in here }) } }
    }
    fun over(id: String) { val u = ui.value; if (u.call?.id == id) quit(if (u.since == null && u.guests.isEmpty()) "No answer from ${u.title}." else null) }

    private fun check() {
        val rec = context.getSystemService(AudioManager::class.java).activeRecordingConfigurations.filter { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION }
        val taken = rec.isNotEmpty() && rec.all { it.isClientSilenced }; val quiet = raw == 0f && Tap.works && app.questline.BuildConfig.BUILD_TYPE != "emulator"; raw = 0f
        // The mic gives pure zeros when Quest hands it to someone else, even before Android says so. A quiet room never does.
        if (taken || quiet) { if (++silent in setOf(1, 2, 4, 7, 11)) Tap.again = true } else silent = 0
        val lost = taken || silent >= 3
        if (lost != ui.value.micTaken) { log(if (lost) "Another app has the mic: " + context.getSystemService(AudioManager::class.java).activeRecordingConfigurations.joinToString { "source ${it.clientAudioSource}${if (it.isClientSilenced) " silenced" else ""}" } + ", game ${app.questline.social.Games.now.value?.name}" else "The mic is back"); ui.update { it.copy(micTaken = lost) } }
        val p = peers.values.firstOrNull { it.pc.connectionState() == PeerConnection.PeerConnectionState.CONNECTED }
        if (p == null || (!ui.value.sharing && ui.value.guests.none { it.sharing })) { if (ui.value.picture.isNotEmpty()) ui.update { it.copy(picture = "") }; return }
        p.pc.getStats { r -> val all = r.statsMap.values; val s = if (ui.value.sharing) all.filter { it.type == "outbound-rtp" && it.members["kind"] == "video" }.firstOrNull() else all.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "video" }
            val w = s?.members?.get("frameWidth"); val h = s?.members?.get("frameHeight"); val f = (s?.members?.get("framesPerSecond") as? Double)?.roundToInt()
            if (w != null && f != null) { ui.update { it.copy(picture = "$w × $h, $f fps") }; log("Picture: ${w}x$h, $f a second" + if (ui.value.sharing) ", headset makes ${pacer?.rate() ?: 0}, held back by ${s.members["qualityLimitationReason"]}, encoder ${s.members["encoderImplementation"]}" else ", decoder ${s.members["decoderImplementation"]}") } }
    }

    fun mute() { val m = !ui.value.muted; ui.update { it.copy(muted = m) }; work.post { voice?.setEnabled(Tap.works || !m); tell() } }
    fun setGameSound(on: Boolean) = ui.update { it.copy(gameSound = on) }

    fun share(consent: Intent) { if (ui.value.call == null) return; LinkService.share(context); begin(consent, 0) }
    private fun begin(consent: Intent, tries: Int) {
        if (!LinkService.mayCapture && tries < 25) { work.postDelayed({ begin(consent, tries + 1) }, 150); return }
        work.post { runCatching {
            val f = factory ?: return@runCatching; val q = Quality.of(Prefs.now.value.quality)
            val cap = ScreenCapturerAndroid(consent, object : MediaProjection.Callback() { override fun onStop() { stopSharing() } })
            val src = f.createVideoSource(false); val h = SurfaceTextureHelper.create("room-screen", egl!!.eglBaseContext); val pace = Pace(src.capturerObserver, q.rate); pacer = pace
            cap.initialize(h, context, pace); cap.startCapture(q.w, q.h, 60)
            capturer = cap; helper = h; screenSource = src; screen = f.createVideoTrack("screen", src); val t0 = screen; mine.value = screen; peers.values.forEach { it.sender?.setTrack(screen, false) }
            sound?.projection = cap.mediaProjection; ui.update { it.copy(sharing = true) }; tune(); tell(); work.postDelayed({ if (screen === t0) tune() }, 1500); log("Sharing the headset's view at ${q.w}x${q.h}")
        }.onFailure { log("Screen sharing: ${it.message}"); Social.problem.value = "Screen sharing didn't start. Try again."; clear() } }
    }
    fun stopSharing() { work.post { if (capturer != null) { clear(); tell(); log("Stopped sharing") } } }

    /** Every person watching needs their own copy of the video, so a bigger group gets a smaller picture. */
    private fun tune() { if (screen == null) return; val q = Quality.of(Prefs.now.value.quality); val n = peers.size.coerceAtLeast(1); peers.values.forEach { p -> runCatching {
        val s = p.sender ?: return@runCatching; val x = s.parameters
        x.degradationPreference = when (q) { Quality.Smooth -> RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE; Quality.Balanced -> RtpParameters.DegradationPreference.BALANCED; Quality.Sharp -> RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION }
        x.encodings.forEach { it.maxBitrateBps = maxOf(q.bits / n, 2_000_000); it.maxFramerate = q.rate + 8; it.scaleResolutionDownBy = when { n <= 1 -> 1.0; n == 2 -> 1.25; n <= 4 -> 1.5; else -> 2.0 } }
        s.parameters = x; p.pc.setBitrate(300_000, minOf(4_000_000, q.bits / n), q.bits / n + 200_000)
    } } }

    private fun clear() {
        mine.value = null; pacer = null; val game = sound; cleaner.add("game sound") { game?.projection = null }
        val c = capturer; val h = helper; val t = screen; val f = screenSource; capturer = null; helper = null; screen = null; screenSource = null
        peers.values.forEach { runCatching { it.sender?.setTrack(null, false) } }
        // A moment for the page to let go of the picture first.
        cleaner.add("screen") { runCatching { c?.stopCapture() }; Thread.sleep(400); runCatching { c?.dispose() }; runCatching { h?.dispose() }; runCatching { t?.dispose() }; f?.dispose() }
        ui.update { it.copy(sharing = false, picture = "") }; if (ui.value.on) LinkService.refresh(context)
    }

    fun hangUp() { val id = ui.value.call?.id; if (!ui.value.on) return; quit(null); if (id != null) CoroutineScope(Dispatchers.IO).launch { runCatching { Api.rpc("leave_call") { put("call", id) } }; Social.refresh() } }

    private fun quit(why: String?) {
        if (!ui.value.on) return
        turn++; beat?.cancel(); Ringer.stop(); val t = topic; topic = ""; if (t.isNotEmpty()) Line.leave(t)
        val keep = ui.value.gameSound; ui.value = RoomState(gameSound = keep); loud.value = emptyMap(); levels.clear(); why?.let { Social.problem.value = it }
        val mineToo = work; val done = closed
        mineToo.post {
            try {
            Tap.remove(device); knob?.stop(); knob = null; unheard = 0f; stand = null
            if (capturer != null) clear(); peers.values.toList().forEach(::drop); strays.clear(); videos.value = emptyMap()
            val v = voice; val vs = voiceSource; val f = factory; val d = device; val e = egl; voice = null; voiceSource = null; factory = null; device = null; egl = null
            cleaner.add("sound") { runCatching { v?.dispose() }; vs?.dispose() }; cleaner.add("engine") { f?.dispose() }; cleaner.add("mic") { d?.release() }
            cleaner.add("graphics") { Thread.sleep(1500); e?.release() }; cleaner.finish()   // screens may still be letting go of it
            context.getSystemService(AudioManager::class.java).mode = before; if (!ui.value.on) LinkService.stop(context); log("Call ended")
            } finally { done.countDown(); mineToo.looper.quitSafely() }
        }
    }
}
