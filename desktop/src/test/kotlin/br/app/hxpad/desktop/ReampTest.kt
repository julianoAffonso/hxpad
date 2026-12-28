package br.app.hxpad.desktop

import br.app.hxpad.JavaSoundReamp
import br.app.hxpad.core.Reamp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What of the USB sound can be checked with no device: the bytes, and that a test run opens none. */
class ReampTest {
    @Test fun `samples go on channels 5 and 6 alone and are read back, in every format tried`() {
        val x = floatArrayOf(0f, 0.25f, -0.25f, 0.1f, -0.000123f)
        for (f in JavaSoundReamp.FORMATS) {
            val bytes = JavaSoundReamp.encode(x, f, intArrayOf(4, 5))
            assertEquals(x.size * f.frameSize, bytes.size)
            for (c in 0 until f.channels) {
                val back = JavaSoundReamp.decode(bytes, x.size, f, c)
                assertArrayEquals("$f channel ${c + 1}", if (c == 4 || c == 5) x else FloatArray(x.size), back, 1f / 30000)
            }
        }
    }

    @Test fun `24 bits in three and in four bytes, little-endian`() {
        val three = JavaSoundReamp.FORMATS.first { it.sampleSizeInBits == 24 && it.frameSize == 24 }
        val four = JavaSoundReamp.FORMATS.first { it.sampleSizeInBits == 24 && it.frameSize == 32 }
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0xc0.toByte()), JavaSoundReamp.encode(floatArrayOf(-0.5000001f), three, intArrayOf(0)).copyOf(3).also { it[0] = 0 })
        assertEquals(-0.5f, JavaSoundReamp.decode(byteArrayOf(0, 0, 0xc0.toByte(), 0) + ByteArray(28), 1, four, 0)[0], 0f)
    }

    @Test fun `the unit is known by name or description`() {
        assertTrue(JavaSoundReamp.named("HX Stomp", "", "HX Stomp"))
        assertTrue(JavaSoundReamp.named("Stomp [hw:2,0]", "Direct Audio Device: Line 6 HX Stomp, USB Audio", "HX Stomp"))
    }

    @Test fun `a test run opens no sound device`() {
        check(System.getProperty("hxpad.nousb") != null)
        val e = runCatching { JavaSoundReamp().reamp(FloatArray(10), 0.0) { false } }.exceptionOrNull() as Reamp.Failed
        assertEquals(Reamp.Problem.NO_DEVICE, e.problem)
    }
}
