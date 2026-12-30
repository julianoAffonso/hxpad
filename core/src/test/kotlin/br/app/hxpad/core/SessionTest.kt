package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A session run end to end against the fake unit: what is sent, in which order, and what is made of each answer. */
class SessionTest {
    private val unit = FakeUnit().apply {
        models[500] = listOf(Mp.F32(0.5f), Mp.F32(0.25f), Mp.Bool(true), Mp.Int(2))
        models[501] = listOf(Mp.F32(1f), Mp.Int(1))
        store(7, "Sample", FakeUnit.sample())
    }
    private var session: Session? = null
    private fun open() = Session(unit, timeoutMs = 3000, settleMs = 1).also { session = it }

    @After fun end() {
        session?.close()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun writes() = unit.commands().count { it == 0x15 }
    private inline fun <reified T : Throwable> thrown(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw e }
        fail("nothing was thrown"); throw AssertionError()
    }

    // --- opening, reading, closing

    @Test fun `a session opens the editor and the notify service, and the librarian only when asked`() {
        val s = open()
        assertEquals(2, unit.openStreams)
        assertEquals(Session.Current(0, 0, "New Preset"), s.current())
        assertEquals(126, s.presetNames().size)
        assertEquals(3, unit.openStreams)
        assertEquals("Sample", s.presetNames()[7])
        s.close(); session = null
        assertEquals(0, unit.openStreams)
        assertTrue(unit.closed)
    }

    @Test fun `selecting a preset loads its stored document into the edit buffer`() {
        val s = open()
        assertEquals(Session.Current(0, 7, "Sample"), s.select(7))
        assertArrayEquals(FakeUnit.sample().encode(), s.preset().encode())
        assertArrayEquals(unit.stored[7], s.stored(7))
        assertNull(s.stored(8))
    }

    @Test fun `what the unit said is noticed before anything is asked of it`() {
        open().let { s ->
            s.current(); assertFalse("nothing said yet", s.noticed())
            unit.tell()         // in the cable, with no answer to come along with
            assertTrue(s.noticed()); assertTrue("and not taken away by the look", s.noticed())
            s.notifications(50); assertFalse("read", s.noticed())
        }
    }

    @Test fun `a refusal carries the command, the status and the error the unit gave`() {
        unit.refuse[FakeUnit.EDITOR to 0x14] = 2L to -22L
        val e = thrown<RefusedException> { open().select(3) }
        assertEquals(0x14, e.command); assertEquals(2L, e.status); assertEquals(-22L, e.error)
    }

    @Test fun `a session goes on after a refusal`() {
        val s = open()
        thrown<RefusedException> { s.setModel(1, 999) }
        s.setModel(1, 500)
        assertEquals(500, s.preset().blocks.single().model)
    }

    @Test fun `the streams are kept alive while a command takes long to answer`() {
        unit.slow[FakeUnit.EDITOR to 0x14] = 3500
        val s = open()
        s.select(7)
        assertTrue("a stream was silent for ${unit.longestSilenceMs} ms: the unit drops one at 4000", unit.longestSilenceMs < 2500)
    }

    // the unit's USB stopping until it is woken (see Waker): these use the app's own waits

    private fun own() = Session(unit, settleMs = 1).also { session = it }
    private fun sent(command: Int, service: Int = FakeUnit.EDITOR) = unit.commands(service).count { it == command }
    private fun ms(work: () -> Unit): Long { val from = System.nanoTime(); work(); return (System.nanoTime() - from) / 1_000_000 }

    @Test fun `a unit that stopped is woken while the preset is read`() {
        val s = own(); s.current()
        unit.stall()
        s.preset()
        assertEquals(1, sent(0x16))
        assertTrue(unit.wakes > 0)
        assertFalse(s.hushed)
    }

    @Test fun `a knob turned into a stopped unit is sent once, though it takes three requests to wake it`() {
        unit.buffer = FakeUnit.sample()
        val s = own()
        val cell = s.preset().blocks.first()
        unit.stall(until = 3)
        s.setValue(cell.cell, 0, cell.values[0])
        s.current()
        assertEquals(1, sent(0x1e))
        assertEquals(3, unit.wakes)
        assertFalse("the unit was the silent one", s.hushed)
    }

    @Test fun `a save and a rename asked of a stopped unit are each sent once`() {
        val s = own(); s.current()
        unit.stall()
        s.save(3, "Kept")
        unit.stall()
        s.rename(4, "Other")
        assertEquals("Kept", unit.names[3]); assertEquals("Other", unit.names[4])
        assertEquals(1, sent(0x47)); assertEquals(1, sent(0x06, FakeUnit.LIBRARIAN))
    }

    @Test fun `what a stopped unit had to say is heard once it is woken`() {
        val s = own(); s.current()
        unit.tell()
        unit.stall()
        s.current()
        assertEquals(1, s.notifications(150).size)
    }

    @Test fun `a unit that stopped is woken while the session is opened`() {
        unit.stall()
        val s = own()
        s.current()
        assertEquals(2, unit.openStreams)
        assertFalse(s.hushed)
    }

    /** As a unit that took what was written and then stopped: no write is left to get stuck. */
    private inner class Mute : Link by unit {
        @Volatile var mute = false
        override fun write(data: ByteArray) = unit.write(data)
        override fun read(timeoutMs: Int): ByteArray = if (mute) ByteArray(0).also { Thread.sleep(timeoutMs.toLong()) } else unit.read(timeoutMs)
        override fun wake(): Boolean { mute = false; return unit.wake() }
    }

    @Test fun `an answer that does not come wakes the unit`() {
        val link = Mute()
        val s = Session(link, settleMs = 1).also { session = it }
        s.current()
        link.mute = true
        s.current()
        assertEquals(1, unit.wakes)
    }

    @Test fun `no request wakes a unit that answers, busy with a command or left alone`() {
        unit.slow[FakeUnit.EDITOR to 0x14] = 1200
        val s = own()
        s.select(7); s.preset(); s.save(3, "Kept")
        val end = System.currentTimeMillis() + 2500
        while (System.currentTimeMillis() < end) { s.noticed(); Thread.sleep(50) }
        assertEquals(0, unit.wakes)
    }

    @Test fun `streams that are not the running unit's send no request`() {
        val link = Mute().apply { mute = true }
        thrown<ProtocolException> { Streams(link).stream(0x1001, 0x03EF, 2000) }
        assertEquals(0, unit.wakes)
    }

    @Test fun `a unit that no request wakes is given up as soon as before`() {
        val s = own(); s.current()
        unit.slow[FakeUnit.EDITOR to 0x17] = 60_000
        var t = ms { assertEquals(ProtocolException.Limit.SILENT, thrown<ProtocolException> { s.current() }.limit) }
        assertTrue("no answer: given up after $t ms", t in 3000..3600)
        unit.stall(until = Int.MAX_VALUE)
        t = ms { assertEquals(ProtocolException.Limit.SILENT, thrown<ProtocolException> { s.current() }.limit) }
        assertTrue("a write that does not end: given up after $t ms", t < 5600)
    }

    @Test fun `a unit pulled while it is stopped is seen at once`() {
        val s = own(); s.current()
        unit.stall(until = Int.MAX_VALUE)
        kotlin.concurrent.thread { Thread.sleep(300); unit.pulled = true }
        val t = ms { assertEquals(ProtocolException.Limit.GONE, thrown<ProtocolException> { s.current() }.limit) }
        assertTrue("seen after $t ms", t < 1000)
    }

    @Test fun `through a bridge, the side with the cable wakes the unit and the app keeps its session`() {
        val code = PairingCode.random()
        val server = BridgeServer(code, { unit }, { }, pollMs = 5)
        try {
            val port = server.listen(listOf(java.net.InetAddress.getByName("127.0.0.1")), 0)
            val s = Session(NetLink("127.0.0.1", port, code, "test"), settleMs = 20).also { session = it }
            s.current()
            unit.stall(until = 3)
            val t = ms { s.preset() }
            assertTrue("answered after $t ms", t < 3000)
            s.current()
            assertEquals(3, unit.wakes)
            assertEquals(1, sent(0x16))
            assertFalse(s.hushed)
            s.close(); session = null
        } finally { server.close() }
    }

    /** The app held by the system while it waits: nothing is handed over in that reading, and the clock has gone on. */
    private inner class Holding : Link by unit {
        var skipMs = 0L; var ahead = 0L
        override fun read(timeoutMs: Int): ByteArray { if (skipMs > 0) { ahead += skipMs; skipMs = 0; return ByteArray(0) }; return unit.read(timeoutMs) }
    }

    @Test fun `an answer that came while the app was held is taken, though its time is over`() {
        val link = Holding(); val streams = Streams(link) { System.nanoTime() / 1_000_000 + link.ahead }
        val editor = Channel(streams, 0x1000, 0x03ED, 6, 3000)
        link.skipMs = 4000
        assertTrue(editor.request(0x17)?.map != null)
        assertFalse("4 s and no more: the unit may still be there", streams.hushed)
        link.skipMs = 6000
        assertTrue(editor.request(0x17)?.map != null)
        assertTrue("the unit has dropped the stream by now", streams.hushed)
    }

    @Test fun `a stream the unit dropped for its silence has no answer, and the session says the app was the silent one`() {
        val s = Session(unit, timeoutMs = 300, settleMs = 1, hushMs = 500).also { session = it }
        unit.dropsSilentMs = 400
        s.current()
        assertFalse(s.hushed)
        Thread.sleep(600)
        assertEquals(ProtocolException.Limit.SILENT, thrown<ProtocolException> { s.current() }.limit)
        assertTrue(s.hushed)
    }

    // --- the whole-preset write and its guard

    @Test fun `a whole preset the unit keeps is written once, read before and read back once`() {
        val s = open()
        s.write(FakeUnit.sample())
        assertEquals(listOf(0x16, 0x15, 0x16), unit.commands())
        assertEquals(0, s.rewrites)
        assertArrayEquals(FakeUnit.sample().encode(), unit.buffer.encode())
    }

    @Test fun `the preset travels as a string of 16 or 32 bit length, never as a bin`() {
        open().write(FakeUnit.sample())
        val blob = unit.calls.first { it.command == 0x15 }.params.map!![0x6e]
        assertTrue(blob is Mp.Str && (blob.format == 0xda || blob.format == 0xdb))
    }

    @Test fun `a whole preset accepted and dropped is sent once more, and kept`() {
        unit.dropWrites = 1
        val s = open()
        s.write(FakeUnit.sample())
        assertEquals(2, writes())
        assertEquals(1, s.rewrites)
        assertEquals(FakeUnit.sample().blocks, unit.buffer.blocks)
    }

    @Test fun `dropped twice it is not sent a third time, and the caller is told`() {
        unit.dropWrites = 5
        val s = open()
        val e = thrown<NotTakenException> { s.write(FakeUnit.sample()) }
        assertEquals(FakeUnit.sample().blocks.size, e.blocks)
        assertEquals(2, writes())
        assertTrue(unit.buffer.blocks.isEmpty())
    }

    @Test fun `a whole preset accepted while the unit keeps the one it had is told, and is not sent again`() {
        val s = open()
        s.select(7)
        val b = FakeUnit.sample().blocks.first()
        val cell = b.cell
        unit.ignoreWrites = 1
        thrown<NotAppliedException> { s.write(s.preset().withoutBlock(cell)) }
        assertEquals(1, writes())
        assertArrayEquals("the preset is the one before", FakeUnit.sample().encode(), unit.buffer.encode())
        // the same change, heard: no complaint
        s.write(s.preset().withoutBlock(cell))
        assertEquals(FakeUnit.sample().blocks.size - 1, unit.buffer.blocks.size)
    }

    @Test fun `each thing a write changes is noticed when the unit does not make it`() {
        val s = open()
        s.select(7)
        val p = FakeUnit.sample()
        val b = p.blocks.first { it.values.firstOrNull() is Mp.F32 }
        val cell = b.cell
        val split = p.routing(Preset.SPLIT)!!
        for ((what, sent) in mapOf("a value" to p.withValue(b.row, b.column, 0, Mp.F32((b.values[0] as Mp.F32).value + 0.1f)),
            "the split's kind" to p.withSplit(split.model + 1, split.values), "the split's place" to p.withRoutingPosition(Preset.SPLIT, p.routingPosition(Preset.SPLIT) + 1),
            "the input" to p.withInputSource(p.inputSource + 1), "a command" to p.withCommand(5, 18, listOf(1, 2, 3, 0)), "a controller" to p.withController(cell, 0, 2, Mp.F32(0.3f), Mp.F32(0.4f), b.values[0], "X"),
            "a footswitch" to p.withBypass(cell, if (p.bypassSwitch(cell) == 4) 3 else 4, "X", 0 to 0), "a snapshot's colour" to p.withSnapshotColour(0, p.snapshots[0].colour + 1), "every block" to FakeUnit.empty())) {
            unit.ignoreWrites = 1
            try { s.write(sent); fail("$what: not noticed") } catch (e: NotAppliedException) { }
        }
    }

    @Test fun `a preset that differs only in what the unit makes its own way is not taken for an ignored one`() {
        val s = open()
        s.select(7)
        for (sent in listOf(FakeUnit.sample(), FakeUnit.sample().withTempo(77f))) { unit.ignoreWrites = 1; s.write(sent) }
    }

    @Test fun `a restore over which the unit keeps the old preset saves nothing`() {
        unit.store(3, "Three", FakeUnit.empty())
        val s = open()
        s.select(7)
        unit.ignoreWrites = 1
        thrown<NotAppliedException> { s.restore(3, "Three", FakeUnit.empty().encode()) }
        assertTrue(unit.saves.isEmpty())
        assertTrue(unit.globalWrites.isEmpty())
    }

    @Test fun `the fake unit plays both firmwares, and the session tells them apart`() {
        val s = open()
        assertEquals(Firmware.Kind.STOCK, s.firmware().kind)
        unit.hxtra()
        assertEquals(Firmware.Kind.HXTRA_UNTOLD, s.firmware().kind)
        unit.extras = null
        assertEquals("by a setting of its own", Firmware.Kind.HXTRA_UNTOLD, s.firmware().kind)
        assertTrue(s.firmware().known)
    }

    @Test fun `an empty preset written is not taken for a dropped one`() {
        val s = open()
        s.select(7)
        s.write(FakeUnit.empty())
        assertEquals(1, writes())
    }

    // --- the way round More Blocks' refusal

    /** A preset with a pair in the first column, one in the third of the second row, something assigned to it, in series or not. */
    private fun rows(s: Session, vararg cells: Int, rows: Int = Preset.PARALLEL): Preset {
        unit.buffer = FakeUnit.empty()
        for (c in cells) s.setModel(c, 500 + c)
        val low = cells.last()
        val p = s.preset().withController(low, 0, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "V").withBypass(low, 2, "V", 0 to 0).withRoutingPosition(Preset.SPLIT, 1).withRoutingPosition(Preset.MERGE, if (rows == Preset.SERIAL) 9 else 7).withRows(rows)
        unit.buffer = p
        unit.calls.clear()
        return p
    }
    private fun guarded(older: Boolean = false) { for (c in Preset.ROW_A + Preset.ROW_B) unit.models[500 + c] = listOf(Mp.F32(0.5f)); unit.hxtra(moreBlocks = true); if (older) unit.guardsColumns = true }

    @Test fun `another preset goes over one that keeps the others out, in two writes`() {
        guarded(); val s = open()
        for (rows in listOf(Preset.PARALLEL, Preset.SERIAL)) for (sent in listOf(FakeUnit.sample(), FakeUnit.empty())) {
            rows(s, 1, 11, rows = rows)
            s.write(sent, whole = true)
            assertEquals(sent.blocks, unit.buffer.blocks); assertEquals(Preset.PARALLEL, unit.buffer.rows); assertEquals(3, writes()); assertTrue(unit.saves.isEmpty())
            assertEquals(sent.controllers, unit.buffer.controllers)
        }
    }

    @Test fun `a build that takes no preset at all over it is given room first, and one with no room keeps the preset`() {
        guarded(older = true); val s = open()
        rows(s, 1, 2, 11, 13)
        s.write(FakeUnit.empty())
        assertTrue(unit.buffer.blocks.isEmpty()); assertTrue(unit.commands().contains(0x2b))
        val full = rows(s, *(1..8).toList().toIntArray(), 11)
        thrown<NotAppliedException> { s.write(FakeUnit.empty()) }
        assertArrayEquals(full.encode(), unit.buffer.encode())
    }

    @Test fun `the rows go back in parallel with one block a column, and the blocks keep all that is theirs`() {
        for (older in listOf(false, true)) {
            guarded(older); val s = open()
            val was = rows(s, 1, 2, 13, 14, rows = Preset.SERIAL)
            val sent = was.runningRows(Preset.PARALLEL)
            s.write(sent)
            assertArrayEquals(sent.encode(), unit.buffer.encode())
            assertEquals(2, unit.buffer.bypassSwitch(14)); assertEquals(14, unit.buffer.controllers.single().cell)
        }
    }

    @Test fun `a block over another is taken out, and the one under it is where it was`() {
        for (older in listOf(false, true)) for (rows in listOf(Preset.PARALLEL, Preset.SERIAL)) {
            guarded(older); val s = open()
            if (rows == Preset.SERIAL && older) continue      // what is left is itself one that such a build takes from nobody
            val was = rows(s, 1, 2, 13, 11, rows = rows)
            s.write(was.withoutBlock(1))
            assertEquals(was.withoutBlock(1).blocks, unit.buffer.blocks); assertEquals(rows, unit.buffer.rows); assertEquals(11, unit.buffer.controllers.single().cell)
        }
    }

    @Test fun `the last block of the second row is taken out, and the split goes off with it`() {
        guarded(); val s = open()
        for (cells in listOf(intArrayOf(1, 13), intArrayOf(1, 11), intArrayOf(1, 2, 3, 4, 5, 6, 7, 11), intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 11))) {
            val was = rows(s, *cells); assertEquals(1, unit.buffer.routingPosition(Preset.SPLIT))
            s.write(was.withoutBlock(cells.last()))
            assertEquals(cells.dropLast(1), unit.buffer.blocks.map { it.cell }); assertEquals(0, unit.buffer.routingPosition(Preset.SPLIT))
            s.write(was, back = true)
            assertEquals(was.blocks, unit.buffer.blocks); assertEquals(1, unit.buffer.routingPosition(Preset.SPLIT))
        }
    }

    @Test fun `a block goes out of a preset with no cell free on the first row, and comes back`() {
        guarded(); val s = open()
        val was = rows(s, 1, 2, 3, 4, 5, 6, 7, 8, 13, 11)
        for (out in listOf(13, 4)) {
            s.write(was.withoutBlock(out)); assertEquals(was.blocks.map { it.cell } - out, unit.buffer.blocks.map { it.cell })
            assertEquals("what is assigned to the other is still there", 11, unit.buffer.controllers.single().cell)
            s.write(was, back = true); assertEquals(was.blocks, unit.buffer.blocks)
        }
    }

    /** hxpad issue 7, 27/12/2026: an HXtra without PR 505 takes no whole preset over rows in series, and undo of a moved block was refused. */
    @Test fun `a block moved in series goes back with what is assigned to it, where no whole preset is taken`() {
        guarded(older = true); val s = open()
        val was = rows(s, 1, 2, 13, 14, 11, rows = Preset.SERIAL)      // the last one has a footswitch and a pedal
        s.move(11, 15)
        val moved = s.preset()
        assertEquals(15, moved.controllers.single().cell)
        for (to in listOf(was, moved)) {
            s.write(to, back = true)
            assertEquals(to.blocks, unit.buffer.blocks); assertEquals(to.controllers, unit.buffer.controllers); assertEquals(to.switches, unit.buffer.switches)
            for (n in 0..2) assertEquals(to.heardStates(n), unit.buffer.heardStates(n))
        }
        assertTrue(unit.saves.isEmpty())
    }

    /** What the owner's unit did on 27/12/2026, an HXtra with nine snapshots and without PR 505, run from RAM: split 3 to 2, and it stayed there. */
    @Test fun `there the split a block took along goes back with it`() {
        guarded(older = true); val s = open()
        val was = rows(s, 1, 2, 13, 14, rows = Preset.SERIAL)
        s.write(was.withRoutingPosition(Preset.SPLIT, 3)); unit.guardsColumns = true
        assertEquals(3, unit.buffer.routingPosition(Preset.SPLIT)); val held = s.preset()
        s.move(2, 12)
        assertEquals(2, unit.buffer.routingPosition(Preset.SPLIT))
        s.write(held, back = true)
        assertEquals(3, unit.buffer.routingPosition(Preset.SPLIT)); assertEquals(held.blocks, unit.buffer.blocks)
    }

    @Test fun `there values and what is on go back, and another change is refused with the preset as it was`() {
        guarded(older = true); val s = open()
        val was = rows(s, 1, 2, 13, rows = Preset.SERIAL)
        s.setOn(2, false); s.setValue(1, 0, Mp.F32(0.75f)); s.move(2, 12)
        s.write(was, back = true)
        assertEquals(was.blocks, unit.buffer.blocks)
        val held = unit.buffer.encode()
        // a colour and a move in one step: the move alone would be half of it
        s.move(2, 12); val both = unit.buffer.encode()
        thrown<NotAppliedException> { s.write(was.withSnapshotColour(1, 3), back = true) }
        assertArrayEquals(both, unit.buffer.encode())
        s.write(was, back = true); assertArrayEquals(held, unit.buffer.encode())
    }

    @Test fun `a way round that is cut short puts the preset back`() {
        guarded(); val s = open()
        val was = rows(s, 1, 11)
        unit.takes = { p -> !(p.rows == Preset.PARALLEL && p.blocks.size == FakeUnit.sample().blocks.size) }      // the second of the two writes is dropped, twice
        thrown<NotAppliedException> { s.write(FakeUnit.sample(), whole = true) }
        assertArrayEquals(was.encode(), unit.buffer.encode())
    }

    // --- restore: load and save, with the document's own tempo

    private fun slow() = FakeUnit.sample().withTempo(87.5f)

    @Test fun `a restore saves the document under its own tempo and puts the unit's tempo back`() {
        unit.globals[FakeUnit.TEMPO] = Mp.F32(133f)
        val s = open()
        s.restore(40, "Back again", slow().encode())
        assertEquals(listOf(FakeUnit.TEMPO to Mp.F32(87.5f), FakeUnit.TEMPO to Mp.F32(133f)), unit.globalWrites.toList())
        assertEquals(Mp.F32(133f), unit.globals[FakeUnit.TEMPO])
        val saved = Preset.decode(unit.stored[40]!!)
        assertEquals(87.5f, saved.tempo)
        assertEquals(slow().blocks, saved.blocks)
        assertEquals("Back again", unit.names[40])
        // the order: the buffer looked at, the snapshot banks asked, read again, written and read back, the tempo given, the
        // save, the tempo put back
        assertEquals(listOf(0x18, 0x16, 0x65, 0x16, 0x15, 0x16, 0x19, 0x47, 0x19), unit.commands().filter { it != 0x17 })
        assertTrue(unit.commands(FakeUnit.LIBRARIAN).isEmpty())
    }

    @Test fun `a restore over a loaded preset with snapshots 4 to 6 does not leave them in the restored one`() {
        unit.moreSnapshots = true; unit.secondBank = true
        val s = open()
        s.snapBanks(); s.selectSnapshot(4)
        val here = s.current().preset
        s.restore(here, "Plain", FakeUnit.sample().encode())
        assertEquals(here, s.current().preset); assertEquals(false, s.snapBanks()!!.second)
        s.select(here + 1); s.select(here)
        assertEquals("nor in what was stored", false, s.snapBanks()!!.second)
    }

    @Test fun `a preset that takes no other over it does not keep the rest of a restore out`() {
        val s = open()
        val sample = FakeUnit.sample()
        s.setModel(1, 500); s.setModel(11, 501)
        val shared = s.preset()
        assertTrue(shared.keepsOthersOut); assertFalse(shared.withoutBlock(1).keepsOthersOut)
        unit.guardsColumns = true
        s.restore(3, "Shared", shared.encode())
        s.restore(4, "Next", sample.encode())
        assertEquals(shared.blocks, Preset.decode(unit.stored[3]!!).blocks)
        assertEquals(sample.blocks, Preset.decode(unit.stored[4]!!).blocks)
        assertEquals(listOf(3, 4), unit.saves.map { it.first })
    }

    @Test fun `a restore whose preset the unit drops saves nothing and leaves the tempo alone`() {
        unit.dropWrites = 5
        unit.store(40, "Mine", FakeUnit.sample())
        val s = open()
        thrown<NotTakenException> { s.restore(40, "Mine", slow().encode()) }
        assertTrue(unit.saves.isEmpty())
        assertTrue(unit.globalWrites.isEmpty())
        assertArrayEquals(FakeUnit.sample().encode(), unit.stored[40])
    }

    @Test fun `a restore dropped once goes through on the second write`() {
        unit.dropWrites = 1
        open().restore(40, "Mine", slow().encode())
        assertEquals(slow().blocks, Preset.decode(unit.stored[40]!!).blocks)
    }

    @Test fun `the tempo is put back when the save is refused`() {
        unit.globals[FakeUnit.TEMPO] = Mp.F32(133f)
        unit.refuse[FakeUnit.EDITOR to 0x47] = 2L to -5L
        thrown<RefusedException> { open().restore(40, "Mine", slow().encode()) }
        assertEquals(Mp.F32(133f), unit.globals[FakeUnit.TEMPO])
        assertNull(unit.stored[40])
    }

    @Test fun `a save's name is cut to the unit's sixteen characters`() {
        val s = open()
        s.save(3, "A name much longer than the unit takes")
        assertEquals("A name much long", unit.names[3])
    }

    @Test fun `a save the unit only acknowledges is still a save`() {
        unit.savePending = true
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, pendingMs = 400).also { session = it }
        s.write(FakeUnit.sample())
        s.save(3, "Kept")
        assertEquals("Kept", unit.names[3])
        assertEquals(Session.Current(0, 3, "Kept"), s.current())      // and the session reads on after it
    }

    @Test fun `a save's last answer that comes late is not taken for the answer to the next command`() {
        unit.savePending = true
        unit.saveEndsAfterMs = 600           // after what this session waits for it
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, pendingMs = 400).also { session = it }
        s.write(FakeUnit.sample())
        s.save(3, "Kept")
        Thread.sleep(400)
        assertEquals(Session.Current(0, 3, "Kept"), s.current())
        assertEquals(FakeUnit.sample().blocks, s.preset().blocks)
        assertEquals(unit.globals[FakeUnit.TEMPO], s.global(FakeUnit.TEMPO))
    }

    @Test fun `a save refused after its acknowledgement is told as refused, at whatever moment that comes`() {
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, endMs = 3000, pendingMs = 400).also { session = it }
        s.write(FakeUnit.sample())
        unit.savePending = true
        unit.saveFails = 2L to -28L
        for (after in listOf(100L, 700L)) {        // while it is waited for, and after that
            unit.saveEndsAfterMs = after
            val e = thrown<RefusedException> { s.save(3, "Lost") }
            assertEquals(0x47, e.command); assertEquals(-28L, e.error)
        }
        assertNull(unit.stored[3])
        assertEquals("asked once each time", 2, unit.commands().count { it == 0x47 })
        assertEquals(Session.Current(0, 0, "New Preset"), s.current())
    }

    @Test fun `a save that never ends and is not in its slot is not taken for done`() {
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, endMs = 1000, pendingMs = 400).also { session = it }
        s.write(FakeUnit.sample())
        unit.savePending = true
        unit.saveFails = 2L to -28L
        thrown<ProtocolException> { s.save(3, "Lost") }
        // over a slot that already holds the same preset, its name tells
        unit.store(9, "Old name", s.preset())
        thrown<ProtocolException> { s.save(9, "New name") }
        assertEquals("Old name", unit.names[9])
        assertEquals("never sent again", 2, unit.commands().count { it == 0x47 })
        assertTrue("nothing new is written", unit.commands(FakeUnit.LIBRARIAN).all { it == 0x04 || it == 0x01 })
    }

    @Test fun `the tempo is put back when a save does not end`() {
        unit.globals[FakeUnit.TEMPO] = Mp.F32(133f)
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, endMs = 500, pendingMs = 400).also { session = it }
        unit.savePending = true
        unit.saveFails = 2L to -28L
        thrown<ProtocolException> { s.restore(40, "Back again", FakeUnit.sample().encode()) }
        assertEquals(Mp.F32(133f), unit.globals[FakeUnit.TEMPO])
    }

    @Test fun `a rename that is only acknowledged and does not show is not taken for done`() {
        unit.renamePending = true
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, endMs = 500, pendingMs = 400).also { session = it }
        thrown<ProtocolException> { s.rename(7, "Renamed") }
        assertEquals("Sample", unit.names[7])
    }

    @Test fun `a unit that is gone while a session closes leaves its link closed`() {
        var gone = false
        var closed = false
        val link = object : Link by unit {
            override fun read(timeoutMs: Int): ByteArray { if (gone) throw ProtocolException("the unit is gone"); return unit.read(timeoutMs) }
            override fun close() { closed = true; unit.close() }
        }
        val s = Session(link, timeoutMs = 3000, settleMs = 1)
        gone = true
        s.close()
        assertTrue(closed)
    }

    @Test fun `a stored preset is renamed by the librarian without being loaded`() {
        val s = open()
        s.rename(7, "Renamed")
        assertEquals("Renamed", unit.names[7])
        assertEquals(0, unit.current)
        assertFalse(0x14 in unit.commands())
    }

    // --- blocks and values, live

    @Test fun `a model in a free cell makes a block, a value and its on and off follow`() {
        val s = open()
        s.setModel(3, 500)
        s.setValue(3, 1, Mp.F32(0.75f))
        s.setOn(3, false)
        val b = s.preset().blocks.single()
        assertEquals(listOf(0, 2, 500, -1), listOf(b.row, b.column, b.model, b.secondModel))
        assertEquals(Mp.F32(0.75f), b.values[1])
        assertFalse(b.on)
    }

    @Test fun `a value of another type than the unit holds is refused and nothing changes`() {
        val s = open()
        s.setModel(3, 500)
        val e = thrown<RefusedException> { s.setValue(3, 1, Mp.Int(1)) }
        assertEquals(-3L, e.error)
        assertEquals(Mp.F32(0.25f), s.preset().blocks.single().values[1])
    }

    @Test fun `an amp takes a cab and a value of the cab goes to the second model`() {
        val s = open()
        s.setModel(1, 500, 501)
        s.setValue(1, 0, Mp.F32(0.5f), part = 1)
        val b = s.preset().blocks.single()
        assertEquals(501, b.secondModel)
        assertEquals(listOf(Mp.F32(0.5f), Mp.Int(1)), b.second)
        assertEquals(Mp.F32(0.5f), b.values[0])
    }

    @Test fun `a block moves to a free cell of the other row`() {
        val s = open()
        s.setModel(2, 500)
        s.move(2, 14)
        assertEquals(listOf(1 to 3), s.preset().blocks.map { it.row to it.column })
    }

    @Test fun `a ninth block is refused by a unit that takes eight`() {
        val s = open()
        for (c in 1..8) s.setModel(c, 500)
        thrown<RefusedException> { s.setModel(11, 500) }
        unit.maxBlocks = 16
        s.setModel(11, 500)
        assertEquals(9, s.preset().blocks.size)
    }

    // --- what the unit makes by its own commands

    @Test fun `a command is sent as its type and seven numbers, and read back from the preset`() {
        val s = open()
        s.setCommand(6, 3, listOf(1, 2))
        val p = unit.calls.first { it.command == 0x31 }.params.map!!
        assertEquals(6L, p[0x18]?.long); assertEquals(3L, p[0x4d]?.long)
        assertEquals(listOf(3L, 1L, 2L, 0L, 0L, 0L, 0L), p[0x4e]?.list?.map { it.long })
        assertEquals(Preset.Command(6, 3, listOf(1, 2, 0, 0, 0, 0)), s.preset().commands[6])
        s.setCommand(6, 0, emptyList())
        assertEquals(0, s.preset().commands[6].type)
    }

    @Test fun `a block's on and off goes to a MIDI CC and comes away from it`() {
        val s = open()
        s.setModel(1, 500)
        s.setBypassCc(1, 21)
        assertEquals(listOf(true to 21), s.preset().controllers.filter { it.cell == 1 }.map { it.bypass to it.number })
        val p = unit.calls.last { it.command == 0x3f }.params.map!!
        assertEquals(listOf(1L, 8L, 21L), listOf(p[0x62]?.long, p[0x4a]?.long, p[0x47]?.long))
        s.setBypassCc(1, 0)
        assertEquals(0L, unit.calls.last { it.command == 0x3f }.params.map!![0x4a]?.long)
        assertTrue(s.preset().controllers.none { it.cell == 1 })
    }

    @Test fun `a value goes to a MIDI CC by the unit's own command`() {
        val s = open()
        s.setModel(1, 500)
        s.assignController(1, 1, Preset.MIDI_CC, 11)
        val c = s.preset().controllers.single()
        assertEquals(listOf(Preset.MIDI_CC, 1, 1, 11), listOf(c.source, c.cell, c.param, c.number))
        assertFalse(c.bypass)
        s.assignController(1, 1, 0)
        assertTrue(s.preset().controllers.isEmpty())
    }

    @Test fun `snapshots are recalled, named, copied and pasted by the unit`() {
        val s = open()
        s.setModel(1, 500)
        s.recallSnapshot(1)
        s.setOn(1, false)
        s.renameSnapshot(1, "A name too long")
        s.recallSnapshot(0)
        assertTrue(s.preset().blocks.single().on)
        s.copySnapshot()
        s.recallSnapshot(1)
        assertFalse(s.preset().blocks.single().on)
        assertEquals("A name too", s.preset().snapshots[1].name)
        s.pasteSnapshot()
        assertTrue(s.preset().blocks.single().on)
    }

    // --- Global Settings

    @Test fun `a setting the unit does not have reads as none, and one it has is written in its type`() {
        unit.globals[30] = Mp.Int(2, 0xcc)
        val s = open()
        assertNull(s.global(99))
        assertEquals(Mp.Int(2, 0xcc), s.global(30))
        s.setGlobal(30, Mp.Int(1, 0xcc))
        assertEquals(Mp.Int(1, 0xcc), unit.globals[30])
        thrown<RefusedException> { s.setGlobal(30, Mp.F32(1f)) }
        thrown<RefusedException> { s.setGlobal(99, Mp.Int(1)) }
    }

    // --- a customised firmware's own commands

    @Test fun `a stock firmware has no build info and no extras, and the session goes on`() {
        val s = open()
        assertNull(s.buildInfo())
        assertNull(s.extras())
        assertEquals(0, s.current().preset)
    }

    @Test fun `a customised firmware tells what it has and what it measures`() {
        unit.buildInfo = Mp.map(0L to Mp.Int(1), 1L to Mp.Arr(listOf(Mp.Str("more_blocks\u0000"), Mp.Str("edit_keep\u0000"))), 2L to Mp.Int(2), 3L to Mp.map())
        unit.extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(7), 2L to Mp.Int(84), 3L to Mp.F32(0.5f), 4L to Mp.F32(0.25f), 5L to Mp.Int(40))
        val s = open()
        val info = s.buildInfo()!!
        assertEquals(listOf("more_blocks", "edit_keep"), info.features)
        assertEquals(2, info.namSlots)
        assertEquals(Session.Extras(1, 84, 0.5f, 0.25f, 40, true), s.extras())
    }

    @Test fun `what the unit runs comes with the answers that say it, each asked once`() {
        val s = open()
        val stock = s.running()
        assertNull(stock.build); assertNull(stock.extras)
        assertEquals(Firmware.Kind.STOCK, stock.firmware.kind)
        unit.hxtra(); unit.calls.clear()
        val told = s.running()
        assertEquals(1, told.extras?.version)
        assertEquals(Firmware.Kind.HXTRA_UNTOLD, told.firmware.kind)
        assertEquals("the banks are asked of a build that does not say what it has, before the edit buffer", listOf(0x50, 0x36, 0x65, 0x16), unit.commands())
        assertNull(told.banks)
    }

    // --- HXtra's More Snapshots

    @Test fun `a snapshot of the second bank is read as it plays, edited there, and written by way of the first`() {
        unit.buffer = FakeUnit.snapshotSample(); unit.hxtra(); unit.moreSnapshots = true; unit.secondBank = true; unit.secondNames[1] = "Solo"
        val s = open()
        val runs = s.running()
        assertEquals(Session.SnapBanks(true, 0, 0, runs.banks!!.names), runs.banks)
        assertEquals("Solo", runs.banks!!.names[4])
        s.preset(); assertEquals("in the first bank a read is a read", 0, unit.flips)
        // snapshot 5: the second bank
        assertEquals(4, s.selectSnapshot(4)!!.current); assertTrue(s.banks!!.other)
        val b = unit.buffer.blocks.first { it.values.firstOrNull() is Mp.F32 }
        fun held() = unit.buffer.blocks.first { it.cell == b.cell }
        // a block turned off and a knob moved are that snapshot's own: the first bank's document stays as it was
        s.setOn(b.cell, !b.on); s.setValue(b.cell, 0, Mp.F32(0.25f))
        assertEquals(b.on, held().on); assertEquals(b.values[0], held().values[0])
        assertEquals(!b.on, unit.secondOn[1 to b.cell]); assertEquals(Mp.F32(0.25f), unit.secondValues[Triple(1, b.cell, 0)])
        // the plain read is the first bank's, heard once; asked as it plays, it comes with what the unit says on its way back
        assertEquals(b.on, s.preset().blocks.first { it.cell == b.cell }.on); assertEquals(1, unit.flips)
        val played = s.preset(asPlayed = true).blocks.first { it.cell == b.cell }
        assertEquals(!b.on, played.on); assertEquals(Mp.F32(0.25f), played.values[0])
        // a whole write goes with the first bank's document, keeps the second bank, and comes back to the snapshot that played
        val other = unit.buffer.blocks.first { it.cell != b.cell }.cell
        s.write(s.preset().withoutBlock(other))
        assertTrue(unit.buffer.blocks.none { it.cell == other })
        assertEquals(4, s.banks!!.current); assertEquals(1, unit.liveBank)
        assertEquals(!b.on, s.preset(asPlayed = true).blocks.first { it.cell == b.cell }.on)
        // a name of the six goes by the firmware's own command
        s.renameSnapshot(5, "Outro"); assertEquals("Outro", unit.secondNames[2]); assertEquals("Outro", s.banks!!.names[5])
        // back in the first bank the block is as that bank has it
        assertEquals(1, s.selectSnapshot(1)!!.current)
        assertEquals(held().on, s.preset(asPlayed = true).blocks.first { it.cell == b.cell }.on)
    }

    @Test fun `with Snapshot Edits on Discard a read and a write do not lose what was changed in a snapshot of the second bank`() {
        unit.buffer = FakeUnit.snapshotSample(); unit.hxtra(); unit.moreSnapshots = true; unit.secondBank = true; unit.globals[73] = Mp.Int(1)
        val s = open(); s.running()
        s.selectSnapshot(4)
        val b = unit.buffer.blocks.first { it.values.firstOrNull() is Mp.F32 }
        s.setOn(b.cell, !b.on); s.setValue(b.cell, 0, Mp.F32(0.25f))
        // the unit drops them at the read's recall of the first bank: they are sent again, and the document has them
        val played = s.preset(asPlayed = true).blocks.first { it.cell == b.cell }
        assertEquals(!b.on, played.on); assertEquals(Mp.F32(0.25f), played.values[0])
        assertEquals(!b.on, unit.secondOn[1 to b.cell]); assertEquals(Mp.F32(0.25f), unit.secondValues[Triple(1, b.cell, 0)])
        s.write(s.preset())
        assertEquals(4, s.banks!!.current)
        assertEquals(!b.on, unit.secondOn[1 to b.cell]); assertEquals(Mp.F32(0.25f), unit.secondValues[Triple(1, b.cell, 0)])
        // another snapshot is the player's own leaving: nothing is sent after it
        s.selectSnapshot(5); s.preset(asPlayed = true); s.selectSnapshot(4)
        assertNull(unit.secondOn[1 to b.cell])
    }

    @Test fun `the save goes out while a snapshot of the second bank plays, and the slot keeps the six`() {
        unit.buffer = FakeUnit.snapshotSample(); unit.hxtra(); unit.moreSnapshots = true; unit.secondBank = true
        val s = open(); s.running()
        s.selectSnapshot(4)
        val b = unit.buffer.blocks.first { it.values.firstOrNull() is Mp.F32 }
        s.setValue(b.cell, 0, Mp.F32(0.25f))
        s.save(9, "Six")
        assertEquals(listOf(9 to "Six"), unit.saves.map { it.first to it.second })
        s.select(3); s.select(9)
        s.selectSnapshot(4)
        assertEquals(Mp.F32(0.25f), s.preset(asPlayed = true).blocks.first { it.cell == b.cell }.values[0])
    }

    @Test fun `another preset starts in its first bank`() {
        unit.buffer = FakeUnit.sample(); unit.moreSnapshots = true; unit.secondBank = true
        val s = open()
        s.running(); s.selectSnapshot(3)
        assertTrue(s.banks!!.other)
        s.select(5)
        assertFalse(s.banks!!.other); s.preset(); assertEquals(0, unit.flips)
    }

    @Test fun `a firmware without the banks is asked once and nothing is held back`() {
        val s = open()
        assertNull(s.running().banks); assertNull(s.banks)
        unit.calls.clear(); s.select(3); s.preset()
        assertFalse(0x65 in unit.commands())
    }

    @Test fun `a build that says what it has and does not name the banks is not asked`() {
        unit.hxtra(); unit.buildInfo = Mp.map(0L to Mp.Int(1), 1L to Mp.Arr(listOf(Mp.Str("fx_gate\u0000".toByteArray(), 0xa8))), 2L to Mp.Int(1), 3L to Mp.map())
        val s = open()
        s.running()
        assertFalse(0x65 in unit.commands())
    }

    @Test fun `extras without the load or the peaks say so`() {
        unit.extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(0), 2L to Mp.Int(84), 3L to Mp.F32(0.5f), 4L to Mp.F32(0.25f), 5L to Mp.Int(40))
        assertEquals(Session.Extras(1, null, null, null, 40, false), open().extras())
    }

    // --- IRs

    private fun ramp() = java.nio.ByteBuffer.allocate(4 * 2048).order(java.nio.ByteOrder.LITTLE_ENDIAN).also { b -> repeat(2048) { b.putFloat(it / 4096f) } }.array()

    @Test fun `an IR is sent inside a transfer, with its sum, and is listed`() {
        val s = open()
        s.sendIr(4, "  my ir  ", ramp())
        assertEquals(listOf(Session.Ir(4, "my ir")), s.irs())
        assertArrayEquals(ramp(), unit.irs[4]!!.second)
        val l = unit.commands(FakeUnit.LIBRARIAN)
        assertTrue(l.indexOf(0xff) < l.indexOf(0x09) && l.indexOf(0x09) < l.lastIndexOf(0xfe))
        assertEquals(3L, unit.calls.first { it.command == 0x09 }.params.map!![0x73]?.long)
    }

    @Test fun `an IR of another length is not sent at all`() {
        val s = open()
        thrown<ProtocolException> { s.sendIr(4, "short", ByteArray(4 * 100)) }
        assertTrue(unit.commands(FakeUnit.LIBRARIAN).isEmpty())
    }

    @Test fun `an IR over one of the same name takes the old one out first`() {
        unit.irs[4] = "my ir" to ByteArray(4 * 2048)
        val s = open()
        s.sendIr(4, "my ir", ramp())
        val l = unit.commands(FakeUnit.LIBRARIAN)
        assertTrue(l.indexOf(0x0f) in 0 until l.indexOf(0x09))
        assertArrayEquals(ramp(), unit.irs[4]!!.second)
    }

    @Test fun `an IR operation that is refused still ends its transfer, and the refusal is what is told`() {
        unit.irs[2] = "old" to ByteArray(4 * 2048)
        val s = open()
        for ((command, operation) in listOf<Pair<Int, () -> Unit>>(0x09 to { s.sendIr(4, "my ir", ramp()) }, 0x0a to { s.renameIr(2, "new") }, 0x0f to { s.deleteIr(2) }, 0x0b to { s.readIr(2) })) {
            unit.refuse[FakeUnit.LIBRARIAN to command] = 2L to -7L
            unit.calls.clear()
            val e = thrown<RefusedException> { operation() }
            assertEquals(command, e.command); assertEquals(-7L, e.error)
            assertEquals("the last thing said is END", 0xfe, unit.commands(FakeUnit.LIBRARIAN).last())
            unit.refuse.clear()
        }
        // an END that fails too does not hide why; a BEGIN whose answer is a refusal may have begun all the same
        unit.refuse[FakeUnit.LIBRARIAN to 0xff] = 2L to -7L
        unit.refuse[FakeUnit.LIBRARIAN to 0xfe] = 2L to -9L
        assertEquals(0xff, thrown<RefusedException> { s.deleteIr(2) }.command)
        assertEquals(0xfe, unit.commands(FakeUnit.LIBRARIAN).last())
        unit.refuse.clear()
        assertEquals("the session goes on", listOf(Session.Ir(2, "old")), s.irs())
    }

    @Test fun `an IR the unit keeps is not told as deleted, and nothing is sent over it`() {
        unit.irs[4] = "my ir" to ByteArray(4 * 2048)
        unit.keepsIrs = true
        val s = Session(unit, timeoutMs = 3000, settleMs = 1, goneMs = 600).also { session = it }
        thrown<ProtocolException> { s.deleteIr(4) }
        thrown<ProtocolException> { s.sendIr(4, "my ir", ramp()) }
        assertFalse(0x09 in unit.commands(FakeUnit.LIBRARIAN))
    }

    @Test fun `an IR is renamed and deleted inside a transfer`() {
        unit.irs[2] = "old" to ByteArray(4 * 2048)
        val s = open()
        s.renameIr(2, "new name")
        assertEquals("new name", unit.irs[2]!!.first)
        s.deleteIr(2)
        assertTrue(s.irs().isEmpty())
        assertNotNull(unit.calls.firstOrNull { it.command == 0xfe })
    }

    @Test fun `a session through the bridge reads and writes the unit as one on the cable does`() {
        val code = PairingCode.random()
        val server = BridgeServer(code, { unit }, { })
        try {
            val port = server.listen(listOf(java.net.InetAddress.getLoopbackAddress()), 0)
            val s = Session(NetLink("127.0.0.1", port, code, "test"), timeoutMs = 3000, settleMs = 20).also { session = it }
            assertEquals("Sample", s.select(7).name)
            s.write(FakeUnit.sample().withTempo(99f))
            assertEquals(99f, unit.buffer.tempo)
            assertEquals(126, s.presetNames().size)
            s.close(); session = null
            val end = System.currentTimeMillis() + 5000         // the bridge lets the unit go once the app has left
            while (!unit.closed && System.currentTimeMillis() < end) Thread.sleep(10)
            assertTrue(unit.closed)
        } finally { server.close() }
    }

    @Test fun `a knob turned on the unit is heard on the notify stream`() {
        val s = open()
        assertTrue(s.notifications(50).isEmpty())
        unit.tell()
        assertEquals(1, s.notifications(200).size)
    }

    @Test fun `a session for a real unit gives it its time, whatever it says meanwhile`() {
        val s = Session(unit).also { session = it }          // as the app opens one: nothing is made short
        val late = kotlin.concurrent.thread { Thread.sleep(120); unit.tell(); Thread.sleep(120); unit.tell() }
        val from = System.nanoTime()
        assertEquals("silence is no end", 2, s.notifications(1500).size)      // far longer than the two take: a busy computer is late by hundreds of ms
        assertTrue((System.nanoTime() - from) / 1_000_000 >= 1499); late.join()
    }

    @Test fun `a long restore of presets with snapshots 4 to 6 does not read the whole unit again for each`() {
        unit.hxtra(); unit.moreSnapshots = true
        val p = unit.six(FakeUnit.snapshotSample())
        for (free in listOf(100, -1)) {
            for (n in 0 until 126) unit.store(n, "P$n", if (n == free) FakeUnit.sample() else p)
            val s = open(); s.running(); s.select(3); unit.calls.clear()
            for (n in 10 until 30) s.restore(n, "R$n", p.encode())
            val reads = unit.commands(FakeUnit.LIBRARIAN).count { it == 0x04 }
            assertTrue("$reads reads for 20 presets, the free one $free", reads <= 126 * 2 + 3 * 20)
            assertEquals(20, unit.saves.size); unit.saves.clear()
            for (n in 10 until 30) assertNotNull(Preset.decode(unit.stored[n]!!).secondBank)
            s.close(); unit.again()
        }
    }

    /** hxpad issue 7, 27/12/2026 (kazt81): asked to save after a snapshot alone, with an empty preset too. Tempo Select: settings.json, 14, "Global" is 2. */
    @Test fun `a snapshot recalled is no edit, with one tempo for every preset too, and an edit beside it is`() {
        for (sent in listOf(FakeUnit.sample(), FakeUnit.empty())) for (select in 0..2) {
            unit.globals[14] = Mp.Int(select.toLong()); unit.globals[16] = Mp.F32(120f); unit.buffer = sent; val s = open(); s.save(7, "R"); s.select(7)
            for (n in listOf(1, 0)) { s.recallSnapshot(n); assertEquals("$select", null, s.overSlot()) }
            unit.globals[16] = Mp.F32(97f)      // what runs is not what the preset has
            assertEquals("$select", if (select == 2) null else "the tempo that runs", s.overSlot())
            if (sent.blocks.isEmpty()) continue
            val b = s.preset().blocks.first { it.values.firstOrNull() is Mp.F32 }
            s.setValue(b.cell, 0, Mp.F32(0.123f)); assertFalse(s.onlyRecalled())
        }
    }

    /** hxpad issue 7, 29/12/2026 (kazt81): a build that adds knobs after a model's own, over presets saved without them. */
    @Test fun `the knobs a firmware adds to a preset saved without them are no edit, and one of them turned is`() {
        val sent = FakeUnit.sample(); val b = sent.blocks.first(); val at = b.values.size
        unit.globals[14] = Mp.Int(2); unit.globals[16] = Mp.F32(120f); unit.buffer = sent; val s = open(); s.save(7, "R")
        unit.tails = mapOf(b.model to listOf(Mp.F32(19.9f), Mp.Int(0))); unit.endsTail = listOf(Mp.F32(0f), Mp.F32(-120f)); s.select(7)
        val loaded = s.preset(); assertEquals(at + 2, loaded.blocks.first { it.cell == b.cell }.values.size); assertEquals(4, loaded.pathValues(9).size)
        for (n in listOf(1, 0)) { s.recallSnapshot(n); assertEquals(null, s.overSlot(loaded = loaded)); assertFalse("with nothing to know them by", s.onlyRecalled()) }
        s.setValue(b.cell, at, Mp.F32(300f)); assertEquals("a value at cell ${b.cell}", s.overSlot(loaded = loaded))
        s.setValue(b.cell, at, Mp.F32(19.9f)); assertTrue(s.onlyRecalled(loaded = loaded))
        s.setValue(9, 3, Mp.F32(-6f)); assertEquals("a value at cell 9", s.overSlot(loaded = loaded))
    }

    /** [p] with a block's on/off on a pedal, as the unit keeps one: an entry with a number, and nothing in the snapshots. */
    private fun onByPedal(p: Preset, cell: Int): Preset {
        val lists = p.sections[4] as Mp.Arr
        val e = Mp.map(0L to Mp.Int(p.controllers.size.toLong()), 1L to Mp.map(0L to Mp.Int(1), 1L to Mp.Int(4), 2L to Mp.Bool(false), 3L to Mp.Bool(true), 4L to Mp.Int(2), 5L to Mp.Int(cell.toLong()),
            6L to Mp.map(28L to Mp.Int(0), 29L to Mp.Int(0), 41L to Mp.Bool(false)), 7L to Mp.Int(0), 13L to Mp.Bool(false)))
        return Preset(p.magic, p.sections.with(4, lists.copy(items = lists.items.mapIndexed { i, l -> if (i == 1) Mp.Arr(l.list.orEmpty() + e) else l })))
    }
    private fun Preset.row(n: Int) = sections[10]!!.map!![10]!!.list!![n].map!![2]!!.list!!.map { it.list!![1].long!!.toInt() }.takeWhile { it != 64 }
    private fun Preset.counted() = sections[10]!!.map!![8]!!.long!!.toInt()

    /** hxpad issue 7, 30/12/2026 (kazt81), and the same on the owner's unit: an on/off by a pedal has a number and no place in the snapshots, so the values after it stand one place before their number. */
    @Test fun `a value after an on and off by a pedal is found, changed and taken away in every snapshot`() {
        val first = FakeUnit.sample().let { p -> p.controllers.filter { !it.bypass }.fold(p) { q, c -> q.withController(c.cell, c.param, 0, c.min, c.max, c.min, "", c.part) } }
        val (b, c) = first.blocks.filter { it.values.firstOrNull() is Mp.F32 }.let { it[0] to it[1] }
        val zero = Mp.F32(0f); val one = Mp.F32(1f)
        val made = onByPedal(first, b.cell).withController(c.cell, 0, 9, zero, one, zero, "").withController(9, 0, 5, zero, Mp.F32(3f), zero, "")
        assertEquals(listOf(1, 2), made.controllers.filter { !it.bypass }.map { it.index }.sorted())
        for (n in 0..2) assertEquals("as the unit has them, one after another", listOf(1, 2), made.row(n)); assertEquals(2, made.counted())
        val values = (0..2).fold(made) { p, n -> p.withSnapshotValid(n, true).withSnapshotValue(n, 1, Mp.F32(0.1f + n / 10f)).withSnapshotValue(n, 2, Mp.F32(n.toFloat()), n == 2) }
        for (n in 0..2) { assertEquals(Mp.F32(0.1f + n / 10f) to false, values.snapshotValue(n, 1)); assertEquals(Mp.F32(n.toFloat()) to (n == 2), values.snapshotValue(n, 2)); assertNull(values.snapshotValue(n, 0)) }
        val s = open(); s.write(values.withValue(c.row, c.column, 0, Mp.F32(0.1f)).withPathValue(9, 0, Mp.F32(0f)))      // what plays, as its snapshot has it
        for (n in listOf(1, 2, 0)) { s.recallSnapshot(n); assertEquals(listOf(0.1f + n / 10f, n.toFloat()), s.preset().let { p -> listOf(p.pathValues(c.cell)[0], p.pathValues(9)[0]).map { (it as Mp.F32).value } }) }
        // the on/off taken away takes no value along, and a value taken away leaves the other its own
        val free = s.preset().let { p -> p.without(p.controllers.first { it.bypass && it.cell == b.cell }) }
        assertEquals(2, free.counted()); for (n in 0..2) { assertEquals(listOf(0, 1), free.row(n)); assertEquals(Mp.F32(0.1f + n / 10f), free.snapshotValue(n, 0)?.first); assertEquals(Mp.F32(n.toFloat()), free.snapshotValue(n, 1)?.first) }
        val less = s.preset().withController(c.cell, 0, 0, zero, one, zero, "")
        assertEquals(1, less.counted()); for (n in 0..2) { assertEquals(listOf(1), less.row(n)); assertEquals(Mp.F32(n.toFloat()), less.snapshotValue(n, 1)?.first) }
        s.write(less); for (n in listOf(1, 2, 0)) { s.recallSnapshot(n); assertEquals(Mp.F32(n.toFloat()), s.preset().pathValues(9)[0]) }
    }

    @Test fun `a preset that opens in another snapshot, with a value after an on and off by a pedal, is told from an edit`() {
        val first = FakeUnit.sample(); val b = first.blocks.first { it.values.firstOrNull() is Mp.F32 }
        var p = onByPedal(first, b.cell).withController(9, 0, 5, Mp.F32(0f), Mp.F32(3f), Mp.F32(0f), "")
        val at = p.controllers.first { it.cell == 9 && it.param == 0 }.index
        for (n in 0..2) p = p.withSnapshotValid(n, true).withSnapshotValue(n, at, Mp.F32(if (n == 2) 3f else 0f))
        // it opens in snapshot 2, and plays what that one has
        p = p.blocks.fold(p) { q, x -> q.withOn(x.cell, p.snapshotStates(1)[x.cell]) }
        p = p.controllers.fold(p) { q, c -> val v = p.snapshotValue(1, c.index)?.first; val x = p.blocks.firstOrNull { it.cell == c.cell }
            if (v == null || c.source in 1..2) q else if (x != null) q.withValue(x.row, x.column, c.param, v, c.part) else q.withPathValue(c.cell, c.param, v) }
        unit.globals[14] = Mp.Int(2); val s = open(); unit.store(7, "R", with(unit) { p.withPathValue(9, 0, Mp.F32(0f)).withSnapshotNow(1) }); s.select(7); assertEquals(1, s.preset().snapshot)
        for (n in listOf(2, 0, 1)) { s.recallSnapshot(n); assertEquals("snapshot ${n + 1}", null, s.overSlot()) }
        s.setValue(9, 0, Mp.F32(-7f)); assertEquals("a value at cell 9", s.overSlot())
    }

    /** A document an HXpad before this one wrote: a place left free, one counted too many. The unit recalls none of its snapshots; the next write puts it right. */
    @Test fun `a preset with a place left free among its values is put right by the next write`() {
        val first = FakeUnit.sample(); val b = first.blocks.first { it.values.firstOrNull() is Mp.F32 }
        val good = onByPedal(first, b.cell).withController(9, 0, 9, Mp.F32(0f), Mp.F32(3f), Mp.F32(1f), "")
        val s10 = good.sections[10]!!.map!!; val snaps = s10[10] as Mp.Arr; val count = good.counted()
        val bad = Preset(good.magic, good.sections.with(10, s10.with(8, Mp.Int(count + 1L)).with(10, snaps.copy(items = snaps.items.map { r -> val t = r.map!![2] as Mp.Arr
            r.map!!.with(2, t.copy(items = (t.items.take(count - 1) + t.items.last() + t.items.drop(count - 1)).take(t.items.size))) }))))
        unit.buffer = bad.withPathValue(9, 0, Mp.F32(1f)); val s = open()
        assertTrue(runCatching { s.recallSnapshot(1) }.exceptionOrNull() is RefusedException)
        s.write(s.preset().withOn(b.cell, !b.on))
        assertEquals(count, s.preset().counted()); s.recallSnapshot(1); s.recallSnapshot(0)
        assertEquals(Mp.F32(1f), s.preset().pathValues(9)[0])
    }

    /** The owner's preset 68, 29/12/2026: a command whose value each snapshot has its own was taken for an edit. */
    @Test fun `a command that sends another value in each snapshot is no edit, and one changed is`() {
        val sent = FakeUnit.sample().withCommand(0, 19, listOf(0, 0, 0, 1)).withSnapshotCommand(1, 0, listOf(0, 0, 0, 0))
        unit.globals[14] = Mp.Int(2); unit.buffer = sent; val s = open(); s.save(7, "R"); s.select(7)
        for (n in listOf(1, 0, 2, 1)) { s.recallSnapshot(n); assertEquals(if (n == 1) 0 else 1, s.preset().commands.first { it.slot == 0 }.values[3]); assertEquals("${n + 1}", null, s.overSlot()) }
        s.write(s.preset().withCommand(0, 19, listOf(0, 0, 0, 5))); assertNotNull(s.overSlot())
    }
}
