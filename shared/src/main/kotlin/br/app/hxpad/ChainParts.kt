package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.stringResource

// What the chain is made of whichever way it is laid out: whole across the window (Chain, in Editor.kt) or rolling (ChainStrip.kt).

/** A block held and carried by the finger: its cell (0: none) and how far the finger went. */
@Stable
internal class Carry {
    var cell by mutableIntStateOf(0)
    var by by mutableStateOf(Offset.Zero)
    fun letGo() { cell = 0; by = Offset.Zero }
}

/** The block of [cell] is picked up by a long press, carried, and let go over the cell that [under] says is there (0: none). Another [carry] (another preset) lets go of it. */
internal fun Modifier.carries(cell: Int, carry: Carry, under: () -> Int, onDrop: (from: Int, to: Int) -> Unit, onPick: () -> Unit = {}) = pointerInput(cell, carry) {
    detectDragGesturesAfterLongPress(
        onDragStart = { carry.letGo(); carry.cell = cell; onPick() },
        onDrag = { change, by -> change.consume(); carry.by += by },
        onDragEnd = { val to = under(); val from = carry.cell; carry.letGo(); if (to != 0 && to != from) onDrop(from, to) },
        onDragCancel = { carry.letGo() })
}

/** How a carried block is drawn: where the finger has it, over the rest. */
internal fun GraphicsLayerScope.lifted(by: Offset) { translationX = by.x; translationY = by.y; scaleX = 1.08f; scaleY = 1.08f; alpha = 0.9f }

/** What comes of a junction put in a gap: where both are then, and the moves of path B's blocks (cell to cell), in an order that finds every cell free. */
internal class Routed(val split: Int, val merge: Int, val moves: List<Pair<Int, Int>>)

/** Path B as the junctions see it: its blocks between them, by column, and how far each junction may go without meeting a block that is outside. */
private class PathOf(st: UiState) {
    val split = st.splitAt.coerceIn(1, 8)
    val merge = st.mergeAt.coerceIn(1, 9)
    private val columns = st.blocks.filter { it.row == 1 }.map { it.cell - 10 }.sorted()
    val inside = columns.filter { it >= split && it < merge }
    val first = (columns.lastOrNull { it < split } ?: 0) + 1
    val last = columns.firstOrNull { it >= merge } ?: 9
}

/**
 * Where a junction may be dragged: the gaps between the cells of the first row, from 1 (before the first) to 9 (after the last).
 * It takes no cell, so a gap between two blocks is as good as any other, and what it meets on path B gives way ([routed]): the
 * blocks go ahead of it, and then the other junction. It stops only where those blocks have no cell left.
 */
internal fun junctionRange(st: UiState, end: Int): IntRange = with(PathOf(st)) {
    if (end == HxViewModel.SPLIT) 1..maxOf(split, minOf(last - inside.size, 8)) else minOf(merge, first + inside.size)..9
}

/** [end] put in the gap [to], with path B's blocks kept between the split and the merge. */
internal fun routed(st: UiState, end: Int, to: Int): Routed = with(PathOf(st)) {
    if (end == HxViewModel.SPLIT) {
        var free = to
        val moves = inside.map { c -> maxOf(c, free).let { free = it + 1; c + 10 to it + 10 } }.reversed()
        Routed(to, maxOf(merge, free), moves.filter { it.first != it.second })
    } else {
        var free = to - 1
        val moves = inside.reversed().map { c -> minOf(c, free).let { free = it - 1; c + 10 to it + 10 } }.reversed()
        Routed(minOf(split, free + 1), to, moves.filter { it.first != it.second })
    }
}

/**
 * The split and the merge themselves, each a node on its own junction between the rows: a tap opens its values, and dragged
 * along the chain it goes to the gap nearest the finger. [gap]: the middle of the gap before a cell of the first row.
 */
@Composable
internal fun Junctions(st: UiState, rail: Color, splitX: Dp, mergeX: Dp, y: Dp, /** what takes the finger */ touch: Dp, /** what is seen */ node: Dp, letter: TextUnit, line: TextUnit = TextUnit.Unspecified, over: Float = 0f, /** where there is room, the whole word and not its first letter */ named: Boolean = false,
                       gap: (Int) -> Dp, onPlace: (end: Int, position: Int) -> Unit, onEnd: (Int) -> Unit) {
    val density = LocalDensity.current
    for ((x, what) in listOf(splitX to HxViewModel.SPLIT, mergeX to HxViewModel.MERGE)) {
        if (what == HxViewModel.MERGE && st.ownEnds != null) continue      // path B has its own end: no mixer to draw
        val on = st.end == what
        val text = if (what == HxViewModel.SPLIT) "Split" else "Mixer"
        val at = if (what == HxViewModel.SPLIT) st.splitAt.coerceIn(1, 8) else st.mergeAt.coerceIn(1, 9)
        val range = junctionRange(st, what)
        // Move was tapped, as for a block: every gap it may go to is a place to tap, and itself ends it
        val asked = st.moving == HxViewModel.endCell(what)
        if (asked) for (p in range) if (p != at) Box(Modifier.offset(gap(p) - touch / 2, y - touch / 2).zIndex(over + 1f).size(touch).clip(CircleShape).clickable { onPlace(what, p) }
            .semantics { contentDescription = "$text → $p" }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(node).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text("+", fontSize = letter, lineHeight = letter, color = MaterialTheme.colorScheme.primary)
            }
        }
        // how far the finger took it; null while nobody holds it. Another preset, or another place, lets it go
        var by by remember(st.preset, at, range) { mutableStateOf<Float?>(null) }
        fun finger() = (x + with(density) { (by ?: 0f).toDp() }).coerceIn(minOf(x, gap(range.first)), maxOf(x, gap(range.last)))
        fun target() = range.minBy { kotlin.math.abs((gap(it) - finger()).value) }
        val held = by != null
        // the gap it would go to, lit while it is carried
        if (held) Box(Modifier.offset(gap(target()) - 5.dp, y - 24.dp).zIndex(over).size(10.dp, 48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)))
        val place by rememberUpdatedState { val to = target(); by = null; if (to != at) onPlace(what, to) }
        Box(Modifier.offset((if (held) finger() else x) - touch / 2, y - touch / 2).zIndex(if (held) over + 1f else over).size(touch).clip(CircleShape).alpha(if (held) 0.6f else 1f).clickable { if (asked) onPlace(what, at) else onEnd(what) }
            .pointerInput(what, st.preset, at, range) {
                detectHorizontalDragGestures(onDragStart = { by = 0f }, onDragEnd = { place() }, onDragCancel = { by = null }) { change, d -> change.consume(); by = (by ?: 0f) + d }
            }
            .semantics { contentDescription = text }, contentAlignment = Alignment.Center) {
            val lit = on || held || asked
            Box((if (named) Modifier.size(44.dp, node - 6.dp) else Modifier.size(node)).clip(CircleShape).background(if (lit) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(2.dp, if (lit) MaterialTheme.colorScheme.primary else rail, CircleShape), contentAlignment = Alignment.Center) {
                Text(if (named) text else text.take(1), fontSize = letter, maxLines = 1, softWrap = false, lineHeight = line, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** The line that opens an empty path B, or folds it again when it is [open]. [drawn]: what is drawn under its words. */
@Composable
internal fun PathB(open: Boolean, height: Dp, modifier: Modifier = Modifier, drawn: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).then(drawn), contentAlignment = Alignment.Center) {
        Text(stringResource(if (open) R.string.path_b_close else R.string.path_b_open), Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 10.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
