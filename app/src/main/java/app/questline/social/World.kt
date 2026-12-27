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
@Serializable data class Last(val id: String, val body: String, val at: String, val from: String? = null)
@Serializable data class Talk(val id: String, val group: Boolean = false, val name: String? = null, val owner: String? = null, val at: String = "", val people: List<Person> = emptyList(), val last: Last? = null, val unread: Int = 0) {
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
data class Note(val id: String, val chat: String, val from: String?, val body: String, val at: Long, val sent: Sent = Sent.Yes)
