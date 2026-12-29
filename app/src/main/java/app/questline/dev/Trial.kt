package app.questline.dev

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import app.questline.Do
import app.questline.MainActivity
import app.questline.bt.Phone
import app.questline.net.Api
import app.questline.net.Draft
import app.questline.net.Files
import app.questline.net.Relays
import app.questline.net.Server
import app.questline.net.Line
import app.questline.net.Refused
import app.questline.social.*
import app.questline.talk.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.nio.ByteOrder

/** Something only you can tell. */
enum class Ask(val text: String, val check: Check, val no: String) {
    Heard("Did you hear the bot talk?", Check.Speaker, "You didn't hear it"),
    Popup("Did a pop-up show while you were in the game?", Check.Popup, "It didn't show"),
    Card("Could you read the call card over the game?", Check.Mini, "You couldn't read the card"),
    Play("Could you still play while the card was there?", Check.Mini, "The game stopped listening to your controllers"),
}
data class TrialUi(val on: Boolean = false, val step: String = "", val at: Int = 0, val of: Int = 1, val asks: List<Ask> = emptyList(), val sent: String? = null)

/** Runs every test, one after another. One that fails doesn't stop the rest. */
@SuppressLint("StaticFieldLeak")
object Trial {
    val ui = MutableStateFlow(TrialUi())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    /** The emulator on a PC without a graphics card needs far longer than a headset. */
    private val SLOW = if (app.questline.BuildConfig.BUILD_TYPE == "emulator") 8 else 1
    private const val STEPS = 18

    private suspend fun until(ms: Long, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms * SLOW; while (System.currentTimeMillis() < end) { if (ok()) return true; delay(50) }; return ok() }
    private var disk: Context? = null
    private suspend fun step(text: String, vararg checks: Check, what: suspend () -> Unit) {
        ui.update { it.copy(step = text, at = it.at + 1) }; Phone.log("Test: $text")
        if (!app.questline.net.Line.up.value) { ui.update { it.copy(step = "Waiting for the internet to come back") }; until(60_000) { app.questline.net.Line.up.value }; ui.update { it.copy(step = text) } }
        val why = try { what(); "It didn't work in time" } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is Refused) Api.words(e) else e.message ?: e.javaClass.simpleName }.let { if (app.questline.net.Line.up.value) it else "The headset lost internet during this one" }
        checks.forEach { if (Checks.done.value[it] == null && Checks.failed.value[it] == null) Checks.fail(it, why) }; disk?.let(::keep)
    }
    private fun live() = Room.ui.value.guests.any { it.live }
    private suspend fun ring(chat: String, name: String): Boolean { Room.start(chat, name); return until(25_000) { live() } }
    private suspend fun over() { Room.hangUp(); until(8000) { Bots.ui.value.inCall == 0 }; delay(1200) }

    /** Plays a sentence into the call in place of your mic. Returns how long it takes. */
    private fun talk(c: Context): Long { val all = Studio.sample(c); val s = all.copyOf(minOf(all.size, 48_000 * 2)); var at = 0
        Room.stand = { channels, rate, b -> val o = b.duplicate().order(ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer(); val n = o.remaining() / channels; val want = (n.toLong() * 48_000 / rate).toInt()
            val part = ShortArray(want) { s.getOrElse(at + it) { 0 } }; at += want; val out = resample(part, 48_000, rate, n); for (i in 0 until n) repeat(channels) { k -> o.put(i * channels + k, out[i]) } }
        return s.size / 48L }

    fun stop() { job?.cancel(); job = null; Room.stand = null; Bots.relay.value = false; if (ui.value.on) Room.hangUp(); ui.value = TrialUi() }

    fun start(c: Context) {
        if (ui.value.on) return; val app = c.applicationContext; disk = app; Checks.reset(); ui.value = TrialUi(on = true, of = STEPS)
        job = scope.launch { try { run(app) } finally { Room.stand = null; Bots.relay.value = false; ui.update { it.copy(on = false, step = "") } }; send(app) }
    }

    private suspend fun run(c: Context) {
        if (Room.ui.value.on) over()
        var t = 0L; fun took() = "${System.currentTimeMillis() - t} ms"
        step("Asking the server", Check.Server) { t = System.currentTimeMillis(); Api.rpc("home"); Checks.pass(Check.Server, took()) }
        step("Checking the live connection", Check.Live) { if (until(12_000) { "user:${Social.me?.id}" in Line.hears.value }) Checks.pass(Check.Live) else throw Exception(if (Line.up.value) "Connected, but nothing gets through" else "Not connected") }
        step("The bot asks to be your friend", Check.Friend) {
            Bots.need(1, false); val b = Bots.lead() ?: return@step; if (!until(20_000) { b.ready }) throw Exception("The bot can't connect")
            if (Social.world.value.friends.any { it.id == b.me.id }) { Api.rpc("remove_friend") { put("person", b.me.id) }; Social.refresh(); until(6000) { Social.world.value.friends.none { it.id == b.me.id } } }
            b.befriend(); if (!until(12_000) { Social.world.value.asks.any { it.id == b.me.id } }) throw Exception("Its request didn't arrive")
            delay(1200); Api.rpc("answer_friend") { put("person", b.me.id); put("yes", true) }; Social.refresh(); if (until(8000) { Social.world.value.friends.any { it.id == b.me.id } }) Checks.pass(Check.Friend, "It asked, and was accepted") else throw Exception("Accepting didn't work") }
        Bots.need(1); val b = Bots.lead() ?: return; val chat = Social.dm(b.me.person()) ?: throw Refused("try_again")
        step("The bot texts you", Check.TextIn) { t = System.currentTimeMillis(); val hi = "Test at ${t % 1_000_000}"; b.text(hi); if (until(10_000) { Social.world.value.chats.firstOrNull { it.id == chat }?.last?.body == hi }) Checks.pass(Check.TextIn, took()) }
        step("You text the bot", Check.TextOut) { t = System.currentTimeMillis(); b.heardText = 0; Social.send(chat, "Hello bot"); if (until(10_000) { b.heardText > 0 }) Checks.pass(Check.TextOut, took()) }
        step("You send the bot a photo and a GIF", Check.Photo, Check.React) {
            val f = Files.work("test.png"); withContext(Dispatchers.IO) { val b = android.graphics.Bitmap.createBitmap(1600, 900, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).apply { drawColor(0xFF22304F.toInt()); drawCircle(800f, 450f, 260f, android.graphics.Paint(1).apply { color = 0xFF7AA2FF.toInt() }) }; f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
            fun of(kind: String) = Social.notes.value[chat]?.lastOrNull { it.from == Social.me?.id && it.media?.kind == kind }
            Social.send(chat, listOf(Draft("photo", android.net.Uri.fromFile(f), 1600, 900, 0, f)), "Test photo")
            if (!until(25_000) { of("photo")?.sent != Sent.Going }) throw Exception("The photo never finished sending"); if (of("photo")?.sent != Sent.Yes) throw Exception(Social.problem.value ?: "The photo didn't send")
            if (!until(12_000) { Checks.done.value[Check.Photo] != null }) throw Exception("The bot couldn't open it")
            if (until(8000) { of("photo")?.reactions?.isNotEmpty() == true }) Checks.pass(Check.React, "It reacted to your photo") else Checks.fail(Check.React, "Its reaction didn't arrive")
            app.questline.home.Pack.all(c).firstOrNull()?.let { g -> Social.send(chat, listOf(Draft("gif", android.net.Uri.fromFile(g), 320, 320, 0, g))); if (!until(20_000) { of("gif")?.reactions?.isNotEmpty() == true }) { Checks.done.update { it - Check.Photo }; Checks.fail(Check.Photo, "The photo worked, but the GIF didn't") } else Checks.pass(Check.Photo, "It opened your photo and your GIF") }
        }
        step("The bot starts a game", Check.TheirGame) { b.play(false); delay(300); b.play(true); until(10_000) { Social.world.value.friends.firstOrNull { it.id == b.me.id }?.game != null } }
        step("The bot calls you", Check.CallIn) { b.ring(); if (!until(12_000) { Social.ringing.value != null }) throw Exception("It didn't ring"); delay(1500); Social.ringing.value?.let { Room.join(it) }; if (!until(25_000) { live() }) throw Exception("It rang, but didn't connect"); Checks.pass(Check.CallIn, "It rang and connected"); delay(1000); over() }
        val am = c.getSystemService(android.media.AudioManager::class.java); val music = android.media.AudioManager.STREAM_MUSIC; val loud = am.getStreamVolume(music); val want = am.getStreamMaxVolume(music) * 6 / 10
        // A quiet headset would look like a silent bot. Your own volume comes back after this part.
        if (loud < want) runCatching { am.setStreamVolume(music, want, 0) }
        step("You call the bot. Listen for it", Check.CallOut) { if (!ring(chat, b.me.name)) throw Exception(Room.ui.value.problem ?: "Didn't connect in 25 s"); Checks.pass(Check.CallOut)
            // One call is enough for sound, muting and both pictures.
            if (!until(9000) { Watching.voice }) Checks.fail(Check.Speaker, "No sound arrived from the bot") else Checks.pass(Check.Speaker, "Its voice arrives") }
        step("Talking to the bot", Check.Mic, Check.Mute) {
            if (!live()) throw Exception("There was no call"); until(12_000) { !Studio.parrot.speaking }; delay(1200)
            if (Room.ui.value.muted) Room.mute()
            var mic = 0f; for (i in 1..20) { mic = maxOf(mic, Room.raw); if (mic > 0f && !Room.ui.value.micTaken) break; delay(500) }
            val before = Studio.parrot.repeats; val ms = talk(c); val heard = until(ms + 6000) { Studio.parrot.repeats > before }; Room.stand = null
            if (!heard) Checks.fail(Check.Mic, "Nothing you said arrived") else if (mic == 0f) Checks.fail(Check.Mic, Games.now.value?.let { "${it.name} is holding the mic. Close it and try again" } ?: "Quest gives QuestLine silence. Check that the mic isn't muted in Quick Settings") else Checks.pass(Check.Mic, "It heard you and said it back")
            until(8000) { !Studio.parrot.speaking }; delay(1200)
            if (!Room.ui.value.muted) Room.mute(); delay(900); Studio.parrot.peak = 0f; delay(talk(c) * SLOW + 500); val leak = Studio.parrot.peak; Room.stand = null; Room.mute()
            if (!heard) Checks.fail(Check.Mute, "Can't tell, it didn't hear you either way") else if (leak > 0.03f) Checks.fail(Check.Mute, "Your voice got through") else Checks.pass(Check.Mute, "It heard nothing") }
        if (loud < want) runCatching { am.setStreamVolume(music, loud, 0) }
        step("The bot shares its screen", Check.See) { if (!live()) throw Exception("There was no call"); b.share(true); until(15_000) { Checks.done.value[Check.See] != null }; delay(1500); b.share(false) }
        step("Your turn: let Quest share your screen", Check.Share) { if (!live()) throw Exception("There was no call"); Do.run(c, "share"); if (!until(45_000) { Room.ui.value.sharing }) throw Exception("Sharing wasn't allowed"); if (!until(15_000) { Checks.done.value[Check.Share] != null }) throw Exception("The bot got no picture"); delay(7000); Room.stopSharing(); delay(1500) }
        over()
        step("Calling again and again", Check.Again) { for (i in 1..3) { if (!ring(chat, b.me.name)) { over(); throw Exception("Call $i after the first didn't connect") }; if (i == 1 && !until(9000) { Watching.voice }) { over(); throw Exception("The bot was silent in the next call") }; delay(500); over() }; Checks.pass(Check.Again, "Five in a row") }
        step("Calling the long way", Check.Relay) { Relays.fresh(); if (Relays.now.isEmpty() && Server.now.value.relays.isEmpty()) throw Exception("No relay is set up yet. Only needed on strict Wi-Fi"); Bots.relay.value = true; val ok = ring(chat, b.me.name); if (ok) until(12_000) { Bots.ui.value.route.startsWith("through") }; val r = Bots.ui.value.route; Bots.relay.value = false; over(); if (ok) Checks.pass(Check.Relay, r.substringAfter(", ").ifEmpty { "Connected" }) else throw Exception("The relay didn't connect") }
        step("Group call with three bots", Check.Group) { Room.start(Bots.group(), "Bot group"); until(35_000) { Room.ui.value.guests.count { it.live } >= 3 }; val n = Room.ui.value.guests.count { it.live }; delay(1500); over(); if (n < 3) { Checks.done.update { it - Check.Group }; throw Exception("$n of 3 bots connected") } else Checks.pass(Check.Group, "4 people") }
        step("A room with the bot", Check.Community, Check.VoiceRoom) {
            val id = Api.rpc("make_community") { put("name", "Test ${System.currentTimeMillis() % 10_000}") }.jsonPrimitive.content
            try { Social.refresh(); if (!until(8000) { Social.world.value.communities.any { it.id == id } }) throw Exception("It didn't show up"); val k = Social.world.value.communities.first { it.id == id }; val hall = k.channels.first { it.kind == "text" && !it.mods }; val room = k.channels.first { it.kind == "voice" }
                b.rpc("join_community") { put("code", k.invite) }; b.rpc("send_note") { put("id", java.util.UUID.randomUUID().toString()); put("chat", hall.id); put("body", "Hello from the bot") }
                if (until(10_000) { (Social.world.value.home(hall.id)?.channels?.first { it.id == hall.id }?.unread ?: 0) > 0 }) Checks.pass(Check.Community, "The bot joined and wrote in it") else throw Exception("The bot's message didn't arrive")
                Room.enterVoice(room.id, room.name); if (!until(12_000) { Room.ui.value.call != null }) throw Exception(Room.ui.value.problem ?: "The voice channel didn't open"); if (until(8000) { Social.world.value.home(room.id)?.channels?.first { it.id == room.id }?.voice?.people?.isNotEmpty() == true }) Checks.pass(Check.VoiceRoom, "It stays open with one person") else throw Exception("Nobody showed up in it")
            } finally { over(); runCatching { Api.rpc("delete_community") { put("community", id) } }; Social.refresh() } }
        step("Game pictures from Meta's store", Check.Art) { val g = app.questline.net.StoreArt; if (until(50_000) { g.of("com.AnotherAxiom.GorillaTag", "Gorilla Tag") != null }) Checks.pass(Check.Art, "Gorilla Tag's picture arrived") else throw Exception("No picture. The log says why") }
        if (Social.me?.photo != null) Checks.pass(Check.Picture)
        game(c, b)
    }

    /** The last one leaves the app, so it comes at the end. */
    private suspend fun game(c: Context, b: Bot) {
        val all = Games.mine.value; val g = all.firstOrNull { "gorilla" in it.name.lowercase() } ?: all.firstOrNull { "beat saber" in it.name.lowercase() || "gilla" in it.name.lowercase() } ?: all.firstOrNull()
        if (g == null) { ui.update { it.copy(at = STEPS) }; return }
        for (i in 6 downTo 1) { ui.update { it.copy(step = "Opening ${g.name} in $i. Keep playing, QuestLine comes back by itself", at = STEPS - 1) }; delay(1000) }
        step("In ${g.name}", Check.MyGame) {
            val chat = Social.dm(b.me.person()); if (chat != null) Room.start(chat, b.me.name)
            until(20_000) { live() }; if (!Games.open(c, g.pkg)) throw Exception("${g.name} didn't open")
            delay(18_000); if (!Games.allowed(c) && !app.questline.BuildConfig.STORE && Checks.done.value[Check.MyGame] == null) Checks.fail(Check.MyGame, "Turn on usage access under You, Games") else until(8000) { Checks.done.value[Check.MyGame] != null }
            b.text("Pop-up 1 of 2. This is part of the test."); delay(9000); b.text("Pop-up 2 of 2. Look for the card in a moment."); delay(8000)
            val card = Keep.canOverlay(c); if (card) { Keep.card(true); delay(12_000); Over.hide() }
            Room.hangUp()
            runCatching { c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
            ui.update { it.copy(asks = listOfNotNull(Ask.Heard, Ask.Popup, Ask.Card.takeIf { card }, Ask.Play.takeIf { card })) }
        }
    }

    fun answer(c: Context, a: Ask, yes: Boolean) {
        ui.update { it.copy(asks = it.asks - a) }
        if (!yes) Checks.fail(a.check, a.no).also { Checks.done.update { d -> d - a.check } } else if (Checks.failed.value[a.check] == null) Checks.pass(a.check, "You said yes")
        if (ui.value.asks.isEmpty()) scope.launch { send(c) }
    }

    /** Puts the report on the server, so nobody has to copy it out of a headset. */
    suspend fun send(c: Context) { ui.update { it.copy(sent = "Sending the report") }; keep(c)
        val r = runCatching { Api.rpc("send_report") { put("body", (runCatching { Checks.report(c) }.getOrElse { "The report itself broke: $it" }).take(18_000)) } }; if (r.isSuccess) file(c).delete()
        ui.update { it.copy(sent = if (r.isSuccess) "Report sent" else "The report didn't send, so it's saved and goes out by itself later: " + Api.words(r.exceptionOrNull() as? Exception ?: Exception())) } }
    private fun file(c: Context) = java.io.File(c.filesDir, "report.txt")
    /** Quest closes apps to make room for a game. What the tests found so far is on disk, so it isn't lost with the app. */
    private fun keep(c: Context) { runCatching { file(c).writeText(Checks.report(c)) } }
    fun leftover(c: Context) { scope.launch { delay(6000); val f = file(c); if (ui.value.on || !f.exists()) return@launch; val s = runCatching { f.readText() }.getOrDefault(""); if (s.isBlank()) { f.delete(); return@launch }
        for (i in 1..5) { if (ui.value.on) return@launch; if (runCatching { Api.rpc("send_report") { put("body", ("Sent after a restart\n$s").take(18_000)) } }.isSuccess) { f.delete(); Phone.log("The last test report went out now"); return@launch }; delay(20_000L * i) } } }
    fun report(c: Context) { scope.launch { send(c) } }
}
