package app.questline.talk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.bt.Ringer

/**
 * Mutes you in the middle of a game: volume up, then down, or the other way around. The volume
 * buttons on the headset are the only ones that still reach other apps while a game has the controllers.
 */
class Knob(private val c: Context, private val act: () -> Unit) {
    private val turn = Turn()
    private val ear = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) {
        val now = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1); val was = i.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1)
        if (Prefs.now.value.knob && turn.moved(was, now, SystemClock.elapsedRealtime())) act() } }
    fun start() { runCatching { c.registerReceiver(ear, IntentFilter("android.media.VOLUME_CHANGED_ACTION")) }.onFailure { Phone.log("Volume buttons: ${it.message}") } }
    fun stop() { runCatching { c.unregisterReceiver(ear) } }
}

/** One quick press down and up, out of nowhere. Somebody looking for the right volume presses more often or slower. */
class Turn {
    private var way = 0; private var at = 0L; private var last = 0; private var lastAt = -10_000L
    fun moved(was: Int, now: Int, time: Long): Boolean {
        val w = now.compareTo(was); if (was < 0 || now < 0 || w == 0) return false
        // One press can be reported several times, once for each kind of sound.
        if (w == last && time - lastAt < 90) return false
        val calm = time - lastAt >= 1500; last = w; lastAt = time
        val yes = way != 0 && w == -way && time - at <= 800
        way = if (!yes && calm) w else 0; at = time; return yes
    }
}
