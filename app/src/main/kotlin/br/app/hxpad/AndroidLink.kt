package br.app.hxpad

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import br.app.hxpad.core.Link
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Wire
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The unit's vendor interface (interface 0: one bulk OUT and one bulk IN endpoint) through Android's USB host. */
class AndroidLink(private val manager: UsbManager, private val device: UsbDevice) : Link {
    private val connection: UsbDeviceConnection
    private val iface: UsbInterface
    private val input: UsbEndpoint
    private val output: UsbEndpoint
    override val mtu: Int
    private val inbound = LinkedBlockingQueue<ByteArray>()
    @Volatile private var closed = false
    @Volatile private var failed = false
    private val reader: Thread
    /** held by a wake, so that the connection is not closed under it */
    private val waking = Any()
    /** the bus was looked at once after a failure: what follows on this link fails without waiting again */
    @Volatile private var looked = false

    init {
        iface = (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { i ->
            i.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC && i.endpointCount == 2 &&
                (0 until 2).all { i.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        } ?: throw ProtocolException("this device has no HX message interface")
        val ends = (0 until 2).map { iface.getEndpoint(it) }
        input = ends.first { it.direction == UsbConstants.USB_DIR_IN }
        output = ends.first { it.direction == UsbConstants.USB_DIR_OUT }
        mtu = input.maxPacketSize
        connection = manager.openDevice(device) ?: throw notOpened("the device could not be opened")
        if (!connection.claimInterface(iface, true)) {
            connection.close()
            throw notOpened("the HX message interface is taken")
        }
        reader = thread(name = "hx-usb-in") { receive() }
        val end = System.currentTimeMillis() + 500      // stale inbound data, as Line 6 Updater discards it
        // nobody has this object yet to close it: a unit that leaves now would keep the connection open
        try { while (System.currentTimeMillis() < end) read(100) } catch (e: Exception) { close(); throw e }
    }

    /**
     * Every IN transfer, in order. A bulkTransfer with a timeout throws away what arrives as the timeout runs out (seen as a
     * sequence gap after a preset change), so one request is always queued and waited on without a timeout, on its own thread.
     */
    private fun receive() {
        val request = UsbRequest()
        if (!request.initialize(connection, input)) { failed = true; return }
        try {
            val buf = ByteBuffer.allocate(mtu)
            while (!closed) {
                buf.clear()
                if (!request.queue(buf)) break
                if (connection.requestWait() !== request) break       // null: the connection is gone
                val n = buf.position()
                if (n > 0) inbound += ByteArray(n).also { buf.flip(); buf.get(it) }
            }
        } catch (e: Exception) {
            // the unit went away, or the connection was closed under the wait
        } finally {
            if (!closed) failed = true
            runCatching { request.close() }
        }
    }

    override fun write(data: ByteArray) {
        val n = connection.bulkTransfer(output, data, data.size, 5000)
        if (n != data.size) throw lost("bulk OUT failed ($n of ${data.size})")
    }

    override fun read(timeoutMs: Int): ByteArray {
        if (failed && inbound.isEmpty()) throw lost("the unit stopped answering on USB")
        return inbound.poll(maxOf(timeoutMs, 1).toLong(), TimeUnit.MILLISECONDS) ?: ByteArray(0)
    }

    override fun wake(): Boolean = synchronized(waking) {
        closed || !manager.deviceList.containsKey(device.deviceName) ||
            connection.controlTransfer(UsbConstants.USB_DIR_IN, 0, 0, 0, ByteArray(2), 2, Wire.WAKE_TIMEOUT_MS) >= 0
    }

    private fun lost(what: String) = lost(what, if (looked) 0 else LOOK_MS) { manager.deviceList.containsKey(device.deviceName) }.also { looked = true }
    // the unit gone in the moment it was opened; with it there, the reason is the one said
    private fun notOpened(what: String) = lost(what).let { if (it.limit == ProtocolException.Limit.GONE) it else ProtocolException(what) }

    override fun close() {
        closed = true
        synchronized(waking) {
            runCatching { connection.releaseInterface(iface) }
            runCatching { connection.close() }
        }
    }

    companion object {
        const val LINE6 = 0x0E41
        private const val LOOK_MS = 1500L
        val UNITS = setOf(0x4246, 0x4253)       // HX Stomp, HX Stomp XL

        /**
         * A transfer that failed: with the unit off the cable it is gone, and Android's own word of that may come a moment after the
         * failure; with it still there it did not answer, which is worth one more try.
         */
        internal fun lost(what: String, waitMs: Long = LOOK_MS, there: () -> Boolean): ProtocolException {
            val end = System.currentTimeMillis() + waitMs
            while (there()) { if (System.currentTimeMillis() >= end) return ProtocolException(what, ProtocolException.Limit.SILENT); Thread.sleep(50) }
            return ProtocolException(what, ProtocolException.Limit.GONE)
        }

        fun find(manager: UsbManager): UsbDevice? = manager.deviceList.values.firstOrNull { it.vendorId == LINE6 && it.productId in UNITS }
    }
}
