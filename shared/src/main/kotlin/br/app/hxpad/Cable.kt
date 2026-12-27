package br.app.hxpad

import br.app.hxpad.core.Link
import br.app.hxpad.core.RamRun

/** The unit on this device's own USB, as the session needs it: Android's USB host in the app (AndroidCable), libusb on a computer. */
interface Cable {
    /** A unit that is plugged in. */
    interface Plugged {
        /** the system lets the app open it */
        val allowed: Boolean
        fun open(): Link
        /** asks the user to allow it, in the system's own window; the answer comes through [watch] */
        fun ask()
    }

    /** the running unit, or null with none plugged in */
    fun find(): Plugged?

    /** why no unit could be seen at all, in the user's words; null where looking works */
    val trouble: String? get() = null

    /** one of these devices is plugged in */
    fun any(ids: List<RamRun.UsbId>): Boolean

    /** [arrived]: a unit was plugged in, or the user allowed it; [gone]: one was unplugged. Until [close]. */
    fun watch(arrived: (/** it was there, and the user has just allowed it */ allowed: Boolean) -> Unit, gone: () -> Unit)
    fun close()
}
