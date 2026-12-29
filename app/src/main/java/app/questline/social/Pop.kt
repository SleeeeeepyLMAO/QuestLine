package app.questline.social

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import app.questline.MainActivity
import app.questline.R
import app.questline.bt.Buzz
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.bt.Screen
import app.questline.net.Server
import app.questline.ui.Hues
import horizon.core.android.driver.coroutines.HorizonServiceConnection
import horizon.platform.notifications.Notifications
import horizon.platform.notifications.configs.DeviceNotificationConfig
import horizon.platform.notifications.enums.ActionDisplayType
import horizon.platform.notifications.enums.ActionIcon
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pop-ups. Meta's own notification service is the one that shows over a game. Android's normal
 * notification is what's left when that isn't available, and Quest often files it away silently.
 */
object Pop {
    /** What happened the last time Meta's service was asked. */
    val meta = MutableStateFlow("not tried yet")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var linked = ""
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) = manager(c).also { it.deleteNotificationChannel("q_chat") }.createNotificationChannels(listOf(NotificationChannel("line", "Staying reachable", NotificationManager.IMPORTANCE_MIN), NotificationChannel("tray", "Already shown by Meta", NotificationManager.IMPORTANCE_LOW),
        loud("q_calls", "Calls from friends").apply { setSound(null, null) }, loud(CHAT, "Messages"), loud("q_people", "Friend requests and groups")))
    private fun loud(id: String, name: String) = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC }

    /** True when Meta's service took it. */
    suspend fun viaMeta(c: Context, title: String, text: String, button: String, icon: ActionIcon, link: String, key: String): Boolean {
        val app = Server.now.value.metaApp
        if (app.isEmpty()) { meta.value = "waiting for a Meta app ID"; return false }
        return try {
            withTimeout(6000) {
                if (linked != app) { HorizonServiceConnection.connect(app, c.applicationContext, scope); linked = app }
                Notifications().deviceNotification(DeviceNotificationConfig.builder().withTitle(title.take(80)).withMessage(text.take(240)).withNdid("$key-${System.currentTimeMillis()}")
                    .withActionDisplayType(ActionDisplayType.Iconable).withActionTitle(button).withActionIcon(icon).withActionPackageName(c.packageName).withActionIntentData(link).build())
            }
            meta.value = "working"; true
        } catch (e: CancellationException) { if (e is TimeoutCancellationException) { meta.value = "no answer"; Phone.log("Meta pop-up: no answer"); false } else throw e }
        catch (e: Throwable) { meta.value = "refused (${e.message?.take(90) ?: e.javaClass.simpleName})"; Phone.log("Meta pop-up: ${e.javaClass.simpleName} ${e.message}"); false }
    }

    private fun intent(c: Context, link: String): PendingIntent = PendingIntent.getActivity(c, link.hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(link), c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Meta said no because this copy didn't come from its store. That won't change within the hour, so a pop-up shouldn't wait for it. */
    private fun no(c: Context) = c.getSharedPreferences("pop", Context.MODE_PRIVATE)
    private val asking = Mutex()
    // Goes on counting after a restart, so an old pop-up is never mistaken for a new one.
    private var number = (System.currentTimeMillis() / 1000 % 1_000_000_000).toInt()
    private fun drop(c: Context, tag: String, but: Int = -1) { val m = manager(c); runCatching { m.activeNotifications.filter { it.tag == tag && it.id != but }.forEach { m.cancel(tag, it.id) } } }

    private fun show(c: Context, channel: String, tag: String, icon: Int, title: String, text: String, button: String, metaIcon: ActionIcon, link: String, who: Person?, call: Boolean = false, buzz: Boolean = true) {
        if (Prefs.now.value.quiet && !link.endsWith("/test")) return
        channels(c)
        scope.launch {
            val away = !Screen.visible
            val b = Notification.Builder(c, if (away) channel else "tray").setSmallIcon(icon).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(!call).setOngoing(call).setShowWhen(true).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(if (call) Notification.CATEGORY_CALL else Notification.CATEGORY_MESSAGE).setContentIntent(intent(c, link)).setColor(0xFF7AA2FF.toInt()).apply { @Suppress("DEPRECATION") setPriority(if (away) Notification.PRIORITY_HIGH else Notification.PRIORITY_LOW) }
                .addAction(Notification.Action.Builder(Icon.createWithResource(c, icon), button, intent(c, link)).build())
            who?.let { b.setLargeIcon(face(it)) }
            // Every pop-up is a new one. Quest can stay quiet when an older one only changes its words.
            val id = if (call) 20 else synchronized(this@Pop) { ++number }
            if (!call || Social.ringing.value != null) { manager(c).notify(tag, id, b.setGroup("$tag$id").build()); if (!call) drop(c, tag, id) }
            if (buzz) Buzz.once(c)
            if (!away) return@launch
            Phone.log("Pop-up: ${state(c, channel)}")
            // One at a time. A burst of messages must not ask Meta ten times before the first no arrives.
            val meta = asking.withLock { val no = no(c); if (System.currentTimeMillis() - no.getLong("at", 0) < 3_600_000) { Pop.meta.value = "refused (this copy isn't in Meta's store yet)"; false }
                else viaMeta(c, title, text, button, metaIcon, link, tag).also { if (!it && "ntitlement" in Pop.meta.value) { no.edit().putLong("at", System.currentTimeMillis()).apply(); Phone.log("Meta only shows its own pop-ups for apps uploaded to its store. The normal ones are used until then.") } } }
            if (!meta) { if (Prefs.now.value.backup) withContext(Dispatchers.Main) { runCatching { android.widget.Toast.makeText(c, "$title\n${text.take(120)}", android.widget.Toast.LENGTH_LONG).show() } } }
        }
    }
    /** Why a pop-up might stay hidden. */
    fun state(c: Context, channel: String = CHAT): String { val m = manager(c); return "allowed ${m.areNotificationsEnabled()}, channel ${m.getNotificationChannel(channel)?.importance}, disturb ${m.currentInterruptionFilter}, in the tray ${runCatching { m.activeNotifications.size }.getOrDefault(-1)}" }
    /** A new name, because a channel that was once turned down stays that way for good. */
    private const val CHAT = "q_chat2"

    fun message(c: Context, from: Person, chat: Talk?, text: String) { if (Prefs.now.value.textPopups) show(c, CHAT, "chat:" + (chat?.id ?: from.id), R.drawable.ic_text, if (chat?.group == true) "${from.name} in ${chat.name}" else from.name, if (Prefs.now.value.hideWords) "New message" else text, "Reply", ActionIcon.Chat, "questline://chat/${chat?.id.orEmpty()}", from) }
    fun call(c: Context, k: CallCard) { if (Prefs.now.value.callPopups) show(c, "q_calls", "call", R.drawable.ic_call, if (k.isGroup) k.group.orEmpty() else k.caller?.name.orEmpty(), if (k.isGroup) "${k.caller?.name} started a group call" else "is calling you", "Answer", ActionIcon.Call, "questline://call/${k.id}", k.caller, call = true, buzz = false) }
    fun stopCall(c: Context) = manager(c).cancel("call", 20)
    fun missed(c: Context, k: CallCard) { if (Prefs.now.value.callPopups) show(c, CHAT, "missed:" + k.chat, R.drawable.ic_call, if (k.isGroup) k.group.orEmpty() else k.caller?.name.orEmpty(), "Missed call", "Open", ActionIcon.Call, "questline://chat/${k.chat}", k.caller) }
    fun friend(c: Context, p: Person, accepted: Boolean) = show(c, "q_people", "friend:" + p.id, R.drawable.ic_bell, p.name, if (accepted) "accepted your friend request" else "@${p.username} wants to be friends", if (accepted) "Open" else "See request", ActionIcon.AddFriend, "questline://friends", p)
    fun added(c: Context, by: Person, name: String, chat: String) = show(c, "q_people", "chat:$chat", R.drawable.ic_text, name, "${by.name} added you to this group", "Open", ActionIcon.Friends, "questline://chat/$chat", by)
    fun playing(c: Context, p: Person) { if (Prefs.now.value.gamePopups) show(c, "q_people", "game:" + p.id, R.drawable.ic_bell, p.name, "is playing ${p.game?.name}", "Join", ActionIcon.Friends, "questline://join/${p.id}", p, buzz = false) }
    fun test(c: Context) = show(c, CHAT, "test", R.drawable.ic_bell, "QuestLine", "This is what a pop-up looks like.", "Open", ActionIcon.Check, "questline://settings/test", null)
    /** A pop-up is the one thing that surely shows in a game, so it can carry a button for the call too. */
    fun controls(c: Context) { val r = app.questline.talk.Room.ui.value; show(c, CHAT, "controls", R.drawable.ic_call, if (r.on) "In a call with ${r.title}" else "Button test", if (r.on) (if (r.muted) "You're muted." else "They can hear you.") else "Press the button and see if your game keeps going.", if (r.on) (if (r.muted) "Unmute" else "Mute") else "Press", ActionIcon.Check, "questline://do/mute", null) }
    fun clear(c: Context, chat: String) = drop(c, "chat:$chat")

    private fun face(p: Person): Bitmap = app.questline.net.Pics.ready(p.photo) ?: Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also { b ->
        val k = Canvas(b); val h = Hues[p.color.coerceIn(0, Hues.lastIndex)]; val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = h.first.toInt() }; k.drawCircle(96f, 96f, 96f, paint)
        paint.color = h.second.toInt(); paint.textSize = 96f; paint.textAlign = Paint.Align.CENTER; paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); k.drawText(p.letter, 96f, 96f - (paint.descent() + paint.ascent()) / 2, paint)
    }
}
