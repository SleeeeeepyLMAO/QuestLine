package app.questline.call

import org.webrtc.CapturerObserver
import org.webrtc.VideoFrame
import kotlin.math.roundToInt

/**
 * The headset draws 72 to 120 times a second. Keeping every second, third or fourth picture gives an
 * even rhythm. Dropping whatever comes too early, as video code usually does, looks like stutter.
 */
class Pace(private val out: CapturerObserver, target: Int = 33) : CapturerObserver {
    private val beat = Beat(target)
    fun rate() = beat.kept
    override fun onCapturerStarted(ok: Boolean) = out.onCapturerStarted(ok)
    override fun onCapturerStopped() = out.onCapturerStopped()
    override fun onFrameCaptured(f: VideoFrame) { if (beat.keep(f.timestampNs)) out.onFrameCaptured(f) }
}

class Beat(private val target: Int = 33) {
    private var begun = 0L; private var count = 0; private var passed = 0; private var every = 1; private var n = 0
    /** Pictures kept in the last second. */
    @Volatile var kept = 0; private set

    fun keep(at: Long): Boolean {
        if (begun == 0L || at < begun) { begun = at; count = 0; passed = 0 }
        count++
        if (at - begun >= 500_000_000L) {
            val rate = (count - 1) * 1e9 / (at - begun)
            every = (rate / target).roundToInt().coerceAtLeast(1); kept = (passed * 1e9 / (at - begun)).roundToInt()
            begun = at; count = 1; passed = 0
        }
        val yes = n++ % every == 0
        if (yes) passed++
        return yes
    }
}
