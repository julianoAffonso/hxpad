package br.app.hxpad.desktop

import br.app.hxpad.RemoteControl
import br.app.hxpad.Words
import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.Store

/** The remote control of a computer: served by the Bridge's own way there (libusb, the system's announcement). */
internal fun RemoteControl(kept: Store, busy: () -> Boolean, lend: () -> Unit, takeBack: () -> Unit, options: BridgeOptions = BridgeOptions(updates = false),
                           presence: (() -> Boolean?)? = null, graceMs: Long = 4000) =
    RemoteControl(kept, busy, lend, takeBack, options, graceMs = graceMs) { letGo -> { o, out, listener -> BridgeCommand.start(o, out, presence, listener, lend = letGo) } }

internal fun Words() = Words(Resources.portuguese)
