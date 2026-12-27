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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

data class Notice(val uid: Long, val app: String, val appName: String, val title: String, val text: String, val time: Long, val canClear: Boolean)
data class Feed(val ready: Boolean = false, val items: List<Notice> = emptyList(), val names: Map<String, String> = emptyMap())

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

    fun start(c: Context, d: BluetoothDevice) = handler.post {
        context = c.applicationContext; phone = d
        if (on) return@post
        on = true
        runCatching { advertise() }.onFailure { Phone.log("Notifications: ${it.message}") }
        // The iPhone may also be reachable directly. This waits quietly in the background.
        if (gatt == null) runCatching { gatt = d.connectGatt(context, true, client, BluetoothDevice.TRANSPORT_LE) }
    }.let { }

    fun stop() { handler.post {
        on = false; live = false
        runCatching { adapter()?.bluetoothLeAdvertiser?.stopAdvertising(adverts) }
        runCatching { server?.close() }; server = null
        runCatching { gatt?.disconnect(); gatt?.close() }; gatt = null
        clearAsks(); ui.update { it.copy(ready = false) }
    } }

    private fun adapter() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun advertise() {
        val m = context.getSystemService(BluetoothManager::class.java)
        server = m.openGattServer(context, object : BluetoothGattServerCallback() {
            override fun onConnectionStateChange(d: BluetoothDevice, status: Int, state: Int) {
                if (state == BluetoothProfile.STATE_CONNECTED) handler.post {
                    if (live || !on) return@post
                    Phone.log("The iPhone answered the notification request")
                    runCatching { gatt?.close() }
                    gatt = d.connectGatt(context, false, client, BluetoothDevice.TRANSPORT_LE)
                }
            }
        })
        val a = m.adapter.bluetoothLeAdvertiser ?: run { Phone.log("Notifications: this headset can't announce itself over Bluetooth LE"); return }
        a.startAdvertising(
            AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setConnectable(true).setTimeout(0).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build(),
            AdvertiseData.Builder().addServiceSolicitationUuid(ParcelUuid(SERVICE)).build(),
            AdvertiseData.Builder().setIncludeDeviceName(true).build(), adverts)
    }

    private val adverts = object : AdvertiseCallback() {
        override fun onStartSuccess(s: AdvertiseSettings) { Phone.log("Asking the iPhone for notifications") }
        override fun onStartFailure(e: Int) { Phone.log("Notifications: announcing failed ($e)") }
    }

    private val client = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) { handler.post {
            if (state == BluetoothProfile.STATE_CONNECTED) { gatt = g; if (!g.requestMtu(247)) g.discoverServices() }
            else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (live) Phone.log("Notifications disconnected")
                live = false; clearAsks(); ui.update { it.copy(ready = false) }
                runCatching { g.close() }; if (gatt === g) gatt = null
                if (on) handler.postDelayed({ if (on && gatt == null) phone?.let { d -> gatt = runCatching { d.connectGatt(context, true, this, BluetoothDevice.TRANSPORT_LE) }.getOrNull() } }, 4000)
            }
        } }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { g.discoverServices() }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { handler.post {
            val s = g.getService(SERVICE)
            if (s == null) Phone.log("Notifications: the iPhone didn't offer them. Turn on Show Notifications for this Quest.")
            else { live = true; listen(g, s.getCharacteristic(DATA)) }
        } }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { handler.post {
            if (status != BluetoothGatt.GATT_SUCCESS) { Phone.log("Notifications: the iPhone refused ($status)"); return@post }
            if (d.characteristic.uuid == DATA) listen(g, g.getService(SERVICE)?.getCharacteristic(SOURCE))
            else { Phone.log("Notifications are connected"); ui.update { it.copy(ready = true) } }
        } }
        @Deprecated("Used before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) { @Suppress("DEPRECATION") val v = c.value?.copyOf() ?: return; handler.post { changed(c.uuid, v) } } }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray) { val copy = v.copyOf(); handler.post { changed(c.uuid, copy) } }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { if (status != BluetoothGatt.GATT_SUCCESS) handler.post { done() } }
    }

    @Suppress("DEPRECATION")
    private fun listen(g: BluetoothGatt, c: BluetoothGattCharacteristic?) {
        c ?: return
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(SWITCH) ?: return
        d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(d)
    }

    private fun changed(id: UUID, v: ByteArray) {
        if (id == SOURCE) {
            val e = Ancs.event(v) ?: return
            if (e.kind == Ancs.Kind.Removed) { events.remove(e.uid); ui.update { f -> f.copy(items = f.items.filter { it.uid != e.uid }) }; Alerts.dropNotice(context, e.uid); return }
            events[e.uid] = e; ask(Ancs.askNotice(e.uid))
        } else if (id == DATA) when (val r = pieces.feed(v)) {
            is Ancs.Notice -> { done(); notice(r) }
            is Pair<*, *> -> { done(); name(r.first as String, r.second as String) }
        }
    }

    /** One question at a time, because the answers carry no other marker of where they end. */
    private fun ask(b: ByteArray) { if (asks.size < 60) asks.addLast(b); next() }
    @Suppress("DEPRECATION")
    private fun next() {
        if (busy) return
        val b = asks.removeFirstOrNull() ?: return
        val g = gatt ?: return; val c = g.getService(SERVICE)?.getCharacteristic(CONTROL) ?: return
        pieces.reset(); busy = true
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; c.value = b
        if (!g.writeCharacteristic(c)) { busy = false; handler.postDelayed({ asks.addFirst(b); next() }, 200); return }
        if (b[0].toInt() == 2) { busy = false; handler.postDelayed({ next() }, 150); return }
        handler.postDelayed(late, 4000)
    }
    private val late = Runnable { done() }
    private fun done() { handler.removeCallbacks(late); busy = false; next() }
    private fun clearAsks() { handler.removeCallbacks(late); asks.clear(); busy = false; pieces.reset(); events.clear() }

    private fun notice(n: Ancs.Notice) {
        val e = events[n.uid] ?: return
        if (e.category == Ancs.INCOMING_CALL) {
            if (n.app.contains("facetime", true)) { val all = n.title + n.subtitle + n.message; Phone.ringingIs(Face(n.title.takeUnless { it.contains("facetime", true) }.orEmpty(), !all.contains("audio", true))) }
            if (Phone.ui.value.connected != null) return   // already ringing through call controls
        }
        val known = ui.value.names[n.app]
        val text = listOf(n.subtitle, n.message).filter { it.isNotBlank() }.joinToString("\n")
        val x = Notice(n.uid, n.app, known ?: n.app.substringAfterLast('.').replaceFirstChar { it.uppercase() }, n.title, text, System.currentTimeMillis(), e.canClear)
        if (known == null) ask(Ancs.askAppName(n.app))
        ui.update { f -> f.copy(items = (listOf(x) + f.items.filter { it.uid != x.uid }).take(100)) }
        if (e.old || e.kind == Ancs.Kind.Changed) return
        // Texts have their own, better pop-up with Reply. This one only steps in if that text never arrives.
        if (n.app == MESSAGES && Texts.ui.value.ready) handler.postDelayed({ if (!Texts.has(n.message)) Alerts.notice(context, x) }, 8000)
        else handler.postDelayed({ Alerts.notice(context, ui.value.items.firstOrNull { it.uid == x.uid } ?: x) }, if (known == null) 700 else 0)
    }

    private fun name(app: String, name: String) = ui.update { f -> f.copy(names = f.names + (app to name), items = f.items.map { if (it.app == app) it.copy(appName = name) else it }) }

    /** Clears it on the iPhone too. */
    fun clear(n: Notice) { ui.update { f -> f.copy(items = f.items.filter { it.uid != n.uid }) }; handler.post { if (live && n.canClear) ask(Ancs.clear(n.uid)); if (::context.isInitialized) Alerts.dropNotice(context, n.uid) } }
}
