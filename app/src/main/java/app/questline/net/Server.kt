package app.questline.net

import android.content.Context
import android.content.SharedPreferences
import app.questline.bt.Phone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

@Serializable data class Relay(val urls: List<String>, val username: String = "", val password: String = "")

/** Servers that carry a call when two headsets can't reach each other. The passwords last two days, so they're fetched fresh. */
object Relays {
    @Volatile var now: List<Relay> = emptyList(); private set
    private var at = 0L
    suspend fun fresh() {
        val old = System.currentTimeMillis() - at; if (old < (if (now.isEmpty()) 600_000L else 43_200_000L)) return
        try { now = Api.relays(); at = System.currentTimeMillis() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Phone.log("Relays: ${e.message}") }
    }
}

/** Where QuestLine's server lives. Everything in here is public by design. */
@Serializable data class Backend(val url: String = "", val key: String = "", val metaApp: String = "", val relays: List<Relay> = emptyList()) { val ready get() = url.isNotEmpty() && key.isNotEmpty() }

/** The address comes from QuestLine's own site, so the server can move without everyone reinstalling. */
object Server {
    private const val HOME = "https://sleeeeeepylmao.github.io/QuestLine/docs/server.json"
    val now = MutableStateFlow(Backend())
    val http: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }
    lateinit var store: SharedPreferences private set
    private var fixed = false

    fun load(c: Context) {
        if (::store.isInitialized) return
        store = c.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)
        store.getString("server", null)?.let { s -> runCatching { now.value = json.decodeFromString(s) } }
    }

    /** Emulator only. */
    fun pin(b: Backend) { fixed = true; now.value = b }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        if (fixed) return@withContext
        runCatching {
            http.newCall(Request.Builder().url("$HOME?t=${System.currentTimeMillis() / 600_000}").build()).execute().use { r ->
                if (!r.isSuccessful) return@use
                val b = json.decodeFromString<Backend>(r.body!!.string())
                if (b != now.value && (b.url.isEmpty() || b.url.startsWith("https://"))) { now.value = b; store.edit().putString("server", json.encodeToString(b)).apply() }
            }
        }.onFailure { Phone.log("Server address: ${it.message}") }
    }
}
