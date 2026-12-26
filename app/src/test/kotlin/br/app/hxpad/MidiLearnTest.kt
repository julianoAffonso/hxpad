package br.app.hxpad

import org.junit.Assert.assertEquals
import org.junit.Test

/** The CC number a controller sends, read out of MIDI however it comes cut. */
class MidiLearnTest {
    private var others = 0
    private val got = ArrayList<Triple<Int, Int, Int>>()
    private val reader = CcReader({ others++ }) { channel, cc, value -> got += Triple(channel, cc, value) }
    private fun send(vararg b: Int) = reader.read(ByteArray(b.size) { b[it].toByte() })

    @Test fun `a control change says its channel, its number and its value`() {
        send(0xb0, 11, 64, 0xbf, 7, 127)
        assertEquals(listOf(Triple(1, 11, 64), Triple(16, 7, 127)), got)
    }

    @Test fun `a message cut in two, with the clock inside and the status left out, is read whole`() {
        send(0xb1, 4); send(0xf8, 10); send(4, 11, 4)
        send(0xfe, 12)
        assertEquals(listOf(Triple(2, 4, 10), Triple(2, 4, 11), Triple(2, 4, 12)), got)
    }

    @Test fun `notes, programs and system messages are not control changes`() {
        send(0x90, 60, 100, 0xc0, 5, 0xf0, 1, 2, 3, 0xf7, 20, 30, 0xe0, 0, 64)
        assertEquals(emptyList<Any>(), got)
        assertEquals("the note and the program are told of", 2, others)
    }

    @Test fun `two buttons on one CC, one sending 0 and the other 127, are both heard`() {
        send(0xb0, 27, 0); send(0xb0, 27, 127)
        assertEquals(listOf(Triple(1, 27, 0), Triple(1, 27, 127)), got)
    }

    @Test fun `the unit itself is no pedal, a MIDI interface is`() {
        assertEquals(listOf(true, false), listOf(0x0e41, 0x1235).map(MidiEars::isUnit))
    }

    @Test fun `only the part of the buffer given is read`() {
        reader.read(byteArrayOf(9, 9, 0xb0.toByte(), 11, 1, 12, 2), 2, 3)
        assertEquals(listOf(Triple(1, 11, 1)), got)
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
