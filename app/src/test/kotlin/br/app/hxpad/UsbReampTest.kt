package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.testApp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Kotlin side of the unit's USB audio, over a made-up port: what it takes, in what order, and that it gives it back. */
@RunWith(RobolectricTestRunner::class)
class UsbReampTest {
    private class Port(override val name: String = "/dev/bus/usb/001/002") : UsbPort {
        val done = mutableListOf<String>()
        var refuses = ""
        var hz: Int? = 48000
        var result = 0
        var told = intArrayOf(100, 0, 0, 57600, 57600, 0, 0, 0, 0)
        var back = true
        var during: (FloatArray, FloatArray?, UacSink) -> Unit = { _, _, _ -> }
        private fun did(what: String): Boolean { done += what; return what != refuses }
        override fun claim(iface: Int) = did("claim $iface")
        override fun select(iface: Int, alt: Int) = did("select $iface/$alt")
        override fun release(iface: Int) { did("release $iface") }
        override fun rate() = hz
        override fun stream(dry: FloatArray, left: FloatArray?, right: FloatArray?, sink: UacSink, told: IntArray): Int {
            done += "stream"; during(dry, left, sink); this.told.copyInto(told); return result
        }
        override fun giveBack(): Boolean { done += "give back"; return back }
        override fun close() { done += "close" }
    }

    /** what an earlier test found wrong with the made-up device is forgotten */
    @Before fun forget() = UsbCheck.refused("")

    private var taken = false
    private var allowed = true
    private val port = Port()
    private val usb = UsbReamp({ port }, { allowed }, { taken = it })

    private fun measure() = usb.reamp(FloatArray(480) { 0.1f }, 0.01) { false }
    private fun failure(work: () -> Unit) = (runCatching(work).exceptionOrNull() as Reamp.Failed).problem

    private val everything = listOf("select 2/0", "select 3/0", "release 3", "release 2", "release 1", "give back", "close")

    @Test fun `the recording is set before the playback, and all is given back`() {
        var during = false
        port.during = { _, left, _ -> during = taken && UsbSound.busy; left!![0] = 0.5f }
        val out = measure()
        assertEquals(listOf("claim 1", "claim 2", "claim 3", "select 2/0", "select 3/0", "select 3/1", "select 2/1", "stream") + everything, port.done)
        assertEquals(960, out.frames); assertEquals(0.5f, out.channels[0][0])
        assertTrue("noted and the meters told while it lasts", during)
        assertFalse(taken); assertFalse(UsbSound.busy)
    }

    @Test fun `what is played is never louder than the test signal's peak`() {
        var sent = 0f
        port.during = { dry, _, _ -> sent = dry.max() }
        usb.reamp(floatArrayOf(1f, 0.1f), 0.0) { false }
        assertEquals(0.25f, sent)
    }

    @Test fun `whatever fails, what was taken is given back`() {
        for (refuses in listOf("claim 1", "claim 2", "claim 3", "select 3/1", "select 2/1")) {
            port.done.clear(); port.refuses = refuses; taken = false
            val problem = failure { measure() }
            assertEquals(refuses, if (refuses.startsWith("claim")) Reamp.Problem.BUSY_OR_DENIED else Reamp.Problem.FORMAT, problem)
            val claimed = port.done.filter { it.startsWith("claim") && it != refuses }.map { it.removePrefix("claim ") }
            assertEquals(refuses, claimed.reversed().map { "release $it" }, port.done.filter { it.startsWith("release") })
            assertEquals(refuses, claimed.isNotEmpty(), "give back" in port.done)
            assertEquals(refuses, "close", port.done.last())
            assertFalse(refuses, taken); assertFalse(refuses, UsbSound.busy)
        }
    }

    @Test fun `a fault in the middle gives back too, and so is stop told apart`() {
        port.during = { _, _, _ -> throw IllegalStateException("made up") }
        assertTrue(runCatching { measure() }.exceptionOrNull() is IllegalStateException)
        assertEquals(everything, port.done.takeLast(everything.size))
        port.during = { _, _, _ -> }
        port.result = -125; assertEquals(Reamp.Problem.STOPPED, failure { measure() })
        port.result = -19; assertEquals(Reamp.Problem.LOST, failure { measure() })
        port.result = 0; port.hz = 44100; assertEquals(Reamp.Problem.RATE, failure { measure() })
        assertFalse(taken)
    }

    private fun told(at: Int, n: Int) = intArrayOf(100, 0, 0, 57600, 57600, 0, 0, 0, 0).also { it[at] = n }

    @Test fun `a sound with too many holes is played again, and never measured`() {
        // 3 % of 57,600 samples is 1,728: a bad packet is 6 of them
        for ((at, n) in listOf(1 to 289, 5 to 289, 7 to 1, 8 to 1729)) {
            port.done.clear(); port.told = told(at, n)
            assertEquals("counter $at", Reamp.Problem.USB, failure { measure() })
            assertEquals("counter $at", 3, port.done.count { it == "stream" })
            assertEquals(everything, port.done.takeLast(everything.size))
        }
        for ((at, n) in listOf(1 to 288, 5 to 288, 6 to 1, 8 to 1728)) {
            port.done.clear(); port.told = told(at, n)
            assertEquals("counter $at", 960, measure().frames)
            assertEquals("counter $at", 1, port.done.count { it == "stream" })
        }
        // one good take is enough
        port.done.clear(); port.told = told(8, 9000)
        port.during = { _, _, _ -> if (port.done.count { it == "stream" } == 2) port.told = told(8, 100) }
        assertEquals(960, measure().frames)
        assertEquals(2, port.done.count { it == "stream" })
    }

    @Test fun `listening that lost too much is said`() {
        port.told = told(8, 1729)
        assertEquals(Reamp.Problem.USB, failure { usb.listen { _, _ -> false } })
        port.told = told(8, 1728)
        usb.listen { _, _ -> false }
    }

    @Test fun `an output that is stuck is said at once, and not tried again until the unit is plugged in again`() {
        val pipes = listOf(UsbCheck.Pipe(2, 1, 0x03, true, 224), UsbCheck.Pipe(3, 1, 0x83, true, 224))
        port.result = -10001
        assertEquals(Reamp.Problem.USB, failure { measure() })
        assertEquals(1, port.done.count { it == "stream" })
        assertEquals(R.string.measure_usb_failed, UsbCheck.barred(0x4246, pipes, true, port.name))
        assertNull(UsbCheck.barred(0x4246, pipes, true, "/dev/bus/usb/001/003"))
    }

    @Test fun `what did not come back is remembered until the unit is plugged in again`() {
        val pipes = listOf(UsbCheck.Pipe(2, 1, 0x03, true, 224), UsbCheck.Pipe(3, 1, 0x83, true, 224))
        assertNull(UsbCheck.barred(0x4246, pipes, true, port.name))
        port.result = -110; port.told = IntArray(9)
        assertEquals(Reamp.Problem.LOST, failure { measure() })
        assertEquals(R.string.measure_usb_failed, UsbCheck.barred(0x4246, pipes, true, port.name))
        assertNull("plugged in again it has another address", UsbCheck.barred(0x4246, pipes, true, "/dev/bus/usb/001/003"))
    }

    @Test fun `why a device is not offered measuring`() {
        val pipes = listOf(UsbCheck.Pipe(2, 1, 0x03, true, 224), UsbCheck.Pipe(3, 1, 0x83, true, 224))
        assertEquals(R.string.measure_no_model, UsbCheck.barred(0x4253, pipes, true, "a"))
        assertEquals(R.string.measure_no_driver, UsbCheck.barred(0x4246, pipes, false, "a"))
        assertEquals(R.string.measure_no_android, UsbCheck.barred(0x4246, pipes.take(1), true, "a"))
        assertEquals(R.string.measure_no_android, UsbCheck.barred(0x4246, listOf(pipes[0], pipes[1].copy(maxPacket = 64)), true, "a"))
        assertNull("no unit plugged in is not the device's fault", noReamp(testApp()))
    }

    @Test fun `without the microphone permission nothing is taken`() {
        allowed = false
        assertEquals(Reamp.Problem.BUSY_OR_DENIED, failure { measure() })
        assertEquals(emptyList<String>(), port.done)
    }

    @Test fun `listening plays nothing, hands on copies and gives back`() {
        val heard = mutableListOf<FloatArray>()
        port.during = { dry, left, sink ->
            assertEquals(0, dry.size); assertNull(left)
            val piece = FloatArray(480) { 0.3f }
            assertTrue(sink.heard(piece, piece))
            piece.fill(0.7f)
            assertFalse(sink.heard(piece, piece))
        }
        usb.listen { l, _ -> heard += l; heard.size < 2 }
        assertArrayEquals(FloatArray(480) { 0.3f }, heard[0], 0f)
        assertEquals(everything, port.done.takeLast(everything.size))
    }

    @Test fun `an app killed with the audio taken gives it back when opened again`() {
        val app = testApp()
        val port = Port()
        assertFalse("nothing was taken", UsbSound.giveBackLeft(app) { port })
        UsbSound.mark(app, true)
        assertTrue(UsbSound.giveBackLeft(app) { port })
        assertEquals(listOf("give back", "close"), port.done)
        assertFalse("once", UsbSound.giveBackLeft(app) { port })
        UsbSound.mark(app, true)
        assertFalse("no unit yet: kept for later", UsbSound.giveBackLeft(app) { throw Reamp.Failed(Reamp.Problem.NO_DEVICE) })
        assertTrue(UsbSound.giveBackLeft(app) { port })
    }

    @Test fun `the clock is read from the unit's descriptors, past one of 128 bytes or more`() {
        val long = ByteArray(200).also { it[0] = 200.toByte() }
        val clock = byteArrayOf(8, 0x24, 0x0a, 16, 3, 0, 0, 0)
        assertEquals(16, AndroidPort.clockSource(long + clock))
        assertNull(AndroidPort.clockSource(long))
        assertNull(AndroidPort.clockSource(ByteArray(8)))
    }
}
