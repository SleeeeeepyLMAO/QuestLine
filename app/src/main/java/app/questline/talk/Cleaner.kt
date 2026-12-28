package app.questline.talk

import app.questline.bt.Phone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Puts away what a call used, in order, on a thread of its own. Letting go of a call can hang deep
 * inside the call library. Each call gets its own cleaner, so a stuck one never holds up the next call.
 */
class Cleaner(private val what: String) {
    @Volatile private var worker: Thread? = null
    private val line = Executors.newSingleThreadExecutor { r -> Thread(r, "clean-$what").apply { isDaemon = true; worker = this } }
    fun add(name: String, job: () -> Unit) { runCatching { line.execute { runCatching(job).onFailure { Phone.log("Cleaning up, $name: ${it.message}") } } } }
    /** Nothing comes after this. Says where it's stuck if it doesn't finish. */
    /** False when the last call is still being put away after [ms]. */
    fun gone(ms: Long) = !line.isShutdown || line.awaitTermination(ms, TimeUnit.MILLISECONDS)
    fun finish() {
        line.shutdown()
        thread(isDaemon = true, name = "clean-watch") { if (!line.awaitTermination(8, TimeUnit.SECONDS)) Phone.log("Stuck cleaning up after the $what: " + worker?.stackTrace.orEmpty().take(7).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }) }
    }
}
