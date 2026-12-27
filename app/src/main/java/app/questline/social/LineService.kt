package app.questline.social

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import app.questline.MainActivity
import app.questline.R
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.net.Api

/** Keeps the line to the server open while you play, so calls and messages reach you. */
class LineService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        Prefs.load(this); Pop.channels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching { startForeground(9, Notification.Builder(this, "line").setSmallIcon(R.drawable.ic_call).setContentTitle("QuestLine is on").setContentText("Friends can reach you").setContentIntent(open).setOngoing(true).build()) }.onFailure { Phone.log("Staying reachable: ${it.message}") }
        Social.load(this); Social.begin(); Keep.load(this); app.questline.dev.Bots.load(this)
        return START_STICKY
    }

    companion object {
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, LineService::class.java)) }.onFailure { Phone.log("Staying reachable: ${it.message}") } }
        fun stop(c: Context) { c.stopService(Intent(c, LineService::class.java)) }
    }
}

/** Comes back by itself after the headset restarts or the app updates. */
class Wake : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Prefs.load(c); app.questline.net.Server.load(c); Api.load(); if (Api.session.value != null) LineService.start(c) } }
