package app.questline.call

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import app.questline.R
import app.questline.bt.Alerts
import app.questline.bt.Phone

/** Keeps the mic, and the screen while it's shared, going when a game takes over. */
class LinkService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "questline:call").apply { acquire(6 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "end") { if (Link.ui.value.local) FaceTime.close() else Link.hangUp(); return START_NOT_STICKY }
        Alerts.channels(this)
        val s = Link.ui.value
        val share = i?.action == "share" || s.sharing
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or if (share) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        val note = Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_call).setOngoing(true).setContentIntent(Alerts.open(this, null, "Calls"))
            .setContentTitle(if (s.local) "FaceTime" else if (s.stage == Stage.Live) "Headset call" else "Waiting for them to join").setContentText(if (share) "Sharing your view" else "Your mic is on for this call")
            .addAction(Notification.Action.Builder(null, "End", Alerts.service(this, LinkService::class.java, "end")).build()).build()
        runCatching { startForeground(6, note, types); mayCapture = share }.onFailure { Phone.log("Call service: ${it.message}") }
        return START_NOT_STICKY
    }

    override fun onDestroy() { mayCapture = false; runCatching { lock?.release() }; super.onDestroy() }

    companion object {
        /** Android only allows capturing once this service says so. */
        @Volatile var mayCapture = false
        private fun go(c: Context, a: String?) { runCatching { c.startForegroundService(Intent(c, LinkService::class.java).setAction(a)) }.onFailure { Phone.log("Call service: ${it.message}") } }
        fun start(c: Context) = go(c, null)
        fun refresh(c: Context) = go(c, null)
        fun share(c: Context) = go(c, "share")
        fun stop(c: Context) { c.stopService(Intent(c, LinkService::class.java)) }
    }
}
