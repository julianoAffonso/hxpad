package br.app.hxpad

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import br.app.hxpad.core.Link
import br.app.hxpad.core.ProtocolException

/** The unit's vendor interface (interface 0: one bulk OUT and one bulk IN endpoint) through Android's USB host. */
class AndroidLink(manager: UsbManager, device: UsbDevice) : Link {
    private val connection: UsbDeviceConnection
    private val iface: UsbInterface
    private val input: UsbEndpoint
    private val output: UsbEndpoint
    override val mtu: Int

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
        val end = System.currentTimeMillis() + 500      // stale inbound data, as Line 6 Updater discards it
        while (System.currentTimeMillis() < end) read(100)
    }

    override fun write(data: ByteArray) {
        val n = connection.bulkTransfer(output, data, data.size, 5000)
        if (n != data.size) throw ProtocolException("bulk OUT failed ($n of ${data.size})")
    }

    override fun read(timeoutMs: Int): ByteArray {
        val buf = ByteArray(mtu)
        val n = connection.bulkTransfer(input, buf, buf.size, maxOf(timeoutMs, 1))       // 0 would wait for ever
        return if (n > 0) buf.copyOf(n) else ByteArray(0)
    }

    override fun close() {
        runCatching { connection.releaseInterface(iface) }
        runCatching { connection.close() }
    }

    companion object {
        const val LINE6 = 0x0E41
        val UNITS = setOf(0x4246, 0x4253)       // HX Stomp, HX Stomp XL

        fun find(manager: UsbManager): UsbDevice? = manager.deviceList.values.firstOrNull { it.vendorId == LINE6 && it.productId in UNITS }
    }
}
