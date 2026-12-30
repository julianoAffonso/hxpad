package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.SecondBank
import br.app.hxpad.core.Session
import br.app.hxpad.core.hasMoreSnapshots
import br.app.hxpad.core.secondBank
import br.app.hxpad.core.thirdBank
import br.app.hxpad.core.withSecondBank
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.deletions
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.reads
import br.app.hxpad.platform.readsOnce
import br.app.hxpad.platform.testApp
import br.app.hxpad.platform.writes
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** What must not happen to a player's presets: snapshots 4 to 6 lost or left in another, an edit in the preset next door, half a move. */
@RunWith(SystemRunner::class)
class PresetSafetyTest {
    private val app: Application = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 50 }
    private val st get() = vm.state.value
    /** the sample, with a knob the snapshots move */
    private val sample = FakeUnit.snapshotSample()
    private val b = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }
    private val knob = b.cell

    init {
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) unit.models[id] = m.knobs.map { k ->
            when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        for (x in sample.blocks) {
            unit.models[x.model] = x.values.map { if (it is Mp.F32) Mp.F32(0f) else it }
            if (x.secondModel >= 0) unit.models[x.secondModel] = x.second.map { if (it is Mp.F32) Mp.F32(0f) else it }
        }
    }

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(10) }
    }
    private fun connect(u: FakeUnit = unit) { vm.takeBack(); vm.connectTo { u }; until("connected") { st.link == Link.Connected } }
    private fun done() { val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex; vm.renamePresetAt(at, mark); until("the jobs before $mark") { st.names.getOrNull(at) == mark } }
    private fun rested() { done(); Thread.sleep(120); done() }
    private fun count(command: Int) = unit.commands().count { it == command }
    private fun from(uri: Uri, bytes: ByteArray) = app.readsOnce(uri, bytes.inputStream())
    private fun into(uri: Uri) = ByteArrayOutputStream().also { app.writes(uri, it) }
    private fun stored(slot: Int) = Preset.decode(unit.stored[slot]!!)
    private fun Preset.value(cell: Int = knob) = blocks.first { it.cell == cell }.values[0]
    private fun Preset.at(v: Float) = blocks.first { it.cell == knob }.let { withValue(it.row, it.column, 0, Mp.F32(v)) }
    private fun shown(cell: Int = knob) = st.blocks.first { it.cell == cell }
    /** the sample with snapshots 4 to 6: in 5 the knob is at [value] */
    private fun six(value: Float = 0.25f, live: Int = 0) = unit.six(sample, emptyMap(), mapOf(Triple(1, knob, 0) to Mp.F32(value)), listOf("", "Solo", ""), live = live)

    /** A unit with More Snapshots on preset 7, which has the six; 8 has three. */
    private fun banked() {
        unit.hxtra(); unit.moreSnapshots = true
        unit.store(7, "Six", six()); unit.store(8, "Three", sample)
        connect(); vm.selectPreset(7); done()
        assertNotNull(st.secondBank)
        unit.calls.clear()
    }

    // --- 4 to 6 in backups and moves

    private fun backedUp(): ByteArray { val uri = Uri.parse("content://test/backup.zip"); val out = into(uri); vm.backup(uri); until("backed up", 60000) { st.backupResult.isNotEmpty() }; vm.clearBackupResult(); return out.toByteArray() }
    private fun restoreAll(zip: ByteArray) { val uri = Uri.parse("content://test/${System.nanoTime()}.zip"); from(uri, zip); vm.clearNotice(); vm.importPreset(uri); until("listed") { st.restore.isNotEmpty() }
        vm.restoreAll(); until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }; done() }

    @Test fun `a restore puts back snapshots 4 to 6 that changed, and writes nothing when they did not`() {
        banked()
        val zip = backedUp()
        unit.store(7, "Six", six(value = 0.9f))
        restoreAll(zip)
        assertEquals("only that preset", listOf(7), unit.saves.map { it.first })
        assertTrue(SecondBank.same(sample, six().secondBank, stored(7).secondBank))
        restoreAll(zip)
        assertEquals("and once", 1, unit.saves.size)
        unit.store(8, "Three", six())
        restoreAll(zip)
        assertNull("snapshots it did not have in the backup are gone", stored(8).secondBank)
    }

    @Test fun `on a firmware without them a restore says that 4 to 6 did not come, once`() {
        unit.store(7, "Six", six())
        connect(); val zip = backedUp()
        unit.stored[7] = FakeUnit.empty().encode()
        restoreAll(zip)
        assertEquals(sample.blocks, stored(7).blocks); assertNull(stored(7).secondBank)
        assertTrue(st.notice, "4" in st.notice.substringAfter("007"))
        restoreAll(zip)
        assertEquals("what cannot be carried is not written again and again", 1, unit.saves.size)
    }

    @Test fun `presets with six snapshots change places with them, on a firmware without them too`() {
        banked()
        unit.store(9, "Other six", six(value = 0.6f))
        vm.carryPreset(7); vm.movePreset(9, swap = true); until("moved", 60000) { !st.reordering && st.carried < 0 }; done()
        assertEquals("", st.notice); assertEquals(0, st.unfinishedMove)
        assertTrue(SecondBank.same(sample, six().secondBank, stored(9).secondBank)); assertTrue(SecondBank.same(sample, six(0.6f).secondBank, stored(7).secondBank))
        vm.lend()
        val stock = FakeUnit().also { it.store(7, "Six", six().withoutBlock(sample.blocks.last().cell)); it.store(8, "Three", sample) }
        connect(stock)
        vm.carryPreset(7); vm.movePreset(8, swap = true); until("asked", 60000) { !st.reordering && st.moveLoses != null }; done()
        assertTrue(st.moveLoses!!.names, "Six" in st.moveLoses!!.names && "Three" !in st.moveLoses!!.names)
        vm.answerMoveLoss(false); done(); assertTrue("nothing is written unasked", stock.saves.isEmpty()); assertNotNull(Preset.decode(stock.stored[7]!!).secondBank)
        vm.carryPreset(7); vm.movePreset(8, swap = true); until("asked again", 60000) { !st.reordering && st.moveLoses != null }; done()
        assertTrue("no file is left behind", Reorder.files(app.filesDir).isEmpty())
        val whole = stock.stored[7]!!.copyOf()
        java.io.File(app.filesDir, "replaced").deleteRecursively()
        vm.answerMoveLoss(true); until("moved there", 60000) { !st.reordering && stock.saves.size == 2 && st.backup == null }; done()
        // the one this firmware cannot move whole is kept as it was; the one that went whole to the other place is not
        assertEquals(listOf(7 to "Six"), vm.keptCopies().map { it.at to it.name })
        assertArrayEquals(whole, vm.keptCopies().single().file.readBytes())
        assertEquals(0, st.unfinishedMove); assertEquals(sample.blocks.size - 1, Preset.decode(stock.stored[8]!!).blocks.size)
    }

    private fun editsKept() = vm.keptCopies().filter { it.kind == "edits" }
    /** Preset 007, which has snapshots 4 to 6, open with an edit not saved. */
    private fun editedSix() {
        banked(); java.io.File(app.filesDir, "replaced").deleteRecursively()
        vm.selectPreset(7); until("on 7") { st.preset == 7 && !st.busy }; done()
        vm.setOn(sample.blocks.first().cell, !sample.blocks.first().on); until("edited") { st.modified }; done()
    }

    @Test fun `a file opened over edits of a preset with six snapshots is asked about first, and then kept`() {
        editedSix()
        val uri = Uri.parse("content://test/over.hxp"); from(uri, sample.withoutBlock(sample.blocks.first().cell).encode())
        val before = unit.buffer.encode()
        vm.importPreset(uri); until("asked") { st.dropAsk }; done()
        assertArrayEquals("nothing before the answer", before, unit.buffer.encode())
        vm.answerDrop(false); done(); assertArrayEquals(before, unit.buffer.encode()); assertEquals(0, editsKept().size)
        from(uri, sample.withoutBlock(sample.blocks.first().cell).encode())
        vm.clearNotice(); vm.importPreset(uri); until("asked again") { st.dropAsk }; vm.answerDrop(true)
        until("opened") { st.notice.isNotEmpty() }; done()
        assertEquals(1, editsKept().size)
        assertTrue(st.notice, app.getString(R.string.kept_edits_45) in st.notice)
    }

    @Test fun `a second preset tapped on the way asks before edits of snapshots 4 to 6 go, and then keeps them`() {
        editedSix()
        vm.changePreset(9); vm.changePreset(8); until("asked") { st.pendingPreset >= 0 }; done()
        assertEquals(7, st.preset); assertEquals(0, editsKept().size)
        vm.answerPending(false); until("left") { st.preset != 7 }; done()
        assertEquals(1, editsKept().size)
    }

    @Test fun `a move that drops edits says they are kept, and what the copy does not have`() {
        editedSix()
        vm.clearNotice(); vm.carryPreset(20); vm.movePreset(21, false); until("moved") { st.notice.isNotEmpty() && st.backup == null }; done()
        assertEquals(1, editsKept().size)
        assertTrue(st.notice, app.getString(R.string.kept_edits_note, "Six") in st.notice && app.getString(R.string.kept_edits_45) in st.notice)
    }

    // --- an import over a preset with the six

    /** [asked]: it would drop edits of snapshots 4 to 9, so the question comes first and is answered yes. */
    private fun open(name: String, bytes: ByteArray, asked: Boolean = false) { val uri = Uri.parse("content://test/$name"); from(uri, bytes); vm.clearNotice(); vm.importPreset(uri); if (asked) { until("asked", 60000) { st.dropAsk }; vm.answerDrop(true) }; until("opened", 60000) { st.notice.isNotEmpty() || st.restore.isNotEmpty() }; done() }

    @Test fun `an imported preset has no snapshots 4 to 6 of the one that was loaded, and a save goes to the slot the user was on`() {
        banked()
        for (playing in listOf(0, 4)) {
            vm.selectPreset(7); done(); vm.recallSnapshot(playing); done()
            open("one$playing.hxp", FakeUnit.sample().encode())
            assertTrue(st.notice, st.notice.startsWith("✓"))
            assertEquals(7, unit.current); assertEquals(7, st.preset)
            assertFalse(unit.secondBank); assertNull(st.secondBank); assertEquals(0, unit.liveBank)
            assertEquals(FakeUnit.sample().blocks, st.blocks)
        }
        vm.save(7, "New"); done()
        assertNull(stored(7).secondBank); assertEquals(FakeUnit.sample().blocks, stored(7).blocks)
    }

    @Test fun `undo after an import brings the preset back with its snapshots 4 to 6, and redo the imported one without`() {
        banked()
        open("two.hxp", sample.withoutBlock(sample.blocks.last().cell).encode())
        rested()
        vm.undo(); done()
        assertEquals(sample.blocks, st.blocks); assertTrue(unit.secondBank)
        vm.recallSnapshot(4); done()
        assertEquals(Mp.F32(0.25f), shown().values[0])
        vm.recallSnapshot(0); done()
        vm.redo(); done()
        assertEquals(sample.blocks.size - 1, st.blocks.size); assertFalse(unit.secondBank)
    }

    @Test fun `undo after an import over an edited preset gives each value of 4 to 6 to its own`() {
        // another value that nothing moves yet, of whichever block has one
        val (o, p) = sample.blocks.flatMap { x -> x.values.indices.map { x to it } }.first { (x, i) -> x.values[i] is Mp.F32 && sample.controllers.none { it.cell == x.cell && it.param == i } }
        val at = o.cell
        val two = sample.withController(at, p, 9, Mp.F32(0f), Mp.F32(1f), o.values[p], "V")
        val first = two.controllers.first { it.cell == knob && it.param == 0 && !it.bypass }
        assertTrue("its number comes before", first.index < two.controllers.first { it.cell == at && it.param == p && !it.bypass }.index)
        unit.hxtra(); unit.moreSnapshots = true
        unit.store(7, "Six", unit.six(two, emptyMap(), mapOf(Triple(1, knob, 0) to Mp.F32(0.11f), Triple(1, at, p) to Mp.F32(0.77f)), listOf("", "Solo", "")))
        connect(); vm.selectPreset(7); done()
        vm.setController(knob, 0, 0, Mp.F32(0f), Mp.F32(1f)); rested()
        open("two.hxp", sample.withoutBlock(sample.blocks.last { it.cell != at }.cell).encode(), asked = true); rested()
        vm.undo(); done()
        assertEquals("the edit is still there", two.controllers.size - 1, st.controllers.size); assertTrue(unit.secondBank)
        vm.recallSnapshot(4); done()
        assertEquals(Mp.F32(0.77f), st.blocks.first { it.cell == at }.values[p])
    }

    @Test fun `two imports in a row, and a step back gives the first with its own 4 to 6`() {
        banked(); vm.selectPreset(9); done()
        open("six.hxp", six().encode()); rested(); assertTrue(unit.secondBank)
        open("plain.hxp", sample.withoutBlock(sample.blocks.last().cell).encode(), asked = true); rested(); assertFalse(unit.secondBank)
        vm.undo(); done()
        assertTrue("those of the first import, not the slot's", unit.secondBank); assertEquals("Solo", unit.secondNames[1])
        vm.undo(); done(); assertFalse(unit.secondBank)
        vm.redo(); done(); assertTrue(unit.secondBank)
    }

    @Test fun `a preset file with six snapshots brings them, and says so where the firmware has none`() {
        banked(); vm.selectPreset(8); done()
        open("six.hxp", six().encode())
        assertTrue(unit.secondBank); assertEquals("Solo", unit.secondNames[1]); assertEquals(8, unit.current)
        vm.lend(); unit.again(); unit.moreSnapshots = false; connect()
        open("six2.hxp", six().encode())
        assertTrue(st.notice, "4" in st.notice)
    }

    @Test fun `a file of HX Edit is built in the first bank whatever plays`() {
        banked()
        val uri = Uri.parse("content://test/out.hlx"); val out = into(uri)
        vm.exportPreset(8, hlx = true); vm.exportTo(uri); until("exported") { st.notice.isNotEmpty() }
        vm.recallSnapshot(4); done()
        open("in.hlx", out.toByteArray())
        assertTrue(st.notice, st.notice.startsWith("✓"))
        assertEquals(0, unit.liveBank); assertFalse(unit.secondBank); assertEquals(7, unit.current)
        assertEquals(sample.blocks.map { it.cell to it.on }, unit.buffer.blocks.map { it.cell to it.on })
        for (i in sample.snapshots.indices) if (sample.snapshots[i].valid) assertEquals("snapshot ${i + 1}", sample.blocks.map { sample.snapshotStates(i)[it.cell] }, sample.blocks.map { unit.buffer.snapshotStates(i)[it.cell] })
    }

    // --- undo between the banks

    @Test fun `undo of a change made in snapshot 5 goes back there, and one of the first bank leaves 5 alone`() {
        // the edit buffer is as snapshot 2 while 5 plays: what 1 has is in its own record
        fun ofFirst() = unit.buffer.let { p -> p.snapshotValue(0, p.controllers.first { it.cell == knob && it.param == 0 && it.source == 9 }.index)!!.first }
        banked()
        vm.setValue(knob, 0, Mp.F32(0.7f)); rested()                       // in snapshot 1
        vm.recallSnapshot(4); done()
        vm.setValue(knob, 0, Mp.F32(0.8f)); rested()                       // in snapshot 5
        vm.recallSnapshot(0); done()
        vm.undo(); done()
        assertEquals("snapshot 5's change is undone in 5", 4, st.snapshot); assertEquals(Mp.F32(0.25f), shown().values[0])
        assertEquals("snapshot 1 keeps its own", Mp.F32(0.7f), ofFirst())
        vm.undo(); done()
        assertEquals("and the first bank's in the first", 0, unit.liveBank); assertEquals(b.values[0], unit.buffer.value())
        assertEquals(Mp.F32(0.25f), unit.secondValues[Triple(1, knob, 0)])
        vm.redo(); done(); vm.redo(); done()
        assertEquals(4, st.snapshot); assertEquals(Mp.F32(0.8f), shown().values[0]); assertEquals(Mp.F32(0.7f), ofFirst())
    }

    @Test fun `the preset loaded again while snapshot 5 plays starts its steps over`() {
        banked()
        vm.recallSnapshot(4); done()
        vm.setValue(knob, 0, Mp.F32(0.8f)); rested()
        vm.selectPreset(7); rested()
        assertFalse(st.canUndo); assertEquals(0, unit.liveBank)
        vm.undo(); done()
        assertEquals(b.values[0], unit.buffer.value()); assertEquals(Mp.F32(0.25f), unit.secondValues[Triple(1, knob, 0)])
    }

    // --- the preset changed on the unit

    /** The unit goes to preset 8, and has not said so. */
    private fun elsewhere() { unit.current = 8; unit.buffer = sample.at(0.44f); unit.bufferName = "Next door" }

    @Test fun `an edit is not made to a preset the unit went to unnoticed`() {
        unit.store(7, "Sample", sample); connect(); vm.selectPreset(7); done()
        for (what in listOf({ vm.undo() }, { vm.remove(knob) }, { vm.clearBlocks() }, { vm.setSnapshotFollows(knob, false) }, { vm.setInputSource(3) })) {
            vm.selectPreset(7); done(); vm.setValue(knob, 0, Mp.F32(0.7f)); rested(); assertTrue(st.canUndo)
            vm.clearNotice(); unit.calls.clear(); elsewhere()
            what(); done()
            assertEquals("nothing is written", 0, count(0x15)); assertEquals(Mp.F32(0.44f), unit.buffer.value())
            assertEquals(8, st.preset); assertTrue(st.notice, st.notice.startsWith("!"))
        }
    }

    @Test fun `another preset on the unit is noticed at once while the readings wait`() {
        unit.store(7, "Sample", sample); connect(); vm.selectPreset(7); rested()
        val end = System.currentTimeMillis() + 3500
        while (System.currentTimeMillis() < end) { unit.tell(); Thread.sleep(40) }        // readings that bring nothing new: the next ones wait longer and longer
        elsewhere(); unit.tell()
        until("the other preset on the screen", 1500) { st.preset == 8 }
    }

    // --- the ends, the split and the merge in snapshot 5

    @Test fun `a value of the output turned while snapshot 5 plays stays on the screen and is undone`() {
        banked(); vm.recallSnapshot(4); done()
        val was = unit.buffer.endValues(9); val i = was.indexOfFirst { it is Mp.F32 }
        val merge = unit.buffer.routing(Preset.MERGE)!!.values; val m = merge.indexOfFirst { it is Mp.F32 }
        vm.setEndValue(HxViewModel.OUT, i, Mp.F32(0.31f)); rested()
        assertEquals(Mp.F32(0.31f), st.output[i]); assertTrue(st.canUndo)
        val split = st.merge != null
        if (split) { vm.setEndValue(4, m, Mp.F32(0.32f)); rested(); assertEquals(Mp.F32(0.32f), st.merge!!.values[m]); vm.undo(); done(); assertEquals(merge[m], unit.buffer.routing(Preset.MERGE)!!.values[m]) }
        vm.undo(); done()
        assertEquals(was, unit.buffer.endValues(9)); assertEquals(was[i], st.output[i]); assertEquals(4, st.snapshot)
    }

    @Test fun `a cab's value turned while snapshot 5 plays is a step`() {
        banked()
        val other = sample.blocks.first { it.cell != knob }.cell
        vm.setCab(other, vm.catalog.browser.first { it.first == "cab" }.second.first { (_, m) -> m.knobs.any { it.type == "float" } }.first); done()
        vm.recallSnapshot(4); done()
        val pair = shown(other)
        val i = pair.second.indexOfFirst { it is Mp.F32 }
        vm.setSecondValue(pair.cell, i, Mp.F32(0.31f)); rested()
        assertEquals(Mp.F32(0.31f), shown(pair.cell).second[i]); assertTrue(st.canUndo)
        vm.undo(); done()
        assertEquals(pair.second[i], unit.buffer.blocks.first { it.cell == pair.cell }.second[i])
    }

    // --- copying and recalling

    @Test fun `a block copied while snapshot 5 plays is copied as it is heard`() {
        banked(); vm.recallSnapshot(4); done()
        val on = shown().on; vm.setOn(knob, !on); done()
        vm.copyBlock(knob); done()
        val clip = vm.clip.value!!
        assertEquals(Mp.F32(0.25f), clip.values[0]); assertEquals(!on, clip.on)
        assertEquals("the first bank's snapshots are not touched by it", sample.snapshots.indices.map { if (sample.snapshots[it].valid) sample.snapshotStates(it)[knob] else null }.drop(1), clip.states.drop(1))
    }

    @Test fun `a snapshot of the first bank recalled reads the preset once, and is no step`() {
        unit.store(7, "Sample", sample); connect(); vm.selectPreset(7); rested()
        vm.setValue(knob, 0, Mp.F32(0.7f)); rested(); Thread.sleep(100); unit.calls.clear()
        vm.recallSnapshot(1); until("recalled") { unit.snapshot == 1 && !st.busy }; Thread.sleep(500)
        assertEquals(1, count(0x16)); assertEquals(1, st.snapshot)
        vm.undo(); done()
        assertEquals("the step before the recall is the one undone", b.values[0], unit.buffer.value())
        assertFalse(st.canUndo)
    }

    // --- exports

    @Test fun `an export in HX Edit's format says that snapshots 4 to 6 do not go`() {
        banked()
        for (i in unit.stored.indices) if (unit.stored[i] == null) unit.store(i, unit.names[i], FakeUnit.empty())
        val uri = Uri.parse("content://test/a.hlx"); into(uri)
        vm.exportPreset(7, hlx = true); vm.exportTo(uri); until("exported") { st.notice.isNotEmpty() }
        assertTrue(st.notice, "4" in st.notice.replace("007", ""))
        vm.clearNotice(); vm.exportPreset(8, hlx = true); val u2 = Uri.parse("content://test/b.hlx"); into(u2); vm.exportTo(u2); until("exported") { st.notice.isNotEmpty() }
        assertEquals(app.getString(R.string.export_done, 8), st.notice)
        vm.clearNotice(); vm.exportSetlist(); val u3 = Uri.parse("content://test/c.hls"); into(u3); vm.exportTo(u3); until("the setlist", 60000) { st.notice.isNotEmpty() }
        assertTrue(st.notice, st.notice.startsWith("✓") && "007" in st.notice)
    }

    @Test fun `a setlist that cannot be written deletes the file only when it was made for it`() {
        val gone = deletions()
        unit.stored[3] = ByteArray(200) { 7 }
        connect()
        for ((name, held, deleted) in listOf(Triple("old", "a setlist".toByteArray(), false), Triple("new", ByteArray(0), true))) {
            gone.forget()
            val uri = Uri.parse("content://docs.test/document/$name"); from(uri, held); into(uri)
            vm.clearNotice(); vm.exportSetlist(); vm.exportTo(uri); until("told", 60000) { st.notice.startsWith("!") }; done()
            assertEquals(name, deleted, gone.any)
        }
    }

    // --- a whole write the unit does not take

    @Test fun `a split that cannot be moved leaves the blocks where they were`() {
        connect()
        val id = vm.catalog.browser.first { it.first == "delay" }.second.first().first
        vm.setModel(1, id); vm.setModel(13, id); done()
        vm.clearMessage()
        for (refuse in listOf({ unit.ignoreWrites = 1 }, { unit.refuse[FakeUnit.EDITOR to 0x15] = 2L to -3L })) {
            refuse(); val moves = count(0x2b)
            assertFalse(st.splitAt == 5); vm.setRoutingPosition(HxViewModel.SPLIT, 5); done()
            unit.refuse.clear()
            assertEquals(listOf(1, 13), unit.buffer.blocks.map { it.cell }.sorted()); assertEquals(listOf(1, 13), st.blocks.map { it.cell }.sorted())
            assertEquals("out of its way, and back", moves + 2, count(0x2b)); assertTrue(st.message.isNotEmpty()); vm.clearMessage()
        }
    }

    @Test fun `a paste under another block is whole though the unit takes no whole preset then`() {
        connect(); vm.selectPreset(20); done()
        vm.setModel(3, FakeUnit.PAN); done()
        vm.setValue(3, 0, Mp.F32(0.9f)); vm.setOn(3, false); done()
        vm.setController3(); vm.copyBlock(3); done()
        unit.guardsColumns = true
        vm.pasteBlock(13); done()
        val got = unit.buffer.blocks.first { it.cell == 13 }
        assertEquals(Mp.F32(0.9f), got.values[0]); assertFalse(got.on)
        assertTrue("what the unit put on it is said: ${st.notice}", st.notice.isNotEmpty())
        assertEquals("", st.message)
    }
    /** nothing moves the copied block's value */
    private fun HxViewModel.setController3() { unit.buffer = unit.buffer.withoutAssignments(3) }

    // --- the unfinished move

    @Test fun `the demonstration neither offers a unit's unfinished move nor takes its file`() {
        val file = File(app.filesDir, "preset-move.zip")
        Reorder.keep(file, listOf(Reorder.Place(10, "A", sample.encode()), Reorder.Place(11, "B", sample.withTempo(77f).encode())))
        vm.connectDemo(); until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }; Thread.sleep(500)
        assertEquals(0, st.unfinishedMove)
        vm.finishMove(); Thread.sleep(300)
        assertTrue(file.exists())
        // and what is moved there leaves nothing for a unit
        vm.carryPreset(0); vm.movePreset(3, swap = true); until("moved", 60000) { !st.reordering && st.carried < 0 && st.backup == null }
        assertEquals(listOf(file), Reorder.files(app.filesDir))
    }

    @Test fun `a move whose positions are all empty is offered as unsure, and put off it stays kept`() {
        val file = File(app.filesDir, "preset-move.zip")
        val places = listOf(Reorder.Place(10, "A", sample.encode()), Reorder.Place(11, "B", FakeUnit.empty().encode()))
        Reorder.keep(file, places); val kept = file.readBytes()
        connect(); until("offered") { st.unfinishedMove == 2 }
        assertTrue(st.moveUnsure)
        vm.leaveMove(); done()
        assertEquals(0, st.unfinishedMove); assertArrayEquals(kept, file.readBytes()); assertTrue(unit.saves.isEmpty())
        // on the unit it is of, one position tells
        vm.lend(); unit.again(); unit.store(11, "A", sample)
        connect(); until("offered again") { st.unfinishedMove == 2 }
        assertFalse(st.moveUnsure)
        vm.finishMove(); until("finished", 60000) { !st.reordering && st.unfinishedMove == 0 && !file.exists() }
        assertEquals(sample.blocks, stored(10).blocks); assertTrue(stored(11).blocks.isEmpty())
    }

    // --- a build with nine snapshots

    /** the sample with 8 at [value], and with [second] 5 at a quarter */
    private fun nine(value: Float = 0.75f, second: Boolean = true) = unit.nine(sample, emptyMap(), mapOf(Triple(1, knob, 0) to Mp.F32(0.25f), Triple(4, knob, 0) to Mp.F32(value)), listOf("", "Solo", "", "", "Outro", ""), second = second)
    /** Preset 7 has the nine, 8 three, 9 has 7 to 9 and no 4 to 6. */
    private fun ninefold() {
        unit.nineSnapshots = true; banked()
        unit.store(7, "Nine", nine()); unit.store(9, "No six", nine(second = false))
        vm.selectPreset(8); done(); vm.selectPreset(7); done()
        unit.calls.clear()
    }

    @Test fun `the bar has the snapshots a preset has, 7 to 9 with or without 4 to 6`() {
        ninefold()
        assertEquals(listOf("", "Solo", ""), st.secondBank); assertEquals(listOf("", "Outro", ""), st.thirdBank); assertEquals("Outro", st.snapshotName(7))
        vm.selectPreset(9); done()
        assertNull(st.secondBank); assertEquals("Outro", st.snapshotName(7)); assertNull(st.snapshotName(4))
        vm.recallSnapshot(7); done()
        assertEquals(7, st.snapshot); assertTrue(st.otherBank); assertEquals(Mp.F32(0.75f), shown().values[0])
        vm.renameSnapshot(8, "End"); done(); assertEquals("End", st.snapshotName(8))
        vm.recallSnapshot(4); done()
        assertFalse("one the preset has not is not made by asking for it", unit.secondBank); assertEquals(7, st.snapshot)
        vm.selectPreset(8); done()
        assertNull(st.secondBank); assertNull(st.thirdBank)
    }

    /** Asks for a colour of every snapshot and gives the ones the unit was sent. */
    private fun coloured(): List<Int> { unit.calls.clear(); val sent = (0..8).filter { n -> val was = count(0x65); vm.setSnapshotColour(n, 4); done()
        (if (n < 3) unit.buffer.snapshots[n].colour else unit.secondColours[n - 3]) == 4 && (n < 3 || count(0x65) > was) }; assertEquals("none was played", 0, st.snapshot); return sent }

    @Test fun `colours go to any of the nine on a build that gives nine`() {
        unit.bankColours = true; ninefold()
        assertEquals(9, st.bankColours!!.size); assertNotNull(st.thirdBank)
        assertEquals((0..8).toList(), coloured()); assertEquals(4, st.snapshotColour(7))
    }

    @Test fun `a build with nine names and six colours is asked for those of 1 to 6 alone`() {
        unit.bankColours = true; unit.coloursGiven = 6; ninefold()
        assertEquals(6, st.bankColours!!.size); assertNotNull(st.snapshotColour(5)); assertNull(st.snapshotColour(6))
        assertEquals((0..5).toList(), coloured())
        vm.recallSnapshot(7); done(); vm.setSnapshotColour(7, 2); done()
        assertEquals(7, st.snapshot); assertEquals(0, unit.secondColours[4])
    }

    @Test fun `a build with nine names and no colours, or a number of them that is no build's, has those of 1 to 3`() {
        ninefold()
        assertNull(st.bankColours); assertNull(st.snapshotColour(7)); assertEquals((0..2).toList(), coloured())
        vm.lend(); unit.again(); unit.bankColours = true; unit.coloursGiven = 7; connect()
        assertNull(st.bankColours); assertNull(st.snapshotColour(4)); assertNull(st.snapshotColour(6))
    }

    @Test fun `a name goes to 7 to 9, played or not`() {
        ninefold()
        vm.renameSnapshot(8, "End"); done(); assertEquals("End", unit.secondNames[5]); assertEquals("End", st.snapshotName(8)); assertEquals(0, st.snapshot)
        vm.recallSnapshot(7); done(); vm.renameSnapshot(7, "Lead"); done()
        assertEquals("Lead", unit.secondNames[4]); assertEquals("Lead", st.snapshotName(7)); assertEquals(7, st.snapshot); assertEquals(0, unit.buffer.snapshots.count { it.name == "Lead" })
    }

    @Test fun `what is edited while 8 plays stays in it and on the screen`() {
        ninefold(); vm.recallSnapshot(7); done()
        val on = shown().on; val out = unit.buffer.endValues(9).indexOfFirst { it is Mp.F32 }
        vm.setValue(knob, 0, Mp.F32(0.6f)); vm.setOn(knob, !on); vm.setEndValue(HxViewModel.OUT, out, Mp.F32(0.31f)); rested()
        assertEquals(Mp.F32(0.6f), shown().values[0]); assertEquals(!on, shown().on); assertEquals(Mp.F32(0.31f), st.output[out])
        assertEquals(Mp.F32(0.6f), unit.secondValues[Triple(4, knob, 0)]); assertEquals(Mp.F32(0.25f), unit.secondValues[Triple(1, knob, 0)]); assertEquals(b.values[0], unit.buffer.value())
        val gone = sample.blocks.first { it.cell != knob }.cell
        vm.remove(gone); done()
        assertEquals("a block out is a whole write, and 8 plays on", 7, st.snapshot); assertTrue(st.blocks.none { it.cell == gone }); assertEquals(Mp.F32(0.6f), shown().values[0])
        vm.recallSnapshot(0); done(); assertEquals(b.values[0], shown().values[0]); assertEquals(on, shown().on)
        vm.recallSnapshot(7); done(); assertEquals(Mp.F32(0.6f), shown().values[0]); assertEquals(!on, shown().on)
    }

    @Test fun `a snapshot of 7 to 9 is copied and pasted among them`() {
        ninefold(); vm.recallSnapshot(7); done()
        vm.copySnapshot(); done(); assertEquals(7, st.snapCopied); assertEquals("it is told by its name", app.getString(R.string.copied, "Outro"), vm.told.value?.second)
        vm.recallSnapshot(8); done(); vm.pasteSnapshot(); done()
        assertEquals(8, st.snapshot); assertEquals(Mp.F32(0.75f), shown().values[0]); assertEquals("Outro", st.snapshotName(8)); assertEquals(b.values[0], unit.buffer.value())
    }

    @Test fun `what is chosen and changed on the unit in 7 to 9 is followed`() {
        ninefold()
        unit.chosen(7); until("snapshot 8") { st.snapshot == 7 && shown().values[0] == Mp.F32(0.75f) }
        unit.turned(knob, 0, Mp.F32(0.4f))
        until("the knob") { shown().values[0] == Mp.F32(0.4f) }
        unit.chosen(4); until("snapshot 5") { st.snapshot == 4 && shown().values[0] == Mp.F32(0.25f) }
        unit.chosen(1); until("snapshot 2") { st.snapshot == 1 && !st.otherBank && shown().values[0] == unit.buffer.value() }
    }

    @Test fun `undo of a change made in snapshot 8 goes back there, from the first bank and from 4 to 6`() {
        ninefold()
        for (slot in listOf(7, 9)) for (left in listOf(0, 4)) {
            if (slot == 9 && left == 4) continue
            vm.selectPreset(8); done(); vm.selectPreset(slot); done(); vm.recallSnapshot(7); done()
            vm.setValue(knob, 0, Mp.F32(0.8f)); rested()
            vm.recallSnapshot(left); done()
            vm.undo(); done()
            assertEquals("preset $slot from $left", 7, st.snapshot); assertEquals(Mp.F32(0.75f), shown().values[0]); assertEquals(b.values[0], unit.buffer.value())
            assertEquals(if (slot == 7) Mp.F32(0.25f) else null, unit.secondValues[Triple(1, knob, 0)])
            vm.recallSnapshot(left); done(); vm.redo(); done()
            assertEquals(7, st.snapshot); assertEquals(Mp.F32(0.8f), shown().values[0])
        }
    }

    /** kazt81's preset 002 has nine: any snapshot change made the app ask on leaving (hxpad issue 7, 27/12/2026). */
    @Test fun `leaving a preset with nine snapshots after recalls alone asks nothing, and after any edit in them asks`() {
        ninefold()
        fun back() { vm.answerPending(false); done(); vm.selectPreset(7); done(); assertEquals(7, st.preset) }
        for (n in listOf(4, 7, 0, 5)) { vm.recallSnapshot(n); done() }
        assertTrue(st.modified)
        vm.changePreset(8); until("left") { st.preset == 8 && st.pendingPreset < 0 }
        vm.selectPreset(7); done()
        unit.chosen(4); done(); rested()                     // with the foot
        vm.changePreset(8); until("left too") { st.preset == 8 && st.pendingPreset < 0 }
        vm.selectPreset(7); done()
        for ((what, edit) in listOf<Pair<String, () -> Unit>>("a value here" to { vm.setValue(knob, 0, Mp.F32(0.8f)) }, "a value on the unit" to { unit.turned(knob, 0, Mp.F32(0.6f)) },
                "a name here" to { vm.renameSnapshot(4, "Mine") }, "a name on the unit" to { unit.secondNames[4] = "Unit's" })) {
            vm.recallSnapshot(4); done(); edit(); rested(); vm.recallSnapshot(0); done()
            vm.changePreset(8); until("asked about $what") { st.pendingPreset == 8 }; done()
            assertEquals(7, st.preset); assertEquals(7, unit.current)
            back()
        }
        assertTrue(unit.saves.isEmpty())
    }

    /** hxpad issue 7, 29/12/2026 (kazt81): a build that adds knobs after a model's own, over a preset saved without them. */
    @Test fun `knobs the firmware adds to a preset saved without them are not asked about, and one of them turned is`() {
        ninefold()
        val b = unit.buffer.blocks.first { it.cell == knob }
        unit.tails = mapOf(b.model to listOf(Mp.F32(19.9f))); unit.endsTail = listOf(Mp.F32(0f), Mp.F32(-120f))
        vm.selectPreset(8); done(); vm.selectPreset(7); done(); assertEquals(b.values.size + 1, shown().values.size)
        for (n in listOf(1, 4, 6, 8, 0)) { vm.recallSnapshot(n); done() }
        assertTrue(st.modified); vm.changePreset(8); until("left") { st.preset == 8 && st.pendingPreset < 0 }
        vm.selectPreset(7); done(); vm.recallSnapshot(1); done(); unit.turned(knob, b.values.size, Mp.F32(300f)); rested(); vm.recallSnapshot(0); done()
        vm.changePreset(8); until("asked") { st.pendingPreset == 8 }
    }

    /** hxpad issue 7, 29/12/2026 (kazt81's preset 002, on 0.1.565): the same, in a preset that opens in snapshot 5. */
    @Test fun `knobs the firmware adds are not asked about in a preset that opens in snapshot 5 either`() {
        ninefold()
        val b = unit.buffer.blocks.first { it.cell == knob }
        vm.recallSnapshot(4); done(); vm.save(7, "Nine"); done()
        unit.tails = mapOf(b.model to listOf(Mp.F32(19.9f))); unit.endsTail = listOf(Mp.F32(0f), Mp.F32(-120f))
        fun open() { vm.selectPreset(8); done(); vm.selectPreset(7); done(); assertEquals(4, st.snapshot); assertEquals(b.values.size + 1, shown().values.size) }
        open(); for (n in listOf(1, 4, 6, 8)) { vm.recallSnapshot(n); done() }
        assertTrue(st.modified); vm.changePreset(8); until("left") { st.preset == 8 && st.pendingPreset < 0 }
        for (at in listOf(0, b.values.size)) for (stay in listOf(true, false)) {
            open(); unit.turned(knob, at, Mp.F32(0.3f)); rested(); if (!stay) { vm.recallSnapshot(1); done() }
            vm.changePreset(8); until("asked, value $at, $stay") { st.pendingPreset == 8 }; vm.answerPending(false); done()
        }
    }

    /** Seen on a unit, 28/12/2026: 13 of 126 presets open with no blocks on a build with other features, and a save would leave nothing of them. */
    @Test fun `a preset the firmware opens empty is not asked about after a recall, and is never saved over`() {
        ninefold(); val was = unit.stored[7]!!.copyOf()
        unit.takes = { it.blocks.isEmpty() }
        vm.selectPreset(9); done(); vm.selectPreset(7); done(); assertTrue(st.blocks.isEmpty())
        vm.recallSnapshot(1); done(); vm.changePreset(9); until("left") { st.preset == 9 && st.pendingPreset < 0 }
        for (slot in listOf(7, 9)) { vm.selectPreset(7); done(); vm.save(slot, "Nine"); done()
            assertEquals(app.getString(R.string.save_opened_empty), st.message) }
        assertTrue(unit.saves.isEmpty()); assertArrayEquals(was, unit.stored[7])
    }

    @Test fun `a preset already edited in snapshot 5 when the app connects is asked about`() {
        ninefold()
        vm.recallSnapshot(4); done(); vm.lend()
        unit.turned(knob, 0, Mp.F32(0.6f)); unit.again()
        vm.takeBack(); vm.connectTo { unit }; until("connected again") { st.link == Link.Connected }; done()
        vm.changePreset(8); until("asked") { st.pendingPreset == 8 }
        assertEquals(7, unit.current)
    }

    @Test fun `an import leaves none of 4 to 9 behind, and its undo brings back what the slot has`() {
        ninefold()
        for (slot in listOf(7, 9)) for (playing in listOf(0, 7)) {
            vm.selectPreset(8); done(); vm.selectPreset(slot); done(); vm.recallSnapshot(playing); done()
            open("n$slot$playing.hxp", sample.withoutBlock(sample.blocks.last().cell).encode()); rested()
            assertTrue(st.notice, st.notice.startsWith("✓")); assertEquals(slot, st.preset)
            assertFalse(unit.secondBank || unit.thirdBank); assertNull(st.thirdBank)
            vm.undo(); done()
            // with 8 playing it lands on 2, the one of its place in the first bank, as that one is saved
            assertEquals(playing % 3, st.snapshot)
            val states = sample.snapshotStates(playing % 3); assertEquals(sample.blocks.map { if (sample.snapshotFollows(it.cell) && playing != 0) states[it.cell] else it.on }, st.blocks.map { it.on })
            assertEquals(slot == 7, unit.secondBank); assertTrue(unit.thirdBank); assertEquals("Outro", st.snapshotName(7))
            if (playing != 0) { vm.recallSnapshot(0); done() }
            assertEquals("and 1 is as saved", sample.blocks, st.blocks)
            vm.redo(); done()
            assertFalse(unit.secondBank || unit.thirdBank)
        }
        open("nine.hxp", nine(0.6f).encode())
        assertTrue(st.notice, st.notice.startsWith(app.getString(R.string.import_done))); assertTrue(unit.secondBank && unit.thirdBank)
    }

    @Test fun `a restore and a move carry 7 to 9`() {
        ninefold()
        val zip = backedUp()
        unit.store(7, "Nine", nine(0.9f)); unit.store(9, "No six", sample)
        restoreAll(zip)
        assertEquals(listOf(7, 9), unit.saves.map { it.first }.sorted())
        assertTrue(SecondBank.same(sample, nine().thirdBank, stored(7).thirdBank)); assertNotNull(stored(9).thirdBank); assertNull(stored(9).secondBank)
        restoreAll(zip); assertEquals("and once", 2, unit.saves.size)
        vm.carryPreset(9); vm.movePreset(8, swap = true); until("moved", 60000) { !st.reordering && st.carried < 0 }; done()
        assertNotNull(stored(8).thirdBank); assertFalse(stored(9).hasMoreSnapshots)
    }

    @Test fun `on a firmware with six a restore says that 7 to 9 did not come, once, and a move ends`() {
        ninefold(); val zip = backedUp()
        vm.lend(); unit.again(); unit.nineSnapshots = false; connect()
        unit.stored[7] = FakeUnit.empty().encode(); unit.stored[9] = FakeUnit.empty().encode(); unit.saves.clear()
        restoreAll(zip)
        assertNotNull(stored(7).secondBank); assertNull(stored(7).thirdBank); assertEquals(sample.blocks, stored(9).blocks)
        assertTrue(st.notice, "007" in st.notice && "009" in st.notice)
        restoreAll(zip); assertEquals("not again and again", 2, unit.saves.size); assertFalse(st.notice, "007" in st.notice)
        unit.store(7, "Nine", nine())
        vm.carryPreset(7); vm.movePreset(8, swap = true); until("asked", 60000) { !st.reordering && st.moveLoses != null }; done()
        vm.answerMoveLoss(true); until("moved", 60000) { !st.reordering && unit.saves.size == 4 && st.backup == null }; done()
        assertEquals(0, st.unfinishedMove); assertNotNull(stored(8).secondBank)
        open("nine2.hxp", nine().encode())
        assertTrue(st.notice, st.notice != app.getString(R.string.import_done) && "4" in st.notice)
    }

    @Test fun `an export in HX Edit's format says that 7 to 9 do not go either`() {
        ninefold()
        val uri = Uri.parse("content://test/n.hlx"); into(uri)
        vm.clearNotice(); vm.exportPreset(9, hlx = true); vm.exportTo(uri); until("exported") { st.notice.isNotEmpty() }
        assertEquals(app.getString(R.string.export_done, 9) + "\n\n" + app.getString(R.string.export_no_second, "009"), st.notice)
        assertFalse(st.notice, " 6" in st.notice)
    }

    // --- presets that differ in little

    /** the sample with a second row, one block under another */
    private val paired: Preset by lazy { sample.blocks.first { it.row == 0 && it.values.isNotEmpty() }.let { x -> unit.buffer = sample; unit.hxtra(moreBlocks = true)
        unit.edited { setModel(x.cell + 10, x.model) }; unit.buffer.withRoutingPosition(Preset.SPLIT, 1).withRoutingPosition(Preset.MERGE, 9) } }
    /** what a player may set and nothing else tells */
    private val oneThing: Map<String, Preset> by lazy { paired.controllers.first { it.source == 9 }.let { c -> mapOf(
        "the rows" to paired.withRows(Preset.SERIAL),
        "the split's place" to paired.withRoutingPosition(Preset.SPLIT, 2),
        "the merge's place" to paired.withRoutingPosition(Preset.MERGE, 8),
        "the input's gate" to paired.withEndValues(0, paired.endValues(0).toMutableList().also { it[0] = Mp.Bool(!(it[0] as Mp.Bool).value) }),
        "the output's level" to paired.withEndValues(9, paired.endValues(9).toMutableList().also { it[1] = Mp.F32(-7f) }),
        "the impedance" to paired.withInput(3, paired.inputPad), "the pad" to paired.withInput(paired.inputImpedance, !paired.inputPad),
        "Snapshot Bypass" to paired.withSnapshotFollows(knob, !paired.snapshotFollows(knob)),
        "a value in a snapshot" to paired.withSnapshotValue(1, c.index, Mp.F32(0.123f))) } }
    private fun moved(from: Int, to: Int, swap: Boolean) { vm.clearNotice(); vm.carryPreset(from); vm.movePreset(to, swap); until("moved", 60000) { !st.reordering && st.carried < 0 && st.backup == null }; done() }
    @Test fun `a cell with nothing in it is on or off to nobody, a block and the mark of a visited snapshot are not`() {
        val p = sample.withSnapshotValid(1, true); val block = p.blocks.first().cell
        val empty = (Preset.ROW_A + Preset.ROW_B).first { c -> p.blocks.none { it.cell == c } }
        fun flipped(cell: Int) = p.withSnapshotState(1, cell, !p.snapshotStates(1)[cell])
        assertTrue(alike(p, flipped(empty).encode()))
        assertFalse(alike(p, flipped(block).encode()))
        assertFalse(alike(p, p.withSnapshotValid(1, false).encode()))
        assertTrue("one the backup never visited says nothing", alike(p.withSnapshotValid(1, false), p.encode()))
    }

    private fun alike(a: Preset, b: ByteArray?) = Backup.sameForAPlayer(b!!, a.encode())

    @Test fun `two presets that differ in one thing are two presets`() {
        assertTrue(paired.snapshots[1].valid)
        for ((what, p) in oneThing) { assertFalse(what, alike(paired, p.encode())); assertFalse(what, alike(p, paired.encode())); assertTrue(what, alike(p, p.encode())) }
        // what a unit makes its own way: the merge at the end in series; a firmware without More Blocks has no rows to tell apart
        assertTrue(alike(paired.withRoutingPosition(Preset.MERGE, 7).withRows(Preset.SERIAL), oneThing.getValue("the rows").encode()))
        assertTrue(Backup.sameForAPlayer(paired.encode(), oneThing.getValue("the rows").encode(), rows = false))
    }

    @Test fun `the same assignments under other numbers are not the same where snapshots 4 to 9 go by them`() {
        val (x, two) = sample.blocks.firstNotNullOf { x -> x.values.indices.filter { i -> x.values[i] is Mp.F32 && sample.controllers.none { it.cell == x.cell && it.param == i } }.takeIf { it.size >= 2 }?.let { x to it.take(2) } }
        fun with(order: List<Int>) = order.fold(sample) { p, i -> p.withController(x.cell, i, 9, Mp.F32(0f), Mp.F32(1f), x.values[i], "V") }
        val a = with(two); val b = with(two.reversed())
        fun numbers(p: Preset) = two.map { i -> p.controllers.first { it.cell == x.cell && it.param == i }.index }
        assertEquals("each has the other's number", numbers(a), numbers(b).reversed())
        assertTrue("with three snapshots nobody can tell", alike(a, b.encode()))
        val bank = unit.six(a, emptyMap(), mapOf(Triple(1, x.cell, two[0]) to Mp.F32(0.11f), Triple(1, x.cell, two[1]) to Mp.F32(0.77f))).secondBank
        val mine = a.withSecondBank(bank); val other = b.withSecondBank(bank)
        assertTrue(alike(mine, mine.encode())); assertFalse("4 to 6 would play the one's value on the other", alike(mine, other.encode()))
    }

    @Test fun `a preset moved past one that differs from it in little is not lost`() {
        oneThing; connect()
        for ((what, p) in oneThing) {
            unit.store(1, "A", paired); unit.store(2, "A too", p); unit.store(3, "C", FakeUnit.empty())
            moved(1, 3, swap = false)
            assertEquals(what, "", st.notice); assertEquals(what, 0, st.unfinishedMove)
            assertTrue(what, alike(p, unit.stored[1])); assertTrue(what, stored(2).blocks.isEmpty()); assertTrue(what, alike(paired, unit.stored[3]))
            assertEquals(listOf("A too", "C", "A"), unit.names.subList(1, 4))
        }
        unit.store(1, "A", paired); unit.store(2, "B", oneThing.getValue("the rows"))
        moved(1, 2, swap = true)
        assertEquals(listOf(Preset.SERIAL, Preset.PARALLEL), listOf(stored(1).rows, stored(2).rows))
    }

    /** [sample] with two MIDI CCs and the first of them taken away on the unit, which leaves its number free. */
    private fun gapped(): Preset {
        val b = sample.blocks.first { x -> x.values.indices.count { i -> x.values[i] is Mp.F32 && sample.controllers.none { c -> c.cell == x.cell && c.param == i } } >= 3 }; val at = b.values.indices.filter { b.values[it] is Mp.F32 && sample.controllers.none { c -> c.cell == b.cell && c.param == it } }
        val s = br.app.hxpad.core.Session(FakeUnit().also { u -> u.models.putAll(unit.models); u.store(0, "X", sample); u.buffer = sample })
        val had = sample.controllers.size
        for ((i, p) in at.take(3).withIndex()) s.assignController(b.cell, p, Preset.MIDI_CC, 30 + i)
        s.assignController(b.cell, at[0], 0)
        return s.preset().also { p -> assertEquals("a number is free", had + 2, p.controllers.size); assertTrue(p.controllers.map { it.index }.sorted() != p.controllers.indices.toList()) }
    }

    @Test fun `a preset with a free number among its assignments moves, is finished and is restored once`() {
        val gap = gapped(); connect()
        unit.store(1, "Gap", gap); unit.store(2, "B", sample)
        moved(1, 2, swap = true)
        assertEquals("", st.notice); assertEquals(0, st.unfinishedMove)
        fun ccs(p: Preset) = p.controllers.map { listOf(it.source, it.cell, it.param, it.number) }.toSet()
        assertEquals("every assignment came", ccs(gap), ccs(stored(2))); assertTrue(alike(sample, unit.stored[1]))
        // cut short after the first
        val file = File(app.filesDir, "preset-move.zip"); vm.lend(); unit.again()
        Reorder.keep(file, listOf(Reorder.Place(1, "Gap", gap.encode()), Reorder.Place(2, "B", sample.encode())))
        unit.store(1, "Gap", gap.dense()); unit.store(2, "Gap", gap)
        connect(); until("offered") { st.unfinishedMove == 2 }
        vm.finishMove(); until("finished", 60000) { !st.reordering && !file.exists() }; done()
        assertEquals(ccs(gap), ccs(stored(1))); assertTrue(alike(sample, unit.stored[2]))
        unit.store(1, "Gap", gap); val zip = backedUp(); unit.saves.clear()
        unit.store(1, "Gap", gap.dense()); restoreAll(zip); assertEquals("the same preset", 0, unit.saves.size)
    }

    @Test fun `a move of another unit's presets is not finished, and that is said`() {
        val file = File(app.filesDir, "preset-move.zip"); unit.store(1, "A", sample); unit.store(2, "B", paired)
        Reorder.keep(file, listOf(Reorder.Place(1, "A", sample.encode()), Reorder.Place(2, "B", paired.encode())))
        connect(); until("offered") { st.unfinishedMove == 2 }
        unit.store(1, "Other", sample.at(0.11f)); unit.saves.clear()
        vm.finishMove(); until("said", 60000) { !st.reordering && st.notice.isNotEmpty() }
        assertEquals(app.getString(R.string.move_not_this), st.notice); assertTrue(file.exists()); assertTrue(unit.saves.isEmpty())
    }

    @Test fun `on Line 6's firmware a preset in series goes over the same one loaded`() {
        oneThing; unit.extras = null; unit.guardsRows = false; for (id in listOf(210, 229, 244, 245, 253)) unit.globals.remove(id)
        unit.dropsRows = true
        val series = oneThing.getValue("the rows")
        unit.store(7, "Other", sample); unit.store(8, "Series", series); connect(); vm.selectPreset(8); done()
        moved(8, 7, swap = true)
        assertEquals("", st.notice); assertEquals(0, st.unfinishedMove); assertEquals(series.blocks, stored(7).blocks)
    }

    @Test fun `a restore brings back what differs in little, and writes nothing over an unchanged unit`() {
        val all = oneThing.values.toList(); connect()
        all.forEachIndexed { i, p -> unit.store(10 + i, "P$i", p) }
        val zip = backedUp(); unit.saves.clear()
        restoreAll(zip); assertEquals(0, unit.saves.size)
        for (i in all.indices) unit.store(10 + i, "P$i", paired)
        restoreAll(zip)
        all.forEachIndexed { i, p -> assertTrue(oneThing.keys.elementAt(i), alike(p, unit.stored[10 + i])) }
        val n = unit.saves.size; assertEquals(all.size, n)
        restoreAll(zip); assertEquals("and once", n, unit.saves.size)
    }

    @Test fun `on Line 6's firmware a preset with its rows in series moves and is restored once`() {
        oneThing; unit.extras = null; unit.guardsRows = false; for (id in listOf(210, 229, 244, 245, 253)) unit.globals.remove(id)
        unit.dropsRows = true
        unit.store(7, "Series", oneThing.getValue("the rows")); unit.store(8, "Three", sample)
        connect(); val zip = backedUp()
        moved(7, 8, swap = true)
        assertEquals("the move ended", 0, st.unfinishedMove); assertEquals(paired.blocks, stored(8).blocks)
        restoreAll(zip); unit.saves.clear(); restoreAll(zip)
        assertEquals("not again and again", 0, unit.saves.size)
    }

    // --- the rows, and what HX Edit's files say of them

    @Test fun `a preset built from HX Edit's files has its rows in parallel, whatever was there before`() {
        val series = oneThing.getValue("the rows")
        connect(); vm.selectPreset(7); done()
        val drive = """{"schema": "L6Preset", "version": 6, "data": {"meta": {"name": "One"}, "device": 2162694, "tone": {"dsp0": {"block0": {"@model": "HD2_DistHorizonDrive", "@path": 0, "@position": 3, "@enabled": true, "@stereo": false, "@type": 0, "Drive": 0.5}}, "dsp1": {}, "global": {"@model": "@global_params"}}}}"""
        unit.buffer = series
        open("one.hlx", drive.toByteArray())
        assertEquals(1, unit.buffer.blocks.size); assertEquals(Preset.PARALLEL, unit.buffer.rows)
        unit.store(12, "Series", series); vm.selectPreset(12); done()
        vm.erasePreset(12); until("emptied") { st.notice.isNotEmpty() }; done()
        assertEquals(Preset.PARALLEL, stored(12).rows)
    }

    @Test fun `an export in HX Edit's format says that the rows in series do not go`() {
        unit.store(9, "Series", sample.withRows(Preset.SERIAL)); connect()
        val uri = Uri.parse("content://test/n.hlx"); into(uri)
        vm.exportPreset(9, hlx = true); vm.exportTo(uri); until("exported") { st.notice.isNotEmpty() }
        assertTrue(st.notice, st.notice.endsWith(app.getString(R.string.export_no_rows, "009")))
        vm.clearNotice(); val all = Uri.parse("content://test/n.hls"); into(all)
        vm.exportSetlist(); vm.exportTo(all); until("the setlist", 60000) { st.notice.isNotEmpty() }
        assertTrue(st.notice, app.getString(R.string.export_no_rows, "009") in st.notice)
    }

    @Test fun `a file the unit does not take while snapshot 5 plays is no step to undo`() {
        banked()
        vm.recallSnapshot(4); done()
        unit.ignoreWrites = 1
        open("no.hxp", FakeUnit.empty().encode()); rested()
        assertTrue(st.notice, st.notice.startsWith("!")); assertEquals(4, st.snapshot)
        assertFalse("nothing was changed", st.canUndo); assertEquals(Mp.F32(0.25f), shown().values[0])
        vm.setValue(knob, 0, Mp.F32(0.7f)); rested(); vm.undo(); rested()
        assertEquals(Mp.F32(0.25f), shown().values[0]); assertFalse(st.canUndo); assertEquals(4, st.snapshot)
    }

    @Test fun `an edit followed at once by a footswitch to another bank is a step of the snapshot it was made in`() {
        banked()
        vm.stepPauseMs = 300
        for ((from, to) in listOf(0 to 4, 4 to 0, 4 to 5)) {
            vm.selectPreset(8); done(); vm.selectPreset(7); done()
            if (from != 0) { vm.recallSnapshot(from); done() }
            val was = shown().values[0]
            vm.setValue(knob, 0, Mp.F32(0.77f)); done()
            unit.chosen(to); until("followed") { st.snapshot == to }
            done(); Thread.sleep(450); done()
            val there = shown().values[0]
            assertTrue("$from to $to", st.canUndo)
            vm.undo(); done(); Thread.sleep(100); done()
            assertEquals("$from to $to", from, st.snapshot); assertEquals(was, shown().values[0])
            assertFalse("one step", st.canUndo)
            vm.recallSnapshot(to); done(); assertEquals("the other is as it was", there, shown().values[0])
        }
    }

    /** The foot comes between any two of the questions a step asks the unit, wherever that is. */
    @Test fun `a footswitch pressed at any moment of the reading of a step leaves the step in its own snapshot`() {
        banked()
        vm.stepPauseMs = 200
        // a unit that answers at once, and one that takes its time: what it says of the snapshot then comes after its answers do
        for ((from, to, slow) in listOf(Triple(4, 5, 0L), Triple(0, 4, 0L), Triple(4, 0, 0L), Triple(0, 4, 40L), Triple(4, 5, 40L))) for (moment in 1..5) {
            vm.selectPreset(8); done(); vm.selectPreset(7); done()
            if (from != 0) { vm.recallSnapshot(from); done() }
            Thread.sleep(300); done()
            val was = shown().values[0]
            vm.setValue(knob, 0, Mp.F32(0.77f)); done()
            val left = java.util.concurrent.atomic.AtomicInteger(moment)
            unit.after = { service, _ -> if (service == FakeUnit.EDITOR && left.decrementAndGet() == 0) unit.chosen(to); if (slow > 0) Thread.sleep(slow) }
            Thread.sleep(400)
            unit.after = null
            if (left.get() > 0) unit.chosen(to)
            until("followed") { st.snapshot == to }
            done(); Thread.sleep(300); done()
            assertTrue("$from to $to at $moment, $slow ms", st.canUndo)
            vm.undo(); rested()
            assertEquals("$from to $to at $moment, $slow ms", from, st.snapshot); assertEquals("$from to $to at $moment, $slow ms", was, shown().values[0])
            assertFalse("one step, $from to $to at $moment, $slow ms", st.canUndo)
        }
    }

    @Test fun `an edit undone after a file came keeps the name its snapshot 5 was given since`() {
        banked(); vm.selectPreset(8); done()
        open("six.hxp", six().encode()); rested()
        vm.renameSnapshot(4, "Chorus"); rested()
        vm.setSplitless(); rested(); vm.undo(); rested()
        assertEquals("Chorus", st.secondBank?.get(1)); assertEquals(sample.inputSource, unit.buffer.inputSource)
        vm.undo(); rested(); assertNull(st.secondBank)
    }
    private fun HxViewModel.setSplitless() = setInputSource(if (sample.inputSource == 4) 1 else 4)

    @Test fun `the same preset loaded again starts its steps over, so a file's first three snapshots never meet the slot's 4 to 6`() {
        banked()
        open("other.hxp", unit.six(sample.withoutBlock(sample.blocks.last().cell), emptyMap(), mapOf(Triple(1, knob, 0) to Mp.F32(0.9f)), listOf("", "File", "")).encode()); rested()
        assertTrue(st.canUndo); assertEquals("File", st.secondBank?.get(1))
        vm.selectPreset(7); rested()
        assertFalse(st.canUndo); assertEquals("Solo", st.secondBank?.get(1)); assertEquals(sample.blocks.size, st.blocks.size)
    }

    @Test fun `a move cut short is not finished without the snapshots a firmware lacks before the user says so`() {
        unit.store(11, "Six", six())
        val file = File(app.filesDir, "preset-move.zip")
        Reorder.keep(file, listOf(Reorder.Place(10, "Six", six().encode()), Reorder.Place(11, "Three", sample.encode())))
        connect(); until("offered") { st.unfinishedMove == 2 }
        vm.finishMove(); until("asked", 60000) { !st.reordering && st.moveLoses != null }; done()
        assertTrue(unit.saves.isEmpty()); assertTrue(file.exists())
        vm.answerMoveLoss(false); done(); assertEquals("it is still offered", 2, st.unfinishedMove)
        vm.finishMove(); until("asked", 60000) { !st.reordering && st.moveLoses != null }; done()
        vm.answerMoveLoss(true); until("finished", 60000) { !st.reordering && !file.exists() }; done()
        assertEquals(sample.blocks, stored(10).blocks)
    }

    @Test fun `the split moved, and ends pasted, as the unit goes to another preset are not that one's`() {
        val two = oneThing.getValue("the split's place")
        for (n in 7..8) unit.store(n, "P$n", two)
        connect(); vm.selectPreset(7); done()
        vm.copyEnd(HxViewModel.OUT); done()
        for (act in listOf({ vm.setRoutingPosition(HxViewModel.SPLIT, 1) }, { vm.pasteEnds(setOf(HxViewModel.OUT)) })) {
            vm.selectPreset(7); done(); vm.clearNotice(); unit.calls.clear()
            unit.current = 8; act(); done()
            assertEquals(0, count(0x15) + count(0x2b)); assertEquals(app.getString(R.string.edit_elsewhere), st.notice)
        }
    }
}
