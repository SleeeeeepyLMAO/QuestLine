package app.questline.ui

import app.questline.bt.*
import app.questline.proto.CallState
import app.questline.proto.Phase

/** Pretend data for looking at screens on an emulator, which has no Bluetooth. Not in the headset build. */
object Demo {
    fun tab(d: String) = when (d) { "ring", "face", "setup", "call", "drop", "idle", "link", "linklive" -> Tab.Calls; "settings" -> Tab.Settings; "contacts" -> Tab.Contacts; "notices", "nolink" -> Tab.Notifications; else -> Tab.Messages }

    fun phone(d: String, u: Ui): Ui {
        val base = u.copy(bluetoothOn = true, voiceReady = true, log = List(30) { "20:01:0${it % 10}  < +CIEV: 2,1" })
        val on = base.copy(connected = "My iPhone", call = CallState(ready = true, carrier = "T-Mobile", battery = 4))
        return when (d) {
            "find" -> base.copy(devices = listOf(Found("1", "My iPhone", false, true), Found("2", "Living room TV", false, false)))
            "join" -> base.copy(connecting = "My iPhone")
            "ring" -> on.copy(call = on.call.copy(phase = Phase.Incoming, number = "+1 555 123 4567"))
            "face" -> on.copy(face = Face("Jake", true), call = on.call.copy(phase = Phase.Incoming, number = "+1 555 987 6543"))
            "call" -> on.copy(voiceOpen = true, call = on.call.copy(phase = Phase.Active, number = "+1 555 123 4567"))
            "drop" -> on.copy(voiceDropped = true, call = on.call.copy(phase = Phase.Active, number = "+1 555 123 4567"))
            else -> on
        }
    }

    fun texts(d: String, i: Inbox): Inbox {
        val now = System.currentTimeMillis(); val m = 60_000L
        val a = Chat("5551234567", "+15551234567", "Mom", listOf(
            Msg("1", "Are you in VR again?", now - 9 * m, Delivery.Received), Msg("2", "Maybe", now - 8 * m, Delivery.Sent),
            Msg("3", "Dinner is in 20 minutes, can you set the table before you start another round?", now - 5 * m, Delivery.Received),
            Msg("4", "On my way", now - 4 * m, Delivery.Sent), Msg("5", "Thank you ❤️", now - m, Delivery.Received)))
        val b = Chat("5559876543", "+15559876543", "Jake", listOf(Msg("6", "yo hop on", now - 70 * m, Delivery.Received)), 2)
        val c = Chat("262966", "262966", "", listOf(Msg("7", "Your package was delivered to the front door.", now - 3000 * m, Delivery.Received)))
        val g = Chat("g:Game night", "", "Game night", listOf(Msg("20", "who's on tonight", now - 32 * m, Delivery.Received, from = "Jake", fromAddress = "+15559876543"), Msg("21", "me after 8", now - 30 * m, Delivery.Received, from = "Maya Lopez"), Msg("22", "bring the good headset this time", now - 29 * m, Delivery.Received, from = "Maya Lopez"), Msg("23", "I'm already in VR", now - 20 * m, Delivery.Sent)), 0, true, listOf(Member("Jake", "+15559876543"), Member("Maya Lopez", if (d == "group") "+15550001111" else "")), d == "group")
        if (d == "group" || d == "people") return i.copy(ready = true, chats = listOf(a, g, b, c), open = g.key, book = listOf(Book("Jake", "+15559876543"), Book("Maya Lopez", "+15550001111")))
        if (d == "contacts") return i.copy(ready = true, chats = listOf(a), book = listOf("Aunt Rosa", "Ben Carter", "Bianca", "Coach Dan", "Dad", "Dentist", "Ella Park", "Jake", "Maya Lopez", "Mom", "Nina", "Sam Reed", "Tyler").flatMapIndexed { n, x -> listOf(Book(x, "+1555010${1000 + n}")) + if (x == "Mom") listOf(Book(x, "mom@icloud.com")) else emptyList() })
        return when (d) {
            "empty" -> i.copy(problem = "Your iPhone hasn't let QuestLine see texts yet.", chats = emptyList())
            "find", "join" -> Inbox()
            "facetime" -> i.copy(ready = true, chats = listOf(a.copy(messages = a.messages.dropLast(2) + Msg("9", "https://facetime.apple.com/join#v=1&p=abc&k=def", now, Delivery.Received)), b, c), open = a.key)
            "chat" -> i.copy(ready = true, chats = listOf(a, b, c), open = a.key, book = listOf(Book("Jake", "+15559876543"), Book("Mom", "+15551234567")))
            else -> i.copy(ready = true, chats = listOf(a, b, c), book = listOf(Book("Jake", "+15559876543"), Book("Mom", "+15551234567")))
        }
    }

    fun link(d: String) = if (d == "linklive") app.questline.call.LinkState(app.questline.call.Stage.Live, "", "Jake", System.currentTimeMillis() - 65_000, sharing = true) else app.questline.call.LinkState(app.questline.call.Stage.Waiting, app.questline.call.Link.PAGE + "#abcd2345efgh67", "Jake")

    fun feed(d: String): Feed { val now = System.currentTimeMillis(); return if (d == "empty" || d == "nolink") Feed(LinkStep.Hidden) else Feed(LinkStep.On, true, listOf(
        Notice(1, "com.burbn.instagram", "Instagram", "jake.exe", "liked your reel", now - 60_000, true),
        Notice(2, "com.hammerandchisel.discord", "Discord", "#vr-night", "maya: we're starting in 10, who's in?", now - 400_000, true),
        Notice(3, "com.apple.mobilecal", "Calendar", "Dentist", "Tomorrow at 9:30 AM", now - 4_000_000, true))) }
    fun past(): List<Past> { val now = System.currentTimeMillis(); return listOf(Past("+15551234567", now - 900_000, false, 0, false), Past("+15559876543", now - 7_000_000, true, 754, true), Past("+15550102030", now - 90_000_000, false, 63, true)) }
}
