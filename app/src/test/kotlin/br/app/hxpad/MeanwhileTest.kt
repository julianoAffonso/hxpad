package br.app.hxpad

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.SavedStateHandle
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What happens while something of the app is open or on its way: the unit goes to another preset under a window, it refuses what
 * was asked, Android ends the app behind the file picker, a reading is owed. Core's fake unit, and the real screens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-mdpi", application = Application::class)
class MeanwhileTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = RuntimeEnvironment.getApplication()
    private val unit = FakeUnit()
    private val sample = FakeUnit.sample()
    private val vm = made()
    private val st get() = vm.state.value

    private fun made(saved: SavedStateHandle = SavedStateHandle()) = HxViewModel(app, saved).also { it.newSession = { link -> Session(link, 3000, 20) } }

    init { stock(unit) }
    private fun stock(u: FakeUnit) {
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) u.models[id] = m.knobs.map { k ->
            when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        for (b in sample.blocks) {
            u.models[b.model] = b.values.map { if (it is Mp.F32) Mp.F32(0f) else it }
            if (b.secondModel >= 0) u.models[b.secondModel] = b.second.map { if (it is Mp.F32) Mp.F32(0f) else it }
        }
        u.store(7, "Sample", sample); u.store(20, "Other", sample)
    }

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, of: HxViewModel = vm, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${of.state.value.let { "link ${it.link}, message \"${it.message}\", notice \"${it.notice}\", error \"${it.error}\", target ${it.target}" }})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected } }
    private fun done() { val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex; vm.renamePresetAt(at, mark); until("the jobs before $mark") { st.names.getOrNull(at) == mark } }
    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun count(command: Int) = unit.commands().count { it == command }
    /** The unit's own footswitches took it to another preset. */
    private fun unitGoesTo(n: Int, tell: Boolean = true) {
        unit.current = n; unit.buffer = Preset.decode(unit.stored[n]!!); unit.modified = false
        if (tell) unit.tell()
    }

    // --- a save the unit refuses on the way to another preset

    @Test fun `a refused save on the way to another preset leaves the unit there, says so, and the screen is usable`() {
        connect(); vm.selectPreset(7); done()
        vm.setSnapshotColour(0, 3); until("edited") { st.modified }
        unit.refuse[FakeUnit.EDITOR to 0x47] = 2L to -3L
        vm.changePreset(30); vm.answerPending(true)
        until("said") { st.message.isNotEmpty() && st.target < 0 }; done()
        assertEquals(7, unit.current); assertEquals(7, st.preset); assertTrue("still to be saved", st.modified); assertTrue(unit.saves.isEmpty())
        unit.refuse.clear(); vm.clearMessage()
        vm.changePreset(30); vm.answerPending(true)
        until("saved and left") { st.preset == 30 && st.target < 0 }
        assertEquals(1, unit.saves.size)
    }

    @Test fun `a reading refused before a change of preset does not leave the screen waiting for it`() {
        vm.stepPauseMs = 60_000; connect(); vm.selectPreset(7); done()
        val cell = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }.cell
        vm.setValue(cell, 0, Mp.F32(0.3f)); done()          // a step is still to be read
        unit.refuse[FakeUnit.EDITOR to 0x16] = 2L to -3L
        vm.selectPreset(30)
        until("said") { st.message.isNotEmpty() }; unit.refuse.clear()
        until("usable") { st.target < 0 }; done()
        assertEquals(Link.Connected, st.link)
    }
}
