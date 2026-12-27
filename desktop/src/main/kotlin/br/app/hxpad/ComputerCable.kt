package br.app.hxpad

import br.app.hxpad.platform.Context
import br.app.hxpad.bridge.LibUsbLocator
import br.app.hxpad.bridge.UsbLink
import br.app.hxpad.core.Link
import br.app.hxpad.core.RamRun
import kotlin.concurrent.thread

internal fun cableOf(app: Context): Cable = if (System.getProperty("hxpad.nousb") != null) NoCable else ComputerCable()

/** The unit on the computer's USB, through libusb: the same link as the Bridge's. Being there is looked up on the bus's list, which opens nothing. */
class ComputerCable(private val everyMs: Long = 1000) : Cable {
    private val usb by lazy { LibUsbLocator.load() }
    @Volatile private var watching: Thread? = null

    private fun there(id: RamRun.UsbId) = runCatching { UsbLink.classOf(id.vendor, id.product, usb) }.getOrNull()

    // class 0 is Line 6's updater, which has the running unit's own numbers and is no unit to talk to
    override fun find(): Cable.Plugged? = if ((there(RamRun.UNIT) ?: 0) == 0) null else object : Cable.Plugged {
        override val allowed get() = true
        override fun open(): Link = UsbLink(RamRun.UNIT.product)
        override fun ask() {}
    }

    override fun any(ids: List<RamRun.UsbId>) = ids.any { there(it) != null }

    override fun watch(arrived: (Boolean) -> Unit, gone: () -> Unit) {
        var was = find() != null
        watching = thread(name = "usb-watch", isDaemon = true) {
            while (watching === Thread.currentThread()) {
                try { Thread.sleep(everyMs) } catch (e: InterruptedException) { return@thread }
                val now = find() != null
                if (now != was) { was = now; if (now) arrived(false) else gone() }
            }
        }
    }

    override fun close() { watching?.interrupt(); watching = null }
}

/** For a run that must not look at the USB, whatever is plugged in (the pictures, the tests). */
object NoCable : Cable {
    @Volatile private var gone: () -> Unit = {}
    override fun find(): Cable.Plugged? = null
    override fun any(ids: List<RamRun.UsbId>) = false
    override fun watch(arrived: (Boolean) -> Unit, gone: () -> Unit) { this.gone = gone }
    override fun close() { gone = {} }
    /** a cable pulled, for the tests */
    internal fun pull() = gone()
}
