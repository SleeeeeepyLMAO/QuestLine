package app.questline.proto

import java.io.InputStream
import java.io.OutputStream

enum class Phase { Idle, Incoming, Dialing, Active }

data class CallState(
    val ready: Boolean = false,
    val phase: Phase = Phase.Idle,
    val number: String = "",
    val name: String = "",
    val waiting: String? = null,
    val held: Boolean = false,
    val carrier: String = "",
    val bars: Int? = null,
    val battery: Int? = null,
)

/**
 * The headset side of Bluetooth Hands-Free: what a car kit says to a phone.
 * Plain text commands over a byte stream, so it is testable without Bluetooth.
 */
class HandsFree(
    private val input: InputStream,
    private val output: OutputStream,
    private val onState: (CallState) -> Unit,
    private val log: (String) -> Unit,
) {
    private class Command(val text: String, val done: (Boolean) -> Unit)

    @Volatile var state = CallState(); private set
    private val queue = ArrayDeque<Command>()
    private var current: Command? = null
    private var names = listOf<String>()
    private val values = HashMap<String, Int>()

    /** Runs until the phone hangs up the link. Blocks. */
    fun run() {
        send("AT+BRSF=$FEATURES")
        send("AT+CIND=?")
        send("AT+CIND?")
        send("AT+CMER=3,0,0,1") { ok ->
            if (!ok) log("The phone refused status updates")
            set(state.copy(ready = true))
            derive()
        }
        send("AT+CHLD=?")
        send("AT+CLIP=1")
        send("AT+CCWA=1")
        send("AT+COPS=3,0")
        send("AT+COPS?")
        send("AT+VGS=15")
        send("AT+VGM=15")
        send("AT+CLCC")
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return
            if (b == '\r'.code || b == '\n'.code) {
                if (line.isNotEmpty()) { val s = line.toString().trim(); line.clear(); if (s.isNotEmpty()) handle(s) }
            } else if (line.length < 1024) line.append(b.toChar())
        }
    }

    fun answer() = send("ATA")
    fun hangUp() = send("AT+CHUP")
    fun dial(number: String) {
        val clean = (if (number.trim().startsWith("+")) "+" else "") + number.filter { it.isDigit() || it in "*#" }
        if (clean.any { it.isDigit() }) send("ATD$clean;")
    }
    fun key(c: Char) { if (c.isDigit() || c in "*#") send("AT+VTS=$c") }
    /** Holds the current call and takes the other one, or toggles hold. */
    fun swap() = send("AT+CHLD=2")

    fun send(text: String, done: (Boolean) -> Unit = {}) {
        synchronized(queue) { queue.addLast(Command(text, done)) }
        next()
    }

    private fun next() {
        val c = synchronized(queue) {
            if (current != null) return
            queue.removeFirstOrNull()?.also { current = it }
        } ?: return
        log("> ${c.text}")
        runCatching { synchronized(output) { output.write((c.text + "\r").toByteArray()); output.flush() } }
            .onFailure { log("Couldn't send: ${it.message}") }
    }

    private fun finish(ok: Boolean) {
        val c = synchronized(queue) { current.also { current = null } }
        c?.done?.invoke(ok)
        next()
    }

    private fun handle(s: String) {
        log("< $s")
        when {
            s == "OK" -> finish(true)
            s == "ERROR" || s.startsWith("+CME ERROR") || s == "BUSY" || s == "NO CARRIER" -> finish(false)
            s == "RING" -> if (state.phase == Phase.Idle) set(state.copy(phase = Phase.Incoming))
            s.startsWith("+CIND:") -> indicators(s.substringAfter(':').trim())
            s.startsWith("+CIEV:") -> {
                val p = s.substringAfter(':').split(',').mapNotNull { it.trim().toIntOrNull() }
                if (p.size == 2) names.getOrNull(p[0] - 1)?.let { values[it] = p[1]; derive() }
            }
            s.startsWith("+CLIP:") -> {
                val f = fields(s.substringAfter(':'))
                set(state.copy(number = f.getOrElse(0) { "" }, name = f.getOrElse(4) { "" }))
            }
            s.startsWith("+CCWA:") -> set(state.copy(waiting = fields(s.substringAfter(':')).getOrElse(0) { "" }.ifEmpty { "Unknown number" }))
            s.startsWith("+CLCC:") -> {
                val f = fields(s.substringAfter(':'))   // idx,dir,status,mode,multiparty,number,type
                val who = f.getOrElse(5) { "" }
                if (who.isNotEmpty() && state.number.isEmpty() && f.getOrNull(2) != "5") set(state.copy(number = who))
            }
            s.startsWith("+COPS:") -> set(state.copy(carrier = fields(s.substringAfter(':')).getOrElse(2) { "" }))
        }
    }

    private fun indicators(s: String) {
        if (s.startsWith("(")) names = Regex("\\(\\s*\"([^\"]+)\"").findAll(s).map { it.groupValues[1].lowercase() }.toList()
        else { s.split(',').forEachIndexed { i, v -> val n = names.getOrNull(i); val x = v.trim().toIntOrNull(); if (n != null && x != null) values[n] = x }; derive() }
    }

    private fun derive() {
        val call = values["call"] ?: 0
        val setup = values["callsetup"] ?: 0
        val phase = when {
            call > 0 -> Phase.Active
            setup == 1 -> Phase.Incoming
            setup >= 2 -> Phase.Dialing
            else -> Phase.Idle
        }
        val before = state.phase
        val idle = phase == Phase.Idle
        set(state.copy(
            phase = phase,
            number = if (idle) "" else state.number,
            name = if (idle) "" else state.name,
            waiting = if (call > 0 && setup == 1) state.waiting ?: "Unknown number" else null,
            held = (values["callheld"] ?: 0) > 0,
            bars = values["signal"], battery = values["battchg"],
        ))
        if (state.ready && phase != before && !idle && state.number.isEmpty()) send("AT+CLCC")
    }

    private fun set(s: CallState) { if (s != state) { state = s; onState(s) } }

    companion object {
        // Call waiting, caller ID, volume, call list. No codec choice (128), so the phone uses the plain 8 kHz voice format.
        const val FEATURES = 2 or 4 or 16 or 32

        /** Splits "a",1,,"b" on commas that are outside quotes. */
        fun fields(s: String): List<String> {
            val out = ArrayList<String>(); val b = StringBuilder(); var q = false
            for (c in s.trim()) when {
                c == '"' -> q = !q
                c == ',' && !q -> { out += b.toString().trim(); b.clear() }
                else -> b.append(c)
            }
            out += b.toString().trim()
            return out
        }
    }
}
