package br.app.hxpad.core

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The readings of a reference, on sounds whose answer is known. */
class ReferenceTest {
    private val rate = Audio.RATE
    private fun samples(seconds: Double, at: (Double) -> Double) = FloatArray((seconds * rate).toInt()) { at(it.toDouble() / rate).toFloat() }
    private fun mono(x: FloatArray) = Audio(listOf(x))

    /** notes picked every [every] seconds, each a burst of noisy harmonics that dies away; pitches change so that nothing repeats but the beat */
    private fun picked(seconds: Double, every: (Int) -> Double, seed: Int = 1): FloatArray {
        val x = FloatArray((seconds * rate).toInt())
        val r = Random(seed)
        var at = 0.0; var n = 0
        while (at < seconds) {
            val f = 110.0 * Math.pow(2.0, r.nextInt(24) / 12.0)
            val from = (at * rate).toInt()
            for (i in from until minOf(x.size, from + rate / 2)) {
                val t = (i - from).toDouble() / rate
                x[i] += (0.3 * exp(-t * 9) * (sin(2 * PI * f * t) + 0.5 * sin(2 * PI * 2 * f * t) + 0.3 * sin(2 * PI * 5 * f * t) + 0.3 * (r.nextDouble() - 0.5))).toFloat()
            }
            at += every(n++)
        }
        return x
    }

    private fun noise(seconds: Double, seed: Int = 3): FloatArray { val r = Random(seed); return samples(seconds) { 0.4 * (r.nextDouble() - 0.5) } }

    @Test fun `the range that holds a tone is the strongest, and the far ones are far under it`() {
        for ((hz, name) in listOf(100.0 to "bass", 350.0 to "low_mids", 1000.0 to "mids", 3000.0 to "presence", 7000.0 to "brilliance")) {
            val balance = Reference.balance(Profile.of(mono(samples(3.0) { 0.3 * sin(2 * PI * hz * it) })))
            assertEquals("$hz Hz", name, balance.first { it.second == 0.0 }.first.name)
            assertTrue("$hz Hz: ${balance.map { it.second }}", balance.filter { it.first.name != name }.all { it.second < -15 })
        }
        // white noise has 3 dB more in each octave up: the reading says so
        val white = Reference.balance(Profile.of(mono(noise(5.0)))).map { it.second }
        assertTrue("$white", white.zipWithNext().all { (a, b) -> b > a + 2 })
    }

    @Test fun `the top end is where a tone gives out`() {
        assertTrue(Reference.top(Profile.of(mono(noise(3.0)))) > 9000)
        assertTrue(Reference.top(Profile.of(mono(samples(3.0) { 0.3 * sin(2 * PI * 400 * it) }))) < 700)
    }

    @Test fun `picked notes read open, the same clipped hard reads pressed`() {
        val clean = picked(10.0, { 0.5 })
        assertEquals(Reference.Peaks.OPEN, Reference.peaks(Profile.of(mono(clean))))
        val driven = FloatArray(clean.size) { (0.5 * tanh(60.0 * clean[it])).toFloat() }
        assertEquals(Reference.Peaks.PRESSED, Reference.peaks(Profile.of(mono(driven))))
    }

    @Test fun `a steady beat is told, within two in a hundred`() {
        for (bpm in listOf(80.0, 100.0, 128.0, 160.0)) {
            val told = Reference.tempo(mono(picked(15.0, { 60 / bpm })))
            assertNotNull("$bpm", told)
            assertEquals("$bpm", bpm, told!!, bpm * 0.02)
        }
        // eighths at 100 are beats at 100, not 200
        assertEquals(100.0, Reference.tempo(mono(picked(15.0, { 0.3 })))!!, 2.0)
    }

    @Test fun `no beat is told where there is none, nor of a short stretch`() {
        for (seed in 1..6) { val r = Random(seed * 17); assertNull("$seed", Reference.tempo(mono(picked(20.0, { 0.15 + r.nextDouble() * 0.9 }, seed)))) }
        assertNull(Reference.tempo(mono(samples(15.0) { 0.3 * sin(2 * PI * 220 * it) })))
        assertNull(Reference.tempo(mono(noise(15.0))))
        assertNull(Reference.tempo(mono(picked(6.0, { 0.5 }))))
    }

    private fun echoed(dry: FloatArray, delay: Double, level: Float, feedback: Float): FloatArray {
        val d = (delay * rate).toInt()
        val line = FloatArray(dry.size)
        return FloatArray(dry.size) { i -> if (i >= d) line[i] = dry[i - d] + feedback * line[i - d]; dry[i] + level * line[i] }
    }

    @Test fun `an echo that goes on is told from a single one`() {
        for ((n, delay) in listOf(0.23, 0.38, 0.52).withIndex()) {
            val dry = noise(20.0, n + 5)
            val once = Profile.of(mono(echoed(dry, delay, 0.45f, 0f))).echo!!
            val goes = Profile.of(mono(echoed(dry, delay, 0.45f, 0.55f))).echo!!
            assertEquals(delay, once.seconds, 0.002); assertEquals(delay, goes.seconds, 0.002)
            assertEquals("$delay once", false, once.more)
            assertEquals("$delay with feedback", true, goes.more)
        }
    }

    // ---- the stretch taken from a file

    private fun wav(rateOf: Int, channels: Int, bits: Int, frames: Int, value: (Int, Int) -> Float): ByteArray {
        val width = bits / 8
        val b = ByteBuffer.allocate(44 + 12 + frames * width * channels).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(b.capacity() - 8).put("WAVE".toByteArray())
        b.put("JUNK".toByteArray()).putInt(3).put(ByteArray(4))      // an odd chunk and its pad
        b.put("fmt ".toByteArray()).putInt(16).putShort(if (bits == 32) 3 else 1).putShort(channels.toShort()).putInt(rateOf).putInt(rateOf * width * channels).putShort((width * channels).toShort()).putShort(bits.toShort())
        b.put("data".toByteArray()).putInt(frames * width * channels)
        for (i in 0 until frames) for (c in 0 until channels) when (bits) {
            8 -> b.put(0)
            16 -> b.putShort((value(c, i) * 32767).toInt().toShort())
            24 -> (value(c, i) * 8388607).toInt().let { v -> b.put(v.toByte()).put((v shr 8).toByte()).put((v shr 16).toByte()) }
            else -> b.putFloat(value(c, i))
        }
        return b.array()
    }

    /** what the second holds: 0.1 in the first, 0.2 in the next, so that where a stretch was taken from shows */
    private fun steps(bits: Int, rateOf: Int = rate, channels: Int = 1) = wav(rateOf, channels, bits, rateOf * 5) { c, i -> 0.1f * (i / rateOf + 1) * (if (c == 1) -1 else 1) }

    @Test fun `a stretch of a wav is the seconds asked, in each format it reads`() {
        for (bits in listOf(16, 24, 32)) {
            val cut = Cut(2.0, 1.5).also { it.wav(ByteArrayInputStream(steps(bits, channels = 2))) }
            val a = cut.audio()!!
            assertEquals(1.5, a.seconds, 0.001); assertTrue(a.stereo); assertTrue(cut.more); assertEquals(2.0, cut.start, 0.001)
            assertEquals("$bits", 0.3f, a.channels[0][10], 0.001f); assertEquals("$bits", -0.4f, a.channels[1][rate + 10], 0.001f)
        }
    }

    @Test fun `with no start the silence before is passed over, another rate is brought to 48 kHz, and past the end is nothing`() {
        val silent = wav(44100, 1, 16, 44100 * 3) { _, i -> if (i < 44100) 0f else 0.5f }
        val cut = Cut(null, 30.0).also { it.wav(ByteArrayInputStream(silent)) }
        assertEquals(2.0, cut.audio()!!.seconds, 0.001); assertEquals(1.0, cut.start, 0.001); assertTrue(!cut.more)
        assertNull(Cut(9.0, 5.0).also { it.wav(ByteArrayInputStream(steps(16))) }.audio())
        assertNull(Cut(null, 5.0).also { it.wav(ByteArrayInputStream(wav(rate, 1, 16, rate) { _, _ -> 0f })) }.audio())
    }

    @Test fun `what is no wav it reads is refused, and a cut file gives what it has`() {
        for (bad in listOf("RIFF".toByteArray(), "ID3 something longer".toByteArray(), wav(rate, 1, 8, 10) { _, _ -> 0f }, steps(16).copyOf(40)))
            assertTrue(runCatching { Cut(null, 5.0).wav(ByteArrayInputStream(bad)) }.exceptionOrNull() is Wav.Refused)
        assertTrue(abs(Cut(null, 30.0).also { it.wav(ByteArrayInputStream(steps(16).copyOf(56 + rate * 2 + 1))) }.audio()!!.seconds - 1.0) < 0.001)
    }
}
