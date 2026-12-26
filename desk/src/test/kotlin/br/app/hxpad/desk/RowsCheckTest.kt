package br.app.hxpad.desk

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `desk rowscheck`, first on the fake unit, with the firmware's rule and without it; nothing is saved. */
class RowsCheckTest {
    private val empty = FakeUnit.sample().let { p -> p.blocks.fold(p) { q, b -> q.withoutBlock(b.cell) } }
    private val unit = FakeUnit().apply {
        hxtra(moreBlocks = true)
        models[553] = listOf(Mp.F32(0.5f), Mp.F32(0.5f))
        store(125, "New Preset", empty)
        current = 125; buffer = empty; bufferName = "New Preset"
    }

    @Test fun theRowsRunEachWayAndNothingIsSaved() {
        assertEquals(0, RowsCheck.run(Session(unit, 3000, 20)))
        assertTrue(unit.saves.isEmpty() && Preset.decode(unit.stored[125]!!).blocks.isEmpty())
    }

    @Test fun nothingIsDoneInAPresetWithSomething() {
        unit.buffer = FakeUnit.sample()
        assertEquals(1, RowsCheck.run(Session(unit, 3000, 20)))
        assertTrue(unit.commands().none { it in setOf(0x14, 0x15) })
    }
}
