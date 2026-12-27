package app.questline.dev

import android.content.Context
import android.graphics.*
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import app.questline.R
import app.questline.bt.Phone
import app.questline.talk.Tap
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

/** What the bots use to talk and to show something. Its microphone is replaced by the parrot. */
object Studio {
    val work by lazy { Handler(HandlerThread("bots").apply { start() }.looper) }
    /** Nothing a bot does may ever take the app down. */
    fun run(what: () -> Unit) { work.post { runCatching(what).onFailure { Phone.log("Bot: ${it.message}") } } }
    val parrot = Parrot()
    var egl: EglBase? = null; private set
    var factory: PeerConnectionFactory? = null; private set
    var voice: AudioTrack? = null; private set
    var picture: VideoTrack? = null; private set
    private var device: JavaAudioDeviceModule? = null
    private var source: AudioSource? = null
    private var video: VideoSource? = null
    private var helper: SurfaceTextureHelper? = null
    private var surface: Surface? = null
    private var hello = ShortArray(0)
    /** The headset let the bot open its own sound channel next to yours. */
    @Volatile var talks = false; private set

    fun open(c: Context) {
        if (factory != null) return; talks = false
        val app = c.applicationContext; PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        val e = EglBase.create(); egl = e
        device = JavaAudioDeviceModule.builder(app).setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION).setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .createAudioDeviceModule()
        Tap.set(device!!) { channels, rate, b -> talks = true
            val s = b.duplicate().order(ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer(); val frames = s.remaining() / channels; val mine = ShortArray((frames.toLong() * 48_000 / rate).toInt()); parrot.speak(mine); val out = resample(mine, 48_000, rate, frames)
            for (i in 0 until frames) repeat(channels) { k -> s.put(i * channels + k, out[i]) } }
        device!!.setSpeakerMute(true)
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(device).setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true)).setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext)).createPeerConnectionFactory()
        source = factory!!.createAudioSource(MediaConstraints().apply { listOf("googEchoCancellation", "googAutoGainControl", "googNoiseSuppression", "googHighpassFilter").forEach { mandatory.add(MediaConstraints.KeyValuePair(it, "false")) } }); voice = factory!!.createAudioTrack("bot", source)
        if (hello.isEmpty()) hello = runCatching { app.resources.openRawResource(R.raw.bot_hello).use { it.readBytes() }.let { w -> val b = ByteBuffer.wrap(w, 44, w.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); resample(ShortArray(b.remaining()).also { b.get(it) }, 16_000, 48_000) } }.getOrElse { Phone.log("Bot voice: ${it.message}"); ShortArray(0) }
    }
    fun greet() { parrot.say(ShortArray(24_000) + hello) }

    /** A moving test picture. The clock and the counter show delay and dropped pictures at a glance. */
    fun show(name: String): VideoTrack? {
        picture?.let { return it }; val f = factory ?: return null; val e = egl ?: return null
        val src = f.createVideoSource(true); video = src; val h = SurfaceTextureHelper.create("bot-screen", e.eglBaseContext) ?: return null; helper = h; h.setTextureSize(1280, 720)
        src.capturerObserver.onCapturerStarted(true); h.startListening { src.capturerObserver.onFrameCaptured(it) }; val s = Surface(h.surfaceTexture); surface = s
        val p = Paint(Paint.ANTI_ALIAS_FLAG); var n = 0; val began = System.currentTimeMillis(); val bars = intArrayOf(0xFF6F96FF.toInt(), 0xFF63E6B1.toInt(), 0xFF5CD9F5.toInt(), 0xFFB59AFF.toInt(), 0xFFFF7F9C.toInt(), 0xFFFF92DA.toInt(), 0xFFCBEB66.toInt(), 0xFFF3F5FB.toInt())
        val draw = object : Runnable { override fun run() {
            if (surface !== s) return; work.postDelayed(this, 33)
            val k = runCatching { s.lockHardwareCanvas() }.getOrNull() ?: return; val t = (System.currentTimeMillis() - began) / 1000f; n++
            k.drawColor(0xFF0B0F1C.toInt()); for (i in 0..7) { p.color = bars[i]; k.drawRect(i * 160f, 0f, i * 160f + 160f, 90f, p); p.color = Color.rgb(i * 36, i * 36, i * 36); k.drawRect(i * 160f, 90f, i * 160f + 160f, 130f, p) }
            p.color = 0xFF232C48.toInt(); p.strokeWidth = 2f; for (i in 0..15) k.drawLine(i * 86f - (t * 60) % 86, 130f, i * 86f - (t * 60) % 86, 720f, p)
            p.color = 0xFF63E6B1.toInt(); k.drawCircle(640f + 520f * sin(t * 1.6f), 520f + 120f * sin(t * 3.1f), 54f, p)
            p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 84f; k.drawText(name, 640f, 270f, p); p.textSize = 62f; k.drawText("%02d:%05.2f".format((t / 60).toInt(), t % 60), 640f, 360f, p); p.textSize = 34f; p.color = 0xFFABB5CF.toInt(); k.drawText("Picture $n. If the ball moves smoothly, sharing works.", 640f, 420f, p)
            runCatching { s.unlockCanvasAndPost(k) } } }
        work.post(draw); picture = f.createVideoTrack("bot-screen", src); return picture
    }
    fun hide() { val s = surface; surface = null; val h = helper; helper = null; runCatching { h?.stopListening() }; runCatching { picture?.dispose() }; picture = null; runCatching { video?.dispose() }; video = null; runCatching { s?.release() }; runCatching { h?.dispose() } }
    fun close() { hide(); runCatching { voice?.dispose() }; voice = null; runCatching { source?.dispose() }; source = null; runCatching { factory?.dispose() }; factory = null; Tap.remove(device); runCatching { device?.release() }; device = null; val e = egl; egl = null; work.postDelayed({ runCatching { e?.release() } }, 1500) }
}
