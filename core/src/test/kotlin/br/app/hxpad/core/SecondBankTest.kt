package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** HXtra's snapshots 4 to 6 in a preset's document, and what the fake unit does with them ([SecondBank]). */
class SecondBankTest {
    private val unit = FakeUnit().also { it.hxtra(); it.moreSnapshots = true; it.buffer = FakeUnit.snapshotSample() }
    private val plain = FakeUnit.snapshotSample()
    private val b = plain.blocks.first { it.values.firstOrNull() is Mp.F32 }
    private var opened: Session? = null
    private fun open() = Session(unit, 3000, 20).also { opened = it; it.running() }
    /** snapshot 5 with its own on and off, value, name and colour */
    private fun six(live: Int = 0, value: Float = 0.25f, name: String = "Solo") =
        unit.six(plain, mapOf((1 to b.cell) to !b.on), mapOf(Triple(1, b.cell, 0) to Mp.F32(value)), listOf("", name, ""), listOf(0, 3, 0), live)

    @After fun end() { opened?.close(); assertEquals(emptyList<String>(), unit.violations.toList()) }

    @Test fun `the document reads back with its key, last and in the firmware's form`() {
        val p = Preset.decode(six(live = 1).encode())
        val (key, value) = p.sections.entries.last()
        assertEquals(0x64L, key.long)
        val bank = (value as Mp.Bin).bytes
        assertEquals(1832, bank.size); assertEquals("HX6B", String(bank, 0, 4)); assertEquals(1, bank[4].toInt()); assertEquals(1, bank[5].toInt())
        assertTrue(p.saysSecondBank); assertArrayEquals(bank, p.secondBank)
        assertFalse(p.withoutOwnKeys().saysSecondBank); assertArrayEquals(plain.encode(), p.withoutOwnKeys().encode())
        val none = Preset.decode(plain.withSecondBank(null).encode())
        assertTrue(none.saysSecondBank); assertNull(none.secondBank)
    }

    @Test fun `a slot keeps the second bank, the edit buffer never shows it, and a load brings it back`() {
        val s = open()
        unit.store(9, "Six", six()); unit.store(10, "Plain", plain)
        s.select(9)
        assertEquals(listOf(true, 0, 0), s.snapBanks()!!.let { listOf(it.second, it.live, it.current) }); assertEquals("Solo", s.banks!!.names[4])
        assertFalse(s.preset().saysSecondBank)
        s.save(11, "Copy")
        assertTrue(SecondBank.same(plain, six().secondBank, Preset.decode(s.stored(11)!!).secondBank))
        s.select(10); assertFalse(s.snapBanks()!!.second)
        s.save(12, "Plain"); assertNull(Preset.decode(s.stored(12)!!).secondBank)
    }

    @Test fun `a preset saved while snapshot 5 played opens there`() {
        val s = open()
        s.selectSnapshot(4); s.save(9, "Live"); s.select(3); assertFalse(s.banks!!.other)
        s.select(9)
        assertEquals(4, s.banks!!.current)
    }

    @Test fun `a whole write keeps the second bank, brings the document's, or says there is none`() {
        val s = open()
        unit.store(9, "Six", six()); s.select(9)
        s.write(s.preset().withoutBlock(plain.blocks.last().cell))
        assertTrue("with none of the firmware's keys it is kept", s.snapBanks()!!.second); assertEquals("Solo", s.banks!!.names[4])
        s.write(plain.withSecondBank(six(name = "Other").secondBank))
        assertEquals("Other", s.snapBanks()!!.names[4])
        s.write(plain.withSecondBank(null))
        assertFalse(s.snapBanks()!!.second)
    }

    @Test fun `Line 6's firmware loads the preset without them and its save drops them`() {
        unit.moreSnapshots = false
        val s = open()
        unit.store(9, "Six", six()); s.select(9)
        assertNull(s.banks); assertEquals(plain.blocks, s.preset().blocks)
        assertNotNull(Preset.decode(s.stored(9)!!).secondBank)
        s.save(9, "Six"); assertNull(Preset.decode(s.stored(9)!!).secondBank)
    }

    @Test fun `two second banks are the same by what a player set in them`() {
        val a = six().secondBank!!
        fun same(o: Preset) = SecondBank.same(plain, a, o.secondBank)
        assertTrue("which bank played is no difference", same(six(live = 1)))
        assertTrue("nor what a place out of use holds", SecondBank.same(plain, a, a.copyOf().also { it[8 + SecondBank.VALUES + 7 * 63 + 1] = 9; it[6] = 5 }))
        assertFalse(same(six(value = 0.5f))); assertFalse(same(six(name = "Lead"))); assertFalse(same(unit.six(plain, names = listOf("", "Solo", ""), colours = listOf(0, 3, 0))))
        assertFalse(SecondBank.same(plain, a, null)); assertTrue(SecondBank.same(plain, null, null))
    }
}
