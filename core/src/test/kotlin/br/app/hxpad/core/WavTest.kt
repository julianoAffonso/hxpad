package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavTest {
    /** A .wav as a recorder writes it: one "fmt " chunk and one "data" chunk, `frames` given as floats in -1..1. */
    private fun wav(frames: List<Float>, rate: Int = 48000, bits: Int = 16, channels: Int = 1, float: Boolean = false, junk: Boolean = false): ByteArray {
        val width = bits / 8
        val data = ByteBuffer.allocate(frames.size * width * channels).order(ByteOrder.LITTLE_ENDIAN)
        for (x in frames) repeat(channels) { c ->
            val v = if (c == 0) x else -x                                 // a second channel that must not be read
            when {
                float -> data.putFloat(v)
                bits == 8 -> data.put((Math.round(v * 127f) + 128).toByte())
                bits == 16 -> data.putShort(Math.round(v * 32767f).toShort())
                bits == 24 -> { val n = Math.round(v * 8388607f); data.put(n.toByte()); data.put((n shr 8).toByte()); data.put((n shr 16).toByte()) }
                else -> data.putInt(Math.round(v.toDouble() * 2147483647.0).toInt())
            }
        }
        val extra = if (junk) 12 else 0                                   // a "LIST" chunk of an odd size before the audio, padded
        val b = ByteBuffer.allocate(44 + extra + data.capacity()).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + extra + data.capacity()).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort((if (float) 3 else 1).toShort()).putShort(channels.toShort()).putInt(rate)
            .putInt(rate * width * channels).putShort((width * channels).toShort()).putShort(bits.toShort())
        if (junk) b.put("LIST".toByteArray()).putInt(3).put(byteArrayOf(1, 2, 3, 0))
        b.put("data".toByteArray()).putInt(data.capacity()).put(data.array())
        return b.array()
    }

    private fun floats(ir: ByteArray) = ByteBuffer.wrap(ir).order(ByteOrder.LITTLE_ENDIAN).let { b -> FloatArray(ir.size / 4) { b.getFloat() } }

    @Test fun `a short impulse at 48 kHz comes out sample for sample, the rest silence`() {
        val out = floats(Wav.ir(wav(listOf(1f, -0.5f, 0.25f))))
        assertEquals(Wav.SAMPLES, out.size)
        assertEquals(1f, out[0], 1e-4f); assertEquals(-0.5f, out[1], 1e-4f); assertEquals(0.25f, out[2], 1e-4f)
        assertTrue(out.drop(3).all { it == 0f })
    }

    @Test fun `every sample format reads the same audio, and only the first channel`() {
        val frames = List(64) { kotlin.math.sin(it * 0.3).toFloat() * 0.8f }
        val want = floats(Wav.ir(wav(frames, float = true, bits = 32)))
        for ((bits, float) in listOf(16 to false, 24 to false, 32 to false, 32 to true)) for (channels in 1..2) {
            val got = floats(Wav.ir(wav(frames, bits = bits, float = float, channels = channels)))
            for (i in frames.indices) assertEquals("$bits bits, $channels ch, sample $i", want[i], got[i], 2e-4f)
        }
    }

    @Test fun `another sample rate is brought to 48 kHz`() {
        // a ramp keeps its slope whatever the rate: at 96 kHz every other sample is taken, at 24 kHz one is made between two
        val ramp = List(400) { it / 1000f }
        val fast = floats(Wav.ir(wav(ramp, rate = 96000, float = true, bits = 32)))
        val slow = floats(Wav.ir(wav(ramp, rate = 24000, float = true, bits = 32)))
        assertEquals(0.02f, fast[10], 1e-5f)
        assertEquals(0.005f, slow[10], 1e-5f)
    }

    @Test fun `a file longer than the unit takes is cut with no click`() {
        val out = floats(Wav.ir(wav(List(5000) { 0.5f }, float = true, bits = 32)))
        assertEquals(0.5f, out[1000], 1e-6f)
        assertEquals(0f, out[Wav.SAMPLES - 1], 1e-6f)
        assertTrue(out[Wav.SAMPLES - 60] in 0.2f..0.3f)
    }

    @Test fun `a chunk before the audio is stepped over`() {
        assertEquals(0.5f, floats(Wav.ir(wav(listOf(0.5f), junk = true)))[0], 1e-4f)
    }

    @Test fun `what is not a readable wav is refused with the reason`() {
        for (bad in listOf("nothing".toByteArray(), wav(emptyList()), wav(listOf(0.1f), bits = 8), wav(listOf(Float.NaN), float = true, bits = 32)))
            assertTrue(runCatching { Wav.ir(bad) }.exceptionOrNull() is Wav.Refused)
    }

    @Test fun `a file cut in its format, or with a chunk of an impossible size, is refused and nothing worse`() {
        val good = wav(List(100) { 0.5f })
        // cut anywhere it is refused, or read as far as it goes
        for (n in 0 until good.size) runCatching { Audio.wav(good.copyOf(n)) }.exceptionOrNull()?.let { assertTrue("cut at $n: $it", it is Wav.Refused) }
        // the "fmt " chunk last, with 4 of its 16 bytes
        assertTrue(runCatching { Wav.ir(good.copyOf(24)) }.exceptionOrNull() is Wav.Refused)
        fun sized(at: Int, size: Int) = good.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(at, size) }
        for (size in listOf(Int.MAX_VALUE, Int.MAX_VALUE - 8, -1, Int.MIN_VALUE)) assertTrue("fmt of $size", runCatching { Wav.ir(sized(16, size)) }.exceptionOrNull() is Wav.Refused)
        // what a program writing as it goes puts for a size it does not know yet: the audio is what there is
        assertEquals(0.5f, floats(Wav.ir(sized(40, Int.MAX_VALUE)))[0], 1e-4f)
    }
}
