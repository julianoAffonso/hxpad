package br.app.hxpad.bridge

import br.app.hxpad.core.ControlPort
import br.app.hxpad.core.Installer
import br.app.hxpad.core.Link
import br.app.hxpad.core.RamRun
import com.sun.jna.Library
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.IOException

/** libusb, as much of it as a device's control pipe needs. */
interface LibUsbControl : Library {
    fun libusb_init(ctx: PointerByReference?): Int
    fun libusb_open_device_with_vid_pid(ctx: Pointer?, vid: Short, pid: Short): Pointer?
    fun libusb_get_configuration(dev: Pointer, config: IntByReference): Int
    fun libusb_set_configuration(dev: Pointer, config: Int): Int
    fun libusb_claim_interface(dev: Pointer, iface: Int): Int
    fun libusb_release_interface(dev: Pointer, iface: Int): Int
    fun libusb_control_transfer(dev: Pointer, requestType: Byte, request: Byte, value: Short, index: Short, data: ByteArray?, length: Short, timeout: Int): Int
    fun libusb_close(dev: Pointer)
}

/** The unit's three USB devices from a computer, through libusb. */
class UsbHost : Installer.Host {
    private val usb = LibUsbLocator.find(LibUsbControl::class.java).first.also { it.libusb_init(null) }

    private val list = LibUsbLocator.load()

    private fun open(id: RamRun.UsbId) = usb.libusb_open_device_with_vid_pid(null, id.vendor.toShort(), id.product.toShort())

    // the list only: asked several times a second, it opens nothing
    override fun present(id: RamRun.UsbId): Boolean = UsbLink.classOf(id.vendor, id.product, list) != null

    /** The updater app and the running unit have the same USB id: the updater's device class is 0, the unit's is not. */
    override fun updaterPresent(): Boolean = UsbLink.classOf(RamRun.UNIT.vendor, RamRun.UNIT.product, list) == 0

    override fun updater(): Link = UsbLink(RamRun.UNIT.product)

    override fun unit(id: RamRun.UsbId): Link = UsbLink(id.product)

    override fun control(id: RamRun.UsbId): ControlPort {
        val dev = open(id) ?: throw IOException("$id is not on USB")
        val config = IntByReference()
        if (usb.libusb_get_configuration(dev, config) == 0 && config.value == 0) usb.libusb_set_configuration(dev, 1)
        val claimed = usb.libusb_claim_interface(dev, 0) == 0       // requests to the device itself need no interface
        return object : ControlPort {
            override fun out(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int) {
                val n = usb.libusb_control_transfer(dev, requestType.toByte(), request.toByte(), value.toShort(), index.toShort(), data.takeIf { it.isNotEmpty() }, data.size.toShort(), timeoutMs)
                if (n != data.size) throw IOException("$id: request 0x%02x failed ($n)".format(request))
            }

            override fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int): ByteArray {
                val buf = ByteArray(length)
                val n = usb.libusb_control_transfer(dev, requestType.toByte(), request.toByte(), value.toShort(), index.toShort(), buf, length.toShort(), timeoutMs)
                if (n < 0) throw IOException("$id: request 0x%02x failed ($n)".format(request))
                return buf.copyOf(n)
            }

            override fun close() {
                if (claimed) usb.libusb_release_interface(dev, 0)
                usb.libusb_close(dev)
            }
        }
    }
}
