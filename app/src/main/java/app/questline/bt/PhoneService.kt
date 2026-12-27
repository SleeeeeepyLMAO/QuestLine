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

/** Keeps the phone connected while a game is open. */
class PhoneService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "answer" -> Phone.answer()
            "decline" -> Phone.hangUp()
        }
        Alerts.channels(this)
        startForeground(1, Notification.Builder(this, "link").setSmallIcon(R.drawable.ic_call).setContentTitle("iPhone connected")
            .setContentIntent(Alerts.open(this, null)).setOngoing(true).build())
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) = Unit

    companion object {
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, PhoneService::class.java)) }.onFailure { Phone.log("Background service: ${it.message}") } }
        fun stop(c: Context) { c.stopService(Intent(c, PhoneService::class.java)); c.getSystemService(NotificationManager::class.java).cancel(2) }
    }
}

/** The pop-ups you see inside a game. */
object Alerts {
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)
    private val set get() = Prefs.now.value

    fun channels(c: Context) = manager(c).createNotificationChannels(listOf(
        NotificationChannel("link", "Phone connection", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel("calls", "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        NotificationChannel("texts", "Texts", NotificationManager.IMPORTANCE_HIGH),
        NotificationChannel("apps", "Other iPhone notifications", NotificationManager.IMPORTANCE_HIGH),
    ))

    fun open(c: Context, chat: String?, tab: String? = null): PendingIntent = PendingIntent.getActivity(c, (chat + tab).hashCode(),
        Intent(c, MainActivity::class.java).apply { chat?.let { putExtra("chat", it) }; tab?.let { putExtra("tab", it) } }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun join(c: Context, url: String): PendingIntent = PendingIntent.getActivity(c, url.hashCode(), Intent(c, MainActivity::class.java).putExtra("facetime", url), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun service(c: Context, s: Class<*>, a: String): PendingIntent = PendingIntent.getService(c, a.hashCode(), Intent(c, s).setAction(a), PendingIntent.FLAG_IMMUTABLE)
    private fun action(c: Context, a: String, label: String) = Notification.Action.Builder(null, label, service(c, PhoneService::class.java, a)).build()

    /** Android hides every pop-up from an app until you allow it. */
    fun allowed(c: Context) = manager(c).areNotificationsEnabled()

    fun joined(c: Context, who: String) { channels(c); manager(c).notify(7, note(c, "texts", R.drawable.ic_call, who.ifEmpty { "Your guest" } + " joined", "Your headset mic is on").setContentIntent(open(c, null, "Calls")).setTimeoutAfter(8000).build()) }
    fun test(c: Context) { channels(c); manager(c).notify(8, note(c, "texts", R.drawable.ic_bell, "Pop-ups work", "Calls, texts and notifications will look like this.").setContentIntent(open(c, null, "Settings")).build()) }

    private fun note(c: Context, channel: String, icon: Int, title: String, text: String) =
        Notification.Builder(c, channel).setSmallIcon(icon).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setShowWhen(true).setVisibility(Notification.VISIBILITY_PUBLIC)

    fun call(c: Context, s: CallState) {
        channels(c)
        if (s.phase != Phase.Incoming) { manager(c).cancel(2); return }
        if (!set.callPopups || set.quiet) return
        val face = Phone.ui.value.face
        manager(c).notify(2, note(c, "calls", if (face != null) R.drawable.ic_video else R.drawable.ic_call, Texts.nameFor(s.number) ?: face?.name?.ifEmpty { null } ?: s.name.ifEmpty { s.number }.ifEmpty { "Incoming call" }, if (face == null) "Calling your iPhone" else if (face.video) "FaceTime video" else "FaceTime audio")
            .setCategory(Notification.CATEGORY_CALL).setContentIntent(open(c, null, "Calls")).setAutoCancel(false)
            .addAction(action(c, "decline", "Decline")).addAction(action(c, "answer", "Answer")).setOnlyAlertOnce(true).build())
    }

    fun missed(c: Context, p: Past) {
        if (!set.callPopups || set.quiet) return
        channels(c)
        manager(c).notify("missed" + p.number, 4, note(c, "texts", R.drawable.ic_call, Texts.nameFor(p.number) ?: p.number.ifEmpty { "Unknown number" }, "Missed call").setContentIntent(open(c, null, "Calls")).build())
    }

    fun text(c: Context, chat: Chat, text: String) {
        if (!set.textPopups || set.quiet) return
        channels(c)
        val face = app.questline.call.FaceTime.find(text)
        manager(c).notify(chat.key, 3, note(c, "texts", R.drawable.ic_text, chat.title, if (face != null) "Wants to FaceTime" else if (set.hideWords) "New text" else text).setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open(c, chat.key)).addAction(Notification.Action.Builder(null, "Reply", open(c, chat.key)).build())
            .apply { face?.let { addAction(Notification.Action.Builder(null, "Join", join(c, it)).build()) } }.build())
    }

    fun notice(c: Context, n: Notice) {
        if (!set.appPopups || set.quiet || n.app in set.muted) return
        channels(c)
        val title = if (n.title.isEmpty() || n.title == n.appName) n.appName else "${n.appName}: ${n.title}"
        manager(c).notify("n" + n.uid, 5, note(c, "apps", R.drawable.ic_bell, if (set.hideWords) n.appName else title, if (set.hideWords) "New notification" else n.text).setContentIntent(open(c, null, "Notifications")).build())
    }

    fun clear(c: Context, chat: String) = manager(c).cancel(chat, 3)
    fun dropNotice(c: Context, uid: Long) = manager(c).cancel("n$uid", 5)
}
