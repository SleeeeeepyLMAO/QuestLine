package app.questline.dev

import kotlin.math.abs
import kotlin.math.max

/**
 * Listens until you stop talking, then says it back. It never listens while it speaks, so your
 * speakers can't make it repeat itself forever. Everything in here is 48 kHz, one channel.
 */
class Parrot(private val rate: Int = 48_000, private val most: Int = 10) {
    private val heard = ArrayDeque<ShortArray>(); private var size = 0; private var talking = false; private var silence = 0; private var spoken = 0
    private var line = ShortArray(0); private var at = 0; private var deaf = 0
    /** 0 to 1, how loud the last bit it heard was. */
    @Volatile var level = 0f; private set
    /** The loudest it heard since somebody last looked. */
    @Volatile var peak = 0f
    @Volatile var speaking = false; private set
    @Volatile var repeats = 0; private set

    @Synchronized fun say(what: ShortArray) { line = what; at = 0; speaking = what.isNotEmpty(); forget() }
    private fun forget() { heard.clear(); size = 0; talking = false; silence = 0; spoken = 0 }

    @Synchronized fun hear(s: ShortArray) {
        var top = 0; for (x in s) top = max(top, abs(x.toInt())); level = top / 32768f; if (level > peak) peak = level
        if (speaking) return
        if (deaf > 0) { deaf -= s.size; return }
        heard.addLast(s); size += s.size
        if (top > 900) { talking = true; silence = 0; spoken += s.size } else silence += s.size
        if (!talking) while (size > rate / 4 && heard.isNotEmpty()) size -= heard.removeFirst().size   // keeps a quarter second, so the first letter isn't cut
        if (talking && (silence > rate * 7 / 10 || size > rate * most)) {
            if (spoken > rate / 6) { val all = ShortArray(size); var i = 0; heard.forEach { it.copyInto(all, i); i += it.size }; repeats++; say(ShortArray(rate / 4) + all) } else forget()
        }
    }

    /** Fills [out] with whatever it has to say, or silence. */
    @Synchronized fun speak(out: ShortArray) {
        val n = minOf(out.size, line.size - at).coerceAtLeast(0); if (n > 0) line.copyInto(out, 0, at, at + n); if (n < out.size) out.fill(0, n); at += n
        if (speaking && at >= line.size) { speaking = false; deaf = rate * 9 / 10; line = ShortArray(0); at = 0 }
    }
}

/** Another speed, by drawing a straight line between samples. Good enough for a test voice. */
fun resample(s: ShortArray, from: Int, to: Int, size: Int = (s.size.toLong() * to / from).toInt()): ShortArray {
    if (from == to && size == s.size) return s; if (s.isEmpty()) return ShortArray(size)
    return ShortArray(size) { i -> val x = i.toDouble() * s.size / size; val a = x.toInt().coerceAtMost(s.size - 1); val b = (a + 1).coerceAtMost(s.size - 1); (s[a] + (s[b] - s[a]) * (x - a)).toInt().toShort() }
}
