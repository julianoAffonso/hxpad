package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

/** A recording to be looked at: one or two channels at [RATE], samples in -1..1. */
class Audio(val channels: List<FloatArray>) {
    init { require(channels.size in 1..2 && channels.all { it.size == channels[0].size }) }
    val frames get() = channels[0].size
    val seconds get() = frames.toDouble() / RATE
    val stereo get() = channels.size == 2
    fun mono(): FloatArray = if (!stereo) channels[0] else FloatArray(frames) { (channels[0][it] + channels[1][it]) / 2 }

    companion object {
        const val RATE = 48000
        /** as much of a recording as is looked at */
        const val MOST_SECONDS = 60

        /**
         * A .wav file the person chose, for looking at: its first two channels, at 48 kHz, at most [MOST_SECONDS] from where the
         * sound begins. The formats are [Wav]'s (PCM of 16, 24 or 32 bits and float32); anything else is refused with [Wav.Refused].
         */
        fun wav(file: ByteArray): Audio {
            val w = Wav.open(file)
            val frame = w.width * w.channels
            val all = (w.data.last + 1 - w.data.first) / frame
            if (all < 1) throw Wav.Refused("the .wav is empty")
            fun at(c: Int, i: Int) = w.read(w.data.first + i * frame + c * w.width)
            val used = minOf(2, w.channels)
            // silence before the music is not worth its place among the seconds read
            var first = 0
            while (first < all - 1 && (0 until used).all { kotlin.math.abs(at(it, first)) < 0.001f }) first++
            val count = minOf((all - first).toLong(), MOST_SECONDS.toLong() * w.rate).toInt()
            val read = List(used) { c -> FloatArray(count) { at(c, first + it) } }
            if (read.any { ch -> ch.any { !it.isFinite() } }) throw Wav.Refused("the .wav has samples that are not numbers")
            return Audio(read.map { resample(it, w.rate) })
        }

        /** A windowed sinc (Hann, 16 zero crossings a side): a straight line between samples would dull the highs that are being measured. */
        fun resample(x: FloatArray, rate: Int, to: Int = RATE): FloatArray {
            if (rate == to) return x
            val step = rate.toDouble() / to
            val cut = minOf(1.0, 1 / step)
            val half = 16 / cut
            var g = rate; var r = to; while (r != 0) { val n = g % r; g = r; r = n }
            val up = to / g; val down = rate / g
            // the same few places between two samples come again and again: their weights are worked out once
            if (up <= 1000) {
                val first = IntArray(up); val at = Array(up) { p ->
                    val f = p.toDouble() / up
                    first[p] = ceil(f - half).toInt()
                    val h = DoubleArray(floor(f + half).toInt() - first[p] + 1) { n -> val d = f - (first[p] + n)
                        (if (d == 0.0) 1.0 else sin(PI * cut * d) / (PI * cut * d)) * (0.5 + 0.5 * kotlin.math.cos(PI * d / half)) }
                    val all = h.sum(); for (n in h.indices) h[n] /= all
                    h
                }
                return FloatArray((x.size / step).toInt()) { i ->
                    val t = i.toLong() * down; val p = (t % up).toInt(); val from = (t / up).toInt() + first[p]; val h = at[p]
                    var sum = 0.0
                    for (n in h.indices) { val k = from + n; if (k in x.indices) sum += h[n] * x[k] }
                    sum.toFloat()
                }
            }
            return FloatArray((x.size / step).toInt()) { i ->
                val t = i * step
                var sum = 0.0; var weights = 0.0
                for (k in ceil(t - half).toInt()..floor(t + half).toInt()) {
                    val d = t - k
                    val s = if (d == 0.0) 1.0 else sin(PI * cut * d) / (PI * cut * d)
                    val h = s * (0.5 + 0.5 * kotlin.math.cos(PI * d / half))
                    weights += h
                    if (k in x.indices) sum += h * x[k]
                }
                (sum / weights).toFloat()
            }
        }
    }
}
