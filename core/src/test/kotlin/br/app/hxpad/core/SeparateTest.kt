package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sums around the model that takes an instrument out of a song, with no model: a made-up one gives back what it was given. */
class SeparateTest {
    private val random = Random(5)
    private fun noise(size: Int) = FloatArray(size) { random.nextFloat() - 0.5f }

    @Test fun `the spectrum is the one of the definition`() {
        val wave = noise(2 * Separate.LENGTH)
        val got = Separate.spectrum(wave)
        for (channel in 0..1) for (frame in listOf(100, 200)) for (bin in listOf(0, 1, 77, 2047)) {
            // Hann window of 4096, a frame each 1024, begun 1536 before the sound, over the square root of the window's length
            var re = 0.0; var im = 0.0
            for (i in 0 until 4096) { val x = wave[channel * Separate.LENGTH + frame * 1024 + i - 1536] * (0.5 - 0.5 * cos(2 * PI * i / 4096)); val a = 2 * PI * bin * i / 4096; re += x * cos(a); im -= x * sin(a) }
            val at = (channel * 2 * Separate.BINS + bin) * Separate.FRAMES + frame
            assertEquals(re / 64, got[at].toDouble(), 1e-5); assertEquals(im / 64, got[at + Separate.BINS * Separate.FRAMES].toDouble(), 1e-5)
        }
    }

    @Test fun `a model that gives back its spectrum, or its wave, gives back the song`() {
        val song = Audio(List(2) { FloatArray(20 * Audio.RATE) { i -> (0.3 * sin(2 * PI * 330 * i / Audio.RATE) + 0.1 * sin(2 * PI * 1234 * i / Audio.RATE)).toFloat() } })
        for (net in listOf(Separate.Net { s, w, _ -> s.copyOf() to FloatArray(w.size) }, Separate.Net { s, w, _ -> FloatArray(s.size) to w.copyOf() })) {
            val out = Separate(net).of(song, Instrument.ELECTRIC_GUITAR)
            assertEquals(song.seconds, out.seconds, 0.001)
            // the very ends are the resampling's
            val off = (4800 until song.channels[0].size - 4800).maxOf { abs(song.channels[1][it] - out.channels[1][it]) }
            assertTrue("$off", off < 0.004)
        }
    }
}
