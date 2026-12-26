package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val start = FakeUnit.sample()
    private val cell = start.blocks.first { it.values.first() is Mp.F32 }.cell
    private fun Preset.value(v: Float) = blocks.first { it.cell == cell }.let { withValue(it.row, it.column, 0, Mp.F32(v)) }
    private fun Preset.first() = (blocks.first { it.cell == cell }.values[0] as Mp.F32).value
    private val history = History(limit = 3).also { it.on(7, 0, start) }

    private fun back(): History.Step = history.undo()!!.also { history.undone(it, it.preset) }
    private fun again(): History.Step = history.redo()!!.also { history.redone(it, it.preset) }

    @Test fun `each difference is a step, taken back and brought again in order`() {
        history.see(0, start.value(0.1f), onUnit = false)
        history.see(0, start.value(0.2f), onUnit = false)
        assertEquals(0.1f, back().preset.first())
        assertEquals(start.first(), back().preset.first())
        assertFalse(history.canUndo)
        assertEquals(0.1f, again().preset.first())
        assertEquals(0.2f, again().preset.first())
        assertFalse(history.canRedo)
    }

    @Test fun `the same document again is no step, and a new edit after undo ends what could be redone`() {
        history.see(0, start.value(0.1f), onUnit = false)
        history.see(0, start.value(0.1f), onUnit = false)
        back()
        assertFalse(history.canUndo)
        history.see(0, start.value(0.3f), onUnit = false)
        assertFalse(history.canRedo)
    }

    @Test fun `only the last steps are kept`() {
        for (i in 1..5) history.see(0, start.value(i / 10f), onUnit = false)
        var last = 0f
        var n = 0
        while (history.canUndo) { last = back().preset.first(); n++ }
        assertEquals(3, n)
        assertEquals(0.2f, last)
    }

    @Test fun `another preset starts over, the same one under another number does not`() {
        history.see(0, start.value(0.1f), onUnit = false)
        history.moved(9)
        history.on(9, 0, start)
        assertTrue(history.canUndo)
        history.on(10, 0, start)
        assertFalse(history.canUndo)
    }

    @Test fun `a change seen with nothing asked here is marked as the unit's`() {
        history.see(0, start.value(0.1f), onUnit = true)
        assertTrue(history.undo()!!.onUnit)
    }

    @Test fun `a snapshot recalled on the unit is no step, and neither is a value a pedal moves`() {
        history.see(1, start.withoutBlock(cell), onUnit = true)
        assertFalse(history.canUndo)
        val moved = start.withController(cell, 0, 1, Mp.F32(0f), Mp.F32(1f), Mp.F32(start.first()), "Value")
        history.see(1, moved, onUnit = false)
        history.clear(); history.on(7, 0, moved)
        history.see(0, moved.value(0.9f), onUnit = true)
        assertFalse("the pedal was pressed", history.canUndo)
        history.see(0, moved.value(0.4f), onUnit = false)
        assertTrue("the knob was turned here", history.canUndo)
    }

    @Test fun `a step knows the snapshot it was made in, and undone and redone it still does`() {
        history.see(0, start.value(0.1f), onUnit = false)
        history.rebase(4, start.value(0.2f))                    // snapshot 5 recalled: as it is heard
        history.see(4, start.value(0.3f), onUnit = false)
        val made = history.undo()!!
        assertEquals(4 to 0.2f, made.snapshot to made.preset.first())
        history.undone(made, made.preset)
        assertEquals(0, history.undo()!!.snapshot)
        assertEquals(4 to 0.3f, history.redo()!!.let { it.snapshot to it.preset.first() })
    }

    @Test fun `on either side of another preset's arrival a step says which snapshots 4 to 6 it had, and an edit does not`() {
        val bank = ByteArray(SecondBank.SIZE).also { "HX6B".toByteArray().copyInto(it); it[4] = 1 }
        history.see(0, start.value(0.1f), onUnit = false)
        history.secondBank(bank)
        history.see(0, start.withoutBlock(cell), onUnit = false)          // the other preset
        history.came(null)
        history.rebase(1, start.withoutBlock(cell))                      // a snapshot of it recalled: still what it was
        assertArrayEquals(bank, history.undo()!!.preset.secondBank)
        history.undone(history.undo()!!, start.value(0.1f))
        assertTrue(history.redo()!!.preset.let { it.saysSecondBank && it.secondBank == null })
        assertFalse("the edit before it is no such step", history.undo()!!.preset.saysSecondBank)
        history.see(0, start.value(0.5f), onUnit = false); history.see(0, start.value(0.6f), onUnit = false)
        assertFalse("nor one made since", history.undo()!!.preset.saysSecondBank)
    }

    @Test fun `an edit of the preset that came says nothing of its snapshots 4 to 9, which may have changed since`() {
        val bank = ByteArray(SecondBank.SIZE).also { "HX6B".toByteArray().copyInto(it); it[4] = 1 }
        history.secondBank(null); history.see(0, start.withoutBlock(cell), onUnit = false); history.came(bank)
        history.see(0, start.withInputSource(4), onUnit = false)
        assertFalse(back().preset.saysSecondBank)
        assertTrue(back().preset.saysSecondBank)
        assertArrayEquals("and forward again it is the one that came", bank, again().preset.secondBank)
        assertFalse(again().preset.saysSecondBank)
    }

    @Test fun `a snapshot of another bank is never compared with the one before it, whoever asked`() {
        for ((from, to) in listOf(0 to 4, 4 to 0, 4 to 5, 3 to 7)) {
            history.clear(); history.on(7, from, start)
            history.see(to, start.value(0.9f), onUnit = false)
            assertFalse("$from to $to", history.canUndo)
            history.see(to, start.value(0.8f), onUnit = false)
            assertEquals(to to 0.9f, history.undo()!!.let { it.snapshot to it.preset.first() })
        }
    }

    @Test fun `a step the unit does not take makes way for the one behind it, and the last one stays`() {
        for (i in 1..2) history.see(0, start.value(i / 10f), onUnit = false)
        assertTrue(history.pass(back = true))
        assertEquals(start.first(), history.undo()!!.preset.first())
        assertFalse(history.pass(back = true)); assertTrue(history.canUndo); assertFalse(history.pass(back = false))
    }
}
