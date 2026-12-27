package app.questline.bt

import android.media.AudioManager

/**
 * Tells the audio chip to join the Bluetooth voice channel to the headset's speakers and mic.
 * These are Qualcomm's own switches (libhfp_pal), sent through the normal Android audio call.
 */
class CallAudio(private val audio: AudioManager) {
    @Volatile var on = false; private set
    var step = 2; private set
    var muted = false; private set

    fun start() {
        // One at a time: the chip reads "enable" before "rate" when both arrive together.
        audio.setParameters("hfp_set_sampling_rate=8000")
        audio.setParameters("hfp_enable=true")
        on = true
        apply()
    }

    fun stop() { audio.setParameters("hfp_enable=false"); on = false; muted = false }

    fun volume(delta: Int) { step = (step + delta).coerceIn(0, LEVELS.lastIndex); apply() }

    fun mute(value: Boolean) { muted = value; audio.setParameters("hfp_mic_volume=" + if (value) "0" else "15") }

    private fun apply() { if (on) audio.setParameters("hfp_volume=" + LEVELS[step]) }

    companion object { val LEVELS = listOf("0", "0.5", "1.0", "2.0", "4.0", "8.0", "15.0") }
}
