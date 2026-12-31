package br.app.hxpad

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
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

/** How HXtra's More Blocks runs the two rows, chosen in the output's panel: what is sent, what the firmware keeps out, and where it is not offered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-mdpi", application = Application::class)
class RowsTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = RuntimeEnvironment.getApplication()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 50 }
    private val st get() = vm.state.value
    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun refused(how: Int) = text(R.string.rows_not_taken, text(how))

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (rows ${st.rows}, message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(10) }
    }
    private fun done() { val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex; vm.renamePresetAt(at, mark); until("the jobs before $mark") { st.names.getOrNull(at) == mark } }
    private fun rested() { done(); Thread.sleep(120); done() }
    private fun writes() = unit.commands().count { it == 0x15 }

    /** a build with More Blocks, and the VOLUME knob it is read with */
    private fun FakeUnit.plays() = hxtra(moreBlocks = true).also { it.globals[157] = Mp.F32(0.5f); it.globals[156] = Mp.Int(1) }

    /** A unit with More Blocks and a preset with blocks on those cells, the mixer where it is asked. */
    private fun with(vararg cells: Int, merge: Int = 9, split: Int = 1) {
        unit.models[FakeUnit.PAN] = listOf(Mp.F32(0.5f))
        unit.plays()
        vm.takeBack(); vm.connectTo { unit }; until("connected") { st.link == Link.Connected && st.maxBlocks == 16 }
        vm.selectPreset(20); done()
        for (c in cells) vm.setModel(c, FakeUnit.PAN)
        done()
        if (cells.any { it > 10 }) unit.buffer = unit.buffer.withRoutingPosition(Preset.SPLIT, split).withRoutingPosition(Preset.MERGE, merge)
        vm.setValue(cells[0], 0, Mp.F32(0.25f)); vm.setModel(cells[0], FakeUnit.PAN); rested()
        assertEquals(cells.toList().sorted(), st.blocks.map { it.cell }.sorted()); assertEquals(Preset.PARALLEL, st.rows)
        unit.calls.clear(); vm.clearMessage()
    }
    private fun turned(rows: Int) { vm.setRows(rows); rested(); assertEquals("", st.message); assertEquals(rows, unit.buffer.rows); assertEquals(rows, st.rows) }

    @Test fun `with the lower row empty the rows go in series and back, each one write and one step`() {
        with(1, 2)
        assertEquals(listOf(Preset.PARALLEL, Preset.SERIAL), st.rowChoices)
        turned(Preset.SERIAL); assertEquals(1, writes()); assertTrue(st.modified)
        turned(Preset.PARALLEL); assertEquals(2, writes())
        vm.setRows(Preset.PARALLEL); rested(); assertEquals("nothing to change, nothing sent", 2, writes())
        vm.undo(); rested(); assertEquals(Preset.SERIAL, st.rows)
        vm.undo(); rested(); assertEquals(Preset.PARALLEL, st.rows)
        vm.redo(); rested(); assertEquals(Preset.SERIAL, unit.buffer.rows)
        assertEquals(listOf(1, 2), unit.buffer.blocks.map { it.cell })
    }

    @Test fun `with two blocks in one column both ways are taken, and the mixer goes to the end`() {
        with(1, 11, 13, merge = 5)
        val blocks = unit.buffer.blocks
        turned(Preset.SERIAL); assertEquals(9, st.mergeAt)
        turned(Preset.PARALLEL); assertEquals("it stays there, as on the unit", 9, st.mergeAt)
        assertEquals(blocks, unit.buffer.blocks)
        vm.undo(); rested(); vm.undo(); rested()
        assertEquals(Preset.PARALLEL, unit.buffer.rows); assertEquals(5, st.mergeAt)
    }

    @Test fun `in series with one block a column the rows go back in parallel, and so does a step`() {
        with(1, 13)
        turned(Preset.SERIAL)
        turned(Preset.PARALLEL); assertEquals(listOf(1, 13), st.blocks.map { it.cell }); assertEquals(1, st.splitAt)
        vm.undo(); rested(); assertEquals(Preset.SERIAL, st.rows)
        vm.undo(); rested(); assertEquals("", st.message); assertEquals(Preset.PARALLEL, unit.buffer.rows); assertEquals(listOf(1, 13), unit.buffer.blocks.map { it.cell })
    }

    /** Upstream's More Blocks without hxtra PR 505: over rows in series it takes no whole preset at all (kazt81's unit, hxpad issue 7, 27/12/2026). */
    @Test fun `in series on a build that takes no whole preset a block moved goes back, and forward again`() {
        with(1, 2, 13, 14)
        turned(Preset.SERIAL)
        unit.guardsColumns = true
        val was = unit.buffer
        vm.drop(2, 12); rested()
        assertEquals(listOf(1, 12, 13, 14), unit.buffer.blocks.map { it.cell }.sorted())
        val moved = unit.buffer
        vm.undo(); rested()
        assertEquals("", st.message); assertEquals(was.blocks, unit.buffer.blocks); assertEquals(Preset.SERIAL, st.rows)
        for (n in 0..2) assertEquals(was.heardStates(n), unit.buffer.heardStates(n))
        assertTrue(st.canRedo)
        vm.redo(); rested()
        assertEquals("", st.message); assertEquals(moved.blocks, unit.buffer.blocks)
        assertTrue(unit.saves.isEmpty())
    }

    @Test fun `there a value and a block turned off go back too`() {
        with(1, 2, 13)
        turned(Preset.SERIAL)
        unit.guardsColumns = true
        val was = unit.buffer
        vm.setValue(13, 0, Mp.F32(0.2f)); rested()
        assertEquals(Mp.F32(0.2f), unit.buffer.blocks.first { it.cell == 13 }.values[0])
        vm.undo(); rested()
        assertEquals("", st.message); assertEquals(was.blocks, unit.buffer.blocks)
    }

    @Test fun `there a block taken out is still refused, and nothing of the preset changes`() {
        with(1, 2, 13)
        turned(Preset.SERIAL)
        unit.guardsColumns = true
        val held = unit.buffer.blocks
        vm.remove(2); rested()
        assertTrue(st.message.isNotEmpty()); assertEquals(held, unit.buffer.blocks)
    }

    @Test fun `where no way round is taken the preset stays, and the user is told how to do it on the unit`() {
        with(1, 13)
        turned(Preset.SERIAL)
        val held = unit.buffer.encode()
        unit.refuse[FakeUnit.EDITOR to 0x2b] = 2L to -3L; unit.ignoreWrites = 1000
        vm.setRows(Preset.PARALLEL)
        until("told") { st.message == refused(R.string.rows_unit_parallel) }
        rested()
        assertTrue(held.contentEquals(unit.buffer.encode())); assertEquals(Preset.SERIAL, st.rows); assertEquals(listOf(1, 13), st.blocks.map { it.cell })
        vm.clearMessage()
        vm.undo(); until("so is the step back") { st.message == refused(R.string.rows_unit_parallel) + "\n\n" + text(R.string.undo_passed) }; rested()
        assertEquals(Preset.SERIAL, st.rows); assertTrue("the ones before it are there", st.canUndo)
        unit.refuse.clear(); unit.ignoreWrites = 0
    }

    @Test fun `a block goes out of a full first row with another under it, and one step brings it back`() {
        with(1, 2, 3, 4, 5, 6, 7, 8, 13, 11)
        val was = unit.buffer
        for (out in listOf(13, 4)) {
            vm.remove(out); rested()
            assertEquals("", st.message); assertEquals(was.blocks.map { it.cell } - out, st.blocks.map { it.cell })
            vm.undo(); rested()
            assertEquals("", st.message); assertEquals(was.blocks, unit.buffer.blocks); assertEquals(was.blocks.map { it.cell }, st.blocks.map { it.cell })
        }
    }

    @Test fun `all blocks are cleared over a pair and over rows in series, and one step brings them back`() {
        with(1, 11, 13, merge = 7)
        for (rows in listOf(Preset.PARALLEL, Preset.SERIAL)) {
            if (rows != st.rows) turned(rows)
            val was = unit.buffer
            vm.clearBlocks(); rested()
            assertEquals("", st.message); assertEquals(emptyList<Int>(), st.blocks.map { it.cell }); assertEquals(20, unit.current); assertTrue(unit.saves.isEmpty())
            vm.undo(); rested()
            assertEquals(was.blocks, unit.buffer.blocks); assertEquals(rows, unit.buffer.rows); assertEquals(was.routingPosition(Preset.MERGE), unit.buffer.routingPosition(Preset.MERGE))
        }
    }

    @Test fun `a preset file opens over a pair, and one step brings the preset back`() {
        with(1, 11)
        val was = unit.buffer
        val uri = android.net.Uri.parse("content://test/one.hxp")
        org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStream(uri, FakeUnit.sample().encode().inputStream())
        vm.importPreset(uri); until("opened", 60000) { st.notice.isNotEmpty() }; rested()
        assertTrue(st.notice, st.notice.startsWith(text(R.string.import_done))); assertEquals(FakeUnit.sample().blocks, unit.buffer.blocks); assertEquals(20, unit.current)
        vm.undo(); rested()
        assertEquals(was.blocks, unit.buffer.blocks)
    }

    @Test fun `a step back over an import ends on the preset as it was edited, on a build that takes nothing over a pair`() {
        unit.moreSnapshots = true; with(1, 2, 11)
        unit.store(20, "Pair", unit.six(unit.buffer.withoutBlock(2))); vm.selectPreset(21); rested(); vm.selectPreset(20); rested()
        vm.setModel(2, unit.buffer.blocks.first().model); rested()
        val was = unit.buffer.blocks.map { it.cell }; assertEquals(listOf(1, 2, 11), was.sorted())
        unit.guardsColumns = true
        val uri = android.net.Uri.parse("content://test/over.hxp")
        org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStream(uri, FakeUnit.sample().encode().inputStream())
        vm.clearNotice(); vm.importPreset(uri)
        // edits of snapshots 4 to 6, which no copy holds, would be dropped: asked first
        until("asked", 60000) { st.dropAsk }; vm.answerDrop(true); until("opened", 60000) { st.notice.isNotEmpty() }; rested()
        vm.clearNotice(); vm.undo(); rested()
        assertEquals(st.message, was, unit.buffer.blocks.map { it.cell }); assertEquals(text(R.string.later_values_lost), st.notice)
    }

    @Test fun `a build from before 23 December takes neither way over two blocks in one column`() {
        with(1, 11); unit.guardsColumns = true
        vm.setRows(Preset.SERIAL)
        until("told") { st.message == refused(R.string.rows_unit_serial) }; rested()
        assertEquals(Preset.PARALLEL, unit.buffer.rows); assertEquals(Preset.PARALLEL, st.rows)
        vm.clearMessage(); unit.guardsColumns = false
        unit.refuse[FakeUnit.EDITOR to 0x15] = 2L to -304L
        vm.setRows(Preset.SERIAL)
        until("a refusal said at once is told the same") { st.message == refused(R.string.rows_unit_serial) }; rested()
        assertEquals(Preset.PARALLEL, st.rows)
        unit.refuse.clear()
    }

    @Test fun `a tail is offered where the unit has it, and its blocks are between split and mixer when it ends`() {
        with(1, 11, 7, 12, merge = 5)
        assertEquals(listOf(Preset.PARALLEL, Preset.SERIAL, Preset.TAIL), st.rowChoices)
        turned(Preset.TAIL); assertEquals(5, st.mergeAt)
        vm.setModel(16, FakeUnit.PAN); rested()
        turned(Preset.PARALLEL); assertEquals(9, st.mergeAt)
        assertEquals("not with the mixer at the end", listOf(Preset.PARALLEL, Preset.SERIAL), st.rowChoices)
        val before = writes(); vm.setRows(Preset.TAIL); rested(); assertEquals(before, writes())
    }

    @Test fun `blocks put before the split in series are after it in parallel`() {
        with(1, 13, split = 3)
        turned(Preset.SERIAL)
        vm.setModel(11, FakeUnit.PAN); rested()
        turned(Preset.PARALLEL); assertEquals(1, st.splitAt)
    }

    @Test fun `the unit gone to another preset meanwhile is not written over`() {
        with(1, 2)
        unit.current = 30
        vm.setRows(Preset.SERIAL); rested()
        assertEquals(0, writes()); assertEquals(text(R.string.edit_elsewhere), st.notice)
    }

    @Test fun `while snapshot 5 plays the rows change, and 4 to 6 stay`() {
        unit.moreSnapshots = true
        with(1, 11)
        unit.chosen(4); until("snapshot 5 followed") { st.otherBank && st.snapshot == 4 }; rested()      // made on the unit: the app asks for no snapshot a preset does not have
        vm.renameSnapshot(4, "Solo"); vm.setOn(1, false); rested()
        assertEquals("Solo", st.secondBank?.get(1))
        turned(Preset.SERIAL)
        assertEquals(4, st.snapshot); assertTrue(st.otherBank); assertEquals("Solo", st.secondBank?.get(1))
        assertEquals("off in 5 alone, as before", false, st.blocks.first { it.cell == 1 }.on); assertTrue(unit.buffer.blocks.first { it.cell == 1 }.on)
        vm.undo(); rested(); assertEquals(Preset.PARALLEL, unit.buffer.rows); assertEquals(4, st.snapshot)
    }

    @Test fun `it is not there on Line 6's firmware nor on a build without More Blocks`() {
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }; done()
        assertEquals(emptyList<Int>(), st.rowChoices)
        vm.setRows(Preset.SERIAL); done(); assertEquals(0, writes())
        val told = Firmware(Firmware.Kind.HXTRA, setOf("real_costs"))
        assertEquals(emptyList<Int>(), UiState(runs = told).rowChoices)
        assertEquals(2, UiState(runs = told.copy(features = setOf(Firmware.MORE_BLOCKS))).rowChoices.size)
        // one that does not name its features has it when it answers for the setting
        assertEquals(emptyList<Int>(), UiState(runs = Firmware(Firmware.Kind.HXTRA_UNTOLD)).rowChoices)
        assertEquals(2, UiState(runs = Firmware(Firmware.Kind.HXTRA_UNTOLD), moreBlocks = true).rowChoices.size)
    }

    @Test fun `the demonstration's unit takes it when it plays a build with More Blocks`() {
        val demo = Demo.unit(vm.catalog, vm.settingDefs).plays()
        vm.connectTo { demo }; until("connected") { st.link == Link.Connected && st.rowChoices.isNotEmpty() }; done()
        vm.setRows(Preset.SERIAL); rested()
        assertEquals("", st.message); assertEquals(Preset.SERIAL, st.rows)
    }

    @Test fun `the output's panel says how the rows run and changes it`() {
        with(1, 13)
        vm.selectEnd(HxViewModel.OUT)
        compose.setContent { val s by vm.state.collectAsState(); Editor(s, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) }
        fun now(name: Int) = text(R.string.rows_now, text(name).replaceFirstChar { it.lowercase() })
        compose.onNodeWithText(now(R.string.rows_parallel)).performClick()
        compose.onNodeWithText(text(R.string.rows_parallel_how)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.rows_way_back)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.rows_tail)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.rows_serial)).performClick()
        assertTrue("the working sign, until it is done", st.busy || st.rows == Preset.SERIAL)
        until("in series") { st.rows == Preset.SERIAL && !st.busy }
        compose.waitForIdle()
        compose.onNodeWithText(now(R.string.rows_serial)).performClick()
        compose.onNodeWithText(text(R.string.rows_way_back)).assertDoesNotExist()
    }

    @Test fun `a step the unit does not take gives way to the one before it`() {
        with(1, 13)
        val was = st.blocks.first { it.cell == 1 }.values[0]
        vm.setValue(1, 0, Mp.F32(0.75f)); rested()
        turned(Preset.SERIAL)
        unit.ignoreWrites = 1000; unit.refuse[FakeUnit.EDITOR to 0x2b] = 2L to -3L
        vm.undo(); until("told") { st.message == refused(R.string.rows_unit_parallel) + "\n\n" + text(R.string.undo_passed) }; rested()
        assertEquals(Preset.SERIAL, st.rows); vm.clearMessage(); unit.refuse.clear(); unit.ignoreWrites = 0
        vm.undo(); rested()
        assertEquals("", st.message); assertEquals(Preset.PARALLEL, st.rows); assertEquals(was, st.blocks.first { it.cell == 1 }.values[0])
    }

    /**
     * hxpad issue 7, 29/12/2026 (kazt81): undone with snapshot 5 playing, refused, for a block that is off in one of the first three. The unit takes
     * the on and off along only in the bank that plays: all nine must be as they were, after the move and after each step.
     */
    @Test fun `a block off in some of the nine snapshots, moved while the fifth plays, is off in those alone, and goes back and forward`() {
        unit.moreSnapshots = true; unit.nineSnapshots = true; unit.globals[73] = Mp.Int(1)
        with(1, 2, 13, 14, split = 1); turned(Preset.SERIAL); unit.secondBank = true; unit.thirdBank = true
        for (n in 0..5) unit.secondOn[n to 1] = n != 2 && n != 4      // off in 6 and in 8
        unit.buffer = unit.buffer.withSnapshotState(1, 1, false).withSnapshotValid(1, true).withSnapshotValid(2, true)
        fun every(cell: Int) = (0..8).map { n -> vm.recallSnapshot(n); rested(); st.blocks.first { it.cell == cell }.on }.also { vm.recallSnapshot(4); rested() }
        val was = every(1); assertEquals(listOf(1, 5, 7), was.indices.filter { !was[it] }); unit.guardsColumns = true
        vm.drop(1, 11); until("moved") { st.blocks.any { it.cell == 11 } }; rested(); assertEquals(was, every(11))
        for (i in 1..2) {
            vm.undo(); rested(); assertEquals("", st.message); assertEquals(was, every(1))
            vm.redo(); rested(); assertEquals("", st.message); assertEquals(was, every(11))
        }
    }

    /** hxpad issue 7, 27/12/2026 (kazt81): undone while snapshot 5 played, the way forward again was refused. A block had been compared with nothing where it stood before. */
    private fun movedLater(split: Int, on: Map<Pair<Int, Int>, Boolean>) {
        unit.moreSnapshots = true; unit.nineSnapshots = true; unit.globals[73] = Mp.Int(1)
        with(1, 2, 13, 14, split = split); turned(Preset.SERIAL); unit.secondBank = true; unit.thirdBank = true; unit.secondOn.putAll(on)
        vm.recallSnapshot(1); rested(); vm.recallSnapshot(0); rested(); unit.guardsColumns = true
        vm.recallSnapshot(4); rested(); assertEquals(4, st.snapshot)
        fun all() = st.blocks.map { it.cell to it.on }
        val was = all()
        vm.drop(1, 11); until("moved") { st.blocks.any { it.cell == 11 } }; rested(); val moved = all()
        for (i in 1..2) {
            vm.undo(); rested(); assertEquals("", st.message); assertEquals(was, all())
            vm.redo(); rested(); assertEquals("", st.message); assertEquals(moved, all())
        }
    }
    @Test fun `a block moved in series under a later snapshot goes back and forward, the split with it`() = movedLater(3, emptyMap())
    @Test fun `and so does one that is off in that snapshot alone`() = movedLater(1, mapOf((1 to 1) to false))
    @Test fun `and one beside another that is off in that snapshot alone`() = movedLater(1, mapOf((1 to 13) to false))
}
