package app.questline.call

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import app.questline.R
import app.questline.bt.Alerts
import app.questline.bt.Phone
import app.questline.talk.Room

/** Keeps the mic, and the screen while it's shared, going when a game takes over. */
class LinkService : Service() {
    private var lock: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // The store version isn't allowed one, and the running call keeps the headset awake there.
        lock = runCatching { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "questline:call").apply { acquire(6 * 60 * 60 * 1000L) } }.getOrNull()
        // Keeps Wi-Fi from napping between packets, which sounds and looks like stutter.
        @Suppress("DEPRECATION") runCatching { wifi = getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "questline:call").apply { setReferenceCounted(false); acquire() } }
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "end") { if (Room.ui.value.on) Room.hangUp() else if (Link.ui.value.local) FaceTime.close() else Link.hangUp(); return START_NOT_STICKY }
        Alerts.channels(this)
        val s = Link.ui.value
        val r = Room.ui.value
        val share = i?.action == "share" || s.sharing || r.sharing
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or if (share) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        val note = Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_call).setOngoing(true).setContentIntent(Alerts.open(this, null, if (r.on) null else "Calls"))
            .setContentTitle(if (r.on) r.title.ifEmpty { "Call" } else if (s.local) "FaceTime" else if (s.stage == Stage.Live) "Headset call" else "Waiting for them to join").setContentText(if (share) "Sharing your view" else "Your mic is on for this call")
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_call), "End", Alerts.service(this, LinkService::class.java, "end")).build()).build()
        runCatching { startForeground(6, note, types); mayCapture = share }.onFailure { Phone.log("Call service: ${it.message}") }
        return START_NOT_STICKY
    }

    override fun onDestroy() { mayCapture = false; runCatching { lock?.release() }; runCatching { wifi?.release() }; super.onDestroy() }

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
