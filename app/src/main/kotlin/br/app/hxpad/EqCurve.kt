package br.app.hxpad

import kotlin.math.log10
import kotlin.math.pow

/**
 * What the Global EQ's values do to each frequency, in dB, for its drawing: three parametric bands (a bell at the band's
 * frequency, as high as its gain and as narrow as its Q) between a low cut and a high cut.
 *
 * The shapes are the textbook ones, as an analog EQ has them: the unit's own filters were not measured, so the drawing shows
 * where each band acts and by how much, not the unit's response to a fraction of a dB. A cut is taken as 12 dB per octave.
 */
object EqCurve {
    class Band(val freq: Float, val gain: Float, val q: Float)

    /** A bell: [Band.gain] dB at [Band.freq], back to nothing away from it. */
    fun bell(f: Float, band: Band): Float {
        if (band.gain == 0f || band.freq <= 0f || band.q <= 0f) return 0f
        val a = 10.0.pow(band.gain / 40.0)
        val x = (f / band.freq).toDouble()
        val across = (1 - x * x).pow(2)
        return (10 * log10((across + (a * x / band.q).pow(2)) / (across + (x / (a * band.q)).pow(2)))).toFloat()
    }

    /** A low cut at [corner]: 3 dB down there, 12 dB more with each octave below. */
    fun lowCut(f: Float, corner: Float): Float = if (corner <= 0f) 0f else (f / corner).toDouble().pow(4).let { (10 * log10(it / (1 + it))).toFloat() }

    /** A high cut at [corner]: 3 dB down there, 12 dB more with each octave above. */
    fun highCut(f: Float, corner: Float): Float = if (corner <= 0f) 0f else (-10 * log10(1 + (f / corner).toDouble().pow(4))).toFloat()

    /** The whole EQ at [f] Hz. A cut that was not read ([Float.NaN]) is left out. */
    fun db(f: Float, lowCut: Float, bands: List<Band>, highCut: Float): Float =
        (if (lowCut.isNaN()) 0f else lowCut(f, lowCut)) + bands.sumOf { bell(f, it).toDouble() }.toFloat() + (if (highCut.isNaN()) 0f else highCut(f, highCut))
}
