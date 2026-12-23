package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * The HX Stomp, drawn: the unit from above (its screen, its knobs, its three footswitches on the raised bar) and its jacks as
 * they are printed on its back and its two sides. Line drawings in the app's own hand, made here from measures of the unit;
 * no picture of it is in the app. The screens that show the unit use these, and light, name and make tappable the parts they
 * are about: where each part is, is told by [UnitShape] and [JackStrip.centres].
 */

/** Where the parts of the unit seen from above are, in parts of its width: the drawing is [HEIGHT] of its width high. */
internal object UnitShape {
    /** room over the body for the plugs of the back, which show past its edge */
    const val TOP = 0.016f
    const val HEIGHT = TOP + 0.702f
    /** where the raised bar of the footswitches begins */
    const val BAR = TOP + 0.463f
    /** the drawing cut to the knobs under the screen and the bar ([short]): from here down */
    const val CUT = TOP + 0.325f
    val FS_X = floatArrayOf(0.106f, 0.502f, 0.897f)
    const val FS_Y = TOP + 0.590f
    /** the footswitch's ring of light, to its outer edge */
    const val FS_R = 0.062f
    val SCREEN = Rect(0.144f, TOP + 0.053f, 0.457f, TOP + 0.303f)

    fun height(short: Boolean) = if (short) HEIGHT - CUT else HEIGHT
    /** The middle of footswitch [i] (0..2) in a drawing [width] wide. */
    fun footswitch(i: Int, width: Float, short: Boolean) = Offset(FS_X[i] * width, (FS_Y - if (short) CUT else 0f) * width)
    fun screen(width: Float) = Rect(SCREEN.left * width, SCREEN.top * width, SCREEN.right * width, SCREEN.bottom * width)
}

/**
 * The unit from above. [rings]: the light of each footswitch's ring, null for one that is dark. [short]: only the knobs under
 * the screen, the name and the bar of the footswitches, where the window has no room for more. [screen]: false leaves the
 * screen empty, for what is drawn over it.
 */
@Composable
internal fun UnitTop(modifier: Modifier = Modifier, rings: List<Color?> = listOf(null, null, null), short: Boolean = false, screen: Boolean = true, chosen: Int = -1) {
    val measurer = rememberTextMeasurer()
    val edge = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.onSurface
    val high = MaterialTheme.colorScheme.surfaceContainerHigh
    val mid = MaterialTheme.colorScheme.surfaceContainer
    val top = MaterialTheme.colorScheme.surfaceContainerHighest
    val pit = MaterialTheme.colorScheme.surfaceContainerLowest
    Canvas(modifier.fillMaxWidth().aspectRatio(1f / UnitShape.height(short)).clipToBounds().clearAndSetSemantics {}) {
        val u = size.width
        val t = UnitShape.TOP
        val line = Stroke(maxOf(1.5.dp.toPx(), u * 0.004f))
        val thin = Stroke(maxOf(1.dp.toPx(), u * 0.0025f))
        fun p(x: Float, y: Float) = Offset(x * u, (y + t) * u)
        fun write(text: String, x: Float, y: Float, height: Float, weight: FontWeight = FontWeight.Bold, alpha: Float = 0.7f, spacing: Float = 0.05f, end: Boolean = false) {
            val style = TextStyle(fontSize = (height * u).toSp(), fontWeight = weight, color = ink.copy(alpha = alpha), letterSpacing = (height * u * spacing).toSp())
            val m = measurer.measure(text, style, maxLines = 1, softWrap = false)
            drawText(m, topLeft = Offset(x * u - if (end) m.size.width.toFloat() else m.size.width / 2f, (y + t) * u - m.size.height / 2f))
        }
        fun knob(x: Float, y: Float, r: Float, angle: Double) {
            drawCircle(Brush.verticalGradient(listOf(top, pit), startY = (y + t - r) * u, endY = (y + t + r) * u), r * u, p(x, y))
            drawCircle(edge, r * u, p(x, y), style = line)
            drawCircle(edge.copy(alpha = 0.5f), r * 0.62f * u, p(x, y), style = thin)
            val a = angle * PI / 180
            drawLine(ink.copy(alpha = 0.75f), p(x + r * 0.5f * cos(a).toFloat(), y + r * 0.5f * sin(a).toFloat()), p(x + r * 0.9f * cos(a).toFloat(), y + r * 0.9f * sin(a).toFloat()), u * 0.007f, StrokeCap.Round)
        }
        translate(top = if (short) -UnitShape.CUT * u else 0f) {
            // the plugs of the back past the body's far edge, and the jacks of the right side past its right one
            for (x in listOf(0.356f, 0.471f, 0.596f, 0.734f, 0.853f)) drawRoundRect(edge.copy(alpha = 0.55f), Offset((x - 0.026f) * u, 0f), Size(0.052f * u, 0.03f * u), CornerRadius(0.008f * u))
            // the body, and the bar of the footswitches standing higher than it
            drawRoundRect(Brush.verticalGradient(listOf(high, mid)), p(0.004f, 0f), Size(0.992f * u, 0.48f * u), CornerRadius(0.022f * u))
            drawRoundRect(edge, p(0.004f, 0f), Size(0.992f * u, 0.48f * u), CornerRadius(0.022f * u), style = line)
            // the screen: a preset's number and name, the chain, and what the three footswitches do
            drawRoundRect(pit, p(0.144f, 0.053f), Size(0.313f * u, 0.25f * u), CornerRadius(0.012f * u))
            drawRoundRect(edge, p(0.144f, 0.053f), Size(0.313f * u, 0.25f * u), CornerRadius(0.012f * u), style = line)
            if (screen) {
                drawLine(ink.copy(alpha = 0.8f), p(0.255f, 0.088f), p(0.335f, 0.088f), u * 0.016f, StrokeCap.Round)
                drawLine(ink.copy(alpha = 0.45f), p(0.2f, 0.128f), p(0.4f, 0.128f), u * 0.011f, StrokeCap.Round)
                drawLine(edge, p(0.23f, 0.162f), p(0.37f, 0.162f), u * 0.004f)
                for (i in 0..4) drawRect((rings.getOrNull(i % 3) ?: edge).copy(alpha = 0.8f), p(0.243f + i * 0.026f, 0.154f), Size(0.014f * u, 0.016f * u))
                drawLine(edge.copy(alpha = 0.6f), p(0.15f, 0.186f), p(0.451f, 0.186f), u * 0.003f)
                for (i in 0..2) {
                    val x = 0.196f + i * 0.104f
                    val c = rings.getOrNull(i) ?: edge
                    drawLine(c.copy(alpha = 0.85f), p(x - 0.03f, 0.213f), p(x + 0.03f, 0.213f), u * 0.009f, StrokeCap.Round)
                    drawOval(c, p(x - 0.026f, 0.252f), Size(0.052f * u, 0.028f * u), style = Stroke(u * 0.008f))
                    drawRect(ink.copy(alpha = 0.6f), p(x - 0.008f, 0.243f), Size(0.016f * u, 0.02f * u))
                }
            }
            // VIEW and ACTION either side of the upper knob, SAVE under both
            for ((y, left, right) in listOf(Triple(0.064f, "VIEW", "ACTION"), Triple(0.218f, "◀ PAGE", "PAGE ▶"))) {
                drawRoundRect(pit.copy(alpha = 0.7f), p(0.546f, y), Size(0.243f * u, 0.074f * u), CornerRadius(0.012f * u))
                drawRoundRect(edge, p(0.546f, y), Size(0.243f * u, 0.074f * u), CornerRadius(0.012f * u), style = thin)
                val first = y < 0.1f
                write(left, 0.592f, y + if (first) 0.052f else 0.037f, 0.017f)
                write(right, 0.752f, y + 0.037f, 0.017f)
                if (first) drawPath(Path().apply {                       // the little house over VIEW
                    val a = p(0.592f, y + 0.012f); val s = 0.011f * u
                    moveTo(a.x - s, a.y + s); lineTo(a.x, a.y); lineTo(a.x + s, a.y + s); lineTo(a.x + s * 0.7f, a.y + s); lineTo(a.x + s * 0.7f, a.y + s * 1.9f); lineTo(a.x - s * 0.7f, a.y + s * 1.9f); lineTo(a.x - s * 0.7f, a.y + s)
                }, ink.copy(alpha = 0.7f), style = Stroke(u * 0.003f, join = StrokeJoin.Round))
                knob(0.672f, y + 0.037f, 0.041f, -90.0)
                // the bracket under the pair, and what the two pressed together do
                val by = y + 0.088f
                drawPath(Path().apply {
                    moveTo(p(0.592f, by - 0.008f).x, p(0f, by - 0.008f).y); lineTo(p(0.6f, by).x, p(0f, by).y); lineTo(p(0.64f, by).x, p(0f, by).y)
                    moveTo(p(0.752f, by - 0.008f).x, p(0f, by - 0.008f).y); lineTo(p(0.744f, by).x, p(0f, by).y); lineTo(p(0.704f, by).x, p(0f, by).y)
                }, edge, style = thin)
                if (first) write("SAVE", 0.672f, by, 0.015f)
                else for (k in -1..1) drawLine(ink.copy(alpha = 0.7f), p(0.66f, by + k * 0.006f), p(0.684f, by + k * 0.006f), u * 0.003f)
            }
            write("VOLUME", 0.889f, 0.098f, 0.017f)
            knob(0.889f, 0.176f, 0.04f, 0.0)
            for (x in listOf(0.152f, 0.303f, 0.452f)) knob(x, 0.378f, 0.038f, -90.0)
            write("HX STOMP", 0.95f, 0.378f, 0.036f, FontWeight.Light, 0.9f, 0.12f, end = true)
            // the bar
            drawRoundRect(Brush.verticalGradient(listOf(top, high), startY = (0.463f + t) * u, endY = (0.702f + t) * u), p(0f, 0.463f), Size(u, 0.239f * u), CornerRadius(0.014f * u))
            drawRoundRect(edge, p(0f, 0.463f), Size(u, 0.239f * u), CornerRadius(0.014f * u), style = line)
            drawLine(ink.copy(alpha = 0.18f), p(0.014f, 0.474f), p(0.986f, 0.474f), u * 0.004f, StrokeCap.Round)
            for (i in 0..2) {
                val c = Offset(UnitShape.FS_X[i] * u, UnitShape.FS_Y * u)
                val ring = rings.getOrNull(i)
                if (ring != null) drawCircle(Brush.radialGradient(listOf(ring.copy(alpha = 0.45f), Color.Transparent), c, 0.1f * u), 0.1f * u, c)
                if (i == chosen) drawCircle(ink, 0.072f * u, c, style = thin)
                drawCircle(pit, 0.058f * u, c)
                drawCircle(ring ?: edge.copy(alpha = 0.7f), 0.047f * u, c, style = Stroke(0.02f * u))
                // the cap, of metal
                drawCircle(Brush.verticalGradient(listOf(ink.copy(alpha = 0.75f), ink.copy(alpha = 0.3f)), startY = c.y - 0.03f * u, endY = c.y + 0.03f * u), 0.03f * u, c)
                drawCircle(pit.copy(alpha = 0.5f), 0.03f * u, c, style = thin)
                drawCircle(ink.copy(alpha = 0.25f), 0.019f * u, c, style = thin)
            }
        }
    }
}

/** A jack of the unit: the heading printed over it (several under one heading share it) and the words under the heading. */
internal enum class Jack(val heading: String, val label: String, val socket: Int) {
    MIDI_IN("MIDI", "IN", 1), MIDI_OUT("MIDI", "OUT/THRU", 1), PHONES("", "", 0),
    EXP("EXP 1/2", "FS 4/5", 0), INPUT_L("INPUT", "L/MONO", 0), INPUT_R("INPUT", "RIGHT", 0), OUTPUT_L("OUTPUT BAL/UNBAL", "L/MONO", 0), OUTPUT_R("OUTPUT BAL/UNBAL", "RIGHT", 0),
    USB("USB", "", 2), DC("DC IN", "9VDC 3A", 3), POWER("", "", 4),
    SEND("SEND", "STEREO", 0), RETURN_L("RETURN / AUX IN", "L/MONO", 0), RETURN_R("RETURN / AUX IN", "RIGHT", 0);

    companion object {
        /** Each face of the unit as it is read facing it, left to right. */
        val LEFT = listOf(MIDI_IN, MIDI_OUT, PHONES)
        val REAR = listOf(EXP, INPUT_L, INPUT_R, OUTPUT_L, OUTPUT_R, USB, DC, POWER)
        val RIGHT = listOf(SEND, RETURN_L, RETURN_R)
    }
}

/** The jacks of the unit as a strip of its faces, each a panel with its name over it. */
internal object JackStrip {
    val HEIGHT = 92.dp
    /** the height without the faces' names */
    val BARE = 76.dp
    private val GAP = 10.dp

    /** The left edge and the width of each panel, and the width of a jack's cell, in a strip [width] wide (in any measure, [gap] in the same). */
    private fun cells(panels: List<List<Jack>>, width: Float, gap: Float): Pair<List<Float>, Float> {
        val cell = (width - gap * (panels.size - 1)) / panels.sumOf { it.size }
        val lefts = mutableListOf<Float>()
        var x = 0f
        for (p in panels) { lefts += x; x += p.size * cell + gap }
        return lefts to cell
    }

    /** Where the middle of each jack is across a strip [width] wide, by the same measure. */
    fun centres(panels: List<List<Jack>>, width: Dp): Map<Jack, Dp> {
        val (lefts, cell) = cells(panels, width.value, GAP.value)
        return panels.flatMapIndexed { i, p -> p.mapIndexed { k, j -> j to (lefts[i] + (k + 0.5f) * cell).dp } }.toMap()
    }

    /** How far down the strip the middle of a jack's socket is. */
    fun socketY(names: Boolean) = (if (names) HEIGHT else BARE) - 24.dp

    /**
     * [panels] with the name of each ([names], as many; empty for none) and the jacks in [lit] ringed in their colour. [said]
     * is what the accessibility services are told the drawing is.
     */
    @Composable
    operator fun invoke(panels: List<List<Jack>>, modifier: Modifier = Modifier, names: List<String> = emptyList(), lit: Map<Jack, Color> = emptyMap(), said: String = "") {
        val measurer = rememberTextMeasurer()
        val edge = MaterialTheme.colorScheme.outline
        val ink = MaterialTheme.colorScheme.onSurface
        val face = MaterialTheme.colorScheme.surfaceContainerHigh
        val low = MaterialTheme.colorScheme.surfaceContainer
        val pit = MaterialTheme.colorScheme.surfaceContainerLowest
        val named = names.isNotEmpty()
        Canvas(modifier.fillMaxWidth().height(if (named) HEIGHT else BARE).then(if (said.isEmpty()) Modifier.clearAndSetSemantics {} else Modifier.semantics { contentDescription = said })) {
            val (lefts, cell) = cells(panels, size.width, GAP.toPx())
            val top = if (named) (HEIGHT - BARE).toPx() else 0f
            val thin = Stroke(1.dp.toPx())
            for ((i, panel) in panels.withIndex()) {
                val x0 = lefts[i]
                val w = panel.size * cell
                if (named) fit(measurer, names[i].uppercase(), x0 + w / 2, top / 2 - 1.dp.toPx(), w, 9.5f, ink.copy(alpha = 0.55f), spaced = true)
                drawRoundRect(Brush.verticalGradient(listOf(face, low), startY = top, endY = size.height), Offset(x0, top), Size(w, size.height - top), CornerRadius(10.dp.toPx()))
                drawRoundRect(edge.copy(alpha = 0.7f), Offset(x0, top), Size(w, size.height - top), CornerRadius(10.dp.toPx()), style = thin)
                // a heading over the jacks that share it, with a line either side where it is over more than one
                var k = 0
                while (k < panel.size) {
                    val j = panel[k]
                    val run = panel.drop(k).takeWhile { it.heading == j.heading && j.heading.isNotEmpty() }.size.coerceAtLeast(1)
                    val cx = x0 + (k + run / 2f) * cell
                    val y = top + 12.dp.toPx()
                    if (j == Jack.PHONES) phones(Offset(cx, top + 18.dp.toPx()), 7.dp.toPx(), ink.copy(alpha = 0.8f))
                    else if (j.heading.isNotEmpty()) {
                        val wide = fit(measurer, j.heading, cx, y, run * cell - (if (run > 1) 14.dp.toPx() else 4.dp.toPx()), 10.5f, ink.copy(alpha = 0.9f))
                        if (run > 1) for (side in listOf(-1, 1)) {
                            val from = cx + side * (wide / 2 + 4.dp.toPx())
                            val to = cx + side * (run * cell / 2 - 5.dp.toPx())
                            if ((to - from) * side > 2.dp.toPx()) drawLine(ink.copy(alpha = 0.5f), Offset(from, y), Offset(to, y), 1.dp.toPx())
                        }
                    }
                    k += run
                }
                for ((n, j) in panel.withIndex()) {
                    val cx = x0 + (n + 0.5f) * cell
                    if (j.label.isNotEmpty()) fit(measurer, j.label, cx, top + 25.dp.toPx(), cell - 3.dp.toPx(), 8.5f, ink.copy(alpha = 0.7f))
                    val c = Offset(cx, size.height - 24.dp.toPx())
                    val r = minOf(cell * 0.38f, 15.dp.toPx())
                    val glow = lit[j]
                    if (glow != null) {
                        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = glow.alpha * 0.5f), Color.Transparent), c, r * 1.9f), r * 1.9f, c)
                        drawCircle(glow, r + 2.5.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                    }
                    socket(j.socket, c, r, pit, edge, ink)
                }
            }
        }
    }

    /** A text centred on a point, in letters small enough for the room it has; gives back how wide it came out. */
    private fun DrawScope.fit(measurer: TextMeasurer, text: String, x: Float, y: Float, room: Float, size: Float, colour: Color, spaced: Boolean = false): Float {
        var s = size
        while (true) {
            val m = measurer.measure(text, TextStyle(fontSize = s.sp, fontWeight = FontWeight.Bold, color = colour, letterSpacing = if (spaced) 1.sp else 0.sp), maxLines = 1, softWrap = false)
            if (m.size.width <= room || s <= 5.5f) { drawText(m, topLeft = Offset(x - m.size.width / 2f, y - m.size.height / 2f)); return m.size.width.toFloat() }
            s -= 0.5f
        }
    }

    private fun DrawScope.phones(c: Offset, r: Float, colour: Color) {
        drawArc(colour, 180f, 180f, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(r * 0.3f, cap = StrokeCap.Round))
        for (s in listOf(-1f, 1f)) drawRoundRect(colour, Offset(c.x + s * r - r * 0.3f, c.y - r * 0.1f), Size(r * 0.6f, r * 0.95f), CornerRadius(r * 0.2f))
    }

    /** 0 a 6.35 mm jack in its nut, 1 a MIDI socket, 2 the USB's square socket, 3 the power's, 4 the power switch. */
    private fun DrawScope.socket(kind: Int, c: Offset, r: Float, pit: Color, edge: Color, ink: Color) {
        val thin = Stroke(1.2.dp.toPx())
        when (kind) {
            0 -> {
                drawCircle(pit, r, c); drawCircle(edge, r, c, style = thin)
                drawPath(Path().apply { for (i in 0..5) { val a = (i * 60 + 30) * PI / 180; val o = Offset(c.x + r * 0.74f * cos(a).toFloat(), c.y + r * 0.74f * sin(a).toFloat()); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; close() },
                    Brush.verticalGradient(listOf(ink.copy(alpha = 0.7f), ink.copy(alpha = 0.3f)), startY = c.y - r, endY = c.y + r))
                drawCircle(pit, r * 0.4f, c); drawCircle(Color.Black, r * 0.3f, c)
            }
            1 -> {
                drawCircle(pit, r, c); drawCircle(edge, r, c, style = thin)
                drawCircle(ink.copy(alpha = 0.3f), r * 0.78f, c, style = thin)
                for (a in listOf(200.0, 245.0, 270.0, 295.0, 340.0)) drawCircle(ink.copy(alpha = 0.75f), r * 0.09f, Offset(c.x + r * 0.5f * cos(a * PI / 180).toFloat(), c.y - r * 0.05f - r * 0.5f * sin(a * PI / 180).toFloat()))
                drawRect(ink.copy(alpha = 0.5f), Offset(c.x - r * 0.12f, c.y - r * 0.8f), Size(r * 0.24f, r * 0.18f))
            }
            2 -> {
                val s = r * 0.8f
                drawRoundRect(ink.copy(alpha = 0.55f), Offset(c.x - s, c.y - s), Size(2 * s, 2 * s), CornerRadius(r * 0.12f), style = Stroke(r * 0.16f))
                drawPath(Path().apply { moveTo(c.x - s * 0.55f, c.y + s * 0.6f); lineTo(c.x - s * 0.55f, c.y - s * 0.3f); lineTo(c.x - s * 0.3f, c.y - s * 0.6f); lineTo(c.x + s * 0.3f, c.y - s * 0.6f); lineTo(c.x + s * 0.55f, c.y - s * 0.3f); lineTo(c.x + s * 0.55f, c.y + s * 0.6f); close() }, pit)
                drawRect(ink.copy(alpha = 0.6f), Offset(c.x - s * 0.3f, c.y - s * 0.15f), Size(s * 0.6f, s * 0.4f))
            }
            3 -> {
                val s = r * 0.72f
                drawRoundRect(pit, Offset(c.x - s, c.y - s), Size(2 * s, 2 * s), CornerRadius(r * 0.14f))
                drawRoundRect(edge, Offset(c.x - s, c.y - s), Size(2 * s, 2 * s), CornerRadius(r * 0.14f), style = thin)
                drawCircle(Color.Black, s * 0.6f, c); drawCircle(ink.copy(alpha = 0.7f), s * 0.18f, c)
            }
            else -> {
                drawCircle(ink.copy(alpha = 0.5f), r * 0.1f, Offset(c.x, c.y - r * 0.85f))
                drawRoundRect(pit, Offset(c.x - r * 0.3f, c.y - r * 0.5f), Size(r * 0.6f, r * 1.1f), CornerRadius(r * 0.08f))
                drawRoundRect(edge, Offset(c.x - r * 0.3f, c.y - r * 0.5f), Size(r * 0.6f, r * 1.1f), CornerRadius(r * 0.08f), style = thin)
                for (k in 0..2) drawLine(ink.copy(alpha = 0.5f), Offset(c.x - r * 0.2f, c.y + r * (0.1f + k * 0.15f)), Offset(c.x + r * 0.2f, c.y + r * (0.1f + k * 0.15f)), 1.dp.toPx())
            }
        }
    }
}

/**
 * The plug that goes in the EXP 1/2 · FS 4/5 jack, lying with its tip to the left: the tip and the ring are the two things the
 * one jack carries, each in the colour given.
 */
@Composable
internal fun TrsPlug(tip: Color, ring: Color, modifier: Modifier = Modifier) {
    val edge = MaterialTheme.colorScheme.outline
    val body = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.clearAndSetSemantics {}) {
        val h = size.height
        val w = size.width
        val y = h / 2
        val shaft = h * 0.36f
        // the tip, a bullet; the ring; the sleeve; and the barrel the cable comes out of
        drawPath(Path().apply { moveTo(0f, y); lineTo(w * 0.07f, y - shaft * 0.55f); lineTo(w * 0.17f, y - shaft * 0.55f); lineTo(w * 0.2f, y - shaft * 0.3f); lineTo(w * 0.2f, y + shaft * 0.3f); lineTo(w * 0.17f, y + shaft * 0.55f); lineTo(w * 0.07f, y + shaft * 0.55f); close() }, tip)
        drawRect(ink.copy(alpha = 0.25f), Offset(w * 0.2f, y - shaft * 0.3f), Size(w * 0.03f, shaft * 0.6f))
        drawRect(ring, Offset(w * 0.23f, y - shaft * 0.5f), Size(w * 0.13f, shaft))
        drawRect(ink.copy(alpha = 0.25f), Offset(w * 0.36f, y - shaft * 0.3f), Size(w * 0.03f, shaft * 0.6f))
        drawRect(edge, Offset(w * 0.39f, y - shaft * 0.5f), Size(w * 0.21f, shaft))
        drawRoundRect(body, Offset(w * 0.6f, y - h * 0.42f), Size(w * 0.3f, h * 0.84f), CornerRadius(h * 0.12f))
        drawRoundRect(edge, Offset(w * 0.6f, y - h * 0.42f), Size(w * 0.3f, h * 0.84f), CornerRadius(h * 0.12f), style = Stroke(1.2.dp.toPx()))
        drawLine(edge, Offset(w * 0.9f, y), Offset(w, y), h * 0.2f, StrokeCap.Round)
    }
}
