package br.app.hxpad.desktop

import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.platform.testApp
import java.lang.ref.WeakReference
import org.junit.Assert.assertTrue
import org.junit.Test

/** Here only: Robolectric, which stands in for Android, holds them itself until each test ends. */
class LetGoTest {
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 30_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }

    /** a function of its own: nothing of the model is left on this one's stack */
    private fun used(): WeakReference<HxViewModel> {
        val vm = HxViewModel(testApp())
        vm.connectTo { FakeUnit() }; until("connected") { vm.state.value.link == Link.Connected && !vm.state.value.busy }; vm.lend()
        return WeakReference(vm)
    }

    /** Each held 6 MB of catalogs: GitHub's machines ran out of memory in the middle of the tests (29/12/2026). */
    @Test fun `a model nobody has any more is let go`() {
        // the system's queue of events may keep the last one it ran, and that model with it: one, never one more for each
        val left = List(4) { used() }.dropLast(1)
        until("models are still held") { System.gc(); left.all { it.get() == null } }
    }
}
