package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {
    /** the stock catalog's numbers of the blocks a test names */
    private val names = mapOf(232 to "HD2_ReturnMono1", 233 to "HD2_ReturnMono2", 236 to "HD2_ReturnStereo1_2", 141 to "HD2_FXLoopMono1")
    private val symbol: SymbolOf = { names[it] }
    private val half = Mp.F32(0.5f)

    /** The sample with a Y split at the start and the mixer's pans in the middle: both paths join, on every output. */
    private fun plain(p: Preset = FakeUnit.sample()): Preset {
        val mixer = p.routing(Preset.MERGE)!!
        return p.withSplit(257, listOf(half, half, Mp.Bool(false)))
            .withRouting(Preset.MERGE, mixer.model, mixer.values.toMutableList().also { it[1] = half; it[3] = half })
            .withRoutingPosition(Preset.SPLIT, 1).withEndValues(9, listOf(half, p.endValues(9)[1])).withInputSource(1)
    }
    private fun same(a: Preset, b: Preset) = assertArrayEquals(a.encode(), b.encode())

    @Test fun `the sample's own routing is custom and is left as it is`() {
        val p = FakeUnit.sample()
        assertNull(p.routes(symbol)); assertEquals(Custom.SPLIT, p.custom(symbol))
        assertThrows(ProtocolException::class.java) { p.withRoutes(Routes(JackIn.MAIN, Side.BOTH, FromB.SAME, ToB.MIXER), symbol) }
    }

    @Test fun `opening and picking what is there changes no byte`() {
        for (p in listOf(FakeUnit.sample(), FakeUnit.snapshotSample(), FakeUnit.empty(), plain())) {
            val bytes = p.encode()
            val read = Preset.decode(bytes)
            read.routes(symbol)?.let { r -> assertSame(read, read.withRoutes(r, symbol)) }
            read.custom(symbol)
            assertArrayEquals(bytes, read.encode())
        }
    }

    @Test fun `every choice offered reads back as asked, from every routing it leads to`() {
        val seen = HashMap<Routes, Preset>()
        val queue = ArrayDeque(listOf(plain()))
        seen[queue.first().routes(symbol)!!] = queue.first()
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            val now = p.routes(symbol)!!
            val choices = JackIn.entries.map { now.copy(fromA = it) } + Side.entries.map { now.copy(toA = it) } +
                listOf(FromB.SAME, FromB.RIGHT_SIDE).map { now.copy(fromB = it) } + ToB.entries.map { now.goingTo(it) }
            for (c in choices) {
                if (p.blocked(c, symbol) != null) { assertThrows("$now to $c", ProtocolException::class.java) { p.withRoutes(c, symbol) }; continue }
                val q = p.withRoutes(c, symbol)
                assertEquals("$now to $c", c, q.routes(symbol))
                assertEquals(c, Preset.decode(q.encode()).routes(symbol))
                assertEquals("its blocks stay", p.blocks, q.blocks)
                if (c !in seen) { seen[c] = q; queue.add(q) }
            }
        }
        // three inputs, two things B can listen to, and: joined (3 sides of A), apart (2), by the Send (3 by 3)
        assertEquals(3 * 2 * (3 + 2 + 9), seen.size)
    }

    @Test fun `only the fields of the choice are written`() {
        val p = plain(); val now = p.routes(symbol)!!
        val from = p.withRoutes(now.copy(fromA = JackIn.USB), symbol)
        same(p, from.withInputSource(1))
        val two = p.withRoutes(now.copy(fromB = FromB.RIGHT_SIDE), symbol)
        same(p, two.withSplit(257, listOf(half, half, Mp.Bool(false))))
        val out = p.withRoutes(now.copy(toA = Side.LEFT), symbol)
        same(p, out.withEndValues(9, p.endValues(9)))
    }

    @Test fun `a split with no place yet is put at the start for two instruments, and only for them`() {
        val p = plain().withRoutingPosition(Preset.SPLIT, 0); val now = p.routes(symbol)!!
        assertEquals(1, p.withRoutes(now.copy(fromB = FromB.RIGHT_SIDE), symbol).routingPosition(Preset.SPLIT))
        assertEquals(1, p.withTwoLines(true).routingPosition(Preset.SPLIT)); assertEquals(0, p.withTwoLines(false).routingPosition(Preset.SPLIT))
    }

    @Test fun `what is not said in these words is custom`() {
        val p = plain(); val mixer = p.routing(Preset.MERGE)!!
        assertEquals(Custom.ROWS, p.withRows(Preset.SERIAL).custom(symbol))
        assertEquals(Custom.INPUT, p.withInputSource(5).custom(symbol))
        assertEquals(Custom.PAN, p.withEndValues(9, listOf(Mp.F32(0.3f), p.endValues(9)[1])).custom(symbol))
        assertEquals(Custom.PAN, p.withRouting(19, mixer.model, mixer.values.toMutableList().also { it[1] = Mp.F32(0.2f) }).custom(symbol))
        assertEquals(Custom.SPLIT, p.withSplit(256, listOf(half, Mp.Bool(false))).custom(symbol))
        assertEquals(Custom.SPLIT, p.withSplit(257, listOf(Mp.F32(1f), Mp.F32(0f), Mp.Bool(false))).custom(symbol))
        assertEquals(Custom.ASSIGNED, p.withController(9, 0, 9, Mp.F32(0f), Mp.F32(1f), half, "Pan").custom(symbol))
        assertEquals(Custom.ASSIGNED, p.withController(19, 3, 1, Mp.F32(0f), Mp.F32(1f), half, "B Pan").custom(symbol))
    }

    @Test fun `a block of A in the way of a side of its own is said`() {
        val p = plain(); val now = p.routes(symbol)!!
        val first = p.blocks.filter { it.row == 0 }.minOf { it.cell }
        val late = p.withRoutingPosition(Preset.SPLIT, first + 1)
        assertEquals(Blocked.BEFORE_SPLIT, late.blocked(now.copy(fromB = FromB.RIGHT_SIDE), symbol))
        val early = p.withRoutingPosition(Preset.MERGE, p.blocks.filter { it.row == 1 }.maxOf { it.cell - 10 } + 1)
        assertTrue(early.blocks.any { it.row == 0 && it.cell >= early.routingPosition(Preset.MERGE) })
        assertEquals(Blocked.AFTER_MIXER, early.blocked(now.goingTo(ToB.MAIN_LEFT), symbol))
    }

    @Test fun `a split given an input of its own is taken by no unit`() {
        val unit = FakeUnit().also { it.buffer = plain() }
        val s0 = unit.buffer.sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val cell = g.items[Preset.SPLIT].map!!
        val body = cell[20]!!.map!!
        val own = cell.with(20, body.with(14, body[14]!!.map!!.with(5, Mp.Int(4))).with(18, Mp.Bool(false)))
        val sent = Preset(unit.buffer.magic, unit.buffer.sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[Preset.SPLIT] = own }))))
        assertThrows(NotTakenException::class.java) { Session(unit, timeoutMs = 3000, settleMs = 1).write(sent) }
        assertEquals(emptyList<Preset.Block>(), unit.buffer.blocks)
    }

    @Test fun `a jack two blocks use`() {
        assertEquals(setOf("R1", "R2"), jacks("HD2_ReturnStereo1_2"))
        assertEquals(setOf("S2", "R2"), jacks("HD2_FXLoopMono2"))
        assertEquals(emptySet<String>(), jacks("HD2_DistHorizonDriveMono"))
        val p = plain()
        val cell = p.blocks.first().cell
        assertTrue(!p.jackClash(cell, 232, symbol))
    }

    /** a unit's screen routine shows input 0 as it shows 1, Main L/R (stock 3.80): see [Preset.INPUTS] */
    @Test fun `input 0 is the Main input too`() {
        val p = plain().withInputSource(0)
        val now = p.routes(symbol)
        assertEquals(JackIn.MAIN, now?.fromA)
        assertSame(p, p.withRoutes(now!!, symbol))
    }
}
