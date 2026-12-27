package app.questline.call

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import app.questline.BuildConfig
import app.questline.bt.Alerts
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.bt.Ringer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.security.SecureRandom

enum class Stage { Off, Opening, Waiting, Joining, Live }

data class LinkState(
    val stage: Stage = Stage.Off,
    val url: String = "",
    val invited: String = "",
    val since: Long? = null,
    val muted: Boolean = false,
    val theyMuted: Boolean = false,
    val sharing: Boolean = false,
    val gameSound: Boolean = true,
    /** Android gave the mic to the game. */
    val micTaken: Boolean = false,
    val problem: String? = null,
    /** Feeding FaceTime's page inside this app, rather than a call of our own. */
    val local: Boolean = false,
)

/**
 * A call over the internet that uses the headset's own mic and speakers. The other person opens a
 * link, there's nothing for them to install. One person at a time.
 */
@SuppressLint("StaticFieldLeak")
object Link {
    val ui = MutableStateFlow(LinkState())
    const val PAGE = "https://sleeeeeepylmao.github.io/QuestLine/join/"
    private const val BROKER = "wss://0.peerjs.com"
    /** Only the emulator build can point somewhere else, for testing. */
    var testBroker: String? = null

    private val work by lazy { Handler(HandlerThread("link").apply { start() }.looper) }
    private lateinit var context: Context
    private lateinit var egl: EglBase
    private var factory: PeerConnectionFactory? = null
    private var device: JavaAudioDeviceModule? = null
    private var broker: Courier? = null
    private var card: Card? = null
    private var peer: PeerConnection? = null
    private var guest = ""
    private var line = ""
    private var channel: DataChannel? = null
    private var voice: AudioTrack? = null
    private var voiceSource: AudioSource? = null
    private var screenSender: RtpSender? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var screen: VideoTrack? = null
    private var screenSource: VideoSource? = null
    private var helper: SurfaceTextureHelper? = null
    private var pacer: Pace? = null
    private var sound: GameSound? = null
    private val early = ArrayList<IceCandidate>()
    private var ready = false
    private var code = ""
    private var retries = 0
    @Volatile private var talk = 0f
    @Volatile private var pageMuted = false
    @Volatile private var session = 0
    private var modeBefore = AudioManager.MODE_NORMAL

    private fun log(s: String) = Phone.log(s)

    /** Opens a call and hands back its link. The link works until you end the call. */
    fun open(c: Context, invited: String): String {
        if (ui.value.stage != Stage.Off) return ui.value.url
        context = c.applicationContext
        val r = SecureRandom(); code = String(CharArray(14) { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] })
        val url = "$PAGE#$code"
        session++; ui.value = LinkState(Stage.Opening, url, invited, gameSound = ui.value.gameSound)
        LinkService.start(context)
        work.post { runCatching { prepare(); introduce() }.onFailure { fail("The call couldn't start: ${it.message}") } }
        return url
    }

    /** Gets the view and the game's sound ready for a page inside this app. */
    fun openLocal(c: Context) {
        context = c.applicationContext
        work.post { runCatching {
            if (ui.value.stage != Stage.Off) end(null)
            pageMuted = false; talk = 0f; session++; ui.value = LinkState(Stage.Waiting, local = true, gameSound = ui.value.gameSound)
            LinkService.start(context); prepare(); val src = factory!!.createVideoSource(false); screenSource = src; screen = factory!!.createVideoTrack("screen", src)
            card = Card(work, src.capturerObserver, Prefs.now.value.name.trim().firstOrNull()?.uppercase() ?: "Q") { if (pageMuted) 0f else talk }.also { it.start() }
        }.onFailure { fail("FaceTime couldn't start: ${it.message}") } }
    }

    fun fromPage(type: String, data: JSONObject, reply: (String) -> Unit) {
        work.post {
            if (!ui.value.local || factory == null) { log("FaceTime asked before the view was ready"); return@post }
            if (type == "MUTED") { pageMuted = data.optBoolean("muted"); return@post }
            if (type == "STATS") { if (ui.value.sharing) log("Sharing: ${pacer?.rate() ?: 0} frames a second from the headset, " + data.optString("text")); return@post }
            if (type == "OFFER") broker = object : Courier { override fun send(type: String, to: String, line: String, data: JSONObject) = reply(JSONObject().put("type", type).put("payload", data).toString()); override fun close() = Unit }
            runCatching { hear(type, "page", data) }.onFailure { log("FaceTime: ${it.message}") }
        }
    }

    private fun prepare() {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        egl = EglBase.create()
        val am = context.getSystemService(AudioManager::class.java)
        sound = GameSound(context.applicationInfo.uid, ::log)
        device = JavaAudioDeviceModule.builder(context)
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            // Media, so it follows the headset's normal volume and mixes with the game.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .createAudioDeviceModule()
        app.questline.talk.Tap.set(device!!) { channels, rate, buffer ->
                // In FaceTime the page uses the mic itself, so only the game goes this way.
                if (ui.value.local && !ui.value.sharing) talk = Card.loudness(buffer.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer())
                if (ui.value.local) { val z = buffer.duplicate(); z.clear(); while (z.hasRemaining()) z.put(0) }
                if (ui.value.sharing && ui.value.gameSound && !ui.value.muted) sound?.mix(rate, channels, buffer)
        }
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(device)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)).setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        val f = factory!!
        voiceSource = f.createAudioSource(MediaConstraints()); voice = f.createAudioTrack("voice", voiceSource)
        // Owning the "in a call" mode is what lets Android keep the mic with us while a game is open.
        modeBefore = am.mode; am.mode = AudioManager.MODE_IN_COMMUNICATION
    }

    private fun introduce() {
        broker = null; broker = Broker(testBroker ?: BROKER, "questline-$code",
            onOpen = { work.post { retries = 0; if (ui.value.stage == Stage.Opening) { ui.update { it.copy(stage = Stage.Waiting, problem = null) }; log("Headset call is ready, waiting for them") } } },
            onMessage = { t, from, d -> work.post { runCatching { hear(t, from, d) }.onFailure { log("Headset call: ${it.message}") } } },
            onDown = { why, _ -> work.post { down(why) } }).also { it.open() }
    }

    private fun down(why: String) {
        broker = null
        if (ui.value.stage == Stage.Off || ui.value.stage == Stage.Live) return   // once live, the call no longer needs it
        log("Headset call lost its helper: $why")
        if (++retries > 6) { fail("Couldn't reach the internet for this call. Check the headset's Wi-Fi."); return }
        work.postDelayed({ if (ui.value.stage != Stage.Off && broker == null) introduce() }, 1500L * retries)
    }

    private fun hear(type: String, from: String, d: JSONObject) {
        when (type) {
            "OFFER" -> {
                if (ui.value.stage == Stage.Live && from != guest) { broker?.send("LEAVE", from, d.optString("connectionId")); return }
                line = d.optString("connectionId"); join(from, d.getJSONObject("sdp").getString("sdp"))
            }
            "CANDIDATE" -> if (from == guest) {
                val x = d.getJSONObject("candidate"); val c = IceCandidate(x.optString("sdpMid"), x.optInt("sdpMLineIndex"), x.optString("candidate"))
                if (ready) peer?.addIceCandidate(c) else early += c
            }
            "LEAVE" -> if (from == guest && ui.value.stage != Stage.Live) dropGuest()
        }
    }

    private fun servers() = listOf(
        PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478")).createIceServer(),
        PeerConnection.IceServer.builder(listOf("turn:eu-0.turn.peerjs.com:3478", "turn:us-0.turn.peerjs.com:3478")).setUsername("peerjs").setPassword("peerjsp").createIceServer(),
    )

    private fun join(from: String, sdp: String) {
        dropPeer(); guest = from; ready = false; early.clear()
        ui.update { it.copy(stage = Stage.Joining) }; log("Someone opened the link")
        val p = factory!!.createPeerConnection(PeerConnection.RTCConfiguration(if (ui.value.local) emptyList() else servers()).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY; if (ui.value.local) enableCpuOveruseDetection = false }, Watch(from)) ?: throw IllegalStateException("no connection")
        peer = p
        p.setRemoteDescription(Done("their side") {
            if (peer !== p) return@Done
            // The offer already has a place for voice and one for the screen, so sharing can start later without a new handshake.
            p.transceivers.forEach { t ->
                if (t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV; t.sender.setTrack(voice, false) }
                else { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_ONLY; screenSender = t.sender; screen?.let { v -> t.sender.setTrack(v, false) } }
            }
            ready = true; early.forEach { p.addIceCandidate(it) }; early.clear()
            p.createAnswer(object : Done("our side", {}) {
                override fun onCreateSuccess(s: SessionDescription) { work.post { if (peer === p) p.setLocalDescription(Done("our side") { tune(); broker?.send("ANSWER", from, line, JSONObject().put("sdp", JSONObject().put("type", "answer").put("sdp", s.description))) }, s) } }
            }, MediaConstraints())
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    /** Games move fast, so keep motion smooth and let sharpness give way first. */
    private fun tune() = runCatching {
        val s = screenSender ?: return@runCatching
        val p = s.parameters; p.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
        p.encodings.forEach { it.maxBitrateBps = if (ui.value.local) 10_000_000 else 5_000_000; it.maxFramerate = 45 }; s.parameters = p
        // The page is on this same headset, so there's no network to feel out first.
        if (ui.value.local) peer?.setBitrate(3_000_000, 8_000_000, 10_000_000)
    }

    private class Watch(private val from: String) : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) { work.post { broker?.send("CANDIDATE", from, line, JSONObject().put("candidate", JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex))) } }
        override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { work.post { if (from == guest) when (s) {
            PeerConnection.PeerConnectionState.CONNECTED -> live()
            PeerConnection.PeerConnectionState.FAILED -> { log("Headset call: the connection failed"); if (ui.value.local) Unit else if (ui.value.stage == Stage.Live) { if (ui.value.sharing) { clearShare(); ui.update { it.copy(sharing = false) } }; dropGuest(); ui.update { it.copy(since = null, problem = "The connection dropped. They can open the same link again.") } } else { dropGuest(); ui.update { it.copy(problem = "They opened the link, but the two of you couldn't connect. Ask them to try on Wi-Fi.") } } }
            else -> Unit
        } } }
        override fun onDataChannel(c: DataChannel) { work.post { channel = c; c.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(n: Long) = Unit
            override fun onStateChange() { work.post { if (c.state() == DataChannel.State.OPEN) tell() } }
            override fun onMessage(b: DataChannel.Buffer) { val x = ByteArray(b.data.remaining()); b.data.get(x); work.post { runCatching { val m = JSONObject(String(x)); if (m.optBoolean("bye")) end(null) else ui.update { it.copy(theyMuted = m.optBoolean("muted")) } } } }
        }); if (c.state() == DataChannel.State.OPEN) tell() } }
        override fun onSignalingChange(s: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(b: Boolean) = Unit
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) = Unit
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) = Unit
        override fun onAddStream(s: MediaStream?) = Unit
        override fun onRemoveStream(s: MediaStream?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private open class Done(private val what: String, private val ok: () -> Unit) : SdpObserver {
        override fun onCreateSuccess(s: SessionDescription) = Unit
        override fun onSetSuccess() { work.post { runCatching(ok).onFailure { log("Headset call, $what: ${it.message}") } } }
        override fun onCreateFailure(e: String?) = log("Headset call, $what: $e")
        override fun onSetFailure(e: String?) = log("Headset call, $what: $e")
    }

    private fun live() {
        if (ui.value.stage == Stage.Live) return
        ui.update { it.copy(stage = Stage.Live, since = System.currentTimeMillis(), problem = null) }
        log(if (ui.value.local) "FaceTime has the headset's view" else "Headset call is live"); LinkService.refresh(context)
        if (!ui.value.local) { Ringer.chirp(); Alerts.joined(context, ui.value.invited) }
        work.post(object : Runnable { override fun run() { if (ui.value.stage != Stage.Live) return; checkMic(); work.postDelayed(this, 2000) } })
    }

    private fun checkMic() {
        val mine = context.getSystemService(AudioManager::class.java).activeRecordingConfigurations.filter { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION }
        val taken = mine.isNotEmpty() && mine.all { it.isClientSilenced }
        if (taken != ui.value.micTaken) { log(if (taken) "Another app has the mic" else "The mic is back"); ui.update { it.copy(micTaken = taken) } }
    }

    private fun tell() { val c = channel ?: return; val s = ui.value; if (c.state() == DataChannel.State.OPEN) c.send(DataChannel.Buffer(ByteBuffer.wrap(JSONObject().put("muted", s.muted).put("sharing", s.sharing).toString().toByteArray()), false)) }

    fun mute() { work.post { val m = !ui.value.muted; voice?.setEnabled(!m); ui.update { it.copy(muted = m) }; tell() } }
    fun say(problem: String) = ui.update { it.copy(problem = problem) }
    fun invited(name: String) = ui.update { it.copy(invited = name) }
    fun setGameSound(on: Boolean) = ui.update { it.copy(gameSound = on) }

    /** [consent] is what Android hands back after you agree to share the screen. */
    fun share(consent: Intent) {
        LinkService.share(context); begin(consent, 0)
    }

    private fun begin(consent: Intent, tries: Int) {
        if (!LinkService.mayCapture && tries < 25) { work.postDelayed({ begin(consent, tries + 1) }, 150); return }
        work.post { runCatching {
            val f = factory ?: return@runCatching
            val cap = ScreenCapturerAndroid(consent, object : MediaProjection.Callback() { override fun onStop() { stopSharing() } })
            card?.stop(); val src = screenSource ?: f.createVideoSource(false); val h = SurfaceTextureHelper.create("screen", egl.eglBaseContext)
            val sharp = Prefs.now.value.sharp; val pace = Pace(src.capturerObserver); pacer = pace
            cap.initialize(h, context, pace); if (sharp) cap.startCapture(1280, 720, 30) else cap.startCapture(960, 540, 30)
            capturer = cap; screenSource = src; helper = h; if (screen == null) screen = f.createVideoTrack("screen", src).also { screenSender?.setTrack(it, false) }
            tune(); sound?.projection = cap.mediaProjection
            ui.update { it.copy(sharing = true) }; tell(); log("Sharing the headset's view")
        }.onFailure { log("Screen sharing: ${it.message}"); ui.update { u -> u.copy(problem = "Screen sharing didn't start: ${it.message}") }; clearShare() } }
    }

    fun stopSharing() { work.post { if (capturer == null) return@post; clearShare(); ui.update { it.copy(sharing = false) }; tell(); log("Stopped sharing") } }

    private fun clearShare() {
        sound?.projection = null
        val c = capturer; capturer = null
        runCatching { c?.stopCapture() }; runCatching { c?.dispose() }; runCatching { helper?.dispose() }; helper = null
        if (ui.value.local) card?.start() else dropScreen()   // FaceTime needs a picture at all times
        if (::context.isInitialized && ui.value.stage != Stage.Off) LinkService.refresh(context)
    }

    private fun dropScreen() { runCatching { screenSender?.setTrack(null, false) }; runCatching { screen?.dispose() }; screen = null; runCatching { screenSource?.dispose() }; screenSource = null }
    private fun dropPeer() { runCatching { channel?.dispose() }; channel = null; screenSender = null; runCatching { peer?.dispose() }; peer = null }
    private fun dropGuest() { dropPeer(); guest = ""; if (broker == null) introduce(); ui.update { it.copy(stage = Stage.Waiting) } }

    fun hangUp() { work.post { runCatching { channel?.send(DataChannel.Buffer(ByteBuffer.wrap("{\"bye\":true}".toByteArray()), false)) }; if (guest.isNotEmpty()) broker?.send("LEAVE", guest, line); val mine = session; work.postDelayed({ if (mine == session) end(null) }, 250) } }

    private fun fail(why: String) { log(why); end(why) }

    private fun end(why: String?) {
        if (ui.value.stage == Stage.Off) return
        val sharedSound = ui.value.gameSound
        clearShare(); card?.stop(); card = null; dropScreen(); dropPeer(); guest = ""
        broker?.close(); broker = null
        runCatching { voice?.dispose() }; voice = null; runCatching { voiceSource?.dispose() }; voiceSource = null
        runCatching { factory?.dispose() }; factory = null; app.questline.talk.Tap.remove(device); runCatching { device?.release() }; device = null; runCatching { egl.release() }
        context.getSystemService(AudioManager::class.java).mode = modeBefore
        ui.value = LinkState(problem = why, gameSound = sharedSound); log("Call ended"); LinkService.stop(context)
    }
}
