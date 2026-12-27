package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.FromB
import br.app.hxpad.core.JackIn
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Routes
import br.app.hxpad.core.Side
import br.app.hxpad.core.ToB
import br.app.hxpad.core.routes
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The routing window's choices against the made-up unit, on each of the three kinds of firmware. */
@RunWith(SystemRunner::class)
class RoutingViewTest {
    private val vm = HxViewModel(testApp()).quick().also { it.stepPauseMs = 50 }
    private val st get() = vm.state.value
    private val unit: FakeUnit = Demo.unit(vm.catalog, vm.settingDefs)
    private val symbol = { id: Int -> vm.catalog[id]?.symbol }
    private val half = Mp.F32(0.5f)
    private fun id(symbol: String) = vm.catalog.id(symbol)!!

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20000; while (!done()) { assertTrue("$what (${st.message} ${st.notice} ${st.route?.routes})", System.currentTimeMillis() < end); Thread.sleep(10) } }

    /** the sample with a Y split at the start and the mixer's pans in the middle, both paths joining */
    private fun plain(): Preset = FakeUnit.sample().let { s -> listOf(7, 8).fold(s) { q, c -> q.withoutAssignments(c).withoutBlock(c) } }.let { p ->
        val mixer = p.routing(Preset.MERGE)!!
        p.withSplit(257, listOf(half, half, Mp.Bool(false)))
            .withRouting(Preset.MERGE, mixer.model, mixer.values.toMutableList().also { it[1] = half; it[3] = half })
            .withRoutingPosition(Preset.SPLIT, 1).withEndValues(9, listOf(half, p.endValues(9)[1])).withInputSource(1)
    }
    private fun open(p: Preset = plain()) {
        unit.store(1, "Routing", p)
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
        vm.selectPreset(1); until("the preset") { st.preset == 1 && st.blocks.size == p.blocks.size && !st.busy }
    }
    private val now get() = st.route!!.routes!!
    private fun writes() = unit.commands().count { it == 0x15 }
    private fun pick(r: Routes) { vm.setRoutes(r); until("$r") { st.route?.routes == r }; assertEquals(r, unit.buffer.routes(symbol)) }

    /** until what was just done is a step of its own (see [HxViewModel.stepPauseMs]) */
    private fun rest() { Thread.sleep(400) }

    /** the top bar's count is the unit's own after each route */
    private fun counted() = until("the unit's count ${unit.cost?.invoke(unit.buffer)} and ${st.dsp}") { st.dsp == unit.cost?.invoke(unit.buffer) }

    @Test fun `the chain ends each path by its own name while they stay apart`() {
        open()
        assertEquals(null, st.ownEnds)
        pick(now.goingTo(ToB.MAIN_RIGHT)); assertEquals("L" to "R", st.ownEnds); counted()
        pick(now.goingTo(ToB.MAIN_LEFT)); assertEquals("R" to "L", st.ownEnds)
        pick(now.goingTo(ToB.SEND_BOTH)); assertEquals("OUT" to "SEND", st.ownEnds); counted()
        pick(now.goingTo(ToB.MIXER)); assertEquals(null, st.ownEnds)
        // turned away from its side by the knob, the routing is the preset's own and the paths are drawn joining
        pick(now.goingTo(ToB.MAIN_RIGHT))
        vm.setEndValue(HxViewModel.MERGE, 1, Mp.F32(0.25f)); until("custom") { st.route?.routes == null && st.ownEnds == null }
    }

    @Test fun `a Return there is no DSP for is not offered, and nothing is written`() {
        unit.cost = { st.runs.dspLimit - 100 }      // one per cent left: less than any Return
        open()
        val asked = now.copy(fromB = FromB.RETURN_1); val bytes = unit.buffer.encode()
        assertEquals(br.app.hxpad.core.Blocked.NO_DSP, st.route!!.blocked[asked])
        vm.addReturn(FromB.RETURN_1); Thread.sleep(300)
        assertTrue(bytes.contentEquals(unit.buffer.encode()))
    }

    @Test fun `a Return the unit refuses leaves the preset as it was`() {
        open()
        val bytes = unit.buffer.encode()
        unit.refuse[6 to 0x28] = 2L to -306L
        vm.addReturn(FromB.RETURN_1); until("said") { st.message.isNotEmpty() && !st.busy }
        assertEquals(testApp().getString(R.string.why_no_dsp), st.message)
        assertTrue(bytes.contentEquals(unit.buffer.encode()))
    }

    private fun oneLine() = plain().let { p -> p.blocks.filter { it.row == 1 }.fold(p) { q, b -> q.withoutAssignments(b.cell).withoutBlock(b.cell) } }.withRowClosed()

    /** two lines asked for over an empty path B wait, unwritten, for its first block, and go with it as one step */
    private fun waits() {
        open(oneLine())
        val bytes = unit.buffer.encode(); val asked = writes()
        vm.setLines(Lines.TWO); vm.wishFrom(FromB.RIGHT_SIDE); Thread.sleep(200)
        assertEquals(FromB.RIGHT_SIDE, st.wish); assertEquals(asked, writes()); assertTrue(bytes.contentEquals(unit.buffer.encode()))
        vm.setModel(Preset.cell(1, 2), id("HD2_DistHorizonDriveMono"))
        until("two instruments") { st.wish == null && st.route?.routes?.fromB == FromB.RIGHT_SIDE && st.canUndo }
        assertEquals(st.route!!.routes, unit.buffer.routes(symbol)); counted()
        rest()
        vm.undo(); until("one step") { st.blocks.none { it.row == 1 } }
        assertEquals(unit.buffer.routing(Preset.SPLIT), Preset.decode(bytes).routing(Preset.SPLIT))
    }
    @Test fun `two lines wait for a block on Line 6's firmware`() = waits()
    @Test fun `two lines wait for a block on HXtra`() { unit.hxtra(); waits() }
    @Test fun `two lines wait for a block on HXtra with More Blocks`() { unit.hxtra(moreBlocks = true); waits() }

    @Test fun `over two lines made by hand on Line 6's firmware, two instruments leave the split at the start`() {
        // the split has no place yet (0), as that firmware says until a whole preset is written
        open(plain().withRoutingPosition(Preset.SPLIT, 0))
        pick(now.copy(fromB = FromB.RIGHT_SIDE)); assertEquals(1, unit.buffer.routingPosition(Preset.SPLIT))
    }

    @Test fun `the wish goes with the preset, and one line takes no block away`() {
        open(oneLine())
        vm.setLines(Lines.TWO); assertEquals(FromB.SAME, st.wish)
        vm.selectPreset(0); until("another") { st.preset == 0 && !st.busy && st.wish == null }
        val was = unit.buffer.encode(); val asked = writes()
        vm.setLines(Lines.ONE); Thread.sleep(200)
        assertEquals(asked, writes()); assertTrue(was.contentEquals(unit.buffer.encode()))
    }

    @Test fun `one long line is the same change of the rows as the output's`() {
        unit.hxtra(moreBlocks = true); unit.globals[157] = Mp.F32(0.5f); unit.globals[156] = Mp.Int(1); open(oneLine())
        until("offered") { Preset.SERIAL in st.rowChoices }
        vm.setLines(Lines.LONG); until("in series") { st.rows == Preset.SERIAL && unit.buffer.rows == Preset.SERIAL }
        vm.setLines(Lines.ONE); until("parallel") { st.rows == Preset.PARALLEL && unit.buffer.rows == Preset.PARALLEL }
        assertEquals(null, st.wish)
    }

    private fun choices() {
        open()
        val start = now
        assertEquals(Routes(JackIn.MAIN, Side.BOTH, FromB.SAME, ToB.MIXER), start)
        val asked = writes()
        vm.setRoutes(start); vm.readRoutes(); Thread.sleep(200)
        assertEquals("picking what is there writes nothing", asked, writes())
        pick(now.copy(fromA = JackIn.USB))
        pick(now.copy(toA = Side.LEFT))
        for (to in ToB.entries.filter { it != ToB.MIXER } + ToB.MIXER) pick(now.goingTo(to))
        pick(now.copy(fromB = FromB.RIGHT_SIDE))
        // one undo a choice, path B's own pan included
        pick(now.goingTo(ToB.SEND_BOTH))
        rest()
        val was = now
        pick(now.goingTo(ToB.SEND_LEFT))
        vm.undo(); until("undone") { st.route?.routes == was }
        vm.redo(); until("again") { st.route?.routes == was.goingTo(ToB.SEND_LEFT) }
    }
    @Test fun `on Line 6's firmware`() = choices()
    @Test fun `on HXtra`() { unit.hxtra(); choices() }
    @Test fun `on HXtra with More Blocks`() { unit.hxtra(moreBlocks = true); choices() }

    private fun ownReturn() {
        open()
        val was = unit.buffer.blocks
        vm.addReturn(FromB.RETURN_2); until("a Return on B") { st.route?.routes?.fromB == FromB.RETURN_2 && st.canUndo }
        rest()
        val block = unit.buffer.blocks.filter { it.row == 1 }.minByOrNull { it.cell }!!
        assertEquals(id("HD2_ReturnMono2") to Mp.F32(1f), block.model to block.values[1])
        assertEquals(was.size + 1, unit.buffer.blocks.size)
        counted()
        vm.undo(); until("one undo") { st.route?.routes?.fromB == FromB.SAME }
        assertEquals(was, unit.buffer.blocks)
    }
    @Test fun `a Return of B's own on Line 6's firmware`() = ownReturn()
    @Test fun `a Return of B's own on HXtra`() { unit.hxtra(); ownReturn() }
    @Test fun `a Return of B's own on HXtra with More Blocks`() { unit.hxtra(moreBlocks = true); ownReturn() }

    @Test fun `a Return makes path B where there was none`() {
        val p = plain().let { p -> p.blocks.filter { it.row == 1 }.fold(p) { q, b -> q.withoutAssignments(b.cell).withoutBlock(b.cell) } }.withRowClosed()
        open(p)
        assertEquals(null, now.toB)
        vm.addReturn(FromB.RETURN_BOTH); until("made") { st.route?.routes?.fromB == FromB.RETURN_BOTH }
        assertEquals(ToB.MIXER, now.toB)
    }

    @Test fun `a write the unit does not take leaves the preset as it was`() {
        open()
        val start = now; val bytes = unit.buffer.encode()
        unit.ignoreWrites = 1
        vm.setRoutes(start.goingTo(ToB.SEND_BOTH)); until("said") { st.message.isNotEmpty() && !st.busy }
        assertEquals(start, now); assertTrue(bytes.contentEquals(unit.buffer.encode()))
    }

    @Test fun `a Return whose Mix is not taken goes with it`() {
        open()
        val was = unit.buffer.blocks
        unit.takes = { p -> p.blocks.none { it.row == 1 && it.model == id("HD2_ReturnMono1") && it.values[1] == Mp.F32(1f) } }
        vm.addReturn(FromB.RETURN_1); until("said") { st.message.isNotEmpty() && !st.busy }
        until("the block gone") { unit.buffer.blocks == was }
    }

    @Test fun `a jack another block has is said, not a full DSP`() {
        open()
        vm.setModel(3, id("HD2_ReturnMono1")); until("a Return on A") { st.blocks.any { it.cell == 3 } }
        vm.setModel(17, id("HD2_ReturnStereo1_2")); until("said") { st.message.isNotEmpty() }
        assertEquals(testApp().getString(R.string.why_jack_used), st.message)
        assertTrue(unit.buffer.blocks.none { it.cell == 17 })
    }

    @Test fun `a Return added while two instruments were asked for keeps its routing`() {
        open(oneLine())
        vm.setLines(Lines.TWO); vm.wishFrom(FromB.RIGHT_SIDE)
        vm.addReturn(FromB.RETURN_1); until("a Return on B") { st.blocks.any { it.row == 1 } && !st.busy }
        Thread.sleep(200)
        assertEquals(st.message, FromB.RETURN_1, unit.buffer.routes(symbol)?.fromB)
        assertEquals(null, st.wish)
    }

    /** an A/B split on two lines, then path B emptied and two instruments asked for */
    private fun waitingOverAnother(): Preset {
        // path B has one block only: taken off, it is one step to undo, however slow the machine
        val own = plain().withSplit(256, listOf(half, Mp.Bool(false))).let { p -> p.blocks.filter { it.row == 1 }.drop(1).fold(p) { q, b -> q.withoutAssignments(b.cell).withoutBlock(b.cell) } }
        assertEquals(1, own.blocks.count { it.row == 1 })
        open(own)
        for (b in own.blocks.filter { it.row == 1 }) { vm.remove(b.cell); until("removed") { st.blocks.none { it.cell == b.cell } && !st.busy } }
        rest()
        vm.setLines(Lines.TWO); vm.wishFrom(FromB.RIGHT_SIDE)
        return own
    }
    private fun untouched(own: Preset) {
        until("path B back") { st.blocks.size == own.blocks.size && !st.busy }
        Thread.sleep(300)
        assertEquals(own.routing(Preset.SPLIT), unit.buffer.routing(Preset.SPLIT))
        assertEquals(null, st.wish)
    }

    @Test fun `two lines asked for are not written over what an undo brings back`() { val own = waitingOverAnother(); vm.undo(); untouched(own) }
    @Test fun `two lines asked for are not written over the preset loaded again`() { val own = waitingOverAnother(); vm.selectPreset(1); untouched(own) }
    @Test fun `two lines asked for are not written over a preset that came in its place`() { val own = waitingOverAnother(); vm.restorePreset(own.encode()); untouched(own) }

    @Test fun `two picks one right after the other are two steps`() {
        open()
        vm.stepPauseMs = 5000
        val start = now; val first = start.goingTo(ToB.MAIN_RIGHT)
        vm.setRoutes(first); until("first") { st.route?.routes == first && !st.busy }
        val second = first.copy(fromA = JackIn.USB)
        vm.setRoutes(second); until("second") { st.route?.routes == second && !st.busy }
        vm.undo(); until("only the second is undone") { st.route?.routes == first }
    }

    @Test fun `a firmware HXpad does not know is not written`() {
        val p = plain()
        val other = Preset(p.magic, p.sections.with(7, p.sections[7]!!.map!!.with(35, Mp.Int(0x03820000))))
        unit.buffer = other
        unit.store(0, "Other", other)
        open(other)
        val bytes = unit.buffer.encode(); val asked = writes()
        vm.setRoutes(now.goingTo(ToB.SEND_BOTH)); Thread.sleep(400)
        assertEquals(asked, writes()); assertTrue(bytes.contentEquals(unit.buffer.encode()))
    }

    /** More Blocks without the rule for the second row takes no whole preset over stacked blocks: values go one by one, the Send does not */
    @Test fun `over stacked blocks an older More Blocks takes the sides and refuses the Send, and says so`() {
        unit.hxtra(moreBlocks = true); unit.guardsColumns = true
        open()
        vm.setModel(Preset.cell(1, 0), id("HD2_DistHorizonDriveMono")); until("a block under another") { unit.buffer.keepsOthersOut && st.route?.routes != null && !st.busy }
        pick(now.goingTo(ToB.MAIN_RIGHT))
        pick(now.copy(fromB = FromB.RIGHT_SIDE))
        val bytes = unit.buffer.encode()
        vm.setRoutes(now.goingTo(ToB.SEND_BOTH)); until("said") { st.message.isNotEmpty() && !st.busy }
        assertTrue(bytes.contentEquals(unit.buffer.encode()))
    }
}
