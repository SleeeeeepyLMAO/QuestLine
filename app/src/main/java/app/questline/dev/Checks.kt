package app.questline.dev

import android.content.Context
import android.os.Build
import app.questline.BuildConfig
import app.questline.bt.Buzz
import app.questline.bt.Phone
import app.questline.net.Line
import app.questline.social.Games
import app.questline.social.Pop
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Everything worth proving on a real headset. Most of them tick themselves. */
enum class Check(val title: String, val how: String) {
    Server("Server answers", "Part of Run every test"),
    Live("Live connection", "Part of Run every test"),
    Popup("Pop-up over a game", "Bot texts me in 10 s, then open a game"),
    Friend("Friend request", "Press Friend request, then accept it"),
    TextOut("Your texts arrive", "Text the bot anything"),
    TextIn("The bot's texts arrive", "Text the bot"),
    Photo("Photos arrive", "Send the bot a photo or GIF"),
    React("Reactions and typing", "Part of Run every test"),
    CallOut("You call", "Press Call the bot"),
    Again("Calls keep working", "Part of Run every test"),
    Relay("Calls through strict Wi-Fi", "Needs the relay server"),
    CallIn("You get called", "Bot calls me in 10 s"),
    Mic("The bot hears you", "In a call, say something and stop"),
    Mute("Mute really mutes", "In a call, press Mute and talk for a few seconds"),
    Speaker("You hear the bot", "In a call, listen for it, then press I heard it"),
    See("You see its screen", "In a call, press Bot shares"),
    Share("It sees your screen", "In a call, press Share game"),
    Group("Group call", "Press Group call with three bots"),
    Community("Rooms", "Part of Run every test"),
    VoiceRoom("Voice channels", "Part of Run every test"),
    Art("Game pictures from Meta's store", "Part of Run every test"),
    Mini("Call card over a game", "Shown at the end of all tests"),
    MyGame("Your game shows", "Open any game"),
    TheirGame("A friend's game shows", "Bot starts a game"),
    Picture("Profile picture", "You, then Change picture"),
}

object Checks {
    val done = MutableStateFlow<Map<Check, String>>(emptyMap())
    val failed = MutableStateFlow<Map<Check, String>>(emptyMap())
    fun pass(c: Check, note: String = "") { if (done.value[c] == null) Phone.log("Works: ${c.title} $note"); if (done.value[c] == null || note.isNotEmpty()) { done.update { it + (c to note) }; failed.update { it - c } } }
    fun fail(c: Check, note: String) { Phone.log("Failed: ${c.title}, $note"); failed.update { it + (c to note) } }
    fun reset() { done.value = emptyMap(); failed.value = emptyMap() }

    fun report(c: Context): String = buildString {
        appendLine("QuestLine ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR}) test report"); appendLine("${Build.MODEL}, ${Build.DISPLAY}, Android ${Build.VERSION.RELEASE}")
        Check.entries.forEach { k -> val ok = done.value[k]; val no = failed.value[k]; appendLine((if (ok != null) "[yes] " else if (no != null) "[NO]  " else "[ - ] ") + k.title + (ok ?: no ?: "").let { if (it.isEmpty()) "" else ": $it" }) }
        appendLine("Live: ${Line.up.value}. Meta pop-ups: ${Pop.meta.value}. Motors: ${Buzz.count(c)}. Usage access: ${Games.allowed(c)}. Game: ${Games.now.value?.name}"); appendLine("Overlay: ${app.questline.social.Keep.overlay.value}"); appendLine(); appendLine("Sound hook: ${app.questline.talk.Tap.works}. Can draw over games: ${app.questline.social.Keep.canOverlay(c)}. Mailbox open: ${Line.hears.value.any { it.startsWith("user:") }}"); appendLine()
        val wifi = runCatching { @Suppress("DEPRECATION") c.getSystemService(android.net.wifi.WifiManager::class.java).connectionInfo.let { "${it.frequency} MHz, ${it.rssi} dBm, ${it.linkSpeed} Mbps" } }.getOrDefault("unknown")
        appendLine("Wi-Fi: $wifi. iPhone link: ${Phone.ui.value.connected != null}. Sound: ${app.questline.talk.Room.soundNow(c)}")
        appendLine("Pop-ups: ${app.questline.social.Pop.state(c)}. Relays: ${app.questline.net.Relays.now.size}")
        // How well group texts are recognised. Counts only, never names or words.
        app.questline.bt.Texts.ui.value.let { t -> val got = t.chats.flatMap { it.messages }.filter { it.state == app.questline.bt.Delivery.Received }
            appendLine("iPhone: texts ${t.ready}, notifications ${app.questline.bt.Notices.ui.value.step}, chats ${t.chats.size}, groups ${t.chats.count { it.group }}, texts in ${got.size}, without a notification ${got.count { it.loose }}, opened on the iPhone ${got.count { it.seen }}. ${app.questline.bt.Texts.score()}. Previews hidden: ${t.hidden}. Group texts ${if (app.questline.bt.Prefs.now.value.groups) "on" else "off, ${t.left} left out"}") }
        // No phone numbers or device addresses in here.
        append(Phone.ui.value.log.takeLast(120).joinToString("\n").replace(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"), "#").replace(Regex("\\+?\\d[\\d ()-]{8,}\\d"), "#"))
    }
}
