package br.app.hxpad.core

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
}
