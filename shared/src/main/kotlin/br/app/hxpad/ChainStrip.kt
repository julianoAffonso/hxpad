package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.stringResource
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Where everything of the chain on a phone standing is, in dp from the strip's left and top: eight columns between the input and
 * the output, the first row over the second, as a wider window draws it, only longer than the window, so it rolls. The cells are
 * sized so that the window ends part of the way into one: what is cut says there is more.
 *
 * [viewport] is the window's width, [fontScale] the system's: larger text takes larger cells, up to a quarter more.
 * Positions are numbered 1 to 8 along a row; a cell's number is the unit's (1 to 8 on the first row, 11 to 18 on the second).
 */
internal class StripLayout(val viewport: Float, fontScale: Float, val showB: Boolean) {
    val pad = 8f
    val end = 48f
    val gap = 12f
    val between = 32f       // between the two rows: the split's and the merge's nodes sit there
    val cellWidth: Float
    val cellHeight: Float
    init {
        val room = viewport - pad - end
        val base = 60f * fontScale.coerceIn(1f, 1.25f)
        val whole = floor(room / (base + gap)).coerceAtLeast(2f)
        cellWidth = (room / (whole + 0.45f) - gap).coerceAtLeast(56f)
        cellHeight = cellWidth / 1.15f
    }

    val pitch get() = cellWidth + gap
    fun left(position: Int) = pad + end + gap + pitch * (position - 1)
    /** The middle of the gap before [position]; 9: after the last. */
    fun gapBefore(position: Int) = left(position) - gap / 2
    val outLeft get() = left(9)
    val width get() = outLeft + end + pad
    val height get() = if (showB) cellHeight * 2 + between else cellHeight
    fun middle(row: Int) = cellHeight / 2 + row * (cellHeight + between)
    fun top(row: Int) = row * (cellHeight + between)
    val maxScroll get() = (width - viewport).coerceAtLeast(0f)

    /** The cell under a point of the strip, or 0. */
    fun cellAt(x: Float, y: Float): Int {
        val position = (1..8).firstOrNull { x >= left(it) && x <= left(it) + cellWidth } ?: return 0
        val row = (0..if (showB) 1 else 0).firstOrNull { y >= top(it) && y <= top(it) + cellHeight } ?: return 0
        return row * 10 + position
    }

    /** Where the split leaves and the merge comes back: each in the gap before its position, the merge never on the split's node. */
    fun splitX(at: Int) = gapBefore(at.coerceIn(1, 8))
    fun mergeX(split: Int, merge: Int) = maxOf(gapBefore(merge.coerceIn(1, 9)), splitX(split) + 48f)

    /** How far to roll so that from [from] to [to] is in sight: [scroll] itself when it already is, or else with it in the middle. */
    fun reveal(from: Float, to: Float, scroll: Float): Float =
        if (from >= scroll && to <= scroll + viewport) scroll else ((from + to - viewport) / 2).coerceIn(0f, maxScroll)

    /** The overview draws the whole chain in [wide]: an end either side of eight equal places. From the strip's x to its own. */
    fun toOverview(x: Float, wide: Float): Float {
        val slot = (wide - OVERVIEW_END * 2) / 8
        return when {
            x <= gapBefore(1) -> x.coerceAtLeast(0f) / gapBefore(1) * OVERVIEW_END
            x >= gapBefore(9) -> OVERVIEW_END + slot * 8 + ((x - gapBefore(9)) / (width - gapBefore(9))).coerceAtMost(1f) * OVERVIEW_END
            else -> OVERVIEW_END + (x - gapBefore(1)) / pitch * slot
        }
    }

    /** How far to roll for the place touched at [x] of an overview [wide] to be in the middle of the window. */
    fun scrollFor(x: Float, wide: Float): Float {
        val slot = (wide - OVERVIEW_END * 2) / 8
        val at = gapBefore(1) + (x - OVERVIEW_END) / slot * pitch
        return (at - viewport / 2).coerceIn(0f, maxScroll)
    }

    companion object { const val OVERVIEW_END = 14f }
}

/**
 * The signal chain on a phone standing. It reads as it does lying down, from the input on the left to the output on the right,
 * path B under path A, only longer than the window: it rolls under the finger, and over it the whole chain is drawn small, with
 * what is in sight framed. A touch or a slide on that drawing rolls the strip there. The block or the end that is opened is
 * brought into sight, and a block held and carried to either side of the window rolls it along.
 */
@Composable
internal fun ChainStrip(st: UiState, catalog: Catalog, onEnd: (Int) -> Unit, onPlace: (Int, Int) -> Unit, onDrop: (Int, Int) -> Unit, onHold: (Int) -> Unit, onMenu: (Int) -> Unit = {}, onCell: (Int, Preset.Block?) -> Unit) {
    val usesB = st.blocks.any { it.row == 1 }
    var openB by rememberSaveable { mutableStateOf(false) }
    val showB = usesB || openB || st.moving != 0 || st.wish != null
    val full = st.blocks.size >= st.maxBlocks
    val density = LocalDensity.current
    val rail = MaterialTheme.colorScheme.outline
    val scroll = rememberScrollState()

    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        val strip = remember(maxWidth, density.fontScale, showB) { StripLayout(maxWidth.value, density.fontScale, showB) }
        fun px(dp: Float) = with(density) { dp.dp.toPx() }

        // what was opened comes into sight; a preset just loaded starts at the input
        val routing = if (st.end == HxViewModel.SPLIT) st.splitAt else if (st.end == HxViewModel.MERGE) st.mergeAt else 0
        var placed by remember { mutableStateOf(false) }
        LaunchedEffect(st.preset) { if (st.selected == 0 && st.end == 0) scroll.scrollTo(0) }
        LaunchedEffect(st.selected, st.end, routing, strip.viewport, strip.cellWidth) {
            val (from, to) = when {
                st.selected != 0 -> strip.left(st.selected % 10).let { it - strip.gap to it + strip.cellWidth + strip.gap }
                st.end == HxViewModel.IN -> 0f to strip.left(1)
                st.end == HxViewModel.OUT -> strip.outLeft to strip.width
                st.end == HxViewModel.SPLIT -> strip.splitX(st.splitAt).let { it - 24 to it + 24 }
                st.end == HxViewModel.MERGE -> strip.mergeX(st.splitAt, st.mergeAt).let { it - 24 to it + 24 }
                else -> return@LaunchedEffect
            }
            val target = px(strip.reveal(from, to, scroll.value / density.density)).roundToInt()
            if (placed) scroll.animateScrollTo(target) else scroll.scrollTo(target)
            placed = true
        }

        // a block held and carried: which one, how far the finger went, and where the strip was rolled to when it was picked up
        val carry = remember(st.preset) { Carry() }
        var picked by remember { mutableIntStateOf(0) }
        val shape = rememberUpdatedState(strip)
        val drop = rememberUpdatedState(onDrop)
        fun carried() = carry.by + Offset((scroll.value - picked).toFloat(), 0f)
        fun under(): Int {
            if (carry.cell == 0) return 0
            val s = shape.value
            val x = s.left(carry.cell % 10) + s.cellWidth / 2 + carried().x / density.density
            val y = s.middle(carry.cell / 10) + carried().y / density.density
            return s.cellAt(x, y).takeIf { it != carry.cell } ?: 0
        }
        // the cell under the finger, not the finger: the strip is made again when it comes over another one, not at every step
        val over by remember(density, carry) { derivedStateOf { under() } }
        // carried into either side of the window, it takes the strip along
        LaunchedEffect(carry.cell) {
            if (carry.cell == 0) return@LaunchedEffect
            while (true) {
                withFrameNanos { }
                val s = shape.value
                val at = px(s.left(carry.cell % 10) + s.cellWidth / 2) - picked + carry.by.x
                val edge = px(48f)
                val push = when { at < edge -> at - edge; at > px(s.viewport) - edge -> at - px(s.viewport) + edge; else -> 0f }
                if (push != 0f) scroll.dispatchRawDelta(push.coerceIn(-edge, edge) / 4)
            }
        }

        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            if (strip.maxScroll > 0f) Overview(st, catalog, strip, scroll, usesB) else Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                Box(Modifier.size(strip.width.dp, strip.height.dp).drawBehind {
                    val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx()))
                    fun at(x: Float, row: Int) = Offset(x.dp.toPx(), strip.middle(row).dp.toPx())
                    val input = strip.pad + strip.end / 2
                    val output = strip.outLeft + strip.end / 2
                    val between = (strip.middle(0) + strip.middle(1)) / 2
                    fun mid(x: Float) = Offset(x.dp.toPx(), between.dp.toPx())
                    // HXtra's rows in series, as one line (see Chain in Editor.kt)
                    if (st.rows == Preset.SERIAL && showB) {
                        drawPath(route(listOf(at(input, 0), at(output, 0), mid(output), mid(input), at(input, 1), at(output, 1)), 8.dp.toPx()), rail, style = stroke)
                        return@drawBehind
                    }
                    val tail = st.rows == Preset.TAIL && usesB && showB
                    if (!tail) drawLine(rail, at(input, 0), at(output, 0), 3.dp.toPx(), StrokeCap.Round)
                    else (strip.mergeX(st.splitAt, st.mergeAt) + 28f).let { back ->
                        drawPath(route(listOf(at(input, 0), at(output, 0), mid(output), mid(back), at(back, 1), at(output, 1)), 8.dp.toPx()), rail, style = stroke)
                    }
                    if (!showB) return@drawBehind
                    val from = if (usesB) strip.splitX(st.splitAt) else strip.gapBefore(1)
                    val to = if (usesB) strip.mergeX(st.splitAt, st.mergeAt) else strip.gapBefore(9)
                    val way = route(if (usesB && st.ownEnds != null) listOf(at(from, 0), at(from, 1), at(output, 1)) else listOf(at(from, 0), at(from, 1), at(to, 1), at(to, 0)), 8.dp.toPx())
                    // open and holding nothing: its whole way, dashed
                    if (!usesB) drawPath(way, rail.copy(alpha = 0.3f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
                    else {
                        drawPath(way, rail, style = stroke)
                        // the second row's cells outside that stretch stay on a faint rail: nothing flows there
                        val dim = rail.copy(alpha = 0.25f)
                        val placing = st.moving != 0 || carry.cell != 0
                        if (placing && from > strip.left(1)) drawLine(dim, at(strip.left(1), 1), at(from, 1), 3.dp.toPx(), StrokeCap.Round)
                        if (placing && !tail && to < strip.left(8)) drawLine(dim, at(to, 1), at(strip.left(8) + strip.cellWidth, 1), 3.dp.toPx(), StrokeCap.Round)
                    }
                }) {
                    val ends = with(density) { 11.dp.toSp() }      // the ends' and the nodes' letters are part of the drawing: they do not grow
                    val middle = strip.middle(0) - strip.end / 2
                    Box(Modifier.offset(strip.pad.dp, middle.dp)) { End("IN", rail, st.end == HxViewModel.IN, strip.end.dp, ends, 4.dp) { onEnd(HxViewModel.IN) } }
                    val outLow = showB && (st.rows == Preset.SERIAL || st.rows == Preset.TAIL && usesB)
                    Box(Modifier.offset(strip.outLeft.dp, (if (outLow) strip.middle(1) - strip.end / 2 else middle).dp)) { End(st.ownEnds?.first ?: "OUT", rail, st.end == HxViewModel.OUT, strip.end.dp, ends, 4.dp) { onEnd(HxViewModel.OUT) } }
                    st.ownEnds?.takeIf { usesB }?.let { Box(Modifier.offset(strip.outLeft.dp, (strip.middle(1) - strip.end / 2).dp)) { End(it.second, rail, st.end == HxViewModel.MERGE, strip.end.dp, if (st.ownSend) ends * 0.85f else ends, 4.dp) { onEnd(HxViewModel.MERGE) } } }
                    for (row in 0..if (showB) 1 else 0) for (position in 1..8) {
                        val cell = row * 10 + position
                        val block = st.blocks.firstOrNull { it.row == row && it.cell == cell }
                        val held = carry.cell == cell
                        // a free place of the second row where nothing flows is not drawn while nothing is being placed (see Chain)
                        if (block == null && row == 1 && usesB && st.rows != Preset.SERIAL && st.moving == 0 && carry.cell == 0 &&
                            (position < st.splitAt.coerceIn(1, 8) || position >= st.mergeAt.coerceIn(1, 9) && st.rows != Preset.TAIL)) continue
                        val said = said(block, catalog, row, position)
                        Cell(block, catalog, selected = st.selected == cell, moving = st.moving == cell,
                            target = (st.movesBlock || carry.cell != 0) && block == null, aim = over == cell && block == null, full = full,
                            modifier = Modifier.offset(strip.left(position).dp, strip.top(row).dp).zIndex(if (held) 1f else 0f).width(strip.cellWidth.dp)
                                .then(if (block == null) Modifier else Modifier.carries(cell, carry, ::under, { from, to -> drop.value(from, to) }) { picked = scroll.value })
                                .graphicsLayer { if (held) lifted(carried()) }
                                .semantics { contentDescription = said }.rightClick { if (block == null) onHold(cell) else onMenu(cell) },
                            onHold = { onHold(cell) }) { onCell(cell, block) }
                    }
                    // the split and the merge themselves, each on its own junction between the rows: a tap opens its values
                    if (usesB && st.split != null && st.merge != null && st.rows != Preset.SERIAL) {
                        Junctions(st, rail, strip.splitX(st.splitAt).dp, strip.mergeX(st.splitAt, st.mergeAt).dp, ((strip.middle(0) + strip.middle(1)) / 2).dp,
                            touch = 48.dp, node = 28.dp, letter = ends, line = ends, over = 0.5f, gap = { strip.gapBefore(it).dp }, onPlace = onPlace, onEnd = onEnd)
                    }
                }
            }
            // path B folded, or opened by hand and still holding nothing: the line that opens it or folds it again
            if (!showB || (!usesB && openB && st.moving == 0)) PathB(showB, 48.dp, Modifier.padding(horizontal = 16.dp), Modifier.drawBehind {
                drawLine(rail.copy(alpha = 0.3f), Offset(0f, center.y), Offset(size.width, center.y), 3.dp.toPx(), StrokeCap.Round,
                    PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx())))
            }) { openB = !showB }
        }
    }
}

/** What a cell says to a screen reader: its block and whether it is off, or that it is empty, and where it is. */
@Composable
private fun said(block: Preset.Block?, catalog: Catalog, row: Int, position: Int): String {
    val place = stringResource(R.string.chain_place, if (row == 0) "A" else "B", position)
    if (block == null) return stringResource(R.string.chain_free, place)
    val name = catalog.named(block.model)?.name ?: "#${block.model}"
    return stringResource(if (block.on) R.string.chain_block else R.string.chain_block_off, name, place)
}

/**
 * The whole chain, small: a bar a block in its category's colour (only its edge when it is off), a point where there is none,
 * the split and the merge where they are, and a frame around what the strip shows.
 */
@Composable
private fun Overview(st: UiState, catalog: Catalog, strip: StripLayout, scroll: androidx.compose.foundation.ScrollState, usesB: Boolean) {
    val rail = MaterialTheme.colorScheme.outline
    val mark = MaterialTheme.colorScheme.primary
    val chosen = MaterialTheme.colorScheme.onSurface
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val shape = rememberUpdatedState(strip)
    val said = stringResource(R.string.chain_overview) + if (usesB) " " + stringResource(R.string.chain_overview_split, st.splitAt, st.mergeAt) else ""
    Canvas(Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(48.dp)
        .pointerInput(Unit) {
            detectTapGestures { at -> scope.launch { scroll.animateScrollTo((shape.value.scrollFor(at.x / density, size.width / density) * density).roundToInt()) } }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures { change, _ -> change.consume(); scope.launch { scroll.scrollTo((shape.value.scrollFor(change.position.x / density, size.width / density) * density).roundToInt()) } }
        }
        .semantics { contentDescription = said }) {
        val wide = size.width / density
        val edge = StripLayout.OVERVIEW_END
        val slot = (wide - edge * 2) / 8
        val two = strip.showB
        fun y(row: Int) = if (!two) size.height / 2 else size.height / 2 + (if (row == 0) -10 else 10).dp.toPx()
        // the frame first, under what it frames
        val from = strip.toOverview(scroll.value / density, wide).dp.toPx()
        val to = strip.toOverview(scroll.value / density + strip.viewport, wide).dp.toPx()
        val corner = CornerRadius(8.dp.toPx())
        drawRoundRect(mark.copy(alpha = 0.14f), Offset(from, 3.dp.toPx()), Size(to - from, size.height - 6.dp.toPx()), corner)
        drawRoundRect(mark.copy(alpha = 0.7f), Offset(from, 3.dp.toPx()), Size(to - from, size.height - 6.dp.toPx()), corner, style = Stroke(1.dp.toPx()))
        val line = 2.dp.toPx()
        val l = 5.dp.toPx()
        val r = size.width - 5.dp.toPx()
        val series = st.rows == Preset.SERIAL && two
        if (series) drawPath(route(listOf(Offset(l, y(0)), Offset(r, y(0)), Offset(r, (y(0) + y(1)) / 2), Offset(l, (y(0) + y(1)) / 2), Offset(l, y(1)), Offset(r, y(1))), 3.dp.toPx()), rail, style = Stroke(line))
        else drawLine(rail, Offset(l, y(0)), Offset(r, y(0)), line)
        drawCircle(rail, 4.dp.toPx(), Offset(l, y(0)))
        drawCircle(rail, 4.dp.toPx(), Offset(r, y(if (series) 1 else 0)))
        fun gapX(position: Int) = (edge + slot * (position - 1)).dp.toPx()
        if (usesB && !series) {
            val a = gapX(st.splitAt.coerceIn(1, 8))
            val b = maxOf(gapX(st.mergeAt.coerceIn(1, 9)), a + slot.dp.toPx() / 2)
            drawPath(route(if (st.ownEnds != null) listOf(Offset(a, y(0)), Offset(a, y(1)), Offset(r, y(1))) else listOf(Offset(a, y(0)), Offset(a, y(1)), Offset(b, y(1)), Offset(b, y(0))), 4.dp.toPx()), rail, style = Stroke(line))
            if (st.ownEnds != null) drawCircle(rail, 4.dp.toPx(), Offset(r, y(1)))
        }
        for (row in 0..if (two) 1 else 0) for (position in 1..8) {
            val cell = row * 10 + position
            val block = st.blocks.firstOrNull { it.row == row && it.cell == cell }
            val middle = Offset((edge + slot * (position - 0.5f)).dp.toPx(), y(row))
            if (block == null) { drawCircle(rail.copy(alpha = 0.7f), 2.dp.toPx(), middle); continue }
            val tint = colour(catalog.named(block.model)?.category ?: "")
            val box = Size((slot - 6).dp.toPx(), 14.dp.toPx())
            val at = middle - Offset(box.width / 2, box.height / 2)
            val round = CornerRadius(3.dp.toPx())
            if (block.on) drawRoundRect(tint, at, box, round)
            else {
                drawRoundRect(androidx.compose.ui.graphics.lerp(tint, androidx.compose.ui.graphics.Color.Black, 0.75f), at, box, round)
                drawRoundRect(tint.copy(alpha = 0.7f), at, box, round, style = Stroke(1.5.dp.toPx()))
            }
            if (st.selected == cell) drawRoundRect(chosen, at - Offset(2.dp.toPx(), 2.dp.toPx()), Size(box.width + 4.dp.toPx(), box.height + 4.dp.toPx()), CornerRadius(5.dp.toPx()), style = Stroke(2.dp.toPx()))
        }
    }
}
