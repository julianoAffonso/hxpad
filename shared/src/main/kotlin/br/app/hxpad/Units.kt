package br.app.hxpad

import java.util.Locale
import kotlin.math.abs

/** A value as a player reads it: the number (or the word that stands for it) and its unit, when it has one. */
data class Reading(val text: String, val unit: String = "") {
    override fun toString() = if (unit.isEmpty()) text else "$text $unit"
}

/**
 * How a block's continuous value is read and typed. The unit stores a time in seconds, a mix from 0 to 1 and a frequency in
 * hertz; its screen shows milliseconds, a percentage and kilohertz. The firmware says of each knob which kind it is
 * ([Catalog.Knob.display]), and this follows the unit's screen: the same words at the ends too ("Off" for a low cut at its
 * lowest, "Center" for a pan in the middle).
 */
object Units {
    /** A number with no unit known, as the unit keeps it: four figures that count, no zeros after them ("300", "0.025"). */
    fun plain(x: Float): String {
        if (x == 0f || x.isNaN() || x.isInfinite()) return if (x == 0f) "0" else x.toString()
        val places = (3 - Math.floor(Math.log10(Math.abs(x).toDouble())).toInt()).coerceIn(0, 6)
        val s = String.format(Locale.ROOT, "%.${places}f", x)
        return if ('.' in s) s.trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it } else s
    }

    /**
     * A step up or down from a value whose range the app does not know: a twentieth of what it is now, so 300 moves by 15
     * and 0.5 by 0.025, and never less than a hundredth, so a value at nothing can leave it. The app does not make up a scale
     * for such a value; what the unit does not take, it refuses.
     */
    fun nudged(x: Float, up: Boolean): Float {
        val step = maxOf(Math.abs(x) * 0.05f, 0.01f)
        return plain(if (up) x + step else x - step).toFloat()
    }

    private fun f(x: Float, places: Int, sign: Boolean = false): String {
        val s = String.format(Locale.ROOT, if (sign) "%+.${places}f" else "%.${places}f", x)
        // a rounded nothing has no sign
        return if (s.drop(1).all { it == '0' || it == '.' } && s[0] in "+-") s.drop(1) else s
    }

    /** What the stored value is multiplied by to be the number shown, and the unit it is typed in. */
    private fun scale(k: Catalog.Knob): Pair<Float, String> = when (k.display) {
        "knob" -> 10f to ""
        "percent" -> 100f to "%"
        "micPosition" -> 10f to ""
        "micAngle" -> 1f to "°"
        "db" -> 1f to "dB"
        "hz" -> 1f to "Hz"
        "time", "time_hi_res", "timeAB" -> 1000f to "ms"
        "rt60" -> 1f to "s"
        "inches" -> 1f to "in"
        "ratio" -> 1f to ":1"
        "tenths", "stepsAndCents" -> 1f to ""
        else -> (if (sided(k) == null && k.min == 0f && k.max == 1f) 10f else 1f) to ""
    }

    /** The two sides of a value that rests in the middle, by the names the unit gives them, and the middle's. */
    private fun sided(k: Catalog.Knob): Triple<String, String, String>? = when (k.display) {
        "pan" -> Triple("Left", "Center", "Right")
        "abpan" -> Triple("A", "Even", "B")
        "blend" -> when (k.id) {
            "Tilt" -> Triple("Dark", "Flat", "Bright")
            "Shape" -> Triple("Early", "Even", "Late")
            else -> Triple("Woofer", "Equal", "Horn")
        }
        else -> null
    }

    private val Catalog.Knob.lowCut get() = display == "hz" && min < 20f && name.contains("Low Cut")
    /** a high cut's range goes a step past what it cuts at: there it is off */
    private val Catalog.Knob.highCut get() = display == "hz" && name.contains("High Cut") && (max > 20000f || (max == 20000f && min == 1000f))

    fun read(k: Catalog.Knob, v: Float): Reading {
        sided(k)?.let { (left, middle, right) ->
            val x = Math.round((v * 2 - 1) * 100)
            return if (x == 0) Reading(middle) else Reading(abs(x).toString(), if (x < 0) left else right)
        }
        val (by, unit) = scale(k)
        val x = v * by
        return when (k.display) {
            "percent" -> Reading(f(x, 0), unit)
            "db" -> Reading(f(x, 1, sign = true), unit)
            "hz" -> when {
                k.lowCut && v <= maxOf(k.min + 0.05f, if (k.min > 15f) 19.99f else 0f) -> Reading("Off")
                k.highCut && v >= minOf(k.max, 20000.1f) -> Reading("Off")
                v < 20f -> Reading(f(v, 1), unit)
                v < 999.5f -> Reading(f(v, 0), unit)
                else -> Reading(f(v / 1000, 1), "kHz")
            }
            "time", "time_hi_res", "timeAB" -> when {
                k.display == "time_hi_res" && v < -0.00001f -> Reading("Auto")
                abs(x) < 0.495f && k.display != "time" -> Reading(f(x, 2), unit)
                abs(x) < 9.95f -> Reading(f(x, 1), unit)
                abs(x) < 999.5f -> Reading(f(x, 0), unit)
                else -> Reading(f(v, 3), "s")
            }
            // the longest decay does not end
            "rt60" -> if (v > 45.05f) Reading("∞") else Reading(f(v, 1), unit)
            "ratio" -> if (v >= 40f) Reading("∞", unit) else Reading(f(v, if (v < 7f) 1 else 0), unit)
            "inches" -> Reading(f(v, 2), unit)
            "micAngle" -> Reading(f(v, 0), unit)
            "stepsAndCents" -> Reading(f(v, 1, sign = true))
            "knob", "micPosition", "tenths" -> Reading(f(x, 1))
            // no kind said: a value to either side has its sign (cents), another as many places as its range asks for
            else -> if (k.min < 0f) Reading(f(x, 1, sign = true)) else Reading(f(x, if (k.max - k.min >= 1000f) 0 else 1))
        }
    }

    /** The number to start typing from, in [typedUnit]: a pan from -100 (left) to 100. */
    fun toTyped(k: Catalog.Knob, v: Float): String {
        val x = if (sided(k) != null) (v * 2 - 1) * 100 else v * scale(k).first
        val s = f(x, when { sided(k) != null || abs(x) >= 100f -> 0; abs(x) >= 10f || k.display == "percent" -> 1; else -> 2 })
        return if ('.' in s) s.trimEnd('0').trimEnd('.') else s
    }

    fun typedUnit(k: Catalog.Knob): String = if (sided(k) != null) "" else scale(k).second

    /** The value to store for a number typed, inside the knob's range. */
    fun fromTyped(k: Catalog.Knob, x: Float): Float =
        (if (sided(k) != null) (x / 100 + 1) / 2 else x / scale(k).first).coerceIn(k.min, maxOf(k.min, k.max))
}
