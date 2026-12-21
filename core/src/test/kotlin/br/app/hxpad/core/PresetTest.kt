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
}
