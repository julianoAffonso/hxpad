package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.random.Random

/**
 * The dry signal played through the unit, made here so that no one's recording is in the app: plucked strings (Karplus and
 * Strong), a palm-muted run and a sweep. The same samples every time. No two notes are alike and none comes at a steady beat,
 * so that nothing in it looks like an echo.
 */
object DrySignal {
    private const val RATE = Audio.RATE
    /** the most it ever peaks at: -12 dBFS, about what a guitar's own signal reaches */
    const val PEAK = 0.25f

    private class Note(val at: Double, val hz: Double, val seconds: Double, val damping: Double, val level: Double)

    private val notes = listOf(
        Note(0.00, 82.41, 0.9, 0.996, 1.0), Note(0.41, 196.0, 0.5, 0.996, 0.7), Note(0.63, 246.94, 0.45, 0.995, 0.7),
        Note(1.17, 110.0, 0.16, 0.93, 0.9), Note(1.36, 116.54, 0.15, 0.93, 0.8), Note(1.49, 130.81, 0.17, 0.93, 0.9), Note(1.72, 98.0, 0.21, 0.93, 1.0),
        // a chord
        Note(2.09, 130.81, 1.0, 0.997, 0.6), Note(2.11, 164.81, 1.0, 0.997, 0.55), Note(2.13, 196.0, 1.0, 0.997, 0.55), Note(2.15, 261.63, 1.0, 0.997, 0.5),
        Note(3.28, 587.33, 0.32, 0.996, 0.8), Note(3.63, 659.25, 0.23, 0.996, 0.7), Note(3.87, 880.0, 0.71, 0.997, 0.8),
    )
    private const val SWEEP_AT = 4.75
    private const val SWEEP_SECONDS = 1.0
    const val SECONDS = 6.0

    fun make(): FloatArray {
        val out = FloatArray((SECONDS * RATE).toInt())
        notes.forEachIndexed { n, note ->
            val noise = Random(1000 + n)
            val period = (RATE / note.hz).toInt()
            val string = FloatArray(period) { noise.nextFloat() * 2 - 1 }
            val from = (note.at * RATE).toInt()
            val count = (note.seconds * RATE).toInt()
            var i = 0
            while (i < count && from + i < out.size) {
                val k = i % period
                val s = string[k]
                string[k] = (note.damping * 0.5 * (s + string[(k + 1) % period])).toFloat()
                val release = minOf(1.0, (count - i) / (0.02 * RATE))
                out[from + i] += (s * note.level * release).toFloat()
                i++
            }
        }
        // 80 Hz to 8 kHz, so every band has something
        val from = (SWEEP_AT * RATE).toInt()
        val count = (SWEEP_SECONDS * RATE).toInt()
        val rate = ln(8000.0 / 80) / SWEEP_SECONDS
        for (i in 0 until count) {
            val t = i.toDouble() / RATE
            val edge = minOf(1.0, i / (0.01 * RATE), (count - i) / (0.01 * RATE))
            out[from + i] += (0.25 * edge * sin(2 * PI * 80 * (exp(rate * t) - 1) / rate)).toFloat()
        }
        return leveled(out)
    }

    /** The [size] samples of [x] with the most in them, in steps of 10 ms: a take may begin with nothing but hiss. */
    fun loudest(x: FloatArray, size: Int): FloatArray {
        if (x.size <= size) return x.copyOf()
        val hop = RATE / 100
        val sums = DoubleArray(x.size + 1)
        for (i in x.indices) sums[i + 1] = sums[i] + x[i].toDouble() * x[i]
        val from = (0..(x.size - size) step hop).maxBy { sums[it + size] - sums[it] }
        return x.copyOfRange(from, from + size)
    }

    /** At [PEAK], with its start and its end faded; a quieter one of the person's own stays as loud as it is, a louder one is turned down. */
    fun leveled(x: FloatArray, turnUp: Boolean = true): FloatArray {
        val top = x.maxOf { abs(it) }
        val gain = if (top <= 0f) 0f else if (turnUp) PEAK / top else minOf(1f, PEAK / top)
        val fade = RATE / 100
        return FloatArray(x.size) { i -> x[i] * gain * minOf(1f, i.toFloat() / fade, (x.size - 1 - i).toFloat() / fade) }
    }
}
