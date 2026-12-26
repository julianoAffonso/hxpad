package br.app.hxpad.bridge.gui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the graphical program decides, without a screen: when it ends, when it draws, and its tries at the bar. */
class WorkingsTest {
    private val did = ArrayList<String>()
    private var installing = false
    /** what the worker was given, done when the test says so */
    private val queued = ArrayDeque<() -> Unit>()
    private val leaving = Leaving({ installing }, { queued += it }, { did += "hold"; !installing }, { did += "leave" })
    private fun work() { while (queued.isNotEmpty()) queued.removeFirst()() }

    @Test fun anInstallThatBeginsWhileTheQuestionIsOnTheScreenIsNotCut() {
        leaving.ask({ installing = true; true }) { did += "refused" }
        work()
        assertEquals("nothing was taken off the screen or stopped", listOf("hold", "refused"), did)
    }

    @Test fun anInstallThatBeginsBeforeTheWorkerGetsToItIsNotCut() {
        leaving.ask { did += "refused" }
        installing = true
        work()
        assertEquals(listOf("hold", "refused"), did)
    }

    @Test fun aQuitOverAnInstallIsRefusedWithNoQuestion() {
        installing = true
        leaving.ask({ did += "asked"; true }) { did += "refused" }
        work()
        assertEquals(listOf("refused"), did)
    }

    @Test fun aQuitWithNoInstallLeaves_andOneThePersonTakesBackDoesNot() {
        leaving.ask({ false }) { did += "refused" }
        work()
        assertTrue(did.isEmpty())
        leaving.ask { did += "refused" }
        work()
        assertEquals(listOf("hold", "leave"), did)
    }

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
