package app.questline.net

import app.questline.bt.Phone
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import okhttp3.*

/**
 * One open connection that the server uses to tell this headset about messages and calls right away.
 * It reconnects by itself and rejoins everything it was listening to.
 */
object Line : Wire("Line", { Api.token() })

/** One live connection to the server for one signed-in person. */
open class Wire(private val name: String, private val fresh: suspend () -> String) {
    val up = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var socket: WebSocket? = null
    private var wanted = false
    private var tries = 0
    private var ref = 0
    private var beat: Job? = null
    private var silent = 0
    private class Topic(val hear: (String, JsonObject) -> Unit, val ready: () -> Unit) { var joinRef = ""; var open = false; var failed = 0; var askedAt = 0L }
    private val topics = LinkedHashMap<String, Topic>()
    /** What really gets through right now. Being connected isn't enough, every topic is let in separately. */
    val hears = MutableStateFlow<Set<String>>(emptySet())
    private fun count() { hears.value = topics.filter { it.value.open }.keys.toSet() }

    fun open() { scope.launch { if (!wanted) { wanted = true; tries = 0; dial() } } }
    fun close() { scope.launch { wanted = false; topics.clear(); drop(); up.value = false } }
    /** For when the headset wakes up and the old connection is likely dead. */
    fun nudge() { scope.launch { if (wanted && !up.value) { tries = 0; drop(); dial() } } }

    fun join(topic: String, ready: () -> Unit = {}, hear: (String, JsonObject) -> Unit) { scope.launch { topics[topic] = Topic(hear, ready); if (up.value) enter(topic) } }
    fun leave(topic: String) { scope.launch { topics.remove(topic).also { count() }?.let { write(topic, "phx_leave", JsonObject(emptyMap())) } } }
    fun say(topic: String, event: String, data: JsonObject) { scope.launch { write(topic, "broadcast", buildJsonObject { put("type", "broadcast"); put("event", event); put("payload", data) }) } }

    private fun write(topic: String, event: String, data: JsonObject, id: String = (++ref).toString()): Boolean =
        socket?.send(buildJsonObject { put("topic", if (topic == "phoenix") topic else "realtime:$topic"); put("event", event); put("payload", data); put("ref", id); topics[topic]?.let { put("join_ref", it.joinRef) } }.toString()) ?: false

    private suspend fun enter(topic: String) {
        val t = topics[topic] ?: return
        t.askedAt = System.currentTimeMillis()
        // Right after the headset wakes there's often no internet for a moment. Giving up here once meant never ringing again.
        val pass = runCatching { fresh() }.getOrElse { retry(topic, t, "couldn't sign in: ${it.message}"); return }
        t.joinRef = (++ref).toString(); t.open = false; count()
        write(topic, "phx_join", buildJsonObject {
            putJsonObject("config") { putJsonObject("broadcast") { put("ack", false); put("self", false) }; putJsonObject("presence") { put("key", "") }; putJsonArray("postgres_changes") {}; put("private", true) }
            put("access_token", pass)
        }, t.joinRef)
    }

    private fun dial() {
        val at = Server.now.value; if (!wanted || !at.ready || socket != null) return
        val url = at.url.replaceFirst("http", "ws") + "/realtime/v1/websocket?apikey=${at.key}&vsn=1.0.0"
        val mine = Server.http.newBuilder().readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build().newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { scope.launch { if (w !== socket) return@launch; up.value = true; silent = 0; topics.keys.toList().forEach { enter(it) }; pulse() } }
            override fun onMessage(w: WebSocket, text: String) { scope.launch { if (w === socket) runCatching { read(text) }.onFailure { Phone.log("$name: ${it.message}") } } }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) { scope.launch { lost(w, t.message ?: t.javaClass.simpleName) } }
            override fun onClosed(w: WebSocket, code: Int, why: String) { scope.launch { lost(w, "closed $code") } }
            override fun onClosing(w: WebSocket, code: Int, why: String) { w.close(1000, null); scope.launch { lost(w, "closing $code") } }
        })
        socket = mine
    }

    private fun drop() { beat?.cancel(); socket?.cancel(); socket = null; topics.values.forEach { it.open = false }; count(); up.value = false }

    private suspend fun lost(w: WebSocket, why: String) {
        if (w !== socket) return
        drop(); if (!wanted) return
        if (tries == 0) Phone.log("Lost the server: $why")
        delay(minOf(30_000L, 1000L shl minOf(tries++, 5)) + (0..600).random()); if (wanted) dial()
    }

    private fun pulse() {
        beat?.cancel(); beat = scope.launch {
            var pass = runCatching { fresh() }.getOrNull()
            while (isActive) {
                delay(20_000)
                // Two unanswered beats mean the connection is dead, even if Android hasn't noticed.
                if (silent >= 2) { socket?.let { w -> launch { lost(w, "no answer") } }; return@launch }
                silent++; write("phoenix", "heartbeat", JsonObject(emptyMap()))
                topics.filter { !it.value.open && System.currentTimeMillis() - it.value.askedAt > 15_000 }.keys.toList().forEach { enter(it) }
                val next = runCatching { fresh() }.getOrNull()
                if (next != null && next != pass) { pass = next; topics.keys.toList().forEach { write(it, "access_token", buildJsonObject { put("access_token", next) }) } }
            }
        }
    }

    private suspend fun read(text: String) {
        silent = 0; tries = 0
        val m = json.parseToJsonElement(text).jsonObject; val topic = m["topic"]?.jsonPrimitive?.content?.removePrefix("realtime:") ?: return
        val t = topics[topic] ?: return; val data = m["payload"] as? JsonObject ?: return
        when (m["event"]?.jsonPrimitive?.content) {
            "phx_reply" -> if ((m["ref"] as? JsonPrimitive)?.contentOrNull == t.joinRef && !t.open) {
                if (data["status"]?.jsonPrimitive?.content == "ok") { t.open = true; t.failed = 0; count(); t.ready() } else retry(topic, t, data.toString())
            }
            "broadcast" -> t.hear(data["event"]!!.jsonPrimitive.content, data["payload"] as? JsonObject ?: JsonObject(emptyMap()))
            "phx_error", "phx_close" -> if (t.open) { t.open = false; count(); retry(topic, t, "closed") }
        }
    }

    private fun retry(topic: String, t: Topic, why: String) {
        if (t.failed++ == 0) Phone.log("$name ${topic.substringBefore(':')}: ${why.take(160)}")
        // Your own mailbox never gives up. A call does, because it can be over.
        if (t.failed < 8 || !topic.startsWith("call:")) scope.launch { delay(minOf(1500L * t.failed, 12_000L)); if (topics[topic] === t && up.value && !t.open) enter(topic) }
    }
}
