package br.app.hxpad.core

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A recording of one's own tone beside a reference: the parts of the difference, and one [score] of them, 0 for none, in rough
 * dB. The two need not be the same playing, and then nothing is compared moment by moment: only what is spread over the whole.
 */
class Comparison(
    val score: Double,
    /** root mean square of the third-octave differences once the levels are matched */
    val spectrumDb: Double,
    /** the same for how the short-time levels are spread, at three window lengths */
    val spreadDb: Double,
    /** per band of [Profile.CENTRES], reference less own; NaN where neither has anything to speak of */
    val bands: DoubleArray,
    val crestDb: Double,
    val dynamicsDb: Double,
    val only: Wanted? = null,
) {
    companion object {
        /** bands this far under the strongest are not compared: they are noise, or nothing */
        private const val FLOOR_DB = 45.0

        /**
         * [only]: the instrument the tone is for: its own bands alone are compared. Where others play in the reference too, what is of
         * the recording as a whole and not of a band (peaks, echo, tails, width) says nothing of it and is left out.
         */
        fun of(reference: Profile, own: Profile, only: Wanted? = null): Comparison {
            val its = Profile.CENTRES.indices.filter { only?.has(Profile.CENTRES[it]) != false }
            val top = maxOf(its.maxOf { reference.thirds[it] }, its.maxOf { own.thirds[it] })
            val raw = DoubleArray(reference.thirds.size) {
                if (it !in its || maxOf(reference.thirds[it], own.thirds[it]) < top - FLOOR_DB) Double.NaN
                // one that has nothing there differs by no more than the floor allows
                else maxOf(reference.thirds[it], top - FLOOR_DB) - maxOf(own.thirds[it], top - FLOOR_DB)
            }
            val counts = DoubleArray(raw.size) { if (raw[it].isNaN()) 0.0 else only?.instrument?.counts(it) ?: 1.0 }
            val mean = raw.indices.sumOf { if (counts[it] > 0) counts[it] * raw[it] else 0.0 } / counts.sum()      // loudness is matched already; what is left of the level is not the tone's shape
            val bands = DoubleArray(raw.size) { raw[it] - mean }
            val spectrum = sqrt(raw.indices.sumOf { if (counts[it] > 0) counts[it] * bands[it] * bands[it] else 0.0 } / counts.sum())
            val spreads = mutableListOf<Double>()
            for ((r, o) in reference.spreads.zip(own.spreads)) {
                val d = r.indices.filter { only == null || only.has(sqrt(Profile.SPREAD_EDGES[it] * Profile.SPREAD_EDGES[it + 1])) }.flatMap { b -> r[b].indices.filter { maxOf(r[b][it], o[b][it]) > top - FLOOR_DB - 10 }.map { maxOf(r[b][it], top - FLOOR_DB - 10) - maxOf(o[b][it], top - FLOOR_DB - 10) } }
                if (d.isNotEmpty()) { val m = d.average(); spreads += d.sumOf { abs(it - m) } / d.size }
            }
            val spread = if (spreads.isEmpty()) 0.0 else spreads.average()
            val crest = reference.crestDb - own.crestDb
            val dynamics = reference.dynamicsDb - own.dynamicsDb
            // where the notes weigh so much, everything else that goes by them leads the knobs away: only the bands are scored
            if (only?.instrument?.uneven == true) return Comparison(spectrum, spectrum, spread, bands, crest, dynamics, only)
            if (only?.mix == true || only?.separated == true) return Comparison(spectrum + 0.5 * spread, spectrum, spread, bands, crest, dynamics, only)
            var score = spectrum + 0.5 * spread + 0.15 * abs(crest) + 0.15 * abs(dynamics)
            val a = reference.echo; val b = own.echo
            score += when {
                a != null && b != null -> 2 * minOf(1.0, abs(log2(a.seconds / b.seconds)) * 4) + 3 * abs(a.gain - b.gain)
                a != null -> 2 + 3 * a.gain
                b != null -> 2 + 3 * b.gain
                else -> 0.0
            }
            val ra = reference.decaySeconds; val rb = own.decaySeconds
            if (ra != null && rb != null) score += 0.5 * minOf(2.0, abs(log2(ra / rb)))
            if (reference.widthDb != null && own.widthDb != null) score += 0.03 * abs(maxOf(reference.widthDb, -30.0) - maxOf(own.widthDb, -30.0))
            return Comparison(score, spectrum, spread, bands, crest, dynamics, only)
        }

        private class Region(val name: String, val from: Double, val to: Double)
        private val REGIONS = listOf(Region("the lows (60-200 Hz)", 55.0, 220.0), Region("the low mids (250-500 Hz)", 220.0, 560.0),
            Region("the mids (630 Hz-1.6 kHz)", 560.0, 1800.0), Region("the upper mids (2-4 kHz)", 1800.0, 4500.0), Region("the highs (5-10 kHz)", 4500.0, 11000.0))

        private fun tenth(x: Double) = (x * 10).roundToInt() / 10.0

        /** What differs, in words with numbers, the largest first: what an assistant that cannot hear is given. */
        fun words(reference: Profile, own: Profile, c: Comparison = of(reference, own)): List<String> {
            val out = mutableListOf<Pair<Double, String>>()
            for (r in REGIONS) {
                val inside = Profile.CENTRES.indices.filter { Profile.CENTRES[it] >= r.from && Profile.CENTRES[it] < r.to && !c.bands[it].isNaN() }
                if (inside.isEmpty()) continue
                val d = inside.sumOf { c.bands[it] } / inside.size
                if (abs(d) >= 1.5) out += abs(d) to "The recording has ${tenth(abs(d))} dB ${if (d > 0) "more" else "less"} than your tone in ${r.name}."
            }
            if (c.only?.mix == true || c.only?.separated == true) return out.sortedByDescending { it.first }.map { it.second }
            if (abs(c.crestDb) >= 2) out += abs(c.crestDb) / 2 to if (c.crestDb > 0) "Your tone is more compressed or distorted: its peaks stand ${tenth(c.crestDb)} dB less above the average than the recording's."
                else "Your tone is more open: its peaks stand ${tenth(-c.crestDb)} dB more above the average than the recording's (more gain or compression would close that)."
            val a = reference.echo; val b = own.echo
            if (a != null) out += 3.0 to "The recording seems to have an echo of about ${(a.seconds * 1000).roundToInt()} ms, ${tenth(-a.db)} dB under the note" +
                (if (b == null) "; none was found in your tone." else "; yours: ${(b.seconds * 1000).roundToInt()} ms, ${tenth(-b.db)} dB under.")
            else if (b != null) out += 2.0 to "Your tone has an echo of about ${(b.seconds * 1000).roundToInt()} ms; none was found in the recording (which does not prove there is none)."
            val ra = reference.decaySeconds; val rb = own.decaySeconds
            if (ra != null && rb != null && abs(log2(ra / rb)) > 0.5) out += abs(log2(ra / rb)) to "Tails die in about ${tenth(ra)} s in the recording and ${tenth(rb)} s in yours (reverb or sustain; playing changes this too)."
            val wa = reference.widthDb; val wb = own.widthDb
            if (wa != null && wb != null && abs(maxOf(wa, -30.0) - maxOf(wb, -30.0)) > 6) out += 0.5 to if (wa > wb) "The recording is wider in stereo than your tone." else "Your tone is wider in stereo than the recording."
            return out.sortedByDescending { it.first }.map { it.second }
        }

        /** Why not to lean on the numbers, and the word for how much to: never more than "medium", for the playing differs. */
        fun confidence(reference: Profile, only: Wanted? = null): Pair<String, List<String>> {
            val why = mutableListOf("The recording is other playing on another guitar: notes and pickups change these numbers as much as settings do.")
            var doubts = 0
            fun doubt(s: String) { why += s; doubts++ }
            if (only?.mix == true) {
                doubt("Others play in it: voice, drums and keys are still in the ${only.instrument.word.replace('_', ' ')}'s own range, and peaks, echo, tails and stereo were not compared. Where they are louder than it, the numbers lead the wrong way.")
                if (reference.seconds < 4) doubt("The recording is short (${tenth(reference.seconds)} s).")
                return "low" to why
            }
            if (only?.separated == true) {
                doubt("It was taken out of a song: a little of the others is left in it, and peaks, echo, tails and stereo were not compared." + if (only.instrument == Instrument.BASS) " A bass taken out so is still far off (about 3 dB, measured): do not set knobs by these numbers." else "")
                if (reference.seconds < 4) doubt("The recording is short (${tenth(reference.seconds)} s).")
                return "low" to why
            }
            if (reference.seconds < 4) doubt("The recording is short (${tenth(reference.seconds)} s).")
            val low = reference.thirds.take(2).max(); val mid = reference.thirds.drop(9).take(8).max()
            if (low > mid - 6 && only?.instrument != Instrument.BASS) doubt("It has a lot of very low sound, as a full mix with bass and drums has: the guitar alone is what compares well.")
            if (reference.widthDb != null && reference.widthDb > -10) doubt("It is widely spread in stereo, as a mix or a room is.")
            if (reference.peakDb > -0.1) doubt("It touches full scale: it may be clipped or heavily mastered.")
            if (reference.crestDb < 8) doubt("It is heavily compressed (mastering may have done this, not the guitar's sound).")
            return (if (doubts == 0) "medium" else "low") to why
        }
    }
}
