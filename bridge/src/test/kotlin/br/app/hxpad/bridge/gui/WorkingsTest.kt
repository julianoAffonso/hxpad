package br.app.hxpad.bridge.gui

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the graphical program decides, without a screen. */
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
}
