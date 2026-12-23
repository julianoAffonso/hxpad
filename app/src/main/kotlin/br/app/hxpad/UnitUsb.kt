package br.app.hxpad

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import br.app.hxpad.core.ControlPort
import br.app.hxpad.core.Installer
import br.app.hxpad.core.RamRun
import br.app.hxpad.core.RamRunException
import java.io.IOException

/**
 * The unit as the several USB devices it is while its firmware is tried or installed: the running application, update mode, and
 * the program loaded into its RAM. Android asks the user for each as it appears. To be closed once done with.
 */
class UnitUsb(private val app: Application, private val asking: (Boolean) -> Unit, private val gaveUp: () -> Boolean) : Installer.Host, AutoCloseable {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    @Volatile private var denied = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) denied = true
        }
    }

    init { ContextCompat.registerReceiver(app, receiver, IntentFilter(PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED) }
    override fun close() { runCatching { app.unregisterReceiver(receiver) } }

    // the updater has the running application's own numbers; it says device class 0, and the application 0xEF
    override fun updaterPresent() = find(RamRun.UNIT)?.deviceClass == 0
    override fun updater(): br.app.hxpad.core.Link = unit(RamRun.UNIT)

    private fun find(id: RamRun.UsbId): UsbDevice? = usb.deviceList.values.firstOrNull { it.vendorId == id.vendor && it.productId == id.product }

    override fun present(id: RamRun.UsbId) = find(id) != null
    override fun cancelled() = gaveUp()

    /** The device, once the user allowed it: Android's own window asks, and remembers nothing past the device's leaving. */
    private fun allowed(id: RamRun.UsbId): UsbDevice {
        val device = find(id) ?: throw IOException("$id left USB")
        if (usb.hasPermission(device)) return device
        denied = false
        asking(true)
        try {
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            usb.requestPermission(device, PendingIntent.getBroadcast(app, 1, Intent(PERMISSION).setPackage(app.packageName), flags))
            val end = System.currentTimeMillis() + 120_000
            while (true) {
                val now = find(id) ?: throw IOException("$id left USB")
                if (usb.hasPermission(now)) return now
                if (denied) throw RamRunException(app.getString(R.string.ram_trial_denied))
                if (gaveUp()) throw RamRunException(app.getString(R.string.ram_trial_cancelled))
                if (System.currentTimeMillis() > end) throw RamRunException(app.getString(R.string.ram_trial_denied))
                Thread.sleep(200)
            }
        } finally {
            asking(false)
        }
    }

    override fun unit(id: RamRun.UsbId): br.app.hxpad.core.Link = AndroidLink(usb, allowed(id))

    override fun control(id: RamRun.UsbId): ControlPort {
        val device = allowed(id)
        val connection = usb.openDevice(device) ?: throw IOException("$id could not be opened")
        // requests to the device itself need no interface; the DFU loader's go to its interface 0
        val iface = if (device.interfaceCount > 0) device.getInterface(0).takeIf { connection.claimInterface(it, true) } else null
        return object : ControlPort {
            override fun out(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int) {
                val n = connection.controlTransfer(requestType, request, value, index, data, data.size, timeoutMs)
                if (n != data.size) throw IOException("$id: request 0x%02x failed ($n)".format(request))
            }

            override fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int): ByteArray {
                val buf = ByteArray(length)
                val n = connection.controlTransfer(requestType, request, value, index, buf, length, timeoutMs)
                if (n < 0) throw IOException("$id: request 0x%02x failed".format(request))
                return buf.copyOf(n)
            }

            override fun close() {
                iface?.let { runCatching { connection.releaseInterface(it) } }
                runCatching { connection.close() }
            }
        }
    }

    companion object { private const val PERMISSION = "br.app.hxpad.UNIT_USB" }
}
