package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Snapshots 7 to 9 of an HXtra build with nine, as its sources have them: in a document, on the wire, and in what replaces a preset. */
class ThirdBankTest {
    private val unit = FakeUnit().also { it.hxtra(); it.moreSnapshots = true; it.nineSnapshots = true; it.buffer = FakeUnit.snapshotSample() }
    private val plain = FakeUnit.snapshotSample()
    private val b = plain.blocks.first { it.values.firstOrNull() is Mp.F32 }
    private var opened: Session? = null
    private fun open() = Session(unit, 3000, 20).also { opened = it; it.running() }
    /** snapshot 5 at 0.25, and 8 at [value] and named */
    private fun nine(live: Int = 0, value: Float = 0.75f, name: String = "Outro", second: Boolean = true) =
        unit.nine(plain, mapOf((4 to b.cell) to !b.on), mapOf(Triple(1, b.cell, 0) to Mp.F32(0.25f), Triple(4, b.cell, 0) to Mp.F32(value)), listOf("", "Solo", "", "", name, ""), live = live, second = second)
    private fun held(s: Session, slot: Int) = Preset.decode(s.stored(slot)!!)

    @After fun end() { opened?.close(); assertEquals(emptyList<String>(), unit.violations.toList()) }

    @Test fun `the document has a key for each bank, before the firmware's other keys`() {
        val colour = Mp.Int(0x65) to Mp.Bin(ByteArray(5))
        val with = Preset(plain.magic, plain.sections.copy(entries = plain.sections.entries + colour))
        val nine = nine(live = 2)
        val p = Preset.decode(with.withMoreBanks(nine.secondBank, nine.thirdBank).encode())
        assertEquals(listOf(0x64L, 0x66L, 0x65L), p.sections.entries.takeLast(3).map { it.first.long })
        assertEquals("HX9C", String(p.thirdBank!!, 0, 4)); assertEquals(SecondBank.SIZE, p.thirdBank!!.size)
        assertEquals("each head has the bank that played", listOf(2, 2), listOf(p.secondBank!![5].toInt(), p.thirdBank!![5].toInt()))
        p.openingFirst().let { assertEquals(0, it.secondBank!![5].toInt()); assertEquals(0, it.thirdBank!![5].toInt()); assertTrue(SecondBank.same(plain, it.thirdBank, p.thirdBank)) }
        val alone = plain.withMoreBanks(null, nine.thirdBank)
        assertTrue(alone.saysSecondBank); assertNull(alone.secondBank); assertNotNull(alone.thirdBank)
        assertEquals("the key of the third says that there is no second", 0x66L, alone.sections.entries.last().first.long); assertNull(alone.sections[0x64])
        assertArrayEquals(nine.thirdBank, nine.withSecondBank(null).thirdBank)
        assertFalse(p.withoutMoreBanks().hasMoreSnapshots); assertArrayEquals(plain.encode(), nine.withoutMoreBanks().encode())
        assertNull("one bank's key with the other's head is neither", plain.withMoreBanks(nine.thirdBank, nine.secondBank).let { it.secondBank ?: it.thirdBank })
    }

    @Test fun `the banks command tells of the third bank, at the key after the colours where it gives them`() {
        for (colours in listOf(false, true)) {
            unit.bankColours = colours
            unit.store(9, "Nine", nine()); unit.store(10, "No six", nine(second = false)); unit.store(11, "Plain", plain)
            val s = open()
            s.select(9); val all = s.snapBanks()!!
            assertTrue(all.second && all.third && all.nine && all.more); assertEquals("Outro", all.names[7]); assertEquals(if (colours) 9 else 0, all.colours.size)
            s.select(10); val alone = s.snapBanks()!!
            assertFalse(alone.second); assertTrue(alone.third && alone.more); assertEquals(listOf(true, false, true, false), listOf(0, 3, 8, 9).map(alone::has))
            assertEquals(7, s.selectSnapshot(7)!!.current); assertTrue(s.banks!!.other); assertFalse(s.banks!!.second)
            assertEquals(Mp.F32(0.75f), s.preset(asPlayed = true).blocks.first { it.cell == b.cell }.values[0])
            s.select(11); val none = s.snapBanks()!!
            assertTrue("the build has nine", none.nine); assertFalse(none.more)
            s.close()
            unit.again()
        }
        unit.nineSnapshots = false; unit.bankColours = false
        val s = open(); s.select(9)
        assertFalse(s.banks!!.nine); assertFalse(s.banks!!.third); assertTrue(s.banks!!.second)
    }

    @Test fun `an edit's whole write keeps both banks, and while 8 plays comes back to it`() {
        unit.store(9, "Nine", nine())
        val s = open(); s.select(9); s.selectSnapshot(7)
        val gone = plain.blocks.last { it.cell != b.cell }.cell
        s.write(s.preset().withoutBlock(gone))
        assertTrue(s.banks!!.let { it.second && it.third && it.current == 7 })
        s.save(12, "Nine")
        assertEquals(2, held(s, 12).thirdBank!![5].toInt()); assertNotNull(held(s, 12).secondBank)
        s.select(3); s.select(12); assertEquals("it opens where it was saved", 7, s.banks!!.current)
    }

    @Test fun `another preset in the place of this one brings its own banks and keeps neither of the old`() {
        val stored = nine(); val alone = nine(second = false, name = "Mine")
        unit.store(9, "Nine", stored); unit.store(10, "No six", alone)
        val s = open()
        for (from in listOf(9, 10)) for (playing in listOf(0, 7)) {
            fun over(p: Preset) { s.select(from); s.selectSnapshot(playing); s.write(p, whole = true) }
            over(plain); assertFalse("$from, $playing: nothing of the old", s.snapBanks()!!.more)
            over(unit.six(plain, names = listOf("", "Six", ""))); assertTrue(s.snapBanks()!!.let { it.second && !it.third && it.names[4] == "Six" })
            over(alone); assertTrue(s.snapBanks()!!.let { !it.second && it.third && it.names[7] == "Mine" })
            over(stored); assertTrue(s.snapBanks()!!.let { it.second && it.third })
        }
    }

    @Test fun `a unit that keeps the third bank all the same is noticed, and its preset put back`() {
        unit.store(9, "No six", nine(second = false))
        unit.clingsToSecondBank = true
        val s = open(); s.select(9)
        val e = runCatching { s.write(plain.withoutBlock(plain.blocks.last().cell), whole = true) }.exceptionOrNull() as ProtocolException
        assertEquals(ProtocolException.Limit.BANK_KEPT, e.limit); assertEquals(plain.blocks, s.preset().blocks); assertTrue(s.snapBanks()!!.third)
    }

    @Test fun `a restore makes way through a slot with neither bank`() {
        for (n in 0..4) unit.store(n, "No six", nine(second = false))
        unit.store(5, "Plain", plain); unit.store(20, "No six", nine(second = false, name = "Other"))
        val s = open(); s.select(20); unit.calls.clear()
        s.restore(30, "New", plain.encode())
        assertFalse(held(s, 30).hasMoreSnapshots); assertFalse(s.snapBanks()!!.more)
        s.select(20); s.makeWay(); assertEquals(5, s.current().preset)
        s.restore(31, "Nine", nine(live = 2).encode())
        assertTrue(SecondBank.same(plain, nine().thirdBank, held(s, 31).thirdBank)); assertTrue(SecondBank.same(plain, nine().secondBank, held(s, 31).secondBank))
        for (n in 0 until 126) unit.store(n, "Nine", nine())
        s.select(20); s.restore(32, "New", plain.encode())
        assertFalse("where every slot has them the write itself says so", held(s, 32).hasMoreSnapshots)
    }

    @Test fun `two third banks are the same by what a player set in them`() {
        val a = nine().thirdBank
        assertTrue(SecondBank.same(plain, a, nine(live = 2).thirdBank))
        assertFalse(SecondBank.same(plain, a, nine(value = 0.5f).thirdBank)); assertFalse(SecondBank.same(plain, a, nine(name = "End").thirdBank))
        assertFalse(SecondBank.same(plain, a, null)); assertFalse(SecondBank.same(plain, null, a))
    }

    @Test fun `a build with six passes 7 to 9 by and drops them on a save`() {
        unit.nineSnapshots = false
        unit.store(9, "Nine", nine(live = 2)); unit.store(10, "No six", nine(second = false))
        val s = open(); s.select(9)
        assertEquals("the mark of a bank it does not have opens in the first", 0, s.banks!!.current); assertTrue(s.banks!!.second)
        s.write(nine(second = false), whole = true); assertFalse("a document with 7 to 9 alone says that it has no 4 to 6", s.snapBanks()!!.more)
        s.select(9); s.save(9, "Nine"); assertNull(held(s, 9).thirdBank); assertNotNull(held(s, 9).secondBank)
    }
}
