package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The unit calls a preset edited after any footswitch, also one pressed twice. The mark on the screen is for what differs from
 * what the position holds: found on a unit on 30/12/2026, Save lit after presses that had all been taken back.
 */
@RunWith(SystemRunner::class)
class EditedMarkTest {
    private val app = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 50 }
    private val st get() = vm.state.value
    private val sample = FakeUnit.sample()
    private val chorus = sample.blocks[0].cell
    private val drive = sample.blocks.first { it.cell != chorus && it.values.firstOrNull() is Mp.F32 }

    /** FS2 turns a block on and off, FS3 takes a value between two ends, FS1 the mixer's level; two snapshots saved. */
    private fun stored(): Preset {
        val level = sample.routing(Preset.MERGE)!!.values[0]
        var p = HxbRestore.unassigned(sample)
        p = p.withBypass(chorus, 1, "Chorus", 0 to 0)
        p = p.withController(drive.cell, 0, 5, drive.values[0], Mp.F32(0.99f), drive.values[0], "Drive")
        p = p.withController(Preset.MERGE, 0, 3, level, Mp.F32(6f), level, "Level")
        for (n in 0..1) { p = p.withSnapshotValid(n, true); for (b in p.blocks) p = p.withSnapshotState(n, b.cell, b.on) }
        return p
    }

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (modified ${st.modified}, pending ${st.pendingPreset}, message \"${st.message}\", notice \"${st.notice}\")"); Thread.sleep(10) }
    }
    private fun done() { val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex; vm.renamePresetAt(at, mark); until("the jobs before $mark") { st.names.getOrNull(at) == mark } }
    private fun rested() { done(); Thread.sleep(200); done(); Thread.sleep(100) }
    private fun open(preset: Preset = stored()) {
        unit.store(7, "Stage", preset)
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
        vm.selectPreset(7); until("preset 7") { st.preset == 7 && !st.busy }; rested()
        assertTrue(!st.modified)
    }
    private fun press(switch: Int, what: String) { unit.stomped(switch); until("lit: $what") { st.modified } }
    private fun dark(what: String) = until("no mark: $what") { !st.modified }
    private fun leaves(to: Int = 30) { vm.changePreset(to); until("left with no question") { st.preset == to && st.pendingPreset < 0 }; assertTrue(unit.saves.isEmpty()) }
    private fun reads() = unit.calls.count { it.service == FakeUnit.LIBRARIAN && it.command == 0x04 }

    @Test fun `footswitches pressed and pressed again, and a snapshot and back, leave no mark and nothing to ask`() {
        open()
        for (fs in listOf(1, 2, 0)) { press(fs, "FS${fs + 1}"); rested(); assertTrue("it differs", st.modified); unit.stomped(fs); dark("FS${fs + 1} again") }
        unit.chosen(1); rested(); unit.chosen(0); rested()
        dark("a snapshot and back")
        assertTrue("the steps stay", st.canUndo)
        leaves()
    }

    @Test fun `what only reads leaves the mark off`() {
        open()
        press(1, "on"); unit.stomped(1); dark("off again")
        vm.stepPauseMs = 60_000         // one lit now by mistake would stay lit
        for ((what, read) in listOf("the IRs" to { vm.loadIrs() }, "the settings" to { vm.loadSettings() })) {
            val n = unit.calls.size; read(); until(what) { unit.calls.size > n && !st.settingsLoading }; Thread.sleep(300)
            assertTrue(what, !st.modified)
        }
    }

    @Test fun `what is left different stays lit, and is asked about`() {
        open()
        press(1, "the chorus"); press(2, "the drive"); rested()
        unit.stomped(2); rested()
        assertTrue(st.modified)
        vm.changePreset(30); until("asked") { st.pendingPreset == 30 }
        assertEquals(7, unit.current); assertTrue(unit.saves.isEmpty())
    }

    @Test fun `a knob turned back, and an undo to the start, take the mark off`() {
        open()
        val was = drive.values[0]
        vm.setValue(drive.cell, 0, Mp.F32(0.1f)); rested(); assertTrue(st.modified)
        vm.setValue(drive.cell, 0, was); dark("turned back")
        // the value it had before is one the screen last read: turned there again on the unit, it is no stored one
        unit.turned(drive.cell, 0, Mp.F32(0.1f)); until("lit again") { st.modified }; rested(); assertTrue(st.modified)
        unit.turned(drive.cell, 0, was); dark("back by the unit's knob")
        vm.setOn(chorus, !sample.blocks[0].on); rested(); assertTrue(st.modified)
        vm.undo(); dark("undone")
        leaves()
    }

    @Test fun `the slot is read once, however much is played, and again after it is written`() {
        open()
        val before = reads()
        repeat(3) { press(1, "on"); unit.stomped(1); dark("off again") }
        assertEquals(before + 1, reads())
        vm.setSnapshotColour(0, 3); rested(); vm.save(7, "Stage"); until("saved") { unit.saves.size == 1 && !st.modified }; rested()
        val written = reads()                    // a save reads what it replaces, to keep it
        repeat(2) { press(1, "off"); unit.stomped(1); dark("as saved") }
        assertEquals(written + 1, reads())
    }

    @Test fun `a slot written behind the app is read again before the preset is left`() {
        open()
        press(1, "on"); unit.stomped(1); dark("off again")
        unit.store(7, "Stage", stored().withSnapshotColour(0, 3))
        vm.changePreset(30); until("asked") { st.pendingPreset == 30 }
    }

    @Test fun `a command the unit does not mark stays lit though it is the stored one again`() {
        open()
        vm.setCommand(0, 18, listOf(1, 64, 127, 0)); rested()
        vm.setCommand(0, 0, emptyList()); rested()
        assertTrue(st.modified)
    }

    @Test fun `with snapshots after the third followed since it was opened, the mark goes off too`() {
        unit.hxtra(); unit.moreSnapshots = true
        open(unit.six(stored()))
        press(1, "on"); unit.stomped(1); dark("off again")
    }

    @Test fun `with snapshots after the third, a knob turned here in one of them and back to the first stays lit`() {
        unit.hxtra(); unit.moreSnapshots = true
        open(unit.six(stored()))
        vm.recallSnapshot(4); rested(); vm.setValue(drive.cell, 0, Mp.F32(0.1f)); rested(); vm.recallSnapshot(0); rested()
        assertTrue(st.modified)
    }

    @Test fun `with snapshots after the third, a preset found edited cannot be told and stays lit`() {
        unit.hxtra(); unit.moreSnapshots = true
        open(unit.six(stored()))
        unit.stomped(1); unit.stomped(1); vm.lend(); vm.takeBack(); unit.again()
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }; rested()
        assertEquals(7, st.preset)
        assertTrue(st.modified)
    }

    /** The app opened, or connected again, on a unit that already calls the preset edited: [buffer] is what plays. */
    private fun openedMarked(buffer: Preset) {
        unit.store(7, "Stage", stored())
        unit.current = 7; unit.buffer = buffer; unit.bufferName = "Stage"; unit.modified = true
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
    }

    @Test fun `a unit already marked at the connection, and equal to its slot, loses the mark when still`() {
        openedMarked(stored())
        until("read") { st.preset == 7 }
        dark("nothing was heard and nothing asked")
        leaves()
    }

    @Test fun `a unit already marked at the connection, and different, stays marked and asks on leaving`() {
        openedMarked(stored().let { it.withoutBlock(sample.blocks.last().cell) })
        Thread.sleep(400); done()
        assertTrue(st.modified)
        vm.changePreset(30); until("asked") { st.pendingPreset == 30 }
    }
}
