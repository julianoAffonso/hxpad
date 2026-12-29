package br.app.hxpad.core

import kotlin.math.abs

/**
 * A search for better values of a few knobs where each try costs seconds and is a little different every time it is measured.
 * A pattern search (Hooke and Jeeves) over knobs told as 0..1 of their allowed range: each knob a step up and down, then the
 * same move again while it pays, then finer steps. A try is taken only when it beats the best by more than the measurement's
 * own noise, and at the end the best is measured once more: if it is not better than the start, the start is what is given.
 */
object Tune {
    class Result(
        val best: DoubleArray,
        /** the measured score (penalty included) of the start and of [best]; the same number when nothing was gained */
        val startScore: Double, val bestScore: Double,
        /** measurements made */
        val tries: Int,
        val improved: Boolean,
        val why: Why,
        /** how far two measurements of the same settings were apart, as used */
        val noise: Double,
    )

    enum class Why { FINE_ENOUGH, BUDGET, STOPPED }

    fun interface Measure { fun score(x: DoubleArray): Double }

    private const val FIRST_STEP = 0.25
    private const val LAST_STEP = 0.03
    /** a gain smaller than this is not worth a knob moved */
    private const val LEAST_GAIN = 0.05

    /**
     * [start] in 0..1; [budget] measurements at most, four at least; [snap] gives the nearest value the knobs can hold;
     * [penalty] is added to a measurement and has no noise; [stopped] is asked before each one.
     */
    fun search(start: DoubleArray, budget: Int, measure: Measure, snap: (DoubleArray) -> DoubleArray = { it },
               penalty: (DoubleArray) -> Double = { 0.0 }, stopped: () -> Boolean = { false }, progress: (tries: Int, best: Double) -> Unit = { _, _ -> }): Result {
        require(start.isNotEmpty() && start.all { it in 0.0..1.0 } && budget >= 4)
        var tries = 0
        val seen = HashMap<List<Double>, Double>()
        fun run(x: DoubleArray): Double {
            val s = measure.score(x.copyOf()) + penalty(x)
            tries++
            return if (s.isNaN()) Double.POSITIVE_INFINITY else s
        }
        // the start twice: how much the same settings differ from one measurement to the next is what a gain has to beat
        val first = run(start); val again = run(start)
        val startScore = (first + again) / 2
        val noise = abs(first - again)
        val tolerance = maxOf(LEAST_GAIN, noise)
        var best = start.copyOf(); var bestScore = startScore
        seen[start.toList()] = startScore
        progress(tries, bestScore)
        var why = Why.FINE_ENOUGH
        /** one tried; null when nothing more may be tried */
        fun at(x: DoubleArray): Double? {
            val y = snap(DoubleArray(x.size) { x[it].coerceIn(0.0, 1.0) })
            seen[y.toList()]?.let { return it }
            if (stopped()) { why = Why.STOPPED; return null }
            if (tries >= budget - 1) { why = Why.BUDGET; return null }      // one is kept for the check at the end
            return run(y).also { seen[y.toList()] = it; progress(tries, minOf(bestScore, it)) }
        }
        fun take(x: DoubleArray): Boolean? {
            val s = at(x) ?: return null
            if (!(s < bestScore - tolerance)) return false
            best = snap(DoubleArray(x.size) { x[it].coerceIn(0.0, 1.0) }); bestScore = s
            return true
        }
        var step = FIRST_STEP
        val way = IntArray(start.size) { 1 }
        search@ while (step >= LAST_STEP) {
            val before = best.copyOf()
            var gained = false
            for (i in start.indices) {
                for (turn in 0..1) {
                    val x = best.copyOf().also { it[i] += way[i] * step }
                    val took = take(x) ?: break@search
                    if (took) { gained = true; break }
                    way[i] = -way[i]
                }
            }
            if (gained) {
                // the same move once more, while it keeps paying
                var last = before
                while (true) {
                    val x = DoubleArray(best.size) { best[it] + (best[it] - last[it]) }
                    last = best.copyOf()
                    if (take(x) != true) break
                }
                if (why != Why.FINE_ENOUGH) break
            } else step /= 2
        }
        var improved = !best.contentEquals(start)
        if (improved && !stopped()) {
            // the best was picked for scoring low, noise and all: measured again, it has to hold
            bestScore = (bestScore + run(best)) / 2
            if (!(bestScore < startScore - tolerance / 2)) improved = false
        } else if (improved) { why = Why.STOPPED; improved = false }
        if (!improved) { best = start.copyOf(); bestScore = startScore }
        progress(tries, bestScore)
        return Result(best, startScore, bestScore, tries, improved, why, noise)
    }

    /** What keeps a tone control from the ends of its travel unless that really pays: nothing in the middle 70 %, up to about 1 dB of score at the very end. */
    fun extreme(position: Double): Double = (abs(position - 0.5) * 2 - 0.7).coerceAtLeast(0.0).let { it * it * 12 }

    /** What a move costs where the playing compared is not the same: the notes ask for some of it, so only what pays well is gone far for (up to 1 dB for half a knob's reach). */
    fun away(at: DoubleArray, start: DoubleArray): Double = at.indices.sumOf { (at[it] - start[it]).let { d -> 4 * d * d } }

    /** [extreme], of a knob that began at [start]: only going further out costs, for coming back in is no gain of the sound's. */
    fun further(position: Double, start: Double): Double = (extreme(position) - extreme(start)).coerceAtLeast(0.0)
}
