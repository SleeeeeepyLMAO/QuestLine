package app.questline.talk

import android.media.AudioRecord
import android.media.AudioTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.LockSupport

/**
 * Stands between the call library and the sound hardware. The build puts these calls into the library.
 * [recorded] gets every bit of mic sound just before it's sent. The others let a test bot take part in
 * a call without touching the headset's mic and speakers, which belong to you.
 */
object Tap {
    private val by = ConcurrentHashMap<Any, (Int, Int, ByteBuffer) -> Unit>()
    private val unreal = ConcurrentHashMap<Any, LongArray>()
    /** True once the library really called. Muting falls back to something simpler until then. */
    @Volatile var works = false; private set
    private fun part(m: JavaAudioDeviceModule, name: String): Any? = runCatching { JavaAudioDeviceModule::class.java.getDeclaredField(name).apply { isAccessible = true }.get(m) }.getOrNull()
    fun set(m: JavaAudioDeviceModule, change: (channels: Int, rate: Int, sound: ByteBuffer) -> Unit) { part(m, "audioInput")?.let { by[it] = change } }
    fun remove(m: JavaAudioDeviceModule?) { m?.let { part(it, "audioInput") }?.let(by::remove) }
    /** This one only pretends to have a mic and speakers. */
    fun pretend(m: JavaAudioDeviceModule) { listOf("audioInput", "audioOutput").forEach { n -> part(m, n)?.let { unreal[it] = LongArray(1) } } }
    fun forget(m: JavaAudioDeviceModule?) { m?.let { x -> listOf("audioInput", "audioOutput").forEach { n -> part(x, n)?.let(unreal::remove) } } }

    /** The library works in steps of 10 ms and lets the hardware set the pace, so this keeps the same time. */
    /** The emulator is so slow that sound at full speed starves the rest, so there it runs in slow motion. */
    private val SLOW = app.questline.BuildConfig.BUILD_TYPE == "emulator"
    private val STEP = if (SLOW) 60_000_000L else 10_000_000L
    private fun pace(p: LongArray) { val now = System.nanoTime(); if (p[0] == 0L && SLOW) android.os.Process.setThreadPriority(5); if (p[0] == 0L || now - p[0] > 200_000_000) p[0] = now; p[0] += STEP; val wait = p[0] - now; if (wait > 0) LockSupport.parkNanos(wait) }

    @JvmStatic fun recorded(who: Any, r: AudioRecord, b: ByteBuffer) { works = true; runCatching { by[who]?.invoke(r.channelCount, r.sampleRate, b) } }
    @JvmStatic fun recStart(r: AudioRecord, who: Any) { if (!unreal.containsKey(who)) r.startRecording() }
    @JvmStatic fun recState(r: AudioRecord, who: Any): Int = if (unreal.containsKey(who)) AudioRecord.RECORDSTATE_RECORDING else r.recordingState
    @JvmStatic fun recStop(r: AudioRecord, who: Any) { if (!unreal.containsKey(who)) r.stop() }
    /** Starts the real mic over. Android gives it to whoever asked last, so this can win it back from a game. */
    @Volatile var again = false
    @JvmStatic fun recRead(r: AudioRecord, b: ByteBuffer, size: Int, who: Any): Int { val p = unreal[who] ?: run { if (again) { again = false; runCatching { r.stop(); r.startRecording() } }; return r.read(b, size) }; pace(p); return size }
    @JvmStatic fun trkPlay(t: AudioTrack, who: Any) { if (!unreal.containsKey(who)) t.play() }
    @JvmStatic fun trkState(t: AudioTrack, who: Any): Int = if (unreal.containsKey(who)) AudioTrack.PLAYSTATE_PLAYING else t.playState
    @JvmStatic fun trkStop(t: AudioTrack, who: Any) { if (!unreal.containsKey(who)) t.stop() }
    @JvmStatic fun trkWrite(t: AudioTrack, b: ByteBuffer, size: Int, mode: Int, who: Any): Int { val p = unreal[who] ?: return t.write(b, size, mode); pace(p); return size }
}
