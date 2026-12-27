package app.questline.bt

import android.content.Context
import app.questline.proto.CallState
import app.questline.proto.Phase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable data class Past(val number: String, val time: Long, val outgoing: Boolean, val seconds: Long, val answered: Boolean)

/** Calls that happened while QuestLine was connected. Kept on the headset only. */
object Recents {
    val list = MutableStateFlow<List<Past>>(emptyList())
    /** When the current call was picked up, for the timer. */
    val since = MutableStateFlow<Long?>(null)
    private var file: File? = null
    private var began = 0L; private var outgoing = false; private var number = ""; private var declined = false

    fun load(c: Context) { if (file != null) return; file = File(c.filesDir, "calls.json"); runCatching { list.value = Json.decodeFromString(file!!.readText()) } }

    fun decline() { declined = true }

    fun follow(context: Context, before: CallState, now: CallState) {
        if (now.number.isNotEmpty()) number = now.number
        if (before.phase == now.phase) return
        val t = System.currentTimeMillis()
        when (now.phase) {
            Phase.Incoming, Phase.Dialing -> { began = t; outgoing = now.phase == Phase.Dialing; declined = false; if (now.number.isEmpty()) number = "" }
            Phase.Active -> { since.value = t; if (began == 0L) began = t }
            Phase.Idle -> {
                val picked = since.value; since.value = null
                if (began > 0) {
                    val p = Past(number, began, outgoing, picked?.let { (t - it) / 1000 } ?: 0, picked != null)
                    list.update { (listOf(p) + it).take(100) }; save()
                    if (!p.answered && !p.outgoing && !declined) Alerts.missed(context, p)
                }
                began = 0; number = ""
            }
        }
    }

    fun clear() { list.value = emptyList(); save() }
    private fun save() { runCatching { file?.writeText(Json.encodeToString(list.value)) } }
}
