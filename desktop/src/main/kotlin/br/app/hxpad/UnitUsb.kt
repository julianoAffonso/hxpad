package br.app.hxpad

import br.app.hxpad.bridge.UsbHost
import br.app.hxpad.core.Installer
import br.app.hxpad.platform.Application

/** The unit as the several USB devices it is while its firmware is tried or installed, over this computer's USB, as the Bridge has it: no system here asks the user about each. */
class UnitUsb(@Suppress("UNUSED_PARAMETER") app: Application, @Suppress("UNUSED_PARAMETER") asking: (Boolean) -> Unit, private val gaveUp: () -> Boolean) :
    Installer.Host by UsbHost(), AutoCloseable {
    override fun cancelled() = gaveUp()
    override fun close() {}
}
