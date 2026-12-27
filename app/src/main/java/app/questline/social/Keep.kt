package app.questline.social

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.questline.BuildConfig
import app.questline.Do
import app.questline.MainActivity
import app.questline.MiniActivity
import app.questline.R
import app.questline.bt.Phone
import app.questline.bt.Prefs
import app.questline.home.Mini
import app.questline.ui.QuestLineTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Keeps the small window with you in a game. Quest puts windows away when you go back to a game, so
 * this brings it back. If you close it yourself it stays closed until the next game.
 */
@SuppressLint("StaticFieldLeak")
object Keep {
    /** You asked for it, so it should be there. */
    var wanted = false; private set
    val overlay = MutableStateFlow("not tried")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var context: Context? = null
    private var back: Job? = null
    private var backAt = 0L
    private var visible = false

    fun load(c: Context) {
        if (context != null) return; context = c.applicationContext
        scope.launch { Games.now.collect { g -> back?.cancel(); if (g != null && (wanted || Prefs.now.value.miniOn)) { delay(LOADING); show(true) } } }
    }
    fun canOverlay(c: Context) = !BuildConfig.STORE && Settings.canDrawOverlays(c)

    /** You pressed "In game". */
    fun open(c: Context) { load(c); wanted = true; backAt = 0; show(false) }
    /** You closed it, so it doesn't come back by itself. */
    fun shut() { wanted = false; back?.cancel(); Over.hide() }

    private fun show(byItself: Boolean) { val c = context ?: return
        if (Prefs.now.value.overlay && canOverlay(c)) { wanted = true; if (Over.show(c)) return }
        if (byItself && visible) return
        wanted = true; if (byItself) backAt = System.currentTimeMillis(); MiniActivity.open(c) }

    internal fun seen() { visible = true; if (Games.now.value != null) app.questline.dev.Checks.pass(app.questline.dev.Check.Mini) }
    /** The window went away. [closed] means you did it with its own X. */
    internal fun gone(closed: Boolean) {
        visible = false; if (closed) { shut(); return }
        val c = context ?: return; if (!wanted || Games.now.value == null || Prefs.now.value.overlay) return
        if (!again(System.currentTimeMillis(), backAt)) { wanted = false; return }
        back?.cancel(); back = scope.launch { delay(1200); if (wanted && !visible && Games.now.value != null && c.getSystemService(PowerManager::class.java).isInteractive) show(true) }
    }
    /** Put away again right after it came back means you don't want it. */
    fun again(now: Long, last: Long) = now - last > 15_000
    private const val LOADING = 6000L
}

/** The same small window, drawn over everything instead of being a window. Android allows it, and the headset decides whether it shows in a game. */
@SuppressLint("StaticFieldLeak")
object Over {
    private class Home : LifecycleOwner, SavedStateRegistryOwner { val life = LifecycleRegistry(this); private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = life; override val savedStateRegistry get() = saved.savedStateRegistry
        init { saved.performRestore(null as Bundle?); life.currentState = Lifecycle.State.RESUMED } }
    private var view: ComposeView? = null
    private var home: Home? = null
    private var manager: WindowManager? = null
    val on get() = view != null

    fun show(app: Context): Boolean {
        if (view != null) return true
        return runCatching {
            val screen = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val c = ContextThemeWrapper(app.createDisplayContext(screen).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null), R.style.Theme_QuestLine)
            val m = c.getSystemService(WindowManager::class.java); val d = c.resources.displayMetrics.density
            val p = WindowManager.LayoutParams((420 * d).toInt(), (600 * d).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; title = "QuestLine in game"; x = (24 * d).toInt(); y = (24 * d).toInt() }
            val h = Home(); val v = ComposeView(c).apply { setViewTreeLifecycleOwner(h); setViewTreeSavedStateRegistryOwner(h); fitsSystemWindows = false }
            v.setContent { QuestLineTheme { Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))) {
                Mini({ Do.run(app, "share") }, { Keep.shut() }) { chat -> app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { chat?.let { action = Intent.ACTION_VIEW; data = android.net.Uri.parse("questline://chat/$it") } }) }
                // The top edge moves it.
                Box(Modifier.fillMaxWidth(0.6f).height(64.dp).pointerInput(Unit) { detectDragGestures { e, by -> e.consume(); p.x += by.x.toInt(); p.y += by.y.toInt(); runCatching { m.updateViewLayout(v, p) } } })
            } } }
            v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(x: View) { Keep.overlay.value = "drawn, display ${x.display?.displayId}" }; override fun onViewDetachedFromWindow(x: View) { Keep.overlay.value = "closed" } })
            m.addView(v, p); view = v; home = h; manager = m; Phone.log("Overlay: added"); true
        }.getOrElse { Keep.overlay.value = "refused: ${it.message}"; Phone.log("Overlay: ${it.message}"); false }
    }
    fun hide() { val v = view ?: return; view = null; home?.life?.currentState = Lifecycle.State.DESTROYED; runCatching { manager?.removeView(v) } }
}
