package app.questline.bt

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable data class Settings(
    val accent: Int = 0,
    /** Your letter on the camera-off card. */
    val name: String = "",
    /** A FaceTime link made on your own iPhone. It keeps working, so one is enough. */
    val faceTime: String = "",
    val autoConnect: Boolean = true,
    val textPopups: Boolean = true,
    val callPopups: Boolean = true,
    val appPopups: Boolean = true,
    val hideWords: Boolean = false,
    val quiet: Boolean = false,
    /** Which [app.questline.talk.Quality] to share the screen with. */
    val quality: Int = 1, val tint: Int = 0,
    /** Which [app.questline.ui.Look]. -1 changes by itself with the time of year. */
    val look: Int = -1, val moving: Boolean = true, val deco: Boolean = true,
    /** Your own theme: two colors, and what drifts through it. */
    val mixA: Int = 7, val mixB: Int = 10, val mixBits: Int = 5,
    /** Friends can see which game you have open. */
    val showGame: Boolean = true,
    /** The small window comes back by itself whenever a game opens. */
    val miniOn: Boolean = false,
    /** Drawn straight over everything instead of as a window. Only when the headset really shows it. */
    val overlay: Boolean = false,
    /** The overlay lets everything through, so the game keeps the controllers. */
    val overlayTouch: Boolean = false,
    /** Stays there instead of showing for a few seconds when something happens. */
    val overlayStays: Boolean = false,
    /** Volume down, then up, mutes you in a call. */
    val knob: Boolean = true,
    /** Unlocked by pressing the version seven times. */
    val dev: Boolean = false,
    /** Tells you when a friend starts a game. */
    val gamePopups: Boolean = false,
    /** Group texts from the iPhone. Off leaves them out completely, because Apple barely says what belongs to which group. */
    val groups: Boolean = false,
    /** Accepting a call moves it to FaceTime in the headset, where the mic and speakers work. */
    val inVr: Boolean = true,
    /** Sharper picture while sharing, at the cost of smoothness. */
    val sharp: Boolean = false,
    val buzz: Boolean = true,
    /** Also shows a short system message, for headsets that hide pop-ups from sideloaded apps. */
    val backup: Boolean = true,
    /** Also opens a small QuestLine window. */
    val window: Boolean = false,
    val ring: Boolean = true,
    val ringVolume: Int = 7,
    val quick: List<String> = listOf("Yes", "No", "On my way", "I'm in VR, one minute", "Call you later"),
    val muted: Set<String> = emptySet(),
)

object Prefs {
    val now = MutableStateFlow(Settings())
    private val json = Json { ignoreUnknownKeys = true }
    private var context: Context? = null

    fun load(c: Context) {
        if (context != null) return
        context = c.applicationContext
        file(c).getString("settings", null)?.let { s -> runCatching { now.value = json.decodeFromString(s) } }
    }

    fun set(change: Settings.() -> Settings) { now.value = now.value.change(); context?.let { file(it).edit().putString("settings", json.encodeToString(now.value)).apply() } }
    private fun file(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
}
