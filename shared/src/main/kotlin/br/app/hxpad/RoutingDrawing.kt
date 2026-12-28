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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.Wiring
import br.app.hxpad.platform.stringResource
import br.app.hxpad.core.Preset

/** The colour each path's letter has, in the Routing window's drawing and on its cards. */
internal val PATH_A = Color(0xFFF59E12)
internal val PATH_B = Color(0xFF26C6DA)
/** a block that is there for the routing: its outline here, and what the window says of it */
internal val PUT = Color(0xFFCE93D8)

@Composable
internal fun PathLetter(letter: String, colour: Color) = Box(Modifier.height(22.dp).widthIn(min = 22.dp).clip(RoundedCornerShape(6.dp)).background(colour), contentAlignment = Alignment.Center) {
    Text(letter, Modifier.padding(horizontal = if (letter.length > 1) 5.dp else 0.dp), fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = Color.Black)
}

/** A thing of the drawing: its left edge, its width, and the line it stands on (0 A's, 1 B's, -1 between the two). */
private class Item(val x: Dp, val width: Dp, val line: Int, val what: @Composable () -> Unit)

/**
 * The present routing as a small drawing: what comes in at the left, the two lines with their blocks and
 * each line's end at the right. It is drawn as the chain is (the split, the mixer where the paths join), in far less room. It
 * always fits its width, so that both ends are in sight: where the blocks get too small for their names a line's are one, with how many they are. The blocks are the preset's own; a line
 * with none is its two ends and the wire. Tapping an end shows its jacks ([onIn], [onOut]).
 */
@Composable
internal fun RoutingDrawing(st: UiState, catalog: Catalog, /** as it is, or as two lines asked for will be; null: a routing of its own */ w: Wiring?,
                            /** the cells of the blocks that are there for the routing */ put: Set<Int>, onIn: () -> Unit = {}, onOut: () -> Unit = {}) {
    val rail = MaterialTheme.colorScheme.outline
    val two = st.blocks.any { it.row == 1 } || st.wish != null
    val a = st.blocks.filter { it.row == 0 }.sortedBy { it.cell }
    val b = st.blocks.filter { it.row == 1 }.sortedBy { it.cell }
    val pathB = w?.b
    val apart = two && if (w == null) st.ownSend else pathB != null && pathB.to != w.a.to
    // two inputs do not leave one another at a split
    val own = two && w != null && pathB != null && (w.ownReturn || pathB.from != w.a.from)
    val source = w?.let { inName(it.a.from) } ?: Preset.INPUTS[st.inputSource.coerceAtLeast(1)] ?: "#${st.inputSource}"
    val inB = pathB?.let { inName(it.from) }.orEmpty()
    val endA = w?.let { outName(it.a.to) } ?: "Main"
    val endB = pathB?.let { outName(it.to) } ?: "Send"
    val kind = when (st.split?.model) { 256 -> "A/B"; 258 -> "Crossover"; 563 -> "Dynamic"; else -> "Split" }
    val before = if (two && !own) a.filter { it.cell < st.splitAt && b.isNotEmpty() } else emptyList()
    val after = if (two && !apart && b.isNotEmpty()) a.filter { it.cell >= st.mergeAt } else emptyList()
    val between = a - before.toSet() - after.toSet()

    @Composable
    fun Pill(text: String, filled: Boolean, onTap: (() -> Unit)? = null) = Box(Modifier.fillMaxWidth().height(30.dp).clip(CircleShapeOf).then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
        .background(if (filled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
        .border(1.5.dp, if (filled) MaterialTheme.colorScheme.primary else rail, CircleShapeOf), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    @Composable
    fun Small(block: Preset.Block, named: Boolean) {
        val m = catalog.named(block.model)
        Column(Modifier.fillMaxWidth().height(40.dp).then(if (block.cell in put) Modifier.dashed() else Modifier).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Spacer(Modifier.fillMaxWidth().height(3.dp).background(colour(m?.category ?: "")))
            Box(Modifier.fillMaxWidth().height(37.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                if (named) Text(m?.name ?: "#${block.model}", fontSize = 9.sp, lineHeight = 11.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    /** the blocks of a line where they do not fit by name: how many, under the first one's colour */
    @Composable
    fun Folded(blocks: List<Preset.Block>, cell: Dp) = Column(Modifier.fillMaxWidth().height(40.dp).then(if (blocks.any { it.cell in put }) Modifier.dashed() else Modifier).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Spacer(Modifier.fillMaxWidth().height(3.dp).background(colour(catalog.named(blocks[0].model)?.category ?: "")))
        Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) { Text(if (cell < 34.dp) "${blocks.size}" else stringResource(R.string.route_blocks, blocks.size), fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center) }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 8.dp, vertical = 10.dp)) {
        val narrow = maxWidth < 420.dp
        val pill = if (narrow) 54.dp else 76.dp
        val mixer = if (narrow) 34.dp else 52.dp
        // a split with a long name (Crossover, Dynamic) has the room it needs; the mixer beside it needs no more than ever
        val node = if (kind.length > 5) { if (narrow) 58.dp else 68.dp } else mixer
        val gap = if (narrow) 4.dp else 10.dp
        // the input, the letters and the end, and between them the split and the mixer where there are any
        val fixed = pill * 2 + 22.dp + gap * 2 + (if (two && !own) node + gap else 0.dp) + if (two && !apart) mixer + gap else 0.dp
        fun wide(cols: Int) = (maxWidth - fixed) / maxOf(cols, 1) - gap
        // those before the split, on each line and past the mixer each fold by themselves
        val fold = wide(before.size + maxOf(between.size, b.size) + after.size) < 44.dp
        fun shown(l: List<Preset.Block>): List<List<Preset.Block>> = if (!fold || l.size < 2) l.map { listOf(it) } else listOf(l)
        val befores = shown(before); val lineA = shown(between); val lineB = shown(b); val afters = shown(after)
        val cols = befores.size + maxOf(lineA.size, lineB.size) + afters.size
        // on the narrowest phone all of it is drawn smaller rather than cut: the ends are what this drawing is for
        val need = fixed + (COUNT + gap) * cols
        val small = if (need > maxWidth) maxWidth / need else 1f
        val room = maxWidth / small
        // a line's blocks told as one take the room there is: the wire after them would say nothing
        val cell = wide(cols).coerceIn(COUNT, if (fold) 240.dp else 104.dp)
        @Composable
        fun Some(l: List<Preset.Block>) = if (l.size == 1) Small(l[0], cell >= 34.dp) else Folded(l, cell)
        val items = ArrayList<Item>()
        var x = 0.dp
        fun place(width: Dp, line: Int, what: @Composable () -> Unit) { items += Item(x, width, line, what) }
        val trunk = if (two) -1 else 0
        if (own) { place(pill, 0) { Pill(source, false, onIn) }; place(pill, 1) { Pill(inB, false, onIn) } } else place(pill, trunk) { Pill(source, false, onIn) }
        x += pill + gap
        for (k in befores) { place(cell, -1) { Some(k) }; x += cell + gap }
        val split = if (two && !own) x + node / 2 else null
        if (split != null) { place(node, -1) { Pill(kind, true) }; x += node + gap }
        if (two) { place(22.dp, 0) { PathLetter("A", PATH_A) }; place(22.dp, 1) { PathLetter("B", PATH_B) } }
        x += 22.dp + gap
        val branch = x
        lineA.forEachIndexed { i, k -> x = branch + (cell + gap) * i; place(cell, 0) { Some(k) } }
        lineB.forEachIndexed { i, k -> x = branch + (cell + gap) * i; place(cell, 1) { Some(k) } }
        x = branch + (cell + gap) * maxOf(lineA.size, lineB.size)
        val merge = if (two && !apart) x + mixer / 2 else null
        if (merge != null) { place(mixer, -1) { Pill("Mixer", true) }; x += mixer + gap }
        for (k in afters) { place(cell, -1) { Some(k) }; x += cell + gap }
        // the ends stand at the right edge while the drawing is narrower than its room
        x = maxOf(x, room - pill)
        if (apart) { place(pill, 0) { Pill(endA, true, onOut) }; place(pill, 1) { Pill(endB, true, onOut) } } else place(pill, trunk) { Pill(endA, true, onOut) }
        val wide = x + pill
        val height = if (two) 112.dp else 44.dp
        val yA = 22.dp
        val yB = 90.dp
        val yM = if (two) (yA + yB) / 2 else yA
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * small, density.fontScale)) {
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

/** the narrowest place for blocks that are only counted */
private val COUNT = 22.dp

private val CircleShapeOf = RoundedCornerShape(50)

/** The dashed outline of a block that is there for the routing. */
private fun Modifier.dashed() = drawBehind {
    val out = 2.5.dp.toPx()
    drawRoundRect(PUT, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(8.dp.toPx()), Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))))
}
