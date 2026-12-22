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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import br.app.hxpad.core.Mp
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
internal fun SwitchDialog(st: UiState, defs: List<Settings.Def>, labels: Labels, cell: Int, blocks: List<BlockRef>, onSwitch: (Int, Boolean) -> Unit, onHeldAs: (Int) -> Unit,
                          onSetting: (Int, Mp) -> Unit, onLook: (Int) -> Unit, onPanel: (Int) -> Unit, onDismiss: () -> Unit) {
    val now = st.switches.firstOrNull { it.kind == 1 && it.cell == cell }
    val res = LocalResources.current
    val holds = remember(defs, st.settings, st.controllers, st.switches, st.commands, st.writesOwnSettings) { Holds(defs, st) }
    var asked by remember { mutableStateOf<Asked?>(null) }
    var momentary by remember(cell) { mutableStateOf(now?.momentary ?: false) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fs_title)) },
        text = {
            Column(Modifier.rolling()) {
                for (i in -1..4) {
                    val others = st.switches.filter { it.switch == i && !(it.kind == 1 && it.cell == cell) }.joinToString(", ") { it.custom.ifEmpty { it.label } }
                    // what the firmware does when this footswitch is held: one choice for the whole unit, shown here to be seen together
                    val held = if (i < 0) null else holdShort(res, labels, holds, i + 1, blocks)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.fs_held, it) }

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
                // held: asked by the footswitch the player holds. Which of FS6..FS10 that one acts as, and the MIDI CC (20..24) a
                // customised firmware presses it through, is worked out (Holds.kt): the player never has to know
                if (holds.writable) {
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
    asked?.let { a -> HoldConfirm(a, labels, blocks, { asked = it }) { asked = null; for (c in a.plan.changes) holds.value(c)?.let { onSetting(c.id, it) }; a.then(a.plan) } }
}
