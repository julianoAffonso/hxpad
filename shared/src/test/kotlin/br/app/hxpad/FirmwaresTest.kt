package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.Each
import br.app.hxpad.platform.EachRunner
import br.app.hxpad.platform.reads
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a player does every day, each thing on every firmware the app is used with: Line 6's own, HXtra, and HXtra with More
 * Snapshots (six or nine), with a snapshot of each bank playing. What is expected is what the simulated unit then holds, or a
 * value the test itself gave: never a number of the app's.
 */
@RunWith(EachRunner::class)
class FirmwaresTest(private val on: On) {
    /** [snapshots]: how many the firmware has. [plays]: the one that plays when the test begins, by its number less one. [limit]: the most DSP it lets a preset count, 9500 on a build with real_costs. */
    enum class On(private val title: String, val snapshots: Int, val plays: Int, val limit: Int, val kind: Firmware.Kind) {
        LINE_6("Line 6's firmware", 3, 1, 9000, Firmware.Kind.STOCK),
        HXTRA("HXtra", 3, 1, 9000, Firmware.Kind.HXTRA_UNTOLD),
        SIX("HXtra with six snapshots, 5 playing", 6, 4, 9500, Firmware.Kind.HXTRA),
        NINE_IN_2("HXtra with nine snapshots, 2 playing", 9, 1, 9500, Firmware.Kind.HXTRA),
        NINE_IN_8("HXtra with nine snapshots, 8 playing", 9, 7, 9500, Firmware.Kind.HXTRA);
        override fun toString() = title
    }

    companion object {
        @JvmStatic @Each(name = "{0}") fun firmwares() = On.entries.map { arrayOf<Any>(it) }
    }

    private val app: Application = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).also { it.newSession = { link -> Session(link, 3000, 5) }; it.stepPauseMs = 50 }
    private val st get() = vm.state.value

    /** the repository's sample without its last block: seven, so that Line 6's firmware has room for one more, and a column with nothing in it */
    private val sample = FakeUnit.snapshotSample().let { p -> p.blocks.last().cell.let { p.withoutAssignments(it).withoutBlock(it) } }
    private val other = sample.withoutBlock(sample.blocks.last().cell)
    /** a block whose first value the snapshots move, and one whose first value nothing moves and no footswitch turns on and off */
    private val moved = sample.controllers.first { it.source == 9 && it.part == 0 }.cell
    private val plain = sample.blocks.first { b -> b.values.firstOrNull() is Mp.F32 && sample.controllers.none { it.cell == b.cell } && sample.bypassSwitch(b.cell) < 0 }.cell
    private val free = Preset.ROW_A.first { c -> sample.blocks.none { it.cell % 10 == c } }
    /** models of Line 6's own, which every firmware has, that start with a value to turn, and none the sample uses */
    private val news = vm.catalog.browser.filter { it.first in setOf("distortion", "delay") }.flatMap { it.second }
        .filter { (id, m) -> m.knobs.firstOrNull()?.type == "float" && sample.blocks.none { it.model == id } }.map { it.first }

    init {
        fun values(m: Catalog.Model) = m.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) unit.models[id] = values(m)
        when (on) {
            On.LINE_6 -> {
                unit.dropsRows = true
                // its loader empties the preset over a block with more values than its model has
                val most = unit.models.mapValues { it.value.size }
                unit.takes = { p -> p.blocks.none { b -> b.secondModel < 0 && sample.blocks.none { it.model == b.model } && b.values.size > (most[b.model] ?: 99) } }
            }
            On.HXTRA -> { unit.hxtra(moreBlocks = true); for ((_, shelf) in Catalog.load(app, Catalog.CUSTOM).browser) for ((id, m) in shelf) unit.models[id] = values(m) }
            else -> {
                unit.hxtra(moreBlocks = true); unit.moreSnapshots = true; unit.nineSnapshots = on.snapshots == 9; unit.bankColours = true
                val has = listOf(Firmware.MORE_BLOCKS, Firmware.MORE_SNAPSHOTS, Firmware.REAL_COSTS)
                unit.buildInfo = Mp.map(0L to Mp.Int(1), 1L to Mp.Arr(has.map { Mp.Str(it + "\u0000") }), 2L to Mp.Int(0), 3L to Mp.map())
            }
        }
        unit.dspLimit = on.limit
        unit.globals[157] = Mp.F32(0.5f); unit.globals[156] = Mp.Int(1)      // the VOLUME knob, which every unit has: the app reads More Blocks with it
        for (b in sample.blocks) { unit.models[b.model] = b.values; if (b.secondModel >= 0) unit.models[b.secondModel] = b.second }
        unit.store(7, "Mine", mine()); unit.store(8, "Other", other)
    }

    /** the sample as a player with that firmware has it: each snapshot after the third with a name, a value and an on and off of its own */
    private fun mine(): Preset {
        val on6 = own.mapValues { !sample.blocks.first { b -> b.cell == it.key.second }.on }
        return when (on.snapshots) { 9 -> unit.nine(sample, on6, ownValues, NAMES); 6 -> unit.six(sample, on6, ownValues, NAMES.take(3)); else -> sample }
    }
    private val NAMES get() = listOf("Verse", "Chorus", "Solo", "Bridge", "Lead", "Outro")
    private val own get() = (0 until on.snapshots - 3).associate { (it to plain) to true }
    private val ownValues get() = (0 until on.snapshots - 3).associate { Triple(it, moved, 0) to Mp.F32((it + 1) / 10f) as Mp }

    @After fun end() {
        vm.lend()               // ends the session and waits for its thread
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(5) }
    }

    /** Everything asked of the view model so far is done: a last job is put behind it and waited for. */
    private fun done() {
        val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex
        vm.renamePresetAt(at, mark)
        until("the jobs before $mark") { unit.names[at] == mark && st.names.getOrNull(at) == mark }
    }

    private fun connect() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected } }
    /** Preset 7 loaded, with the snapshot of [on] playing. */
    private fun playing() { connect(); vm.selectPreset(7); until("preset 7") { st.preset == 7 && st.target < 0 }; vm.recallSnapshot(on.plays); done(); same("the preset as it begins") }

    /** The snapshot that plays on the unit, 0..8, and the blocks as it plays them: a snapshot after the third has its own beside the document. */
    private val playsNow get() = unit.liveBank * 3 + unit.snapshot
    private fun heard() = unit.buffer.blocks.map { b -> if (playsNow < 3) b else b.copy(on = unit.secondOn[playsNow - 3 to b.cell] ?: b.on,
        values = b.values.mapIndexed { i, v -> unit.secondValues[Triple(playsNow - 3, b.cell, i)] ?: v }) }
    private fun heard(cell: Int) = heard().first { it.cell == cell }
    private fun shown(cell: Int) = st.blocks.first { it.cell == cell }

    /** The screen has what the unit plays, and nothing was refused. */
    private fun same(what: String, snapshot: Int = on.plays) {
        assertEquals("$what: nothing is said", "", st.message + st.notice)
        assertEquals("$what: the snapshot of the unit", snapshot, playsNow); assertEquals("$what: the snapshot shown", snapshot, st.snapshot)
        assertEquals("$what: the blocks", heard(), st.blocks)
        assertEquals("$what: the footswitches", unit.buffer.switches, st.switches); assertEquals("$what: the controllers", unit.buffer.controllers, st.controllers)
    }
    /** What the snapshots after the third have of their own is as the preset came. */
    private fun othersKept(what: String, but: Int = -1) {
        assertEquals("$what: values", ownValues.filterKeys { it.first != but - 3 }, unit.secondValues.filterKeys { it.first != but - 3 && it.second == moved })
        assertEquals("$what: on and off", own.keys.filter { it.first != but - 3 }.toSet(), unit.secondOn.filter { it.key.first != but - 3 && it.key.second == plain && it.value != sample.blocks.first { b -> b.cell == plain }.on }.keys)
        assertEquals("$what: names", if (on.snapshots == 3) emptyList() else NAMES.take(on.snapshots - 3), unit.secondNames.filter { it.isNotEmpty() })
    }
    /** What is done becomes a step of its own. */
    private fun step(what: String) = until("$what is a step") { st.canUndo }

    @Test fun `the preset the unit has is on the screen, with what the firmware has`() {
        playing(); vm.lend(); unit.again(); vm.takeBack(); vm.connectTo { unit }; until("connected again") { st.link == Link.Connected }; done()
        same("connected")
        assertEquals(on.kind, st.runs.kind)
        assertEquals(7 to "Mine", st.preset to st.name); assertEquals("Other", st.names[8]); assertEquals(126, st.names.size)
        assertTrue("a snapshot was recalled, and the unit counts that as an edit", st.modified)
        until("the unit said how many blocks it takes") { on == On.LINE_6 || st.maxBlocks > 8 }
        assertEquals("Line 6's takes eight blocks, More Blocks sixteen", if (on == On.LINE_6) 8 else 16, st.maxBlocks)
        assertEquals(sample.snapshots.map { it.name } + NAMES.take(on.snapshots - 3), (0 until 9).mapNotNull { st.snapshotName(it) })
        assertEquals(unit.dsp, st.dsp)
    }

    /** The unit read between the moment the screen shows a value and the moment it is sent: the old one must not come back. */
    @Test fun `a value turned while the unit is being read stays on the screen`() {
        playing(); vm.sendPauseMs = 5
        val end = System.currentTimeMillis() + 1500
        while (System.currentTimeMillis() < end) for (cell in listOf(moved, plain)) {
            vm.setValue(cell, 0, Mp.F32(0.77f)); done(); same("$cell turned")
            vm.undo(); done(); same("$cell undone")
        }
    }

    @Test fun `a value and an on and off are changed, undone and done again`() {
        playing()
        for (cell in listOf(moved, plain)) {
            val was = heard(cell).values[0]
            vm.setValue(cell, 0, Mp.F32(0.77f)); done()
            assertEquals(Mp.F32(0.77f), heard(cell).values[0]); same("$cell turned"); othersKept("$cell turned", but = on.plays)
            assertTrue(st.modified)
            vm.undo(); done()
            assertEquals(was, heard(cell).values[0]); same("$cell undone"); othersKept("$cell undone")
            vm.redo(); done()
            assertEquals(Mp.F32(0.77f), heard(cell).values[0]); same("$cell again")
            vm.undo(); done()
        }
        val lit = heard(plain).on
        vm.setOn(plain, !lit); done()
        assertEquals(!lit, heard(plain).on); same("switched")
        vm.undo(); done()
        assertEquals(lit, heard(plain).on); same("switched back"); othersKept("switched back")
        assertTrue("nothing is saved", unit.saves.isEmpty())
    }

    /**
     * Whichever snapshot the preset opens in, with all that has made the app ask for nothing (hxpad issue 7): knobs the firmware
     * adds, a value a snapshot moves, one a pedal moves, and one on a footswitch that the snapshots have no place for.
     */
    @Test fun `leaving after snapshots alone asks nothing whichever one it opened in, and after an edit asks`() {
        val turn = sample.blocks.first { b -> b.cell != plain && b.cell != moved && b.values.firstOrNull() is Mp.F32 && sample.controllers.none { it.cell == b.cell } }.cell
        fun value(cell: Int) = sample.blocks.first { it.cell == cell }.values[0]
        val made = mine().withController(turn, 0, 5, Mp.F32(0f), Mp.F32(1f), value(turn), "").let { p ->
            val at = p.controllers.first { it.cell == turn && !it.bypass }.index; val s10 = p.sections[10]!!.map!!; val snaps = s10[10] as Mp.Arr
            Preset(p.magic, p.sections.with(10, s10.with(10, snaps.copy(items = snaps.items.map { r -> val t = r.map!![2] as Mp.Arr
                r.map!!.with(2, t.copy(items = t.items.mapIndexed { i, e -> if (i == at) Mp.Arr(listOf(Mp.Bool(false), Mp.Int(64), Mp.Nil)) else e })) })))) }
        unit.store(7, "Mine", made); connect()
        val adds = on != On.LINE_6
        for (opens in 0 until on.snapshots) {
            unit.tails = emptyMap(); unit.endsTail = emptyList()
            vm.selectPreset(8); done(); vm.selectPreset(7); done(); vm.recallSnapshot(opens); done(); vm.save(7, "Mine"); done()
            if (opens < 3) unit.store(7, "Mine", with(unit) { Preset.decode(stored[7]!!).withSnapshotNow(opens) })
            if (adds) { unit.tails = mapOf(sample.blocks.first { it.cell == plain }.model to listOf(Mp.F32(19.9f))); unit.endsTail = listOf(Mp.F32(0f), Mp.F32(-120f)) }
            fun open() { vm.selectPreset(8); done(); vm.selectPreset(7); done(); assertEquals("opens in ${opens + 1}", opens, st.snapshot) }
            fun left(what: String) { vm.changePreset(8); until("$what, opened in ${opens + 1}: left") { st.preset == 8 && st.pendingPreset < 0 } }
            open(); left("untouched")
            for (to in 0 until on.snapshots) { open(); vm.recallSnapshot(to); done(); left("to ${to + 1}") }
            open(); for (to in (0 until on.snapshots) + opens) { vm.recallSnapshot(to); done() }; left("all of them")
            val knobs = listOf(plain to 0, turn to 0, moved to 0) + if (adds) listOf(plain to sample.blocks.first { it.cell == plain }.values.size) else emptyList()
            for ((cell, at) in knobs) {
                open(); unit.turned(cell, at, Mp.F32(0.123f)); Thread.sleep(60); done(); vm.recallSnapshot((opens + 1) % on.snapshots); done()
                vm.changePreset(8); until("value $at of $cell, opened in ${opens + 1}: asked") { st.pendingPreset == 8 }; vm.answerPending(false); done()
            }
        }
    }

    /** What an AI assistant reads and edits, on every firmware: nothing fails, nothing is stored, and the undo gives all back. */
    @Test fun `an assistant reads all there is, edits every snapshot and takes it back`() {
        playing()
        lateinit var assistant: Assistant
        assistant = Assistant(app.kept("firmwares-assistant"), { by, id -> AssistantTools(vm, { assistant }, by, 5000, who = id) }, listOf(0))
        try {
            assistant.set(true)
            val tools = AssistantTools(vm, { assistant }, "Claude", 5000)
            fun call(name: String, vararg a: Pair<String, Any>) = tools.through(name, org.json.JSONObject().also { o -> a.forEach { (k, v) -> o.put(k, v) } })
            for (t in tools.book) if (t.kind == Tool.Kind.READ && t.takes.schema().getJSONArray("required").length() == 0) call(t.name)
            for (name in listOf("status", "list_presets", "find_empty_slots", "list_irs", "get_preset")) call(name)
            call("search_models", "category" to "delay"); call("read_preset", "number" to 8)
            assertEquals(if (on == On.LINE_6) 8 else 16, call("status").getJSONObject("limits").getInt("max_blocks"))
            val place = AssistantStore.place(plain)
            for (n in (0 until on.snapshots) + on.plays) {
                call("choose_snapshot", "preset" to 7, "snapshot" to n + 1); done(); same("snapshot ${n + 1}", n)
                val was = heard(); val lit = heard(plain).on
                call("set_block_on", "preset" to 7, "block" to place, "on" to !lit); done(); assertEquals(!lit, heard(plain).on); same("switched in ${n + 1}", n)
                call("undo", "preset" to 7); done(); assertEquals("back in ${n + 1}", was, heard()); same("back in ${n + 1}", n)
            }
            othersKept("after the assistant"); assertTrue("nothing is saved", unit.saves.isEmpty())
        } finally { assistant.close() }
    }

    @Test fun `a block becomes another model, and undo brings the old one back with its values`() {
        playing()
        for (cell in listOf(plain, moved)) {
            val was = heard(cell); val assigned = unit.buffer.controllers.filter { it.cell == cell }.size
            vm.setModel(cell, news[0]); done()
            assertEquals(news[0], unit.buffer.blocks.first { it.cell == cell }.model); assertEquals(unit.models[news[0]]!!.size, shown(cell).values.size)
            same("another model in $cell")
            vm.undo(); done()
            assertEquals("back in $cell", was, heard(cell)); assertEquals(assigned, unit.buffer.controllers.filter { it.cell == cell }.size); same("back in $cell"); othersKept("back in $cell")
        }
    }

    @Test fun `a block is added, turned and taken out, and undo goes all the way back`() {
        playing()
        val before = heard()
        vm.setModel(free, news[1]); done()
        assertEquals(news[1], unit.buffer.blocks.first { it.cell == free }.model); same("added"); othersKept("added")
        assertEquals("it starts as the unit makes it", unit.models[news[1]], heard(free).values)
        step("the block")
        vm.setValue(free, 0, Mp.F32(0.66f)); done()
        assertEquals(Mp.F32(0.66f), heard(free).values[0]); same("turned")
        vm.undo(); done()
        assertEquals(unit.models[news[1]], heard(free).values); same("turned back")
        vm.undo(); done()
        assertEquals(before, heard()); same("not added"); othersKept("not added")
        vm.remove(moved); done()
        assertTrue(unit.buffer.blocks.none { it.cell == moved }); same("taken out")
        vm.undo(); done()
        assertEquals(before, heard()); same("back"); othersKept("back")
    }

    @Test fun `a footswitch, a pedal, a MIDI CC and the snapshots are given to a block and taken away`() {
        playing()
        fun of() = unit.buffer.controllers.filter { it.cell == plain }
        val was = heard()
        vm.setBypassSwitch(plain, 2); done()
        assertEquals(2, unit.buffer.bypassSwitch(plain)); same("a footswitch"); othersKept("a footswitch")
        vm.setBypassSwitch(plain, -1); done()
        assertEquals(-1, unit.buffer.bypassSwitch(plain)); same("no footswitch")
        vm.setController(plain, 0, 1, Mp.F32(0.1f), Mp.F32(0.8f)); done()
        assertEquals(listOf(1, 0, Mp.F32(0.1f), Mp.F32(0.8f)), of().single().let { listOf(it.source, it.param, it.min, it.max) }); same("a pedal"); othersKept("a pedal")
        vm.setMidiController(plain, 0, 11); done()
        assertEquals(Preset.MIDI_CC to 11, of().single().let { it.source to it.number }); same("a MIDI CC"); othersKept("a MIDI CC")
        vm.setController(plain, 0, 9, Mp.F32(0f), Mp.F32(1f)); done()
        assertEquals(9, of().single().source); same("the snapshots"); othersKept("the snapshots")
        assertEquals("nothing sounds different for it", was, heard())
        vm.setValue(plain, 0, Mp.F32(0.44f)); done()
        assertEquals(Mp.F32(0.44f), heard(plain).values[0]); same("this snapshot's own")
        vm.setController(plain, 0, 0, Mp.F32(0f), Mp.F32(1f)); done()
        assertTrue(of().isEmpty()); same("nothing"); othersKept("nothing")
    }

    @Test fun `each snapshot keeps its own, and the screen follows the one that plays`() {
        playing()
        val lit = (0 until on.snapshots).associateWith { it % 2 == 0 }
        for ((n, l) in lit) {
            vm.recallSnapshot(n); done(); same("snapshot ${n + 1}", snapshot = n)
            vm.setOn(plain, l); if (n >= 3) vm.setValue(moved, 0, Mp.F32(n / 10f)); done(); same("snapshot ${n + 1} changed", snapshot = n)
        }
        for ((n, l) in lit.entries.reversed()) {
            vm.recallSnapshot(n); done(); same("snapshot ${n + 1} again", snapshot = n)
            assertEquals("snapshot ${n + 1}", l, shown(plain).on); if (n >= 3) assertEquals(Mp.F32(n / 10f), shown(moved).values[0])
        }
        // chosen on the unit, by a foot
        for (n in 1 until on.snapshots) { unit.chosen(n); until("snapshot ${n + 1} on the screen") { st.snapshot == n && st.blocks == heard() }; assertEquals(lit[n], shown(plain).on) }
    }

    @Test fun `what is saved is what is there when the preset is loaded again`() {
        playing()
        vm.setValue(plain, 0, Mp.F32(0.55f)); vm.setValue(moved, 0, Mp.F32(0.65f)); vm.setModel(free, news[0]); done()
        vm.setBypassSwitch(free, 2); done()
        val edited = heard()
        vm.save(30, "Kept"); done()
        same("saved"); assertEquals(30 to "Kept", st.preset to st.names[30]); assertFalse(st.modified)
        assertEquals(listOf(30), unit.saves.map { it.first })
        assertArrayEquals("the preset it came from is as it was", mine().encode(), unit.stored[7])
        vm.selectPreset(8); done(); assertEquals(other.blocks, st.blocks)
        vm.selectPreset(30); done()
        same("loaded again", snapshot = playsNow); assertEquals(edited, st.blocks); othersKept("loaded again", but = on.plays)
        assertEquals(2, unit.buffer.bypassSwitch(free))
    }

    /** Preset [slot] is the one preset 7 was, on the unit: loaded there it has every block, assignment and snapshot. */
    private fun isMine(slot: Int) {
        vm.selectPreset(slot); done()
        assertEquals("Mine", st.names[slot]); assertEquals(sample.blocks, unit.buffer.blocks); assertEquals(sample.switches, unit.buffer.switches)
        assertEquals(sample.controllers.toSet(), unit.buffer.controllers.toSet()); same("position $slot", snapshot = playsNow); othersKept("position $slot")
    }

    @Test fun `a preset changes places with another, and is copied, with all it has`() {
        playing()
        vm.carryPreset(7); vm.movePreset(8, swap = true)
        until("moved") { !st.reordering && st.carried < 0 && st.backup == null }; done()
        assertEquals(0, st.unfinishedMove); assertEquals("", st.message + st.notice)
        assertEquals(setOf(7, 8), unit.saves.map { it.first }.toSet()); assertEquals("Other", st.names[7])
        assertEquals(other.blocks, Preset.decode(unit.stored[7]!!).blocks)
        isMine(8)
        unit.saves.clear()
        vm.copyPreset(8); vm.pastePreset(50); done()
        assertEquals(listOf(50), unit.saves.map { it.first }); assertEquals(50, st.preset)
        isMine(50); isMine(8)
    }

    @Test fun `the DSP shown is the unit's, and a block over the firmware's own limit is refused and changes nothing`() {
        playing()
        val model = news[0]
        fun counts(each: Int) { unit.cost = { p -> on.limit - 300 + p.blocks.count { it.model == model } * each } }
        counts(301)
        val before = unit.buffer.encode()
        for (cell in listOf(free, plain)) {
            vm.setModel(cell, model); done()
            assertEquals(app.getString(R.string.why_no_dsp), st.message); assertArrayEquals(before, unit.buffer.encode())
            assertEquals(heard(), st.blocks); assertEquals(on.plays, st.snapshot); assertEquals(on.limit - 300, st.dsp)
            vm.clearMessage()
        }
        counts(300)
        vm.setModel(free, model); done()
        same("just within it"); assertEquals(on.limit, st.dsp)
        assertEquals("the count is not shown as too much", on.limit, st.runs.dspLimit)
        othersKept("just within it")
    }

    @Test fun `with the cable out and in again the preset is as it was left`() {
        playing()
        vm.setValue(moved, 0, Mp.F32(0.35f)); vm.remove(plain); done()
        val left = heard()
        unit.pulled = true
        until("the session is over") { st.link == Link.NoUnit }
        assertEquals("", st.error + st.message); assertTrue(st.blocks.isEmpty())
        until("and the link let go") { unit.closed }
        unit.pulled = false; unit.again()
        connect(); done()
        same("back"); assertEquals(left, st.blocks); assertTrue("not saved yet", st.modified); assertTrue(unit.saves.isEmpty())
        vm.setValue(moved, 0, Mp.F32(0.36f)); done()
        assertEquals(Mp.F32(0.36f), heard(moved).values[0]); same("and goes on")
        assertNotEquals(left, heard())
    }
}
