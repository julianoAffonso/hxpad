package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * One line drawing a category, the app's own: what the block does, told at a glance, in the category's colour. Each is drawn in
 * a square of side 1 and scaled to the space it gets. The pages of the Global Settings have theirs here too, by the page's name.
 */
@Composable
fun Glyph(category: String, colour: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val u = size.minDimension
    val ox = (size.width - u) / 2
    val oy = (size.height - u) / 2
    fun p(x: Float, y: Float) = Offset(ox + x * u, oy + y * u)
    val w = u * 0.075f
    val line = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    /** x, y, x, y… */
    fun path(vararg c: Float, close: Boolean = false) = Path().apply {
        for (i in 0 until c.size / 2) p(c[2 * i], c[2 * i + 1]).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        if (close) close()
    }
    fun stroke(path: Path, alpha: Float = 1f) = drawPath(path, colour.copy(alpha = alpha), style = line)
    fun box(x: Float, y: Float, bw: Float, bh: Float, r: Float = 0.08f) =
        drawRoundRect(colour, p(x, y), Size(bw * u, bh * u), CornerRadius(r * u), style = line)
    fun dot(x: Float, y: Float, r: Float) = drawCircle(colour, r * u, p(x, y))
    fun ring(x: Float, y: Float, r: Float, alpha: Float = 1f) = drawCircle(colour.copy(alpha = alpha), r * u, p(x, y), style = line)
    fun wave(y: Float, amp: Float, cycles: Float, from: Float = 0.1f, to: Float = 0.9f, alpha: Float = 1f) = stroke(Path().apply {
        for (i in 0..40) {
            val x = from + (to - from) * i / 40f
            val o = p(x, y - amp * kotlin.math.sin(2 * Math.PI * cycles * i / 40.0).toFloat())
            if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
        }
    }, alpha)

    when (category) {
        "amp", "preamp" -> {                                   // an amp head: its panel of knobs over the grille
            box(0.1f, 0.2f, 0.8f, 0.6f)
            drawLine(colour, p(0.1f, 0.45f), p(0.9f, 0.45f), w)
            for (x in listOf(0.27f, 0.5f, 0.73f)) dot(x, 0.325f, 0.05f)
            if (category == "amp") for (x in listOf(0.3f, 0.5f, 0.7f)) drawLine(colour.copy(alpha = 0.6f), p(x, 0.56f), p(x, 0.7f), w, StrokeCap.Round)
        }
        "cab", "cab_ir_interp" -> { box(0.14f, 0.1f, 0.72f, 0.8f); ring(0.5f, 0.5f, 0.24f); dot(0.5f, 0.5f, 0.07f) }      // a speaker in its box
        "ir", "impulse" -> {                                   // an impulse and its ringing tail
            stroke(path(0.1f, 0.62f, 0.26f, 0.62f, 0.32f, 0.14f, 0.4f, 0.86f, 0.48f, 0.42f, 0.56f, 0.74f, 0.64f, 0.54f, 0.72f, 0.66f, 0.9f, 0.62f))
        }
        "distortion" -> stroke(path(0.08f, 0.5f, 0.2f, 0.5f, 0.28f, 0.22f, 0.44f, 0.22f, 0.56f, 0.78f, 0.72f, 0.78f, 0.8f, 0.5f, 0.92f, 0.5f))   // a clipped wave
        "dynamics" -> {                                        // a compressor's curve: the knee
            stroke(path(0.14f, 0.86f, 0.52f, 0.46f, 0.88f, 0.3f))
            stroke(path(0.52f, 0.46f, 0.86f, 0.1f), 0.35f)
            stroke(path(0.14f, 0.14f, 0.14f, 0.86f, 0.88f, 0.86f), 0.5f)
        }
        "eq" -> for ((x, y) in listOf(0.24f to 0.36f, 0.5f to 0.62f, 0.76f to 0.3f)) {      // three faders
            drawLine(colour.copy(alpha = 0.5f), p(x, 0.14f), p(x, 0.86f), w, StrokeCap.Round)
            drawRoundRect(colour, p(x - 0.1f, y - 0.06f), Size(0.2f * u, 0.12f * u), CornerRadius(0.04f * u))
        }
        "modulation" -> { wave(0.4f, 0.2f, 1.5f); wave(0.62f, 0.2f, 1.5f, alpha = 0.45f) }      // two waves out of step
        "delay" -> for ((i, x) in listOf(0.2f, 0.4f, 0.6f, 0.8f).withIndex())                    // echoes dying away
            drawLine(colour.copy(alpha = 1f - i * 0.24f), p(x, 0.5f - (0.34f - i * 0.085f)), p(x, 0.5f + (0.34f - i * 0.085f)), w * 1.5f, StrokeCap.Round)
        "reverb" -> { dot(0.2f, 0.5f, 0.07f); for ((i, r) in listOf(0.26f, 0.46f, 0.66f).withIndex())      // a sound spreading in a room
            drawArc(colour.copy(alpha = 1f - i * 0.28f), -50f, 100f, false, p(0.2f - r, 0.5f - r), Size(2 * r * u, 2 * r * u), style = line) }
        "pitch" -> {                                           // a note going up
            stroke(path(0.16f, 0.8f, 0.4f, 0.56f, 0.56f, 0.68f, 0.84f, 0.26f))
            stroke(path(0.62f, 0.22f, 0.86f, 0.22f, 0.86f, 0.46f))
        }
        "synth" -> stroke(path(0.08f, 0.7f, 0.08f, 0.3f, 0.36f, 0.3f, 0.36f, 0.7f, 0.64f, 0.7f, 0.64f, 0.3f, 0.92f, 0.3f, 0.92f, 0.7f))    // a square wave
        "filter" -> stroke(path(0.08f, 0.74f, 0.3f, 0.74f, 0.5f, 0.2f, 0.7f, 0.74f, 0.92f, 0.74f))      // a resonant peak
        "wah" -> {                                             // a rocker pedal seen from the side
            stroke(path(0.12f, 0.8f, 0.88f, 0.8f))
            stroke(path(0.16f, 0.72f, 0.84f, 0.34f))
            dot(0.44f, 0.72f, 0.06f)
        }
        "volume" -> drawPath(path(0.1f, 0.78f, 0.9f, 0.78f, 0.9f, 0.22f, close = true), colour.copy(alpha = 0.9f))      // a level wedge
        "send" -> { box(0.1f, 0.3f, 0.36f, 0.4f); stroke(path(0.54f, 0.5f, 0.9f, 0.5f)); stroke(path(0.76f, 0.36f, 0.9f, 0.5f, 0.76f, 0.64f)) }
        "return" -> { box(0.54f, 0.3f, 0.36f, 0.4f); stroke(path(0.1f, 0.5f, 0.46f, 0.5f)); stroke(path(0.32f, 0.36f, 0.46f, 0.5f, 0.32f, 0.64f)) }
        "fxloop" -> {                                          // out and back
            stroke(path(0.14f, 0.36f, 0.86f, 0.36f)); stroke(path(0.72f, 0.22f, 0.86f, 0.36f, 0.72f, 0.5f))
            stroke(path(0.86f, 0.68f, 0.14f, 0.68f)); stroke(path(0.28f, 0.54f, 0.14f, 0.68f, 0.28f, 0.82f))
        }
        "looper" -> { drawArc(colour, 30f, 300f, false, p(0.2f, 0.2f), Size(0.6f * u, 0.6f * u), style = line); stroke(path(0.66f, 0.2f, 0.78f, 0.36f, 0.6f, 0.4f)) }
        // the pages of the Global Settings, in the same hand
        "Ins/Outs" -> {                                        // a jack, the signal going in and coming out
            ring(0.5f, 0.5f, 0.2f); dot(0.5f, 0.5f, 0.06f)
            stroke(path(0.06f, 0.5f, 0.24f, 0.5f)); stroke(path(0.14f, 0.4f, 0.24f, 0.5f, 0.14f, 0.6f))
            stroke(path(0.76f, 0.5f, 0.94f, 0.5f)); stroke(path(0.84f, 0.4f, 0.94f, 0.5f, 0.84f, 0.6f))
        }
        "Preferences" -> for ((y, x) in listOf(0.26f to 0.66f, 0.5f to 0.34f, 0.74f to 0.58f)) {      // three sliders, each set its own way
            drawLine(colour.copy(alpha = 0.5f), p(0.12f, y), p(0.88f, y), w, StrokeCap.Round)
            dot(x, y, 0.085f)
        }
        "Footswitches" -> { ring(0.5f, 0.5f, 0.36f, 0.5f); ring(0.5f, 0.5f, 0.2f); dot(0.5f, 0.5f, 0.07f) }      // a footswitch in its ring of light
        "EXP Pedals" -> {                                      // an expression pedal seen from the side, and its sweep
            stroke(path(0.1f, 0.82f, 0.9f, 0.82f))
            stroke(path(0.14f, 0.74f, 0.8f, 0.4f))
            drawArc(colour.copy(alpha = 0.5f), -70f, 50f, false, p(0.3f, 0.12f), Size(0.6f * u, 0.6f * u), style = line)
        }
        "MIDI/Tempo" -> {                                      // a MIDI socket: five pins in an arc
            ring(0.5f, 0.5f, 0.38f)
            for (a in listOf(180.0, 135.0, 90.0, 45.0, 0.0)) dot(0.5f + 0.22f * kotlin.math.cos(Math.toRadians(a)).toFloat(), 0.48f - 0.22f * kotlin.math.sin(Math.toRadians(a)).toFloat(), 0.045f)
            stroke(path(0.44f, 0.84f, 0.56f, 0.84f))
        }
        "Displays" -> {                                        // the unit's screen, with what it writes
            box(0.1f, 0.2f, 0.8f, 0.6f)
            stroke(path(0.24f, 0.4f, 0.6f, 0.4f)); stroke(path(0.24f, 0.6f, 0.76f, 0.6f), 0.5f)
        }
        "DSP Usage Display" -> {                               // a meter filled part of the way
            box(0.1f, 0.34f, 0.8f, 0.32f)
            drawRoundRect(colour, p(0.18f, 0.42f), Size(0.42f * u, 0.16f * u), CornerRadius(0.03f * u))
        }
        "More Blocks" -> {                                     // blocks, and one more
            box(0.1f, 0.1f, 0.32f, 0.32f); box(0.58f, 0.1f, 0.32f, 0.32f); box(0.1f, 0.58f, 0.32f, 0.32f)
            stroke(path(0.74f, 0.6f, 0.74f, 0.88f)); stroke(path(0.6f, 0.74f, 0.88f, 0.74f))
        }
        "Global EQ" -> {                                       // a response curve: a dip and a lift
            stroke(path(0.08f, 0.5f, 0.92f, 0.5f), 0.35f)
            stroke(Path().apply {
                for (i in 0..40) {
                    val x = 0.08f + 0.84f * i / 40f
                    val o = p(x, 0.5f + 0.2f * kotlin.math.exp(-((x - 0.3f) / 0.1f).let { it * it }) - 0.3f * kotlin.math.exp(-((x - 0.68f) / 0.12f).let { it * it }))
                    if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
                }
            })
        }
        // the Command Center's: what a command is, and what fires it
        "cmd cc" -> {                                          // a control: a slider at its value
            drawLine(colour.copy(alpha = 0.5f), p(0.12f, 0.46f), p(0.88f, 0.46f), w, StrokeCap.Round)
            dot(0.62f, 0.46f, 0.12f)
            for (x in listOf(0.2f, 0.5f, 0.8f)) drawLine(colour.copy(alpha = 0.5f), p(x, 0.7f), p(x, 0.8f), w, StrokeCap.Round)
        }
        "cmd toggle" -> { box(0.1f, 0.3f, 0.8f, 0.4f, 0.2f); dot(0.68f, 0.5f, 0.11f) }      // a switch, on
        "cmd program" -> for ((i, y) in listOf(0.28f, 0.5f, 0.72f).withIndex()) {      // a list of programs, one of them chosen
            drawLine(colour.copy(alpha = if (i == 1) 1f else 0.45f), p(0.36f, y), p(0.88f, y), w, StrokeCap.Round)
            if (i == 1) dot(0.18f, y, 0.085f) else ring(0.18f, y, 0.05f, 0.45f)
        }
        "cmd note" -> { dot(0.36f, 0.72f, 0.13f); stroke(path(0.49f, 0.72f, 0.49f, 0.2f, 0.76f, 0.34f)) }      // a note
        "cmd mmc" -> { drawPath(path(0.14f, 0.26f, 0.14f, 0.74f, 0.52f, 0.5f, close = true), colour); box(0.62f, 0.33f, 0.26f, 0.34f, 0.04f) }      // play and stop
        "cmd hotkey" -> { box(0.12f, 0.2f, 0.76f, 0.6f, 0.12f); stroke(path(0.34f, 0.42f, 0.34f, 0.6f, 0.66f, 0.6f, 0.66f, 0.42f), 0.8f) }      // a key of a keyboard
        "cmd preset" -> { box(0.14f, 0.2f, 0.72f, 0.6f); stroke(path(0.38f, 0.44f, 0.5f, 0.33f, 0.62f, 0.44f)); stroke(path(0.38f, 0.56f, 0.5f, 0.67f, 0.62f, 0.56f)) }      // the screen, a preset up or down
        "cmd snapshot" -> { box(0.1f, 0.3f, 0.8f, 0.5f); ring(0.5f, 0.55f, 0.14f); stroke(path(0.36f, 0.3f, 0.42f, 0.19f, 0.58f, 0.19f, 0.64f, 0.3f)) }      // a camera
        "cmd none" -> { stroke(path(0.5f, 0.3f, 0.5f, 0.7f), 0.7f); stroke(path(0.3f, 0.5f, 0.7f, 0.5f), 0.7f) }      // a place to put one
        "bolt" -> drawPath(path(0.6f, 0.08f, 0.22f, 0.56f, 0.46f, 0.56f, 0.4f, 0.92f, 0.78f, 0.42f, 0.54f, 0.42f, close = true), colour)      // at once: lightning
        "press" -> { stroke(path(0.5f, 0.12f, 0.5f, 0.6f)); stroke(path(0.34f, 0.46f, 0.5f, 0.62f, 0.66f, 0.46f)); stroke(path(0.2f, 0.84f, 0.8f, 0.84f)) }      // a foot coming down
        "hold" -> { ring(0.5f, 0.52f, 0.34f); stroke(path(0.5f, 0.32f, 0.5f, 0.52f, 0.64f, 0.6f)); stroke(path(0.42f, 0.1f, 0.58f, 0.1f)) }      // a stopwatch
        "unit" -> {                                            // the unit from above
            box(0.08f, 0.18f, 0.84f, 0.64f); box(0.17f, 0.27f, 0.3f, 0.2f, 0.03f)
            drawLine(colour.copy(alpha = 0.6f), p(0.08f, 0.58f), p(0.92f, 0.58f), w)
            for (x in listOf(0.24f, 0.5f, 0.76f)) dot(x, 0.7f, 0.05f)
        }
        "phones" -> {                                          // headphones
            drawArc(colour, 180f, 180f, false, p(0.2f, 0.2f), Size(0.6f * u, 0.6f * u), style = line)
            drawRoundRect(colour, p(0.12f, 0.5f), Size(0.18f * u, 0.3f * u), CornerRadius(0.05f * u))
            drawRoundRect(colour, p(0.7f, 0.5f), Size(0.18f * u, 0.3f * u), CornerRadius(0.05f * u))
        }
        "search" -> { ring(0.44f, 0.44f, 0.26f); stroke(path(0.64f, 0.64f, 0.88f, 0.88f)) }      // a magnifying glass
        else -> ring(0.5f, 0.5f, 0.3f)
    }
}

/** The app's own action icons, drawn as its category glyphs are: "save", "undo", "locked", "unlocked". */
@Composable
fun ActionIcon(kind: String, colour: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val u = size.minDimension
    val ox = (size.width - u) / 2
    val oy = (size.height - u) / 2
    fun p(x: Float, y: Float) = Offset(ox + x * u, oy + y * u)
    val w = u * 0.09f
    val line = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun path(vararg c: Float, close: Boolean = false) = Path().apply {
        for (i in 0 until c.size / 2) p(c[2 * i], c[2 * i + 1]).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        if (close) close()
    }
    when (kind) {
        "save" -> {                                            // a disk: its body, the label and the shutter
            drawPath(path(0.14f, 0.14f, 0.7f, 0.14f, 0.86f, 0.3f, 0.86f, 0.86f, 0.14f, 0.86f, close = true), colour, style = line)
            drawPath(path(0.3f, 0.86f, 0.3f, 0.58f, 0.7f, 0.58f, 0.7f, 0.86f), colour, style = line)
            drawPath(path(0.34f, 0.14f, 0.34f, 0.34f, 0.6f, 0.34f, 0.6f, 0.14f), colour, style = line)
        }
        "snaps" -> {                                           // a camera, as the unit draws a snapshot: body, lens, the bump on top
            drawRoundRect(colour, p(0.1f, 0.3f), Size(0.8f * u, 0.54f * u), CornerRadius(0.1f * u), style = line)
            drawCircle(colour, 0.14f * u, p(0.5f, 0.57f), style = line)
            drawPath(path(0.36f, 0.3f, 0.42f, 0.18f, 0.58f, 0.18f, 0.64f, 0.3f), colour, style = line)
        }
        "prev", "next" -> {                                    // a heavy chevron
            val x0 = if (kind == "prev") 0.62f else 0.38f
            val x1 = if (kind == "prev") 0.34f else 0.66f
            drawPath(path(x0, 0.2f, x1, 0.5f, x0, 0.8f), colour, style = Stroke(u * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        "undo" -> {                                            // back along an arc, to an arrowhead
            drawArc(colour, 200f, 250f, false, p(0.2f, 0.26f), Size(0.6f * u, 0.6f * u), style = line)
            drawPath(path(0.1f, 0.24f, 0.2f, 0.5f, 0.44f, 0.4f), colour, style = line)
        }
        "redo" -> {                                            // the same, mirrored
            drawArc(colour, 90f, 250f, false, p(0.2f, 0.26f), Size(0.6f * u, 0.6f * u), style = line)
            drawPath(path(0.9f, 0.24f, 0.8f, 0.5f, 0.56f, 0.4f), colour, style = line)
        }
        else -> {                                              // a padlock, its shackle out of the body when unlocked
            drawRoundRect(colour, p(0.2f, 0.46f), Size(0.6f * u, 0.42f * u), CornerRadius(0.08f * u), style = line)
            if (kind == "locked") drawArc(colour, 180f, 180f, false, p(0.31f, 0.14f), Size(0.38f * u, 0.5f * u), style = line)
            else drawArc(colour, 180f, 180f, false, p(0.5f, 0.1f), Size(0.38f * u, 0.5f * u), style = line)
            if (kind != "locked") drawLine(colour, p(0.5f, 0.35f), p(0.5f, 0.46f), w, StrokeCap.Round)
            drawCircle(colour, 0.05f * u, p(0.5f, 0.67f))
        }
    }
}
