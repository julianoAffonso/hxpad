package br.app.hxpad.core

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The instrument a tone is for, and the part of the spectrum in Hz it is compared in. A guitar's own playing is under and over it
 * too, but what is there is more of the notes, the kick, the bass and the cymbals than of the tone: compared in it alone the knobs
 * found sound closer, with the guitar alone and more so with others playing (MeasureTest). A bass alone does best with all of it.
 */
enum class Instrument(val word: String, val from: Double, val to: Double) {
    ELECTRIC_GUITAR("electric_guitar", 145.0, 5600.0),
    ACOUSTIC_GUITAR("acoustic_guitar", 145.0, 7100.0),
    BASS("bass", 55.0, 11000.0);

    fun has(hz: Double) = hz >= from && hz < to

    /**
     * How much a band of [Profile.CENTRES] counts when two takes are compared: less where the notes played move it more than the
     * tone does. For an acoustic guitar that was measured (nine takes of three players, every two of them compared, 1/dB²): one
     * song or another alone moves its spectrum by 3.6 to 3.9 dB, twice what tone knobs are asked to make up for.
     */
    fun counts(band: Int): Double = if (this != ACOUSTIC_GUITAR) 1.0 else MOVED.getOrNull(band - MOVED_FROM)?.let { 1 / (it * it) } ?: 0.0

    /** whether the bands count unequally */
    val uneven get() = this == ACOUSTIC_GUITAR

    private companion object {
        /** the band at 100 Hz; from there on, how far the notes alone move each, dB */
        const val MOVED_FROM = 2
        val MOVED = doubleArrayOf(6.8, 6.1, 3.9, 4.8, 4.7, 3.2, 2.5, 1.6, 2.5, 2.9, 2.4, 2.7, 2.9, 3.5, 4.5, 3.6, 3.8, 3.9, 3.7)
    }
}

/** [mix]: others play in the recording too. [separated]: they did, and it was taken out of them: a little of them is left, and what is of a whole recording is not sure. */
class Wanted(val instrument: Instrument, val mix: Boolean, val separated: Boolean = false) {
    /** Alone, an acoustic guitar is heard down to its lowest strings, at the little those count for ([Instrument.counts]); among others that is the bass's and the kick's. */
    val from get() = if (instrument.uneven && !mix) 90.0 else instrument.from
    val to get() = instrument.to
    fun has(hz: Double) = hz >= from && hz < to
}

/**
 * What a recording someone wants a tone like can tell to whoever cannot hear it: its [Profile] read in a musician's terms.
 * These are rough readings of the recording, not settings of an amp.
 */
object Reference {
    /** a range of the spectrum as musicians call it: the third-octave bands of [Profile.CENTRES] from [from] up to [to] Hz */
    class Range(val name: String, val hz: String, val from: Double, val to: Double)
    val RANGES = listOf(Range("bass", "63-200 Hz", 55.0, 220.0), Range("low_mids", "250-500 Hz", 220.0, 560.0), Range("mids", "630 Hz-1.6 kHz", 560.0, 1800.0),
        Range("presence", "2-4 kHz", 1800.0, 4500.0), Range("brilliance", "5-10 kHz", 4500.0, 11000.0))

    /** Each range's level per third octave, dB under the strongest range (which is 0). Noise of equal power per octave reads even. */
    fun balance(p: Profile, only: Instrument? = null): List<Pair<Range, Double>> {
        fun inside(r: Range) = Profile.CENTRES.indices.filter { Profile.CENTRES[it] >= r.from && Profile.CENTRES[it] < r.to && only?.has(Profile.CENTRES[it]) != false }
        val ranges = RANGES.filter { inside(it).isNotEmpty() }
        val levels = ranges.map { r ->
            val inside = inside(r)
            10 * log10(inside.sumOf { 10.0.pow(p.thirds[it] / 10) } / inside.size + 1e-20)
        }
        val top = levels.max()
        return ranges.indices.map { ranges[it] to maxOf(levels[it] - top, -60.0) }
    }

    /** The centre of the highest third octave within 30 dB of the strongest one: where the top end gives out. */
    fun top(p: Profile): Double = Profile.CENTRES[p.thirds.indices.last { p.thirds[it] > p.thirds.max() - 30 }]

    /** How far the peaks stand above the average: what distortion, compression and mastering all press down. */
    enum class Peaks { PRESSED, SOME, OPEN }
    fun peaks(p: Profile) = if (p.crestDb < 9) Peaks.PRESSED else if (p.crestDb < 14) Peaks.SOME else Peaks.OPEN

    /**
     * The beat, in beats a minute from 70 to 170 (half or double of it may be the one felt), from how regularly notes or hits
     * begin. Null unless it stands out clearly, and always for less than eight seconds.
     */
    fun tempo(audio: Audio): Double? {
        if (audio.seconds < 8) return null
        val levels = Profile.pieces(audio, Audio.RATE / 50, Audio.RATE / 100)
        val top = levels.max()
        fun level(i: Int) = maxOf(levels[i], top - 40)
        // what rises is a beginning; a few dB are a tremolo's or a beating chord's, not a note's
        val rise = DoubleArray(levels.size) { if (it == 0) 0.0 else maxOf(level(it) - level(it - 1) - 3, 0.0) }
        val beginnings = (1 until rise.size).count { rise[it] > 0 && rise[it - 1] == 0.0 }
        if (beginnings < 12) return null
        val soft = DoubleArray(rise.size) { (rise.getOrElse(it - 1) { 0.0 } + 2 * rise[it] + rise.getOrElse(it + 1) { 0.0 }) / 4 }
        val mean = soft.average()
        val x = DoubleArray(soft.size) { soft[it] - mean }
        val energy = x.sumOf { it * it } / x.size
        if (energy <= 1e-9) return null
        fun alike(lag: Int): Double { var s = 0.0; for (i in lag until x.size) s += x[i] * x[i - lag]; return s / (x.size - lag) / energy }
        val lags = 25..130
        val r = DoubleArray(lags.last + 2) { if (it >= lags.first - 1) alike(it) else 0.0 }
        val peaks = lags.filter { r[it] >= r[it - 1] && r[it] >= r[it + 1] }
        val best = peaks.maxOfOrNull { r[it] } ?: return null
        if (best < 0.3) return null
        // of the times that repeat about as well, the shortest is the beat; longer ones are whole numbers of it
        val lag = peaks.first { r[it] >= best * 0.8 }
        val bend = r[lag - 1] - 2 * r[lag] + r[lag + 1]
        var bpm = 6000 / (lag + if (bend < 0) 0.5 * (r[lag - 1] - r[lag + 1]) / bend else 0.0)
        while (bpm < 70) bpm *= 2
        while (bpm >= 170) bpm /= 2
        return (bpm * 10).roundToInt() / 10.0
    }
}
