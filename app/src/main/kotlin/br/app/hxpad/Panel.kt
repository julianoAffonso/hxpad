package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Mp

/**
 * The values of a block, or of an end of the chain: a name, a switch when it can be bypassed, its actions, and one control a
 * value, in the order the unit keeps them. A continuous value is a knob, and so is a whole number (with a mark a step while they
 * are few); a value of two whole numbers is a pair of keys, an on/off a switch, a value that picks a file the button that opens
 * its list.
 *
 * It lays itself out by the width it is given, at the size classes' own limits ([WindowClass]): narrow (a phone standing), the
 * actions take a line of their own under the name and four knobs fit a line at 360 dp; in between (a phone lying down), they roll
 * beside the name, so the values keep the height; wide (a tablet), everything is on the name's line and the knobs are larger.
 *
 * [tint] is the colour the knobs light in: the block's category, as the chain shows it. [lead] is drawn before the name: the way
 * back to the chain, where the values have taken its place.
 */
@Composable
internal fun Knobs(title: String, on: Boolean?, values: List<Mp>, knobs: List<Catalog.Knob>, onOn: (Boolean) -> Unit, onValue: (Int, Mp) -> Unit,
                   key: Int = 0, locked: Boolean = false, onLock: (Boolean) -> Unit = {}, slots: Map<Int, String> = emptyMap(), irs: List<br.app.hxpad.core.Session.Ir> = emptyList(),
                   onSlot: (Int, String) -> Unit = { _, _ -> }, controls: Map<Int, String> = emptyMap(), onControl: ((Int) -> Unit)? = null,
                   tint: Color = Color.Unspecified, lead: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit) {
    // the value being typed in: its index
    var typing by remember(key, title) { mutableStateOf(-1) }
    val list = rememberLazyGridState()
    LaunchedEffect(key, title) { list.scrollToItem(0) }
    val colour = if (tint.isSpecified) tint else MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < WindowClass.COMPACT_WIDTH
        val wide = maxWidth >= WindowClass.EXPANDED_WIDTH
        val ring = if (narrow) 60.dp else if (wide) 88.dp else 64.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 8.dp else 16.dp, vertical = if (wide) 6.dp else 2.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                lead?.invoke()
                Text(title, Modifier.weight(1f), style = if (narrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (wide) actions()
                else if (!narrow) Row(Modifier.weight(2f, fill = false).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
                val lockText = stringResource(if (locked) R.string.unlock_values else R.string.lock_values)
                Box(Modifier.size(44.dp).clip(CircleShape).background(if (locked) Color.Transparent else MaterialTheme.colorScheme.primaryContainer)
                    .clickable { onLock(!locked) }.semantics { contentDescription = lockText }, contentAlignment = Alignment.Center) {
                    ActionIcon(if (locked) "locked" else "unlocked", if (locked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) else MaterialTheme.colorScheme.primary, Modifier.size(24.dp))
                }
                if (on != null) Switch(checked = on, onCheckedChange = onOn)
            }
            if (narrow) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
            // as many knobs a line as fit: four on a phone standing, the whole of most models on one screen of a tablet
            LazyVerticalGrid(GridCells.Adaptive(if (narrow) 84.dp else if (wide) 136.dp else 100.dp), Modifier.fillMaxSize(), state = list,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                itemsIndexed(values, span = { i, v -> GridItemSpan(when { slots[i] != null -> minOf(3, maxLineSpan); v is Mp.Bool || v is Mp.F32 || v is Mp.Int -> 1; else -> maxLineSpan }) }) { i, v ->
                    val knob = knobs.getOrNull(i)
                    val name = knob?.name ?: stringResource(R.string.extra_value, i + 1)
                    val kind = slots[i]
                    val onName = onControl?.let { { it(i) } }
                    when {
                        // a value that picks a User IR slot shows what the slot holds and opens the list, with the imports
                        kind != null -> {
                            val n = (v as? Mp.F32)?.value?.toInt() ?: (v as? Mp.Int)?.value?.toInt() ?: 0
                            Tile(name, controls[i], onName, ring, wide) {
                                OutlinedButton(onClick = { onSlot(i, kind) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                                    Text("$n  ·  " + (irs.firstOrNull { it.slot + 1 == n }?.name ?: "…"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        v is Mp.Bool -> Tile(name, controls[i], onName, ring, wide) {
                            Switch(checked = v.value, enabled = !locked, onCheckedChange = { onValue(i, Mp.Bool(it)) }, modifier = Modifier.semantics { contentDescription = name })
                        }
                        v is Mp.F32 -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 1f).let { if (it > lo) it else lo + 1f }
                            Tile(name, controls[i], onName, ring, wide) {
                                Knob(v.value, lo..hi, { onValue(i, Mp.F32(it)) }, name, shown(v.value, lo, hi), enabled = !locked, default = knob?.default,
                                    fromCentre = knob != null && centred(knob), tint = colour, size = ring, onType = { typing = i })
                            }
                        }
                        v is Mp.Int -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 127f).let { if (it > lo) it else lo + 1f }
                            Tile(name, controls[i], onName, ring, wide) {
                                // two whole numbers are a choice of two, one tap each; more are a knob that stops at each
                                if (hi - lo < 2f) TwoKeys(v.value, lo.toLong(), hi.toLong(), name, !locked, colour) { onValue(i, Mp.Int(it, v.format)) }
                                else Knob(v.value.toFloat(), lo..hi, { onValue(i, Mp.Int(Math.round(it).toLong(), v.format)) }, name, v.value.toString(), enabled = !locked,
                                    steps = (hi - lo).toInt(), default = knob?.default, fromCentre = knob != null && centred(knob), tint = colour, size = ring, onType = { typing = i })
                            }
                        }
                        else -> Text("$name: $v", Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }

    // precision: the value typed in, in the units it shows
    values.getOrNull(typing)?.let { v ->
        val knob = knobs.getOrNull(typing)
        val lo = knob?.min ?: 0f
        val hi = (knob?.max ?: if (v is Mp.Int) 127f else 1f).let { if (it > lo) it else lo + 1f }
        val tenths = v is Mp.F32 && lo == 0f && hi == 1f
        var text by remember(typing) { mutableStateOf(if (v is Mp.F32) shown(v.value, lo, hi) else (v as? Mp.Int)?.value?.toString().orEmpty()) }
        val typed = text.replace(',', '.').toFloatOrNull()
        val range = if (tenths) "0 – 10" else "${shown(lo, lo, hi)} – ${shown(hi, lo, hi)}"
        fun put(x: Float) { onValue(typing, if (v is Mp.Int) Mp.Int(Math.round(x).toLong(), v.format) else Mp.F32(x)); typing = -1 }
        // the model's own value for it, one tap away
        val default = knob?.default?.takeIf { it in lo..hi }
        AlertDialog(onDismissRequest = { typing = -1 },
            title = { Text(knob?.name ?: stringResource(R.string.extra_value, typing + 1)) },
            text = { SelectedField(text, { text = it.take(12) }, supportingText = { Text(range) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) },
            confirmButton = { TextButton(enabled = typed != null, onClick = { put((if (tenths) typed!! / 10f else typed!!).coerceIn(lo, hi)) }) { Text(stringResource(R.string.ok)) } },
            dismissButton = {
                Row {
                    if (default != null) TextButton(onClick = { put(default) }) {
                        Text(stringResource(R.string.value_default, if (v is Mp.Int) Math.round(default).toString() else shown(default, lo, hi)))
                    }
                    TextButton(onClick = { typing = -1 }) { Text(stringResource(R.string.cancel)) }
                }
            })
    }
}

/** A value that rests in the middle of its range and goes to either side: its knob lights from the middle. */
private fun centred(knob: Catalog.Knob) = knob.display in CENTRED || (knob.min < 0f && knob.min == -knob.max)
private val CENTRED = setOf("pan", "abpan", "blend")

/**
 * One value's place in the panel: its control, as tall as a knob whatever it is, and under it the value's name. With what moves
 * the value (a pedal, a footswitch, the snapshots) under the name; a tap on the name opens that choice.
 */
@Composable
private fun Tile(name: String, moves: String?, onName: (() -> Unit)?, height: Dp, large: Boolean, control: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) { control() }
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp).clip(RoundedCornerShape(6.dp)).then(if (onName != null) Modifier.clickable(onClick = onName) else Modifier).padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
            if (moves != null) Text(moves, Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }

/** A value of two whole numbers: both in sight, a tap on one chooses it. */
@Composable
private fun TwoKeys(now: Long, first: Long, second: Long, name: String, enabled: Boolean, tint: Color, onPick: (Long) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.clip(shape).border(1.dp, MaterialTheme.colorScheme.outline, shape).selectableGroup().semantics { contentDescription = name }) {
        for (x in listOf(first, second)) Box(Modifier.size(36.dp, 40.dp).background(if (x == now) tint.copy(alpha = if (enabled) 0.4f else 0.2f) else Color.Transparent)
            .selectable(selected = x == now, enabled = enabled, role = Role.RadioButton) { if (x != now) onPick(x) }, contentAlignment = Alignment.Center) {
            Text(x.toString(), fontWeight = if (x == now) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (x == now) 1f else 0.6f))
        }
    }
}
