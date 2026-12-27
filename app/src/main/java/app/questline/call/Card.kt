package app.questline.call

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.SystemClock
import org.webrtc.CapturerObserver
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame

/** What they see while you aren't sharing: a camera-off card with your letter, and a ring that moves as you talk. */
class Card(private val on: Handler, private val out: CapturerObserver, private val letter: String, private val level: () -> Float) {
    private var running = false
    private var shown = 0f
    /** One finished picture per ring size, so each frame is just a pick. */
    private val steps = arrayOfNulls<JavaI420Buffer>(STEPS)

    fun start() { if (running) return; running = true; out.onCapturerStarted(true); on.post(tick) }
    fun stop() { running = false; on.removeCallbacks(tick) }

    private val tick = object : Runnable { override fun run() {
        if (!running) return
        shown = follow(shown, level())
        val i = (shown * (STEPS - 1) + 0.5f).toInt().coerceIn(0, STEPS - 1)
        val b = steps[i] ?: toI420(draw(i / (STEPS - 1f))).also { steps[i] = it }
        b.retain(); val f = VideoFrame(b, 0, SystemClock.elapsedRealtimeNanos()); out.onFrameCaptured(f); f.release()
        on.postDelayed(this, if (shown > 0.03f) 50 else 100)
    } }

    private fun draw(v: Float) = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val x = W / 2f; val y = H / 2f; val r = 132f
        c.drawColor(Color.rgb(17, 17, 19))
        if (v > 0f) { p.color = Color.WHITE; p.alpha = (26 + 34 * v).toInt(); c.drawCircle(x, y, r + 14 + 62 * v, p); p.alpha = (60 + 90 * v).toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 5f + 5f * v; c.drawCircle(x, y, r + 11 + 24 * v, p); p.style = Paint.Style.FILL }
        p.alpha = 255; p.shader = LinearGradient(x, y - r, x, y + r, Color.rgb(163, 170, 184), Color.rgb(112, 119, 134), Shader.TileMode.CLAMP); c.drawCircle(x, y, r, p); p.shader = null
        p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); p.textSize = 136f
        c.drawText(letter, x, y - (p.descent() + p.ascent()) / 2, p)
    }

    companion object {
        const val W = 1280; const val H = 720; private const val STEPS = 11

        /** Jumps up with a word and eases back down, so it doesn't flicker. */
        fun follow(now: Float, to: Float) = if (to > now) now + (to - now) * 0.6f else (now + (to - now) * 0.18f).let { if (it < 0.02f) 0f else it }

        /** Loudness of one slice of 16-bit sound, from 0 for quiet to 1 for a raised voice. */
        fun loudness(s: java.nio.ShortBuffer): Float {
            val n = s.remaining(); if (n == 0) return 0f
            var sum = 0.0; for (i in 0 until n) { val v = s.get(i) / 32768.0; sum += v * v }
            val db = 10 * Math.log10(sum / n + 1e-10)
            return ((db + 48) / 34).toFloat().coerceIn(0f, 1f)
        }

        fun toI420(b: Bitmap): JavaI420Buffer {
            val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            val o = JavaI420Buffer.allocate(b.width, b.height); val y = o.dataY; val u = o.dataU; val v = o.dataV
            for (r in 0 until b.height) for (x in 0 until b.width) {
                val c = px[r * b.width + x]; val R = c shr 16 and 255; val G = c shr 8 and 255; val B = c and 255
                y.put(r * o.strideY + x, (((66 * R + 129 * G + 25 * B + 128) shr 8) + 16).toByte())
                if (r % 2 == 0 && x % 2 == 0) { u.put(r / 2 * o.strideU + x / 2, (((-38 * R - 74 * G + 112 * B + 128) shr 8) + 128).toByte()); v.put(r / 2 * o.strideV + x / 2, (((112 * R - 94 * G - 18 * B + 128) shr 8) + 128).toByte()) }
            }
            return o
        }
    }
}
