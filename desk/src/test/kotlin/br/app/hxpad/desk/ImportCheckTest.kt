package br.app.hxpad.desk

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import br.app.hxpad.core.secondBank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `desk importcheck`, first on the fake unit: it says so when snapshots 4 to 6 stay, and leaves the test slot as it was. */
class ImportCheckTest {
    private val empty = FakeUnit.sample().let { p -> p.blocks.fold(p) { q, b -> q.withoutBlock(b.cell) } }
    private val unit = FakeUnit().apply {
        hxtra(); moreSnapshots = true
        models[553] = listOf(Mp.F32(0.5f), Mp.F32(0.5f))
        store(125, "New Preset", empty); store(7, "Mine", FakeUnit.sample())
        current = 125; buffer = empty; bufferName = "New Preset"
    }
    private fun check() = ImportCheck.run(Session(unit, 3000, 20))

    @Test fun allIsAsItShouldBeAndTheSlotEndsAsItWas() {
        assertEquals(0, check())
        assertTrue(Preset.decode(unit.stored[125]!!).blocks.isEmpty())
        assertNull(Preset.decode(unit.stored[125]!!).secondBank)
        assertTrue("no other slot is saved to", unit.saves.all { "125" in it.toString() })
    }

    @Test fun aUnitThatKeepsThemIsFoundOut() {
        unit.clingsToSecondBank = true
        assertTrue(check() > 0)
    }

    @Test fun nothingIsDoneOnAnotherPresetOrInASlotWithSomething() {
        unit.current = 7
        assertEquals(1, check())
        unit.current = 125; unit.store(125, "Taken", FakeUnit.sample())
        assertEquals(1, check())
        assertTrue(unit.commands().none { it in setOf(0x14, 0x15, 0x1e) })
    }
}
