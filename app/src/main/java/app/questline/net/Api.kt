package app.questline.net

import android.util.Base64
import app.questline.bt.Phone
import app.questline.social.Social
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/** The server said no. [code] is a short word like "username_taken". */
class Refused(val code: String) : Exception(code)

@Serializable data class Session(val access: String, val refresh: String, val until: Long)
@Serializable internal data class Tokens(val access_token: String = "", val refresh_token: String = "", val expires_in: Long = 3600, val recovery: String? = null)

/** A GIF from the internet. [small] is the light one for looking around. */
@Serializable data class Gif(val url: String, val w: Int = 0, val h: Int = 0, val small: String, val title: String = "")
@Serializable data class Found(val gifs: List<Gif> = emptyList(), val more: Boolean = false)

object Api {
    val session = MutableStateFlow<Session?>(null)
    private val mutex = Mutex()
    private val type = "application/json".toMediaType()
    private val at get() = Server.now.value

    fun load() { Server.store.getString("session", null)?.let { s -> runCatching { session.value = json.decodeFromString(s) } } }

    private fun keep(t: Tokens?): Session? {
        val s = t?.let { Session(it.access_token, it.refresh_token, System.currentTimeMillis() + it.expires_in * 1000) }
        Server.store.edit().apply { if (s == null) remove("session") else putString("session", json.encodeToString(s)) }.apply()
        session.value = s; return s
    }

    internal suspend fun post(path: String, body: JsonElement?, bearer: String, method: String = "POST"): String = withContext(Dispatchers.IO) {
        if (!at.ready) throw Refused("no_server")
        val r = Request.Builder().url(at.url + path).header("apikey", at.key).header("Authorization", "Bearer $bearer").method(method, if (method == "GET") null else (body?.toString() ?: "{}").toRequestBody(type)).build()
        Server.http.newCall(r).execute().use { a ->
            val text = a.body?.string().orEmpty()
            if (a.isSuccessful) return@use text
            val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (a.code >= 500) throw Refused("try_again")
            val word = listOf("error", "message", "error_code", "msg").firstNotNullOfOrNull { (o?.get(it) as? JsonPrimitive)?.contentOrNull }
            throw Refused(if (a.code == 401 && path.startsWith("/rest")) "signed_out" else word ?: "try_again")
        }
    }

    /** A pass that is still good, swapped for a fresh one shortly before it runs out. */
    suspend fun token(): String = mutex.withLock {
        val s = session.value ?: throw Refused("signed_out")
        if (s.until - System.currentTimeMillis() > 90_000) return s.access
        try { keep(json.decodeFromString(post("/auth/v1/token?grant_type=refresh_token", buildJsonObject { put("refresh_token", s.refresh) }, at.key)))!!.access }
        catch (e: Refused) { if (e.code == "try_again") throw e; Phone.log("Signed out by the server"); keep(null); throw Refused("signed_out") }
    }

    suspend fun rpc(name: String, args: JsonObjectBuilder.() -> Unit = {}): JsonElement {
        val text = post("/rest/v1/rpc/$name", buildJsonObject(args), token())
        return if (text.isBlank()) JsonNull else json.parseToJsonElement(text)
    }

    /** Puts a small JPEG in your own folder and returns where it is. */
    suspend fun upload(jpeg: ByteArray): String { val me = Social.me?.id ?: throw Refused("signed_out"); val path = "$me/${java.util.UUID.randomUUID()}.jpg"; val t = token()
        withContext(Dispatchers.IO) { Server.http.newCall(Request.Builder().url(at.url + "/storage/v1/object/faces/" + path).header("apikey", at.key).header("Authorization", "Bearer $t").header("cache-control", "max-age=31536000").post(jpeg.toRequestBody("image/jpeg".toMediaType())).build()).execute().use { if (!it.isSuccessful) throw Refused("try_again") } }
        return path }
    suspend fun removeFile(path: String) { val t = token(); withContext(Dispatchers.IO) { runCatching { Server.http.newCall(Request.Builder().url(at.url + "/storage/v1/object/faces/" + path).header("apikey", at.key).header("Authorization", "Bearer $t").delete().build()).execute().close() } } }

    suspend fun get(path: String): String = post(path, null, token(), "GET")

    /** Signs you in and returns a recovery code when there is a new one to write down. */
    suspend fun enter(action: String, args: JsonObjectBuilder.() -> Unit): String? {
        val t = json.decodeFromString<Tokens>(post("/functions/v1/account", buildJsonObject { put("action", action); args() }, at.key)); keep(t); return t.recovery
    }
    suspend fun gifs(words: String, page: Int): Found = json.decodeFromString(post("/functions/v1/gifs", buildJsonObject { put("q", words); put("page", page) }, token()))
    suspend fun relays(): List<Relay> = json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(Relay.serializer()), post("/functions/v1/relays", buildJsonObject {}, token()).let { json.parseToJsonElement(it) })
    suspend fun newCode(): String = json.decodeFromString<Tokens>(post("/functions/v1/account", buildJsonObject { put("action", "new_code") }, token())).recovery ?: throw Refused("try_again")
    suspend fun deleteAccount() { post("/functions/v1/account", buildJsonObject { put("action", "delete") }, token()); keep(null) }
    suspend fun signOut() { runCatching { post("/auth/v1/logout?scope=local", null, token()) }; keep(null) }

    /** Google, Microsoft and so on, but only the ones that are switched on. */
    suspend fun others(): List<String> = runCatching { json.parseToJsonElement(withContext(Dispatchers.IO) {
        Server.http.newCall(Request.Builder().url(at.url + "/auth/v1/settings").header("apikey", at.key).build()).execute().use { it.body!!.string() } }).jsonObject["external"]!!.jsonObject.filter { it.key in listOf("google", "azure", "discord") && it.value.jsonPrimitive.booleanOrNull == true }.keys.sortedBy { listOf("google", "azure", "discord").indexOf(it) } }.getOrDefault(emptyList())

    /** The page to open in the headset's browser. Only this app can finish what it starts, because of the secret it keeps. */
    fun startWith(provider: String): String {
        val secret = Base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) }, FLAGS)
        Server.store.edit().putString("verifier", secret).apply()
        return at.url + "/auth/v1/authorize?provider=$provider&redirect_to=questline%3A%2F%2Fauth&code_challenge=${challenge(secret)}&code_challenge_method=s256" + if (provider == "azure") "&scopes=email" else ""
    }
    fun challenge(secret: String): String = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()), FLAGS)

    suspend fun finish(code: String) {
        val secret = Server.store.getString("verifier", null) ?: throw Refused("try_again")
        keep(json.decodeFromString(post("/auth/v1/token?grant_type=pkce", buildJsonObject { put("auth_code", code); put("code_verifier", secret) }, at.key)))
        Server.store.edit().remove("verifier").apply()
    }

    private const val FLAGS = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

    /** Plain words for whatever went wrong. */
    fun words(e: Throwable): String = when ((e as? Refused)?.code) {
        "no_server" -> "QuestLine's server isn't switched on yet."
        "signed_out" -> "You've been signed out. Sign in again."
        "username_taken" -> "Someone already has that username."
        "bad_username" -> "Usernames are 3 to 20 letters, numbers, dots or underscores."
        "bad_password" -> "Use at least 8 characters."
        "weak_password" -> "That password is too easy to guess. Try a longer one."
        "bad_name" -> "Pick a name with 1 to 32 characters."
        "wrong" -> "That username and password don't match."
        "wrong_code" -> "That recovery code doesn't match this username."
        "too_fast" -> "That's a lot at once. Wait a bit and try again."
        "not_found" -> "Nobody has that username."
        "thats_you" -> "That's you."
        "already_friends" -> "You're already friends."
        "not_friends" -> "You need to be friends first."
        "group_full" -> "A group can have 50 people at most."
        "call_full" -> "This call is full."
        "call_over" -> "That call has ended."
        "name_wait" -> "You can change your display name once every 7 days."
        "username_wait" -> "You can change your username once every 30 days."
        "nobody" -> "Pick at least one friend."
        "needs_plus" -> "That comes with QuestLine Plus."
        "no_invite" -> "That invite doesn't work. Ask for a new one."
        "community_full" -> "That room is full."
        "too_many_communities" -> "You're in as many rooms as you can be. Plus raises that."
        "too_many_channels" -> "A room can have 30 channels."
        "last_channel" -> "A room needs at least one channel."
        "mods_only" -> "Only the people who run this room can post here."
        "too_long" -> "That's too long. Plus lets you write twice as much."
        "still_paying" -> "Your Plus subscription couldn't be stopped just now, so nothing was deleted. Try again in a minute."
        "already_plus" -> "You already have Plus."
        "not_open" -> "QuestLine Plus isn't on sale yet."
        "no_gifs" -> "GIF search isn't switched on yet."
        "not_yours" -> "You aren't in that chat anymore."
        else -> if (e is IOException) "Can't reach the internet. Check the headset's Wi-Fi." else "That didn't work. Try again."
    }
}
