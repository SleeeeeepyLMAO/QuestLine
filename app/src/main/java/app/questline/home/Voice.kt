package app.questline.home

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import app.questline.bt.Phone
import app.questline.net.Draft
import app.questline.net.Files
import java.io.File

/** Records a voice message. */
class Voice(private val c: Context) {
    private var r: MediaRecorder? = null; private var f: File? = null; private var from = 0L
    val seconds get() = if (from == 0L) 0 else ((System.currentTimeMillis() - from) / 1000).toInt()
    /** How loud you are right now, 0 to 1. */
    fun loud() = runCatching { (r?.maxAmplitude ?: 0) / 14_000f }.getOrDefault(0f).coerceIn(0f, 1f)

    fun start(): Boolean = runCatching {
        val to = Files.work("voice-${System.currentTimeMillis()}.m4a"); f = to
        r = MediaRecorder(c).apply { setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION); setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); setAudioEncoder(MediaRecorder.AudioEncoder.AAC); setAudioChannels(1); setAudioSamplingRate(44_100); setAudioEncodingBitRate(64_000); setOutputFile(to); prepare(); start() }
        from = System.currentTimeMillis(); true }.getOrElse { Phone.log("Recording: ${it.message}"); drop(); false }

    fun done(): Draft? { val s = seconds; val ok = runCatching { r?.stop() }.isSuccess; runCatching { r?.release() }; r = null; from = 0
        val to = f; f = null; return if (ok && to != null && to.length() > 0) Draft("voice", Uri.fromFile(to), seconds = s.coerceAtLeast(1), show = to) else { to?.delete(); null } }
    fun drop() { runCatching { r?.stop() }; runCatching { r?.release() }; r = null; from = 0; f?.delete(); f = null }
}
