package br.app.hxpad

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The footswitch that turns the block at [cell] on and off in this preset. Each footswitch on a line of its own, with what
 * else it already does here and what holding it does on this unit under its name, so the choice is made knowing both; the
 * pencil at its end opens its name and colour. Under them, on a customised firmware, the footswitch the block answers to
 * when one is held.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SwitchDialog(st: UiState, defs: List<Settings.Def>, labels: Labels, cell: Int, onSwitch: (Int, Boolean) -> Unit, onHeldAs: (Int) -> Unit,
                          onLook: (Int) -> Unit, onHolds: () -> Unit, onDismiss: () -> Unit) {
    val now = st.switches.firstOrNull { it.kind == 1 && it.cell == cell }
    var momentary by remember(cell) { mutableStateOf(now?.momentary ?: false) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fs_title)) },
        text = {
            Column(Modifier.rolling()) {
                for (i in -1..4) {
                    val others = st.switches.filter { it.switch == i && !(it.kind == 1 && it.cell == cell) }.joinToString(", ") { it.custom.ifEmpty { it.label } }
                    // what the firmware does when this footswitch is held: one choice for the whole unit, shown here to be seen together
                    val held = if (i < 0) null else defs.firstOrNull { it.id == 210 + i }?.let { d ->
                        d.options.firstOrNull { it.first == st.settings[d.id]?.long?.toInt() }?.second?.let { stringResource(R.string.fs_held, labels(it)) }
                    }
                    val under = listOfNotNull(others.ifEmpty { null }, held).joinToString("  ·  ")
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onSwitch(i, momentary && i >= 0); onDismiss() }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = (now?.switch ?: -1) == i, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (i < 0) stringResource(R.string.fs_none) else "FS${i + 1}", fontWeight = FontWeight.Bold)
                                if (i >= 3) Text("  " + stringResource(R.string.fs_external), Modifier.alpha(0.6f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                            if (under.isNotEmpty()) Text(under, Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (i >= 0 && st.switches.any { it.switch == i }) {
                            val lookText = stringResource(R.string.fs_look_title, i + 1)
                            Box(Modifier.size(44.dp).clip(CircleShape).clickable { onLook(i); onDismiss() }.semantics { contentDescription = lookText }, contentAlignment = Alignment.Center) {
                                Text("✎", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { momentary = !momentary }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = momentary, onCheckedChange = null, modifier = Modifier.padding(horizontal = 10.dp))
                    Text(stringResource(R.string.fs_momentary))
                }
                // held, a footswitch acts as one of FS6..FS10, which this firmware presses through MIDI CC 20..24
                if (st.writesOwnSettings) {
                    Text(stringResource(R.string.fs_hold_block), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val heldAs = st.controllers.firstOrNull { it.bypass && it.source == 8 && it.cell == cell }?.number ?: 0
                        for (n in listOf(0, 6, 7, 8, 9, 10)) {
                            // which footswitch, held, acts as this one on this unit
                            val by = (1..5).filter { k -> defs.firstOrNull { it.id == 209 + k }?.options?.firstOrNull { o -> o.first == st.settings[209 + k]?.long?.toInt() }?.second == "FS$n" }
                            FilterChip(selected = if (n == 0) heldAs !in 20..24 else heldAs == 14 + n, onClick = { onHeldAs(if (n == 0) 0 else 14 + n); onDismiss() },
                                label = { Text(if (n == 0) stringResource(R.string.control_none) else "FS$n" + (if (by.isNotEmpty()) "  (" + by.joinToString(", ") { "FS$it" } + ")" else "")) })
                        }
                    }
                    TextButton(onClick = { onDismiss(); onHolds() }) { Text(stringResource(R.string.fs_holds)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
