package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

// What the chain is made of whichever way it is laid out: whole across the window (Chain, in Editor.kt) or rolling (ChainStrip.kt).

/** A block held and carried by the finger: its cell (0: none) and how far the finger went. */
@Stable
internal class Carry {
    var cell by mutableIntStateOf(0)
    var by by mutableStateOf(Offset.Zero)
    fun letGo() { cell = 0; by = Offset.Zero }
}

/** The block of [cell] is picked up by a long press, carried, and let go over the cell that [under] says is there (0: none). */
internal fun Modifier.carries(cell: Int, carry: Carry, under: () -> Int, onDrop: (from: Int, to: Int) -> Unit, onPick: () -> Unit = {}) = pointerInput(cell) {
    detectDragGesturesAfterLongPress(
        onDragStart = { carry.letGo(); carry.cell = cell; onPick() },
        onDrag = { change, by -> change.consume(); carry.by += by },
        onDragEnd = { val to = under(); val from = carry.cell; carry.letGo(); if (to != 0 && to != from) onDrop(from, to) },
        onDragCancel = { carry.letGo() })
}

/** How a carried block is drawn: where the finger has it, over the rest. */
internal fun GraphicsLayerScope.lifted(by: Offset) { translationX = by.x; translationY = by.y; scaleX = 1.08f; scaleY = 1.08f; alpha = 0.9f }

/** The split and the merge themselves, each a node on its own junction between the rows: a tap opens its values. */
@Composable
internal fun Junctions(st: UiState, rail: Color, splitX: Dp, mergeX: Dp, y: Dp, /** what takes the finger */ touch: Dp, /** what is seen */ node: Dp, letter: TextUnit, line: TextUnit = TextUnit.Unspecified, over: Float = 0f, /** where there is room, the whole word and not its first letter */ named: Boolean = false, onEnd: (Int) -> Unit) {
    for ((x, what) in listOf(splitX to HxViewModel.SPLIT, mergeX to HxViewModel.MERGE)) {
        val on = st.end == what
        val text = if (what == HxViewModel.SPLIT) "Split" else "Mixer"
        Box(Modifier.offset(x - touch / 2, y - touch / 2).zIndex(over).size(touch).clip(CircleShape).clickable { onEnd(what) }
            .semantics { contentDescription = text }, contentAlignment = Alignment.Center) {
            Box((if (named) Modifier.size(44.dp, node - 6.dp) else Modifier.size(node)).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(2.dp, if (on) MaterialTheme.colorScheme.primary else rail, CircleShape), contentAlignment = Alignment.Center) {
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
