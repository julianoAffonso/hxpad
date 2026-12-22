package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocksTest {
    private fun block(model: Int, cab: Int = -1, on: Boolean = true, values: List<Mp> = emptyList(), second: List<Mp> = emptyList()) =
        Preset.Block(0, 2, model, cab, 0, on, values, values.size, second)

    @Test fun `a copied block is its model, its cab, on or off and every value of both, wherever it stood`() {
        val b = block(42, 300, on = false, values = listOf(Mp.F32(0.7f), Mp.Bool(true)), second = listOf(Mp.Int(3)))
        val clip = Blocks.Clip.of(b)
        assertEquals(Blocks.Clip(42, 300, false, listOf(Mp.F32(0.7f), Mp.Bool(true)), listOf(Mp.Int(3))), clip)
        assertEquals(clip, Blocks.Clip.of(b.copy(row = 1, column = 7)))
    }

    @Test fun `a cell that already holds the copied model and cab needs no model set`() {
        val clip = Blocks.Clip.of(block(42, 300))
        assertTrue(clip.sameModel(block(42, 300)))
        assertFalse(clip.sameModel(block(42)))
        assertFalse(clip.sameModel(block(43, 300)))
        assertFalse(clip.sameModel(null))
    }

    @Test fun `a paste sets only the values that differ from what the new block holds`() {
        val held = listOf(Mp.F32(0.5f), Mp.Bool(false), Mp.Int(2), Mp.F32(0.1f))
        val wanted = listOf(Mp.F32(0.5f), Mp.Bool(true), Mp.Int(5), Mp.F32(0.1f))
        assertEquals(listOf(1 to Mp.Bool(true), 2 to Mp.Int(5)), Blocks.changes(held, wanted))
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.changes(held, held))
    }

    @Test fun `a whole number keeps the encoding the block has for it`() {
        val held = listOf<Mp>(Mp.Int(2, 0xd2))
        assertEquals(listOf(0 to Mp.Int(5, 0xd2)), Blocks.changes(held, listOf(Mp.Int(5, 0xcc))))
        // the same number in another encoding is no change
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.changes(held, listOf(Mp.Int(2, 0xcc))))
    }

    @Test fun `a value of another kind, or one the block has no place for, is left out`() {
        val held = listOf(Mp.F32(0.5f), Mp.Bool(false))
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.changes(held, listOf(Mp.Bool(true), Mp.F32(1f), Mp.Int(9))))
        assertEquals(listOf(0 to Mp.F32(0.9f)), Blocks.changes(held, listOf(Mp.F32(0.9f))))
        assertNull(Blocks.typed(Mp.Str("x"), "y"))
        assertNull(Blocks.typed(Mp.F32(0f), Double.NaN))
    }

    @Test fun `the DSP has room when the count, less the block replaced, takes the new one under the limit`() {
        assertTrue(Blocks.fits(counted = 5000, cost = 4500))
        assertFalse(Blocks.fits(counted = 5000, cost = 4501))
        assertTrue(Blocks.fits(counted = 9000, cost = 3000, replaced = 2500))
    }

    @Test fun `a knob name that comes again in a model gets its turn after it`() {
        assertEquals(listOf("Drive", "Level", "Level#2", "Mix", "Level#3"), Blocks.keys(listOf("Drive", "Level", "Level", "Mix", "Level")))
    }

    @Test fun `a default keeps the values with a named knob and survives its stored text`() {
        val keys = listOf("Drive", "Bright", "Mode", "")
        val values = listOf(Mp.F32(0.37f), Mp.Bool(true), Mp.Int(3), Mp.F32(9f), Mp.F32(1f))
        val saved = Blocks.capture(keys, values)
        assertEquals(setOf("Drive", "Bright", "Mode"), saved.keys)
        val back = Blocks.decode(Blocks.encode(saved))
        assertEquals(true, back["Bright"])
        assertEquals(3.0, back["Mode"])
        assertEquals(0.37f, (back["Drive"] as Double).toFloat())
        // applied to a block with other values, it gives exactly the ones saved
        val fresh = listOf(Mp.F32(0.5f), Mp.Bool(false), Mp.Int(0, 0xd2), Mp.F32(9f))
        assertEquals(listOf(0 to Mp.F32(0.37f), 1 to Mp.Bool(true), 2 to Mp.Int(3, 0xd2)), Blocks.apply(keys, back, fresh))
    }

    @Test fun `floats of every size read back as the same float`() {
        for (f in listOf(0f, 1f, -12f, 0.1f, 1e-4f, 19.9f, 20100f, 1.17549435e-38f, 3.4028235e38f, -0.33333334f)) {
            val back = Blocks.decode(Blocks.encode(Blocks.capture(listOf("k"), listOf(Mp.F32(f)))))
            assertEquals(f, (back["k"] as Double).toFloat())
        }
    }

    @Test fun `a default follows its knobs by name when the catalog is made again`() {
        val saved = Blocks.capture(listOf("Drive", "Tone", "Level"), listOf(Mp.F32(0.9f), Mp.F32(0.2f), Mp.F32(0.6f)))
        // the new catalog has a knob more, in front, and one gone
        val fresh = listOf(Mp.Bool(false), Mp.F32(0.5f), Mp.F32(0.5f))
        assertEquals(listOf(1 to Mp.F32(0.6f), 2 to Mp.F32(0.9f)), Blocks.apply(listOf("Bright", "Level", "Drive"), saved, fresh))
    }

    @Test fun `a default whose knob changed kind leaves that knob as the unit gave it`() {
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.apply(listOf("Mode"), mapOf("Mode" to 2.0), listOf(Mp.Bool(false))))
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.apply(listOf("Mode"), mapOf("Mode" to true), listOf(Mp.Int(1))))
    }

    @Test fun `knob names with quotes and odd characters survive the stored text`() {
        val saved = mapOf<String, Any>("1/4\" Out" to true, "A\\B" to 2.0, "Tab\there" to 0.5, "Ganho é" to -3.0)
        val back = Blocks.decode(Blocks.encode(saved))
        assertEquals(saved.keys, back.keys)
        assertEquals(-3.0, back["Ganho é"])
    }

    @Test fun `a stored text that is not a default is no default`() {
        assertEquals(emptyMap<String, Any>(), Blocks.decode(""))
        assertEquals(emptyMap<String, Any>(), Blocks.decode("[1, 2]"))
        assertEquals(emptyMap<String, Any>(), Blocks.decode("{\"Drive\": 0.5"))
        assertEquals(mapOf<String, Any>("Drive" to 0.5), Blocks.decode("{\"Drive\": 0.5, \"Name\": \"x\", \"Bad\": NaN, \"None\": null}"))
    }

    @Test fun `the favourites' shelf keeps the shelves' order and leaves out what the catalog no longer has`() {
        val shelves = listOf("distortion" to listOf("Kinky", "Minotaur", ""), "delay" to listOf("Simple", "Adriatic"))
        assertEquals(listOf("Minotaur", "Adriatic"), Blocks.favourites(shelves, setOf("Adriatic", "Minotaur", "Gone", "")) { it })
        assertEquals(emptyList<String>(), Blocks.favourites(shelves, emptySet()) { it })
        // only the shelves offered (a cab for an amp): a favourite of another shelf is not among them
        assertEquals(listOf("Adriatic"), Blocks.favourites(shelves.drop(1), setOf("Adriatic", "Minotaur")) { it })
    }
}
