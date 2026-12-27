package app.questline.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import app.questline.proto.CallState
import app.questline.proto.HandsFree
import app.questline.proto.Phase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

data class Found(val address: String, val name: String, val paired: Boolean, val phone: Boolean)

/** What kind of FaceTime call is ringing, if the iPhone says it is one. */
data class Face(val name: String, val video: Boolean)

data class Ui(
    val face: Face? = null,
    val bluetoothOn: Boolean = true,
    val devices: List<Found> = emptyList(),
    val searching: Boolean = false,
    val connecting: String? = null,
    val connected: String? = null,
    val problem: String? = null,
    val call: CallState = CallState(),
    val voiceReady: Boolean? = null,
    val voiceOpen: Boolean = false,
    /** The headset dropped the call's sound as soon as it opened. */
    val voiceDropped: Boolean = false,
    val muted: Boolean = false,
    val volume: Int = 2,
    val log: List<String> = emptyList(),
)

/** One phone, its call controls and its voice channel. Lives as long as the app process. */
@SuppressLint("MissingPermission", "StaticFieldLeak")
object Phone {
    val ui = MutableStateFlow(Ui())
    private val GATEWAY: UUID = UUID.fromString("0000111f-0000-1000-8000-00805f9b34fb")
    private val HANDS_FREE: UUID = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")

    private lateinit var context: Context
    val appContext: Context get() = context
    private lateinit var adapter: BluetoothAdapter
    private lateinit var audio: CallAudio
    private lateinit var links: VoiceLink
    private var started = false
    private var record: BluetoothServerSocket? = null
    private var listener: VoiceLink.Listener? = null
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var handsFree: HandsFree? = null
    @Volatile private var voice: VoiceLink.Open? = null
    private var wanted: String? = null   // pairing in progress, connect when it finishes

    @Synchronized fun start(c: Context) {
        if (started) { refresh(); return }
        context = c.applicationContext
        Prefs.load(context); Texts.load(context); Recents.load(context)
        adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: run { fail("This headset reports no Bluetooth."); return }
        started = true
        audio = CallAudio(context.getSystemService(AudioManager::class.java))
        links = VoiceLink(context, adapter)
        context.registerReceiver(events, IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        })
        if (app.questline.BuildConfig.BUILD_TYPE == "emulator") runCatching { log(links.selfCheck()) }.onFailure { log("Self check: $it") }
        audio.stop()   // in case an earlier run ended mid-call
        refresh()
        if (adapter.isEnabled) { open(); again() }
    }

    private val saved get() = context.getSharedPreferences("phone", Context.MODE_PRIVATE)

    /** Picks the last iPhone back up, so you only choose it once. */
    private fun again() {
        if (!Prefs.now.value.autoConnect) return
        val a = saved.getString("last", null) ?: return
        if (runCatching { adapter.getRemoteDevice(a).bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)) connect(a)
    }

    private fun open() {
        // The phone only treats the headset as a hands-free device if it advertises this record.
        if (record == null) thread(name = "record", isDaemon = true) {
            runCatching {
                val r = adapter.listenUsingRfcommWithServiceRecord("Hands-Free unit", HANDS_FREE).also { record = it }
                log("Hands-free record is up")
                while (true) { val s = r.accept(); log("The phone connected to the headset"); if (socket == null) serve(s, s.remoteDevice) else s.close() }
            }.onFailure { log("Hands-free record: ${it.message}"); record = null }
        }
        if (listener == null) thread(name = "voice", isDaemon = true) {
            runCatching {
                val l = links.listen().also { listener = it }
                log("Voice channel is ready"); ui.update { it.copy(voiceReady = true) }
                while (true) voiceUp(l.accept(), "The phone")
            }.onFailure {
                val was = listener; listener = null
                log("Voice channel: ${it.javaClass.simpleName}: ${it.message}")
                if (was == null) ui.update { u -> u.copy(voiceReady = false) }
            }
        }
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            when (i.action) {
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED -> d?.let(::add)
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> ui.update { it.copy(searching = false) }
                BluetoothAdapter.ACTION_STATE_CHANGED -> { refresh(); if (adapter.isEnabled) open() }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    refresh()
                    if (d?.address != wanted) return
                    when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0)) {
                        BluetoothDevice.BOND_BONDED -> { wanted = null; log("Paired"); link(d!!) }
                        BluetoothDevice.BOND_NONE -> { wanted = null; ui.update { it.copy(connecting = null) }; fail("Pairing didn't finish. Accept the pairing request on both the iPhone and the headset.") }
                    }
                }
            }
        }
    }

    private fun describe(d: BluetoothDevice): Found? {
        val name = runCatching { d.name }.getOrNull() ?: return null
        val phone = d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE || name.contains("iphone", true)
        return Found(d.address, name, d.bondState == BluetoothDevice.BOND_BONDED, phone)
    }

    private fun add(d: BluetoothDevice) {
        val f = describe(d) ?: return
        ui.update { u -> u.copy(devices = (u.devices.filter { it.address != f.address } + f).sortedWith(compareBy({ !it.phone }, { !it.paired }, { it.name }))) }
    }

    fun refresh() {
        if (!started) return
        ui.update { it.copy(bluetoothOn = adapter.isEnabled) }
        runCatching { adapter.bondedDevices }.getOrNull()?.forEach(::add)
    }

    fun search() {
        ui.update { it.copy(problem = null) }
        if (runCatching { adapter.startDiscovery() }.getOrDefault(false)) { log("Searching for phones"); ui.update { it.copy(searching = true) } }
        else fail("The headset didn't start a Bluetooth search. Check that Bluetooth is on and QuestLine is allowed to use nearby devices.")
    }

    fun connect(address: String) {
        if (ui.value.connecting != null || socket != null) return
        val d = adapter.getRemoteDevice(address)
        adapter.cancelDiscovery()
        ui.update { it.copy(connecting = describe(d)?.name ?: address, problem = null, searching = false) }
        if (d.bondState == BluetoothDevice.BOND_BONDED) link(d) else {
            wanted = address; log("Asking to pair")
            if (!d.createBond()) { wanted = null; ui.update { it.copy(connecting = null) }; fail("The headset refused to start pairing.") }
        }
    }

    private fun link(d: BluetoothDevice) = thread(name = "link", isDaemon = true) {
        var last: Throwable? = null
        repeat(3) { n ->
            if (socket != null) return@thread
            val s = d.createRfcommSocketToServiceRecord(GATEWAY)
            val done = thread(isDaemon = true) { runCatching { Thread.sleep(20_000); log("No answer in 20 seconds"); s.close() } }
            val r = runCatching { s.connect() }
            done.interrupt()
            if (r.isSuccess) { serve(s, d); return@thread }
            last = r.exceptionOrNull(); runCatching { s.close() }
            log("Connect try ${n + 1}: ${last?.message}")
            Thread.sleep(1500)
        }
        ui.update { it.copy(connecting = null) }
        fail("The iPhone didn't let the headset in. Turn the iPhone's Bluetooth off and on, then try again. (${last?.message})")
    }

    private fun serve(s: BluetoothSocket, d: BluetoothDevice) {
        socket = s
        val name = describe(d)?.name ?: "Phone"
        PhoneService.start(context)
        saved.edit().putString("last", d.address).apply()
        val hf = HandsFree(s.inputStream, s.outputStream, { c ->
            val before = ui.value.call
            ui.update { it.copy(call = c, connected = if (c.ready) name else it.connected, connecting = if (c.ready) null else it.connecting) }
            if (c.ready && !before.ready) { Texts.start(d); Notices.start(context, d) }
            Recents.follow(context, before, c)
            val p = Prefs.now.value
            if (c.phase == Phase.Incoming && p.ring && !p.quiet && !ui.value.voiceOpen) Ringer.start(p.ringVolume) else Ringer.stop()
            if (before.phase != c.phase || before.number != c.number) Alerts.call(context, c)
            if (c.phase == Phase.Idle) ui.update { it.copy(face = null) }
            if (c.phase == Phase.Idle && before.phase != Phase.Idle) { closeVoice(); ui.update { it.copy(voiceDropped = false) } }
        }, ::log)
        handsFree = hf
        thread(name = "hands-free", isDaemon = true) {
            val slow = thread(isDaemon = true) { runCatching { Thread.sleep(15_000); if (!hf.state.ready) { log("The phone stopped replying"); s.close() } } }
            runCatching { hf.run() }
            slow.interrupt(); runCatching { s.close() }
            if (socket === s) {
                Recents.follow(context, hf.state, CallState()); Ringer.stop(); Alerts.call(context, CallState())
                socket = null; handsFree = null; closeVoice(); log("Phone disconnected")
                val ready = hf.state.ready
                ui.update { it.copy(connected = null, connecting = null, call = CallState(), problem = if (ready) null else "The iPhone connected but never finished setting up calls.") }
                if (!Texts.ui.value.ready) PhoneService.stop(context)
            }
        }
    }

    private fun voiceUp(v: VoiceLink.Open, who: String) {
        voice?.close(); voice = v
        log("$who opened the voice channel")
        runCatching { audio.start(); log("Told the audio chip to join the call") }.onFailure { log("Audio chip: ${it.message}") }
        ui.update { it.copy(voiceOpen = true, voiceDropped = false, volume = audio.step, muted = false) }
        val opened = android.os.SystemClock.elapsedRealtime()
        thread(name = "voice-end", isDaemon = true) {
            val why = v.waitForEnd()
            val ms = android.os.SystemClock.elapsedRealtime() - opened
            log("Voice channel ended after $ms ms: $why")
            if (voice === v) { voice = null; voiceDown(); if (ms < 3000) ui.update { it.copy(voiceDropped = true) } }
            v.close()
        }
    }

    private fun voiceDown() { runCatching { audio.stop() }; log("Voice channel closed"); ui.update { it.copy(voiceOpen = false, muted = false) } }

    private fun closeVoice() { val v = voice ?: return; voice = null; v.close(); voiceDown() }

    /** The iPhone's notification says which app is ringing. Plain call controls don't. */
    /** Who is calling, as an address a text can reach. FaceTime sometimes only gives a name. */
    fun caller(u: Ui = ui.value) = u.call.number.ifEmpty { u.face?.name?.let(Texts::resolve).orEmpty() }
    fun canVr(u: Ui = ui.value) = Prefs.now.value.faceTime.isNotEmpty() && Texts.ui.value.ready && caller(u).isNotEmpty()

    fun ringingIs(face: Face) { ui.update { it.copy(face = face) }; if (ui.value.call.phase == Phase.Incoming) Alerts.call(context, ui.value.call) }

    fun answer() { handsFree?.answer() }
    fun hangUp() { if (ui.value.call.phase == Phase.Incoming) Recents.decline(); handsFree?.hangUp() }
    fun key(c: Char) { handsFree?.key(c) }
    fun swap() { handsFree?.swap() }
    fun dial(n: String) { handsFree?.dial(n) }
    fun mute() { val m = !ui.value.muted; audio.mute(m); log(if (m) "Mic muted" else "Mic on"); ui.update { it.copy(muted = m) } }
    fun volume(d: Int) { audio.volume(d); log("Call volume ${CallAudio.LEVELS[audio.step]}"); ui.update { it.copy(volume = audio.step) } }

    /** Moves the call's sound between the headset and the iPhone. */
    fun moveSound() {
        if (voice != null) { closeVoice(); return }
        val d = socket?.remoteDevice ?: return
        thread(isDaemon = true) { runCatching { voiceUp(links.connect(d), "The headset") }.onFailure { log("Voice channel: ${it.message}") } }
    }

    /** Lets go of the call so the iPhone takes its sound back. Texts stay connected. */
    fun talkOnPhone() { log("Handing the call to the iPhone"); runCatching { socket?.close() } }

    fun disconnect() { saved.edit().remove("last").apply(); Texts.stop(); Notices.stop(); runCatching { socket?.close() }; PhoneService.stop(context) }

    private fun fail(s: String) { log(s); ui.update { it.copy(problem = s) } }
    fun log(s: String) {
        android.util.Log.i("QuestLine", s)
        val at = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        ui.update { it.copy(log = (it.log + "$at  $s").takeLast(200)) }
    }
}
