package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The measuring of a recording (Audio, Profile, Compare) on signals whose answer is known from the mathematics. */
class MeasureTest {
    private val rate = Audio.RATE
    private fun noise(seconds: Double, seed: Int = 1, level: Float = 0.1f) = Random(seed).let { r -> FloatArray((seconds * rate).toInt()) { (r.nextFloat() * 2 - 1) * level } }
    private fun sine(hz: Double, seconds: Double, level: Double = 1.0, at: Int = rate) = FloatArray((seconds * at).toInt()) { (level * sin(2 * PI * hz * it / at)).toFloat() }
    private fun mono(x: FloatArray) = Audio(listOf(x))

    /** A peaking equaliser and its two shelves, from R. Bristow-Johnson's Audio EQ Cookbook: the coefficients and, from them, the exact response. */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        fun run(x: FloatArray): FloatArray {
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            return FloatArray(x.size) { val y = b0 * x[it] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x[it].toDouble(); y2 = y1; y1 = y; y.toFloat() }
        }
        fun db(hz: Double): Double {
            val w = 2 * PI * hz / Audio.RATE
            fun power(c0: Double, c1: Double, c2: Double) = (c0 + c1 * cos(w) + c2 * cos(2 * w)).pow(2) + (c1 * sin(w) + c2 * sin(2 * w)).pow(2)
            return 10 * log10(power(b0, b1, b2) / power(1.0, a1, a2))
        }
        companion object {
            private fun of(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) = Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            fun peak(hz: Double, db: Double, q: Double = 0.7): Biquad {
                val a = 10.0.pow(db / 40); val w = 2 * PI * hz / Audio.RATE; val al = sin(w) / (2 * q)
                return of(1 + al * a, -2 * cos(w), 1 - al * a, 1 + al / a, -2 * cos(w), 1 - al / a)
            }
            fun shelf(hz: Double, db: Double, high: Boolean): Biquad {
                val a = 10.0.pow(db / 40); val w = 2 * PI * hz / Audio.RATE; val c = cos(w); val k = sin(w) * sqrt(2.0) * sqrt(a); val s = if (high) -1 else 1
                return of(a * ((a + 1) - s * (a - 1) * c + k), s * 2 * a * ((a - 1) - s * (a + 1) * c), a * ((a + 1) - s * (a - 1) * c - k),
                    (a + 1) + s * (a - 1) * c + k, s * -2 * ((a - 1) + s * (a + 1) * c), (a + 1) + s * (a - 1) * c - k)
            }
        }
    }

    @Test fun `a full-scale 997 Hz sine in one channel is -3,01 LKFS with a crest of 3 dB, as BS 1770 says`() {
        val p = Profile.of(mono(sine(997.0, 3.0)))
        assertEquals(-3.01, p.loudness, 0.05)
        assertEquals(3.01, p.crestDb, 0.05)
    }

    @Test fun `a quieter copy is the same tone`() {
        val x = DrySignal.make()
        val half = FloatArray(x.size) { x[it] * 0.5f }
        val a = Profile.of(mono(x)); val b = Profile.of(mono(half))
        assertEquals(20 * log10(2.0), a.loudness - b.loudness, 0.01)
        assertTrue("score ${Comparison.of(a, b).score}", Comparison.of(a, b).score < 0.05)
    }

    @Test fun `a known equaliser is read back in the third octaves`() {
        val x = noise(8.0)
        val eq = Biquad.peak(1000.0, 6.0)
        val d = Comparison.of(Profile.of(mono(eq.run(x))), Profile.of(mono(x))).bands
        // the response at the centres, less its mean: the shape alone is told
        val expected = DoubleArray(Profile.CENTRES.size) { eq.db(Profile.CENTRES[it]) }
        val mean = expected.average()
        var worst = 0.0
        d.indices.forEach { worst = maxOf(worst, abs(d[it] - (expected[it] - mean))) }
        assertTrue("worst band off by $worst dB", worst < 0.8)
    }

    @Test fun `an added echo is found with its time and level, and none where there is none`() {
        val dry = DrySignal.make().copyOf(8 * rate)
        assertNull("the made signal has no echo of its own", Profile.of(mono(dry)).echo)
        for ((ms, gain) in listOf(350 to 0.4, 120 to 0.3, 620 to 0.5)) {
            val d = ms * rate / 1000
            val wet = FloatArray(dry.size) { dry[it] + if (it >= d) (gain * dry[it - d]).toFloat() else 0f }
            val e = Profile.of(mono(wet)).echo
            assertNotNull("$ms ms", e)
            assertEquals(ms / 1000.0, e!!.seconds, 0.002)
            assertEquals(20 * log10(gain), e.db, 2.0)
        }
    }

    @Test fun `the time of an exponential tail is read back`() {
        for (rt in listOf(0.6, 1.5)) {
            val n = noise(2.5)
            val one = FloatArray(n.size) { n[it] * 10.0.pow(-3.0 * it / rate / rt).toFloat() }
            val x = one + one + one
            assertEquals(rt, Profile.of(mono(x)).decaySeconds!!, rt * 0.12)
        }
    }

    @Test fun `stereo balance and width`() {
        val x = noise(2.0)
        val same = Profile.of(Audio(listOf(x, x)))
        assertEquals(0.0, same.balanceDb!!, 0.01); assertTrue(same.widthDb!! < -40)
        val right = Profile.of(Audio(listOf(x, FloatArray(x.size) { x[it] / 2 })))
        assertEquals(-6.02, right.balanceDb!!, 0.05)
        // sides (x - x/2)/2 against mids (x + x/2)/2: a third of the amplitude
        assertEquals(20 * log10(1.0 / 3), right.widthDb!!, 0.05)
        assertNull(Profile.of(mono(x)).widthDb)
    }

    @Test(expected = Profile.Silent::class) fun `silence is said, not measured`() { Profile.of(mono(FloatArray(rate))) }

    @Test fun `a sound shorter than a piece has no pieces, and is said to be nothing rather than read past its end`() {
        for (n in listOf(1, 479, 2399)) {
            assertEquals(0, Profile.pieces(mono(noise(1.0).copyOf(n)), 2400, 2400).size)
            assertTrue("$n", runCatching { Profile.of(mono(noise(1.0).copyOf(n))) }.exceptionOrNull() is Profile.Silent)
        }
        assertEquals(1, Profile.pieces(mono(noise(1.0).copyOf(2400)), 2400, 2400).size)
    }

    @Test fun `the loudest part of a take is found after hiss`() {
        val take = noise(2.0, level = 0.003f) + noise(1.5, 2, 0.2f) + noise(1.0, 3, 0.01f)
        assertArrayEquals(take.copyOfRange(2 * rate, 2 * rate + rate * 3 / 2), DrySignal.loudest(take, rate * 3 / 2), 0f)
        assertEquals(100, DrySignal.loudest(take.copyOf(100), rate).size)
    }

    private fun wav(channels: Int, sampleRate: Int, samples: List<FloatArray>): ByteArray {
        val n = samples[0].size
        val b = ByteBuffer.allocate(44 + n * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * channels * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
            .putInt(sampleRate).putInt(sampleRate * channels * 2).putShort((channels * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(n * channels * 2)
        for (i in 0 until n) for (c in 0 until channels) b.putShort((samples[c][i] * 32767).toInt().toShort())
        return b.array()
    }

    @Test fun `a 44,1 kHz stereo file is read at 48 kHz with its level kept, from where its sound begins`() {
        val silence = FloatArray(44100)
        val l = silence + sine(10000.0, 1.0, 0.5, 44100)
        val a = Audio.wav(wav(2, 44100, listOf(l, l)))
        assertTrue(a.stereo)
        assertEquals(1.0, a.seconds, 0.01)
        val middle = a.channels[0].copyOfRange(rate / 4, rate * 3 / 4)
        assertEquals(0.5 / sqrt(2.0), sqrt(middle.sumOf { (it * it).toDouble() } / middle.size), 0.004)
    }

    @Test fun `where a recording begins does not count as a difference`() {
        val dry = DrySignal.make(); val x = FloatArray(dry.size) { kotlin.math.tanh(dry[it] * 4f) / 4 }
        val own = Profile.of(mono(x))
        val worst = listOf(240, 777, 1200, 1777, 2400, 3500).maxOf { n ->
            Comparison.of(Profile.of(mono(FloatArray(n) + x)), own).also { println("begun %d later: score %.2f spectrum %.2f spread %.2f crest %.2f dynamics %.2f".format(n, it.score, it.spectrumDb, it.spreadDb, it.crestDb, it.dynamicsDb)) }.score
        }
        assertTrue("$worst", worst < 0.3)      // it was near 0.8, more than a whole knob of an amp makes
    }

    @Test(expected = Wav.Refused::class) fun `what is no wav is refused`() { Audio.wav("ID3 an mp3".toByteArray()) }

    @Test fun `the dry signal is the same every time, peaks at -12 dBFS and begins and ends in silence`() {
        val x = DrySignal.make()
        assertArrayEquals(x, DrySignal.make(), 0f)
        assertEquals(DrySignal.PEAK, x.maxOf { abs(it) }, 0.01f)
        assertTrue(x.maxOf { abs(it) } <= DrySignal.PEAK + 1e-6f)
        assertEquals(0f, x.first(), 0f); assertEquals(0f, x.last(), 0f)
    }

    // ---- the search

    @Test fun `the search finds the bottom of a bowl within its budget`() {
        var tries = 0
        val target = doubleArrayOf(0.8, 0.15, 0.5, 0.65)
        val r = Tune.search(doubleArrayOf(0.5, 0.5, 0.5, 0.5), 60, { x -> tries++; 10 * sqrt(x.indices.sumOf { (x[it] - target[it]).pow(2) }) })
        assertEquals(tries, r.tries); assertTrue(tries <= 60)
        assertTrue(r.improved)
        assertTrue("${r.startScore} -> ${r.bestScore}", r.bestScore < 1.0)
    }

    @Test fun `with nothing to gain but noise, the start is what is given back`() {
        for (seed in 1..20) {
            val random = Random(seed)
            val start = doubleArrayOf(0.4, 0.6)
            val r = Tune.search(start, 30, { 5.0 + random.nextDouble() * 0.6 })
            if (!r.improved) assertArrayEquals(start, r.best, 0.0)
        }
    }

    @Test fun `under noise it is never worse than the start in truth`() {
        var worse = 0; var gained = 0.0
        for (seed in 1..40) {
            val random = Random(seed)
            val target = doubleArrayOf(random.nextDouble(), random.nextDouble(), random.nextDouble())
            fun truth(x: DoubleArray) = 8 * sqrt(x.indices.sumOf { (x[it] - target[it]).pow(2) })
            val start = doubleArrayOf(0.5, 0.5, 0.5)
            val r = Tune.search(start, 30, { truth(it) + (random.nextDouble() - 0.5) * 0.4 })
            if (truth(r.best) > truth(start) + 1e-9) worse++
            gained += truth(start) - truth(r.best)
        }
        println("noisy bowl, 40 runs: $worse worse than the start, mean gain ${gained / 40}")
        assertEquals(0, worse)
    }

    @Test fun `a tone knob that began at the end of its travel gains nothing by coming in`() {
        assertEquals(0.0, Tune.further(0.5, 1.0), 0.0)
        assertEquals(0.0, Tune.further(0.0, 1.0), 1e-9)
        assertEquals(Tune.extreme(1.0), Tune.further(1.0, 0.5), 1e-9)
        assertTrue(Tune.further(1.0, 0.9) in 0.01..Tune.extreme(1.0))
    }

    @Test fun `stopped or out of budget, it says why`() {
        var n = 0
        assertEquals(Tune.Why.STOPPED, Tune.search(doubleArrayOf(0.5), 30, { x -> n++; x[0] }, stopped = { n >= 3 }).why)
        assertEquals(Tune.Why.BUDGET, Tune.search(doubleArrayOf(0.9, 0.9, 0.9), 6, { x -> x.sum() }).why)
    }

    /** Other playing than the dry signal's: other notes at other times. */
    private fun otherPlaying(): FloatArray {
        val out = FloatArray(7 * rate)
        val random = Random(77)
        var at = 0
        while (at < out.size - rate) {
            val period = (rate / (82.0 * 2.0.pow(random.nextInt(0, 37) / 12.0))).toInt()
            val string = FloatArray(period) { random.nextFloat() * 2 - 1 }
            val length = rate / 6 + random.nextInt(rate / 2)
            for (i in 0 until length) { val k = i % period; out[at + i] += string[k] * 0.2f; string[k] = 0.498f * (string[k] + string[(k + 1) % period]) }
            at += length + random.nextInt(rate / 20)
        }
        return out
    }

    /** A made-up unit: three tone knobs, 0..1 for -12..+12 dB, and a soft clipper after them. */
    private fun unit(dry: FloatArray, k: DoubleArray): FloatArray {
        var x = Biquad.shelf(200.0, (k[0] - 0.5) * 24, high = false).run(dry)
        x = Biquad.peak(800.0, (k[1] - 0.5) * 24).run(x)
        x = Biquad.shelf(3000.0, (k[2] - 0.5) * 24, high = true).run(x)
        return FloatArray(x.size) { kotlin.math.tanh(x[it] * 4f) / 4 }
    }

    @Test fun `three tone knobs come closer to a recording of the same and of other playing`() {
        val dry = DrySignal.make()
        val cases = listOf(doubleArrayOf(0.75, 0.3, 0.7), doubleArrayOf(0.3, 0.7, 0.35), doubleArrayOf(0.6, 0.25, 0.8), doubleArrayOf(0.25, 0.6, 0.6))
        for (other in listOf(false, true)) {
            var before = 0.0; var after = 0.0; var errorBefore = 0.0; var errorAfter = 0.0; var tries = 0
            for (target in cases) {
                val reference = Profile.of(mono(unit(if (other) otherPlaying() else dry, target)))
                fun score(k: DoubleArray) = Comparison.of(reference, Profile.of(mono(unit(dry, k)))).score
                val start = doubleArrayOf(0.5, 0.5, 0.5)
                val r = Tune.search(start, 30, ::score, penalty = { x -> x.sumOf { Tune.extreme(it) } })
                before += score(start); after += score(r.best); tries += r.tries
                errorBefore += start.indices.sumOf { abs(start[it] - target[it]) } * 24 / 3
                errorAfter += r.best.indices.sumOf { abs(r.best[it] - target[it]) } * 24 / 3
                assertTrue(score(r.best) <= score(start) + 1e-9)
            }
            val n = cases.size
            println("${if (other) "other playing" else "same playing"}: score %.2f -> %.2f, knob error %.1f -> %.1f dB, %d tries".format(before / n, after / n, errorBefore / n, errorAfter / n, tries / n))
            assertTrue(after < before * if (other) 0.8 else 0.5)
        }
    }

    /** What a band adds: a kick and a snare, a bass guitar an octave under and cymbals. */
    private fun band(size: Int, seed: Int, bass: Boolean, guitars: Boolean): FloatArray {
        val r = Random(seed); val out = FloatArray(size)
        val beat = (rate * 0.41).toInt()
        val hiss = Biquad.shelf(6000.0, -30.0, high = false).run(FloatArray(size) { r.nextFloat() * 2 - 1 })
        for (b in 0 until size / beat) for (i in 0 until minOf(beat, size - b * beat)) {
            val t = i.toDouble() / rate; val at = b * beat + i
            out[at] += (0.5 * kotlin.math.exp(-t * 14) * sin(2 * PI * (52 * t + 1.2 * (1 - kotlin.math.exp(-t * 30))))).toFloat()
            out[at] += (0.10 * kotlin.math.exp(-(t % 0.205) * 25) * hiss[at]).toFloat()
        }
        if (bass) for (b in 0 until size / (beat * 2) + 1) { val f = 41.2 * 2.0.pow(r.nextInt(10) / 12.0)
            for (i in 0 until beat * 2) { val at = b * beat * 2 + i; if (at < size) { val t = i.toDouble() / rate
                out[at] += (0.22 * kotlin.math.exp(-t * 1.5) * (sin(2 * PI * f * t) + 0.5 * sin(4 * PI * f * t) + 0.2 * sin(6 * PI * f * t))).toFloat() } } }
        if (guitars) { val g = unit(otherPlaying(), doubleArrayOf(0.2, 0.7, 0.6)); for (i in out.indices) out[i] += g[i % g.size] }
        return out
    }

    /** What is heard of the difference between two settings of the knobs: the same playing through both, in third octaves. */
    private fun heard(played: FloatArray, a: DoubleArray, b: DoubleArray): Double {
        val x = Profile.of(mono(unit(played, a))).thirds; val y = Profile.of(mono(unit(played, b))).thirds
        val d = Profile.CENTRES.indices.filter { Profile.CENTRES[it] in 80.0..7000.0 }.map { x[it] - y[it] }; val m = d.average()
        return sqrt(d.sumOf { (it - m).pow(2) } / d.size)
    }

    @Test fun `a kick, a bass and cymbals beside it change nothing of a guitar's comparison, and a bass alone is no full mix`() {
        fun sine(hz: Double, gain: Double) = FloatArray(Audio.RATE * 3) { (gain * kotlin.math.sin(2 * Math.PI * hz * it / Audio.RATE) * (0.6 + 0.4 * kotlin.math.sin(it / 9000.0))).toFloat() }
        fun sum(vararg x: FloatArray) = FloatArray(x[0].size) { i -> x.sumOf { it[i].toDouble() }.toFloat() }
        val guitar = sum(sine(330.0, 0.1), sine(1000.0, 0.08), sine(3000.0, 0.04))
        val alone = Profile.of(mono(guitar)); val mix = Profile.of(mono(sum(guitar, sine(63.0, 0.2), sine(100.0, 0.1), sine(9000.0, 0.02))))
        val only = Wanted(Instrument.ELECTRIC_GUITAR, true)
        val c = Comparison.of(mix, alone, only)
        println("around it: spectrum %.2f spread %.2f; all of it %.2f".format(c.spectrumDb, c.spreadDb, Comparison.of(mix, alone).score))
        assertTrue("${c.score}", c.spreadDb < 0.5 && c.score < Comparison.of(mix, alone).score / 5)
        val bass = Profile.of(mono(sum(sine(63.0, 0.2), sine(125.0, 0.1), sine(700.0, 0.01))))
        assertTrue(Comparison.confidence(bass).second.any { "full mix" in it })
        assertTrue(Comparison.confidence(bass, Wanted(Instrument.BASS, false)).second.none { "full mix" in it })
    }

    @Test fun `for a guitar its own range brings the tone closer than the whole recording does, alone and in a band`() {
        val r = Random(41); val cases = Array(5) { DoubleArray(3) { 0.2 + 0.6 * r.nextDouble() } }
        val dry = DrySignal.make(); val played = otherPlaying(); val start = doubleArrayOf(0.5, 0.5, 0.5)
        val others = band(played.size, 9, bass = true, guitars = false); val loud = Profile.loudness(mono(others))
        fun off(over: Double?, only: Wanted?) = java.util.Arrays.stream(cases).parallel().mapToDouble { target ->
            val alone = unit(played, target); val g = if (over == null) 0f else 10.0.pow((Profile.loudness(mono(alone)) + over - loud) / 20).toFloat()
            val reference = Profile.of(mono(FloatArray(alone.size) { alone[it] + g * others[it] }))
            heard(played, target, Tune.search(start, 24, { k -> Comparison.of(reference, Profile.of(mono(unit(dry, k))), only).score },
                penalty = { x -> x.sumOf { Tune.extreme(it) } + if (only == null) 0.0 else Tune.away(x, start) }).best)
        }.sum() / cases.size
        val untouched = cases.sumOf { heard(played, start, it) } / cases.size
        fun guitar(mix: Boolean) = Wanted(Instrument.ELECTRIC_GUITAR, mix)
        val alone = off(null, guitar(false)); val whole = off(null, null); val mix = off(-6.0, guitar(true)); val mixWhole = off(-6.0, null)
        println("guitar, tone off by: untouched %.1f dB; alone %.1f (all of it %.1f); band 6 dB under %.1f (all of it %.1f)".format(untouched, alone, whole, mix, mixWhole))
        assertTrue(alone < whole && alone < untouched)
        assertTrue(mix < mixWhole && mix < untouched)
    }

    @Test fun `for an acoustic guitar a band the notes move counts for less than one they leave alone`() {
        fun profile(vararg up: Pair<Int, Double>) = Profile(9.0, -20.0, -6.0, DoubleArray(Profile.CENTRES.size) { b -> -20.0 + (up.toMap()[b] ?: 0.0) },
            List(3) { Array(Profile.SPREAD_EDGES.size - 1) { doubleArrayOf(-30.0, -25.0, -20.0) } }, 15.0, 20.0, null, null, null, null)
        val flat = profile(); val acoustic = Wanted(Instrument.ACOUSTIC_GUITAR, false); val electric = Wanted(Instrument.ELECTRIC_GUITAR, false)
        val low = profile(5 to 6.0); val mid = profile(9 to 6.0)      // 200 Hz and 500 Hz
        assertEquals(Comparison.of(flat, low, electric).score, Comparison.of(flat, mid, electric).score, 1e-9)
        assertTrue(Comparison.of(flat, mid, acoustic).score > 2 * Comparison.of(flat, low, acoustic).score)
        // its lowest strings are heard where it is alone, and left to the bass where others play
        val lowest = profile(2 to 6.0)
        assertTrue(Comparison.of(flat, lowest, acoustic).score > 0.1)
        assertEquals(0.0, Comparison.of(flat, lowest, Wanted(Instrument.ACOUSTIC_GUITAR, true)).score, 1e-9)
    }
}
