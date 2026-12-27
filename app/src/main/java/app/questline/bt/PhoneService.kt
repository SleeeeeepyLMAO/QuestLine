package app.questline.bt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.IBinder
import app.questline.MainActivity
import app.questline.PopActivity
import app.questline.R
import app.questline.proto.CallState
import app.questline.proto.Phase
import kotlinx.coroutines.launch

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
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /** Fresh names, because a channel made while pop-ups were blocked can stay quiet for good. */
    fun channels(c: Context) = manager(c).run {
        listOf("calls", "texts", "apps").forEach(::deleteNotificationChannel)
        createNotificationChannels(listOf(NotificationChannel("link", "Phone connection", NotificationManager.IMPORTANCE_LOW), loud("calls2", "Incoming calls").apply { setSound(null, null) }, loud("texts2", "Texts"), loud("apps2", "Other iPhone notifications")))
    }
    private fun loud(id: String, name: String) = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); setShowBadge(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC }

    fun open(c: Context, chat: String?, tab: String? = null): PendingIntent = PendingIntent.getActivity(c, (chat + tab).hashCode(),
        Intent(c, MainActivity::class.java).apply { chat?.let { putExtra("chat", it) }; tab?.let { putExtra("tab", it) } }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun join(c: Context, url: String): PendingIntent = PendingIntent.getActivity(c, url.hashCode(), Intent(c, MainActivity::class.java).putExtra("facetime", url), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun service(c: Context, s: Class<*>, a: String): PendingIntent = PendingIntent.getService(c, a.hashCode(), Intent(c, s).setAction(a), PendingIntent.FLAG_IMMUTABLE)
    private fun action(c: Context, icon: Int, label: String, go: PendingIntent) = Notification.Action.Builder(Icon.createWithResource(c, icon), label, go).build()

    /** Android hides every pop-up from an app until you allow it. */
    fun allowed(c: Context) = manager(c).areNotificationsEnabled()
    fun canWindow(c: Context) = android.provider.Settings.canDrawOverlays(c)

    /** Why a pop-up might stay hidden, for the connection report. */
    fun state(c: Context): String {
        val m = manager(c)
        if (!m.areNotificationsEnabled()) return "blocked"
        if (m.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return "Do Not Disturb is on"
        return if ((m.getNotificationChannel("texts2")?.importance ?: 4) < NotificationManager.IMPORTANCE_HIGH) "turned down in Quest settings" else "allowed"
    }

    fun joined(c: Context, who: String) = show(c, null, 7, note(c, "texts2", R.drawable.ic_call, who.ifEmpty { "Your guest" } + " joined", "Your headset mic is on").setContentIntent(open(c, null, "Calls")).setTimeoutAfter(8000), "Calls")
    fun test(c: Context) {
        show(c, "test" + System.currentTimeMillis(), 8, note(c, "texts2", R.drawable.ic_bell, "QuestLine test", "Calls, texts and notifications will look like this.").setContentIntent(open(c, null, "Settings")).setTimeoutAfter(20_000), "Settings")
        main.postDelayed({ Phone.log("Test pop-up: ${if (manager(c).activeNotifications.any { it.id == 8 }) "in the Quest's notification tray" else "not accepted by the Quest"}, pop-ups ${state(c)}, ${Buzz.count(c)} vibration motors") }, 1500)
    }

    private fun note(c: Context, channel: String, icon: Int, title: String, text: String) =
        Notification.Builder(c, channel).setSmallIcon(icon).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setShowWhen(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(0xFFF2C14E.toInt()).apply { @Suppress("DEPRECATION") setPriority(Notification.PRIORITY_HIGH) }

    /** Each pop-up is its own group. Otherwise Android folds four of them into one silent bundle. */
    private fun show(c: Context, tag: String?, id: Int, b: Notification.Builder, tab: String, chat: String? = null, buzz: Boolean = true) {
        channels(c)
        val n = b.setGroup("$tag$id").build()
        manager(c).notify(tag, id, n)
        if (buzz) Buzz.once(c)
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString(); val text = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        val meta = app.questline.social.Pop
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            if (Screen.visible || meta.viaMeta(c, title, text, if (id == 2) "Answer" else "Open", if (id == 2) horizon.platform.notifications.enums.ActionIcon.Call else horizon.platform.notifications.enums.ActionIcon.Chat, if (id == 2) "questline://phone/answer" else "questline://phone/${tab}${chat?.let { "?chat=" + android.net.Uri.encode(it) } ?: ""}", "p$tag$id")) return@launch
        if (set.backup) main.post { runCatching { android.widget.Toast.makeText(c, "$title\n${text.take(120)}", android.widget.Toast.LENGTH_LONG).show() } }
        }
        if (set.window && canWindow(c) && !Screen.visible) main.post { runCatching { c.startActivity(PopActivity.intent(c, title, text, tab, chat, id == 2)) }.onFailure { Phone.log("Pop-up window: ${it.message}") } }
    }

    fun call(c: Context, s: CallState) {
        if (s.phase != Phase.Incoming) { manager(c).cancel(2); Buzz.stop(); PopActivity.close(); return }
        if (!set.callPopups || set.quiet) return
        Buzz.ring(c)
        val face = Phone.ui.value.face
        show(c, null, 2, note(c, "calls2", if (face != null) R.drawable.ic_video else R.drawable.ic_call, Texts.nameFor(s.number) ?: face?.name?.ifEmpty { null } ?: s.name.ifEmpty { s.number }.ifEmpty { "Incoming call" }, if (face == null) "Calling your iPhone" else if (face.video) "FaceTime video" else "FaceTime audio")
            .setCategory(Notification.CATEGORY_CALL).setContentIntent(open(c, null, "Calls")).setAutoCancel(false).setOngoing(true).apply { Faces.round(s.number)?.let(::setLargeIcon) }
            .addAction(action(c, R.drawable.ic_call, "Decline", service(c, PhoneService::class.java, "decline"))).addAction(action(c, R.drawable.ic_call, "Answer", if (set.inVr && Phone.canVr()) PendingIntent.getActivity(c, 77, Intent(c, MainActivity::class.java).putExtra("accept", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else service(c, PhoneService::class.java, "answer"))), "Calls", buzz = false)
    }

    fun missed(c: Context, p: Past) {
        if (!set.callPopups || set.quiet) return
        show(c, "missed" + p.number, 4, note(c, "texts2", R.drawable.ic_call, Texts.nameFor(p.number) ?: p.number.ifEmpty { "Unknown number" }, "Missed call").setContentIntent(open(c, null, "Calls")), "Calls")
    }

    fun text(c: Context, chat: Chat, text: String, from: String = chat.address) {
        if (!set.textPopups || set.quiet) return
        val face = app.questline.call.FaceTime.find(text)
        show(c, chat.key, 3, note(c, "texts2", R.drawable.ic_text, chat.title, if (face != null) "Wants to FaceTime" else if (set.hideWords) "New text" else text).setCategory(Notification.CATEGORY_MESSAGE)
            .apply { Faces.round(from)?.let(::setLargeIcon) }.setContentIntent(open(c, chat.key)).addAction(action(c, R.drawable.ic_text, "Reply", open(c, chat.key)))
            .apply { face?.let { addAction(action(c, R.drawable.ic_video, "Join", join(c, it))) } }, "Messages", chat.key)
    }

    fun notice(c: Context, n: Notice) {
        if (!set.appPopups || set.quiet || n.app in set.muted) return
        val title = if (n.title.isEmpty() || n.title == n.appName) n.appName else "${n.appName}: ${n.title}"
        show(c, "n" + n.uid, 5, note(c, "apps2", R.drawable.ic_bell, if (set.hideWords) n.appName else title, if (set.hideWords) "New notification" else n.text).setContentIntent(open(c, null, "Notifications")), "Notifications")
    }

    fun clear(c: Context, chat: String) = manager(c).cancel(chat, 3)
    fun dropNotice(c: Context, uid: Long) = manager(c).cancel("n$uid", 5)
}
