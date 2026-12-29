package app.questline.social

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.graphics.drawable.toBitmap
import app.questline.BuildConfig
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.net.Api
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.put

data class Game(val pkg: String, val name: String, val icon: Bitmap?)
/** One thing Android wrote down about an app: it came to the front, or it stopped, or the headset went to sleep (no app). */
data class Step(val pkg: String?, val opened: Boolean)

/**
 * Which game you have open, and opening the ones your friends have.
 * With usage access it notices by itself. Without it, only games you start from QuestLine show.
 */
@SuppressLint("StaticFieldLeak")
object Games {
    val mine = MutableStateFlow<List<Game>>(emptyList())
    /** The one that's open right now. */
    val now = MutableStateFlow<Game?>(null)
    private var context: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var since = 0L
    private var told: String? = ""
    private var startedAt = 0L
    private val sleep = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_OFF) { if (!allowed(c)) { now.value = null }; scope.launch { tell() } } else scope.launch { check() } } }

    fun load(c: Context) {
        val app = c.applicationContext; context = app
        scope.launch { mine.value = withContext(Dispatchers.IO) { runCatching { find(app) }.getOrElse { Phone.log("Games: ${it.message}"); emptyList() } } }
    }

    private fun find(c: Context): List<Game> { val pm = c.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory("com.oculus.intent.category.VR"), 0).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
            .filter { it.packageName != c.packageName && it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .map { a -> Game(a.packageName, pm.getApplicationLabel(a).toString().trim().ifEmpty { a.packageName }.take(60), runCatching { pm.getApplicationIcon(a).toBitmap(192, 192) }.getOrNull()) } .plus(if (BuildConfig.BUILD_TYPE == "emulator") c.getExternalFilesDir("games")?.listFiles().orEmpty().map { f -> f.nameWithoutExtension.split("~").let { Game(it[0], it[1], android.graphics.BitmapFactory.decodeFile(f.path)) } } else emptyList()).sortedBy { it.name.lowercase() } }

    fun allowed(c: Context): Boolean = !BuildConfig.STORE && runCatching { c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED }.getOrDefault(false)
    /** False when this headset has no such page, and the command is the only way. */
    fun askAccess(c: Context): Boolean = listOf(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${c.packageName}")), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)).any { i -> runCatching { c.startActivity(i) }.isSuccess }
    const val COMMAND = "adb shell appops set app.questline GET_USAGE_STATS allow"

    fun start(c: Context) {
        app.questline.net.StoreArt.load(c); load(c); if (watching?.isActive == true) return
        runCatching { c.applicationContext.registerReceiver(sleep, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) }) }
        since = System.currentTimeMillis() - 4 * 3_600_000
        watching = scope.launch { while (isActive) { runCatching { check() }.onFailure { if (it is CancellationException) throw it; Phone.log("Games: ${it.message}") }; delay(8000) } }
    }
    fun stop() { watching?.cancel(); watching = null; runCatching { context?.unregisterReceiver(sleep) }; now.value = null; told = "" }

    private suspend fun check() {
        val c = context ?: return
        if (!c.getSystemService(PowerManager::class.java).isInteractive) { tell(); return }
        if (allowed(c)) {
            val steps = withContext(Dispatchers.IO) { val out = ArrayList<Step>(); val end = System.currentTimeMillis(); val e = c.getSystemService(UsageStatsManager::class.java).queryEvents(since, end); since = end; val u = UsageEvents.Event()
                while (e.hasNextEvent()) { e.getNextEvent(u); when (u.eventType) { UsageEvents.Event.ACTIVITY_RESUMED -> out += Step(u.packageName, true); UsageEvents.Event.ACTIVITY_STOPPED -> out += Step(u.packageName, false); UsageEvents.Event.DEVICE_SHUTDOWN -> out += Step(null, false) } }; out }
            if (steps.any { s -> s.opened && s.pkg != null && mine.value.none { it.pkg == s.pkg } }) mine.value = withContext(Dispatchers.IO) { find(c) }
            val open = follow(now.value?.pkg, steps, mine.value.map { it.pkg }.toSet()); if (open != now.value?.pkg) now.value = mine.value.firstOrNull { it.pkg == open }
        } else if (now.value != null && System.currentTimeMillis() - startedAt > 4 * 3_600_000) now.value = null
        tell()
    }

    /** The game that's still open after all [steps]. Windows and menus on top of a game don't end it. */
    fun follow(open: String?, steps: List<Step>, games: Set<String>): String? = steps.fold(open) { at, s -> when { s.pkg == null -> null; s.opened && s.pkg in games -> s.pkg; !s.opened && s.pkg == at -> null; else -> at } }

    private suspend fun tell() {
        val awake = context?.getSystemService(PowerManager::class.java)?.isInteractive ?: false
        val g = now.value?.takeIf { Prefs.now.value.showGame && awake }
        if (g?.pkg == told || Social.me == null) return
        val before = told; told = g?.pkg
        try { Api.rpc("playing") { put("pkg", g?.pkg); put("name", g?.name) } } catch (e: CancellationException) { throw e } catch (e: Exception) { told = if (e is app.questline.net.Refused && e.code == "too_fast") told else before; Phone.log("Game status: ${e.message}") }
    }
    fun changed() { scope.launch { tell() } }

    /** Opens a game. False when it isn't on this headset. */
    fun open(c: Context, pkg: String): Boolean {
        val pm = c.packageManager
        val i = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory("com.oculus.intent.category.VR").setPackage(pkg), 0).firstOrNull()?.activityInfo?.let { Intent(Intent.ACTION_MAIN).addCategory("com.oculus.intent.category.VR").setComponent(ComponentName(it.packageName, it.name)) } ?: runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() ?: return false
        return runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); startedAt = System.currentTimeMillis(); mine.value.firstOrNull { it.pkg == pkg }?.let { now.value = it }; changed(); true }.getOrDefault(false)
    }
    /** Same game as a friend. Which room or server you land in is up to the game. */
    fun join(c: Context, p: Playing) { if (!open(c, p.pkg)) find(c, p.name) }
    fun find(c: Context, name: String) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.meta.com/experiences/search/?q=" + Uri.encode(name))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Social.problem.value = "$name isn't on this headset." } }
    fun has(pkg: String) = mine.value.any { it.pkg == pkg }
}
