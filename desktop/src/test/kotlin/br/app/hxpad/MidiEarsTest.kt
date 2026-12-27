package br.app.hxpad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import javax.sound.midi.MidiDevice
import javax.sound.midi.MidiUnavailableException
import javax.sound.midi.Receiver
import javax.sound.midi.ShortMessage
import javax.sound.midi.Transmitter

/** The computer's MIDI pedals, made up: they come, are moved, and go. */
class MidiEarsTest {
    private class Pedal(name: String, vendor: String = "Maker", private val busy: Boolean = false, private val sends: Int = -1) : MidiDevice {
        private val info = object : MidiDevice.Info(name, vendor, "a pedal", "1") {}
        var to: Receiver? = null
        @Volatile var opened = 0
        fun send(vararg b: Int) = to!!.send(ShortMessage(b[0], b[1], b[2]), -1)
        override fun getDeviceInfo() = info
        override fun open() { if (busy) throw MidiUnavailableException("taken"); opened++ }
        override fun close() { if (opened > 0) opened--; to = null }
        override fun isOpen() = opened > 0
        override fun getMicrosecondPosition() = -1L
        override fun getMaxReceivers() = 0
        override fun getMaxTransmitters() = sends
        override fun getReceiver(): Receiver = throw MidiUnavailableException()
        override fun getReceivers() = emptyList<Receiver>()
        override fun getTransmitter() = object : Transmitter { override fun setReceiver(r: Receiver?) { to = r }; override fun getReceiver() = to; override fun close() {} }
        override fun getTransmitters() = emptyList<Transmitter>()
    }

    private val plugged = CopyOnWriteArrayList<MidiDevice>()
    private val ears = MidiEars({ plugged }, everyMs = 10)
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 5000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(5) } }

    @Test fun `a pedal plugged in while it listens is heard, and let go when it stops`() {
        ears.start()
        val p = Pedal("FC"); plugged += p
        until("seen") { ears.names == listOf("FC") }
        p.send(0x90, 60, 100); until("a note is told of") { ears.otherKind }
        p.send(0xb1, 11, 64); until("heard") { ears.heard != null }
        assertEquals(MidiEars.Heard(2, 11, "FC"), ears.heard)
        ears.stop(); until("closed") { p.opened == 0 }
        assertEquals(emptyList<String>(), ears.names)
    }

    @Test fun `one unplugged is forgotten, and heard again when it is back`() {
        val p = Pedal("FC"); plugged += p; ears.start()
        until("seen") { ears.names.isNotEmpty() }
        plugged.clear(); until("gone") { ears.names.isEmpty() && p.opened == 0 }
        plugged += p; until("back") { ears.names.isNotEmpty() }
        p.send(0xb0, 7, 1); until("heard") { ears.heard?.cc == 7 }
        ears.stop()
    }

    @Test fun `the unit itself, what only receives, and one that is taken are no pedals`() {
        plugged += listOf(Pedal("HX Stomp"), Pedal("Port 1", "Line 6"), Pedal("Synth", sends = 0), Pedal("Taken", busy = true), Pedal("Good"))
        ears.start(); until("seen") { ears.names.isNotEmpty() }
        Thread.sleep(60); assertEquals(listOf("Good"), ears.names)
        assertEquals(listOf(0, 0, 0, 0, 1), plugged.map { (it as Pedal).opened })
        ears.stop()
    }

    @Test fun `what was heard last time is not this time's`() {
        val p = Pedal("FC"); plugged += p; ears.start(); until("seen") { p.to != null }
        p.send(0xb0, 7, 1); until("heard") { ears.heard != null }
        ears.stop(); ears.start(); assertEquals(null, ears.heard); ears.stop()
    }
}
