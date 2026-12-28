package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PresetTest {
    /** Presets read from a unit (hx_ctl.py get-preset --bin), kept outside the repository. */
    private val presets: List<File> = File(System.getProperty("hxpad.presets") ?: "").listFiles { f -> f.extension == "bin" }?.sorted() ?: emptyList()

    @Test fun `every preset of the unit comes out byte for byte`() {
        assumeTrue("no presets at hxpad.presets", presets.isNotEmpty())
        for (f in presets) {
            val blob = f.readBytes()
            assertArrayEquals(f.name, blob, Preset.decode(blob).encode())
        }
    }

    @Test fun `the rows run in parallel unless HXtra marked them in series or with a tail`() {
        val p = FakeUnit.sample()
        assertEquals(Preset.PARALLEL, p.rows)
        assertEquals(Preset.SERIAL, p.withRows(Preset.SERIAL).rows)
        assertEquals(Preset.TAIL, p.withRows(Preset.TAIL).rows)
        // a value no firmware writes opens as stock does: in parallel
        assertEquals(Preset.PARALLEL, p.withRows(3).rows)
        // the mark is all that changes, and it comes off again
        val back = p.withRows(Preset.SERIAL).withRows(Preset.PARALLEL)
        assertEquals(p.blocks, back.blocks)
        assertEquals(Preset.PARALLEL, back.rows)
        assertEquals(Preset.SERIAL, Preset.decode(p.withRows(Preset.SERIAL).encode()).rows)
        assertTrue(p.withRows(Preset.SERIAL).let { it.blocks.none { b -> b.row == 1 } || it.keepsOthersOut })
    }

    @Test fun `rows run another way leave the split and the merge where the unit's knob does`() {
        val p = FakeUnit.sample()
        val first = p.blocks.filter { it.row == 1 }.minOf { it.cell } - 10
        val mid = p.withRoutingPosition(Preset.SPLIT, 8).withRoutingPosition(Preset.MERGE, 5)
        assertEquals(9, mid.runningRows(Preset.SERIAL).routingPosition(Preset.MERGE))
        assertEquals(8, mid.runningRows(Preset.SERIAL).routingPosition(Preset.SPLIT))
        assertEquals(5, mid.runningRows(Preset.TAIL).routingPosition(Preset.MERGE))
        assertEquals(first, mid.runningRows(Preset.PARALLEL).routingPosition(Preset.SPLIT))
        assertEquals(p.blocks, mid.runningRows(Preset.SERIAL).blocks)
        assertTrue("a tail keeps others out as a series does", p.withRows(Preset.TAIL).keepsOthersOut)
    }

    @Test fun `a preset's blocks are read with their values`() {
        assumeTrue(presets.isNotEmpty())
        val p = Preset.decode(presets.first { it.name.startsWith("121 ") }.readBytes())
        assertEquals(8, p.blocks.size)
        assertTrue(p.blocks.all { it.model >= 0 && it.values.isNotEmpty() })
        assertEquals(setOf(0, 1), p.blocks.map { it.row }.toSet())
    }

    @Test fun `a changed value changes only its own bytes`() {
        assumeTrue(presets.isNotEmpty())
        val blob = presets.first { it.name.startsWith("121 ") }.readBytes()
        val p = Preset.decode(blob)
        val b = p.blocks.first { blk -> blk.values.any { it is Mp.F32 } }
        val i = b.values.indexOfFirst { it is Mp.F32 }
        val old = (b.values[i] as Mp.F32).value
        val out = p.withValue(b.row, b.column, i, Mp.F32(old + 0.25f)).encode()
        assertEquals(blob.size, out.size)
        assertTrue(blob.indices.count { blob[it] != out[it] } in 1..4)       // the float's own four bytes at most
        assertEquals(old + 0.25f, (Preset.decode(out).blocks.first { it.row == b.row && it.column == b.column }.values[i] as Mp.F32).value)
    }

    @Test fun `integers keep the width the unit wrote`() {
        val wide = byteArrayOf(0xd1.toByte(), 0, 0)
        assertArrayEquals(wide, Mp.encode(Mp.decode(wide)))
        assertArrayEquals(byteArrayOf(5), Mp.encode(Mp.Int(5)))
        assertArrayEquals(byteArrayOf(0xcd.toByte(), 1, 0), Mp.encode(Mp.Int(256)))
        assertArrayEquals(byteArrayOf(0xcc.toByte(), 0xc8.toByte()), Mp.encode(Mp.Int(200, 0)))      // no longer a fixint
    }

    /** The owner's own preset, as the unit stores it: two rows, a footswitch on a value, one on a block, a third on a value. */
    private fun ltd12() = Preset.decode(javaClass.getResourceAsStream("/ltd12.hxp")!!.readBytes())

    @Test fun `a stored preset comes out byte for byte`() {
        val blob = javaClass.getResourceAsStream("/ltd12.hxp")!!.readBytes()
        assertArrayEquals(blob, Preset.decode(blob).encode())
    }

    @Test fun `a preset's footswitches are read`() {
        val s = ltd12().switches
        assertEquals(listOf(0, 1, 2), s.map { it.switch })
        assertEquals(listOf(2, 1, 2), s.map { it.kind })
        assertEquals(listOf(19, 7, 5), s.map { it.cell })
        assertEquals("Analog Chorus", s[1].label)
        assertEquals(listOf("Baixo", "Chorus", "Boost"), s.map { it.custom })
        assertEquals(1, ltd12().bypassSwitch(7))
        assertEquals(-1, ltd12().bypassSwitch(6))
    }

    @Test fun `a block's on and off moves to another footswitch, keeps what else is there, and leaves`() {
        val p = ltd12()
        val colour = Preset.switchColour("modulation")
        val moved = Preset.decode(p.withBypass(7, 0, "Analog Chorus", colour).encode())
        assertEquals(0, moved.bypassSwitch(7))
        assertEquals(listOf(0, 0, 2), moved.switches.map { it.switch })           // FS2 is empty now, FS1 holds two
        assertEquals(setOf(0, 1), moved.switches.filter { it.switch == 0 }.map { it.place }.toSet())
        assertEquals(Mp.Nil, moved.sections[3]!!.map!![8]!!.list!![1])
        val node = moved.sections[3]!!.map!![8]!!.list!![0].list!![1].map!![11]!!.map!!
        assertEquals(0x00040dL, node[6]!!.long)                                   // the chorus is off: the unlit colour
        assertEquals(Mp.Bool(false), node[7])
        val gone = Preset.decode(moved.withBypass(7, -1, "", colour).encode())
        assertEquals(-1, gone.bypassSwitch(7))
        assertEquals(listOf(0, 2), gone.switches.map { it.switch })
        assertEquals(p.blocks, gone.blocks)
    }

    @Test fun `a ninth assignment on one footswitch is refused`() {
        var p = ltd12()
        val cells = p.blocks.map { it.cell }
        for (c in cells.filter { it != 19 }.take(7)) p = p.withBypass(c, 0, "x", Preset.switchColour("eq"))
        assertEquals(8, p.switches.count { it.switch == 0 })
        assertTrue(runCatching { p.withBypass(cells.last(), 0, "x", Preset.switchColour("eq")) }.isFailure)
    }

    @Test fun `the split and the merge of a two-row preset are read, and the split takes another kind`() {
        val p = ltd12()
        assertEquals(258, p.routing(Preset.SPLIT)!!.model)                      // a crossover at 120 Hz
        assertEquals(Mp.F32(120f), p.routing(Preset.SPLIT)!!.values[0])
        assertEquals(151, p.routing(Preset.MERGE)!!.model)
        assertEquals(6, p.routing(Preset.MERGE)!!.values.size)
        val y = Preset.decode(p.withSplit(257, listOf(Mp.F32(0.5f), Mp.F32(0.5f), Mp.Bool(false))).encode())
        assertEquals(Preset.Routing(257, listOf(Mp.F32(0.5f), Mp.F32(0.5f), Mp.Bool(false))), y.routing(Preset.SPLIT))
        assertEquals(p.blocks, y.blocks)
        assertEquals(p.routing(Preset.MERGE), y.routing(Preset.MERGE))
    }

    @Test fun `a preset's controllers are read`() {
        val c = ltd12().controllers
        assertEquals(listOf(3, 5), c.map { it.source })                 // FS1 and FS3
        assertEquals(listOf(0, 1), c.map { it.index })
        assertEquals(listOf(19 to 2, 5 to 0), c.map { it.cell to it.param })
        assertEquals(Mp.F32(-60f) to Mp.F32(-10f), c[0].min to c[0].max)
    }

    private fun tables(p: Preset) = p.sections[10]!!.map!![10]!!.list!!.map { it.map!![2]!!.list!! }

    @Test fun `a value given to the expression pedal takes the next place in every snapshot`() {
        val p = Preset.decode(ltd12().withController(6, 0, 1, Mp.F32(-40f), Mp.F32(0f), Mp.F32(-35f), "Threshold").encode())
        val c = p.controllers.single { it.source == 1 }
        assertEquals(Preset.Controller(1, 2, 6, 0, Mp.F32(-40f), Mp.F32(0f)), c.copy(number = 0))
        for (t in tables(p)) {
            assertEquals(64, t.size)
            assertEquals(Mp.Arr(listOf(Mp.Bool(false), Mp.Int(2), Mp.F32(-35f))), t[2])
            assertEquals(Mp.Int(64), t[3].list!![1])
        }
        assertEquals(ltd12().switches, p.switches)                      // a pedal adds no footswitch node
        assertEquals(ltd12().blocks, p.blocks)
    }

    @Test fun `a controller taken away closes the gap, and its footswitch node goes with it`() {
        val p = Preset.decode(ltd12().withController(19, 2, 0, Mp.Nil, Mp.Nil, Mp.Nil, "").encode())     // FS1's B Level
        assertEquals(listOf(ltd12().controllers[1].copy(index = 0)), p.controllers)
        assertEquals(listOf(1, 2), p.switches.map { it.switch })
        for ((t, was) in tables(p).zip(tables(ltd12()))) {
            assertEquals(64, t.size)
            assertEquals(Mp.Int(0), t[0].list!![1])
            assertEquals(was[1].list!![2], t[0].list!![2])              // the Gain's value moved down with it
            assertEquals(Mp.Int(64), t[1].list!![1])
        }
    }

    @Test fun `a value moved to a footswitch gets its node, and only one thing moves a value`() {
        val p = Preset.decode(ltd12().withController(5, 0, 4, Mp.F32(0.2f), Mp.F32(0.8f), Mp.F32(0.45f), "Gain").encode())   // from FS3 to FS2
        assertEquals(listOf(0, 1), p.controllers.map { it.index }.sorted())
        assertEquals(4, p.controllers.single { it.cell == 5 }.source)
        assertEquals(listOf(0, 1, 1), p.switches.map { it.switch })
        val fs2 = p.switches.filter { it.switch == 1 }
        assertEquals(setOf(0, 1), fs2.map { it.place }.toSet())
        assertEquals("Gain", fs2.single { it.kind == 2 }.label)
    }

    @Test fun `a footswitch's own name and colour are read and written`() {
        assertEquals(listOf(5, 0, 2), ltd12().switches.map { it.colour })        // yellow, the category's, red
        val p = Preset.decode(ltd12().withSwitchLook(1, "Coro", 8).encode())
        assertEquals("Coro" to 8, p.switches[1].let { it.custom to it.colour })
        assertEquals(ltd12().switches[0], p.switches[0])
        val plain = Preset.decode(p.withSwitchLook(1, "", 0).encode())
        assertEquals("" to 0, plain.switches[1].let { it.custom to it.colour })
    }

    @Test fun `a snapshot's colour and the split's place are written`() {
        val p = Preset.decode(ltd12().withSnapshotColour(1, 6).withRoutingPosition(Preset.SPLIT, 1).encode())
        assertEquals(listOf(0, 6, 0), p.snapshots.map { it.colour })
        assertEquals(1, p.routingPosition(Preset.SPLIT))
        assertEquals(ltd12().routingPosition(Preset.MERGE), p.routingPosition(Preset.MERGE))
        assertEquals(ltd12().blocks, p.blocks)
    }

    @Test fun `a command is written into its slot and into every snapshot, and cleared again`() {
        assertTrue(ltd12().commands.all { it.type == 0 })
        assertEquals(13, ltd12().commands.size)
        val p = Preset.decode(ltd12().withCommand(0, 19, listOf(0, 0, 0, 1)).withCommand(11, 3, listOf(1, 7, 0, 127)).encode())
        assertEquals(Preset.Command(0, 19, listOf(0, 0, 0, 1, 0, 0)), p.commands[0])
        assertEquals(Preset.Command(11, 3, listOf(1, 7, 0, 127, 0, 0)), p.commands[11])
        for (r in p.sections[10]!!.map!![10]!!.list!!) {
            val t = r.map!![1]!!.list!!
            assertEquals(ltd12().sections[10]!!.map!![10]!!.list!![0].map!![1]!!.list!!.size, t.size)
            assertEquals(listOf(0L, 11L), t.take(2).map { it.list!![0].long })
            assertEquals(listOf(0L, 0L, 0L, 0L, 1L, 0L, 0L), t[0].list!![2].list!!.map { it.long })
            assertEquals(13L, t[2].list!![0].long)
        }
        val back = Preset.decode(p.withCommand(0, 0, emptyList()).withCommand(11, 0, emptyList()).encode())
        assertEquals(ltd12().commands, back.commands)
        assertArrayEquals(ltd12().encode(), back.encode())
    }

    @Test fun `a block turned on and off by a MIDI CC is read as that, and a value's controller beside it is its own`() {
        // the entry a unit wrote for command 0x3f (cell 5, CC 20): source 8, its number under key 1, key 4 saying on/off
        val p0 = ltd12()
        val lists = p0.sections[4] as Mp.Arr
        val entry = Mp.map(0L to Mp.Int(2), 1L to Mp.map(0L to Mp.Int(8), 1L to Mp.Int(20), 2L to Mp.Nil, 3L to Mp.Nil, 4L to Mp.Int(2), 5L to Mp.Int(5),
            9L to Mp.Int(5), 10L to Mp.Int(300), 11L to Mp.Bool(true), 12L to Mp.Int(0)))
        val p = Preset.decode(Preset(p0.magic, p0.sections.with(4, lists.copy(items = lists.items.toMutableList().also { it[8] = Mp.Arr(listOf(entry)) }))).encode())
        val held = p.controllers.single { it.bypass }
        assertEquals(listOf(8, 5, 20), listOf(held.source, held.cell, held.number))
        // the Gain of the same block is still FS3's, and taking that away leaves the on/off entry alone
        assertEquals(5, p.controllers.single { it.cell == 5 && !it.bypass }.source)
        val without = Preset.decode(p.withController(5, 0, 0, Mp.Nil, Mp.Nil, Mp.Nil, "").encode())
        assertEquals(1, without.controllers.count { it.bypass })
        assertEquals(0, without.controllers.count { it.cell == 5 && !it.bypass })
    }

    @Test fun `a snapshot made visited has what plays now and keeps its name, and one that was visited is left alone`() {
        val base = ltd12().withController(6, 0, 9, Mp.F32(-40f), Mp.F32(0f), Mp.F32(-35f), "Threshold").withCommand(0, 19, listOf(0, 0, 0, 1))
        val index = base.controllers.single { it.source == 9 }.index
        val now = base.snapshot; val other = (0..2).first { it != now }
        val at = base.blocks.first { it.cell == 6 }
        val value = Mp.F32(-12f)
        // the tables of the one never visited hold old things; the block has moved on since the playing one was last left
        val p = base.withSnapshotCommand(now, 0, listOf(0, 0, 0, 7)).withSnapshotValue(other, index, Mp.F32(-1f)).withSnapshotState(other, 6, at.on)
            .withSnapshotValid(other, false).withValue(at.row, at.column, 0, value).withOn(6, !at.on)
        val q = Preset.decode(p.withSnapshotVisited(other).encode())
        assertTrue(q.snapshots[other].valid)
        assertEquals(value, q.snapshotValue(other, index)!!.first)
        assertEquals(!at.on, q.snapshotStates(other)[6])
        assertEquals(p.snapshotCommand(now, 0), q.snapshotCommand(other, 0))
        assertEquals(p.snapshots[other].let { it.name to it.colour }, q.snapshots[other].let { it.name to it.colour })
        assertEquals("the rest is as it was", p.blocks, q.blocks)
        for (n in (0..2) - other) assertEquals(p.snapshotStates(n) to p.snapshotValue(n, index), q.snapshotStates(n) to q.snapshotValue(n, index))
        assertTrue(base.withSnapshotValid(other, true).let { it.withSnapshotVisited(other) === it })
    }

    @Test fun `each snapshot keeps its own value for a controller, and the preset counts its controllers and commands`() {
        val count = { p: Preset -> p.sections[10]!!.map!![8]!!.long to p.sections[10]!!.map!![7]!!.long }
        assertEquals(ltd12().controllers.size.toLong() to 0L, count(ltd12()))
        val p = ltd12().withController(6, 0, 9, Mp.F32(-40f), Mp.F32(0f), Mp.F32(-35f), "Threshold").withCommand(0, 19, listOf(0, 0, 0, 1))
        val index = p.controllers.single { it.source == 9 }.index
        val q = Preset.decode(p.withSnapshotValue(1, index, Mp.F32(-20f), true).withSnapshotCommand(1, 0, listOf(0, 0, 0, 5)).encode())
        assertEquals(listOf(Mp.F32(-35f) to false, Mp.F32(-20f) to true, Mp.F32(-35f) to false), (0..2).map { q.snapshotValue(it, index) })
        assertEquals(listOf(listOf(0, 0, 0, 1, 0, 0), listOf(0, 0, 0, 5, 0, 0)), (0..1).map { q.snapshotCommand(it, 0) })
        assertEquals((ltd12().controllers.size + 1).toLong() to 1L, count(q))
        // a value of another type, a controller that is not there, a slot without a command: refused
        assertTrue(runCatching { p.withSnapshotValue(1, index, Mp.Bool(true)) }.exceptionOrNull() is ProtocolException)
        assertTrue(runCatching { p.withSnapshotValue(1, 40, Mp.F32(0f)) }.exceptionOrNull() is ProtocolException)
        assertTrue(runCatching { p.withSnapshotCommand(1, 3, listOf(1)) }.exceptionOrNull() is ProtocolException)
        assertEquals(null, p.snapshotValue(0, 40))
        // taken away again, the preset is what it was
        assertArrayEquals(ltd12().encode(), q.withController(6, 0, 0, Mp.Nil, Mp.Nil, Mp.Nil, "").withCommand(0, 0, emptyList()).encode())
    }

    @Test fun `the tempo, each snapshot's own, and the input's settings are written`() {
        val p = Preset.decode(ltd12().withTempo(98.5f, listOf(98.5f, 140f)).withInput(2, true).withEndValues(0, listOf(Mp.Bool(true), Mp.F32(-50f), Mp.F32(0.25f)))
            .withEndValues(9, listOf(Mp.F32(0.5f), Mp.F32(-3f))).encode())
        assertEquals(98.5f, p.tempo)
        assertEquals(listOf(98.5f, 140f, ltd12().snapshots[2].tempo), p.snapshots.take(3).map { it.tempo })
        assertEquals(2 to true, p.inputImpedance to p.inputPad)
        assertEquals(listOf(Mp.Bool(true), Mp.F32(-50f), Mp.F32(0.25f)), p.endValues(0))
        assertEquals(Mp.F32(-3f), p.endValues(9)[1])
        assertEquals(ltd12().blocks, p.blocks)
        assertTrue(runCatching { ltd12().withTempo(900f) }.exceptionOrNull() is ProtocolException)
        assertTrue(runCatching { ltd12().withEndValues(0, listOf(Mp.F32(1f))) }.exceptionOrNull() is ProtocolException)
        assertTrue(runCatching { ltd12().withEndValues(3, emptyList()) }.exceptionOrNull() is ProtocolException)
    }

    @Test fun `a block left to itself by the snapshots is in each of them as it is now`() {
        val p0 = ltd12().withSnapshotState(1, 7, false).withSnapshotState(2, 7, true)
        val on = p0.blocks.single { it.cell == 7 }.on
        val p = Preset.decode(p0.withSnapshotFollowing(7, false).encode())
        assertEquals(listOf(7), (0 until 20).filter { !p.snapshotFollows(it) })
        assertEquals(listOf(on, on, on), (0..2).map { p.snapshotStates(it)[7] })
        for (i in 0..2) assertEquals(p0.snapshotStates(i).filterIndexed { c, _ -> c != 7 }, p.snapshotStates(i).filterIndexed { c, _ -> c != 7 })
        assertEquals(p, p.withSnapshotFollowing(7, false))
    }

    @Test fun `a block is on or off in a snapshot by the second of its cell's pair, and nothing else changes`() {
        val p0 = ltd12()
        val was = p0.snapshotStates(1)[7]
        val p = Preset.decode(p0.withSnapshotState(1, 7, !was).encode())
        assertEquals(!was, p.snapshotStates(1)[7])
        assertEquals(p0.snapshotStates(1).filterIndexed { i, _ -> i != 7 }, p.snapshotStates(1).filterIndexed { i, _ -> i != 7 })
        assertEquals(listOf(p0.snapshotStates(0), p0.snapshotStates(2)), listOf(p.snapshotStates(0), p.snapshotStates(2)))
        // the first of the pair, which is not this, stays as the unit wrote it
        val pair = { q: Preset -> q.sections[10]!!.map!![10]!!.list!![1].map!![3]!!.list!![7].list!! }
        assertEquals(pair(p0)[0], pair(p)[0])
        assertEquals(p0.blocks, p.blocks)
        assertArrayEquals(p0.encode(), p.withSnapshotState(1, 7, was).encode())
        assertTrue(runCatching { p0.withSnapshotState(1, 25, true) }.exceptionOrNull() is ProtocolException)
        assertTrue(runCatching { p0.withSnapshotState(40, 7, true) }.exceptionOrNull() is ProtocolException)
    }

    @Test fun `all that is assigned to a block is taken away at once, and what is another block's stays`() {
        // cell 7's on/off is FS2's; given a value on the pedal, one by the snapshots and one on a footswitch of its own
        val p = ltd12().withController(7, 1, 1, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "Depth").withController(7, 2, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "Mix")
            .withController(7, 0, 7, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "Speed")
        assertEquals(3, p.controllers.count { it.cell == 7 })
        val q = Preset.decode(p.withoutAssignments(7).encode())
        assertEquals(-1, q.bypassSwitch(7))
        assertEquals(ltd12().controllers, q.controllers)
        assertEquals(ltd12().switches.filter { it.cell != 7 }, q.switches)
        assertEquals(ltd12().controllers.size.toLong(), q.sections[10]!!.map!![8]!!.long)
        assertEquals(p.blocks, q.blocks)
        // a block with nothing assigned: the preset as it is, not a copy
        val bare = ltd12()
        assertTrue(bare.withoutAssignments(6) === bare)
    }

    @Test fun `a controller the unit made keeps all but its two ends when they are set`() {
        val p0 = HlxFixtures.withMidiCc(ltd12(), 6, 0, 11, Mp.F32(-60f), Mp.F32(0f), Mp.F32(-35f))
        val p = Preset.decode(p0.withControllerRange(6, 0, 0, Mp.F32(-40f), Mp.F32(-10f)).encode())
        val c = p.controllers.single { it.source == 8 }
        assertEquals(p0.controllers.single { it.source == 8 }.copy(min = Mp.F32(-40f), max = Mp.F32(-10f)), c)
        assertEquals(p0.controllers.filter { it.source != 8 }, p.controllers.filter { it.source != 8 })
        assertEquals((0..2).map { p0.snapshotValue(it, c.index) }, (0..2).map { p.snapshotValue(it, c.index) })
        assertTrue(runCatching { p0.withControllerRange(6, 1, 0, Mp.F32(0f), Mp.F32(1f)) }.exceptionOrNull() is ProtocolException)
    }

    @Test fun `a snapshot keeps whether a command's footswitch is lit`() {
        val p = ltd12().withCommand(7, 1, listOf(1, 20, 127))
        assertEquals(listOf(false, false), (0..1).map { p.snapshotCommandLit(it, 7) })
        val q = Preset.decode(p.withSnapshotCommand(1, 7, listOf(1, 20, 64), lit = true).encode())
        assertEquals(listOf(false, true), (0..1).map { q.snapshotCommandLit(it, 7) })
        assertEquals(listOf(1, 20, 64, 0, 0, 0), q.snapshotCommand(1, 7))
        // values alone leave the footswitch as it was
        assertEquals(true, q.withSnapshotCommand(1, 7, listOf(1, 20, 0)).snapshotCommandLit(1, 7))
        assertEquals(false, q.snapshotCommandLit(1, 3))
    }

    @Test fun `a preset with blocks that comes back with none was dropped, and nothing else counts as dropped`() {
        val full = Preset.decode(javaClass.getResourceAsStream("/ltd12.hxp")!!.readBytes())
        var none = full
        for (b in full.blocks) none = none.withoutBlock(b.cell)
        assertEquals(0, none.blocks.size)
        assertTrue(emptied(full, none))
        assertTrue(!emptied(full, full))
        assertTrue(!emptied(none, none))                       // an empty preset written is an empty preset held
        assertTrue(!emptied(full, full.withoutBlock(full.blocks[0].cell)))
    }

    @Test fun `values of knobs a unit lacks are cut from a block with both its counts, and nothing else changes`() {
        val p = ltd12()
        fun counts(q: Preset, b: Preset.Block) = q.grid[b.cell].map!![20]!!.map!![11]!!.map!!.let { it[2]!!.long!! to it[3]!!.long!! }
        fun cut(b: Preset.Block, knobs: IntRange) = p.fitted { model, kind, sent, second -> knobs.takeIf { !second && model == b.model && kind == b.kind && sent == b.values } }
        val b = p.blocks.first { it.cell != 5 && it.shown > 3 }
        val q = Preset.decode(cut(b, 1..2).encode())
        val c = q.blocks.first { it.cell == b.cell }
        assertEquals(b.values.filterIndexed { i, _ -> i !in 1..2 }, c.values)
        assertEquals(b.values.size.toLong() to b.shown.toLong(), counts(p, b))
        assertEquals(c.values.size.toLong() to b.shown - 2L, counts(q, c))
        assertEquals(p.blocks - b, q.blocks - c)
        assertEquals(p.controllers, q.controllers)
        // a value a footswitch moves is not cut unseen, and a preset with nothing to cut is the same one
        assertTrue(p === cut(p.blocks.first { it.cell == 5 }, 0..0))
        assertTrue(p === p.fitted { _, _, _, _ -> null })
    }
}
