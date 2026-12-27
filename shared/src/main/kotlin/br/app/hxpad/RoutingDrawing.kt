package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.FromB
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Side
import br.app.hxpad.core.ToB

/** The colour each path's letter has, in the Routing window's drawing and on its cards. */
internal val PATH_A = Color(0xFFF59E12)
internal val PATH_B = Color(0xFF26C6DA)

@Composable
internal fun PathLetter(letter: String, colour: Color) = Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(colour), contentAlignment = Alignment.Center) {
    Text(letter, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = Color.Black)
}

/** A thing of the drawing: its left edge, its width, and the line it stands on (0 A's, 1 B's, -1 between the two). */
private class Item(val x: Dp, val width: Dp, val line: Int, val what: @Composable () -> Unit)

/**
 * The present routing as a small drawing, to be looked at only: what comes in at the left, the two lines with their blocks and
 * each line's end at the right. It is drawn as the chain is (the split, the mixer where the paths join), in far less room. It
 * always fits its width, so that both ends are in sight: where the blocks get too small for their names they keep their colour.
 */
@Composable
internal fun RoutingDrawing(st: UiState, catalog: Catalog) {
    val rail = MaterialTheme.colorScheme.outline
    val r = st.route?.routes
    val two = st.blocks.any { it.row == 1 }
    val a = st.blocks.filter { it.row == 0 }.sortedBy { it.cell }
    val b = st.blocks.filter { it.row == 1 }.sortedBy { it.cell }
    val apart = two && st.ownEnds != null
    // B with an input of its own does not leave A's at a split
    val own = two && r?.fromB != null && r.fromB != FromB.SAME
    val source = Preset.INPUTS[st.inputSource.coerceAtLeast(1)] ?: "#${st.inputSource}"
    val inA = if (r?.fromB == FromB.RIGHT_SIDE) source.removeSuffix("/R").removeSuffix("/6") else source
    val inB = when (r?.fromB) {
        FromB.RIGHT_SIDE -> if (st.inputSource == 6) "USB 6" else source.substringBefore(' ') + " R"
        FromB.RETURN_1 -> "Return L"
        FromB.RETURN_2 -> "Return R"
        FromB.RETURN_BOTH -> "Return L/R"
        else -> ""
    }
    fun main(s: Side) = when (s) { Side.BOTH -> "Main L/R"; Side.LEFT -> "Main L"; Side.RIGHT -> "Main R" }
    val endA = r?.let { main(it.toA) } ?: "Main"
    val endB = when (r?.toB) {
        ToB.MAIN_LEFT -> "Main L"; ToB.MAIN_RIGHT -> "Main R"
        ToB.SEND_BOTH -> "Send L/R"; ToB.SEND_LEFT -> "Send L"; ToB.SEND_RIGHT -> "Send R"
        else -> "Send"
    }
    val before = if (two && !own) a.filter { it.cell < st.splitAt } else emptyList()
    val after = if (two && !apart) a.filter { it.cell >= st.mergeAt } else emptyList()
    val between = a - before.toSet() - after.toSet()

    @Composable
    fun Pill(text: String, filled: Boolean) = Box(Modifier.fillMaxWidth().height(30.dp).clip(CircleShapeOf)
        .background(if (filled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
        .border(1.5.dp, if (filled) MaterialTheme.colorScheme.primary else rail, CircleShapeOf), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    @Composable
    fun Small(block: Preset.Block, named: Boolean) {
        val m = catalog.named(block.model)
        Column(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Spacer(Modifier.fillMaxWidth().height(3.dp).background(colour(m?.category ?: "")))
            Box(Modifier.fillMaxWidth().height(37.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                if (named) Text(m?.name ?: "#${block.model}", fontSize = 9.sp, lineHeight = 11.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 8.dp, vertical = 10.dp)) {
        val narrow = maxWidth < 420.dp
        val pill = if (narrow) 54.dp else 76.dp
        val node = if (narrow) 34.dp else 52.dp
        val gap = if (narrow) 4.dp else 10.dp
        val cols = before.size + maxOf(between.size, b.size) + after.size
        // the input, the letters and the end, and between them the split and the mixer where there are any
        val fixed = pill * 2 + 22.dp + gap * 2 + (if (two && !own) node + gap else 0.dp) + if (two && !apart) node + gap else 0.dp
        val cell = ((maxWidth - fixed) / maxOf(cols, 1) - gap).coerceIn(8.dp, 92.dp)
        val items = ArrayList<Item>()
        var x = 0.dp
        fun put(width: Dp, line: Int, what: @Composable () -> Unit) { items += Item(x, width, line, what) }
        val trunk = if (two) -1 else 0
        if (own) { put(pill, 0) { Pill(inA, false) }; put(pill, 1) { Pill(inB, false) } } else put(pill, trunk) { Pill(source, false) }
        x += pill + gap
        for (k in before) { put(cell, -1) { Small(k, cell >= 44.dp) }; x += cell + gap }
        val split = if (two && !own) x + node / 2 else null
        if (split != null) { put(node, -1) { Pill("Split", true) }; x += node + gap }
        put(22.dp, 0) { PathLetter("A", PATH_A) }
        if (two) put(22.dp, 1) { PathLetter("B", PATH_B) }
        x += 22.dp + gap
        val branch = x
        between.forEachIndexed { i, k -> x = branch + (cell + gap) * i; put(cell, 0) { Small(k, cell >= 44.dp) } }
        b.forEachIndexed { i, k -> x = branch + (cell + gap) * i; put(cell, 1) { Small(k, cell >= 44.dp) } }
        x = branch + (cell + gap) * maxOf(between.size, b.size)
        val merge = if (two && !apart) x + node / 2 else null
        if (merge != null) { put(node, -1) { Pill("Mixer", true) }; x += node + gap }
        for (k in after) { put(cell, -1) { Small(k, cell >= 44.dp) }; x += cell + gap }
        // the ends stand at the right edge while the drawing is narrower than its room
        x = maxOf(x, maxWidth - pill)
        if (apart) { put(pill, 0) { Pill(endA, true) }; put(pill, 1) { Pill(endB, true) } } else put(pill, trunk) { Pill(endA, true) }
        val wide = x + pill
        val height = if (two) 112.dp else 44.dp
        val yA = 22.dp
        val yB = 90.dp
        val yM = if (two) (yA + yB) / 2 else yA
        Box {
            Box(Modifier.width(wide).height(height).drawBehind {
                val line = 2.5.dp.toPx()
                fun at(px: Dp, py: Dp) = Offset(px.toPx(), py.toPx())
                fun go(p: List<Offset>) = drawPath(route(p, 8.dp.toPx()), rail, style = Stroke(line, cap = StrokeCap.Round))
                val left = pill / 2
                val right = wide - pill / 2
                if (!two) { go(listOf(at(left, yA), at(right, yA))); return@drawBehind }
                // in: to the split and into both lines, or each line from its own input
                if (split != null) { go(listOf(at(left, yM), at(split, yM))); go(listOf(at(split, yM), at(split, yA), at(branch, yA))); go(listOf(at(split, yM), at(split, yB), at(branch, yB))) }
                else { go(listOf(at(left, yA), at(branch, yA))); go(listOf(at(left, yB), at(branch, yB))) }
                // out: together at the mixer, or each on to its own end
                if (merge != null) { go(listOf(at(branch, yA), at(merge, yA), at(merge, yM))); go(listOf(at(branch, yB), at(merge, yB), at(merge, yM))); go(listOf(at(merge, yM), at(right, yM))) }
                else { go(listOf(at(branch, yA), at(right, yA))); go(listOf(at(branch, yB), at(right, yB))) }
            }) {
                for (i in items) {
                    val y = when (i.line) { 0 -> yA; 1 -> yB; else -> yM }
                    Box(Modifier.offset(i.x, y - 22.dp).width(i.width).height(44.dp), contentAlignment = Alignment.Center) { i.what() }
                }
            }
        }
    }
}

private val CircleShapeOf = RoundedCornerShape(50)
