package app.questline.bt

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** A soft two-phrase chime made from scratch, looped until the call is answered or ends. */
object Ringer {
    private const val RATE = 44100
    private var track: AudioTrack? = null

    /** Semitones above A4, with start times in seconds. */
    private val notes = listOf(0.0 to 3, 0.16 to 7, 0.32 to 10, 0.48 to 15, 0.9 to 10, 1.06 to 15, 1.22 to 19)

    fun render(): ShortArray {
        val mix = DoubleArray((RATE * 2.6).toInt())
        for ((at, step) in notes) {
            val f = 440 * Math.pow(2.0, step / 12.0); val from = (at * RATE).toInt()
            for (i in 0 until min(RATE, mix.size - from)) {
                val t = i / RATE.toDouble(); val attack = min(1.0, t / 0.004)
                mix[from + i] += attack * (exp(-4.5 * t) * sin(2 * PI * f * t) + 0.25 * exp(-9 * t) * sin(2 * PI * f * 3.0 * t))
            }
        }
        val top = mix.maxOf { kotlin.math.abs(it) }
        return ShortArray(mix.size) { (mix[it] / top * 0.8 * Short.MAX_VALUE).toInt().toShort() }
    }

    @Synchronized fun start(volume: Int) {
        if (track != null) return
        runCatching {
            val s = render()
            // Media, so it follows the headset's normal volume and can be heard over a game.
            track = build(s).apply { setLoopPoints(0, s.size, -1); setVolume(volume / 10f); play() }
        }.onFailure { Phone.log("Ringtone: ${it.message}") }
    }

    /** The same two notes, lower: you're muted. */
    fun low() = chirp(0.62f)
    /** Two quick notes, for when someone joins. */
    fun chirp(speed: Float = 1f) { kotlin.concurrent.thread(isDaemon = true) { runCatching {
        val s = render().copyOfRange((RATE * 0.32).toInt(), (RATE * 0.88).toInt()).also { a -> for (i in 0 until 2000) a[a.size - 1 - i] = (a[a.size - 1 - i] * i / 2000).toShort() }
        val t = build(s).apply { setVolume(0.6f); playbackRate = (RATE * speed).toInt(); play() }; Thread.sleep((700 / speed).toLong()); t.release()
    } } }

    private fun build(s: ShortArray) = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.size * 2).build().apply { write(s, 0, s.size) }

    @Synchronized fun stop() { track?.let { runCatching { it.stop() }; it.release() }; track = null }
}
