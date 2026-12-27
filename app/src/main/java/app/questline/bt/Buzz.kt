package app.questline.bt

import android.content.Context
import android.os.CombinedVibration
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.view.InputDevice

/** Shakes every motor Android shows this app. Meta decides whether the controllers are among them. */
object Buzz {
    private val on = ArrayList<VibratorManager>()

    private fun motors(c: Context): List<VibratorManager> = (listOfNotNull(c.getSystemService(VibratorManager::class.java)) +
        InputDevice.getDeviceIds().toList().mapNotNull { runCatching { InputDevice.getDevice(it)?.vibratorManager }.getOrNull() })
        .filter { m -> runCatching { m.vibratorIds.any { m.getVibrator(it).hasVibrator() } }.getOrDefault(false) }

    fun count(c: Context) = runCatching { motors(c).sumOf { it.vibratorIds.size } }.getOrDefault(0)

    private fun shake(c: Context, e: VibrationEffect, usage: Int, keep: Boolean) {
        if (!Prefs.now.value.buzz || Prefs.now.value.quiet) return
        runCatching { motors(c).forEach { m -> m.vibrate(CombinedVibration.createParallel(e), VibrationAttributes.Builder().setUsage(usage).build()); if (keep) on += m } }.onFailure { Phone.log("Vibration: ${it.message}") }
    }

    @Synchronized fun once(c: Context) = shake(c, VibrationEffect.createOneShot(220, VibrationEffect.DEFAULT_AMPLITUDE), VibrationAttributes.USAGE_NOTIFICATION, false)
    @Synchronized fun ring(c: Context) { if (on.isEmpty()) shake(c, VibrationEffect.createWaveform(longArrayOf(0, 450, 550), 0), VibrationAttributes.USAGE_RINGTONE, true) }
    @Synchronized fun stop() { on.forEach { runCatching { it.cancel() } }; on.clear() }
}
