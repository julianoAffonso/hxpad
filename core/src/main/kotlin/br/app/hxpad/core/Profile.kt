package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A repeat heard in a recording: how long after, how much quieter (dB, below 0), and how far above chance it stood.
 * [more]: whether it goes on repeating (feedback); null where that could not be told.
 */
class Echo(val seconds: Double, val db: Double, val certainty: Double, val more: Boolean? = null) {
    val gain get() = 10.0.pow(db / 20)
}

/**
 * What can be said of one recording without knowing what was played: numbers that two recordings of different playing can be
 * compared by. Every level but [loudness] and [peakDb] is told relative to the loudness, so a louder recording is not another one.
 */
class Profile(
    val seconds: Double,
    /** ITU-R BS.1770 integrated loudness, gated, in LUFS (channels weighed equally) */
    val loudness: Double,
    val peakDb: Double,
    /** the long-term spectrum in third-octave bands centred on [CENTRES], dB relative to [loudness] */
    val thirds: DoubleArray,
    /** how the short-time level of each band is spread (its 25th, 50th and 90th percentile), at three window lengths */
    val spreads: List<Array<DoubleArray>>,
    /** peak over RMS of the parts that sound, dB */
    val crestDb: Double,
    /** 95th less 10th percentile of the level of 50 ms pieces that sound, dB */
    val dynamicsDb: Double,
    /** right less left, dB; null for one channel */
    val balanceDb: Double?,
    /** what differs between left and right relative to what they share, dB (very low: the same on both); null for one channel */
    val widthDb: Double?,
    val echo: Echo?,
    /** seconds for the tails to fall 60 dB, the instrument's own dying note included; null where none was long enough */
    val decaySeconds: Double?,
) {
    class Silent : Exception("nothing but silence")

    companion object {
        /** 63 Hz to 10 kHz */
        val CENTRES = DoubleArray(23) { 1000 * 2.0.pow((it - 12) / 3.0) }
        private const val RATE = Audio.RATE
        private val WINDOWS = intArrayOf(512, 2048, 8192)
        val SPREAD_EDGES = doubleArrayOf(80.0, 160.0, 315.0, 630.0, 1250.0, 2500.0, 5000.0, 10000.0)

        fun of(audio: Audio): Profile {
            val loud = loudness(audio)
            val peak = audio.channels.maxOf { c -> c.maxOf { abs(it) } }
            if (loud.isNaN() || peak <= 0f) throw Silent()
            val mono = audio.mono()
            // the windows overlap by far more than half: only then does every moment weigh the same, wherever the recording begins
            val long = power(audio, 8192, 1024)
            val mean = DoubleArray(long[0].size) { k -> long.sumOf { it[k] } / long.size }
            val thirds = DoubleArray(CENTRES.size) { db(band(mean, 8192, CENTRES[it] * 2.0.pow(-1 / 6.0), CENTRES[it] * 2.0.pow(1 / 6.0))) - loud }
            val spreads = WINDOWS.map { n ->
                val frames = if (n == 8192) long else power(audio, n, n / 8)
                Array(SPREAD_EDGES.size - 1) { b ->
                    val levels = DoubleArray(frames.size) { db(band(frames[it], n, SPREAD_EDGES[b], SPREAD_EDGES[b + 1])) - loud }
                    levels.sort()
                    doubleArrayOf(percentile(levels, 0.25), percentile(levels, 0.5), percentile(levels, 0.9))
                }
            }
            val pieces = pieces(audio, RATE / 20, RATE / 200)
            val top = pieces.maxOrNull() ?: throw Silent()
            val heard = pieces.filter { it > top - 40 }.toDoubleArray().also { it.sort() }
            val power = heard.sumOf { 10.0.pow(it / 10) } / heard.size
            val (balance, width) = if (!audio.stereo) null to null else {
                val l = audio.channels[0]; val r = audio.channels[1]
                var ll = 0.0; var rr = 0.0; var mm = 0.0; var ss = 0.0
                for (i in l.indices) { ll += l[i].toDouble() * l[i]; rr += r[i].toDouble() * r[i]; val m = (l[i] + r[i]) / 2.0; val s = (l[i] - r[i]) / 2.0; mm += m * m; ss += s * s }
                10 * log10((rr + 1e-12) / (ll + 1e-12)) to 10 * log10((ss + 1e-12) / (mm + 1e-12)).coerceAtLeast(-60.0)
            }
            return Profile(audio.seconds, loud, 20 * log10(peak.toDouble()), thirds, spreads, 20 * log10(peak.toDouble()) - 10 * log10(power),
                percentile(heard, 0.95) - percentile(heard, 0.1), balance, width, echo(mono), decay(mono))
        }

        private fun db(power: Double) = 10 * log10(power + 1e-20)

        fun percentile(sorted: DoubleArray, p: Double): Double {
            val at = p * (sorted.size - 1)
            val k = at.toInt()
            return if (k + 1 < sorted.size) sorted[k] + (sorted[k + 1] - sorted[k]) * (at - k) else sorted[k]
        }

        /** The mean square in dB of pieces of [size] samples every [hop], channels averaged. */
        fun pieces(audio: Audio, size: Int, hop: Int): DoubleArray {
            val n = if (audio.frames < size) 0 else (audio.frames - size) / hop + 1
            return DoubleArray(n) { p ->
                var sum = 0.0
                for (c in audio.channels) for (i in p * hop until p * hop + size) sum += c[i].toDouble() * c[i]
                db(sum / size / audio.channels.size)
            }
        }

        /**
         * The power spectra of windows of [n] samples (Hann), the channels' powers averaged (so nothing cancels between them),
         * scaled so that the bins of a band add to that band's mean square. Windows 40 dB under the loudest are left out: the
         * rests between notes are not the tone.
         */
        private fun power(audio: Audio, n: Int, hop: Int): List<DoubleArray> {
            val window = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
            val scale = 2.0 / (n * window.sumOf { it * it })
            // from before the first sample to past the last: a note at the very edge weighs what it would in the middle
            val before = n - hop
            val count = (audio.frames + before - 1) / hop + 1
            val frames = (0 until count).map { f ->
                val out = DoubleArray(n / 2 + 1)
                for (c in audio.channels) {
                    val re = DoubleArray(n) { i -> val at = f * hop + i - before; if (at in c.indices) c[at] * window[i] else 0.0 }
                    val im = DoubleArray(n)
                    Fft.run(re, im)
                    for (k in out.indices) out[k] += (re[k] * re[k] + im[k] * im[k]) * scale / audio.channels.size
                }
                out
            }
            val loudest = frames.maxOf { it.sum() }
            return frames.filter { it.sum() >= loudest * 1e-4 }
        }

        /** The power between [from] and [to] Hz: a bin that straddles an edge counts by the part of it inside, so narrow bands are right too. */
        private fun band(power: DoubleArray, n: Int, from: Double, to: Double): Double {
            val wide = RATE.toDouble() / n
            var sum = 0.0
            for (k in (from / wide - 0.5).toInt().coerceAtLeast(0)..minOf(power.size - 1, (to / wide + 0.5).toInt())) {
                val inside = minOf(to, (k + 0.5) * wide) - maxOf(from, (k - 0.5) * wide)
                if (inside > 0) sum += power[k] * inside / wide
            }
            return sum
        }

        // ---- loudness

        /** ITU-R BS.1770-4: the two K-weighting filters at 48 kHz, 400 ms blocks every 100 ms, gates at -70 LUFS and 10 LU below. NaN when nothing is over the gate. */
        fun loudness(audio: Audio): Double {
            val weighted = audio.channels.map { c ->
                biquad(biquad(c, 1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585),
                    1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621)
            }
            // a file shorter than a block is one block
            val size = minOf(RATE * 2 / 5, audio.frames); val hop = RATE / 10
            if (size < 1) return Double.NaN
            val blocks = (0..(audio.frames - size) / hop).map { b -> weighted.sumOf { c -> var s = 0.0; for (i in b * hop until b * hop + size) s += c[i].toDouble() * c[i]; s / size } }
            fun lufs(p: Double) = -0.691 + 10 * log10(p + 1e-20)
            val over = blocks.filter { lufs(it) > -70 }
            if (over.isEmpty()) return Double.NaN
            val gate = lufs(over.average()) - 10
            return lufs(over.filter { lufs(it) > gate }.average())
        }

        private fun biquad(x: FloatArray, b0: Double, b1: Double, b2: Double, a1: Double, a2: Double): FloatArray {
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            return FloatArray(x.size) { i ->
                val y = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = x[i].toDouble(); y2 = y1; y1 = y
                y.toFloat()
            }
        }

        // ---- repeats and tails

        /**
         * A repeat of the signal after a fixed time shows in the real cepstrum (the spectrum of the log spectrum) as a peak at
         * that time, about as high as the repeat is strong. The cepstra of overlapping pieces are averaged: the repeat stays put,
         * the notes do not. Times under 60 ms are a note's own pitch or the room, and are not looked at.
         */
        fun echo(mono: FloatArray): Echo? {
            val from = RATE * 60 / 1000
            val to = minOf(RATE * 3 / 2, mono.size / 2)
            if (to <= from * 2) return null
            var piece = 1 shl 17
            while (piece > mono.size && piece > 1 shl 14) piece /= 2
            val n = piece * 2
            // twice as far as the times looked at, to see whether a repeat has one of its own
            val far = minOf(to * 2, piece * 3 / 4)
            val sum = DoubleArray(far + 1)
            var count = 0; var weight = 0.0
            var at = 0
            while (at == 0 || at + piece / 2 < mono.size) {
                val re = DoubleArray(n) { i -> if (i < piece && at + i < mono.size) mono[at + i].toDouble() else 0.0 }
                val im = DoubleArray(n)
                Fft.run(re, im)
                var total = 0.0
                for (k in 0 until n) { re[k] = re[k] * re[k] + im[k] * im[k]; total += re[k] }
                if (total > 1e-9) {
                    val floor = total / n * 1e-7
                    for (k in 0 until n) re[k] = ln(re[k] + floor)
                    im.fill(0.0)
                    Fft.run(re, im)      // the log spectrum is even, so this is its inverse but for the 1/n
                    for (q in 0..far) sum[q] += re[q] / n * total
                    count++; weight += total
                }
                at += piece / 2
            }
            if (count == 0) return null
            var best = from
            for (q in from..to) if (sum[q] > sum[best]) best = q
            val spread = DoubleArray(to - from + 1) { abs(sum[from + it]) / weight }.also { it.sort() }
            val usual = percentile(spread, 0.5) * 1.4826 + 1e-12
            val gain = sum[best] / weight
            val certainty = gain / usual
            // a chance peak among some 70,000 times stands about 5 usual spreads high; under a tenth a repeat is not heard as one
            // of a piece, only what is that much short of its end has its repeat inside the same piece: the peak is that much low
            val level = gain / (1 - best.toDouble() / piece).coerceAtLeast(0.4)
            return if (certainty < 7 || gain < 0.08) null else Echo(best.toDouble() / RATE, 20 * log10(level.coerceAtMost(1.0)), certainty,
                again(sum, best, far, weight, level, usual, piece))
        }

        /**
         * What stands at twice the repeat's time. A repeat of a repeat (feedback) stands there above zero; a single one stands
         * below it, by half its own level squared. Between the two, or too far to be seen, it is not told.
         */
        private fun again(sum: DoubleArray, best: Int, far: Int, weight: Double, level: Double, usual: Double, piece: Int): Boolean? {
            val at = best * 2
            if (at + 2 > far) return null
            val there = (at - 2..at + 2).map { sum[it] / weight }.maxBy { abs(it) } / (1 - at.toDouble() / piece).coerceAtLeast(0.4)
            val alone = -level * level / 2
            return when {
                there > 4 * usual -> true
                there < -4 * usual && there > alone * 2 -> false
                else -> null
            }
        }

        /** Runs where the level only falls, at least 20 dB of them: a line through each, and the middle one of their times to -60 dB. */
        fun decay(mono: FloatArray): Double? {
            val levels = pieces(Audio(listOf(mono)), RATE / 50, RATE / 100)
            if (levels.size < 20) return null
            val top = levels.max()
            val times = mutableListOf<Double>()
            var i = 0
            while (i < levels.size - 1) {
                if (levels[i] < top - 20 || levels[i + 1] >= levels[i]) { i++; continue }
                var low = levels[i]; var j = i
                while (j + 1 < levels.size && levels[j + 1] < low + 1.5 && levels[j + 1] > top - 70) { j++; low = minOf(low, levels[j]) }
                if (levels[i] - low >= 20 && j - i >= 15) {
                    // from 3 dB down to 25 dB down: after the attack, before the noise
                    val part = (i..j).filter { levels[it] <= levels[i] - 3 && levels[it] >= levels[i] - 25 }
                    if (part.size >= 5) {
                        val mx = part.average(); val my = part.sumOf { levels[it] } / part.size
                        val slope = part.sumOf { (it - mx) * (levels[it] - my) } / part.sumOf { (it - mx) * (it - mx) } * 100      // dB a second
                        if (slope < -1) times += -60 / slope
                    }
                }
                i = j + 1
            }
            if (times.isEmpty()) return null
            times.sort()
            return times[times.size / 2]
        }
    }
}

/** The radix-2 Fourier transform, in place; [re] and [im] hold a power of two of samples. */
object Fft {
    /** the cosines and sines of each size, made once: one recording takes tens of thousands of transforms of a few sizes */
    private val turns = java.util.concurrent.atomic.AtomicReferenceArray<Pair<DoubleArray, DoubleArray>>(32)
    private fun turns(size: Int): Pair<DoubleArray, DoubleArray> {
        val at = Integer.numberOfTrailingZeros(size)
        // one of the echo's lengths would keep megabytes for good
        if (at > 13) return made(size)
        return turns[at] ?: made(size).also { turns[at] = it }
    }
    private fun made(size: Int): Pair<DoubleArray, DoubleArray> { val angle = -2 * PI / size; return DoubleArray(size / 2) { cos(angle * it) } to DoubleArray(size / 2) { sin(angle * it) } }

    fun run(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        require(n and (n - 1) == 0 && im.size == n)
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val (cs, sn) = turns(size)
            var start = 0
            while (start < n) {
                for (k in 0 until half) {
                    val a = start + k; val b = a + half
                    val r = re[b] * cs[k] - im[b] * sn[k]; val m = re[b] * sn[k] + im[b] * cs[k]
                    re[b] = re[a] - r; im[b] = im[a] - m; re[a] += r; im[a] += m
                }
                start += size
            }
            size *= 2
        }
    }
}
