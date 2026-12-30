package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** What a unit does with the split, the join and key 21 of a preset written whole (stock 3.80.0, wisemandenny/hxtra#534). */
class FakeUnitSecondRowTest {
    private fun flag(p: Preset, cell: Int) = (p.grid[cell].map!![20]!!.map!![18] as Mp.Bool).value
    /** [p] with the split's and the join's flags off, as a client leaves them that only puts a block on the second row. */
    private fun flagsOff(p: Preset): Preset {
        val s0 = p.sections[0]!!.map!!; val g = s0[22] as Mp.Arr
        val items = g.items.toMutableList()
        for (c in listOf(Preset.SPLIT, Preset.MERGE)) { val e = items[c].map!!; items[c] = e.with(20, e[20]!!.map!!.with(18, Mp.Bool(false))) }
        val bit = (s0[21]?.long ?: 0L) and 1L.inv()
        return Preset(p.magic, p.sections.with(0, s0.with(22, g.copy(items = items)).with(21, Mp.Int(bit))))
    }

    @Test fun theJoinOnWithNothingOnTheSecondRowIsRefused() {
        assertEquals(-304L, FakeUnit().written(FakeUnit.empty().withRoutingPosition(Preset.MERGE, 9)))
    }

    @Test fun aSecondRowWrittenWithTheFlagsOffComesBackWithThemOn() {
        val two = flagsOff(FakeUnit.sample())
        val unit = FakeUnit()
        assertEquals(false, flag(two, Preset.SPLIT)); assertEquals(false, flag(two, Preset.MERGE))
        assertEquals(null, unit.written(two))
        val first = two.blocks.filter { it.row == 1 }.minOf { it.column }
        assertEquals(true, flag(unit.buffer, Preset.SPLIT)); assertEquals(true, flag(unit.buffer, Preset.MERGE))
        assertEquals(first + 1, unit.buffer.routingPosition(Preset.SPLIT)); assertEquals(9, unit.buffer.routingPosition(Preset.MERGE))
        assertEquals(1L, unit.buffer.sections[0]!!.map!![21]!!.long!! and 1L)
    }
}
