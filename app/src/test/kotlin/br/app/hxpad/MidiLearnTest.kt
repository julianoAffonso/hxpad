package br.app.hxpad

import org.junit.Assert.assertEquals
import org.junit.Test

/** The MIDI pedals Android gives the app. */
class MidiLearnTest {
    @Test fun `the unit itself is no pedal, a MIDI interface is`() {
        assertEquals(listOf(true, false), listOf(0x0e41, 0x1235).map(MidiEars::isUnit))
    }

    @Test fun `licences and counts as people write them`() {
        assertEquals(listOf("T3K", "CC0", "CC BY-NC-SA", ""), listOf("t3k", "cco", "cc-by-nc-sa", "").map(::licence))
        assertEquals(listOf("942", "3.1k", "18k"), listOf(942, 3120, 18234).map(::short))
    }

    @Test fun `a pedal let go closes its ports, then itself, though one of them fails`() {
        val closed = ArrayList<String>()
        fun part(name: String) = java.io.Closeable { closed += name; if (name == "port 0") throw java.io.IOException("gone") }
        OpenPedal(3, "FC", listOf(part("port 0"), part("port 1")), part("device")).close()
        assertEquals(listOf("port 0", "port 1", "device"), closed)
    }
}
