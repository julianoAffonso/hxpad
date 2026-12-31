package br.app.hxpad

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import br.app.hxpad.core.Reamp

/**
 * Why the sound is not measured here; null: it can be tried. Asked of this very device with the unit plugged in, without
 * taking anything from Android: what the unit shows of itself here, and whether the app has its native part. What only a
 * stream can tell is told by the first one, and remembered until the unit is plugged in again.
 */
internal fun noReamp(context: Context): Int? {
    val usb = context.getSystemService(UsbManager::class.java)
    val device = usb.deviceList.values.firstOrNull { it.vendorId == AndroidLink.LINE6 && it.productId in AndroidLink.UNITS } ?: return null
    return UsbCheck.barred(device.productId, pipes(device), Uac.loads, device.deviceName)
}

internal object UsbCheck {
    const val HX_STOMP = 0x4246

    /** one end of an audio interface, as the device's USB tells it */
    data class Pipe(val iface: Int, val alt: Int, val address: Int, val iso: Boolean, val maxPacket: Int)

    @Volatile private var failedOn = ""
    fun refused(device: String) { failedOn = device }

    fun barred(product: Int, pipes: List<Pipe>, loads: Boolean, device: String): Int? = when {
        // the channels and endpoints of another model have not been tried: nothing is guessed at
        product != HX_STOMP -> R.string.measure_no_model
        !loads -> R.string.measure_no_driver
        Pipe(2, 1, 0x03, true, 224) !in pipes || Pipe(3, 1, 0x83, true, 224) !in pipes -> R.string.measure_no_android
        failedOn == device -> R.string.measure_usb_failed
        else -> null
    }
}

private fun pipes(d: UsbDevice) = (0 until d.interfaceCount).map { d.getInterface(it) }.flatMap { i ->
    (0 until i.endpointCount).map { i.getEndpoint(it) }.map { e -> UsbCheck.Pipe(i.id, i.alternateSetting, e.address, e.type == UsbConstants.USB_ENDPOINT_XFER_ISOC, e.maxPacketSize) }
}

internal fun reampOf(context: Context): Reamp? = UsbReamp({ AndroidPort.open(context) }, { mayListen(context) }, { UsbSound.mark(context, it) })
/** Not on Android: the model takes more memory than an app is given. */
internal fun separatorOf(context: Context): Separator? = null
