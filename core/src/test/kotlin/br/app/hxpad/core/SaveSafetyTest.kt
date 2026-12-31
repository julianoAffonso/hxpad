package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A save goes where it was meant to with what it was meant to have, and counts as done only when the slot shows it. */
class SaveSafetyTest {
    private val unit = FakeUnit()
    private var session: Session? = null
    private fun open(end: Long = 700) = Session(unit, timeoutMs = 3000, settleMs = 1, endMs = end, pendingMs = 100).also { session = it }
    private val a = FakeUnit.snapshotSample()
    private val b = a.withoutBlock(a.blocks.first().cell)

    @After fun end() { session?.close(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun thrown(block: () -> Unit): ProtocolException {
        try { block() } catch (e: ProtocolException) { return e }
        fail("nothing was thrown"); throw AssertionError()
    }
    private fun loaded(slot: Int = 3, p: Preset = a) { unit.store(3, "A", a); unit.store(5, "B", b); unit.store(slot, "A", p); unit.foot(slot) }

    // --- the preset changed on the unit itself just before the save

    /** the unit's footswitch takes it to 5 right after it answered [command] for the [nth] time from now */
    private fun footAfter(service: Int, command: Int, nth: Int = 1) {
        var left = nth
        unit.after = { s, c -> if (s == service && c == command && --left == 0) unit.foot(5) }
    }

    @Test fun `a foot between the look at what is there and the save saves nothing`() {
        loaded(); val s = open()
        s.keeper = object : Keeper {
            override fun preset(s: Session, setlist: Int, slot: Int, name: String, coming: ByteArray?, stay: Any?, was: Keeper.Was?) { s.stored(slot) }
            override fun ir(s: Session, there: Session.Ir, coming: ByteArray?) {}
        }
        footAfter(FakeUnit.LIBRARIAN, 0x04)
        assertEquals(ProtocolException.Limit.LEFT, thrown { s.save(3, "A") }.limit)
        assertArrayEquals("3 has not become what 5 is", a.encode(), unit.stored[3]); assertTrue(unit.saves.isEmpty())
        unit.after = null
        s.select(3); s.save(3, "A"); assertEquals(1, unit.saves.size)
    }

    @Test fun `a foot in the middle of a restore saves nothing, and the tempo of the one it went to is its own`() {
        loaded(); unit.store(5, "B", b.withTempo(77f)); val s = open()
        footAfter(FakeUnit.EDITOR, 0x19)
        assertEquals(ProtocolException.Limit.LEFT, thrown { s.restore(8, "New", a.encode()) }.limit)
        assertNull(unit.stored[8]); assertTrue(unit.saves.isEmpty())
        assertEquals(Mp.F32(77f), unit.globals[FakeUnit.TEMPO])
    }

    // --- a save only acknowledged, and not done

    private fun notDone(change: (Session) -> Unit, on: Preset = a) {
        loaded(p = on); val s = open()
        change(s)
        unit.savePending = true; unit.saveFails = 2L to -28L
        thrown { s.save(3, "A") }
        assertArrayEquals(on.encode(), unit.stored[3])
        // and the same save done is one, though its end never comes
        unit.saveFails = null
        s.save(3, "A")
        unit.savePending = false; s.close(); session = null; unit.again()
    }

    @Test fun `a save not done is not taken for done when only another snapshot was changed`() {
        val on = a.withSnapshotVisited(1)
        notDone({ s -> val x = s.preset(); val cell = x.blocks.first().cell; s.write(x.withSnapshotState(1, cell, !x.snapshotStates(1)[cell])) }, on)
        val number = on.controllers.first { it.source == 9 }.index
        notDone({ s -> s.write(s.preset().withSnapshotValue(1, number, Mp.F32(0.0625f))) }, on)
    }

    @Test fun `nor when only the impedance, the pad or the tempo was`() {
        notDone({ s -> s.write(s.preset().withInput(3, false)) })
        notDone({ s -> s.write(s.preset().let { it.withInput(it.inputImpedance, !it.inputPad) }) })
        notDone({ s -> s.setGlobal(FakeUnit.TEMPO, Mp.F32(87.5f)) })
    }

    @Test fun `a tempo that is every preset's, or never rests, tells nothing of a save`() {
        loaded(); val s = open()
        unit.savePending = true
        // Tempo Select on Global: whatever runs is no edit of the preset
        unit.globals[14] = Mp.Int(2); unit.after = { _, c -> if (c == 0x47) unit.globals[FakeUnit.TEMPO] = Mp.F32(99f) }
        s.save(3, "A")
        // a clock from outside moves it all the time
        unit.globals[14] = Mp.Int(1); var t = 100f
        unit.after = { _, _ -> t += 0.1f; unit.globals[FakeUnit.TEMPO] = Mp.F32(t) }
        s.save(3, "A")
        unit.after = null
        assertEquals(2, unit.saves.size)
    }
}
