package app.questline.call

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Introduces the headset to the person who opened the link. It only passes connection details along,
 * the call itself goes straight between the two of you. Speaks the PeerJS server's message format.
 */
/** Carries connection details to the other side of a call. */
interface Courier { fun send(type: String, to: String, line: String, data: JSONObject = JSONObject()); fun close() }

class Broker(private val base: String, private val id: String, private val onOpen: () -> Unit, private val onMessage: (type: String, from: String, data: JSONObject) -> Unit, private val onDown: (String, Boolean) -> Unit) : Courier {
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).connectTimeout(12, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private val beat = java.util.Timer(true)
    @Volatile private var closed = false

    fun open() {
        val token = java.util.UUID.randomUUID().toString().take(12)
        socket = http.newWebSocket(Request.Builder().url("$base/peerjs?key=peerjs&id=$id&token=$token&version=1.5.5").build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (val type = m.optString("type")) {
                    "OPEN" -> onOpen()
                    "ID-TAKEN" -> down("ID-TAKEN", true)
                    "ERROR", "INVALID-KEY" -> down(type, false)
                    else -> onMessage(type, m.optString("src"), m.optJSONObject("payload") ?: JSONObject())
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = down(t.message ?: t.javaClass.simpleName, false)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = down("closed $code", false)
        })
        beat.schedule(object : java.util.TimerTask() { override fun run() { socket?.send("{\"type\":\"HEARTBEAT\"}") } }, 5000, 5000)
    }

    private fun down(why: String, taken: Boolean) { if (!closed) { close(); onDown(why, taken) } }

    /** [line] ties every message to one call, as PeerJS does. */
    override fun send(type: String, to: String, line: String, data: JSONObject) { socket?.send(JSONObject().put("type", type).put("payload", data.put("type", "media").put("connectionId", line)).put("dst", to).toString()) }

    override fun close() { closed = true; runCatching { beat.cancel() }; runCatching { socket?.close(1000, null) }; http.dispatcher.executorService.shutdown() }
}
