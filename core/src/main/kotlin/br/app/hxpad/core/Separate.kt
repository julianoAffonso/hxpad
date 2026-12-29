package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * One instrument taken out of a song, by a model that was trained for it (Demucs, htdemucs_6s). The model itself is run by whoever
 * is [Net]; what goes around it is here, as in the original: the song in stretches that overlap, each with its spectrum, and
 * back. It works at 44.1 kHz, on [LENGTH] samples at a time.
 */
class Separate(private val net: Net) {
    /** What the model gives for one stretch: [spectrum] is left real, left imaginary, right real, right imaginary, each [BINS] by [FRAMES]; [wave] left, then right. */
    fun interface Net { fun run(spectrum: FloatArray, wave: FloatArray, source: Int): Pair<FloatArray, FloatArray> }
    class Stopped : Exception("stopped")

    /** [audio] with [instrument] alone, as loud as it is there. [on]: called before each stretch with how many are done and of how many; false stops it. */
    fun of(audio: Audio, instrument: Instrument, on: (Int, Int) -> Boolean = { _, _ -> true }): Audio {
        val left = Audio.resample(audio.channels[0], Audio.RATE, RATE)
        val right = if (audio.stereo) Audio.resample(audio.channels[1], Audio.RATE, RATE) else left
        val size = left.size
        // the whole song at one level, as the model was taught
        var mean = 0.0; for (i in 0 until size) mean += (left[i] + right[i]) / 2.0; mean /= size
        var power = 0.0; for (i in 0 until size) { val d = (left[i] + right[i]) / 2.0 - mean; power += d * d }
        val level = sqrt(power / size) + 1e-8
        val out = Array(2) { FloatArray(size) }; val weights = FloatArray(size)
        val starts = generateSequence(0) { it + STEP }.takeWhile { it == 0 || it + LENGTH - STEP < size }.toList()
        for ((n, start) in starts.withIndex()) {
            if (!on(n, starts.size)) throw Stopped()
            val wave = FloatArray(2 * LENGTH)
            for (i in 0 until minOf(LENGTH, size - start)) { wave[i] = ((left[start + i] - mean) / level).toFloat(); wave[LENGTH + i] = ((right[start + i] - mean) / level).toFloat() }
            val (its, more) = net.run(spectrum(wave), wave, if (instrument == Instrument.BASS) BASS else GUITAR)
            back(its, more)
            for (i in 0 until minOf(LENGTH, size - start)) {
                // a stretch counts most in its middle
                val w = minOf(i + 1, LENGTH - i).toFloat() / (LENGTH / 2)
                out[0][start + i] += w * more[i]; out[1][start + i] += w * more[LENGTH + i]; weights[start + i] += w
            }
        }
        val made = out.map { c -> FloatArray(size) { (c[it] / weights[it] * level + mean).toFloat() } }
        return Audio((if (audio.stereo) made else made.take(1)).map { Audio.resample(it, RATE, Audio.RATE) })
    }

    companion object {
        const val RATE = 44100
        /** 7.8 s, the stretch the model was made for */
        const val LENGTH = 343980
        const val BINS = 2048
        const val FRAMES = 336
        private const val STEP = LENGTH / 4 * 3
        private const val HOP = 1024
        private const val SIZE = 4096
        /** the frames begin this much before the sound */
        private const val BEFORE = 1536
        /** among the model's six: drums, bass, other, vocals, guitar, piano */
        const val BASS = 1
        const val GUITAR = 4
        private val WINDOW = DoubleArray(SIZE) { 0.5 - 0.5 * cos(2 * PI * it / SIZE) }

        /** Both channels at once: one goes in as the real part and the other as the imaginary one. */
        internal fun spectrum(wave: FloatArray): FloatArray {
            val out = FloatArray(4 * BINS * FRAMES)
            val re = DoubleArray(SIZE); val im = DoubleArray(SIZE); val scale = 1 / sqrt(SIZE.toDouble())
            for (t in 0 until FRAMES) {
                for (n in 0 until SIZE) {
                    // past either end the sound is mirrored
                    var i = t * HOP - BEFORE + n
                    if (i < 0) i = -i else if (i >= LENGTH) i = 2 * (LENGTH - 1) - i
                    re[n] = wave[i] * WINDOW[n]; im[n] = wave[LENGTH + i] * WINDOW[n]
                }
                Fft.run(re, im)
                for (k in 0 until BINS) {
                    val m = (SIZE - k) % SIZE; val at = k * FRAMES + t; val part = BINS * FRAMES
                    out[at] = ((re[k] + re[m]) / 2 * scale).toFloat(); out[part + at] = ((im[k] - im[m]) / 2 * scale).toFloat()
                    out[2 * part + at] = ((im[k] + im[m]) / 2 * scale).toFloat(); out[3 * part + at] = ((re[m] - re[k]) / 2 * scale).toFloat()
                }
            }
            return out
        }

        /** The sound of [spectrum], added to [wave]. */
        internal fun back(spectrum: FloatArray, wave: FloatArray) {
            val re = DoubleArray(SIZE); val im = DoubleArray(SIZE); val part = BINS * FRAMES
            // the four windows over every sample, squared, add up to 1.5
            val scale = 1 / sqrt(SIZE.toDouble()) / 1.5
            for (t in 0 until FRAMES) {
                re[BINS] = 0.0; im[BINS] = 0.0
                for (k in 0 until BINS) {
                    val at = k * FRAMES + t
                    val a = spectrum[at].toDouble(); val b = if (k == 0) 0.0 else spectrum[part + at].toDouble()
                    val c = spectrum[2 * part + at].toDouble(); val d = if (k == 0) 0.0 else spectrum[3 * part + at].toDouble()
                    // left + i right, and its mirror; upside down (the conjugate), so that the same transform goes back
                    re[k] = a - d; im[k] = -(b + c)
                    if (k > 0) { re[SIZE - k] = a + d; im[SIZE - k] = -(c - b) }
                }
                Fft.run(re, im)
                for (n in 0 until SIZE) {
                    val i = t * HOP - BEFORE + n
                    if (i in 0 until LENGTH) { wave[i] += (re[n] * WINDOW[n] * scale).toFloat(); wave[LENGTH + i] += (-im[n] * WINDOW[n] * scale).toFloat() }
                }
            }
        }
    }
}
