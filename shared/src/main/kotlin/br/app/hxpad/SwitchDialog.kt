package br.app.hxpad

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Mp
import br.app.hxpad.platform.LocalResources
import br.app.hxpad.platform.stringResource

/**
 * The footswitch that turns the block at [cell] on and off in this preset, in the window a value's controller has: the
 * footswitches side by side, then the chosen one's name and colour, and OK. What else it already does here is said under it.
 * From here too, one of the block's values is given to a footswitch, and, on a customised firmware, the footswitch the block
 * answers to when one is held (that part is folded: it is the rarer one).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SwitchDialog(st: UiState, defs: List<Settings.Def>, labels: Labels, cell: Int, name: String, blocks: Refs, onSwitch: (Int, Boolean, Pair<String, Int>) -> Unit, onHeldAs: (Int) -> Unit,
                          onSetting: (Int, Mp) -> Unit, onPanel: (Int) -> Unit, onValues: () -> Unit, onDismiss: () -> Unit) {
    val now = st.switches.firstOrNull { it.kind == 1 && it.cell == cell }
    val res = LocalResources.current
    val holds = remember(defs, st.settings, st.controllers, st.switches, st.commands, st.writesOwnSettings) { Holds(defs, st) }
    var asked by remember { mutableStateOf<Asked?>(null) }
    var momentary by remember(cell) { mutableStateOf(now?.momentary ?: false) }
    var chosen by remember(cell) { mutableStateOf(now?.switch ?: -1) }
    val look = st.switches.firstOrNull { it.switch == chosen }
    var label by remember(cell, chosen) { mutableStateOf(look?.custom.orEmpty()) }
    var colour by remember(cell, chosen) { mutableStateOf(look?.colour ?: 0) }
    var held by remember(cell) { mutableStateOf(false) }
    AppDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fs_block_title, name)) },
        text = {
            Column(Modifier.rolling()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in -1..4) FilterChip(selected = chosen == i, onClick = { chosen = i }, label = { Text(if (i < 0) stringResource(R.string.control_none) else "FS${i + 1}") })
                }
                if (chosen >= 0) {
                    Taken(chosen + 1, st, defs, labels, holds, onSetting)
                    val others = st.switches.filter { it.switch == chosen && !(it.kind == 1 && it.cell == cell) }.joinToString(", ") { it.custom.ifEmpty { it.label } }
                    val under = listOfNotNull(if (chosen >= 3) stringResource(R.string.fs_external_how) else null, others.ifEmpty { null }?.let { stringResource(R.string.fs_also, it) })
                    if (under.isNotEmpty()) Text(under.joinToString("\n"), Modifier.padding(top = 8.dp).alpha(0.8f), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { momentary = !momentary }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = momentary, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                        Text(stringResource(R.string.fs_momentary))
                    }
                    SwitchLook(label, { label = it }, colour, { colour = it }, now?.takeIf { it.switch == chosen }?.label ?: name, labels, stringResource(R.string.fs_label_of, chosen + 1), colour(blocks.firstOrNull { it.cell == cell }?.category.orEmpty()))
                }
                // the other thing a footswitch does here: it moves one of the block's values, as it does the split's and the mixer's
                OutlinedButton(onClick = { onDismiss(); onValues() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.control_value_go)) }
                // held: asked by the footswitch the player holds. Which of FS6..FS10 that one acts as, and the MIDI CC (20..24) a
                // customised firmware presses it through, is worked out (Holds.kt): the player never has to know
                if (holds.writable) OutlinedButton(onClick = { held = !held }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text(stringResource(R.string.fs_held_go) + if (held) "  ▴" else "  ▾") }
                if (holds.writable && held) {
                    Text(stringResource(R.string.fs_held_which), Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge)
                    val mine = (1..5).filter { n -> (holds.now(n) as? Holds.Through)?.let { it.stomp && it.via >= 6 && cell in it.cells } == true }
                    for (n in 0..5) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        if (n == 0) { onHeldAs(0); onDismiss() }
                        else holds.perPreset(n, 6..10)?.let { plan -> if (plan.changes.isEmpty()) { onHeldAs(Holds.cc(plan.via!!)); onDismiss() } else asked = Asked(plan, { holds.perPreset(n, 6..10, it) }) { p -> onHeldAs(Holds.cc(p.via!!)); onDismiss() } }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = if (n == 0) mine.isEmpty() else n in mine, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (n == 0) stringResource(R.string.fs_none) else stringResource(R.string.fs_held_row, n), fontWeight = FontWeight.Bold)
                            if (n > 0) Text(holdSentence(res, labels, holds, n, blocks), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        // the footswitch whole: what a press and what a hold of it do, to see and to change
                        if (n > 0) Box(Modifier.size(44.dp).clip(CircleShape).clickable { onDismiss(); onPanel(n) }.semantics { contentDescription = "FS$n" }, contentAlignment = Alignment.Center) {
                            Text("›", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                } else if (!holds.known && !st.settingsLoading && st.runs.has(br.app.hxpad.core.Firmware.LONG_PRESS)) Text(stringResource(R.string.hold_needs_firmware), Modifier.padding(top = 10.dp).alpha(0.7f), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = {
            // nothing changed: the preset is not written again
            val same = chosen == (now?.switch ?: -1) && (chosen < 0 || (momentary == now?.momentary && label.trim() == look?.custom && colour == look.colour))
            if (!same) onSwitch(chosen, momentary && chosen >= 0, label.trim() to colour)
            onDismiss()
        }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
    asked?.let { a -> HoldConfirm(a, labels, blocks, { asked = it }) { asked = null; for (c in a.plan.changes) holds.value(c)?.let { onSetting(c.id, it) }; a.then(a.plan) } }
}
