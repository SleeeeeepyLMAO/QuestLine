package app.questline.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.AttributionSource
import android.content.Context
import android.net.LocalSocket
import android.os.ParcelFileDescriptor
import android.os.ParcelUuid
import java.io.Closeable
import java.io.FileDescriptor
import java.io.IOException
import java.lang.reflect.Method
import java.util.UUID

/**
 * The Bluetooth voice channel (SCO) that carries call sound.
 *
 * Android has no public way to open one from the headset side. The Bluetooth service does accept
 * the request, so this asks it directly. BluetoothServerSocket can't be used for it: it waits for
 * a port number that voice channels never send. The sound itself doesn't pass through here, it goes
 * from the Bluetooth chip to the audio chip. Holding the socket open is what keeps the call audio up.
 */
@SuppressLint("PrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
class VoiceLink(private val context: Context, private val adapter: BluetoothAdapter) {

    class Open(private val socket: LocalSocket, private val fd: ParcelFileDescriptor?) : Closeable {
        /** Blocks until the voice channel ends, then says how it ended. */
        fun waitForEnd(): String = try { val b = ByteArray(64); while (socket.inputStream.read(b) >= 0) Unit; "Bluetooth closed it" } catch (e: Exception) { "${e.javaClass.simpleName} ${e.message}" }
        override fun close() {
            runCatching { socket.shutdownInput() }; runCatching { socket.shutdownOutput() }
            runCatching { socket.close() }; runCatching { fd?.close() }
        }
    }

    inner class Listener(private val socket: LocalSocket, private val fd: ParcelFileDescriptor) : Closeable {
        /** Blocks until the phone opens a voice channel. */
        fun accept(): Open {
            val signal = ByteArray(64)
            val n = socket.inputStream.read(signal)
            if (n < 0) throw IOException("voice listener closed")
            val passed = socket.ancillaryFileDescriptors?.firstOrNull() ?: throw IOException("voice channel came without a handle ($n bytes)")
            return Open(wrap(passed), null)
        }
        override fun close() { runCatching { socket.shutdownInput() }; runCatching { socket.close() }; runCatching { fd.close() } }
    }

    fun listen(): Listener {
        val pfd = request("createSocketChannel", null)
        return Listener(wrap(pfd.fileDescriptor), pfd)
    }

    /** The headset opens the voice channel itself, which moves a running call here. */
    fun connect(device: BluetoothDevice): Open {
        val pfd = request("connectSocket", device)
        return Open(wrap(pfd.fileDescriptor), pfd)
    }

    /** Emulator check of the parts that don't need Bluetooth: passes one pipe through another, as the Bluetooth service does. */
    fun selfCheck(): String {
        val pipe = { val a = FileDescriptor(); val b = FileDescriptor(); android.system.Os.socketpair(android.system.OsConstants.AF_UNIX, android.system.OsConstants.SOCK_STREAM, 0, a, b); a to b }
        val outer = pipe(); val inner = pipe()
        val service = wrap(outer.first); val far = wrap(inner.first)
        service.setFileDescriptorsForSend(arrayOf(inner.second)); service.outputStream.write(ByteArray(20))
        val open = Listener(wrap(outer.second), ParcelFileDescriptor.dup(outer.second)).accept()
        android.system.Os.close(inner.second)
        val t = Thread { open.waitForEnd() }.apply { start() }
        Thread.sleep(300); val held = t.isAlive
        far.shutdownOutput(); far.close(); t.join(2000)
        val names = BluetoothAdapter::class.java.declaredMethods.filter { it.name == "getBluetoothService" }.map { it.parameterCount }
        val m = Class.forName("android.bluetooth.IBluetoothSocketManager").methods.filter { it.name in setOf("createSocketChannel", "connectSocket") }.map { x -> x.name + x.parameterTypes.map { it.simpleName } }
        return "stays open=$held, notices the end=${!t.isAlive}, getBluetoothService=$names, $m"
    }

    private fun wrap(fd: FileDescriptor): LocalSocket {
        val c = LocalSocket::class.java
        c.declaredConstructors.firstOrNull { it.parameterTypes.contentEquals(arrayOf(FileDescriptor::class.java)) }   // Android 14 and later
            ?.let { it.isAccessible = true; return it.newInstance(fd) as LocalSocket }
        c.declaredMethods.firstOrNull { it.name == "createConnectedLocalSocket" && it.parameterCount == 1 }           // Android 12 and 13
            ?.let { it.isAccessible = true; return it.invoke(null, fd) as LocalSocket }
        throw IOException("this Horizon OS version can't open the voice channel's socket")
    }

    private fun request(name: String, device: BluetoothDevice?): ParcelFileDescriptor {
        val manager = socketManager()
        val m = manager.javaClass.methods.firstOrNull { it.name == name } ?: throw IOException("$name isn't in this Horizon OS version")
        var ints = 0
        return call(manager, m) { type ->
            when (type) {
                BluetoothDevice::class.java -> device
                Int::class.javaPrimitiveType -> if (ints++ == 0) TYPE_SCO else if (ints == 2) -1 else 0
                String::class.java -> "QuestLine voice"
                ParcelUuid::class.java -> ParcelUuid(UUID(0, 0))
                else -> null
            }
        } as? ParcelFileDescriptor ?: throw IOException("the Bluetooth service said no to $name")
    }

    private fun socketManager(): Any {
        val bt = bluetoothService()
        val m = bt.javaClass.methods.firstOrNull { it.name == "getSocketManager" } ?: throw IOException("no socket manager in this Horizon OS version")
        return call(bt, m) { null } ?: throw IOException("the Bluetooth service gave no socket manager")
    }

    private fun bluetoothService(): Any {
        BluetoothAdapter::class.java.declaredMethods.filter { it.name == "getBluetoothService" }.sortedBy { it.parameterCount }.forEach { m ->
            m.isAccessible = true
            runCatching { m.invoke(adapter, *arrayOfNulls<Any>(m.parameterCount)) }.getOrNull()?.let { return it }
        }
        return BluetoothAdapter::class.java.getDeclaredField("mService").apply { isAccessible = true }.get(adapter)
            ?: throw IOException("Bluetooth is off")
    }

    private fun call(target: Any, m: Method, value: (Class<*>) -> Any?): Any? {
        m.isAccessible = true
        val args = m.parameterTypes.map { t ->
            if (t == AttributionSource::class.java) context.attributionSource
            else value(t) ?: when (t) { Int::class.javaPrimitiveType -> 0; Long::class.javaPrimitiveType -> 0L; Boolean::class.javaPrimitiveType -> false; else -> null }
        }.toTypedArray()
        return try { m.invoke(target, *args) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
    }

    private companion object { const val TYPE_SCO = 2 }
}
