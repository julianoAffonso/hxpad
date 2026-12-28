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
    private fun open() = Session(unit, 3000, 1).also { opened = it; it.running() }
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

    // --- a restore over it

    @Test fun `a restore makes way through a slot with no snapshots 4 to 6 of its own`() {
        for (n in 0..4) unit.store(n, "Six", six())
        unit.store(5, "Plain", plain); unit.store(20, "Six", six(name = "Other"))
        val s = open(); s.select(20)
        s.restore(30, "New", plain.encode())
        assertNull(Preset.decode(s.stored(30)!!).secondBank); assertFalse(s.snapBanks()!!.second)
        s.select(20); s.restore(31, "Six", six(name = "Mine").encode())
        assertTrue(SecondBank.same(plain, six(name = "Mine").secondBank, Preset.decode(s.stored(31)!!).secondBank))
    }

    @Test fun `with six snapshots in every slot a restored preset still has none of another's`() {
        for (n in 0 until 126) unit.store(n, "Six", six())
        val s = open(); s.select(20); s.selectSnapshot(4)
        s.restore(30, "New", plain.encode())
        assertNull(Preset.decode(s.stored(30)!!).secondBank); assertFalse(s.snapBanks()!!.second); assertEquals(30, s.current().preset)
    }

    @Test fun `a unit that keeps the second bank all the same gets its preset back and nothing is saved`() {
        for (n in 0 until 126) unit.store(n, "Six", six())
        unit.clingsToSecondBank = true
        val s = open(); s.select(20)
        val e = runCatching { s.restore(30, "New", plain.withoutBlock(plain.blocks.last().cell).encode()) }.exceptionOrNull() as ProtocolException
        assertEquals(ProtocolException.Limit.BANK_KEPT, e.limit)
        assertEquals(plain.blocks, s.preset().blocks); assertTrue(s.snapBanks()!!.second); assertTrue(unit.saves.isEmpty())
    }

    @Test fun `with Snapshot Edits on Discard what was changed in a block is not sent to the one that took its place`() {
        unit.globals[73] = Mp.Int(1)
        unit.maxBlocks = 16; unit.models[500] = listOf(Mp.F32(0.5f), Mp.F32(0.5f)); unit.store(9, "Six", six())
        val free = Preset.ROW_A.first { c -> plain.blocks.none { it.cell == c } }
        val s = open(); s.select(9); s.selectSnapshot(4)
        fun at(cell: Int) = s.preset(asPlayed = true).blocks.first { it.cell == cell }
        // moved: its changes go with it
        s.setModel(free, 500); s.setValue(free, 0, Mp.F32(0.9f)); s.setOn(b.cell, false)
        s.setModel(free, 500)
        assertEquals("another model starts as it is", Mp.F32(0.5f), at(free).values[0])
        s.setValue(free, 0, Mp.F32(0.9f)); s.setOn(free, false)
        val to = Preset.ROW_B.first { c -> plain.blocks.none { it.cell == c } }
        s.move(free, to); s.setModel(free, 500)
        assertTrue("nothing of the moved block stays where it was", at(free).on); assertEquals(Mp.F32(0.5f), at(free).values[0])
        assertFalse("it is with the block", at(to).on)
        // a whole write that puts another block there
        s.setValue(free, 0, Mp.F32(0.7f))
        s.write(plain); s.setModel(free, 500)
        assertEquals(Mp.F32(0.5f), at(free).values[0])
    }

    @Test fun `what the unit says of an end, the split and the merge is followed, and their own values go with a snapshot`() {
        fun said(cell: Int, index: Int, v: Mp) = Mp.map(0x69L to Mp.Int(0x1e), 0x6aL to Mp.map(0x6aL to Mp.map(0x62L to Mp.Int(cell.toLong()), 0x1aL to Mp.Int(0), 0x1cL to Mp.Int(index.toLong()), 0x77L to v)))
        for (cell in listOf(0, 9, Preset.SPLIT, Preset.MERGE)) {
            val i = plain.pathValues(cell).indexOfFirst { it is Mp.F32 }
            if (i < 0) continue
            val q = plain.following(listOf(said(cell, i, Mp.F32(0.33f))))
            assertEquals("cell $cell", Mp.F32(0.33f), q.pathValues(cell)[i])
            assertArrayEquals("only that", plain.encode(), q.withPathValue(cell, i, plain.pathValues(cell)[i]).encode())
            assertArrayEquals(q.encode(), plain.withPlayOf(q).encode())
        }
    }

    // --- the later snapshots' values, kept by the controllers' numbers

    /** three values moved by the snapshots, each with its own in each of [until] snapshots: n/10 and 1, 3 or 5 hundredths */
    private fun three(s: Session, until: Int = 6): Int {
        unit.nineSnapshots = until == 9
        for (c in 1..2) unit.models[500 + c] = List(3) { Mp.F32(0.5f) }
        unit.buffer = FakeUnit.empty(); s.setModel(1, 501); s.setModel(2, 502)
        for (i in 0..2) s.write(s.preset().withController(1, i, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "V"))
        for (n in 0 until until) { if (n < 3) s.recallSnapshot(n) else s.selectSnapshot(n); for (i in 0..2) s.setValue(1, i, own(n, i)); }
        s.selectSnapshot(0); unit.calls.clear()
        return until
    }
    private fun own(n: Int, i: Int) = Mp.F32(n / 10f + (1 + 2 * i) / 100f)
    private fun heard(s: Session, n: Int): List<Mp> { s.selectSnapshot(n); return s.preset(asPlayed = true).blocks.first { it.cell == 1 }.values }
    private fun Preset.freed(param: Int) = withController(1, param, 0, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "")

    @Test fun `an assignment taken away leaves the others their own values in the snapshots after the third`() {
        val s = open()
        for (until in listOf(6, 9)) for (from in listOf(0, 1, 4)) {
            three(s, until); s.selectSnapshot(from)
            s.write(s.preset().freed(1))
            assertEquals("the one that played plays", from, s.snapBanks()?.current)
            for (n in 3 until until) assertEquals("$from: snapshot ${n + 1}", listOf(own(n, 0), own(n, 2)), heard(s, n).let { listOf(it[0], it[2]) })
            assertFalse(s.laterLost())
        }
    }

    @Test fun `nothing more is done when no number changes, nor on a preset without those snapshots`() {
        val s = open(); three(s)
        s.write(s.preset().freed(2)); s.write(s.preset().withInputSource(4))
        assertTrue(unit.calls.none { it.command == 0x65 && it.params.map?.get(0x5cL) != null })
        unit.secondBank = false; s.snapBanks(); unit.calls.clear()
        s.write(s.preset().freed(0))
        assertEquals(1, unit.commands().count { it == 0x15 }); assertTrue(unit.calls.none { it.command == 0x65 && it.params.map?.get(0x5cL) != null })
    }

    @Test fun `the unit's own command for an assignment leaves them theirs too`() {
        val s = open(); three(s)
        s.assignController(1, 0, 0)
        for (n in 3..5) assertEquals(listOf(own(n, 1), own(n, 2)), heard(s, n).drop(1))
        three(s); s.assignController(1, 1, Preset.MIDI_CC, 30)
        for (n in 3..5) assertEquals(listOf(own(n, 0), own(n, 2)), heard(s, n).let { listOf(it[0], it[2]) })
    }

    @Test fun `what comes back in the place of another starts at its own value, and the other keeps its`() {
        val s = open(); three(s)
        val all = s.preset()
        s.write(all.freed(1)); s.write(all)
        for (n in 3..5) assertEquals(listOf(own(n, 0), all.blocks.first().values[1], own(n, 2)), heard(s, n))
    }

    @Test fun `a step back brings an assignment back with its own values in the snapshots after the third`() {
        val s = open()
        for (until in listOf(6, 9)) for (param in 0..2) {
            three(s, until); val all = s.preset()
            s.write(all.freed(param)); s.write(all, back = true)
            for (n in 3 until until) assertEquals("value $param, snapshot ${n + 1}", (0..2).map { own(n, it) }, heard(s, n))
            assertFalse(s.laterLost())
            s.selectSnapshot(0); s.write(all.freed(param), back = true); s.write(all, back = true)      // forward and back once more
            for (n in 3 until until) assertEquals("again, value $param, snapshot ${n + 1}", (0..2).map { own(n, it) }, heard(s, n))
        }
        // another took its number, and what it had was never read: that is said
        s.selectSnapshot(0); three(s); val all = s.preset(); val without = all.freed(2)
        s.write(without); s.write(without.withController(2, 0, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "V")); s.laterLost()
        s.write(all, back = true); assertTrue(s.laterLost())
        for (n in 3..5) assertEquals(listOf(own(n, 0), own(n, 1)), heard(s, n).take(2))
    }

    @Test fun `a block moved and put back by a step keeps its own values in the snapshots after the third`() {
        val s = open()
        for (until in listOf(6, 9)) {
            three(s, until); val was = s.preset(); s.move(1, 3); val then = s.preset()
            fun at(n: Int, cell: Int): List<Mp> { s.selectSnapshot(n); return s.preset(asPlayed = true).blocks.first { it.cell == cell }.values }
            for ((step, cell) in listOf(was to 1, then to 3, was to 1)) {
                s.selectSnapshot(0); s.write(step, back = true)
                for (n in 3 until until) assertEquals("cell $cell, snapshot ${n + 1}", (0..2).map { own(n, it) }, at(n, cell))
                assertFalse(s.laterLost())
            }
            // and an assignment taken away after that, and brought back
            s.selectSnapshot(0); s.write(was.freed(0)); s.write(was, back = true)
            for (n in 3 until until) assertEquals("again, snapshot ${n + 1}", (0..2).map { own(n, it) }, at(n, 1))
        }
    }

    @Test fun `a block turned off after the preset was read is still off once the snapshot is left`() {
        val s = open()
        for (n in listOf(4, 7)) for (asPlayed in listOf(true, false)) {
            three(s, 9); s.selectSnapshot(n)
            fun on() = s.preset(asPlayed = true).blocks.first { it.cell == 1 }.on
            s.preset(asPlayed); s.setOn(1, false); assertFalse(on())
            s.selectSnapshot(0); assertTrue(on()); s.selectSnapshot(n); assertFalse("snapshot ${n + 1}", on())
        }
    }

    @Test fun `a moved block is off in the snapshots after the third it was off in, and the one that played plays`() {
        val s = open()
        for (until in listOf(6, 9)) for (from in listOf(0, 4)) {
            three(s, until); s.selectSnapshot(4); s.setOn(1, false); s.selectSnapshot(from)
            fun on(cell: Int) = (0 until until).map { n -> s.selectSnapshot(n); s.preset(asPlayed = true).blocks.first { it.cell == cell }.on }.also { s.selectSnapshot(from) }
            val want = (0 until until).map { it != 4 }
            assertEquals(want, on(1))
            s.move(1, 3); assertEquals("the one that played", from, s.snapBanks()?.current); assertEquals(want, on(3))
            s.move(3, 5); s.move(5, 1); assertEquals(want, on(1)); assertFalse(s.laterLost())
        }
    }

    @Test fun `a block put is on in the snapshots after the third where the one that was there was off`() {
        val s = open()
        for (until in listOf(6, 9)) for (from in listOf(0, 4)) {
            three(s, until); s.selectSnapshot(4); s.setOn(1, false); s.selectSnapshot(from)
            fun on(cell: Int) = (0 until until).map { n -> s.selectSnapshot(n); s.preset(asPlayed = true).blocks.first { it.cell == cell }.on }.also { s.selectSnapshot(from) }
            s.move(1, 3); unit.models[500] = listOf(Mp.F32(0.5f)); s.setModel(1, 500)
            assertFalse("the cell's own is still there", on(1)[4])
            s.onInLater(setOf(1)); assertEquals("the one that played", from, s.snapBanks()?.current)
            assertEquals(List(until) { true }, on(1)); assertEquals("the others as they were", (0 until until).map { it != 4 }, on(3)); assertFalse(s.laterLost())
        }
    }

    @Test fun `an answer lost while the values are put back is said`() {
        three(open()); unit.again()
        var silent = false; var late = false
        val s = Session(object : Link by unit {
            override fun write(data: ByteArray) { val n = unit.calls.size; unit.write(data); if (late && !silent && unit.calls.drop(n).any { it.command == 0x1e }) silent = true }
            override fun read(timeoutMs: Int): ByteArray { if (silent) { Thread.sleep(minOf(timeoutMs, 10).toLong()); return ByteArray(0) }; return unit.read(timeoutMs) }
        }, 300, 1)
        s.running(); s.snapBanks(); val p = s.preset(); late = true
        val e = runCatching { s.write(p.freed(0)) }.exceptionOrNull() as ProtocolException
        assertEquals(ProtocolException.Limit.SILENT, e.limit); assertTrue(s.laterLost())
    }

    @Test fun `with the unit dropping snapshot edits it is said, and nothing is played for it`() {
        val s = open(); three(s)
        unit.globals[73] = Mp.Int(1)
        unit.calls.clear(); s.write(s.preset().freed(1))
        assertTrue(s.laterLost()); assertFalse("once", s.laterLost())
        assertTrue(unit.calls.none { it.command == 0x65 && it.params.map?.get(0x5cL) != null })
    }

    @Test fun `a value the unit refuses to take back is said, and the snapshot that played plays`() {
        val s = open(); three(s); s.selectSnapshot(4)
        unit.refuse[FakeUnit.EDITOR to 0x1e] = 2L to -3L
        s.write(s.preset().freed(1))
        assertTrue(s.laterLost()); assertEquals(4, s.snapBanks()?.current)
        unit.refuse.clear()
    }

    @Test fun `controllers with a gap in their numbers go to the unit without it`() {
        val s = open(); three(s)
        val p = s.preset()
        val lists = p.sections[4] as Mp.Arr
        val gap = Preset(p.magic, p.sections.with(4, lists.copy(items = lists.items.map { l -> if (l !is Mp.Arr) l else l.copy(items = l.items.filter { it.map!![0]!!.long != 1L }) })))
        assertEquals(listOf(0, 2), gap.controllers.map { it.index })
        val d = gap.dense()
        assertEquals(listOf(0 to 0, 1 to 2), d.controllers.map { it.index to it.param })
        for (n in 0..2) assertEquals(p.snapshotValue(n, 2), d.snapshotValue(n, 1)); assertNull(d.snapshotValue(0, 2))
        assertArrayEquals(p.freed(1).encode(), d.encode())
        assertTrue(p.dense() === p)
        s.write(gap); assertEquals(listOf(0 to 0, 1 to 2), unit.buffer.controllers.map { it.index to it.param })
    }

    private fun Preset.to(param: Int, source: Int) = withController(1, param, source, Mp.F32(0f), Mp.F32(1f), value(param), if (source == 0) "" else "V")
    private fun Preset.value(param: Int) = blocks.first { it.cell == 1 }.values[param]
    private fun choices() = unit.calls.count { it.command == 0x65 && it.params.map?.get(0x5cL) != null }

    @Test fun `a number left free gives nothing old to the one that takes it, straight or by way of a pedal`() {
        val s = open()
        for (until in listOf(6, 9)) for (from in listOf(0, 4)) for (pedal in listOf(false, true)) {
            three(s, until); s.selectSnapshot(from)
            val own1 = s.preset().value(1)
            s.write(s.preset().to(1, 0)); if (pedal) s.write(s.preset().to(1, 1))
            s.write(s.preset().to(1, 9))
            assertEquals(from, s.snapBanks()?.current); assertFalse(s.laterLost())
            for (n in 3 until until) assertEquals("$until $from $pedal: snapshot ${n + 1}", listOf(own(n, 0), own1, own(n, 2)), heard(s, n))
        }
    }

    @Test fun `a value that goes to a pedal and back to the snapshots starts as it is in the document`() {
        val s = open(); three(s)
        val held = s.preset().value(2)
        s.write(s.preset().to(2, 1)); s.write(s.preset().to(2, 9))
        for (n in 3..5) assertEquals(listOf(own(n, 0), own(n, 1), held), heard(s, n))
    }

    @Test fun `a step back from a pedal brings the snapshots' own values back`() {
        val s = open(); three(s); val all = s.preset()
        s.write(all.to(1, 1)); s.write(all, back = true)
        for (n in 3..5) assertEquals((0..2).map { own(n, it) }, heard(s, n))
        assertFalse(s.laterLost())
    }

    @Test fun `the unit's own command that takes a number left free starts it as in the document`() {
        val s = open(); three(s)
        val held = s.preset().value(2)
        s.assignController(1, 2, 0); s.assignController(1, 2, Preset.MIDI_CC, 30)
        for (n in 3..5) assertEquals(listOf(own(n, 0), own(n, 1), held), heard(s, n))
        three(s); s.selectSnapshot(4)
        val middle = s.preset().value(1)
        s.assignController(1, 1, Preset.MIDI_CC, 30)
        assertEquals(4, s.snapBanks()?.current)
        for (n in 3..5) assertEquals(listOf(own(n, 0), middle, own(n, 2)), heard(s, n))
    }

    @Test fun `what a stored preset has left in a free number is not given to the next, in another session too`() {
        val s = open(); three(s)
        s.write(s.preset().to(2, 0)); s.save(7, "Left"); s.select(8); s.select(7)
        val held = s.preset().value(2)
        s.write(s.preset().to(2, 9))
        for (n in 3..5) assertEquals(listOf(own(n, 0), own(n, 1), held), heard(s, n))
        // a whole write of that document brings them too
        val left = Preset.decode(s.stored(7)!!)
        s.select(8); s.write(left, whole = true); s.write(s.preset().to(2, 9))
        for (n in 3..5) assertEquals(listOf(own(n, 0), own(n, 1), held), heard(s, n))
    }

    @Test fun `a number that has nothing old costs nothing, and the stored preset is read once`() {
        val s = open(); three(s)
        s.save(7, "Three"); s.select(7); unit.calls.clear()
        s.write(s.preset().withController(2, 0, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "V"))
        s.write(s.preset().withController(2, 1, 1, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "V")); s.write(s.preset().withController(2, 1, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "V"))
        s.assignController(2, 2, Preset.MIDI_CC, 31)
        assertEquals(0, choices()); assertEquals(1, unit.calls.count { it.command == 0x04 })
    }

    @Test fun `with the unit dropping snapshot edits an old value that stays is said`() {
        val s = open(); three(s); s.write(s.preset().to(2, 0)); assertFalse(s.laterLost())
        unit.globals[73] = Mp.Int(1); s.write(s.preset().to(2, 9))
        assertTrue(s.laterLost())
    }
}
