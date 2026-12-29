package app.questline.bt

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import app.questline.proto.Ancs
import app.questline.proto.Hint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

data class Notice(val uid: Long, val app: String, val appName: String, val title: String, val text: String, val time: Long, val canClear: Boolean)
/** How far the notification link has come. */
enum class LinkStep { Off, Calling, Answered, Asking, Hidden, On }
data class Feed(val step: LinkStep = LinkStep.Off, val ready: Boolean = false, val items: List<Notice> = emptyList(), val names: Map<String, String> = emptyMap())

/**
 * Every other iPhone notification. The headset announces over Bluetooth LE that it wants Apple's
 * notification service, the iPhone connects, and the headset reads notifications over that link.
 */
@SuppressLint("MissingPermission", "StaticFieldLeak")
object Notices {
    val ui = MutableStateFlow(Feed())
    private val SERVICE = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
    private val SOURCE = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
    private val CONTROL = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
    private val DATA = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")
    private val SWITCH = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private const val MESSAGES = "com.apple.MobileSMS"

    private val handler by lazy { Handler(HandlerThread("notices").apply { start() }.looper) }
    private lateinit var context: Context
    private var on = false
    private var phone: BluetoothDevice? = null
    private var server: BluetoothGattServer? = null
    private var gatt: BluetoothGatt? = null
    private var live = false
    private val events = HashMap<Long, Ancs.Event>()
    private val asks = ArrayDeque<ByteArray>()
    private var busy = false
    private val pieces = Ancs.Assembler()
    private var tries = 0; private var rounds = 0
    private var asked: ByteArray? = null

    fun start(c: Context, d: BluetoothDevice) = handler.post {
        context = c.applicationContext; phone = d
        if (on) return@post
        on = true; rounds = 0; begin()
    }.let { }

    /** Starts over from nothing, for when a setting changed on the iPhone. */
    fun again() { handler.post { if (phone != null) { on = true; rounds = 0; close(); begin() } } }

    private fun begin() {
        stage(LinkStep.Calling)
        runCatching { advertise() }.onFailure { Phone.log("Notifications: ${it.message}") }
        handler.removeCallbacks(look); handler.post(look)
    }

    private fun stage(s: LinkStep) = ui.update { it.copy(step = s, ready = s == LinkStep.On) }
    private fun isPhone(d: BluetoothDevice) = d.address == phone?.address || runCatching { d.name?.let { it.contains("iphone", true) || it == phone?.name } ?: false }.getOrDefault(false)

    /** Keeps looking for a way in: a link the iPhone already has open first, then a quiet wait for one. */
    private val look: Runnable = object : Runnable {
        override fun run() {
            if (!on || live) return
            val m = context.getSystemService(BluetoothManager::class.java)
            val open = runCatching { (m.getConnectedDevices(BluetoothProfile.GATT) + m.getConnectedDevices(BluetoothProfile.GATT_SERVER)).distinctBy { it.address }.firstOrNull(::isPhone) }.getOrNull()
            if (open != null) { Phone.log("Using the iPhone's open Bluetooth LE link"); runCatching { gatt?.close() }; gatt = connect(open, false) }
            else if (gatt == null) phone?.let { gatt = connect(it, true) }
            if (++rounds % 5 == 0) runCatching { advertise() }
            handler.postDelayed(this, 20_000)
        }
    }

    private fun connect(d: BluetoothDevice, wait: Boolean): BluetoothGatt? = runCatching { d.connectGatt(context, wait, client, BluetoothDevice.TRANSPORT_LE) }.onFailure { Phone.log("Notifications: ${it.message}") }.getOrNull()

    private fun close() {
        live = false; tries = 0; clearAsks(); handler.removeCallbacks(look)
        runCatching { adapter()?.bluetoothLeAdvertiser?.stopAdvertising(adverts) }
        runCatching { server?.close() }; server = null
        runCatching { gatt?.disconnect(); gatt?.close() }; gatt = null
    }

    fun stop() { handler.post { on = false; if (::context.isInitialized) close(); stage(LinkStep.Off) } }

    /** Apple only shares notifications over a paired link. */
    private fun secure(g: BluetoothGatt) { if (g.device.bondState == BluetoothDevice.BOND_NONE) { Phone.log("Pairing the notification link"); runCatching { g.device.createBond() } } }
    private fun denied(status: Int) = status in listOf(3, 5, 8, 15, 137)

    /** Tries the same step again a few times, then drops the link so the iPhone can start fresh. */
    private fun retry(g: BluetoothGatt, step: () -> Unit) {
        if (++tries <= 12) handler.postDelayed({ if (gatt === g && on) step() }, 5000)
        else { Phone.log("Notifications: starting over"); tries = 0; live = false; runCatching { g.disconnect() } }
    }

    private fun adapter() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun advertise() {
        val m = context.getSystemService(BluetoothManager::class.java)
        if (server == null) server = m.openGattServer(context, object : BluetoothGattServerCallback() {
            override fun onConnectionStateChange(d: BluetoothDevice, status: Int, state: Int) {
                if (state == BluetoothProfile.STATE_CONNECTED) handler.post {
                    if (live || !on || (runCatching { d.name }.getOrNull() != null && !isPhone(d))) return@post
                    Phone.log("The iPhone answered the notification request"); stage(LinkStep.Answered)
                    runCatching { gatt?.close() }
                    gatt = connect(d, false)
                }
            }
        })
        val a = m.adapter.bluetoothLeAdvertiser ?: run { Phone.log("Notifications: this headset can't announce itself over Bluetooth LE"); return }
        runCatching { a.stopAdvertising(adverts) }
        a.startAdvertising(
            AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setConnectable(true).setTimeout(0).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build(),
            AdvertiseData.Builder().addServiceSolicitationUuid(ParcelUuid(SERVICE)).build(),
            AdvertiseData.Builder().setIncludeDeviceName(true).build(), adverts)
    }

    private val adverts = object : AdvertiseCallback() {
        override fun onStartSuccess(s: AdvertiseSettings) { Phone.log("Asking the iPhone for notifications") }
        override fun onStartFailure(e: Int) { Phone.log("Notifications: announcing failed ($e)") }
    }

    private val client: BluetoothGattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) { handler.post {
            if (state == BluetoothProfile.STATE_CONNECTED) { gatt = g; tries = 0; stage(LinkStep.Answered); if (!g.requestMtu(247)) g.discoverServices() }
            else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                Phone.log("Notifications disconnected ($status)")
                live = false; clearAsks(); if (on) stage(LinkStep.Calling)
                runCatching { g.close() }; if (gatt === g) gatt = null
                if (on) { handler.removeCallbacks(look); handler.postDelayed(look, 4000) }
            }
        } }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { g.discoverServices() }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { handler.post {
            val s = g.getService(SERVICE)
            if (s == null) {
                if (tries == 0) Phone.log("Notifications: the iPhone is connected but isn't sharing them yet (paired: ${g.device.bondState == BluetoothDevice.BOND_BONDED})")
                stage(LinkStep.Hidden); secure(g)
                retry(g) { runCatching { BluetoothGatt::class.java.getMethod("refresh").invoke(g) }; g.discoverServices() }
            } else { if (!live) Phone.log("Found the iPhone's notifications"); live = true; listen(g, s.getCharacteristic(DATA)) }
        } }
        override fun onServiceChanged(g: BluetoothGatt) { handler.post { if (gatt === g && ui.value.step != LinkStep.On) g.discoverServices() } }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { handler.post {
            if (status != BluetoothGatt.GATT_SUCCESS) { Phone.log("Notifications: the iPhone refused ($status)"); stage(LinkStep.Asking); secure(g); retry(g) { listen(g, d.characteristic) }; return@post }
            if (d.characteristic.uuid == DATA) listen(g, g.getService(SERVICE)?.getCharacteristic(SOURCE))
            // Being connected isn't proof. Only an answer shows that the iPhone allowed it.
            else { stage(LinkStep.Asking); asks.addFirst(Ancs.askAppName(MESSAGES)); next() }
        } }
        @Deprecated("Used before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) { @Suppress("DEPRECATION") val v = c.value?.copyOf() ?: return; handler.post { changed(c.uuid, v) } } }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray) { val copy = v.copyOf(); handler.post { changed(c.uuid, copy) } }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { if (status != BluetoothGatt.GATT_SUCCESS) handler.post {
            if (denied(status)) { Phone.log("Notifications: waiting for you to allow them on the iPhone ($status)"); stage(LinkStep.Asking); secure(g); handler.removeCallbacks(late); handler.postDelayed({ asked?.let(asks::addFirst); busy = false; next() }, 6000) } else done()
        } }
    }

    @Suppress("DEPRECATION")
    private fun listen(g: BluetoothGatt, c: BluetoothGattCharacteristic?) {
        c ?: return
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(SWITCH) ?: return
        d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (!g.writeDescriptor(d)) retry(g) { listen(g, c) }
    }

    private fun changed(id: UUID, v: ByteArray) {
        if (id == SOURCE) {
            val e = Ancs.event(v) ?: return
            if (e.kind == Ancs.Kind.Removed) { events.remove(e.uid); ui.update { f -> f.copy(items = f.items.filter { it.uid != e.uid }) }; Alerts.dropNotice(context, e.uid); return }
            events[e.uid] = e; ask(Ancs.askNotice(e.uid))
        } else if (id == DATA) { if (ui.value.step != LinkStep.On) { Phone.log("Notifications are connected"); tries = 0; stage(LinkStep.On) }; when (val r = pieces.feed(v)) {
            is Ancs.Notice -> { done(); notice(r) }
            is Pair<*, *> -> { done(); name(r.first as String, r.second as String) }
        } }
    }

    /** One question at a time, because the answers carry no other marker of where they end. */
    private fun ask(b: ByteArray) { if (asks.size < 60) asks.addLast(b); next() }
    @Suppress("DEPRECATION")
    private fun next() {
        if (busy) return
        val b = asks.removeFirstOrNull() ?: return
        val g = gatt ?: return; val c = g.getService(SERVICE)?.getCharacteristic(CONTROL) ?: return
        pieces.reset(); busy = true; asked = b
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; c.value = b
        if (!g.writeCharacteristic(c)) { busy = false; handler.postDelayed({ asks.addFirst(b); next() }, 200); return }
        if (b[0].toInt() == 2) { busy = false; handler.postDelayed({ next() }, 150); return }
        handler.postDelayed(late, 4000)
    }
    private val late: Runnable = Runnable { if (live && ui.value.step != LinkStep.On) asks.addFirst(Ancs.askAppName(MESSAGES)); done() }
    private fun done() { handler.removeCallbacks(late); busy = false; next() }
    private fun clearAsks() { handler.removeCallbacks(late); asks.clear(); busy = false; pieces.reset(); events.clear() }

    private fun notice(n: Ancs.Notice) {
        val e = events[n.uid] ?: return
        if (e.category == Ancs.INCOMING_CALL) {
            if (n.app.contains("facetime", true)) { val all = n.title + n.subtitle + n.message; Phone.ringingIs(Face(n.title.takeUnless { it.contains("facetime", true) }.orEmpty(), !all.contains("audio", true))) }
            if (Phone.ui.value.connected != null) return   // already ringing through call controls
        }
        val at = if (n.date.length >= 15) Texts.stamp(n.date) else System.currentTimeMillis()
        if (n.app == MESSAGES) Texts.hint(Hint(n.uid, n.title, n.subtitle, n.message, at, e.old, System.currentTimeMillis()))
        // Group texts are switched off, so they don't show up as a notification either.
        if (n.app == MESSAGES && n.subtitle.isNotBlank() && !Prefs.now.value.groups) return
        val known = ui.value.names[n.app]
        val text = listOf(n.subtitle, n.message).filter { it.isNotBlank() }.joinToString("\n")
        val x = Notice(n.uid, n.app, known ?: n.app.substringAfterLast('.').replaceFirstChar { it.uppercase() }, n.title, text, at, e.canClear)
        if (known == null) ask(Ancs.askAppName(n.app))
        ui.update { f -> f.copy(items = (listOf(x) + f.items.filter { it.uid != x.uid }).sortedByDescending { it.time }.take(100)) }
        if (e.old || e.kind == Ancs.Kind.Changed) return
        // Texts have their own, better pop-up with Reply. This one only steps in if that text never arrives.
        if (n.app == MESSAGES && Texts.ui.value.ready) handler.postDelayed({ if (!Texts.has(n.message)) Alerts.notice(context, x) }, 10_000)
        else handler.postDelayed({ Alerts.notice(context, ui.value.items.firstOrNull { it.uid == x.uid } ?: x) }, if (known == null) 700 else 0)
    }

    private fun name(app: String, name: String) = ui.update { f -> f.copy(names = f.names + (app to name), items = f.items.map { if (it.app == app) it.copy(appName = name) else it }) }

    /** Clears it on the iPhone too. */
    fun clear(n: Notice) { ui.update { f -> f.copy(items = f.items.filter { it.uid != n.uid }) }; handler.post { if (live && n.canClear) ask(Ancs.clear(n.uid)); if (::context.isInitialized) Alerts.dropNotice(context, n.uid) } }
}
