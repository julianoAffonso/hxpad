package br.app.hxpad.bridge.gui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the graphical program decides, without a screen: when it ends, when it draws, and its tries at the bar. */
class WorkingsTest {
    @Test fun aChangeThatChangesNothingDrawsNothing() {
        var drawn = 0
        val shown = Shown(ViewState()) { drawn++ }
        val busy = br.app.hxpad.bridge.StartProblem.PortBusy(4246)
        repeat(3) { shown.change { it.failed(br.app.hxpad.bridge.StartProblem.PortBusy(4246)) } }      // a bridge that fails every few seconds
        assertEquals(1, drawn)
        assertEquals(busy, shown.now.start)
        shown.change { it.failed(br.app.hxpad.bridge.StartProblem.NoNetwork) }
        assertEquals(2, drawn)
    }

    /** Java's rule for the menu of an icon (TrayIcon.setPopupMenu). */
    private class Menu { var taken = false }
    private class Icon(val menu: Menu) { init { require(!menu.taken) { "the PopupMenu is already set for another TrayIcon" }; menu.taken = true } }

    @Test fun anIconTheBarRefusedOnceIsTakenAtTheNextTry() {
        var refuse = true
        fun attempt() = tryIcon(::Menu, ::Icon) { if (refuse) throw java.awt.AWTException("TrayIcon couldn't be displayed.") }
        assertThrows(java.awt.AWTException::class.java) { attempt() }
        refuse = false
        val (menu, icon) = attempt()
        assertTrue(menu === icon.menu)
    }
}
