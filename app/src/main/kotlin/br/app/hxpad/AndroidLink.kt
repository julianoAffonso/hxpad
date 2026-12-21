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
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The unit's vendor interface (interface 0: one bulk OUT and one bulk IN endpoint) through Android's USB host. */
class AndroidLink(manager: UsbManager, device: UsbDevice) : Link {
    private val connection: UsbDeviceConnection
    private val iface: UsbInterface
    private val input: UsbEndpoint
    private val output: UsbEndpoint
    override val mtu: Int
    private val inbound = LinkedBlockingQueue<ByteArray>()
    @Volatile private var closed = false
    @Volatile private var failed = false
    private val reader: Thread

    init {
        iface = (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { i ->
            i.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC && i.endpointCount == 2 &&
                (0 until 2).all { i.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        } ?: throw ProtocolException("this device has no HX message interface")
        val ends = (0 until 2).map { iface.getEndpoint(it) }
        input = ends.first { it.direction == UsbConstants.USB_DIR_IN }
        output = ends.first { it.direction == UsbConstants.USB_DIR_OUT }
        mtu = input.maxPacketSize
        connection = manager.openDevice(device) ?: throw ProtocolException("the device could not be opened")
        if (!connection.claimInterface(iface, true)) {
            connection.close()
            throw ProtocolException("the HX message interface is taken")
        }
        reader = thread(name = "hx-usb-in") { receive() }
        val end = System.currentTimeMillis() + 500      // stale inbound data, as Line 6 Updater discards it
        while (System.currentTimeMillis() < end) read(100)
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
        if (n != data.size) throw ProtocolException("bulk OUT failed ($n of ${data.size})")
    }

    override fun read(timeoutMs: Int): ByteArray {
        if (failed && inbound.isEmpty()) throw ProtocolException("the unit stopped answering on USB")
        return inbound.poll(maxOf(timeoutMs, 1).toLong(), TimeUnit.MILLISECONDS) ?: ByteArray(0)
    }

    override fun close() {
        closed = true
        runCatching { connection.releaseInterface(iface) }
        runCatching { connection.close() }
    }

    companion object {
        const val LINE6 = 0x0E41
        val UNITS = setOf(0x4246, 0x4253)       // HX Stomp, HX Stomp XL

        fun find(manager: UsbManager): UsbDevice? = manager.deviceList.values.firstOrNull { it.vendorId == LINE6 && it.productId in UNITS }
    }
}
