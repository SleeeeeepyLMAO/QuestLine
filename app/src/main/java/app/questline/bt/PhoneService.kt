package app.questline.bt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import app.questline.MainActivity
import app.questline.R
import app.questline.proto.CallState
import app.questline.proto.Phase

/** Keeps the phone connected while a game is open, and shows the ringing notification. */
class PhoneService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "answer" -> Phone.answer()
            "decline" -> Phone.hangUp()
        }
        channels(this)
        startForeground(1, Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_call).setContentTitle("iPhone connected")
            .setContentIntent(open(this)).setOngoing(true).build())
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) = Unit

    companion object {
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, PhoneService::class.java)) }.onFailure { Phone.log("Background service: ${it.message}") } }
        fun stop(c: Context) { c.stopService(Intent(c, PhoneService::class.java)); c.getSystemService(NotificationManager::class.java).cancel(2) }

        private fun channels(c: Context) = c.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel("link", "Phone connection", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel("calls", "Incoming calls", NotificationManager.IMPORTANCE_HIGH),
        ))
        private fun open(c: Context) = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        private fun action(c: Context, a: String, label: String) = Notification.Action.Builder(null, label,
            PendingIntent.getService(c, a.hashCode(), Intent(c, PhoneService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)).build()

        fun show(c: Context, s: CallState) {
            val m = c.getSystemService(NotificationManager::class.java)
            channels(c)
            if (s.phase != Phase.Incoming) { m.cancel(2); return }
            m.notify(2, Notification.Builder(c, "calls").setSmallIcon(R.drawable.ic_call).setCategory(Notification.CATEGORY_CALL)
                .setContentTitle(s.name.ifEmpty { s.number }.ifEmpty { "Incoming call" }).setContentText("Calling your iPhone")
                .setContentIntent(open(c)).addAction(action(c, "decline", "Decline")).addAction(action(c, "answer", "Answer"))
                .setOnlyAlertOnce(true).build())
        }
    }
}
