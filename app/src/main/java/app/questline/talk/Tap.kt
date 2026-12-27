package app.questline.talk

import android.media.AudioRecord
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/** Gets every bit of mic sound just before it's sent. The build puts the call to [recorded] into the call library. */
object Tap {
    private val by = ConcurrentHashMap<Any, (Int, Int, ByteBuffer) -> Unit>()
    /** True once the library really called. Muting falls back to something simpler until then. */
    @Volatile var works = false; private set
    private fun input(m: JavaAudioDeviceModule): Any? = runCatching { JavaAudioDeviceModule::class.java.getDeclaredField("audioInput").apply { isAccessible = true }.get(m) }.getOrNull()
    fun set(m: JavaAudioDeviceModule, change: (channels: Int, rate: Int, sound: ByteBuffer) -> Unit) { input(m)?.let { by[it] = change } }
    fun remove(m: JavaAudioDeviceModule?) { m?.let(::input)?.let(by::remove) }
    @JvmStatic fun recorded(who: Any, r: AudioRecord, b: ByteBuffer) { works = true; runCatching { by[who]?.invoke(r.channelCount, r.sampleRate, b) } }
}
