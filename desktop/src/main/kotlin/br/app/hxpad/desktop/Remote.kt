package br.app.hxpad.desktop

import br.app.hxpad.Blocked
import br.app.hxpad.RemoteControl
import br.app.hxpad.Words
import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.LibUsbLocator
import br.app.hxpad.bridge.UnitSource
import br.app.hxpad.bridge.UsbLink
import br.app.hxpad.core.RamRun
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.Store

/** The remote control of a computer: served by the Bridge's own way there (libusb, the system's announcement). */
internal fun RemoteControl(kept: Store, busy: () -> Boolean, lend: () -> Unit, takeBack: () -> Unit, options: BridgeOptions = BridgeOptions(updates = false),
                           presence: (() -> Boolean?)? = null, graceMs: Long = 4000,
                           barred: () -> Blocked? = { null }, awayMs: Long = RemoteControl.AWAY_MS, unitHere: () -> Boolean? = presence ?: unitHere(options.source), recovering: () -> Boolean = unitRecovering(options)) =
    RemoteControl(kept, busy, lend, takeBack, options, unitHere, barred, awayMs, graceMs = graceMs, recovering = recovering) { letGo -> { o, out, listener -> BridgeCommand.start(o, out, presence, listener, lend = letGo) } }

/**
 * Whether the unit is on this computer's USB, by a look at the bus's list, which opens nothing; null when that cannot be told (no libusb,
 * or a trial without any unit). The made-up one is always there, and a run that must not look at the USB has none.
 */
internal fun unitHere(source: UnitSource): () -> Boolean? = when (source) {
    UnitSource.FAKE -> ({ true })
    UnitSource.NONE -> ({ null })
    // class 0 is Line 6's updater, which has the running unit's own numbers and is no unit to talk to
    UnitSource.REAL -> if (System.getProperty("hxpad.nousb") != null) ({ false }) else onTheBus { (UsbLink.classOf(RamRun.UNIT.vendor, RamRun.UNIT.product, it) ?: 0) != 0 }
}

/** Whether what is there is a unit in its updater, or in the processor's own loader: none to edit, but one a firmware can be sent to, where installs are taken. */
internal fun unitRecovering(options: BridgeOptions): () -> Boolean =
    if (options.source != UnitSource.REAL || !options.install || System.getProperty("hxpad.nousb") != null) ({ false })
    else onTheBus { UsbLink.classOf(RamRun.UNIT.vendor, RamRun.UNIT.product, it) == 0 || UsbLink.classOf(RamRun.DFU.vendor, RamRun.DFU.product, it) != null }.let { look -> { look() == true } }

/** An answer from the bus's list: asked many times a second by who waits, the bus itself is looked at once in one. Null without libusb. */
private fun onTheBus(ask: (br.app.hxpad.bridge.LibUsb) -> Boolean): () -> Boolean? {
    val usb = lazy { try { LibUsbLocator.load() } catch (e: LinkageError) { null } }
    var at = 0L; var last: Boolean? = null; val turn = Any()
    return {
        synchronized(turn) {
            val now = System.nanoTime()
            if (at == 0L || now - at > 1_000_000_000) { last = usb.value?.let { runCatching { ask(it) }.getOrNull() }; at = now }
            last
        }
    }
}

internal fun Words() = Words(Resources.portuguese)
