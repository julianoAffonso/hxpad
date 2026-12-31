package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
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
import br.app.hxpad.platform.stringResource

/**
 * The values of a block, or of an end of the chain: a name, a switch when it can be bypassed, its actions, and one control a
 * value, in the order the unit keeps them. A continuous value is a knob, and so is a whole number (with a mark a step while they
 * are few); a value of two whole numbers is a pair of keys, an on/off a switch, a value that picks a file the button that opens
 * its list.
 *
 * It lays itself out by the width it is given, at the size classes' own limits ([WindowClass]): narrow (a phone standing), the
 * actions take a line of their own under the name and four knobs fit a line at 360 dp; in between (a phone lying down, a tablet
 * standing), they sit beside the name, so the values keep the height; wide (a tablet lying down), the knobs are larger. At any
 * width the actions the line has no room for are in the "⋯" menu at its end: none rolls out of sight.
 *
 * [tint] is the colour the knobs light in: the block's category, as the chain shows it. [lead] is drawn before the name: the way
 * back to the chain, where the values have taken its place.
 */
@Composable
internal fun Knobs(title: String, on: Boolean?, values: List<Mp>, knobs: List<Catalog.Knob>, onOn: (Boolean) -> Unit, onValue: (Int, Mp) -> Unit,
                   key: Int = 0, locked: Boolean = false, onLock: (Boolean) -> Unit = {}, /** a locked value was tapped or dragged */ onLocked: () -> Unit = {}, slots: Map<Int, String> = emptyMap(), irs: List<br.app.hxpad.core.Session.Ir> = emptyList(),
                   onSlot: (Int, String) -> Unit = { _, _ -> }, controls: Map<Int, String> = emptyMap(), onControl: ((Int) -> Unit)? = null,
                   tint: Color = Color.Unspecified, lead: (@Composable () -> Unit)? = null, actions: List<PanelAction> = emptyList(), more: List<PanelAction> = emptyList(),
                   before: (@Composable () -> Unit)? = null, /** every action as a list, asked for by the mouse on the block itself */ menu: Boolean = false, onMenuSeen: () -> Unit = {}) {
    // the value being typed in: its index
    var typing by remember(key, title) { mutableStateOf(-1) }
    val list = rememberLazyGridState()
    LaunchedEffect(key, title) { list.scrollToItem(0) }
    val colour = if (tint.isSpecified) tint else MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < WindowClass.COMPACT_WIDTH
        val wide = maxWidth >= WindowClass.EXPANDED_WIDTH
        val tight = maxHeight < 320.dp
        val drawn = values.indices.filter { knobs.getOrNull(it)?.hidden != true }
        // nothing is left out of sight while a smaller size shows it: the largest knobs whose lines all fit in the height there is
        // (a tablet lying down is short once Android's bars have their share). Where not even the smallest do, the size of the width, and it rolls
        fun marked(i: Int) = controls[i] != null || onControl != null && values[i] is Mp.Bool      // a line more under the name
        val letters = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val under = 12.dp + 21.dp * letters; val mark1 = 17.dp * letters      // what a knob has under its ring, and a mark's line, as measured
        fun fits(size: KnobSize): Boolean {
            val across = ((maxWidth - 16.dp) / size.cell).toInt().coerceAtLeast(1)
            var tall = if (tight) 61.dp else 69.dp      // the name's line and the list's own margins
            var free = 0; var mark = false
            for (i in drawn) {
                val span = if (slots[i] != null) minOf(3, across) else 1
                if (span > free) { if (mark) tall += mark1; mark = false; tall += size.ring + under; free = across }
                free -= span; if (marked(i)) mark = true
            }
            return tall + (if (mark) mark1 else 0.dp) <= maxHeight
        }
        val usual = if (narrow) KnobSize(60.dp, 84.dp) else if (wide) KNOB_SIZES[0] else KNOB_SIZES[2]
        val size = if (narrow) usual else KNOB_SIZES.filter { it.ring <= usual.ring }.let { all -> all.firstOrNull(::fits) ?: if (wide) all[2] else usual }
        val ring = size.ring
        val large = wide && size === KNOB_SIZES[0]
        Column(Modifier.fillMaxSize()) {
            val any = actions.isNotEmpty() || more.isNotEmpty() || before != null
            Row(Modifier.fillMaxWidth().padding(horizontal = if (wide) 16.dp else 8.dp, vertical = if (wide && !tight) 6.dp else 2.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 6.dp)) {
                lead?.invoke()
                val style = if (narrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
                // beside the actions the name keeps its own width, up to a share of the line; the actions have the rest
                if (narrow) Text(title, Modifier.weight(1f), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else {
                    Text(title, Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * (if (wide) 0.4f else 0.3f)), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (any) Actions(title, actions, more, before, tight = !wide, toEnd = true, modifier = Modifier.weight(1f), all = menu, onAllSeen = onMenuSeen) else Box(Modifier.weight(1f))
                }
                val lockText = stringResource(if (locked) R.string.unlock_values else R.string.lock_values)
                Named(lockText) { Box(Modifier.size(44.dp).clip(CircleShape).background(if (locked) Color.Transparent else MaterialTheme.colorScheme.primaryContainer)
                    .clickable { onLock(!locked) }.semantics { contentDescription = lockText }, contentAlignment = Alignment.Center) {
                    ActionIcon(if (locked) "locked" else "unlocked", if (locked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) else MaterialTheme.colorScheme.primary, Modifier.size(24.dp))
                } }
                if (on != null) Switch(checked = on, onCheckedChange = onOn)
            }
            if (narrow && any) Actions(title, actions, more, before, tight = true, toEnd = false, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), all = menu, onAllSeen = onMenuSeen)
            // as many knobs a line as fit: four on a phone standing, the whole of most models on one screen of a tablet
            // the list moves under a finger only when it does not all fit
            val hint = Modifier.saysLocked(locked, { list.canScrollForward || list.canScrollBackward }, onLocked)
            LazyVerticalGrid(GridCells.Adaptive(size.cell), Modifier.fillMaxSize().fadesBelow(MaterialTheme.colorScheme.surface) { list.canScrollForward }, state = list,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                items(drawn, span = { i -> GridItemSpan(when { slots[i] != null -> minOf(3, maxLineSpan); values[i] is Mp.Bool || values[i] is Mp.F32 || values[i] is Mp.Int -> 1; else -> maxLineSpan }) }) { i ->
                    val v = values[i]
                    val knob = knobs.getOrNull(i)
                    val name = valueName(knobs, i, v)
                    val kind = slots[i]
                    // a number the catalog has no knob for has no range the app knows: it moves from where the unit has it
                    // (Nudge), never along a scale the app made up
                    val known = knob != null && !knob.unknown
                    val onName = onControl?.let { { it(i) } }
                    when {
                        // a value that picks a User IR slot shows what the slot holds and opens the list, with the imports
                        kind != null -> {
                            val n = (v as? Mp.F32)?.value?.toInt() ?: (v as? Mp.Int)?.value?.toInt() ?: 0
                            Tile(name, controls[i], onName, ring, large, hint) {
                                OutlinedButton(onClick = { onSlot(i, kind) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                                    Text("$n  ·  " + (irs.firstOrNull { it.slot + 1 == n }?.name ?: stringResource(R.string.ir_slot_empty)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        // an on/off whose states have names of their own shows both, as a choice of two
                        v is Mp.Bool && knob?.named == true -> Tile(name, controls[i], onName, ring, large, hint, offer = true) {
                            TwoKeys(if (v.value) 1 else 0, 0, 1, name, !locked, colour, knob.labels) { onValue(i, Mp.Bool(it == 1L)) }
                        }
                        v is Mp.Bool -> Tile(name, controls[i], onName, ring, large, hint, offer = true) {
                            Switch(checked = v.value, enabled = !locked, onCheckedChange = { onValue(i, Mp.Bool(it)) }, modifier = Modifier.semantics { contentDescription = name })
                        }
                        v is Mp.F32 && !known -> Tile(name, controls[i], onName, ring, large, hint) {
                            Nudge(Units.plain(v.value), name, !locked, { onValue(i, Mp.F32(Units.nudged(v.value, it))) }) { typing = i }
                        }
                        v is Mp.Int && !known -> Tile(name, controls[i], onName, ring, large, hint) {
                            Nudge(v.value.toString(), name, !locked, { onValue(i, Mp.Int(v.value + if (it) 1 else -1, v.format)) }) { typing = i }
                        }
                        v is Mp.F32 -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 1f).let { if (it > lo) it else lo + 1f }
                            val read = reading(knob, v.value, lo, hi)
                            Tile(name, controls[i], onName, ring, large, hint) {
                                Knob(v.value, lo..hi, { onValue(i, Mp.F32(it)) }, name, read.text, enabled = !locked, default = knob?.default,
                                    fromCentre = knob != null && centred(knob), tint = colour, size = ring, onType = { typing = i }, state = read.toString(), unit = read.unit)
                            }
                        }
                        v is Mp.Int -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 127f).let { if (it > lo) it else lo + 1f }
                            Tile(name, controls[i], onName, ring, large, hint) {
                                // two whole numbers are a choice of two, one tap each; more are a knob that stops at each
                                // a choice shows the name of its value, as the unit does
                                if (hi - lo < 2f) TwoKeys(v.value, lo.toLong(), hi.toLong(), name, !locked, colour, knob?.labels ?: emptyMap()) { onValue(i, Mp.Int(it, v.format)) }
                                else Knob(v.value.toFloat(), lo..hi, { onValue(i, Mp.Int(Math.round(it).toLong(), v.format)) }, name, knob?.label(v.value) ?: v.value.toString(), enabled = !locked,
                                    steps = (hi - lo).toInt(), default = knob?.default, fromCentre = knob != null && centred(knob), tint = colour, size = ring, onType = { typing = i })
                            }
                        }
                        else -> Text("$name: $v", Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }

    // precision: the value typed in, in the units it shows; a choice is picked from the list of its names
    values.getOrNull(typing)?.let { v ->
        val knob = knobs.getOrNull(typing)?.takeUnless { it.unknown }
        // what moves this value, and the way to choose it
        val controlled: (@Composable () -> Unit)? = onControl?.let { go -> val i = typing; {
            OutlinedButton(onClick = { typing = -1; go(i) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(controls[i]?.let { stringResource(R.string.control_by, it) } ?: stringResource(R.string.control_add), textAlign = TextAlign.Center)
            }
        } }
        if (v is Mp.Int && knob != null && knob.labels.isNotEmpty()) {
            val options = (knob.min.toLong()..knob.max.toLong()).map { it to (knob.label(it) ?: it.toString()) }
            ChoiceDialog(valueName(knobs, typing, v), options, v.value, { onValue(typing, Mp.Int(it, v.format)); typing = -1 }, controlled) { typing = -1 }
            return@let
        }
        val lo = knob?.min ?: 0f
        val hi = (knob?.max ?: if (v is Mp.Int) 127f else 1f).let { if (it > lo) it else lo + 1f }
        // a continuous value is typed in the unit it is read in: milliseconds, a percentage, 0 to 10
        fun typedAs(x: Float) = if (v !is Mp.F32) Math.round(x).toString() else if (knob != null) Units.toTyped(knob, x) else Units.plain(x)
        val unit = if (v is Mp.F32 && knob != null) Units.typedUnit(knob) else ""
        // no knob: no range and no unit are known, so the number is typed as the unit keeps it and sent as it is typed
        val free = knob == null
        var text by remember(typing) { mutableStateOf(typedAs((v as? Mp.F32)?.value ?: (v as? Mp.Int)?.value?.toFloat() ?: 0f)) }
        val typed = text.replace(',', '.').toFloatOrNull()
        val range = if (free) stringResource(R.string.value_no_range) else "${typedAs(lo)} – ${typedAs(hi)}" + if (unit.isEmpty()) "" else " $unit"
        fun put(x: Float) { onValue(typing, if (v is Mp.Int) Mp.Int(Math.round(x).toLong(), v.format) else Mp.F32(x)); typing = -1 }
        // the model's own value for it, one tap away
        val default = knob?.default?.takeIf { it in lo..hi }
        AppDialog(onDismissRequest = { typing = -1 },
            title = { Text(valueName(knobs, typing, v)) },
            text = {
                Column {
                    SelectedField(text, { text = it.take(12) }, supportingText = { Text(range) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    controlled?.invoke()
                }
            },
            confirmButton = { TextButton(enabled = typed != null, onClick = { put(if (v is Mp.F32 && knob != null) Units.fromTyped(knob, typed!!) else if (free) typed!! else typed!!.coerceIn(lo, hi)) }) { Text(stringResource(R.string.ok)) } },
            dismissButton = {
                Row {
                    if (default != null) TextButton(onClick = { put(default) }) {
                        Text(stringResource(R.string.value_default, if (v is Mp.Int) Math.round(default).toString() else reading(knob, default, lo, hi).toString()))
                    }
                    TextButton(onClick = { typing = -1 }) { Text(stringResource(R.string.cancel)) }
                }
            })
    }
}

/** A knob's ring, and the least width its place takes. */
private class KnobSize(val ring: Dp, val cell: Dp)
private val KNOB_SIZES = listOf(KnobSize(88.dp, 136.dp), KnobSize(76.dp, 116.dp), KnobSize(64.dp, 100.dp), KnobSize(56.dp, 92.dp), KnobSize(48.dp, 84.dp))

/**
 * A value with no knob in any catalog (a build's own): what the unit holds, a step down and a step up from it, and a tap on
 * the number to type another. No scale is drawn, since none is known.
 */
@Composable
private fun Nudge(text: String, name: String, enabled: Boolean, onStep: (up: Boolean) -> Unit, onType: () -> Unit) {
    val less = stringResource(R.string.value_less, name); val more = stringResource(R.string.value_more, name)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        TextButton(enabled = enabled, onClick = { onStep(false) }, modifier = Modifier.defaultMinSize(minWidth = 32.dp).semantics { contentDescription = less }) { Text("−") }
        Text(text, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = enabled, onClick = onType).padding(horizontal = 4.dp, vertical = 8.dp), maxLines = 1,
            style = MaterialTheme.typography.titleSmall)
        TextButton(enabled = enabled, onClick = { onStep(true) }, modifier = Modifier.defaultMinSize(minWidth = 32.dp).semantics { contentDescription = more }) { Text("+") }
    }
}

/**
 * One thing a panel offers to do with what it shows. [keep] says how long it stays in sight as the line gets short: the
 * higher, the later it goes into the "⋯" menu.
 */
class PanelAction(val text: String, val keep: Int = 0, val onClick: () -> Unit)

/**
 * A panel's actions on one line, never rolling: the ones that fit as buttons, in their order, and a "⋯" at the end that opens
 * the others as a list, so every one is a tap or two away at any width. [more] are always in that list (a block's copy and
 * paste, its model's starting values). [before] is drawn first and always in sight (the split's and the merge's place).
 */
@Composable
private fun Actions(title: String, actions: List<PanelAction>, more: List<PanelAction>, before: (@Composable () -> Unit)?, tight: Boolean, toEnd: Boolean, modifier: Modifier, all: Boolean, onAllSeen: () -> Unit) {
    // which of the actions the line had room for, as the layout found
    var shown by remember { mutableStateOf(emptySet<Int>()) }
    var open by remember(title) { mutableStateOf(false) }
    val moreText = stringResource(R.string.block_more)
    // where room is short a button is as wide as its text asks, down to a finger's width
    val padding = if (tight) PaddingValues(horizontal = 10.dp) else ButtonDefaults.ContentPadding
    val least = if (tight) Modifier.defaultMinSize(minWidth = 40.dp) else Modifier
    Layout(modifier = modifier, content = {
        Box { before?.invoke() }
        for (a in actions) OutlinedButton(onClick = a.onClick, modifier = least, contentPadding = padding) { Text(a.text, maxLines = 1) }
        OutlinedButton(onClick = { open = true }, contentPadding = padding, modifier = least.semantics { contentDescription = moreText }) { Text("⋯") }
    }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val gap = (if (tight) 6.dp else 8.dp).roundToPx()
        val first = placeables.first()
        val dots = placeables.last()
        val buttons = placeables.subList(1, placeables.size - 1)
        val room = constraints.maxWidth - (if (first.width > 0) first.width + gap else 0)
        val all = buttons.sumOf { it.width + gap } - (if (buttons.isEmpty()) 0 else gap)
        val every = all + (if (more.isEmpty()) 0 else dots.width + (if (buttons.isEmpty()) 0 else gap)) <= room
        val seen = if (every) buttons.indices.toSet() else buildSet {
            // the ones to keep longest first, for as long as each fits beside the "⋯"
            var left = room - dots.width
            for (i in buttons.indices.sortedByDescending { actions[it].keep }) { if (buttons[i].width + gap > left) break; left -= buttons[i].width + gap; add(i) }
        }
        val menu = !every || more.isNotEmpty()
        if (seen != shown) shown = seen
        val line = listOfNotNull(first.takeIf { it.width > 0 }) + buttons.filterIndexed { i, _ -> i in seen } + listOfNotNull(dots.takeIf { menu })
        val used = line.sumOf { it.width + gap } - (if (line.isEmpty()) 0 else gap)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else used
        val height = line.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var x = if (toEnd) width - used else 0
            for (p in line) { p.placeRelative(x, (height - p.height) / 2); x += p.width + gap }
        }
    }
    if (all) ActionMenu(title, actions + more, onAllSeen)
    else if (open) ActionMenu(title, actions.filterIndexed { i, _ -> i !in shown } + more) { open = false }
}

/** A continuous value as the unit's screen says it; one of a knob the catalog does not name shows plain. */
internal fun reading(knob: Catalog.Knob?, v: Float, lo: Float, hi: Float): Reading = if (knob == null) Reading(shown(v, lo, hi)) else Units.read(knob, v)

/** A value that rests in the middle of its range and goes to either side: its knob lights from the middle. */
private fun centred(knob: Catalog.Knob) = knob.display in CENTRED || (knob.min < 0f && knob.min == -knob.max)
private val CENTRED = setOf("pan", "abpan", "blend")

/**
 * One value's place in the panel: its control, as tall as a knob whatever it is, and under it the value's name. With what moves
 * the value (a pedal, a footswitch, the snapshots) under the name; a tap on the name opens that choice.
 */
@Composable
private fun Tile(name: String, moves: String?, onName: (() -> Unit)?, height: Dp, large: Boolean, hint: Modifier = Modifier, /** a key, whose tap turns it: a faint mark under the name says it can be controlled */ offer: Boolean = false, control: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(height).then(hint), contentAlignment = Alignment.Center) { control() }
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp).clip(RoundedCornerShape(6.dp)).then(if (onName != null) Modifier.clickable(onClick = onName) else Modifier).padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
            if (moves != null) Text(moves, Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            else if (offer && onName != null) Text(stringResource(R.string.fs_none_short), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }

/**
 * A locked value that is tapped or dragged says that it is locked: it would seem broken otherwise. A finger going up or down
 * over a list that [scrolls] is moving the list, and hears nothing. It takes no touch from anybody: what has a use of its own
 * (a name, a list of files) keeps it.
 */
private fun Modifier.saysLocked(locked: Boolean, scrolls: () -> Boolean, say: () -> Unit): Modifier = if (!locked) this else pointerInput(say) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.isConsumed) return@awaitEachGesture
        while (true) {
            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (c.isConsumed) return@awaitEachGesture
            val by = c.position - down.position
            if (by.getDistance() > viewConfiguration.touchSlop) {
                if (c.type == PointerType.Mouse || kotlin.math.abs(by.x) > kotlin.math.abs(by.y) || !scrolls()) say()
                return@awaitEachGesture
            }
            if (!c.pressed) { say(); return@awaitEachGesture }
        }
    }
}

/** A choice's values by name, the one it has marked: a tap on another takes it. */
@Composable
private fun ChoiceDialog(title: String, options: List<Pair<Long, String>>, now: Long, onPick: (Long) -> Unit, more: (@Composable () -> Unit)? = null, onDismiss: () -> Unit) =
    AppDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.rolling().selectableGroup()) {
                for ((value, text) in options) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).selectable(selected = value == now, role = Role.RadioButton) { onPick(value) }
                    .background(if (value == now) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(text, fontWeight = if (value == now) FontWeight.Bold else FontWeight.Normal)
                }
                more?.invoke()
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })

/**
 * A value of two: both in sight, a tap on one chooses it. Two whole numbers sit side by side; two with [names] ("Chorus",
 * "Vibrato") one over the other, each with the tile's width for its name.
 */
@Composable
private fun TwoKeys(now: Long, first: Long, second: Long, name: String, enabled: Boolean, tint: Color, names: Map<Int, String> = emptyMap(), onPick: (Long) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    if (names[first.toInt()] != null && names[second.toInt()] != null) {
        Column(Modifier.padding(horizontal = 4.dp).widthIn(max = 132.dp).fillMaxWidth().clip(shape).border(1.dp, MaterialTheme.colorScheme.outline, shape).selectableGroup().semantics { contentDescription = name }) {
            for (x in listOf(first, second)) Box(Modifier.fillMaxWidth().height(27.dp).background(if (x == now) tint.copy(alpha = if (enabled) 0.4f else 0.2f) else Color.Transparent)
                .selectable(selected = x == now, enabled = enabled, role = Role.RadioButton) { if (x != now) onPick(x) }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                Text(names.getValue(x.toInt()), fontWeight = if (x == now) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (x == now) 1f else 0.6f))
            }
        }
        return
    }
    Row(Modifier.clip(shape).border(1.dp, MaterialTheme.colorScheme.outline, shape).selectableGroup().semantics { contentDescription = name }) {
        for (x in listOf(first, second)) Box(Modifier.size(36.dp, 40.dp).background(if (x == now) tint.copy(alpha = if (enabled) 0.4f else 0.2f) else Color.Transparent)
            .selectable(selected = x == now, enabled = enabled, role = Role.RadioButton) { if (x != now) onPick(x) }, contentAlignment = Alignment.Center) {
            Text(x.toString(), fontWeight = if (x == now) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (x == now) 1f else 0.6f))
        }
    }
}

/**
 * What a block's value is called over its knob: the unit's own name for it, but where that name alone would mislead. The unit
 * shows a tempo-synced time in the place of the plain one, under the same name, and here both are in sight; its switch between
 * the two goes by a code ("TSync1"); and an on/off past a model's own knobs is its trails (`Firmware.agrees`).
 */
@Composable
fun valueName(knobs: List<Catalog.Knob>, i: Int, v: Mp): String {
    val knob = knobs.getOrNull(i)
    return when {
        knob == null -> if (v is Mp.Bool && knobs.isNotEmpty() && i == knobs.size) stringResource(R.string.knob_trails) else stringResource(R.string.extra_value, i + 1)
        knob.unknown -> stringResource(R.string.extra_value, i + 1)
        knob.id.startsWith("SyncSelect") -> stringResource(R.string.knob_note, knob.name)
        knob.id.startsWith("TempoSync") -> stringResource(R.string.knob_tempo_sync)
        else -> knob.name
    }
}
