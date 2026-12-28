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
    Server("Server answers", "Press Run the automatic checks"),
    Live("Live connection", "Press Run the automatic checks"),
    Popup("Pop-up over a game", "Bot texts me in 10 s, then open a game"),
    Friend("Friend request", "Press Friend request, then accept it"),
    TextOut("Your texts arrive", "Text the bot anything"),
    TextIn("The bot's texts arrive", "Text the bot, or run the automatic checks"),
    CallOut("You call", "Press Call the bot"),
    Again("Calls keep working", "Press Run the automatic checks"),
    CallIn("You get called", "Bot calls me in 10 s"),
    Mic("The bot hears you", "In a call, say something and stop"),
    Mute("Mute really mutes", "In a call, press Mute and talk for a few seconds"),
    Speaker("You hear the bot", "In a call, listen for it, then press I heard it"),
    See("You see its screen", "In a call, press Bot shares"),
    Share("It sees your screen", "In a call, press Share game"),
    Group("Group call", "Press Group call with three bots"),
    Mini("Small window in a game", "Press In game, then open a game"),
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
        appendLine("Live: ${Line.up.value}. Meta pop-ups: ${Pop.meta.value}. Motors: ${Buzz.count(c)}. Usage access: ${Games.allowed(c)}. Game: ${Games.now.value?.name}"); appendLine("Overlay: ${app.questline.social.Keep.overlay.value}"); appendLine(); append(Phone.ui.value.log.takeLast(40).joinToString("\n"))
    }
}
