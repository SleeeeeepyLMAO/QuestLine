package app.questline.social

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.OffsetDateTime

fun ms(s: String?): Long = s?.let { runCatching { OffsetDateTime.parse(it.replace(' ', 'T')).toInstant().toEpochMilli() }.getOrElse { _ -> runCatching { Instant.parse(s).toEpochMilli() }.getOrDefault(0) } } ?: 0

@Serializable data class Person(val id: String, val username: String = "", val name: String = "", val color: Int = 0, val seen: String = "", val photo: String? = null, val game: Playing? = null) {
    val letter get() = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
    /** The app checks in once a minute while the headset is awake. */
    fun online(now: Long = System.currentTimeMillis()) = now - ms(seen) < 150_000
}
/** What a friend has open. [pkg] is the app's own id, the same on every headset. */
@Serializable data class Playing(val name: String, val pkg: String, val at: String = "")
@Serializable data class Me(val id: String, val username: String, val name: String, val color: Int = 0, @SerialName("name_free_at") val nameFree: String? = null, @SerialName("username_free_at") val usernameFree: String? = null, val photo: String? = null) { val person get() = Person(id, username, name, color, Instant.now().toString(), photo) }
@Serializable data class Last(val id: String, val body: String, val at: String, val from: String? = null, val kind: String? = null, val gone: Boolean = false) { val words get() = words(body, kind, gone) }
/** What a message says in one line, in a list or a pop-up. */
fun words(body: String, kind: String?, gone: Boolean = false): String = if (gone) "Unsent a message" else body.replace('\n', ' ').ifBlank { when (kind) { "photo" -> "Photo"; "gif" -> "GIF"; "video" -> "Video"; "voice" -> "Voice message"; else -> "" } }
/** A file in a chat. [path] says where it is on the server, and only people in the chat can open it. */
@Serializable data class Media(val kind: String, val path: String, val thumb: String? = null, val w: Int = 0, val h: Int = 0, val seconds: Int = 0)
@Serializable data class Quote(val id: String, val from: String? = null, val body: String = "", val kind: String? = null, val gone: Boolean = false)
@Serializable data class Reaction(val emoji: String, val who: String)
@Serializable data class Talk(val id: String, val group: Boolean = false, val name: String? = null, val owner: String? = null, val at: String = "", val people: List<Person> = emptyList(), val last: Last? = null, val unread: Int = 0,
    val muted: Boolean = false, val pinned: Boolean = false, val reads: Map<String, String>? = null) {
    fun other(me: String?) = people.firstOrNull { it.id != me }
    fun title(me: String?) = if (group) name.orEmpty() else other(me)?.name ?: "Someone who left"
}
@Serializable data class InCall(val state: String, val who: Person)
@Serializable data class CallCard(val id: String, val chat: String, val caller: Person? = null, val started: String = "", val group: String? = null, @SerialName("is_group") val isGroup: Boolean = false, val people: List<InCall> = emptyList()) {
    val here get() = people.filter { it.state == "in" }.map { it.who }
    val title get() = if (isGroup) group.orEmpty() else caller?.name.orEmpty()
}
@Serializable data class PastCall(val id: String, val chat: String, val at: String, val mine: Boolean = false, val state: String = "", val answered: Boolean = false, val seconds: Int? = null)

@Serializable data class World(
    val me: Me? = null, val friends: List<Person> = emptyList(), val asks: List<Person> = emptyList(), val asked: List<Person> = emptyList(), val blocked: List<Person> = emptyList(),
    val chats: List<Talk> = emptyList(), val calls: List<CallCard> = emptyList(), val past: List<PastCall> = emptyList(),
) {
    fun person(id: String?): Person? = id?.let { i -> friends.firstOrNull { it.id == i } ?: chats.firstNotNullOfOrNull { c -> c.people.firstOrNull { it.id == i } } ?: me?.person?.takeIf { it.id == i } }
}

enum class Sent { Going, Yes, No }
data class Note(val id: String, val chat: String, val from: String?, val body: String, val at: Long, val sent: Sent = Sent.Yes, val media: Media? = null, val reply: Quote? = null,
    val reactions: List<Reaction> = emptyList(), val edited: Boolean = false, val gone: Boolean = false,
    /** Yours, still on its way: the file here, and how much of it is there already. */
    val local: java.io.File? = null, val part: Float = 1f,
    /** What you picked, so there's something to see right away. */
    val source: android.net.Uri? = null) {
    val quote get() = Quote(id, from, body.take(140), media?.kind, gone)
}
/** A message the way the server writes it. The sender is an id, or a whole card when it was just sent. */
@Serializable data class Raw(val id: String, val chat: String, val from: kotlinx.serialization.json.JsonElement? = null, val body: String = "", val at: String, val media: Media? = null, val reply: Quote? = null, val reactions: List<Reaction>? = null, val edited: Boolean = false, val gone: Boolean = false) {
    fun note() = Note(id, chat, when (from) { is kotlinx.serialization.json.JsonPrimitive -> from.content; is kotlinx.serialization.json.JsonObject -> (from["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content; else -> null }, body, ms(at), Sent.Yes, media, reply, reactions.orEmpty(), edited, gone)
}
/** Pinned chats first, then the newest. */
fun List<Talk>.inOrder() = sortedWith(compareByDescending<Talk> { it.pinned }.thenByDescending { ms(it.at) })
