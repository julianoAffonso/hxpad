package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toUpperCase
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.Mp

/*
 * The Global Settings' controls, in the editor's own hand: a card a group, a connected row of keys for a choice of a few, a
 * line that opens a list for a longer one, the panel's switch for on and off, and the panel's knob for a number.
 */

/**
 * What the controls of a page are drawn with: the unit's values, the page's colour, whether a card is too narrow for a name
 * and its control side by side, and where a change goes.
 */
internal data class SettingsLook(val values: Map<Int, Mp>, val tint: Color, val narrow: Boolean, val ring: Dp,
                            /** of each setting that is an on and off, the value that is "on" */
                            val on: Map<Int, Int>, val onChange: (Int, Mp) -> Unit)

/** A group of settings under its heading, drawn as a block of the chain is: a dark rounded card edged in the page's colour. */
@Composable
internal fun SettingsCard(title: String, tint: Color, modifier: Modifier = Modifier, intro: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth().clip(shape)
        .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer)))
        .border(1.dp, tint.copy(alpha = 0.3f), shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (title.isNotEmpty()) Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp, 14.dp).clip(RoundedCornerShape(2.dp)).background(tint))
            Text(title.toUpperCase(Locale.current), Modifier.padding(start = 8.dp).semantics { heading() }, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f), maxLines = 2)
        }
        if (intro != null) Text(intro, Modifier.padding(top = 2.dp, bottom = 4.dp).alpha(0.75f), style = MaterialTheme.typography.bodySmall)
        content()
    }
}

/** A small heading in capitals, as the top bar's VOL and IN/OUT are written. */
@Composable
internal fun Caps(text: String, modifier: Modifier = Modifier, colour: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)) =
    Text(text.toUpperCase(Locale.current), modifier, fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = colour, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** The settings of a group, in their order: each on a line of its own, the numbers side by side as knobs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsList(defs: List<Settings.Def>, look: SettingsLook) {
    var i = 0
    while (i < defs.size) {
        if (isKnob(defs[i], look.values[defs[i].id])) {
            val run = defs.drop(i).takeWhile { isKnob(it, look.values[it.id]) }
            FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (d in run) SettingKnob(d, look, width = look.ring + 56.dp) }
            i += run.size
        } else SettingLine(defs[i++], look)
    }
}

/** A number with no list of texts for its values: it is turned, not picked. */
internal fun isKnob(d: Settings.Def, v: Mp?) = d.options.isEmpty() && (v is Mp.Int || v is Mp.F32)

/** A whole number or a bool as the number the catalog lists its texts by. */
internal fun number(v: Mp?) = when (v) { is Mp.Bool -> if (v.value) 1 else 0; is Mp.Int -> v.value.toInt(); else -> null }

/** The value goes back in the type the unit gave it: some two-choice settings are a bool, others an integer. */
internal fun typed(v: Mp, value: Int): Mp = if (v is Mp.Bool) Mp.Bool(value != 0) else Mp.Int(value.toLong(), (v as Mp.Int).format)

/** One line of plain help under a setting's name, where it has one; of a setting the unit keeps to itself, that it does. */
@Composable
internal fun helpOf(d: Settings.Def): String? = if (d.readonly) stringResource(R.string.on_unit_only) else SettingsPages.HELP[d.id]?.let { stringResource(it) }

/**
 * A setting that is not a number: its name and its help, and its control beside them where the card is wide and the control
 * leaves the name its room; under them, over the whole line, where it does not (a phone standing, a choice of long words).
 */
@Composable
internal fun SettingLine(d: Settings.Def, look: SettingsLook, name: String = d.name, help: String? = helpOf(d)) {
    val v = look.values[d.id]
    val now = number(v)
    val enabled = !d.readonly
    val onValue = look.on[d.id]
    // an on and off: the whole line is the switch
    if (v != null && now != null && (onValue != null || (d.options.isEmpty() && v is Mp.Bool))) {
        val checked = if (onValue != null) now == onValue else now != 0
        val off = d.options.firstOrNull { it.first != onValue }?.first ?: 0
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .toggleable(checked, enabled = enabled, role = Role.Switch) { look.onChange(d.id, typed(v, if (onValue != null) (if (it) onValue else off) else (if (it) 1 else 0))) }
            .heightIn(min = 48.dp).padding(vertical = 4.dp).alpha(if (enabled) 1f else 0.6f), verticalAlignment = Alignment.CenterVertically) {
            NameAndHelp(name, help, Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        return
    }
    Layout(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).alpha(if (enabled) 1f else 0.6f), content = {
        NameAndHelp(name, help, Modifier)
        Box(propagateMinConstraints = true) {
            when {
                v == null -> Text("…", Modifier.alpha(0.6f))
                now != null && d.options.size in 2..4 -> Segmented(name, d.options, now, enabled, look.tint) { look.onChange(d.id, typed(v, it)) }
                now != null && d.options.isNotEmpty() -> Picker(name, d.options, now, enabled) { look.onChange(d.id, typed(v, it)) }
                else -> Text(v.toString(), Modifier.alpha(0.6f))
            }
        }
    }) { (words, control), constraints ->
        val width = constraints.maxWidth
        val wanted = control.maxIntrinsicWidth(constraints.maxHeight)
        if (!look.narrow && wanted <= width * 0.6f) {
            val c = control.measure(Constraints(maxWidth = wanted))
            val w = words.measure(Constraints(maxWidth = width - c.width - 12.dp.roundToPx()))
            val height = maxOf(w.height, c.height, 48.dp.roundToPx())
            layout(width, height) { w.placeRelative(0, (height - w.height) / 2); c.placeRelative(width - c.width, (height - c.height) / 2) }
        } else {
            val w = words.measure(Constraints(maxWidth = width))
            val c = control.measure(Constraints.fixedWidth(width))
            val gap = 6.dp.roundToPx()
            layout(width, w.height + gap + c.height) { w.placeRelative(0, 0); c.placeRelative(0, w.height + gap) }
        }
    }
}

@Composable
private fun NameAndHelp(name: String, help: String?, modifier: Modifier) = Column(modifier) {
    Text(name, style = MaterialTheme.typography.bodyLarge)
    if (help != null) Text(help, Modifier.alpha(0.65f), style = MaterialTheme.typography.bodySmall)
}

/**
 * A choice of two to four: one row of keys joined in a frame, the chosen one filled with the page's colour. Each key is as tall
 * as a finger needs. Given a width to fill, the keys share it evenly; left to itself, each is as wide as its text.
 */
@Composable
internal fun Segmented(name: String, options: List<Pair<Int, String>>, now: Int, enabled: Boolean, tint: Color, onPick: (Int) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val edge = MaterialTheme.colorScheme.outline
    Layout(modifier = Modifier.clip(shape).border(1.dp, edge, shape).selectableGroup().semantics { contentDescription = name }, content = {
        options.forEachIndexed { i, (value, text) ->
            val chosen = value == now
            Box(Modifier.background(if (chosen) tint.copy(alpha = if (enabled) 0.42f else 0.22f) else Color.Transparent)
                // the line between two keys
                .drawBehind { if (i > 0) drawLine(edge, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx()) }
                .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton) { if (!chosen) onPick(value) }.padding(horizontal = 9.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center) {
                Text(text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (chosen) 1f else 0.7f))
            }
        }
    }) { keys, constraints ->
        val own = keys.map { maxOf(it.maxIntrinsicWidth(constraints.maxHeight), 56.dp.roundToPx()) }
        val whole = constraints.maxWidth
        val even = whole / keys.size
        val widths = when {
            !constraints.hasFixedWidth -> own
            // the line shared evenly while every text fits its share; else each its own width and its part of what is left
            // over, so no word is cut in two; and where even that is too much, each in proportion to its text
            own.all { it <= even } -> keys.indices.map { even + (if (it < whole % keys.size) 1 else 0) }
            own.sum() <= whole -> keys.indices.map { own[it] + (whole - own.sum()) / keys.size + (if (it < (whole - own.sum()) % keys.size) 1 else 0) }
            else -> keys.indices.map { own[it] * whole / own.sum() }.let { w -> w.mapIndexed { i, x -> if (i == 0) x + whole - w.sum() else x } }
        }
        val height = maxOf(44.dp.roundToPx(), keys.indices.maxOf { keys[it].minIntrinsicHeight(widths[it]) })
        val placed = keys.mapIndexed { i, key -> key.measure(Constraints.fixed(widths[i], height)) }
        layout(widths.sum(), height) { var x = 0; for (p in placed) { p.placeRelative(x, 0); x += p.width } }
    }
}

/** A choice of many: the chosen one on a key that opens the list of them all. [small]: a footswitch's function, under its drawing. */
@Composable
internal fun Picker(name: String, options: List<Pair<Int, String>>, now: Int, enabled: Boolean, modifier: Modifier = Modifier, small: Boolean = false, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val text = options.firstOrNull { it.first == now }?.second ?: now.toString()
    Row(modifier.widthIn(min = 120.dp).heightIn(min = 44.dp).clip(shape).border(1.dp, MaterialTheme.colorScheme.outline, shape)
        .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
        .semantics(mergeDescendants = true) { contentDescription = name; stateDescription = text }
        .padding(horizontal = if (small) 8.dp else 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).clearAndSetSemantics {}, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
            style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, textAlign = if (small) TextAlign.Center else TextAlign.Start)
        if (!small) Text("  ▾", Modifier.alpha(0.7f).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
    }
    if (open) PickList(name, options, now, { open = false }, onPick)
}

/** The list a [Picker] opens: every value on a line of its own, as the model browser's lines are, the chosen one marked. */
@Composable
internal fun PickList(name: String, options: List<Pair<Int, String>>, now: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val short = windowClass().compactHeight
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(name, maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis, style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.rolling().selectableGroup()) {
                for (row in options.chunked(if (short) 2 else 1)) Row {
                    for ((value, text) in row) Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (value == now) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .selectable(selected = value == now, role = Role.RadioButton) { onDismiss(); if (value != now) onPick(value) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart) { Text(text, fontWeight = if (value == now) FontWeight.Bold else FontWeight.Normal) }
                    if (short && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/**
 * A setting that is a number, as a value of a block is: the panel's knob in the page's colour, its unit in the opening of the
 * ring, its name under it. Two taps or a long press ask for the value to be typed; the value the unit starts it at is a mark on
 * the scale and a tap away in that window.
 *
 * What it writes is what the slider it took the place of wrote: a continuous value wherever the finger takes it within the
 * catalog's range, a whole number on a whole number.
 */
@Composable
internal fun SettingKnob(d: Settings.Def, look: SettingsLook, name: String = d.name, width: Dp = look.ring + 28.dp) {
    val v = look.values[d.id]
    val unit = SettingsPages.UNIT[d.id]?.takeIf { it != name }      // the tempo's name is its unit
    val whole = v is Mp.Int
    val lo = d.min ?: 0f
    val hi = (d.max ?: if (whole) 127f else 1f).let { if (it > lo) it else lo + 1f }
    // a continuous value with no range in the catalog is shown and not turned, as its slider was
    val enabled = !d.readonly && (whole || (d.min != null && d.max != null))
    val value = when (v) { is Mp.Int -> v.value.toFloat(); is Mp.F32 -> v.value; else -> lo }
    fun text(x: Float) = if (whole) Math.round(x).toString() else shown(x, lo, hi)
    fun put(x: Float) = look.onChange(d.id, if (v is Mp.Int) Mp.Int(Math.round(x).toLong(), v.format) else Mp.F32(x))
    var typing by remember(d.id) { mutableStateOf(false) }
    Column(Modifier.width(width).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.BottomCenter) {
            Knob(value, lo..hi, ::put, name, text(value), enabled = enabled, steps = if (whole) (hi - lo).toInt().coerceIn(1, 201) else 0,
                default = d.default, fromCentre = lo < 0f && lo == -hi, tint = look.tint, size = look.ring, onType = { typing = true }, state = text(value) + (unit?.let { " $it" } ?: ""))
            if (unit != null) Text(unit, Modifier.clearAndSetSemantics {}.alpha(0.6f), fontSize = with(LocalDensity.current) { (look.ring * 0.14f).toSp() }, lineHeight = with(LocalDensity.current) { (look.ring * 0.16f).toSp() },
                fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text(name, Modifier.padding(top = 2.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
    if (typing && v != null) {
        var field by remember { mutableStateOf(text(value)) }
        val typed = field.replace(',', '.').toFloatOrNull()
        val default = d.default?.takeIf { it in lo..hi }
        val signText = stringResource(R.string.settings_sign)
        AlertDialog(onDismissRequest = { typing = false },
            title = { Text(name + (unit?.let { " ($it)" } ?: "")) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectedField(field, { field = it.take(12) }, Modifier.weight(1f), supportingText = { Text(stringResource(R.string.settings_range, text(lo), text(hi))) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    // a number pad may have no minus: the sign has a key of its own
                    if (lo < 0f) OutlinedButton(onClick = { field = if (field.startsWith("-")) field.drop(1) else "-$field" }, Modifier.padding(start = 8.dp).semantics { contentDescription = signText }) { Text("±") }
                }
            },
            confirmButton = { TextButton(enabled = typed != null, onClick = { put(typed!!.coerceIn(lo, hi)); typing = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = {
                Row {
                    if (default != null) TextButton(onClick = { put(default); typing = false }) { Text(stringResource(R.string.value_default, text(default))) }
                    TextButton(onClick = { typing = false }) { Text(stringResource(R.string.cancel)) }
                }
            })
    }
}
