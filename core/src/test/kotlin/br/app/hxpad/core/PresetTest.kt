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
}
