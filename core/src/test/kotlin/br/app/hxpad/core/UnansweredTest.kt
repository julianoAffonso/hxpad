package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A question the unit took and did not answer is not "nothing there"; one it answered with nothing is. */
class UnansweredTest {
    private val unit = FakeUnit().apply { store(7, "Sample", FakeUnit.sample()); irs[4] = "Mine" to ByteArray(8192) }
    private var session: Session? = null
    private fun open(gone: Long = 15000) = Session(unit, timeoutMs = 3000, settleMs = 1, endMs = 500, pendingMs = 100, goneMs = gone).also { session = it }
    private val list = FakeUnit.LIBRARIAN to 0x0d
    private val document = FakeUnit.LIBRARIAN to 0x04
    private val always = Int.MAX_VALUE

    @After fun end() { session?.close(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun unknown(block: () -> Unit) {
        try { block() } catch (e: ProtocolException) { assertEquals(ProtocolException.Limit.NOT_ENDED, e.limit); return }
        fail("nothing was thrown")
    }

    @Test fun `an IR list that did not come is no empty one, and nothing is written or erased by it`() {
        val s = open()
        unit.unended[list] = always
        unknown { s.irs() }; assertNull(s.irsRead())
        unknown { s.sendIr(4, "New", ByteArray(8192) { 1 }) }
        s.keeper = object : Keeper {
            override fun preset(s: Session, setlist: Int, slot: Int, name: String, coming: ByteArray?, stay: Any?, was: Keeper.Was?) {}
            override fun ir(s: Session, there: Session.Ir, coming: ByteArray?) {}
        }
        unknown { s.deleteIr(4) }
        assertFalse(unit.commands(FakeUnit.LIBRARIAN).any { it == 0x09 || it == 0x0f })
        assertEquals("Mine", unit.irs[4]!!.first)
    }

    @Test fun `a unit with no IR that answers with no list has none`() {
        unit.irs.clear(); unit.noListOfNone = true
        val s = open()
        assertEquals(emptyList<Session.Ir>(), s.irs()); assertEquals(emptyList<Session.Ir>(), s.irsRead())
        s.sendIr(0, "First", ByteArray(8192)); assertEquals("First", unit.irs[0]!!.first)
        s.deleteIr(0); assertTrue(unit.irs.isEmpty())
    }

    @Test fun `a list that does not come is no proof that an IR is gone, and is waited for`() {
        unit.keepsIrs = true
        val s = open(gone = 2500)
        // the list the deletion is seen by is the third: the first is the session's own, the second goes before the transfer
        s.irs(); unit.after = { _, c -> if (c == 0x0f) { unit.after = null; unit.unended[list] = always } }
        try { s.deleteIr(4); fail("it is still there") } catch (e: ProtocolException) { assertTrue(e.message!!, "still in its slot" in e.message!!) }
        unit.keepsIrs = false; unit.unended.clear()
        unit.after = { _, c -> if (c == 0x0f) { unit.after = null; unit.unended[list] = 1 } }
        s.deleteIr(4)
        assertNull(unit.irs[4])
    }

    @Test fun `a document that did not come is not a position with none`() {
        unit.stored[8] = null
        val s = open()
        assertNull(s.stored(8))
        unit.unended[document] = 1
        unknown { s.stored(7) }
        assertArrayEquals(unit.stored[7], s.stored(7))
        // the empty preset the unit opened in its place would be saved over another
        unit.takes = { it.blocks.isEmpty() }; unit.unended[document] = 1
        unknown { s.load(7) }
    }

    @Test fun `a look that decides nothing takes it as not told`() {
        val s = open()
        unit.foot(7); unit.unended[document] = 1
        assertEquals("the slot was not read", s.overSlot())
        unit.unended[document] = 1
        assertFalse(s.holds(7, s.preset())); assertTrue(s.holds(7, s.preset()))
    }
}
