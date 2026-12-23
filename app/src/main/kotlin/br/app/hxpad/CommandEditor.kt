package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Preset

/** Where a command goes, as it is written beside it: the jack's own name, or the unit. */
@Composable
internal fun targetText(target: Commands.Target) = when (target) {
    Commands.Target.MIDI -> "→ MIDI OUT/THRU"
    Commands.Target.USB -> "→ USB"
    Commands.Target.UNIT -> stringResource(R.string.cmd_to_unit)
    Commands.Target.NONE -> ""
}

/**
 * A slot's command, to be made: its kind as a row of tiles (the kinds this slot may hold, as the unit offers them), that kind's
 * values as knobs with a key either side for one more and one less, and in plain words what the unit will send and when.
 * Nothing goes to the unit until Apply: then the slot's kind and values go at once, as one command ([onSet]).
 *
 * [heldBy]: the footswitch whose hold fires this slot, when it is reached that way; [usbMidi]: whether the unit sends its MIDI
 * over USB as well (null when not known).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommandEditor(stored: Preset.Command, labels: Labels, usbMidi: Boolean?, modifier: Modifier = Modifier, heldBy: Int = 0, onSet: (type: Int, values: List<Int>) -> Unit) {
    val slot = stored.slot
    var type by remember(slot, stored) { mutableStateOf(stored.type) }
    val values = remember(slot, stored) { mutableStateListOf<Int>().apply { addAll(Commands.values(stored) + List(6) { 0 }) } }
    val fields = Commands.fields(type)
    val now = fields.indices.map { values[it].coerceIn(fields[it].min, fields[it].top) }
    val changed = type != stored.type || now != Commands.values(stored)
    val tint = Commands.colour(type)
    val res = LocalResources.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Caps(stringResource(R.string.cmd_kind))
        val kinds = stringResource(R.string.cmd_kind)
        BoxWithConstraints { val each = share(maxWidth, 72.dp, 8.dp); FlowRow(Modifier.selectableGroup().semantics { contentDescription = kinds }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // another kind starts at the unit's own values for it
            for (t in Commands.offered(slot)) KindTile(t, labels(Commands.name(t)), t == type, each) { if (t != type) { type = t; Commands.fields(t).forEachIndexed { i, f -> values[i] = f.start } } }
        } }
        // what the unit will send, in a sentence, read out again when it changes; and the key that puts it in the unit
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(tint))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Caps(stringResource(if (changed) R.string.cmd_preview else R.string.cmd_stored) + (targetText(Commands.target(type)).let { if (it.isEmpty()) "" else "   $it" }), colour = tint)
                Text(Commands.sentence(res, labels, slot, type, now, usbMidi, heldBy), Modifier.padding(top = 3.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                if (changed) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { onSet(type, now) }) { Text(stringResource(R.string.cmd_apply)) }
                    Text(stringResource(R.string.cmd_not_sent), Modifier.padding(start = 12.dp).alpha(0.7f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (fields.isNotEmpty()) {
            Caps(stringResource(R.string.cmd_values))
            BoxWithConstraints { val each = share(maxWidth, 148.dp, 6.dp); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((i, f) in fields.withIndex()) NumberField(f, labels(f.name), now[i], tint, each, { labels(it) }) { values[i] = it }
            } }
        }
    }
}

/** The width of one of as many cells, [least] wide or more, as a row of [width] takes with [gap] between them: the row ends where the page does. */
private fun share(width: Dp, least: Dp, gap: Dp): Dp {
    val n = ((width + gap) / (least + gap)).toInt().coerceAtLeast(1)
    return ((width - gap * (n - 1)) / n - 0.1.dp).coerceAtLeast(least)      // a hair under, so rounding to pixels never sends the last to the next row
}

/** A kind of command as a tile, drawn as a block's cell is: its colour as a lit strip, its drawing and its name; the chosen one glows. */
@Composable
private fun KindTile(type: Int, name: String, chosen: Boolean, width: Dp, onClick: () -> Unit) {
    val tint = Commands.colour(type)
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.width(width).heightIn(min = 60.dp)
        .shadow(if (chosen) 10.dp else 0.dp, shape, ambientColor = tint, spotColor = tint).clip(shape)
        .background(Brush.verticalGradient(if (chosen) listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh) else listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer)))
        .border(if (chosen) 2.dp else 1.dp, if (chosen) tint else tint.copy(alpha = 0.3f), shape)
        .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(5.dp).background(if (chosen) tint else tint.copy(alpha = 0.3f)))
        Glyph(Commands.glyph(type), tint.copy(alpha = if (chosen) 1f else 0.75f), Modifier.padding(top = 6.dp).size(26.dp))
        Text(name, Modifier.padding(horizontal = 2.dp, vertical = 4.dp).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,

            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (chosen) 1f else 0.75f))
    }
}

/**
 * One value of a command: a knob over its range, a key either side for exactly one less and one more; a value of two is two
 * keys. A value says its name where it has one (a choice, a note, a preset), in the reader's language where it is a word ([say]).
 */
@Composable
private fun NumberField(f: CommandField, name: String, value: Int, tint: Color, width: Dp, say: (String) -> String, onChange: (Int) -> Unit) {
    if (f.min == 0 && f.max == 1) {
        Column(Modifier.width(if (f.names.isEmpty()) width else maxOf(width, 220.dp)).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(60.dp), contentAlignment = Alignment.Center) { Segmented(name, listOf(0 to f.text(0, say), 1 to f.text(1, say)), value, true, tint, onChange) }
            Text(name, Modifier.padding(top = 2.dp).clearAndSetSemantics {}, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        }
        return
    }
    Column(Modifier.width(width).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepKey("−", stringResource(R.string.cmd_less, name), value > f.min) { onChange(value - 1) }
            Knob(value.toFloat(), f.min.toFloat()..f.top.toFloat(), { onChange(Math.round(it)) }, name, f.text(value, say), steps = f.top - f.min, default = f.start.toFloat(), tint = tint, size = 60.dp)
            StepKey("+", stringResource(R.string.cmd_more, name), value < f.top) { onChange(value + 1) }
        }
        Text(name, Modifier.padding(top = 2.dp).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun StepKey(text: String, said: String, enabled: Boolean, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = said }.alpha(if (enabled) 1f else 0.35f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape), contentAlignment = Alignment.Center) {
            Text(text, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
        }
    }

/** A choice among a few, written out: a key with rounded ends, the chosen one filled with the colour. */
@Composable
internal fun Pill(text: String, chosen: Boolean, tint: Color, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(modifier.heightIn(min = 44.dp).widthIn(min = 56.dp).clip(shape).background(if (chosen) tint.copy(alpha = 0.4f) else Color.Transparent)
        .border(1.dp, if (chosen) tint else MaterialTheme.colorScheme.outline, shape)
        .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp).alpha(if (enabled) 1f else 0.5f), contentAlignment = Alignment.Center) {
        Text(text, maxLines = 2, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
    }
}
