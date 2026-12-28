package app.questline.call

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Listens to what the game plays and mixes it in under your voice. */
class GameSound(private val uid: Int, private val log: (String) -> Unit) {
    private var record: AudioRecord? = null
    private var rate = 0
    private var scratch = ShortArray(0)
    private val door = Any()
    @Volatile var projection: MediaProjection? = null
        set(v) { field = v; if (v == null) synchronized(door) { stop() } }

    @SuppressLint("MissingPermission")
    private fun start(p: MediaProjection, sampleRate: Int) {
        stop(); rate = sampleRate
        runCatching {
            val from = AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .excludeUid(uid).build()   // never send the caller their own voice back
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            record = AudioRecord.Builder().setAudioFormat(format).setAudioPlaybackCaptureConfig(from).setBufferSizeInBytes(sampleRate / 5 * 2).build().apply { startRecording() }
            log("Game sound is being shared")
        }.onFailure { log("Game sound: ${it.message}"); projection = null }
    }

    /** Called for every 10 ms of microphone sound, before it's sent. */
    fun mix(sampleRate: Int, channels: Int, mic: ByteBuffer) = synchronized(door) {
        val p = projection ?: return@synchronized
        if (record == null || rate != sampleRate) start(p, sampleRate)
        val r = record ?: return@synchronized
        val s = mic.duplicate().order(ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer(); val frames = s.remaining() / channels
        if (scratch.size < frames) scratch = ShortArray(frames)
        val n = r.read(scratch, 0, frames, AudioRecord.READ_NON_BLOCKING)
        add(s, scratch, maxOf(n, 0), channels)
    }

    private fun stop() { record?.let { runCatching { it.stop() }; it.release() }; record = null }

    companion object {
        fun add(mic: java.nio.ShortBuffer, game: ShortArray, frames: Int, channels: Int) {
            for (i in 0 until frames) for (c in 0 until channels) { val at = i * channels + c; mic.put(at, (mic.get(at) + game[i] * 0.6f).toInt().coerceIn(-32768, 32767).toShort()) }
        }
    }
}
