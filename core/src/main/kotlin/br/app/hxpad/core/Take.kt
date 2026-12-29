package br.app.hxpad.core

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * A person's own playing taken from the unit's dry input a little at a time ([add]): it waits for the first note, keeps
 * [seconds] from just before it and then is done. No hand has to leave the guitar to start it.
 */
class Take(val seconds: Double) {
    enum class Phase { WAITING, PLAYING, DONE }

    var phase = Phase.WAITING; private set
    /** the level of the last piece, dBFS; [NOTHING] for exact silence */
    var level = NOTHING; private set
    /** the highest sample of the last piece, dBFS */
    var peak = NOTHING; private set
    /** whether anything but exact zeros came at all */
    var alive = false; private set
    /** whether it touched full scale */
    var clipped = false; private set
    /** how much was listened to before the first note, seconds */
    val waited get() = before.toDouble() / RATE
    val left get() = seconds - (got.toDouble() / RATE).coerceAtMost(seconds)

    private var before = 0L
    private var got = 0
    private val l = FloatArray((seconds * RATE).toInt()); private val r = FloatArray(l.size)
    private var earlierL = FloatArray(0); private var earlierR = FloatArray(0)
    /** the levels of the last pieces before the first note: the hiss a note has to stand out of */
    private val hiss = ArrayDeque<Double>()
    /** for how many samples on end it has been as loud as playing is */
    private var loud = 0

    /** One more piece of both channels, all of one length. False once it is done. */
    fun add(left: FloatArray, right: FloatArray): Boolean {
        if (phase == Phase.DONE) return false
        val top = maxOf(left.maxOfOrNull { abs(it) } ?: 0f, right.maxOfOrNull { abs(it) } ?: 0f)
        if (top > 0f) alive = true
        level = maxOf(rms(left), rms(right)); peak = if (top <= 0f) NOTHING else 20 * log10(top.toDouble())
        if (phase == Phase.WAITING) {
            val floor = if (hiss.size < HISS) Double.NaN else hiss.sorted()[hiss.size / 2]
            loud = if (level > PLAYED) loud + left.size else 0
            // somebody who was already playing stands out of nothing: that it is loud, and stays so, tells it
            if (loud < STAYS && (floor.isNaN() || level < LEAST || level < floor + ABOVE)) {
                before += left.size
                hiss.addLast(level); if (hiss.size > 4 * HISS) hiss.removeFirst()
                earlierL = (earlierL + left).let { it.copyOfRange(maxOf(0, it.size - LEAD), it.size) }
                earlierR = (earlierR + right).let { it.copyOfRange(maxOf(0, it.size - LEAD), it.size) }
                return true
            }
            phase = Phase.PLAYING
            keep(earlierL, earlierR)
        }
        if (top >= 0.999f) clipped = true
        keep(left, right)
        if (got == l.size) phase = Phase.DONE
        return phase != Phase.DONE
    }

    private fun keep(left: FloatArray, right: FloatArray) {
        val n = minOf(left.size, l.size - got)
        left.copyInto(l, got, 0, n); right.copyInto(r, got, 0, n); got += n
    }

    /** What was taken, as one channel: both together, or the one that is played into where the other has nothing to speak of. */
    fun audio(): Audio {
        check(phase == Phase.DONE)
        val a = rms(l); val b = rms(r)
        return Audio(listOf(if (a > b + ALONE) l else if (b > a + ALONE) r else FloatArray(l.size) { (l[it] + r[it]) / 2 }))
    }

    /** What is wrong with it, if anything: it is kept from being used, and the person plays again. */
    enum class Fault { CLIPPED, QUIET, GAPS }

    fun fault(): Fault? {
        val x = audio().channels[0]
        if (clipped) return Fault.CLIPPED
        if (rms(x) < QUIET) return Fault.QUIET
        // stopped after a few notes: most of it is nothing, and what is compared would be the silence
        val pieces = (0 until x.size / PIECE).map { rms(x.copyOfRange(it * PIECE, (it + 1) * PIECE)) }
        val top = pieces.max()
        return if (pieces.count { it > top - 40 } < pieces.size * 0.6) Fault.GAPS else null
    }

    companion object {
        private const val RATE = Audio.RATE
        const val NOTHING = -200.0
        /** a first note is at least this loud, and this far above the hiss before it (dB) */
        private const val LEAST = -60.0
        private const val ABOVE = 15.0
        /** no hiss is this loud (dBFS): held for half a second it is playing */
        private const val PLAYED = -35.0
        private const val STAYS = RATE / 2
        /** pieces of hiss heard before a note is looked for */
        private const val HISS = 10
        /** kept of what came before the first note: its attack begins there */
        private const val LEAD = RATE / 10
        private const val PIECE = RATE / 10
        private const val ALONE = 20.0
        private const val QUIET = -50.0

        fun rms(x: FloatArray): Double { if (x.isEmpty()) return NOTHING; val p = x.sumOf { it.toDouble() * it } / x.size; return if (p <= 0) NOTHING else 20 * log10(sqrt(p)) }
    }
}
