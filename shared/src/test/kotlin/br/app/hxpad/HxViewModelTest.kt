package br.app.hxpad

import br.app.hxpad.core.Blocks
import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.BridgeServer
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.offline
import br.app.hxpad.platform.reads
import br.app.hxpad.platform.readsOnce
import br.app.hxpad.platform.testApp
import br.app.hxpad.platform.unplug
import br.app.hxpad.platform.writes
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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

/**
 * The app's own session with the unit, run against the fake one (core's FakeUnit): each thing a screen asks of the view
 * model, down to the commands the unit gets and back up to what the screen is then told. No device, no unit.
 */
@RunWith(SystemRunner::class)
class HxViewModelTest {
    private val app: Application = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val sample = FakeUnit.sample()

    init {
        // every model of the catalog starts with its knobs' defaults; the sample's own models with as many values as the sample holds
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) unit.models[id] = m.knobs.map { k ->
            when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        for (b in sample.blocks) {
            unit.models[b.model] = b.values.map { if (it is Mp.F32) Mp.F32(0f) else it }
            if (b.secondModel >= 0) unit.models[b.secondModel] = b.second.map { if (it is Mp.F32) Mp.F32(0f) else it }
        }
        unit.store(7, "Sample", sample)
    }

    @After fun end() {
        vm.lend()               // ends the session and waits for its thread
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(10) }
    }

    private fun connect() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected } }

    /** Everything asked of the view model so far is done: a last job is put behind it and waited for. */
    private fun done() {
        val mark = "done-${System.nanoTime()}".take(16)
        val at = unit.names.lastIndex
        vm.renamePresetAt(at, mark)
        until("the jobs before $mark") { unit.names[at] == mark && st.names.getOrNull(at) == mark }
    }

    private fun cells() = unit.buffer.blocks.map { it.cell }
    private fun count(command: Int) = unit.commands().count { it == command }
    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    // --- undo and redo

    private fun loaded() {
        unit.current = 7; unit.buffer = sample; unit.bufferName = "Sample"
        vm.stepPauseMs = 50
        connect()
    }
    private fun knobCell() = sample.blocks.first { it.values.first() is Mp.F32 }.cell
    private fun first(cell: Int) = (unit.buffer.blocks.first { it.cell == cell }.values[0] as Mp.F32).value
    private fun turn(cell: Int, to: Float) {
        vm.setValue(cell, 0, Mp.F32(to))
        until("$to sent") { first(cell) == to }
        until("the step") { st.canUndo }
        Thread.sleep(100)
    }

    @Test fun `each edit is undone and redone on its own`() {
        loaded()
        val cell = knobCell()
        val was = first(cell)
        assertFalse(st.canUndo)
        turn(cell, 0.11f)
        turn(cell, 0.22f)
        vm.undo()
        until("one back") { first(cell) == 0.11f && st.canRedo }
        vm.undo()
        until("two back") { first(cell) == was && !st.canUndo }
        vm.redo()
        until("one forward") { first(cell) == 0.11f }
        assertEquals("", st.notice)
        assertEquals("nothing is saved", 0, count(0x47))
    }

    /** Values as a hand gives them, one every [gap] ms, from 0.02 up. */
    private fun drag(cell: Int, index: Int = 0, times: Int = 10, gap: Long = 120) { for (i in 1..times) { vm.setValue(cell, index, Mp.F32(i / 50f)); Thread.sleep(gap) } }

    @Test fun `a knob turned for long is one step, to its last value, and what was turned right after is another`() {
        loaded(); vm.stepPauseMs = 300
        val cell = knobCell(); val was = first(cell); val calls = count(0x16)
        drag(cell)      // four times as long as the pause a step waits for
        until("a step") { st.canUndo }; Thread.sleep(500)
        assertTrue("read once it came to rest, not all along: ${count(0x16) - calls}", count(0x16) - calls <= 4)
        vm.undo(); until("the whole turn back") { first(cell) == was }
        until("and it was one step") { !st.canUndo && st.canRedo }
        vm.redo(); until("and forward, to where it was let go") { first(cell) == 0.2f }
        // two knobs, the second taken before the first came to rest
        val (there, other) = sample.blocks.filter { it.cell != cell }.firstNotNullOf { b -> b.values.indexOfFirst { it is Mp.F32 }.takeIf { it >= 0 }?.let { b.cell to it } }
        fun second() = (unit.buffer.blocks.first { it.cell == there }.values[other] as Mp.F32).value
        val stood = second()
        drag(cell, times = 3, gap = 60); drag(there, other, times = 3, gap = 60)
        until("the second sent") { second() == 0.06f }; Thread.sleep(700)
        vm.undo(); until("the second back") { second() == stood }; assertEquals("the first stays", 0.06f, first(cell))
        vm.undo(); until("then the first") { first(cell) == 0.2f }
    }

    private fun other(cell: Int) = sample.blocks.filter { it.cell != cell }.firstNotNullOf { b -> b.values.indexOfFirst { it is Mp.F32 }.takeIf { it >= 0 }?.let { b.cell to it } }
    private fun value(at: Pair<Int, Int>) = (unit.buffer.blocks.first { it.cell == at.first }.values[at.second] as Mp.F32).value

    /** On a unit the session listens 150 ms between two values, and a finger gives a dozen meanwhile: most of them find theirs gone already. */
    @Test fun `two knobs in a row are two steps also when the values come faster than they are sent`() {
        vm.newSession = { Session(it, 3000) }; loaded(); vm.stepPauseMs = 700
        val cell = knobCell(); val was = first(cell); val there = other(cell); val stood = value(there)
        drag(cell, times = 25, gap = 12); drag(there.first, there.second, times = 25, gap = 12)
        until("the second sent") { value(there) == 0.5f }; Thread.sleep(1500)
        vm.undo(); until("the second back") { value(there) == stood }; assertEquals("the first stays", 0.5f, first(cell))
        vm.undo(); until("then the first") { first(cell) == was }
    }

    @Test fun `two knobs turned at once are one step`() {
        loaded(); vm.stepPauseMs = 200
        val cell = knobCell(); val was = first(cell); val there = other(cell); val stood = value(there); val reads = count(0x16)
        Grip.hold(); Grip.hold()
        try { for (i in 1..20) { vm.setValue(cell, 0, Mp.F32(i / 50f)); Thread.sleep(25); vm.setValue(there.first, there.second, Mp.F32(i / 50f)); Thread.sleep(25) } } finally { Grip.letGo(); Grip.letGo() }
        until("a step") { st.canUndo }; Thread.sleep(400)
        assertTrue("not read at every value: ${count(0x16) - reads}", count(0x16) - reads <= 4)
        vm.undo(); until("both back") { first(cell) == was && value(there) == stood && !st.canUndo }
    }

    /** Found on a real HX Stomp: it was still taking the values when the hands had let go, and each knob became a step of its own. */
    @Test fun `two knobs turned at once are one step also when the unit takes the last values after`() {
        loaded(); vm.stepPauseMs = 200
        val cell = knobCell(); val was = first(cell); val there = other(cell); val stood = value(there)
        val slow = java.util.concurrent.CountDownLatch(1); vm.afterAsked(false) { slow.await() }
        Grip.hold(); Grip.hold()
        try { for (i in 1..5) { vm.setValue(cell, 0, Mp.F32(i / 50f)); vm.setValue(there.first, there.second, Mp.F32(i / 50f)) } } finally { Grip.letGo(); Grip.letGo() }
        slow.countDown()
        until("a step") { st.canUndo }; Thread.sleep(400)
        vm.undo(); until("both back") { first(cell) == was && value(there) == stood && !st.canUndo }
    }

    /** A foot goes to another preset while a hand turns a knob: what the hand still gives was for the block that was there. */
    @Test fun `a preset changed on the unit under a knob being turned keeps its own values`() = keepsItsOwn()
    @Test fun `also with a session as slow to listen as a unit's`() { vm.newSession = { Session(it, 3000) }; keepsItsOwn() }
    private fun keepsItsOwn() {
        loaded(); val cell = knobCell(); val untouched = first(cell)
        for (i in 1..30) {
            // what was given before has arrived, and the unit changes and says so in one go, as a real one: a value already on
            // the cable at that instant is the unit's to place
            if (i == 10) { until("what was given before") { first(cell) == 9 / 50f }; synchronized(unit) { unit.current = 8; unit.buffer = sample; unit.bufferName = "Next"; unit.tell() } }
            vm.setValue(cell, 0, Mp.F32(i / 50f), of = 7); Thread.sleep(20)
        }
        until("the screen follows") { st.preset == 8 }; done()
        assertEquals(untouched, first(cell)); assertEquals(untouched, (st.blocks.first { it.cell == cell }.values[0] as Mp.F32).value)
    }

    @Test fun `a value given while the screen is not yet on the unit's new preset is not that one's`() {
        loaded(); val cell = knobCell(); val untouched = first(cell); vm.arrivalPauseMs = 600
        synchronized(unit) { unit.current = 8; unit.buffer = sample; unit.bufferName = "Next"; unit.tell() }
        for (i in 1..40) { vm.setValue(cell, 0, Mp.F32(i / 50f), of = 7); Thread.sleep(20) }
        until("the screen follows") { st.preset == 8 }; vm.arrivalPauseMs = 0; done()
        assertEquals(untouched, first(cell))
        until("the screen as the unit is") { (st.blocks.first { it.cell == cell }.values[0] as Mp.F32).value == untouched }
        turn(cell, 0.33f)      // the next one's own goes
    }

    @Test fun `an edit given the very moment another preset is on the screen is made to it`() {
        loaded(); val cell = knobCell(); var given = false
        // told in the middle of the change itself, before the line after it is run
        val watch = CoroutineScope(Dispatchers.Unconfined).launch { vm.state.collect { if (it.preset == 8 && !given) { given = true; vm.remove(cell) } } }
        synchronized(unit) { unit.current = 8; unit.buffer = sample; unit.bufferName = "Next"; unit.tell() }
        until("the block taken out") { given && unit.buffer.blocks.none { it.cell == cell } }
        watch.cancel()
    }

    @Test fun `a value taken just as the unit goes to another preset is not that one's`() {
        loaded(); val cell = knobCell(); val untouched = first(cell)
        vm.sendPauseMs = 1500       // the moment between the look at the preset on the screen and the sending, held open
        val hand = Thread { vm.setValue(cell, 0, Mp.F32(0.22f), of = 7) }.apply { start() }
        Thread.sleep(200)
        unit.current = 8; unit.buffer = sample; unit.bufferName = "Next"; unit.tell()
        until("the screen follows") { st.preset == 8 }; assertTrue("too slow a machine to tell", hand.isAlive)
        hand.join(); vm.sendPauseMs = 0; Thread.sleep(300); done()
        assertEquals(untouched, first(cell))
        until("the screen as the unit is") { (st.blocks.first { it.cell == cell }.values[0] as Mp.F32).value == untouched }
        turn(cell, 0.33f); until("the next one's own value goes") { first(cell) == 0.33f }
    }

    @Test fun `a knob turned for long on the unit itself is one step`() {
        loaded(); vm.stepPauseMs = 1000       // well over the pause between two values, on a slow machine too
        val cell = knobCell(); val was = first(cell)
        for (i in 1..12) { unit.buffer = unit.buffer.let { p -> p.blocks.first { it.cell == cell }.let { p.withValue(it.row, it.column, 0, Mp.F32(i / 50f)) } }; unit.tell(); Thread.sleep(80) }
        until("a step") { st.canUndo }; Thread.sleep(500)
        vm.undo(); until("the whole turn back") { first(cell) == was && !st.canUndo }
    }

    @Test fun `a knob held still is the same step still`() {
        loaded(); vm.stepPauseMs = 100
        val cell = knobCell(); val was = first(cell)
        Grip.hold(); try { drag(cell, times = 3); Thread.sleep(600); assertFalse("not let go yet", st.canUndo); vm.setValue(cell, 0, Mp.F32(0.9f)); Thread.sleep(300) } finally { Grip.letGo() }
        until("a step") { st.canUndo }
        vm.undo(); until("the whole of it back, in one step") { first(cell) == was && !st.canUndo && st.canRedo }
    }

    @Test fun `a block removed comes back with undo`() {
        loaded()
        vm.remove(sample.blocks.first().cell)
        until("removed") { st.canUndo }
        vm.undo()
        until("back") { cells() == sample.blocks.map { it.cell } }
    }

    @Test fun `an edit made on the unit is told when undone, and redo brings it back`() {
        loaded()
        val cell = knobCell()
        turn(cell, 0.11f)
        unit.buffer = unit.buffer.withoutBlock(sample.blocks.last().cell)
        unit.tell()
        until("the unit's edit on the screen") { st.blocks.size == sample.blocks.size - 1 }
        Thread.sleep(100)
        vm.undo()
        until("the unit's edit undone, the app's kept") { cells() == sample.blocks.map { it.cell } && first(cell) == 0.11f }
        until("and said") { st.notice == text(R.string.undone_unit) }
        vm.redo()
        until("brought back") { unit.buffer.blocks.size == sample.blocks.size - 1 }
    }

    @Test fun `an edit on the unit that the app has not noticed is not lost by undo`() {
        loaded()
        val cell = knobCell()
        turn(cell, 0.11f)
        unit.buffer = unit.buffer.withoutBlock(sample.blocks.last().cell)      // no word of it on the notify stream
        vm.undo()
        until("it is the step taken back, and can be redone") { st.canRedo && cells() == sample.blocks.map { it.cell } }
        assertEquals(0.11f, first(cell))
        vm.redo()
        until("brought back") { unit.buffer.blocks.size == sample.blocks.size - 1 }
    }

    @Test fun `another preset chosen on the unit ends the steps`() {
        loaded()
        turn(knobCell(), 0.11f)
        unit.store(8, "Other", sample)
        unit.current = 8; unit.buffer = sample; unit.bufferName = "Other"
        unit.tell()
        until("the other preset") { st.preset == 8 }
        assertFalse(st.canUndo)
        assertFalse(st.canRedo)
        val writes = count(0x15)
        vm.undo(); done()
        assertEquals(writes, count(0x15))
    }

    @Test fun `clearing all blocks is one write, and one undo brings them all back`() {
        loaded()
        vm.clearBlocks()
        until("cleared") { unit.buffer.blocks.isEmpty() && st.blocks.isEmpty() && st.canUndo }
        assertEquals(1, count(0x15))
        vm.undo()
        until("back") { cells() == sample.blocks.map { it.cell } }
        assertEquals(0, count(0x47))
    }

    @Test fun `a block is taken out of the snapshots' on and off, and put back`() {
        loaded()
        val cell = sample.blocks.first().cell
        assertEquals(emptySet<Int>(), st.apart)
        vm.setSnapshotFollows(cell, false)
        until("written") { !unit.buffer.snapshotFollows(cell) && st.apart == setOf(cell) }
        assertTrue(sample.blocks.drop(1).all { unit.buffer.snapshotFollows(it.cell) })
        until("a step") { st.canUndo }
        vm.undo()
        until("undone") { unit.buffer.snapshotFollows(cell) && st.apart.isEmpty() }
        vm.setSnapshotFollows(cell, false); vm.setSnapshotFollows(cell, true)
        until("back again") { count(0x15) >= 4 && unit.buffer.snapshotFollows(cell) && st.apart.isEmpty() }
        assertEquals("", st.message)
    }

    @Test fun `commands are copied, pasted where the slot takes them, all cleared and brought back`() {
        loaded()
        fun types() = unit.buffer.commands.map { it.type }
        vm.clearCommands()
        until("none") { types().all { it == 0 } && st.commands.all { it.type == 0 } }
        vm.setCommand(0, 19, listOf(2, 0, 1, 7)); vm.setCommand(6, 1, listOf(1, 20, 127))
        until("two set") { st.commands.getOrNull(6)?.type == 1 && st.commands[0].type == 19 }
        val sent = count(0x31)
        vm.copyCommand(0)
        vm.pasteCommand(1)
        until("pasted") { st.commands[1].type == 19 }
        assertEquals(st.commands[0].values, st.commands[1].values)
        vm.pasteCommand(7); done()
        assertEquals("a footswitch does not take an Instant's kind", 0, types()[7])
        assertEquals(sent + 1, count(0x31))
        vm.copyCommands()
        val all = st.commandClip
        vm.clearCommands()
        until("cleared") { types().all { it == 0 } }
        assertEquals("only the slots in use are sent", sent + 4, count(0x31))
        vm.pasteCommands()
        until("all back") { types() == all.map { it.type } && unit.buffer.commands[6].values == all[6].values }
        assertEquals("", st.message)
        assertEquals(0, count(0x47))
    }

    @Test fun `the setlist goes to a file that reads back the same, and its presets are listed when opened`() {
        loaded()
        // an IR chosen by each snapshot, with its last slot in the width a unit writes it (presets 117 and 118 of a unit, 29/12/2026)
        unit.store(3, "Three", sample)
        val s0 = Session(FakeUnit().also { it.models[149] = listOf(Mp.Int(5), Mp.F32(19.9f), Mp.F32(20100f), Mp.F32(1f), Mp.F32(-18f)) }, 3000, 5); s0.setModel(3, 149)
        unit.store(4, "Four", s0.preset().withController(3, 0, 9, Mp.Int(1), Mp.Int(128, 0xcc), Mp.Int(5), ""))
        unit.names[7] = "Sample"
        for (i in unit.stored.indices) if (unit.stored[i] == null) unit.store(i, unit.names[i], FakeUnit.empty())
        vm.renamePresetAt(125, "Last"); done()
        var asked = ""
        vm.askSave = { asked = it }
        vm.exportSetlist()
        assertEquals("HXpad.hls", asked)
        val file = java.io.File.createTempFile("list", ".hls")
        vm.exportTo(Uri.fromFile(file))
        until("written") { st.notice.isNotEmpty() && !st.listing }; assertTrue(st.notice, st.notice.startsWith("✓"))
        val got = br.app.hxpad.core.Hls.open(file.readText())!!
        assertEquals(126, got.backup.presets.size)
        assertEquals("Three", got.backup.presets[3].name)
        assertEquals(0, count(0x47)); assertEquals(0, count(0x15))

        vm.clearNotice()
        vm.exportSetlist(bundle = true)
        assertEquals("HXpad.hlb", asked)
        val bundle = java.io.File.createTempFile("list", ".hlb")
        vm.exportTo(Uri.fromFile(bundle))
        until("the bundle is written") { st.notice.startsWith("✓") && !st.listing }
        assertTrue("L6PresetBundle" in bundle.readText())
        assertEquals(got.backup.presets.map { it.slot to it.name }, br.app.hxpad.core.Hls.open(bundle.readText())!!.backup.presets.map { it.slot to it.name })

        vm.clearNotice()
        vm.importPreset(Uri.fromFile(file))
        until("listed") { st.restore.size == 126 }
        assertTrue(st.restoreList); assertFalse(st.restoreOne)
        vm.pickRestore(3)
        until("in the edit buffer") { st.notice.isNotEmpty() && cells() == sample.blocks.map { it.cell } }
        assertEquals("", st.message)
    }

    // --- connecting

    @Test fun `rows in series are shown so only on a firmware with More Blocks`() {
        unit.hxtra(moreBlocks = true); unit.globals[157] = Mp.F32(0.5f); unit.globals[156] = Mp.Int(1)
        unit.current = 7; unit.buffer = sample.withRows(Preset.SERIAL); unit.bufferName = "Sample"
        connect()
        until("the preset is on the screen") { st.blocks.isNotEmpty() }
        assertEquals(Preset.SERIAL, st.rows)
        until("the unit said it takes sixteen blocks") { st.maxBlocks == 16 }
    }

    @Test fun `a tail is told apart from rows in series`() {
        unit.hxtra(moreBlocks = true)
        unit.current = 7; unit.buffer = sample.withRows(Preset.TAIL); unit.bufferName = "Sample"
        connect()
        until("the preset is on the screen") { st.blocks.isNotEmpty() }
        assertEquals(Preset.TAIL, st.rows)
    }

    @Test fun `Line 6's firmware shows the rows as it plays them whatever the preset holds`() {
        unit.current = 7; unit.buffer = sample.withRows(Preset.SERIAL); unit.bufferName = "Sample"
        connect()
        until("the preset is on the screen") { st.blocks.isNotEmpty() }
        assertEquals(Preset.PARALLEL, st.rows)
        assertEquals(8, st.maxBlocks)
    }

    @Test fun `a stock unit connects and the screen has its preset, its list and no extras`() {
        unit.store(0, "First", sample)
        unit.current = 0; unit.buffer = sample; unit.bufferName = "First"
        connect()
        assertEquals("First", st.name)
        assertEquals(126, st.names.size)
        assertEquals(sample.blocks, st.blocks)
        assertEquals(sample.switches, st.switches)
        assertEquals(1800, st.dsp)
        assertNull(st.firmware)
        until("the extras were asked once") { count(0x36) >= 1 }
        Thread.sleep(600)
        assertEquals("a firmware without the extras is asked once, not ten times a second", 1, count(0x36))
        assertEquals(1, count(0x50))
        assertEquals(-1, vm.load.value)
    }

    @Test fun `a customised unit tells its features, its load and that it takes its own settings`() {
        unit.buildInfo = Mp.map(0L to Mp.Int(1), 1L to Mp.Arr(listOf(Mp.Str("more_blocks\u0000"), Mp.Str("volume_off\u0000"))), 2L to Mp.Int(2), 3L to Mp.map())
        unit.extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(5), 2L to Mp.Int(84), 5L to Mp.Int(40))
        unit.globals[245] = Mp.Int(1); unit.globals[157] = Mp.F32(0.5f); unit.globals[244] = Mp.Int(2)
        connect()
        until("load and volume") { vm.load.value == 84 && st.volume == 0.5f }
        assertEquals(listOf("more_blocks", "volume_off"), st.firmware?.features)
        assertTrue(st.writesOwnSettings)
        assertEquals(16, st.maxBlocks)
        assertEquals(2, st.volumeControls)
    }

    @Test fun `a link that cannot be opened is said, and nothing is left running`() {
        vm.connectTo { throw java.io.IOException("no unit there") }
        until("failed") { st.link == Link.Failed }
        assertEquals("no unit there", st.error)
    }

    /** The unit behind a link that can go quiet: what is sent is lost and nothing comes, as on a Wi-Fi that stopped for a while. */
    private inner class Quiet : br.app.hxpad.core.Link by unit {
        @Volatile var quiet = false
        override fun write(data: ByteArray) { if (!quiet) unit.write(data) }
        override fun read(timeoutMs: Int) = if (quiet) { Thread.sleep(timeoutMs.toLong()); ByteArray(0) } else unit.read(timeoutMs)
    }

    @Test fun `a cable pulled ends the session with no error and no report`() {
        val sent = java.util.concurrent.CopyOnWriteArrayList<String>(); val dir = java.nio.file.Files.createTempDirectory("reports").toFile()
        val post = ErrorReports.post
        ErrorReports.post = { t, _ -> sent += t; true }; ErrorReports.setUp(dir, "a-topic", "1", { true }) { true }
        try {
            vm.steadyMs = 0
            vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
            unit.pulled = true
            until("over") { st.link == Link.NoUnit }
            Thread.sleep(300)
            assertEquals("", st.error); assertEquals("", st.message); assertEquals(Link.NoUnit, st.link); assertEquals(emptyList<String>(), sent.toList())
        } finally { ErrorReports.setUp(dir, "", "", { false }) { false }; ErrorReports.post = post; dir.deleteRecursively() }
    }

    @Test fun `a cable pulled in the middle of long work says that it stopped, and never that nothing was done`() {
        connect()
        val (id, m) = vm.catalog.browser.flatMap { it.second }.first { (_, m) -> m.knobs.any { it.display == "dynamicList" } }
        vm.setModel(1, id); done()
        val uri = Uri.parse("content://test/cab.wav")
        val pulls = object : java.io.ByteArrayInputStream(wav()) { override fun read(b: ByteArray, off: Int, len: Int): Int { unit.pulled = true; return super.read(b, off, len) } }
        app.readsOnce(uri, pulls)
        vm.importInto(1, m.knobs.indexOfFirst { it.display == "dynamicList" }, "ir"); vm.importPicked(uri)
        until("over") { st.link == Link.NoUnit && st.notice.isNotEmpty() }
        assertEquals(text(R.string.cut_off), st.notice)
        assertFalse(text(R.string.why_gone).contains(text(R.string.not_connected)))
    }

    @Test fun `an answer that does not come is tried again once, by itself, and then told`() {
        vm.newSession = { Session(it, 300, 20) }
        val links = java.util.concurrent.CopyOnWriteArrayList<Quiet>()
        var busy = 0
        fun open() = run {
            if (links.size == 1 && busy++ < 2) throw BridgeException(BridgeException.Reason.BUSY, "in use")        // the bridge has not noticed yet
            unit.again(); Quiet().also { links += it }
        }
        vm.steadyMs = 0
        vm.connectTo { open() }
        until("connected") { st.link == Link.Connected }
        Thread.sleep(50); links[0].quiet = true
        until("connected again by itself") { links.size == 2 && st.link == Link.Connected }
        assertEquals("", st.error)
        assertEquals("a bridge still busy with the last session is asked again", 3, busy)
        vm.steadyMs = 60_000
        links[1].quiet = true
        until("told") { st.link == Link.Failed }
        assertEquals(text(R.string.why_silent), st.error)
        Thread.sleep(300)
        assertEquals("not tried for ever", 2, links.size)
    }

    /** The unit behind an app the system holds: nothing of the app runs, on either side of the link, until it is let go. */
    private inner class Held : br.app.hxpad.core.Link by unit {
        @Volatile var holdMs = 0L
        override fun read(timeoutMs: Int): ByteArray { if (holdMs > 0) { val ms = holdMs; holdMs = 0; Thread.sleep(ms) }; return unit.read(timeoutMs) }
    }

    @Test fun `an app held by the system is connected again when it is back, with no error and no report`() {
        val sent = java.util.concurrent.CopyOnWriteArrayList<String>(); val dir = java.nio.file.Files.createTempDirectory("reports").toFile()
        val post = ErrorReports.post
        ErrorReports.post = { t, _ -> sent += t; true }; ErrorReports.setUp(dir, "a-topic", "1", { true }) { true }
        try {
            vm.newSession = { Session(it, 300, 20, hushMs = 1500) }
            unit.dropsSilentMs = 1400
            val links = java.util.concurrent.CopyOnWriteArrayList<Held>()
            vm.steadyMs = 60_000                    // not the way back of a unit that went silent: this one is at any time
            vm.connectTo { unit.again(); Held().also { links += it } }
            until("connected") { st.link == Link.Connected }
            links[0].holdMs = 1800
            until("connected again by itself") { links.size == 2 && st.link == Link.Connected }
            Thread.sleep(300)
            assertEquals("", st.error); assertEquals(Link.Connected, st.link); assertEquals(2, links.size); assertEquals(emptyList<String>(), sent.toList())
        } finally { ErrorReports.setUp(dir, "", "", { false }) { false }; ErrorReports.post = post; dir.deleteRecursively() }
    }

    // --- HXtra's More Snapshots

    private fun banked() {
        unit.hxtra(); unit.moreSnapshots = true; unit.secondBank = true; unit.secondNames[1] = "Solo"
        // the knob the tests turn is one the snapshots move: only such a value is a snapshot's own
        unit.current = 7; unit.buffer = FakeUnit.snapshotSample(); unit.bufferName = "Sample"
        vm.stepPauseMs = 50
        connect()
    }

    @Test fun `snapshots 4 to 6 are made from the app, are something to save, and go when the edits are discarded`() {
        unit.hxtra(); unit.moreSnapshots = true
        // saved with its first snapshot as it plays: going to another and back is no edit, so only what was made can be one
        var p = FakeUnit.snapshotSample().withSnapshotValid(0, true).withSnapshotValid(1, false).withSnapshotValid(2, false)
        for (b in p.blocks) p = p.withSnapshotState(0, b.cell, b.on)
        for (c in p.controllers.filter { it.source == 9 }) p.blocks.firstOrNull { it.cell == c.cell }?.let { p = p.withSnapshotValue(0, c.index, it.values[c.param]) }
        unit.store(7, "Sample", p)
        connect(); vm.selectPreset(7); done()
        assertEquals(3, st.snapsToMake); assertNull(st.secondBank); assertFalse(st.modified)
        vm.makeSnapshots(); done()
        until("made") { st.secondBank != null }
        assertEquals(3, st.snapshot); assertTrue(st.otherBank); assertTrue(unit.secondBank); assertNull(st.snapsToMake)
        // back in the first: what was made has no name, and is no less an edit
        vm.recallSnapshot(0); done()
        until("the first plays") { st.snapshot == 0 }
        assertTrue("there is something to save", st.modified)
        vm.changePreset(30)
        until("asked before it is left") { st.pendingPreset == 30 || st.preset == 30 }
        assertEquals(7, st.preset); vm.answerPending(null); done()
        vm.selectPreset(7); done()
        if (st.dropAsk) { vm.answerDrop(true); done() }
        until("gone with the edits") { st.secondBank == null && st.snapsToMake == 3 }
    }

    @Test fun `three more snapshots are offered only by a firmware that has them, and 7 to 9 after 4 to 6`() {
        connect(); assertNull(st.snapsToMake)
        unit.calls.clear(); vm.makeSnapshots(); done()
        assertFalse("not asked of a firmware without them", 0x65 in unit.commands())
        val b = Session.SnapBanks(second = false, live = 0, current = 0, names = List(9) { "" })
        assertEquals(3, b.toMake); assertEquals(6, b.copy(second = true).toMake); assertNull(b.copy(second = true, third = true).toMake)
        assertNull(b.copy(second = true, names = List(6) { "" }).toMake)
    }

    @Test fun `a snapshot of the second bank is shown as it plays and edited there`() {
        banked()
        assertEquals(listOf("", "Solo", ""), st.secondBank); assertFalse(st.otherBank)
        vm.recallSnapshot(4); done()
        assertEquals(4, st.snapshot); assertTrue(st.otherBank); assertEquals(1, unit.liveBank)
        assertEquals("snapshot 5 with nothing of its own plays as the first bank's 2", unit.buffer.blocks, st.blocks); assertEquals(1, unit.buffer.snapshot)
        unit.calls.clear()
        val cell = knobCell(); val was = first(cell)
        fun shown() = st.blocks.first { it.cell == cell }
        val on = shown().on
        // a knob and an on and off go to the unit, are that snapshot's own, and the first bank's document is not touched
        vm.setValue(cell, 0, Mp.F32(0.123f)); vm.setOn(cell, !on); done()
        assertEquals(Mp.F32(0.123f), unit.secondValues[Triple(1, cell, 0)]); assertEquals(!on, unit.secondOn[1 to cell])
        assertEquals(was, first(cell), 0f)
        assertEquals(Mp.F32(0.123f), shown().values[0]); assertEquals(!on, shown().on)
        // snapshot 6 chosen on the unit: the screen follows what the unit says, back to what the first bank has
        unit.chosen(5)
        until("snapshot 6 on the screen") { st.snapshot == 5 && shown().on == on && shown().values[0] == Mp.F32(was) }
        // and snapshot 5 again, from the app: its own values are back
        vm.recallSnapshot(4); done()
        until("snapshot 5 as it plays") { st.snapshot == 4 && shown().on == !on && shown().values[0] == Mp.F32(0.123f) }
        assertEquals("none of it read the edit buffer", 0, count(0x16)); assertEquals(0, unit.flips)
        // undo and redo of a value go by the block's own command, into the snapshot that plays
        vm.setValue(cell, 0, Mp.F32(0.5f)); done()
        until("the step") { st.canUndo && shown().values[0] == Mp.F32(0.5f) }
        Thread.sleep(100)
        unit.calls.clear()
        vm.undo(); done()
        assertEquals("message '${st.message}', sent ${unit.commands().map { "%02x".format(it) }}", Mp.F32(0.123f), unit.secondValues[Triple(1, cell, 0)]); assertEquals(Mp.F32(0.123f), shown().values[0])
        vm.redo(); done()
        assertEquals(Mp.F32(0.5f), unit.secondValues[Triple(1, cell, 0)])
        vm.undo(); done()
        assertEquals(was, first(cell), 0f); assertEquals(0, count(0x16))
        // a block taken out is a whole write: by way of the first bank, and back to the snapshot that played
        val other = cells().first { it != cell }
        vm.remove(other); done()
        assertFalse(other in cells()); assertEquals(4, st.snapshot); assertEquals(1, unit.liveBank)
        assertEquals(Mp.F32(0.123f), shown().values[0]); assertEquals(!on, shown().on)
        assertEquals("", st.message)
        // the block comes back by undo, and the snapshot still plays its own values
        until("the step") { st.canUndo }
        Thread.sleep(100)
        vm.undo(); done()
        assertTrue(other in cells()); assertEquals(4, st.snapshot); assertEquals(1, unit.liveBank)
        assertEquals(Mp.F32(0.123f), unit.secondValues[Triple(1, cell, 0)]); assertEquals(!on, unit.secondOn[1 to cell])
        assertEquals(Mp.F32(0.123f), shown().values[0]); assertEquals(!on, shown().on)
        assertEquals(was, first(cell), 0f)
        // and it is saved from there
        vm.save(9, "Six"); done()
        assertEquals(9 to "Six", unit.saves.last().let { it.first to it.second }); assertEquals("", st.message)
        assertEquals(4, st.snapshot)
        // back to snapshot 2: the first bank's values, and edits go as ever
        vm.recallSnapshot(1); done()
        assertEquals(1, st.snapshot); assertFalse(st.otherBank)
        assertEquals(Mp.F32(was), shown().values[0])
        turn(cell, 0.33f)
    }

    @Test fun `a name goes to any of the six snapshots`() {
        banked()
        vm.renameSnapshot(5, "Final"); done()
        assertEquals("Final", unit.secondNames[2]); assertEquals("Final", st.snapshotName(5))
        vm.recallSnapshot(4); done()
        vm.renameSnapshot(0, "Intro"); done()
        assertEquals("Intro", unit.buffer.snapshots[0].name); assertEquals("Intro", st.snapshotName(0))
    }

    @Test fun `a colour goes to any of the six snapshots on a build that gives them`() {
        unit.bankColours = true
        banked()
        assertEquals(6, st.bankColours!!.size)
        vm.setSnapshotColour(5, 4); done()
        assertEquals(4, unit.secondColours[2]); assertEquals(4, st.snapshotColour(5)); assertEquals("not selected", 0, st.snapshot)
        // while a snapshot of the second bank plays, a colour of the first three goes the same way
        vm.recallSnapshot(4); done()
        unit.calls.clear()
        vm.setSnapshotColour(0, 2); done()
        assertEquals(2, unit.buffer.snapshots[0].colour); assertEquals(2, st.snapshotColour(0)); assertEquals(4, st.snapshot)
        assertEquals(0, count(0x15))
    }

    @Test fun `a build that gives no colours is never asked to set one of snapshots 4 to 6`() {
        banked()
        assertNull(st.bankColours); assertNull(st.snapshotColour(4)); assertEquals(sample.snapshots[0].colour, st.snapshotColour(0))
        unit.calls.clear()
        vm.setSnapshotColour(4, 3); done()
        Thread.sleep(300)
        // the same command with nothing in it only reads the snapshots, as after any change; with a snapshot in it, it sets or plays one
        assertEquals("something asked of a snapshot", 0, unit.calls.count { it.service == FakeUnit.EDITOR && it.command == 0x65 && it.params.map != null }); assertEquals(0, st.snapshot); assertEquals(0, unit.liveBank)
    }

    @Test fun `connecting while the second bank plays reads the preset once`() {
        unit.hxtra(); unit.moreSnapshots = true; unit.secondBank = true; unit.liveBank = 1; unit.snapshot = 1
        val cell = sample.blocks.first().cell; val on = sample.blocks.first().on
        unit.secondOn[1 to cell] = !on
        loaded()
        assertEquals(4, st.snapshot); assertTrue(st.otherBank)
        // the rest as snapshot 2 has it, the one of its place in the first bank
        val second = unit.buffer.blocks; assertEquals(1, unit.buffer.snapshot)
        assertEquals("the blocks as snapshot 5 plays them", second.map { if (it.cell == cell) it.copy(on = !on) else it }, st.blocks)
        val heard = unit.flips
        assertTrue("the firmware's version and the screen's first preset cost a read each, no more: $heard", heard in 1..2)
        Thread.sleep(1500)
        assertEquals("and the unit's own answer to those reads did not ask for more", heard, unit.flips)
    }

    @Test fun `a firmware without the banks shows three snapshots and is read as ever`() {
        loaded()
        assertNull(st.secondBank); assertFalse(st.otherBank)
        assertFalse(0x65 in unit.commands().drop(3))
    }

    @Test fun `a change made on the unit itself reaches the screen`() {
        connect()
        unit.buffer = sample; unit.modified = true
        unit.tell()
        until("the unit's own change") { st.blocks == sample.blocks && st.modified }
    }

    @Test fun `the session goes through a bridge as through the cable`() {
        val code = PairingCode.random()
        val server = BridgeServer(code, { unit.again(); unit }, { })
        try {
            val port = server.listen(listOf(InetAddress.getLoopbackAddress()), 0)
            vm.connectTo { NetLink("127.0.0.1", port, code, "test") }
            until("connected through the bridge") { st.link == Link.Connected }
            vm.selectPreset(7)
            until("the preset came through") { st.preset == 7 && st.blocks == sample.blocks }
            vm.lend()
            until("the bridge let the unit go") { unit.closed }
        } finally { server.close() }
    }

    // --- the end of a session and the beginning of the next

    private fun unplug() = app.unplug()
    private fun other() = FakeUnit().also { u -> u.models.putAll(unit.models); u.store(7, "Sample", sample) }

    @Test fun `a session begun while the last one is still at work goes on after that one ends`() {
        connect()
        unit.slow[FakeUnit.EDITOR to 0x14] = 1000
        vm.selectPreset(7)
        until("at work") { count(0x14) == 1 }
        unplug()
        assertEquals(Link.NoUnit, st.link)
        val next = other()
        vm.connectTo { next }
        until("connected again") { st.link == Link.Connected && next.commands().isNotEmpty() }
        Thread.sleep(500)
        vm.selectPreset(7)
        until("the new session still does what it is asked") { next.current == 7 && st.preset == 7 }
        assertEquals("the unit left behind was asked nothing more", 1, count(0x14))
        assertTrue("and was let go", unit.closed)
    }

    @Test fun `the unit is not lent while the session is still at work on it`() {
        connect()
        unit.slow[FakeUnit.EDITOR to 0x14] = 1500
        vm.lendWaitMs = 100
        vm.selectPreset(7)
        until("at work") { count(0x14) == 1 }
        val e = org.junit.Assert.assertThrows(br.app.hxpad.core.RamRunException::class.java) { vm.lend() }
        assertEquals(text(R.string.unit_busy), e.message)
        vm.lendWaitMs = 10_000
        vm.lend()
        assertTrue(unit.closed)
    }

    @Test fun `a volume left waiting when a session ends does not silence the next one`() {
        unit.globals[157] = Mp.F32(0.5f)
        connect(); until("read") { st.volume == 0.5f }
        unit.slow[FakeUnit.EDITOR to 0x14] = 600
        vm.selectPreset(7); until("at work") { count(0x14) == 1 }
        vm.setVolume(0.9f); vm.setTempo(90f)
        unplug()
        val next = other().also { it.globals[157] = Mp.F32(0.3f) }
        vm.connectTo { next }
        until("the level and the tempo are read again") { st.volume == 0.3f && st.tempo == 120f }
    }

    @Test fun `a backup the unit breaks off says so and leaves no window behind`() {
        connect()
        unit.refuse[FakeUnit.LIBRARIAN to 0x04] = 2L to -3L
        val uri = Uri.parse("content://test/backup.zip")
        into(uri); vm.backup(uri)
        until("said") { st.backupResult.isNotEmpty() }
        done()
        assertNull(st.backup)
        assertFalse(st.backupResult.startsWith("ok"))
    }

    @Test fun `long work asked for with the unit gone is not begun, and is not on the screen at the next connection`() {
        connect(); unplug()
        val uri = Uri.parse("content://test/backup.zip")
        into(uri); vm.backup(uri)
        assertNull(st.backup)
        assertEquals(text(R.string.not_connected), st.notice)
        vm.clearNotice(); vm.carryPreset(3); vm.movePreset(5, false)
        assertFalse(st.reordering)
        assertEquals(text(R.string.not_connected), st.notice)
        vm.clearNotice(); vm.loadSettings()
        assertFalse(st.settingsLoading)
        vm.connectTo { other() }
        until("connected") { st.link == Link.Connected }
        assertFalse(st.working)
    }

    @Test fun `work cut by the cable leaves no window at the next connection, and a backup says how it ended`() {
        connect()
        unit.slow[FakeUnit.LIBRARIAN to 0x04] = 300
        val uri = Uri.parse("content://test/backup.zip")
        into(uri); vm.backup(uri); vm.loadSettings()
        until("reading") { (st.backup?.first ?: 0) > 1 }
        unit.close()
        until("said") { st.backupResult.isNotEmpty() }
        until("ended") { st.link == Link.Failed }
        vm.connectTo { other() }
        until("connected") { st.link == Link.Connected }
        assertFalse(st.working); assertFalse(st.settingsLoading)
    }

    @Test fun `a unit that tells its levels does not silence the meters of the next one`() {
        unit.hxtra(); unit.extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(7), 2L to Mp.Int(40), 3L to Mp.F32(0.5f), 4L to Mp.F32(0.5f), 5L to Mp.Int(1))
        connect(); until("told") { vm.meter.fed }
        unplug()
        vm.connectTo { other() }
        until("connected") { st.link == Link.Connected }
        assertFalse(vm.meter.fed)
    }

    @Test fun `no session is opened while a firmware goes into the unit`() {
        UnitWork.begin(firmware = true)
        try {
            vm.connectTo { unit }
            Thread.sleep(100)
            assertEquals(Link.NoUnit, st.link)
            assertTrue(unit.commands().isEmpty())
        } finally { UnitWork.end(firmware = true) }
        connect()
    }

    @Test fun `out of sight the unit is not asked for what only a screen shows`() {
        vm.offline()
        unit.hxtra(); connect(); until("asked") { count(0x36) > 1 }
        vm.leftFront(); done(); Thread.sleep(200)
        val before = count(0x36) to count(0x18)
        Thread.sleep(1000)
        assertEquals(before, count(0x36) to count(0x18))
        assertEquals(Link.Connected, st.link)
        unitGoesTo(7)
        until("still listened to") { st.preset == 7 }
        vm.cameToFront()
        until("asked again") { count(0x36) > before.first && count(0x18) > before.second }
    }

    // --- a preset on its way, and one that changed under the screen

    /** The unit's own footswitches took it to another preset, which it holds from now on. */
    private fun unitGoesTo(n: Int, tell: Boolean = true) {
        unit.current = n
        unit.buffer = unit.stored[n]?.let { Preset.decode(it) } ?: FakeUnit().buffer
        unit.modified = false
        if (tell) unit.tell()
    }

    @Test fun `two quick taps go two presets on, and only the last is loaded`() {
        connect()
        unit.slow[FakeUnit.EDITOR to 0x17] = 300; vm.save(9, "x")      // something for the taps to wait behind
        until("saving") { count(0x17) > 0 }
        vm.stepPreset(1); vm.stepPreset(1); vm.stepPreset(1); vm.stepPreset(-1)
        assertEquals("counted from the one that was on the screen", 2, st.target)
        unit.slow.clear()
        until("there") { st.target < 0 && st.preset == 2 }
        done()
        assertEquals("one load for them all", 1, count(0x14))
    }

    @Test fun `an edit made while another preset is on its way is not made to it`() {
        connect(); vm.selectPreset(7); done()
        val b = st.blocks.first(); val c = b.cell
        val i = b.values.indexOfFirst { it is Mp.F32 }
        unit.store(20, "Same", sample)
        unit.slow[FakeUnit.EDITOR to 0x14] = 400
        vm.selectPreset(20)
        vm.setValue(c, i, Mp.F32(0.123f)); vm.setOn(c, !b.on); vm.remove(c); vm.setSnapshotColour(0, 3); vm.renamePreset("No")
        unit.slow.clear()
        until("there") { st.target < 0 && st.preset == 20 }; done()
        assertEquals(sample.blocks, unit.buffer.blocks)
        assertEquals(0, count(0x1e) + count(0x29) + count(0x15))
        assertFalse(st.modified)
        vm.setValue(c, i, Mp.F32(0.5f)); done()
        assertEquals("and from there on it is edited", Mp.F32(0.5f), unit.buffer.blocks.first { it.cell == c }.values[i])
    }

    @Test fun `a preset the unit refuses to load leaves the screen usable`() {
        connect(); val was = st.preset
        unit.refuse[FakeUnit.EDITOR to 0x14] = 2L to -3L
        vm.selectPreset(20)
        until("said") { st.message.isNotEmpty() && st.target < 0 }
        done()
        assertEquals(was, st.preset)
    }

    @Test fun `a save asked for on one preset is not made when the unit is on another`() {
        connect(); vm.selectPreset(7); done()
        val from = st.preset
        unitGoesTo(20, tell = false)
        vm.save(7, "Sample", from)
        until("said") { st.notice == text(R.string.preset_changed) }
        done()
        assertEquals(0, count(0x47)); assertTrue(unit.saves.isEmpty())
        assertEquals("the screen shows where the unit is", 20, st.preset)
    }

    /** The unit says "edited" for a snapshot recalled, Line 6's firmware too (hxpad issue 7, 27/12/2026). */
    @Test fun `a snapshot recalled is no edit to ask about, and an edit made beside it is`() {
        var p = FakeUnit.snapshotSample().withSnapshotValid(0, true).withSnapshotValid(1, true)
        val knob = p.controllers.last { it.source == 9 }
        for (b in p.blocks) p = p.withSnapshotState(0, b.cell, b.on)
        p = p.withSnapshotValue(0, knob.index, p.blocks.first { it.cell == knob.cell }.values[knob.param]).withSnapshotValue(1, knob.index, Mp.F32(0.9f)).withSnapshotState(1, p.blocks.last().cell, !p.blocks.last().on)
        for (b in p.blocks.dropLast(1)) p = p.withSnapshotState(1, b.cell, b.on)
        unit.store(7, "Sample", p)
        connect(); vm.selectPreset(7); done()
        vm.recallSnapshot(1); done()
        until("another snapshot") { st.modified && st.snapshot == 1 }
        vm.changePreset(30)
        until("left without a question") { st.preset == 30 && st.pendingPreset < 0 }
        // the same, and a value changed on the unit that the app has had no word of
        vm.selectPreset(7); done(); vm.recallSnapshot(1); done()
        val other = unit.buffer.blocks.first { b -> b.cell != knob.cell && b.values.firstOrNull() is Mp.F32 }
        unit.buffer = unit.buffer.withValue(other.row, other.column, 0, Mp.F32(0.123f))
        vm.changePreset(30)
        until("asked") { st.pendingPreset == 30 }
        assertEquals(7, unit.current); assertTrue(unit.saves.isEmpty())
    }

    /** The owner's preset 122 on the tablet, 27/12/2026: its snapshots 2 and 3 were never saved, and going to them made the app ask. */
    @Test fun `a snapshot never saved is no edit to ask about either, and an edit made in it is`() {
        var p = FakeUnit.snapshotSample().withSnapshotValid(0, true).withSnapshotValid(1, false).withSnapshotValid(2, false)
        for (b in p.blocks) p = p.withSnapshotState(0, b.cell, b.on)
        for (c in p.controllers.filter { it.source == 9 }) p.blocks.firstOrNull { it.cell == c.cell }?.let { p = p.withSnapshotValue(0, c.index, it.values[c.param]) }
        unit.store(7, "Sample", p)
        connect(); vm.selectPreset(7); done()
        for (n in listOf(1, 2, 0, 2)) { vm.recallSnapshot(n); done(); until("snapshot ${n + 1}") { st.modified && st.snapshot == n } }
        vm.changePreset(30)
        until("left without a question") { st.preset == 30 && st.pendingPreset < 0 }
        // edited in the one never saved, and gone back to the first: the app has had no word of it
        vm.selectPreset(7); done(); vm.recallSnapshot(1); done()
        unit.buffer = unit.buffer.blocks.first().let { unit.buffer.withOn(it.cell, !it.on) }
        vm.recallSnapshot(0); done()
        vm.changePreset(30)
        until("asked") { st.pendingPreset == 30 }
        assertTrue(unit.saves.isEmpty())
    }

    @Test fun `the preset that is open, tapped again with edits, is asked about like another one`() {
        connect(); vm.selectPreset(7); done()
        val loads = count(0x14)
        vm.changePreset(7); done()
        assertEquals("with no edit it is loaded again, with nothing asked", loads + 1, count(0x14)); assertEquals(-1, st.pendingPreset)
        vm.setSnapshotColour(0, 3); until("edited") { st.modified }
        vm.changePreset(7); until("asked") { st.pendingPreset == 7 }; done()
        assertEquals("nothing loaded yet", loads + 1, count(0x14)); assertEquals(3, unit.buffer.snapshots[0].colour)
        vm.answerPending(null); done()
        assertEquals(3, unit.buffer.snapshots[0].colour)
        vm.changePreset(7); until("asked again") { st.pendingPreset == 7 }; vm.answerPending(false); done()
        assertEquals(sample.snapshots[0].colour, unit.buffer.snapshots[0].colour); assertTrue(unit.saves.isEmpty())
        vm.setSnapshotColour(0, 3); until("edited again") { st.modified }
        vm.changePreset(7); until("asked to save") { st.pendingPreset == 7 }; vm.answerPending(true)
        until("saved") { unit.saves.isNotEmpty() && st.target < 0 }; done()
        assertEquals(listOf(7), unit.saves.map { it.first }); assertEquals(3, unit.buffer.snapshots[0].colour)
    }

    @Test fun `the question about unsaved edits goes away when the unit leaves the preset`() {
        connect(); vm.selectPreset(7); done()
        vm.setSnapshotColour(0, 3); until("edited") { st.modified }
        vm.changePreset(30); until("asked") { st.pendingPreset == 30 }
        unitGoesTo(20)
        // the notice comes a moment before the preset that is there now
        until("said") { st.pendingPreset < 0 && st.notice == text(R.string.preset_changed) && st.preset == 20 }
        assertEquals(20, unit.current); assertTrue(unit.saves.isEmpty())
    }

    @Test fun `edits are not saved over the preset the unit went to, and the change does not go on`() {
        connect(); vm.selectPreset(7); done()
        vm.setSnapshotColour(0, 3); until("edited") { st.modified }
        vm.changePreset(30); until("asked") { st.pendingPreset == 30 }
        unitGoesTo(20, tell = false)
        vm.answerPending(true)
        until("said") { st.notice == text(R.string.preset_changed) }; done()
        assertTrue(unit.saves.isEmpty()); assertEquals(20, unit.current); assertEquals(-1, st.target)
    }

    @Test fun `what the app marked as edited is over when the unit goes to another preset`() {
        connect(); vm.selectPreset(7); done()
        vm.setCommand(6, 3, listOf(1, 2)); until("edited") { st.modified }
        unitGoesTo(20)
        until("there") { st.preset == 20 }
        assertFalse(st.modified)
    }

    @Test fun `a save the unit refuses leaves the preset marked as edited`() {
        connect(); vm.selectPreset(7); done()
        vm.setCommand(6, 3, listOf(1, 2)); until("edited") { st.modified }
        unit.refuse[FakeUnit.EDITOR to 0x47] = 2L to -3L
        vm.save(7, "Sample")
        until("said") { st.message.isNotEmpty() }; done()
        assertTrue(st.modified)
        assertEquals(Link.Connected, st.link)
    }

    @Test fun `a knob being turned does not jump back when the unit is read`() {
        connect(); vm.selectPreset(7); done()
        val b = st.blocks.first(); val c = b.cell; val i = b.values.indexOfFirst { it is Mp.F32 }
        val seen = java.util.Collections.synchronizedList(mutableListOf<Mp>())
        val watch = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        try {
            unit.slow[FakeUnit.EDITOR to 0x16] = 300
            vm.setSnapshotColour(0, 3)                          // reads the whole preset, slowly
            until("being read") { count(0x16) > 0 }
            vm.setValue(c, i, Mp.F32(0.321f)); vm.setOn(c, !b.on)
            watch.launch { vm.state.collect { s -> s.blocks.firstOrNull { it.cell == c }?.let { seen += it.values[i] } } }
            done()
        } finally { watch.cancel() }
        assertEquals(setOf<Mp>(Mp.F32(0.321f)), seen.toSet())
        assertEquals(!b.on, st.blocks.first { it.cell == c }.on)
        assertEquals(Mp.F32(0.321f), unit.buffer.blocks.first { it.cell == c }.values[i])
    }

    @Test fun `a value past the end of what is on the screen, or of a preset that is gone, is not sent`() {
        connect(); vm.selectPreset(7); done()
        val b = st.blocks.first(); val c = b.cell
        vm.setValue(c, 999, Mp.F32(0f)); vm.setSecondValue(c, 999, Mp.F32(0f)); vm.setEndValue(HxViewModel.IN, 999, Mp.F32(0f)); vm.setEndValue(HxViewModel.SPLIT, 999, Mp.F32(0f))
        vm.setValue(c, 0, Mp.F32(0.1f), of = 20)
        done()
        assertEquals(0, count(0x1e)); assertFalse(st.modified)
    }

    // --- blocks

    @Test fun `a block is added, turned, switched off, moved and removed`() {
        connect()
        val (id, model) = vm.catalog.browser.first { it.first == "distortion" }.second.first { it.second.knobs.firstOrNull()?.type == "float" }
        vm.setModel(2, id)
        until("the block") { st.blocks.singleOrNull()?.model == id }
        assertEquals(2, st.selected)
        assertEquals(model.knobs.size, st.blocks.single().values.size)
        vm.setValue(2, 0, Mp.F32(0.9f)); vm.setOn(2, false)
        done()
        assertEquals(Mp.F32(0.9f), unit.buffer.blocks.single().values[0])
        assertFalse(unit.buffer.blocks.single().on)
        assertTrue(st.modified)
        vm.startMove(2); vm.moveTo(13)
        until("moved") { cells() == listOf(13) && st.selected == 13 }
        vm.remove(13)
        until("removed") { st.blocks.isEmpty() }
        assertEquals(1, count(0x15))
    }

    @Test fun `of the values waiting for one knob only the last is sent`() {
        connect()
        vm.selectPreset(7); done()
        val b = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }
        val cell = b.cell
        unit.slow[FakeUnit.EDITOR to 0x1e] = 150
        for (i in 1..40) vm.setValue(cell, 0, Mp.F32(i / 100f))
        done()
        val sent = unit.calls.filter { it.command == 0x1e }
        assertTrue("${sent.size} writes for 40 moves of one knob", sent.size < 10)
        assertEquals(Mp.F32(0.4f), sent.last().params.map!![0x77])
    }

    @Test fun `a move onto a taken cell is not sent`() {
        connect()
        vm.selectPreset(7); done()
        val (a, b) = sample.blocks.map { it.cell }
        vm.startMove(a); vm.moveTo(b)
        vm.drop(a, b)
        done()
        assertEquals(0, count(0x2b))
    }

    @Test fun `a refusal is told once and the screen shows what the unit holds`() {
        connect()
        unit.maxBlocks = 0
        val id = vm.catalog.browser.first { it.first == "delay" }.second.first().first
        vm.setModel(1, id)
        until("the refusal") { st.message.contains("0x28") }
        assertTrue(st.blocks.isEmpty())
        vm.selectPreset(7)      // what undo asks for as well: the preset as it is stored
        assertEquals("what the last edit ran into is over", "", st.message)
        until("the session went on") { st.preset == 7 }
        assertEquals("", st.message)
    }

    // --- the whole preset written and dropped

    @Test fun `a block's removal the unit drops is sent again and holds`() {
        connect()
        vm.selectPreset(7); done()
        unit.dropWrites = 1
        val cell = sample.blocks.first().cell
        vm.remove(cell)
        until("removed") { st.blocks.size == sample.blocks.size - 1 }
        assertEquals(2, count(0x15))
        assertEquals("", st.message)
    }

    @Test fun `a preset the unit keeps dropping is said in the user's words, and the screen shows the empty buffer`() {
        connect()
        vm.selectPreset(7); done()
        unit.dropWrites = 9
        vm.remove(sample.blocks.first().cell)
        until("the user is told") { st.message == text(R.string.not_taken) }
        until("the screen is the unit's") { st.blocks.isEmpty() }
        assertEquals(2, count(0x15))
        assertArrayEquals("the stored preset is untouched", sample.encode(), unit.stored[7])
    }

    @Test fun `a change the unit says yes to and does not make is said, and the screen shows what the unit holds`() {
        connect()
        vm.selectPreset(7); done()
        unit.ignoreWrites = 1
        vm.remove(sample.blocks.first().cell)
        until("the user is told") { st.message == text(R.string.not_applied) }
        done()
        assertEquals("the block is still on the unit, and on the screen", sample.blocks, st.blocks)
        assertEquals("it is not sent again", 1, count(0x15))
        // the kind of the split, the other change seen kept
        vm.clearMessage(); unit.ignoreWrites = 1
        vm.setSplitModel(258)
        until("the user is told again") { st.message == text(R.string.not_applied) }
        assertEquals(0, count(0x47))
    }

    @Test fun `the screen waits for a command and not for a knob, and is let go whatever became of it`() {
        connect()
        vm.selectPreset(7); done(); until("idle") { !st.busy }
        val cell = sample.blocks.first().cell
        vm.setOn(cell, false); assertTrue("a switch answers at once", !st.busy)
        vm.remove(cell); assertTrue("from the tap on", st.busy)
        until("done") { !st.busy }; assertTrue(st.blocks.none { it.cell == cell })
        unit.ignoreWrites = 1
        vm.setSplitModel(258)
        until("the user is told") { st.message == text(R.string.not_applied) }
        until("and let go") { !st.busy }
    }

    @Test fun `a footswitch on the mixer shows, changes its ends and goes, as one on a block`() {
        val named = sample.withController(Preset.MERGE, 2, 3, Mp.F32(-60f), Mp.F32(-10f), Mp.F32(-8f), "B Level").withSwitchLook(0, "Bass", 5)
        unit.store(3, "Three", named)
        connect()
        vm.selectPreset(3); done()
        fun its(cell: Int) = st.controllers.filter { it.cell == cell && !it.bypass }
        assertEquals(listOf(3 to 2), its(Preset.MERGE).map { it.source to it.param })
        assertEquals("B Level", vm.valuesAt(st, Preset.MERGE)!!.first[2].name)
        vm.setController(Preset.MERGE, 2, 3, Mp.F32(-60f), Mp.F32(-8f)); done()
        assertEquals(Mp.F32(-8f), its(Preset.MERGE).single().max)
        assertEquals("other ends leave its name alone", "Bass", unit.buffer.switches.single { it.cell == Preset.MERGE }.custom)
        assertEquals(5, unit.buffer.switches.single { it.cell == Preset.MERGE }.colour)
        vm.setController(Preset.MERGE, 0, 4, Mp.F32(-60f), Mp.F32(0f), "Guitar" to 6); done()
        assertEquals(listOf("Guitar" to 6), unit.buffer.switches.filter { it.switch == 1 && it.cell == Preset.MERGE }.map { it.custom to it.colour })
        assertEquals("the other footswitch keeps its own", "Bass", unit.buffer.switches.single { it.switch == 0 && it.cell == Preset.MERGE }.custom)
        vm.setController(Preset.MERGE, 0, 0, Mp.F32(0f), Mp.F32(1f)); done()
        for ((cell, index) in listOf(Preset.SPLIT to 0, 0 to 1, 9 to 1)) {
            vm.setController(cell, index, 1, Mp.F32(0f), Mp.F32(1f)); done()
            assertEquals("cell $cell", listOf(1 to index), its(cell).map { it.source to it.param })
        }
        vm.setController(Preset.MERGE, 2, 0, Mp.F32(0f), Mp.F32(1f)); done()
        assertTrue(its(Preset.MERGE).isEmpty()); assertTrue(unit.buffer.switches.none { it.cell == Preset.MERGE })
        assertEquals("the others stay", 3, st.controllers.count { it.source == 1 && it.cell in listOf(0, 9, Preset.SPLIT) })
        assertEquals(sample.blocks, unit.buffer.blocks); assertEquals(0, count(0x47))
    }

    @Test fun `the input, the output, the split and the mixer copied in one preset go into another, and nothing is saved`() {
        val from = sample.withInputSource(3).withEndValues(0, listOf(Mp.Bool(true), Mp.F32(-31f), Mp.F32(0.25f))).withEndValues(9, listOf(Mp.F32(0.25f), Mp.F32(-7f)))
            .withSplit(257, listOf(Mp.F32(0.2f), Mp.F32(0.8f), Mp.Bool(false)))
        assertTrue("the sample has two paths", sample.blocks.any { it.row == 1 })
        unit.store(3, "Three", from)
        connect()
        vm.selectPreset(3); done()
        vm.setEndValue(HxViewModel.MERGE, 0, Mp.F32(-9f)); done()
        val mixer = st.merge!!.values
        for (end in listOf(HxViewModel.IN, HxViewModel.OUT, HxViewModel.SPLIT, HxViewModel.MERGE)) vm.copyEnd(end)
        assertTrue("the preset they came from holds them", vm.endsToPaste(st, vm.endClips.value).isEmpty())
        vm.selectPreset(7); done()
        val before = unit.buffer
        assertEquals(4, vm.endsToPaste(st, vm.endClips.value).size)
        vm.pasteEnds(vm.endClips.value.keys); done()
        val p = unit.buffer
        assertEquals(3, p.inputSource); assertEquals(from.endValues(0), p.endValues(0)); assertEquals(from.endValues(9), p.endValues(9))
        assertEquals(from.routing(Preset.SPLIT), p.routing(Preset.SPLIT)); assertEquals(mixer, p.routing(Preset.MERGE)!!.values)
        assertEquals("the blocks are this preset's own", before.blocks, p.blocks)
        for (c in listOf(Preset.SPLIT, Preset.MERGE)) assertEquals("and so is where the paths part and join", before.routingPosition(c), p.routingPosition(c))
        assertTrue("there is something to save", st.modified); assertEquals("", st.message)
        assertTrue(vm.endsToPaste(st, vm.endClips.value).isEmpty())
        assertEquals(0, count(0x47))
        // one path alone: the split and the mixer have no place there
        val single = p.blocks.filter { it.row == 1 }.fold(p) { q, b -> q.withoutBlock(b.cell) }
        unit.store(5, "Five", single.withEndValues(9, listOf(Mp.F32(0.5f), Mp.F32(0f))))
        vm.selectPreset(5); done()
        assertEquals(setOf(HxViewModel.OUT), vm.endsToPaste(st, vm.endClips.value))
    }

    @Test fun `a restore in place of which the unit keeps the old preset saves nothing over the slot`() {
        unit.store(3, "Three", sample.withTempo(90f))
        connect()
        val zip = backedUp()
        val changed = sample.withoutBlock(sample.blocks.first().cell)
        unit.store(3, "Three", changed)
        unit.current = 7; unit.buffer = changed
        unit.ignoreWrites = 1
        openBackup(zip)
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertTrue(st.notice, st.notice.contains("preset 003"))
        assertEquals(changed.blocks, Preset.decode(unit.stored[3]!!).blocks)
        assertEquals(0, count(0x47))
    }

    // --- a preset with HXtra's extra values on Line 6's firmware

    private val gate by lazy { vm.catalog.browser.flatMap { it.second }.first { it.second.symbol == "HD2_GateNoiseGateMono" }.let { (id, _) -> id } }

    /** A preset as HXtra saves it, its Noise Gate with one value more than Line 6's; [moved]: a pedal moves that value. */
    private fun gated(moved: Boolean = false): Preset {
        val other = FakeUnit().hxtra().also { it.models[gate] = unit.models.getValue(gate) + Mp.Bool(false) }
        val s = Session(other, 3000, 5)
        try {
            s.setModel(1, gate)
            return s.preset().let { if (moved) it.withController(1, it.blocks.single().values.lastIndex, 1, Mp.Bool(false), Mp.Bool(true), Mp.Bool(false), "SC") else it }
        } finally { s.close() }
    }
    private fun lineSixs() { val most = unit.models.getValue(gate).size; unit.takes = { p -> p.blocks.none { it.model == gate && it.values.size > most } } }

    @Test fun `on Line 6's firmware a preset of HXtra's is copied without its extra value, and never as an empty one`() {
        lineSixs()
        unit.store(3, "Gated", gated()); unit.store(4, "Kept", sample)
        connect()
        assertEquals(br.app.hxpad.core.Firmware.Kind.STOCK, st.runs.kind)
        vm.copyPreset(3); vm.pastePreset(4)
        until("pasted") { unit.saves.isNotEmpty() }
        done()
        val got = Preset.decode(unit.stored[4]!!).blocks.single()
        assertEquals(gate, got.model)
        assertEquals(unit.models.getValue(gate).size, got.values.size)
        assertEquals("the original keeps its own", unit.models.getValue(gate).size + 1, Preset.decode(unit.stored[3]!!).blocks.single().values.size)
        assertEquals(1, unit.saves.size)
    }

    @Test fun `a preset of HXtra's that cannot do without its extra value is not copied at all, and it is said`() {
        lineSixs()
        unit.store(3, "Moved", gated(moved = true)); unit.store(4, "Kept", sample)
        connect()
        vm.copyPreset(3); vm.pastePreset(4)
        until("the user is told") { st.message == text(R.string.not_taken) }
        done()
        assertEquals(0, unit.saves.size)
        assertArrayEquals(sample.encode(), unit.stored[4])
    }

    @Test fun `on Line 6's firmware a backup of HXtra's goes back without the extra value, or not at all`() {
        unit.store(3, "Gated", gated()); unit.store(5, "Moved", gated(moved = true))
        connect()
        val zip = backedUp()
        lineSixs()
        unit.store(3, "Gated", sample); unit.store(5, "Moved", sample)
        openBackup(zip)
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertEquals("the one that can be fitted, alone", listOf(3), unit.saves.map { it.first })
        assertEquals(unit.models.getValue(gate).size, Preset.decode(unit.stored[3]!!).blocks.single().values.size)
        assertArrayEquals("the other slot is as it was", sample.encode(), unit.stored[5])
        assertTrue(st.notice, st.notice.contains("preset 005"))
        // one picked from the list, into the edit buffer
        openBackup(zip)
        vm.pickRestore(0)
        until("loaded") { unit.buffer.blocks.singleOrNull()?.model == gate }
        assertEquals(unit.models.getValue(gate).size, unit.buffer.blocks.single().values.size)
    }

    // --- footswitches, controllers, commands

    @Test fun `a block's on and off goes to a footswitch and leaves it`() {
        connect()
        val id = vm.catalog.browser.first { it.first == "distortion" }.second.first().first
        vm.setModel(1, id); done()
        vm.setBypassSwitch(1, 2, momentary = true)
        until("FS3") { st.switches.any { it.switch == 2 && it.kind == 1 && it.cell == 1 && it.momentary } }
        assertEquals(vm.catalog[id]!!.name.take(16), st.switches.single().label)
        vm.setBypassSwitch(1, 2, look = "Dirty" to 2)
        until("its own name and colour") { st.switches.single().let { it.custom == "Dirty" && it.colour == 2 } }
        vm.setBypassSwitch(1, -1)
        until("none") { st.switches.isEmpty() }
    }

    @Test fun `the split pushes path B's block ahead of it, and a held footswitch steps a value of it`() {
        connect()
        val id = vm.catalog.browser.first { it.first == "distortion" }.second.first().first
        vm.setModel(13, id); done()
        assertEquals(3 to 9, st.splitAt to st.mergeAt)
        vm.setRoutingPosition(HxViewModel.SPLIT, 5)
        assertEquals("on the screen at once", 5 to 15, st.splitAt to st.blocks.single().cell); done()
        assertEquals(5 to listOf(15), unit.buffer.routingPosition(Preset.SPLIT) to unit.buffer.blocks.map { it.cell })
        val drive = vm.catalog[id]!!.knobs.indexOfFirst { it.type == "float" }
        vm.setHeldController(15, drive, 20, Mp.F32(0.2f) to Mp.F32(0.7f)); done()
        val c = unit.buffer.controllers.single { it.cell == 15 }
        assertEquals(listOf(8, 20, drive), listOf(c.source, c.number, c.param)); assertEquals(Mp.F32(0.2f) to Mp.F32(0.7f), c.min to c.max)
        // and a value of the mixer, as a unit took it (25/12/2026)
        val level = unit.buffer.routing(Preset.MERGE)!!.values.indexOfFirst { it is Mp.F32 }
        vm.setHeldController(Preset.MERGE, level, 21, Mp.F32(-60f) to Mp.F32(12f)); done()
        val m = unit.buffer.controllers.single { it.cell == Preset.MERGE }
        assertEquals(listOf(8, 21, level), listOf(m.source, m.number, m.param)); assertEquals(Mp.F32(-60f) to Mp.F32(12f), m.min to m.max)
    }

    @Test fun `a value goes to a pedal with its two ends, to a MIDI CC by the unit's command, and to nothing`() {
        connect()
        val id = vm.catalog.browser.first { it.first == "distortion" }.second.first { it.second.knobs.firstOrNull()?.type == "float" }.first
        vm.setModel(1, id); done()
        vm.setController(1, 0, 1, Mp.F32(0.1f), Mp.F32(0.8f))
        until("EXP 1") { st.controllers.singleOrNull()?.let { it.source == 1 && it.min == Mp.F32(0.1f) && it.max == Mp.F32(0.8f) } == true }
        vm.setMidiController(1, 0, 11)
        until("CC 11") { st.controllers.singleOrNull()?.let { it.source == Preset.MIDI_CC && it.number == 11 } == true }
        assertEquals(1, count(0x25))
        vm.setController(1, 0, 0, Mp.F32(0f), Mp.F32(1f))
        until("nothing") { st.controllers.isEmpty() }
    }

    @Test fun `a command set by the unit's own command marks the preset as edited`() {
        connect()
        assertFalse(st.modified)
        vm.setCommand(6, 3, listOf(1, 2))
        until("the command") { st.commands.getOrNull(6)?.type == 3 }
        assertTrue("the unit does not mark it: the app must remember", st.modified)
        vm.selectPreset(7)
        until("another preset is not edited") { st.preset == 7 && !st.modified }
    }

    @Test fun `a held footswitch's block goes by MIDI CC and marks the preset as edited`() {
        connect()
        val id = vm.catalog.browser.first { it.first == "delay" }.second.first().first
        vm.setModel(3, id); done()
        unit.modified = false
        vm.setBypassCc(3, 20)
        until("CC 20") { st.controllers.any { it.bypass && it.cell == 3 && it.number == 20 } }
        assertTrue(st.modified)
        vm.setBypassCc(3, 0)
        until("no CC") { st.controllers.isEmpty() }
    }

    // --- copy and paste of a block

    @Test fun `a copied block is pasted into another preset with its values and what was assigned to it`() {
        connect()
        vm.selectPreset(7); done()
        val b = sample.blocks.first { blk -> sample.bypassSwitch(blk.cell) >= 0 }
        val from = b.cell
        val fs = sample.bypassSwitch(from)
        val moved = sample.controllers.filter { it.cell == from && !it.bypass }
        vm.copyBlock(from); done()
        assertEquals(b.model, vm.clip.value?.model)
        vm.selectPreset(20); done()
        vm.pasteBlock(4)
        until("pasted") { st.blocks.singleOrNull()?.model == b.model }
        done()
        val got = unit.buffer.blocks.single()
        assertEquals(b.values, got.values)
        assertEquals(b.second, got.second)
        assertEquals(b.on, got.on)
        assertEquals(fs, unit.buffer.bypassSwitch(4))
        assertEquals(moved.map { listOf(it.source, it.param, it.part, it.min, it.max) }.toSet(),
            unit.buffer.controllers.filter { it.cell == 4 && !it.bypass }.map { listOf(it.source, it.param, it.part, it.min, it.max) }.toSet())
        assertEquals("", st.notice)
    }

    @Test fun `a paste whose footswitch is taken there says what did not come`() {
        connect()
        vm.selectPreset(7); done()
        val b = sample.blocks.first { blk -> sample.bypassSwitch(blk.cell) >= 0 }
        val fs = sample.bypassSwitch(b.cell)
        vm.copyBlock(b.cell); done()
        vm.selectPreset(20); done()
        val other = vm.catalog.browser.first { it.first == "delay" }.second.first().first
        vm.setModel(1, other); done()
        vm.setBypassSwitch(1, fs); done()
        vm.pasteBlock(4)
        until("the notice") { st.notice.startsWith(text(R.string.block_paste_not_carried, vm.catalog[b.model]!!.name)) }
        assertEquals(-1, unit.buffer.bypassSwitch(4))
        assertEquals(fs, unit.buffer.bypassSwitch(1))
    }

    @Test fun `a paste the unit refuses says whether its DSP count leaves room for the block`() {
        connect()
        vm.selectPreset(7); done()
        val b = sample.blocks.maxBy { vm.catalog[it.model]?.cost ?: 0 }
        val name = vm.catalog[b.model]!!.name
        val cost = (vm.catalog[b.model]?.cost ?: 0) + (vm.catalog[b.secondModel]?.cost ?: 0)
        assertTrue("the sample has a block that costs DSP", cost > 100)
        vm.copyBlock(b.cell); done()
        unit.refuse[FakeUnit.EDITOR to 0x28] = 2L to -28L
        unit.dsp = 9000 - cost + 1                  // one hundredth short of room for it
        vm.selectPreset(20); done()
        vm.pasteBlock(4)
        until("the notice") { st.notice.isNotEmpty() }
        assertTrue(st.notice, st.notice.startsWith(text(R.string.block_paste_no_dsp, name)))
        assertTrue(unit.buffer.blocks.isEmpty())
        vm.clearNotice()
        unit.dsp = 9000 - cost
        vm.selectPreset(21); done()
        vm.pasteBlock(4)
        until("the notice") { st.notice.isNotEmpty() }
        assertTrue(st.notice, st.notice.startsWith(text(R.string.block_paste_refused, name)))
    }

    @Test fun `a block over the DSP limit is refused in words and the preset stays`() {
        connect()
        val (id, m) = vm.catalog.browser.first { it.first == "delay" }.second.first { it.second.cost > 0 }
        unit.cost = { p -> 9000 - m.cost + 1 + p.blocks.count { it.model == id } * m.cost }
        vm.selectPreset(20); done()
        vm.setModel(1, id)
        until("the message") { st.message.isNotEmpty() }
        assertEquals(text(R.string.why_no_dsp), st.message)
        assertTrue(unit.buffer.blocks.isEmpty())
        vm.clearMessage()
        unit.cost = { p -> 9000 - m.cost + p.blocks.count { it.model == id } * m.cost }
        vm.setModel(1, id); done()
        until("the block") { st.blocks.any { it.model == id } }
        assertEquals("", st.message)
    }

    @Test fun `a model's saved default is applied to a new block of it`() {
        connect()
        val (id, m) = vm.catalog.browser.first { it.first == "distortion" }.second.first { it.second.knobs.firstOrNull()?.type == "float" }
        vm.clearDefault(id)
        vm.setModel(1, id); done()
        vm.setValue(1, 0, Mp.F32(0.33f)); done()
        until("the screen has it") { st.blocks.single().values[0] == Mp.F32(0.33f) }
        vm.saveDefault(1, 0)
        assertEquals(text(R.string.default_saved, m.name), st.notice)
        vm.setModel(5, id); done()
        assertEquals(Mp.F32(0.33f), unit.buffer.blocks.first { it.cell == 5 }.values[0])
        vm.clearDefault(id)
        vm.setModel(6, id); done()
        assertEquals(Mp.F32(m.knobs[0].default), unit.buffer.blocks.first { it.cell == 6 }.values[0])
    }

    // --- a block of HXtra's own: Bassist

    private val bass = 383
    private val bassValues = listOf(Mp.Int(0), Mp.F32(5f), Mp.F32(5f), Mp.F32(10f), Mp.F32(0f), Mp.Bool(true))

    private fun tells(vararg features: String) { unit.buildInfo = Mp.map(0L to Mp.Int(1), 1L to Mp.Arr(features.map { Mp.Str("$it\u0000") }), 2L to Mp.Int(0), 3L to Mp.map()) }

    /** A preset holding a Bassist block, as a unit that has it makes one. */
    private fun withBassist(): Preset {
        val other = FakeUnit().also { it.models[bass] = bassValues }
        val s = Session(other, 3000, 5)
        s.setModel(1, bass)
        return s.preset()
    }

    @Test fun `Bassist is offered to a build that lists it, and its On is never written by the app`() {
        tells("bassist"); unit.models[bass] = bassValues
        connect()
        val m = vm.catalog[bass]!!
        assertEquals("Bassist", m.name)
        assertEquals(listOf("On"), m.knobs.filter { it.hidden }.map { it.name })
        assertEquals("Moog", m.knobs.first().label(4))
        assertTrue(vm.catalog.browser.first { it.first == "pitch" }.second.any { it.first == bass })
        vm.setModel(1, bass); done()
        vm.setOn(1, false); done()
        assertFalse(unit.buffer.blocks.single().on)
        // a default kept while the block is off holds nothing of On
        vm.saveDefault(1, 0)
        unit.calls.clear()
        vm.setModel(2, bass); done()
        assertEquals(0, count(0x1e))
        vm.clearDefault(bass)
        // a copy taken from a block that holds another On than the new one is pasted without writing it
        vm.copyBlock(1); done()
        unit.models[bass] = bassValues.dropLast(1) + Mp.Bool(false)
        unit.calls.clear()
        vm.pasteBlock(3); done()
        assertEquals(0, count(0x1e))
    }

    @Test fun `a build that does not list Bassist is not offered it, nor is one that cannot say`() {
        tells("more_blocks")
        connect()
        assertNull(vm.catalog[bass])
        unit.buildInfo = null; unit.hxtra()
        assertNull(HxViewModel(app).also { it.use(br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.HXTRA_UNTOLD)) }.catalog[bass])
    }

    @Test fun `a command that calls a snapshot past the third is never sent, from a file, a paste or a call`() {
        connect()
        val uri = Uri.parse("content://test/past.hxp")
        from(uri, Session(FakeUnit(), 3000, 5).preset().withCommand(7, 15, listOf(0, 8, 0)).encode())
        unit.calls.clear()
        vm.importPreset(uri)
        until("told") { st.notice.isNotEmpty() }
        assertEquals(text(R.string.file_failed, text(R.string.why_snapshot_command)), st.notice)
        vm.setCommand(7, 15, listOf(0, 8, 0)); done()
        assertEquals(text(R.string.why_snapshot_command), st.message)
        assertEquals(0, count(0x15) + count(0x31))
        assertEquals("the session goes on", Link.Connected, st.link)
        vm.setCommand(7, 15, listOf(0, 5, 0)); done()
        assertEquals(1, count(0x31))
    }

    @Test fun `a preset file with Bassist is not sent to a unit that lacks it, and why is said`() {
        connect()
        val uri = Uri.parse("content://test/bass.hxp")
        from(uri, withBassist().encode())
        unit.calls.clear()
        vm.importPreset(uri)
        until("told") { st.notice.isNotEmpty() }
        assertEquals(text(R.string.file_failed, text(R.string.why_lacking_block, "Bassist")), st.notice)
        assertEquals(0, count(0x15) + count(0x47))
    }

    @Test fun `a restore leaves a preset with Bassist out of a unit that lacks it and goes on with the rest`() {
        unit.store(3, "Bass", withBassist())
        connect()
        val zip = backedUp()
        val was = sample.encode()
        unit.store(3, "Three", sample); unit.stored[7] = null
        unit.calls.clear()
        openBackup(zip)
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertTrue(st.notice, st.notice.contains("preset 003: " + text(R.string.why_lacking_block, "Bassist")))
        assertArrayEquals("the slot is as it was", was, unit.stored[3])
        assertEquals("the other one went back", listOf(7), unit.saves.map { it.first })
    }

    @Test fun `a preset with Bassist out as HX Edit's file says HX Edit lacks it, and comes back where the unit has it`() {
        tells("bassist"); unit.models[bass] = bassValues
        unit.store(3, "Bass", withBassist())
        connect()
        val uri = Uri.parse("content://test/bass.hlx")
        val out = into(uri)
        vm.exportPreset(3, hlx = true)
        vm.exportTo(uri)
        until("exported") { st.notice.startsWith(text(R.string.export_done, 3)) }
        assertTrue(st.notice.endsWith(text(R.string.export_own_block, "Bassist")))
        val file = out.toString("UTF-8")
        assertTrue(file.contains("\"HD2_PitchBassist\"") || file.contains("\"HD2_PitchBassist\""))
        assertFalse("its On is the block's own on/off", Regex("\"On\"\\s*:").containsMatchIn(file))
        from(uri, out.toByteArray())
        vm.importPreset(uri)
        until("imported", 60000) { st.notice.startsWith(text(R.string.import_done)) }
        done()
        assertEquals(bass, unit.buffer.blocks.single().model)
    }

    @Test fun `HX Edit's file with Bassist says the block needs a build that has it`() {
        connect()
        val uri = Uri.parse("content://test/bass.hlx")
        from(uri, """{"data":{"meta":{"name":"Bass"},"tone":{"dsp0":{"block0":{"@model":"HD2_PitchBassist","@path":0,"@position":0,"@enabled":true}}}}}""".toByteArray())
        vm.importPreset(uri)
        until("imported", 60000) { st.notice.startsWith(text(R.string.import_done)) }
        done()
        assertTrue(st.notice, st.notice.contains(text(R.string.left_own_block, "Bassist")))
        assertTrue(unit.buffer.blocks.isEmpty())
    }

    // --- presets: save, copy and paste, rename, leaving one with edits

    @Test fun `a save writes the slot, renews the list and clears the edited mark`() {
        connect()
        vm.selectPreset(7); done()
        vm.setOn(sample.blocks.first().cell, !sample.blocks.first().on); done()
        vm.save(30, "Kept")
        until("saved") { st.preset == 30 && st.names[30] == "Kept" && !st.modified }
        assertEquals(!sample.blocks.first().on, Preset.decode(unit.stored[30]!!).blocks.first().on)
        assertArrayEquals(sample.encode(), unit.stored[7])
    }

    @Test fun `a copied preset is pasted over another position under its own name`() {
        connect()
        vm.copyPreset(7)
        vm.pastePreset(50)
        until("pasted") { st.names[50] == "Sample" && st.preset == 50 }
        assertEquals(sample.blocks, Preset.decode(unit.stored[50]!!).blocks)
        assertEquals(sample.tempo, Preset.decode(unit.stored[50]!!).tempo)
        assertEquals(-1, st.copied)
        assertTrue(unit.commands(FakeUnit.LIBRARIAN).none { it == 0x05 })
    }

    @Test fun `a deleted preset is an empty one under the unit's own name, saved the way a restore is, and no other is touched`() {
        connect()
        // one that sends a command from FS3, as a unit stores it: the footswitch is told of the command too
        val s0 = Session(FakeUnit(), 3000, 5); s0.setCommand(8, 1, listOf(1, 20, 127)); assertTrue(s0.preset().switches.any { it.kind == 3 })
        unit.store(7, "Sample", s0.preset())
        val others = unit.stored.withIndex().filter { it.index != 7 }.map { it.index to it.value?.copyOf() }
        vm.copyPreset(7)
        vm.erasePreset(7)
        until("deleted") { st.notice == text(R.string.preset_erased, 7) }
        done()
        val got = Preset.decode(unit.stored[7]!!)
        assertEquals("New Preset", st.names[7])
        assertEquals(emptyList<Any>(), got.blocks)
        assertEquals(0, got.switches.size + got.controllers.size + got.commands.count { it.type != 0 })
        assertEquals(listOf("SNAPSHOT 1", "SNAPSHOT 2", "SNAPSHOT 3"), got.snapshots.map { it.name })
        assertEquals(listOf(true, false, false), got.snapshots.map { it.valid })
        assertEquals("what is copied is gone with it", -1, st.copied)
        assertFalse("nothing is left to save", st.modified)
        for ((slot, doc) in others) assertArrayEquals("position $slot", doc, unit.stored[slot])
        assertTrue(unit.commands(FakeUnit.LIBRARIAN).none { it == 0x05 })
    }

    @Test fun `a preset is renamed in the list without being loaded, and the loaded one where it is`() {
        connect()
        vm.renamePresetAt(7, "Other name")
        until("renamed") { st.names[7] == "Other name" }
        assertEquals(0, st.preset)
        vm.renamePreset("Here")
        until("the loaded one") { st.name == "Here" && st.names[0] == "Here" }
        assertEquals(0, count(0x47))
    }

    @Test fun `leaving a preset with edits asks first, and each answer does what it says`() {
        connect()
        vm.selectPreset(7); done()
        val cell = sample.blocks.first().cell
        vm.setOn(cell, !sample.blocks.first().on); done()
        vm.changePreset(9)
        until("asked") { st.pendingPreset == 9 }
        vm.answerPending(null); done()
        assertEquals(7, st.preset); assertEquals(0, count(0x47))
        vm.changePreset(9); vm.answerPending(false)
        until("left without saving") { st.preset == 9 }
        assertArrayEquals(sample.encode(), unit.stored[7])
        vm.selectPreset(7); done()
        vm.setOn(cell, !sample.blocks.first().on); done()
        vm.changePreset(9); until("asked again") { st.pendingPreset == 9 }; vm.answerPending(true)
        until("saved and left") { st.preset == 9 }
        assertEquals(!sample.blocks.first().on, Preset.decode(unit.stored[7]!!).blocks.first().on)
        assertEquals("Sample", unit.names[7])
    }

    // --- snapshots

    @Test fun `snapshots are recalled, named, coloured, copied and pasted`() {
        connect()
        vm.selectPreset(7); done()
        vm.recallSnapshot(1)
        until("snapshot 2") { st.snapshot == 1 && unit.snapshot == 1 }
        vm.renameSnapshot(1, "Solo")
        vm.setSnapshotColour(1, 6)
        until("named and coloured") { st.snapshots[1].let { it.name == "Solo" && it.colour == 6 } }
        vm.copySnapshot()
        until("copied") { st.snapCopied == 1 }
        vm.recallSnapshot(2); vm.pasteSnapshot()
        until("pasted") { st.snapshots[2].name == "Solo" }
    }

    // --- Global Settings

    @Test fun `a setting is written in the type given, and a refused one goes back on the screen`() {
        unit.globals[30] = Mp.Int(2, 0xcc); unit.globals[31] = Mp.Bool(false)
        connect()
        vm.setSetting(30, Mp.Int(1, 0xcc)); done()
        assertEquals(Mp.Int(1, 0xcc), unit.globals[30])
        assertEquals(Mp.Int(1, 0xcc), st.settings[30])
        vm.setSetting(31, Mp.Int(1))             // not the type the unit holds
        until("refused") { st.message.contains("0x19") }
        assertNull("it was not on the screen before, and is not after", st.settings[31])
        assertEquals(Mp.Bool(false), unit.globals[31])
    }

    @Test fun `the VOLUME knob's choices go to the setting the firmware keeps them in`() {
        unit.globals[157] = Mp.F32(0.5f); unit.globals[156] = Mp.Int(1)
        connect()
        vm.setVolumeControls(1); done()
        assertEquals(Mp.Int(2), unit.globals[156])
        vm.setVolumeControls(2); done()
        assertEquals("a stock unit has no third choice: nothing is written", Mp.Int(2), unit.globals[156])
        vm.setVolume(0.25f); done()
        assertEquals(Mp.F32(0.25f), unit.globals[157])
    }

    @Test fun `on a customised unit the VOLUME knob's third choice and More Blocks are there`() {
        unit.hxtra(moreBlocks = true); unit.globals[157] = Mp.F32(0.5f); unit.globals[156] = Mp.Int(1)
        connect()
        until("the knob is read") { st.volume == 0.5f }
        assertEquals(br.app.hxpad.core.Firmware.Kind.HXTRA_UNTOLD, st.runs.kind)
        assertEquals(16, st.maxBlocks)
        vm.setVolumeControls(2); done()
        assertEquals(Mp.Int(2), unit.globals[244])
        assertEquals("Line 6's own setting is left alone", Mp.Int(1), unit.globals[156])
    }

    // --- files and backups

    private fun into(uri: Uri): ByteArrayOutputStream = ByteArrayOutputStream().also { app.writes(uri, it) }
    private fun from(uri: Uri, bytes: ByteArray) = app.readsOnce(uri, bytes.inputStream())

    @Test fun `a preset goes out as the unit stores it and comes back into the edit buffer, unsaved`() {
        connect()
        val uri = Uri.parse("content://test/out.hxp")
        val out = into(uri)
        var asked = ""
        vm.askSave = { asked = it }
        vm.exportPreset(7)
        assertEquals("007 Sample.hxp", asked)
        vm.exportTo(uri)
        until("exported") { st.notice == text(R.string.export_done, 7) }
        assertArrayEquals(sample.encode(), out.toByteArray())
        from(uri, out.toByteArray())
        vm.selectPreset(20); done()
        vm.importPreset(uri)
        until("imported") { st.notice == text(R.string.import_done) && st.blocks == sample.blocks }
        assertEquals(20, st.preset)
        assertNull(unit.stored[20])
        assertEquals(0, count(0x47))
    }

    @Test fun `a file that is no preset is refused before anything is sent`() {
        connect()
        val uri = Uri.parse("content://test/bad.hxp")
        from(uri, ByteArray(300) { 7 })
        vm.importPreset(uri)
        until("refused") { st.notice.startsWith(text(R.string.file_failed, "").trim().take(10)) }
        assertEquals(0, count(0x15))
    }

    @Test fun `a preset out as HX Edit's file comes back block for block`() {
        connect()
        val uri = Uri.parse("content://test/out.hlx")
        val out = into(uri)
        vm.exportPreset(7, hlx = true)
        vm.exportTo(uri)
        until("exported") { st.notice == text(R.string.export_done, 7) }
        assertTrue(out.toString("UTF-8").trimStart().startsWith("{"))
        from(uri, out.toByteArray())
        vm.selectPreset(20); done()
        vm.importPreset(uri)
        until("imported", 60000) { st.notice.startsWith(text(R.string.import_done)) }
        done()
        val got = unit.buffer
        assertEquals(sample.blocks.map { listOf(it.row, it.column, it.model, it.secondModel, it.on) }, got.blocks.map { listOf(it.row, it.column, it.model, it.secondModel, it.on) })
        for ((a, b) in sample.blocks.zip(got.blocks)) for (i in a.values.indices) (a.values[i] as? Mp.F32)?.let { want ->
            assertEquals("block ${a.model} value $i", want.value, (b.values[i] as Mp.F32).value, 1e-4f) }
        assertEquals(sample.switches.map { listOf(it.switch, it.kind, it.cell, it.param) }.toSet(), got.switches.map { listOf(it.switch, it.kind, it.cell, it.param) }.toSet())
        assertEquals(sample.tempo, got.tempo)
        assertEquals(0, count(0x47))
    }

    @Test fun `what the unit assigns to a block by itself does not stay in a preset that comes from a file, nor in a pasted block`() {
        connect()
        val free = Preset.ROW_A.first { c -> unit.buffer.blocks.none { it.cell == c } }
        vm.setModel(free, FakeUnit.PAN); done()
        assertTrue("the unit gives it a pedal", unit.buffer.controllers.any { it.cell == free })
        // the player takes both away, copies the block, and writes the preset to a file
        vm.setController(free, 0, 0, Mp.F32(0f), Mp.F32(1f)); vm.setBypassSwitch(free, -1); done()
        fun assigned(cell: Int) = unit.buffer.controllers.count { it.cell == cell } to unit.buffer.bypassSwitch(cell)
        assertEquals(0 to -1, assigned(free))
        vm.copyBlock(free); done()
        vm.save(st.preset, st.name); done()
        val uri = Uri.parse("content://test/pan.hlx")
        val out = into(uri)
        vm.exportPreset(st.preset, hlx = true); vm.exportTo(uri)
        until("exported") { st.notice == text(R.string.export_done, st.preset) }
        from(uri, out.toByteArray())
        vm.selectPreset(20); done()
        vm.importPreset(uri)
        until("imported", 60000) { st.notice.startsWith(text(R.string.import_done)) }
        done()
        assertTrue(unit.buffer.blocks.any { it.cell == free && it.model == FakeUnit.PAN })
        assertEquals(0 to -1, assigned(free))
        vm.remove(free); done()
        vm.pasteBlock(free); done()
        assertTrue(unit.buffer.blocks.any { it.cell == free && it.model == FakeUnit.PAN })
        assertEquals(0 to -1, assigned(free))
    }

    /** A backup of the fake unit as the app writes one. */
    private fun backedUp(): ByteArray {
        val uri = Uri.parse("content://test/backup.zip")
        val out = into(uri)
        vm.backup(uri)
        until("backed up", 60000) { st.backupResult == "ok" }
        vm.clearBackupResult()
        return out.toByteArray()
    }

    private fun openBackup(zip: ByteArray) {
        val uri = Uri.parse("content://test/backup-in.zip")
        from(uri, zip)
        vm.importPreset(uri)
        until("the backup's list") { st.restore.isNotEmpty() }
    }

    @Test fun `a backup holds every stored preset and setting, and reading it changes nothing on the unit`() {
        unit.store(3, "Three", sample.withTempo(90f)); unit.globals[30] = Mp.Int(2); unit.globals[31] = Mp.Bool(true)
        connect()
        val zip = backedUp()
        val got = Backup.open(zip)
        assertEquals(listOf(3 to "Three", 7 to "Sample"), got.presets.map { it.slot to it.name })
        assertArrayEquals(unit.stored[3], got.presets[0].doc)
        assertEquals(Mp.Int(2), got.settings[30]); assertEquals(Mp.Bool(true), got.settings[31]); assertEquals(Mp.F32(120f), got.settings[16])
        assertEquals(0, count(0x14) + count(0x15) + count(0x19) + count(0x47))
    }

    @Test fun `one preset of a backup comes into the edit buffer and is not saved`() {
        connect()
        val zip = backedUp()
        vm.selectPreset(20); done()
        openBackup(zip)
        assertEquals(listOf("007  Sample"), st.restore.map { it.first })
        assertTrue(st.restoreWhole)
        vm.pickRestore(0)
        until("loaded") { st.blocks == sample.blocks && st.notice == text(R.string.import_done) }
        assertEquals(0, count(0x47))
    }

    @Test fun `a whole restore writes only what differs, each preset with its own tempo, and never the VOLUME level`() {
        unit.store(3, "Three", sample.withTempo(90f)); unit.store(4, "Four", sample)
        unit.globals[30] = Mp.Int(2); unit.globals[157] = Mp.F32(0.5f)
        connect()
        val zip = backedUp()
        // since the backup: a preset changed, one renamed, one emptied, a setting changed, the knob turned
        unit.store(3, "Three", FakeUnit.empty()); unit.names[4] = "Renamed"; unit.stored[7] = null
        unit.globals[30] = Mp.Int(0); unit.globals[157] = Mp.F32(0.9f); unit.globals[16] = Mp.F32(140f)
        unit.calls.clear()
        openBackup(zip)
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        // the two settings: 30, and the tempo (16), which was 120 in the backup; the VOLUME level (157) is not counted
        assertEquals(st.notice, text(R.string.restore_done, 3, 0, 2, 0, 0, 0), st.notice)
        assertEquals(90f, Preset.decode(unit.stored[3]!!).tempo)
        assertEquals(sample.blocks, Preset.decode(unit.stored[3]!!).blocks)
        assertEquals(sample.blocks, Preset.decode(unit.stored[7]!!).blocks)
        assertEquals("Four", unit.names[4])
        assertEquals(Mp.Int(2), unit.globals[30])
        assertEquals("the level of another day could come back loud", Mp.F32(0.9f), unit.globals[157])
        // the tempo: each preset's own while it is saved, the unit's put back after each, and at the end the backup's
        assertEquals(listOf(90f, 140f, sample.tempo, 140f, 120f), unit.globalWrites.filter { it.first == 16 }.map { (it.second as Mp.F32).value })
        assertEquals(2, count(0x47))
        assertTrue(unit.commands(FakeUnit.LIBRARIAN).none { it == 0x05 })
        assertEquals("Three" to "Sample", st.names[3] to st.names[7])
        assertEquals("back on the preset that was loaded, not on the last one written", 0, st.preset)
        assertEquals(0, unit.current)
    }

    @Test fun `a restore over a unit that is as its backup writes nothing`() {
        unit.store(3, "Three", sample)
        connect()
        val zip = backedUp()
        unit.calls.clear()
        openBackup(zip)
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertEquals(text(R.string.restore_done, 0, 2, 0, 1, 0, 0), st.notice)
        assertEquals(0, count(0x15) + count(0x47) + count(0x19))
    }

    @Test fun `a whole restore whose preset the unit drops saves no empty preset and says which one`() {
        unit.store(3, "Three", sample)
        connect()
        val zip = backedUp()
        unit.store(3, "Three", sample.withTempo(60f)); unit.stored[7] = null
        unit.globals[16] = Mp.F32(140f)
        unit.dropWrites = 2          // both writes of the first preset
        openBackup(zip)
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertTrue(st.notice, st.notice.contains(text(R.string.restore_refused)) && st.notice.contains("preset 003"))
        assertEquals("the slot the unit dropped is as it was", 60f, Preset.decode(unit.stored[3]!!).tempo)
        assertEquals("the next one went through", sample.blocks, Preset.decode(unit.stored[7]!!).blocks)
        assertEquals(1, count(0x47))
    }

    @Test fun `the tempo is the unit's running one, read and written`() {
        unit.globals[157] = Mp.F32(0.5f); connect(); until("read") { st.tempo == 120f }
        vm.setTempo(93.5f); done()
        assertEquals(Mp.F32(93.5f), unit.globals[16]); assertEquals(93.5f, st.tempo)
        vm.setTempo(900f); done(); assertEquals(Mp.F32(240f), unit.globals[16])
        assertEquals("nothing else is written", setOf(16), unit.globalWrites.map { it.first }.toSet())
    }

    @Test fun `with Tempo Select on Global the one tempo for all is the one read and written`() {
        unit.globals[157] = Mp.F32(0.5f); unit.globals[14] = Mp.Int(2); unit.globals[15] = Mp.F32(77f); connect(); until("read") { st.tempo == 77f && st.tempoGlobal }
        vm.setTempo(93.5f); done()
        assertEquals(Mp.F32(93.5f), unit.globals[15]); assertEquals("the preset's is left alone", Mp.F32(120f), unit.globals[16])
    }

    @Test fun `a backup takes the IRs and a restore puts back those that changed`() {
        fun ir(n: Int, size: Int = 2048) = java.nio.ByteBuffer.allocate(4 * size).order(java.nio.ByteOrder.LITTLE_ENDIAN).also { b -> repeat(size) { b.putFloat(n / (it + 1f)) } }.array()
        unit.irs[0] = "Same" to ir(1); unit.irs[4] = "Lost" to ir(2, 1024); unit.irs[9] = "Changed" to ir(3); unit.irs[11] = "Named" to ir(4)
        connect()
        val zip = backedUp()
        unit.irs.remove(4); unit.irs[9] = "Other" to ir(7); unit.irs[11] = "Renamed" to ir(4); unit.irs[20] = "New" to ir(8)
        unit.calls.clear(); openBackup(zip); vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertEquals(text(R.string.restore_done, 0, unit.names.size, 0, unit.globals.size, 3, 1).lines()[3], st.notice.lines()[3])
        assertEquals(listOf(0 to "Same", 4 to "Lost", 9 to "Changed", 11 to "Named", 20 to "New"), unit.irs.map { it.key to it.value.first.trimEnd('\u0000') })
        assertArrayEquals(ir(2, 1024), unit.irs[4]!!.second); assertArrayEquals(ir(3), unit.irs[9]!!.second)
        assertEquals("only the two that differ are sent", 2, unit.commands(FakeUnit.LIBRARIAN).count { it == 0x09 })
        assertEquals("the app's own list follows", listOf(0, 4, 9, 11, 20), st.irs.map { it.slot })
    }

    @Test fun `a unit that does not give an IR back still makes a backup, and says which is missing`() {
        unit.irs[2] = "Shy" to ByteArray(8192); unit.refuse[FakeUnit.LIBRARIAN to 0x0b] = 3L to 7L
        connect(); val out = into(Uri.parse("content://test/backup.zip")); vm.backup(Uri.parse("content://test/backup.zip"))
        until("backed up", 60000) { st.backupResult.isNotEmpty() }
        assertEquals("ok\n003 Shy", st.backupResult)
        assertEquals(unit.stored.count { it != null }, Backup.open(out.toByteArray()).presets.size)
    }

    // --- presets changing places

    /** Presets 10 to 14, told apart by their tempo and their name; 13 is a position with no document. */
    private fun five() { for (n in listOf(10, 11, 12, 14)) unit.store(n, "P$n", sample.withTempo(60f + n)) }
    private fun tempos(slots: IntRange) = slots.map { n -> unit.stored[n]?.let { Preset.decode(it) }?.let { if (it.blocks.isEmpty()) 0 else it.tempo.toInt() } }
    private fun moved(from: Int, to: Int, swap: Boolean = false) {
        vm.carryPreset(from); vm.movePreset(to, swap)
        until("moved", 60000) { !st.reordering && st.carried < 0 && st.backup == null }
        done()
    }

    @Test fun `a preset moved down takes its place and the ones between go up by one`() {
        five(); connect(); vm.selectPreset(10); until("loaded") { st.preset == 10 }; done(); unit.calls.clear()
        moved(10, 14)
        assertEquals(listOf(71, 72, 0, 74, 70), tempos(10..14))
        assertEquals(listOf("P11", "P12", "New Preset", "P14", "P10"), unit.names.subList(10, 15))
        assertEquals("the loaded preset is followed to its new place", 14, st.preset)
        assertEquals("nothing outside the move is written", (10..14).toSet(), unit.saves.map { it.first }.toSet())
        assertTrue(unit.commands(FakeUnit.LIBRARIAN).none { it == 0x05 })
        assertEquals(0, st.unfinishedMove)
        assertFalse(java.io.File(app.filesDir, "preset-move.zip").exists())
    }

    @Test fun `a preset moved up, and two exchanged`() {
        five(); connect()
        moved(12, 10)
        assertEquals(listOf(72, 70, 71), tempos(10..12))
        moved(10, 14, swap = true)
        assertEquals(listOf(74, 70, 71), tempos(10..12)); assertEquals(72, tempos(14..14).single())
    }

    @Test fun `a move the unit stops half way loses no preset and is finished afterwards`() {
        five(); connect(); unit.calls.clear()
        unit.dropWrites = 2          // the first position's writes, both dropped
        moved(10, 12)
        assertTrue(st.notice, st.notice.startsWith("!"))
        assertEquals(3, st.unfinishedMove)
        assertEquals("nothing was saved over a preset", listOf(70, 71, 72), tempos(10..12))
        vm.clearNotice(); vm.finishMove()
        until("finished", 60000) { !st.reordering && st.unfinishedMove == 0 }
        assertEquals(listOf(71, 72, 70), tempos(10..12))
    }

    @Test fun `a move cut by the cable is offered again on connecting, and never to another unit`() {
        five(); connect()
        // as the cable left it: the first position already written, so preset 10 is on this device alone
        val s = listOf(10 to 11, 11 to 12, 12 to 10).map { (to, from) -> Reorder.Place(to, "P$from", unit.stored[from]!!) }
        Reorder.keep(java.io.File(app.filesDir, "preset-move.zip"), s)
        unit.stored[10] = unit.stored[11]
        vm.lend(); val again = FakeUnit().also { u -> for (n in 0 until 126) { u.stored[n] = unit.stored[n]; u.names[n] = unit.names[n] }; u.globals.putAll(unit.globals) }
        vm.takeBack(); vm.connectTo { again }
        until("offered") { st.unfinishedMove == 3 }
        vm.finishMove(); until("finished", 60000) { !st.reordering && st.unfinishedMove == 0 }
        assertEquals(listOf(71, 72, 70), (10..12).map { Preset.decode(again.stored[it]!!).tempo.toInt() })
        // the same file and a unit with other presets there
        Reorder.keep(java.io.File(app.filesDir, "preset-move.zip"), s)
        vm.lend(); val other = FakeUnit().also { it.store(10, "Mine", sample.withTempo(200f)) }
        vm.takeBack(); vm.connectTo { other }
        until("connected to the other") { st.link == Link.Connected }; Thread.sleep(300)
        assertEquals(0, st.unfinishedMove)
        assertEquals(emptyList<Any>(), other.saves.toList())
    }

    @Test fun `a new move is kept beside an unfinished one, never over it`() {
        five(); connect()
        // another unit's move, cut short: what it holds is nowhere else
        val first = java.io.File(app.filesDir, "preset-move.zip")
        Reorder.keep(first, listOf(Reorder.Place(10, "Theirs", sample.withTempo(200f).encode())))
        val theirs = first.readBytes()
        unit.dropWrites = 2
        moved(10, 12)
        assertEquals(3, st.unfinishedMove)
        assertArrayEquals(theirs, first.readBytes())
        assertEquals(2, Reorder.files(app.filesDir).size)
        // and it is this unit's own that is found again
        vm.lend(); vm.clearNotice()
        val again = FakeUnit().also { u -> for (n in 0 until 126) { u.stored[n] = unit.stored[n]; u.names[n] = unit.names[n] }; u.globals.putAll(unit.globals) }
        vm.takeBack(); vm.connectTo { again }
        until("offered") { st.unfinishedMove == 3 }
        vm.finishMove(); until("finished", 60000) { !st.reordering && st.unfinishedMove == 0 }
        assertEquals(listOf(71, 72, 70), (10..12).map { Preset.decode(again.stored[it]!!).tempo.toInt() })
        assertEquals("only the finished one is taken away", listOf(first), Reorder.files(app.filesDir))
        assertArrayEquals(theirs, first.readBytes())
    }

    @Test fun `a restore whose unit goes silent stops there and says what was not reached`() {
        for (n in 3..6) unit.store(n, "P$n", sample.withTempo(90f + n))
        unit.globals[16] = Mp.F32(120f)
        connect()
        val zip = backedUp()
        for (n in 3..6) unit.store(n, "P$n", sample)
        openBackup(zip)
        unit.slow[FakeUnit.EDITOR to 0x47] = 300
        unit.calls.clear()
        vm.restoreAll()
        until("the second save") { count(0x47) == 2 }
        unit.close()
        until("said") { st.notice.isNotEmpty() }
        val n = unit.stored.count { it != null }
        assertTrue(st.notice, st.notice.startsWith(text(R.string.restore_stopped, "preset 004", "X", 0, 0, 0, 0, 0, 0, 0, 0, 0).substringBefore("X")))
        assertTrue(st.notice, "1 written, 0 already the same, ${n - 2} not reached" in st.notice)
        assertEquals("no save was asked for after it", 2, count(0x47))
        until("the session ended") { st.link != Link.Connected }
        assertTrue("and it is still there to be read", st.notice.isNotEmpty())
    }

    @Test fun `a file far too big is refused in words`() {
        connect()
        val uri = Uri.parse("content://test/film.mp4")
        from(uri, ByteArray(33 * 1024 * 1024))
        vm.importPreset(uri)
        until("said") { st.notice == text(R.string.file_failed, text(R.string.why_too_big)) }
        done()
    }

    @Test fun `a firmware opened as a preset is told where firmware is installed`() {
        connect()
        // an .hxf is a FORM of kind L6FF; the real ones are about 45 MB, more than is read here
        val head = "FORM".toByteArray() + byteArrayOf(2, -69, -99, -28) + "L6FFHEAD".toByteArray()
        for (size in listOf(33 * 1024 * 1024, 4096)) {
            val uri = Uri.parse("content://test/firmware-$size.hxf")
            from(uri, head.copyOf(size))
            unit.calls.clear()
            vm.importPreset(uri)
            until("said for $size") { st.notice == text(R.string.file_failed, text(R.string.why_firmware_file)) }
            assertEquals("nothing was written", 0, count(0x47))
            done()
            vm.clearNotice()
        }
    }

    // --- HX Edit's whole backup

    /** A backup of HX Edit put together here, as HxbTest lays one out: one setlist, whose positions are its places in the list. */
    private fun hxb(presets: Map<Int, String>, glob: String? = null): ByteArray {
        val list = """{"data": {"meta": {"name": "HX Stomp"}, "presets": [${(0..presets.keys.max()).joinToString { presets[it] ?: "{}" }}]}, "meta": {"name": "HX Stomp"}, "schema": "L6Setlist", "version": 2}"""
        fun little(size: Int, fill: java.nio.ByteBuffer.() -> Unit) = java.nio.ByteBuffer.allocate(size).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply(fill).array()
        val sections = listOf("HXDI" to little(24) { putInt(2162694).putInt(0x03800000).putLong(0).putInt(1700000000) }, "SLNM" to "PRESETS\u0000".toByteArray(), "SL00" to list.toByteArray()) + listOfNotNull(glob?.let { "GLOB" to it.toByteArray() })
        var at = 24L
        val rows = little(36 * sections.size) { for ((tag, b) in sections) { put(tag.reversed().toByteArray()).putLong(at).putLong(b.size.toLong()).putInt(0).putLong(b.size.toLong()).putInt(0); at += b.size } }
        val head = little(24) { put("AF6L".toByteArray()).putInt(1).putLong(at).putLong(sections.size.toLong()) }
        return sections.fold(head) { all, (_, b) -> all + b } + rows
    }

    private fun drive(name: String, value: Double, tempo: Int = 92, model: String = "HD2_DistHorizonDrive") = """{"meta": {"name": "$name"}, "device": 2162694, "tone": {
        "dsp0": {"block0": {"@model": "$model", "@path": 0, "@position": 3, "@enabled": true, "@stereo": false, "@type": 0, "Drive": $value},
                 "inputA": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 1, "noiseGate": false, "threshold": -48, "decay": 0.5},
                 "outputA": {"@model": "HelixStomp_AppDSPFlowOutputMain", "@output": 1, "pan": 0.5, "gain": 0}},
        "dsp1": {}, "snapshot0": {"@name": "SNAPSHOT 1", "@valid": true, "@ledcolor": 0, "@tempo": $tempo, "blocks": {"dsp0": {"block0": true}}},
        "global": {"@model": "@global_params", "@current_snapshot": 0, "@tempo": $tempo, "@topology0": "A"}}}"""

    private fun restoreWhole(backup: ByteArray): String {
        openBackup(backup)
        vm.clearNotice()
        vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        return st.notice
    }

    @Test fun `HX Edit's whole backup is built and saved where it differs, and a second restore writes nothing`() {
        unit.store(20, "Mine", sample)
        unit.current = 20; unit.buffer = sample; unit.bufferName = "Mine"
        unit.globals[16] = Mp.F32(140f)
        connect()
        val backup = hxb(mapOf(1 to drive("One", 0.25), 2 to drive("Two", 0.5, tempo = 150), 4 to drive("Four", 0.75)))
        assertEquals(text(R.string.restore_hxb_done, 3, 0), restoreWhole(backup))
        assertEquals(listOf(1, 2, 4), unit.saves.map { it.first })
        assertEquals("a position the backup has empty is left alone", null, unit.stored[3])
        assertEquals(150f, Preset.decode(unit.stored[2]!!).tempo)
        assertEquals("the preset that was loaded is back", 20 to 20, unit.current to st.preset)
        assertEquals(sample.blocks, unit.buffer.blocks)

        // one changed, one renamed, one as it was
        unit.stored[1] = Preset.decode(unit.stored[1]!!).withValue(0, 3, 0, Mp.F32(0.9f)).encode()
        unit.names[4] = "Renamed"
        val two = unit.stored[2]
        unit.saves.clear(); unit.calls.clear()
        assertEquals(text(R.string.restore_hxb_done, 2, 1), restoreWhole(backup))
        assertEquals(listOf(1 to "One", 4 to "Four"), unit.saves.map { it.first to it.second })
        assertEquals(0.25f, (Preset.decode(unit.stored[1]!!).blocks.single().values[0] as Mp.F32).value, 1e-4f)
        assertTrue("the equal one is the same bytes", two === unit.stored[2])
        assertEquals("only the one whose preset differs is built", 1, count(0x28))
        assertEquals(20, unit.current)

        unit.saves.clear(); unit.calls.clear(); unit.globalWrites.clear()
        assertEquals(text(R.string.restore_hxb_done, 0, 3), restoreWhole(backup))
        assertEquals(0, count(0x47) + count(0x15) + count(0x28) + unit.globalWrites.size)
        assertEquals(20, unit.current)
    }

    @Test fun `HX Edit's whole backup brings its Global Settings, only those that differ and that the unit's menu offers`() {
        unit.globals[10] = Mp.Bool(false); unit.globals[14] = Mp.Int(2); unit.globals[153] = Mp.F32(0f); unit.globals[157] = Mp.F32(0.4f)
        connect()
        openBackup(hxb(mapOf(1 to drive("One", 0.25)), """{"System": {"MIDIThru": true, "TempoSelect": 2, "MIDIBaseChannel": 99}, "DSP": {"UsbIn12Trim": -6, "MasterVolState": 1}}"""))
        assertTrue(st.restoreSettings)
        vm.clearNotice(); vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertEquals(text(R.string.restore_hxb_done_settings, 1, 0, 2, 1) + "\n\n" + text(R.string.restore_refused) + "\n• setting 9", st.notice)
        assertEquals(listOf(10 to Mp.Bool(true), 153 to Mp.F32(-6f)), unit.globalWrites.filter { it.first != 16 })
        assertEquals("the VOLUME knob's level stays", Mp.F32(0.4f), unit.globals[157])
    }

    @Test fun `HX Edit's whole backup stops at the first preset the unit refuses, and the later ones are untouched`() {
        for (i in 1..4) unit.store(i, "Old $i", sample)
        val before = unit.stored.toList()
        unit.current = 3; unit.buffer = sample; unit.bufferName = "Old 3"
        // the unit knows nothing of the second preset's model, whatever the app's catalog says
        val screams = vm.catalog.browser.flatMap { it.second }.filter { (_, m) -> m.symbol.startsWith("HD2_DistScream808") }.map { it.first }
        assertTrue(screams.isNotEmpty())
        screams.forEach { unit.models.remove(it) }
        connect()
        val said = restoreWhole(hxb(mapOf(1 to drive("One", 0.25), 2 to drive("Two", 0.5, model = "HD2_DistScream808"), 3 to drive("Three", 0.5), 4 to drive("Four", 0.75))))
        assertTrue(said, said.contains("002 Two"))
        assertEquals("only the one before it was saved", listOf(1), unit.saves.map { it.first })
        for (i in 2..4) { assertTrue("slot $i is as it was", before[i] === unit.stored[i]); assertEquals("Old $i", unit.names[i]) }
        assertEquals("the preset that was loaded is back, without what was half built", 3, unit.current)
        assertEquals(sample.blocks, unit.buffer.blocks)
        assertEquals("Old 3", st.name)
    }

    @Test fun `HX Edit's whole backup stops at a save the unit refuses or a preset it drops`() {
        for (i in 1..2) unit.store(i, "Old $i", sample)
        val before = unit.stored.toList()
        connect()
        val backup = hxb(mapOf(1 to drive("One", 0.25), 2 to drive("Two", 0.5)))
        unit.refuse[FakeUnit.EDITOR to 0x47] = 2L to -3L
        assertTrue(st.notice, restoreWhole(backup).contains("001 One"))
        assertEquals(1, count(0x47))
        unit.refuse.clear()
        // every whole preset dropped: the save must never come
        unit.dropWrites = 1000; unit.calls.clear()
        assertTrue(st.notice, restoreWhole(backup).contains("001 One"))
        assertEquals(0, count(0x47))
        assertEquals(before.map { it?.size }, unit.stored.map { it?.size })
        assertTrue(before.indices.all { before[it] === unit.stored[it] })
        assertEquals(0, unit.current)
    }

    @Test fun `a preset of two rows with footswitches, controllers and snapshots is restored from HX Edit's backup once`() {
        connect()
        val uri = Uri.parse("content://test/rich.hlx")
        val out = into(uri)
        vm.exportPreset(7, hlx = true)
        vm.exportTo(uri)
        until("exported") { st.notice == text(R.string.export_done, 7) }
        // the "data" of an .hlx is what the backup keeps of a preset
        val file = org.json.JSONObject(out.toString("UTF-8"))
        val backup = hxb(mapOf(9 to file.optJSONObject("data").let { it ?: file }.toString()))
        val first = restoreWhole(backup)
        assertTrue(first, first.startsWith(text(R.string.restore_hxb_done, 1, 0)))
        val got = Preset.decode(unit.stored[9]!!)
        assertEquals(sample.blocks.map { listOf(it.row, it.column, it.model, it.secondModel, it.on) }, got.blocks.map { listOf(it.row, it.column, it.model, it.secondModel, it.on) })
        assertEquals(sample.switches.map { listOf(it.switch, it.kind, it.cell, it.param) }.toSet(), got.switches.map { listOf(it.switch, it.kind, it.cell, it.param) }.toSet())
        assertEquals(sample.controllers.size, got.controllers.size)
        unit.saves.clear()
        assertEquals(text(R.string.restore_hxb_done, 0, 1), restoreWhole(backup))
        assertEquals(0, unit.saves.size)
    }

    @Test fun `snapshots and the mixer come back from HX Edit's backup from a unit that answers a recall late`() {
        // one row, a mixer of its own, and three visited snapshots that turn the first block on and off
        val one = sample.blocks.filter { it.row == 1 }.fold(sample) { p, b -> p.withoutBlock(b.cell) }
        val at = one.blocks.first { it.on }.cell
        val mine = one.withRouting(Preset.MERGE, 151, listOf(Mp.F32(0f), Mp.F32(0.5f), Mp.F32(0f), Mp.F32(0.5f), Mp.Bool(false), Mp.F32(3f)))
            .withSnapshotValid(1, true).withSnapshotState(1, at, false).withSnapshotValid(2, true).withSnapshotState(2, at, true)
        unit.store(7, "Mine", mine)
        unit.buffer = one.withRouting(Preset.MERGE, 151, listOf(Mp.F32(0f), Mp.F32(0.2f), Mp.F32(0f), Mp.F32(0.8f), Mp.Bool(false), Mp.F32(0f)))
        connect()
        val uri = Uri.parse("content://test/late.hlx"); val out = into(uri)
        vm.exportPreset(7, hlx = true); vm.exportTo(uri)
        until("exported") { st.notice == text(R.string.export_done, 7) }
        val file = org.json.JSONObject(out.toString("UTF-8")).let { it.optJSONObject("data") ?: it }.toString()
        unit.lateRecalls = true
        assertTrue(restoreWhole(hxb(mapOf(9 to file))).startsWith(text(R.string.restore_hxb_done, 1, 0)))
        val got = Preset.decode(unit.stored[9]!!)
        assertEquals(mine.snapshots.map { it.valid }, got.snapshots.map { it.valid })
        assertEquals(listOf(true, false, true), (0..2).map { got.snapshotStates(it)[at] })
        assertEquals(mine.routing(Preset.MERGE), got.routing(Preset.MERGE))
        unit.saves.clear()
        assertEquals("nothing is left to write", text(R.string.restore_hxb_done, 0, 1), restoreWhole(hxb(mapOf(9 to file))))
        assertEquals(0, unit.saves.size)
    }

    @Test fun `a unit that answers saves and keeps no more of them is not said to be restored`() {
        for (n in 3..5) unit.store(n, "Kept $n", sample)
        connect()
        val zip = backedUp()
        for (n in 3..5) unit.store(n, "Kept $n", sample.withTempo(60f))
        unit.savesKept = 1
        openBackup(zip); vm.restoreAll()
        until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertTrue(st.notice, st.notice.contains(text(R.string.restore_refused)) && "preset 004" in st.notice && "preset 005" in st.notice && "preset 003" !in st.notice)
        assertTrue(st.notice, text(R.string.why_not_kept) in st.notice)
        assertEquals("one was written", text(R.string.restore_done, 1, 1, 0, 0, 0, 0).lines()[2], st.notice.lines()[2])
        // HX Edit's the same
        vm.clearNotice()
        val said = restoreWhole(hxb(mapOf(20 to drive("One", 0.25))))
        assertTrue(said, said.startsWith(text(R.string.restore_hxb_done, 0, 0)) && text(R.string.why_not_kept) in said)
    }

    @Test fun `two blocks in one column keep every whole preset out, one block's own commands and a move do not`() {
        unit.guardsColumns = true
        connect()
        val id = vm.catalog.browser.first { it.first == "delay" }.second.first().first
        vm.setModel(1, id); vm.setModel(11, id); done()
        val source = unit.buffer.inputSource
        vm.setInputSource(if (source == 4) 1 else 4)
        until("the user is told") { st.message == text(R.string.not_applied) }
        done()
        assertEquals(listOf(1, 11), cells().sorted()); assertEquals(source, unit.buffer.inputSource)
        vm.clearMessage()
        vm.remove(1); done()
        assertEquals("a removal goes round it, and the one below is where it was", listOf(11), cells())
        vm.setModel(1, id); done()
        vm.drop(11, 13); done()
        assertEquals("a move to a free column is taken", listOf(1, 13), cells().sorted())
        vm.remove(1); done()
        assertEquals("and then the removal", listOf(13), cells())
        assertEquals("", st.message)
        assertEquals(0, count(0x47))
    }

    @Test fun `a paste whose assignments the unit does not take keeps the block and says what is missing`() {
        connect()
        vm.selectPreset(7); done()
        val b = sample.blocks.first { blk -> sample.bypassSwitch(blk.cell) >= 0 }
        vm.copyBlock(b.cell); done()
        vm.selectPreset(20); done()
        unit.ignoreWrites = 1
        vm.pasteBlock(4)
        until("the notice") { st.notice.contains(text(R.string.why_not_applied)) }
        done()
        assertEquals(b.model, unit.buffer.blocks.single().model)
        assertEquals(-1, unit.buffer.bypassSwitch(4))
        assertEquals(0, count(0x47))
    }

    @Test fun `HX Edit's backup saves nothing over a slot when the unit keeps the preset it had`() {
        for (i in 1..2) unit.store(i, "Old $i", sample)
        val before = unit.stored.toList()
        connect()
        unit.ignoreWrites = 1000
        val said = restoreWhole(hxb(mapOf(1 to drive("One", 0.25), 2 to drive("Two", 0.5))))
        assertTrue(said, said.contains("001 One") && said.contains(text(R.string.not_applied)))
        assertEquals(0, count(0x47))
        assertTrue(before.indices.all { before[it] === unit.stored[it] })
        unit.ignoreWrites = 0
    }

    @Test fun `a file of HX Edit the unit does not take is said, and nothing is saved`() {
        connect()
        vm.selectPreset(7); done()
        unit.ignoreWrites = 1
        val uri = Uri.parse("content://test/one.hlx")
        from(uri, """{"schema": "L6Preset", "version": 6, "data": ${drive("One", 0.25)}}""".toByteArray())
        vm.importPreset(uri)
        until("said") { st.notice == text(R.string.file_failed, text(R.string.not_applied)) }
        done()
        assertEquals(sample.blocks, unit.buffer.blocks)
        assertEquals(0, count(0x47))
    }

    // --- IRs

    private fun wav(): ByteArray {
        val n = 2048
        val b = java.nio.ByteBuffer.allocate(44 + 2 * n).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + 2 * n).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(48000).putInt(96000).putShort(2).putShort(16).put("data".toByteArray()).putInt(2 * n)
        repeat(n) { b.putShort((if (it == 0) 16000 else 0).toShort()) }
        return b.array()
    }

    @Test fun `a wav goes to the first free IR slot and the block is pointed at it`() {
        unit.irs[0] = "taken" to ByteArray(4 * 2048)
        connect()
        val (id, m) = vm.catalog.browser.flatMap { it.second }.first { (_, m) -> m.knobs.any { it.display == "dynamicList" } }
        val index = m.knobs.indexOfFirst { it.display == "dynamicList" }
        vm.setModel(1, id); done()
        val uri = Uri.parse("content://test/cab.wav")
        from(uri, wav())
        vm.importInto(1, index, "ir")
        vm.importPicked(uri)
        until("imported") { st.irs.size == 2 && st.importing.isEmpty() }
        done()
        assertEquals(listOf(0, 1), st.irs.map { it.slot })
        assertEquals(4 * 2048, unit.irs[1]!!.second.size)
        val v = unit.buffer.blocks.single().values[index]
        assertEquals("the value counts slots from 1", 2f, (v as? Mp.F32)?.value ?: (v as Mp.Int).value.toFloat())
        // the window of the list stays open: it says what arrived and where, until the list is opened again
        assertEquals(text(R.string.ir_arrived, "cab", 2), st.irArrived)
        vm.importInto(1, index, "ir"); assertEquals("", st.irArrived)
        vm.renameIr(1, "Mine"); vm.deleteIr(0)
        until("renamed and deleted") { st.irs == listOf(Session.Ir(1, "Mine")) }
    }

    private fun irBytes(seed: Int) = java.nio.ByteBuffer.allocate(4 * 2048).order(java.nio.ByteOrder.LITTLE_ENDIAN).also { b -> repeat(2048) { b.putFloat((it + seed) / 4096f) } }.array()

    @Test fun `an IR is exported as a wav that reads back the same, copied and moved`() {
        unit.irs[2] = "Two" to irBytes(1); unit.irs[5] = "Five" to irBytes(9)
        connect()
        until("the IRs listed") { st.irs.map { it.slot } == listOf(2, 5) }      // the list comes after the preset
        var asked = ""
        vm.askSave = { asked = it }
        vm.exportIr(2)
        assertEquals("Two.wav", asked)
        val file = java.io.File.createTempFile("cab", ".wav")
        vm.exportTo(Uri.fromFile(file))
        until("exported") { st.notice.startsWith("✓") }
        org.junit.Assert.assertArrayEquals(irBytes(1), br.app.hxpad.core.Wav.ir(file.readBytes()))
        assertEquals("a read writes nothing", 0, count(0x47))

        vm.copyIr(2, 7, false)
        until("copied") { unit.irs[7]?.first == "Two" }
        org.junit.Assert.assertArrayEquals(irBytes(1), unit.irs[7]!!.second)
        vm.copyIr(7, 5, true)
        until("moved over another") { unit.irs[5]?.first == "Two" && 7 !in unit.irs }
        until("listed") { st.irs.map { it.slot } == listOf(2, 5) }
    }

    @Test fun `a move whose copy does not take keeps the IR where it was`() {
        unit.irs[2] = "Two" to irBytes(1)
        connect()
        unit.refuse[FakeUnit.LIBRARIAN to 0x09] = 2L to -3L
        vm.copyIr(2, 7, true)
        until("said") { st.message.isNotEmpty() || st.notice.isNotEmpty() }
        done()
        assertEquals(setOf(2), unit.irs.keys)
    }

    @Test fun `several files at once go to the free slots, and the one that is no IR is named`() {
        unit.irs[0] = "taken" to ByteArray(4 * 2048)
        connect()
        val (id, m) = vm.catalog.browser.flatMap { it.second }.first { (_, m) -> m.knobs.any { it.display == "dynamicList" } }
        val index = m.knobs.indexOfFirst { it.display == "dynamicList" }
        vm.setModel(1, id); done()
        val uris = listOf("a.wav", "bad.wav", "b.wav").map { Uri.parse("content://test/$it") }
        from(uris[0], wav()); from(uris[1], "no".toByteArray()); from(uris[2], wav())
        vm.importInto(1, index, "ir")
        vm.importPicked(uris)
        until("imported") { st.notice.isNotEmpty() && st.importing.isEmpty() }
        done()
        assertEquals(listOf("taken", "a", "b"), unit.irs.values.map { it.first })
        assertTrue(st.notice, st.notice.startsWith(text(R.string.irs_imported, 2)) && "bad.wav" in st.notice)
        val v = unit.buffer.blocks.single().values[index]
        assertEquals(2f, (v as? Mp.F32)?.value ?: (v as Mp.Int).value.toFloat())
    }

    @Test fun `an IR that arrives when the unit is on another preset is stored, and no block of that one is touched`() {
        connect()
        val (id, m) = vm.catalog.browser.flatMap { it.second }.first { (_, m) -> m.knobs.any { it.display == "dynamicList" } }
        val index = m.knobs.indexOfFirst { it.display == "dynamicList" }
        vm.setModel(1, id); done()
        unit.store(20, "Same block", unit.buffer)
        val uri = Uri.parse("content://test/cab.wav")
        from(uri, wav())
        vm.importInto(1, index, "ir")
        unit.slow[FakeUnit.LIBRARIAN to 0x09] = 400
        unit.calls.clear()
        vm.importPicked(uri)
        until("on its way") { unit.commands(FakeUnit.LIBRARIAN).contains(0x09) }
        unitGoesTo(20, tell = false)
        until("said") { st.notice == text(R.string.ir_stored_elsewhere, "cab", 1) }
        done()
        assertEquals(1, st.irs.size); assertEquals(0, count(0x1e)); assertEquals(20, st.preset)
    }

    // --- a file that comes back after Android ended the app

    /** The app as Android begins it again, with what it had saved. */
    private fun again(saved: androidx.lifecycle.SavedStateHandle, work: (HxViewModel) -> Unit) {
        val vm2 = HxViewModel(app, androidx.lifecycle.SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })).quick()
        try { work(vm2) } finally { vm2.lend() }
    }

    /** A slot chosen in a first life of the app, whose session has ended; gives what was saved and the slot's value. */
    private fun chosen(): Pair<androidx.lifecycle.SavedStateHandle, Int> {
        val saved = androidx.lifecycle.SavedStateHandle()
        val (id, m) = vm.catalog.browser.flatMap { it.second }.first { (_, m) -> m.knobs.any { it.display == "dynamicList" } }
        val index = m.knobs.indexOfFirst { it.display == "dynamicList" }
        again(saved) { /* nothing was saved yet */ }
        val first = HxViewModel(app, saved).quick()
        first.connectTo { unit }; until("connected") { first.state.value.link == Link.Connected }
        first.setModel(1, id); until("the block") { first.state.value.blocks.any { it.model == id } && !first.state.value.busy }
        first.importInto(1, index, "ir")
        first.lend(); unit.again()
        return saved to index
    }

    @Test fun `a file that comes back after Android ended the app goes to the slot it was picked for, and its list opens again`() {
        val (saved, index) = chosen()
        val uri = Uri.parse("content://test/cab.wav"); from(uri, wav())
        again(saved) { late ->
            late.connectTo { Thread.sleep(300); unit }
            late.importPicked(uri)                         // the file is here before the unit is
            until("imported") { late.state.value.irs.size == 1 && late.state.value.importing.isEmpty() && !late.state.value.busy }
            assertEquals(PickAgain(1, index, "ir", false), late.state.value.pickAgain)
            until("the block points at it") { unit.buffer.blocks.single().values[index].let { (it as? Mp.F32)?.value ?: (it as Mp.Int).value.toFloat() } == 1f }
            assertEquals("", late.state.value.notice)
        }
    }

    @Test fun `with another preset there, no unit or no slot known, a file that comes back is not imported and the user is told`() {
        val (saved, _) = chosen()
        val uri = Uri.parse("content://test/cab.wav"); from(uri, wav())
        unit.buffer = sample
        again(saved) { late ->
            late.connectTo { unit }
            late.importPicked(uri)
            until("told") { late.state.value.notice == text(R.string.pick_slot_again) }
        }
        again(saved) { late -> late.importPicked(uri); until("told with no unit") { late.state.value.notice == text(R.string.pick_slot_again) } }
        connect0()
        vm.importPicked(uri)
        until("told with no slot") { st.notice == text(R.string.pick_slot_again) }
        done()
        assertEquals(emptySet<Int>(), unit.irs.keys)
    }
    private fun connect0() { unit.again(); connect() }

    // --- a bridge's link opened over a session

    @Test fun `a bridge's link accepted over a session ends it and connects, but never over long work`() {
        val code = PairingCode.random()
        val there = other()
        val server = BridgeServer(code, { there.again(); there }, { })
        try {
            val b = Bridges.Bridge("made up", "127.0.0.1", server.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text)
            connect()
            val uri = Uri.parse("content://test/cab.wav"); from(uri, wav())
            vm.selectPreset(7); until("the preset") { st.preset == 7 && !st.busy }
            vm.importInto(st.blocks.first().cell, 0, "ir")
            unit.slow[FakeUnit.LIBRARIAN to 0x0d] = 700             // the list the import waits behind
            unit.slow[FakeUnit.LIBRARIAN to 0x09] = 600
            vm.bridgeOffer.value = b
            vm.loadIrs()
            vm.importPicked(uri)
            until("waiting its turn") { st.importing.isNotEmpty() }
            assertEquals("not begun yet", 0, UnitWork.running.value)
            assertFalse("an IR is to go", vm.connectOffered(b))
            until("on its way") { unit.commands(FakeUnit.LIBRARIAN).contains(0x09) }
            assertFalse("an IR is on its way", vm.connectOffered(b))
            assertEquals("the question stays", b, vm.bridgeOffer.value)
            until("stored") { unit.irs.isNotEmpty() && st.importing.isEmpty() && UnitWork.running.value == 0 }
            done()
            assertTrue(vm.connectOffered(b))
            assertNull(vm.bridgeOffer.value)
            until("connected through the bridge") { st.link == Link.Connected && vm.bridge == b }
            assertTrue("the first unit was let go", unit.closed)
            vm.lend()
        } finally { server.close() }
    }

    // ---- what is written over or erased by hand is kept, under the session

    private fun copies() = vm.keptCopies()
    private fun freshCopies() = java.io.File(app.filesDir, "replaced").deleteRecursively()
    private fun told() = copies().map { Triple(it.kind, it.at, it.name) }.sortedBy { it.toString() }
    private val other get() = sample.withoutBlock(sample.blocks.first().cell)

    private fun three() {
        freshCopies()
        unit.store(3, "Three", sample); unit.store(4, "Four", other)
        for (n in 0..1) unit.irs[n] = "Ir ${n + 1}" to irSamples(n + 1)
        unit.current = 3; unit.buffer = sample; unit.bufferName = "Three"
        unit.globals[FakeUnit.TEMPO] = Mp.F32(sample.tempo)      // as the unit has it once the preset is loaded
        connect(); vm.loadIrs(); until("irs") { st.irs.size == 2 }
    }
    private fun irSamples(n: Int) = ByteArray(8192) { i -> if (i % 4 == 3) 0x3c else if (i % 4 == 2) n.toByte() else 0 }
    private fun edited() { val n = st.blocks.size; vm.remove(st.blocks.first().cell); until("edited") { st.blocks.size == n - 1 && st.modified } }
    private fun saved(slot: Int, name: String) { val n = unit.saves.size; vm.save(slot, name); until("saved") { unit.saves.size > n }; done() }

    @Test fun `saves of one visit keep what the position held before them, once`() {
        three()
        val before = unit.stored[3]!!.copyOf()
        edited(); saved(3, "Three"); edited(); saved(3, "Three")
        assertEquals(listOf(Triple("preset", 3, "Three")), told())
        assertArrayEquals(before, copies().single().file.readBytes())
        // another visit keeps what this one left there
        vm.selectPreset(4); until("on 4") { st.preset == 4 && !st.busy }
        vm.selectPreset(3); until("on 3") { st.preset == 3 && !st.busy }
        val left = unit.stored[3]!!.copyOf()
        edited(); saved(3, "Three"); done()
        assertEquals(2, copies().size)
        assertTrue(copies().any { it.file.readBytes().contentEquals(left) })
    }

    @Test fun `save as keeps the other position, and identical or empty content keeps nothing`() {
        three()
        saved(3, "Three")
        assertEquals("the same content", emptyList<Any>(), told())
        saved(9, "New")
        assertEquals("an empty position", emptyList<Any>(), told())
        vm.selectPreset(3); until("on 3") { st.preset == 3 && !st.busy }
        val four = unit.stored[4]!!.copyOf()
        saved(4, "Mine")
        assertEquals(listOf(Triple("preset", 4, "Four")), told())
        assertArrayEquals(four, copies().single().file.readBytes())
    }

    @Test fun `paste and erase keep what they write over`() {
        three()
        val four = unit.stored[4]!!.copyOf()
        vm.copyPreset(3); vm.pastePreset(4); until("pasted") { unit.saves.isNotEmpty() && !st.busy }; done()
        assertEquals(listOf(Triple("preset", 4, "Four")), told())
        assertArrayEquals(four, copies().single().file.readBytes())
        val three = unit.stored[3]!!.copyOf()
        vm.erasePreset(3); until("erased") { st.notice.isNotEmpty() }; done()
        assertArrayEquals(three, copies().single { it.at == 3 }.file.readBytes())
        vm.clearNotice(); vm.erasePreset(3); until("again") { st.notice.isNotEmpty() }; done()
        assertEquals("an empty one is nothing to keep", 2, copies().size)
    }

    @Test fun `a move and a swap lose nothing, and keep nothing`() {
        three()
        vm.carryPreset(3); vm.movePreset(6, false); until("moved") { unit.names[6] == "Three" && !st.reordering }; done()
        vm.carryPreset(6); vm.movePreset(4, true); until("swapped") { unit.names[4] == "Three" && !st.reordering }; done()
        assertEquals(emptyList<Any>(), told())
    }

    @Test fun `renaming keeps nothing, removing an IR and copying one over another keep it`() {
        three()
        vm.renamePresetAt(4, "Other"); vm.renameIr(0, "Uno"); done()
        assertEquals(emptyList<Any>(), told())
        vm.copyIr(0, 1, true); until("moved") { unit.irs[0] == null && unit.irs[1]?.first == "Uno" }; done()
        assertEquals("the one written over, not the one moved", listOf(Triple("ir", 2, "Ir 2")), told())
        assertArrayEquals(br.app.hxpad.core.Wav.file(irSamples(2)), copies().single().file.readBytes())
        vm.deleteIr(1); until("removed") { unit.irs[1] == null }; done()
        assertEquals(listOf(Triple("ir", 2, "Ir 2"), Triple("ir", 2, "Uno")), told())
    }

    @Test fun `a whole backup put back keeps only what it changes, as one group`() {
        three()
        val zip = into(Uri.parse("content://test/all.zip")).let { out -> vm.backup(Uri.parse("content://test/all.zip")); until("backed up", 60000) { st.backupResult.isNotEmpty() }; out.toByteArray() }
        vm.clearBackupResult()
        unit.store(4, "Changed", sample); unit.irs[1] = "Changed" to irSamples(7)
        assertTrue(restoreWhole(zip).isNotEmpty()); done()
        assertEquals(listOf(Triple("ir", 2, "Changed"), Triple("preset", 4, "Changed")), told())
        assertEquals(1, copies().map { it.group }.distinct().size)
        assertTrue(copies().first().group != null)
    }

    @Test fun `HX Edit's backup put back keeps what it changes, as one group`() {
        three()
        restoreWhole(hxb(mapOf(3 to drive("One", 0.25), 4 to drive("Two", 0.5)))); done()
        assertEquals(listOf(Triple("preset", 3, "Three"), Triple("preset", 4, "Four")), told())
        assertTrue(copies().all { it.group != null })
    }

    @Test fun `a kept copy put back by hand goes the same way, and what is there is kept`() {
        three()
        val three = unit.stored[3]!!.copyOf(); val four = unit.stored[4]!!.copyOf()
        vm.erasePreset(3); until("erased") { st.notice.isNotEmpty() }; done(); vm.clearNotice()
        vm.putBack(copies().single(), 4); until("back") { st.notice.isNotEmpty() && !st.puttingBack }; done()
        assertArrayEquals(three, unit.stored[4]); assertEquals("Three", unit.names[4])
        assertArrayEquals(four, copies().single { it.at == 4 }.file.readBytes())
        vm.clearNotice(); vm.deleteIr(0); until("removed") { unit.irs[0] == null }; done()
        vm.putBack(copies().single { it.ir }, 2); until("ir back") { st.notice.isNotEmpty() && !st.puttingBack }; done()
        assertArrayEquals(irSamples(1), unit.irs[1]!!.second)
        assertTrue(copies().any { it.ir && it.name == "Ir 2" })
    }

    @Test fun `with no copy nothing is written, until the person says so`() {
        three()
        unit.unreadable += 4
        vm.copyPreset(3); vm.pastePreset(4); until("asked") { st.noCopy }; done()
        assertEquals(0, unit.saves.size); assertEquals("Four", unit.names[4])
        assertTrue(st.message, st.message.contains(text(R.string.why_no_copy)))
        vm.allowNoCopy(true)
        vm.copyPreset(3); vm.pastePreset(4); until("pasted") { unit.saves.isNotEmpty() }; done()
        assertEquals("Three", unit.names[4])
        // that once only
        vm.copyPreset(6); vm.copyPreset(3); vm.pastePreset(4); until("asked again") { st.noCopy }
    }

    @Test fun `the bytes a write sends are the same with the copy and without it`() {
        three()
        val doc = other.encode()
        fun sent(keeper: br.app.hxpad.core.Keeper?): List<Pair<Int, Mp?>> {
            val u = FakeUnit().also { it.store(3, "Three", sample) }
            val s = br.app.hxpad.core.Session(u, 3000, 5, hushMs = 60_000).also { it.keeper = keeper }
            s.running(); u.calls.clear()
            s.restore(3, "Mine", doc)
            s.sendIr(1, "A", irSamples(1)); s.sendIr(1, "B", irSamples(2)); s.deleteIr(1)
            return u.calls.filter { it.command in listOf(0x09, 0x0f, 0x15, 0x19, 0x47) }.map { it.command to it.params }
        }
        val plain = sent(null)
        val kept = sent(Kept(app, { false }) {})
        assertEquals(plain.toString(), kept.toString())
    }

    @Test fun `the oldest copies go past the bound, and young ones stay`() {
        freshCopies()
        val kept = Kept(app, { false }) {}
        val day = 86_400_000L
        for (n in 1..Kept.MOST + 2) kept.write(Kept.PRESET, n % 126, "P$n", "hxp", byteArrayOf(1, 2, 3, (n % 100).toByte()))
            .setLastModified(System.currentTimeMillis() - (if (n <= 5) 40 * day - n else day))
        kept.write(Kept.PRESET, 1, "Last", "hxp", byteArrayOf(9))
        val names = kept.list().map { it.name }.toSet()
        assertEquals(Kept.MOST, names.size)
        assertTrue("P1" !in names && "P3" !in names && "P6" in names && "Last" in names)
    }

    @Test fun `a copy that is there already counts as made now, and is told as one made`() {
        freshCopies()
        val kept = Kept(app, { false }) {}
        val old = System.currentTimeMillis() - 40 * 86_400_000L
        for (grouped in listOf(false, true)) {
            if (grouped) kept.beginGroup()
            val first = kept.write(Kept.PRESET, 1, "Again", "hxp", byteArrayOf(1, 2))
            first.setLastModified(old)
            val later = kept.write(Kept.PRESET, 2, "Other", "hxp", byteArrayOf(3))
            later.setLastModified(old + 1000)
            val mark = kept.mark()
            assertEquals(first, kept.write(Kept.PRESET, 1, "Again", "hxp", byteArrayOf(1, 2)))
            assertEquals(listOf(first), kept.since(mark))
            val order = kept.list().map { it.file }
            assertTrue("above what was kept after it first was", order.indexOf(first) < order.indexOf(later))
            val listed = kept.list().first { it.file == first }
            assertTrue("and young again", listed.time > System.currentTimeMillis() - 60_000)
            // one kept outside a restore is no member of it: the restore has its own
            assertEquals(grouped, listed.group != null)
        }
        assertEquals("the restore's and the one before it", 2, kept.list().count { it.name == "Again" })
    }

    @Test fun `deleting copies deletes those alone, and the demonstration has some to show`() {
        vm.connectDemo(); until("demo") { st.link == Link.Connected && st.blocks.isNotEmpty() && !st.busy }
        val all = copies()
        assertEquals(listOf("edits", "ir", "preset"), all.map { it.kind }.sorted())
        vm.deleteKept(all.take(1)); assertEquals(2, copies().size)
        vm.deleteKept(copies()); assertEquals(0, copies().size)
    }

    // ---- whatever drops the open preset's edits not saved keeps them first

    private fun editsKept() = copies().filter { it.kind == "edits" }
    /** An edit on preset 3; what is open then, as the copy must hold it. */
    private fun open3(): ByteArray { three(); edited(); done(); return unit.buffer.encode() }
    private fun assertKept(held: ByteArray) {
        assertEquals("one copy", 1, editsKept().size)
        assertEquals(3 to "Three", editsKept().single().let { it.at to it.name })
        assertArrayEquals(held, editsKept().single().file.readBytes())
    }

    @Test fun `edits dropped on leaving are kept`() {
        val held = open3()
        vm.changePreset(4); until("asked") { st.pendingPreset == 4 }; vm.answerPending(false); until("left") { st.preset == 4 }; done()
        assertKept(held)
    }

    @Test fun `discard changes keeps them`() {
        val held = open3()
        vm.selectPreset(3); until("discarded") { !st.modified }; done()
        assertKept(held)
    }

    @Test fun `a paste over the open position keeps them`() {
        val held = open3()
        vm.copyPreset(4); vm.pastePreset(3); until("pasted") { unit.saves.isNotEmpty() && !st.busy }; done()
        assertKept(held)
    }

    @Test fun `a paste elsewhere, which leaves the open preset, keeps them`() {
        val held = open3()
        vm.copyPreset(4); vm.pastePreset(9); until("pasted") { unit.saves.isNotEmpty() && !st.busy }; done()
        assertKept(held)
    }

    @Test fun `erasing a position keeps them`() {
        val held = open3()
        vm.erasePreset(4); until("erased") { st.notice.isNotEmpty() }; done()
        assertKept(held)
    }

    @Test fun `a preset file opened over them keeps them`() {
        val held = open3()
        val uri = Uri.parse("content://test/over.hxp"); from(uri, other.encode())
        vm.importPreset(uri); until("opened") { st.notice.isNotEmpty() }; done()
        assertKept(held)
    }

    @Test fun `a backup's preset opened over them keeps them`() {
        val held = open3()
        vm.restorePreset(other.encode()); until("opened") { st.notice.isNotEmpty() }; done()
        assertKept(held)
    }

    @Test fun `a whole restore keeps them`() {
        three()
        val zip = into(Uri.parse("content://test/all.zip")).let { out -> vm.backup(Uri.parse("content://test/all.zip")); until("backed up", 60000) { st.backupResult.isNotEmpty() }; out.toByteArray() }
        vm.clearBackupResult(); edited(); done(); val held = unit.buffer.encode()
        restoreWhole(zip); done()
        assertKept(held)
    }

    @Test fun `a move keeps them`() {
        val held = open3()
        vm.carryPreset(6); vm.movePreset(9, false); until("moved") { !st.reordering && st.carried < 0 }; done()
        assertKept(held)
    }

    @Test fun `an edit gone back is no edit, and nothing is kept of it`() {
        three()
        val cell = sample.blocks.first().cell
        vm.setOn(cell, !sample.blocks.first().on); vm.setOn(cell, sample.blocks.first().on); done()
        vm.selectPreset(3); done()
        assertEquals(emptyList<Any>(), editsKept())
    }

    @Test fun `a recalled snapshot alone leaves nothing to keep`() {
        three()
        vm.recallSnapshot(1); done(); vm.selectPreset(3); done()
        assertEquals(emptyList<Any>(), editsKept())
    }

    @Test fun `leaving with nothing edited reads nothing more, and leaving with an edit reads the buffer once more and keeps it`() {
        // no reading of its own comes meanwhile, however slow the machine: only the leaving reads
        vm.stepPauseMs = 60_000; three(); done()
        fun leave(): Int { unit.calls.clear(); vm.selectPreset(4); until("on 4") { st.preset == 4 && !st.busy }; return unit.calls.count { it.command == 0x16 || it.command == 0x04 } }
        val clean = leave()
        assertEquals(emptyList<Any>(), editsKept())
        vm.selectPreset(3); until("on 3") { st.preset == 3 && !st.busy }; edited(); done()
        val held = unit.buffer.encode()
        assertEquals(clean + 1, leave())
        assertKept(held)
    }

    @Test fun `edits are not saved and then kept too when the leaving saves them`() {
        three(); edited(); done()
        vm.changePreset(4); until("asked") { st.pendingPreset == 4 }; vm.answerPending(true); until("saved and left") { st.preset == 4 }; done()
        assertEquals(emptyList<Any>(), editsKept())
    }

    @Test fun `the unit given to a firmware keeps them before the first step`() {
        val held = open3()
        vm.lendForFirmware()
        assertKept(held)
    }
}
