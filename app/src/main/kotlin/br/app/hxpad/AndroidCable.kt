package br.app.hxpad

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import br.app.hxpad.core.Link
import br.app.hxpad.core.RamRun

internal fun cableOf(app: Context): Cable = AndroidCable(app)

/**
 * Android's window for the unit's USB, asked for by the screen and by the remote control alike: one of them is enough. A unit
 * plugged in again has another name, and is asked for anew. The window of a locked device stays until it is unlocked: a second
 * one would only lie on top of it, so there is none until it was answered.
 */
internal object UsbQuestion {
    private const val OPEN_MS = 600_000L        // an answer that never came: Android's own window went without a word
    private var device = ""
    private var at = 0L

    /** True for the one who is to ask for [name] now. */
    @Synchronized fun begins(name: String, now: Long = System.nanoTime() / 1_000_000): Boolean {
        if (name == device && now - at < OPEN_MS) return false
        device = name; at = now
        return true
    }
    @Synchronized fun answered() { device = "" }

    private var heard = false
    /** The answer is heard for as long as the app lives: with the remote control on there may be no screen to hear it. */
    @Synchronized fun hear(app: Context) {
        if (heard) return
        heard = true
        val r = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = answered() }
        val to = app.applicationContext; val filter = IntentFilter(HxViewModel.PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) to.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED) else @Suppress("UnspecifiedRegisterReceiverFlag") to.registerReceiver(r, filter)
    }
}

/** The unit on the phone's or tablet's USB, through Android's USB host. */
class AndroidCable(private val app: Context) : Cable {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private var receiver: BroadcastReceiver? = null

    override fun find(): Cable.Plugged? = AndroidLink.find(usb)?.let { device ->
        object : Cable.Plugged {
            override val allowed get() = usb.hasPermission(device)
            // an app killed while it measured left the unit's sound with no driver of Android's: it goes back as the unit is opened
            override fun open(): Link = AndroidLink(usb, device).also { runCatching { UsbSound.giveBackLeft(app) } }
            override fun ask() {
                UsbQuestion.hear(app)
                if (!UsbQuestion.begins(device.deviceName)) return
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val intent = Intent(HxViewModel.PERMISSION).setPackage(app.packageName)
                usb.requestPermission(device, PendingIntent.getBroadcast(app, 0, intent, flags))
            }
        }
    }

    override fun any(ids: List<RamRun.UsbId>) = usb.deviceList.values.any { d -> ids.any { it.vendor == d.vendorId && it.product == d.productId } }

    override fun watch(arrived: (Boolean) -> Unit, gone: () -> Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    // refused: the screen goes on saying so, and Try again asks again. Asking at once would never let the user go
                    HxViewModel.PERMISSION -> if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) arrived(true)
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> gone()
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> arrived(false)
                }
            }
        }
        receiver = r
        val filter = IntentFilter().apply { addAction(HxViewModel.PERMISSION); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED) else @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(r, filter)
    }

    override fun close() { receiver?.let { r -> runCatching { app.unregisterReceiver(r) } }; receiver = null }
}
