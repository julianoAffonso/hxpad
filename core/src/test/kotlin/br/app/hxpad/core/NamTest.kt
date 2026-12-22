package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The converter against HXtra's own (tools/nam2ir.py), on a made-up A2 Lite model inside a slimmable file. */
class NamTest {
    private fun res(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    @Test fun `a capture comes out word for word as HXtra converts it`() {
        val c = Nam.read(String(res("synthetic-a2-lite.nam")))
        assertEquals(1871, c.weights.size)
        assertEquals(12.0, c.inputLevelDbu!!, 0.0)
        assertEquals(-20.5, c.loudness!!, 0.0)
        assertArrayEquals(res("synthetic-a2-lite.ir"), Nam.ir(c))
        assertArrayEquals(res("synthetic-a2-lite-plain.ir"), Nam.ir(c, level = false, loudness = false))
    }

    @Test fun `what the kernel cannot run is refused with the reason`() {
        val text = String(res("synthetic-a2-lite.nam"))
        assertThrows(Nam.Refused::class.java) { Nam.read("not json") }
        assertThrows(Nam.Refused::class.java) { Nam.read(text.replace("\"sample_rate\": 48000}", "\"sample_rate\": 44100}")) }
        assertThrows(Nam.Refused::class.java) { Nam.read(text.replace("LeakyReLU", "Tanh")) }
        assertThrows(Nam.Refused::class.java) { Nam.read("""{"architecture": "WaveNet", "config": {"layers": [{"channels": 16}]}, "weights": []}""") }
    }
}
