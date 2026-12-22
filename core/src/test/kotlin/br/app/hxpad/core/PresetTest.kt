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
        val cells = p.blocks.map { (if (it.row == 0) Preset.ROW_A else Preset.ROW_B)[it.column] }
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
}
