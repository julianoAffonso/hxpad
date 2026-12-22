package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Preset

/** One value of a command: what the unit calls it, the range it takes and what it starts at; `max` < 0 where the firmware's table gives none. */
private data class Field(val name: String, val min: Int = 0, val max: Int = -1, val start: Int = 0, val zero: String = "")

private val CHANNEL = Field("MIDI Channel", 0, 16, 0, "Base")
private fun bank(name: String) = Field(name, 0, 128, 0, "Off")
private val WAIT = Field("Wait Time")

/**
 * The unit's command types, by their number: the name its screen gives and its values in order, with the ranges and the
 * starting values of the stock firmware's own tables (labels at 0x28e3c76c, kinds at 0x28e3d10c, ranges at 0x28e3c6f0).
 */
private val TYPES: Map<Int, Pair<String, List<Field>>> = mapOf(
    0 to ("None" to emptyList()),
    1 to ("MIDI CC" to listOf(CHANNEL, Field("CC #", 0, 127), Field("Value", 0, 127))),
    2 to ("CC Toggle" to listOf(CHANNEL, Field("CC #", 0, 127), Field("Dim Value", 0, 127), Field("Lit Value", 0, 127, 127), Field("Type", 0, 1))),
    3 to ("MIDI CC" to listOf(CHANNEL, Field("CC #", 0, 127), Field("Min Value", 0, 127), Field("Max Value", 0, 127))),
    4 to ("Bank/Prog" to listOf(CHANNEL, bank("Bank CC00"), bank("Bank CC32"), bank("Program"))),
    5 to ("Note On" to listOf(CHANNEL, Field("Note", 0, 127, 48), Field("Velocity", 0, 127, 100), Field("Note Off", 0, 1, 1))),
    6 to ("MMC" to listOf(Field("Message", 0, 7))),
    12 to ("Hotkey" to listOf(Field("Modifier 1", 0, 4), Field("Modifier 2", 0, 4), Field("Modifier 3", 0, 4), Field("Key-stroke", 0, 99), Field("Type", 0, 1, 1))),
    13 to ("Hotkey" to listOf(Field("Modifier 1", 0, 4), Field("Modifier 2", 0, 4), Field("Modifier 3", 0, 4), Field("Key-stroke", 0, 99), WAIT)),
    14 to ("Preset" to listOf(Field("Preset"))),
    15 to ("Snapshot" to listOf(Field("Behavior"), Field("Press"), Field("Release"))),
    16 to ("Looper" to listOf(Field("Behavior"), Field("Press"), Field("Release"))),
    17 to ("Looper" to listOf(Field("Function"), WAIT)),
    18 to ("MIDI CC" to listOf(CHANNEL, Field("CC #", 0, 127), Field("Value", 0, 127), WAIT)),
    19 to ("Bank/Prog" to listOf(CHANNEL, bank("Bank CC00"), bank("Bank CC32"), bank("Program"), WAIT)),
    20 to ("MMC" to listOf(Field("Message", 0, 7), WAIT)),
)

/** The width a field has in a dialog on a phone: the platform's dialog there is 320 dp wide, with 24 dp either side of what it holds. */
private val FIELD_WIDTH = 272.dp

/** What each kind of slot may hold, in the order of the unit's Command knob. */
private fun offered(slot: Int) = when (slot) { in 0..5 -> listOf(0, 18, 19, 20, 13, 17); in 6..10 -> listOf(0, 1, 2, 4, 5, 6, 12, 14, 15, 16); else -> listOf(0, 3) }
private fun slotName(slot: Int) = when (slot) { in 0..5 -> "Instant ${slot + 1}"; in 6..10 -> "FS${slot - 5}"; else -> "EXP ${slot - 10}" }

/**
 * The preset's Command Center, laid out by what fires each command: the preset loading, a footswitch pressed or held, a
 * pedal moved. Holding a footswitch is the firmware's own setting: it acts as another footswitch, whose command (FS4, FS5)
 * or function (FS6..FS10) is shown on the "held" line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommandCenter(st: UiState, labels: Labels, onSet: (Int, Int, List<Int>) -> Unit, onClose: () -> Unit,
                  /** what holding FS1..FS5 does (footswitch number from 1 to the setting's text); empty when the firmware has no such setting */
                  holds: Map<Int, String> = emptyMap(),
                  /** what FS6..FS10 do (number to text) */
                  virtuals: Map<Int, String> = emptyMap(), onHolds: () -> Unit = {}) {
    var editing by remember { mutableStateOf(-1) }
    @Composable
    fun Title(text: String) = Text(text, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    // only a tablet lying down has room for four columns. In less: what fires the command and the command on a line, its values under it
    val narrow = !windowClass().expandedWidth
    @Composable
    fun Line(head: String, what: String, c: Preset.Command?, onClick: () -> Unit, plain: String = "") {
        val (name, names) = c?.let { TYPES[it.type] ?: ("#${it.type}" to emptyList()) } ?: ("" to emptyList())
        val values = if (c == null) "" else names.mapIndexed { i, f -> val v = c.values.getOrElse(i) { 0 }; f.name + " " + if (v == 0 && f.zero.isNotEmpty()) f.zero else v.toString() }.joinToString("  ·  ")
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = if (narrow) 6.dp else 11.dp), verticalAlignment = Alignment.CenterVertically) {
            if (narrow) {
                Text(head, Modifier.width(48.dp), fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f)) {
                    Row {
                        if (what.isNotEmpty()) Text("$what  ·  ", Modifier.alpha(0.7f), maxLines = 1, softWrap = false)
                        if (c == null) Text(plain, Modifier.alpha(0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else Text(labels(name), Modifier.alpha(if (c.type == 0) 0.45f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (values.isNotEmpty()) Text(values, Modifier.alpha(0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(head, Modifier.width(96.dp), fontWeight = FontWeight.Bold)
                Text(what, Modifier.width(96.dp).alpha(0.7f))
                if (c == null) Text(plain, Modifier.alpha(0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                else {
                    Text(labels(name), Modifier.width(120.dp).alpha(if (c.type == 0) 0.45f else 1f))
                    Text(values, Modifier.alpha(0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Command Center", onClose)
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            item { Title(stringResource(R.string.commands_on_load)) }
            items(st.commands.filter { it.slot in 0..5 }) { c -> Line("${c.slot + 1}", "", c, { editing = c.slot }) }
            item { Title(stringResource(R.string.commands_switches)) }
            items((1..5).toList()) { n ->
                val c = st.commands.getOrNull(n + 5)
                Column {
                    Line("FS$n", stringResource(R.string.commands_press), c, { editing = n + 5 })
                    // held, it acts as another footswitch: one with a command of its own here, or one with a function of the unit
                    val held = holds[n]
                    val other = held?.removePrefix("FS")?.toIntOrNull()?.takeIf { held.startsWith("FS") }
                    when {
                        held == null -> {}
                        other != null && other in 1..5 -> Line("", stringResource(R.string.commands_hold), st.commands.getOrNull(other + 5), { editing = other + 5 })
                        other != null -> Line("", stringResource(R.string.commands_hold), null, onHolds, "$held  ·  " + labels(virtuals[other] ?: "…"))
                        else -> Line("", stringResource(R.string.commands_hold), null, onHolds, labels(held))
                    }
                    HorizontalDivider(Modifier.alpha(0.4f))
                }
            }
            item { Title(stringResource(R.string.commands_pedals)) }
            items(st.commands.filter { it.slot in 11..12 }) { c -> Line("EXP ${c.slot - 10}", "", c, { editing = c.slot }) }
        }
    }
    st.commands.getOrNull(editing)?.let { c ->
        var type by remember(editing) { mutableStateOf(c.type) }
        val values = remember(editing) { mutableStateListOf<String>().apply { addAll(c.values.map { it.toString() } + List(6 - c.values.size) { "0" }) } }
        val names = TYPES[type]?.second ?: emptyList()
        AlertDialog(onDismissRequest = { editing = -1 },
            title = { Text(slotName(c.slot)) },
            text = {
                Column(Modifier.rolling()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // another type starts at the unit's own values for it
                        for (t in offered(c.slot)) FilterChip(selected = type == t, onClick = { type = t; TYPES[t]?.second?.forEachIndexed { i, f -> values[i] = f.start.toString() } },
                            label = { Text(labels(TYPES[t]?.first ?: "#$t")) })
                    }
                    // no wider than a phone's dialog leaves a field: a window measured at two widths (as the picture test's is) then finds
                    // each field the same both times, and settles
                    for ((i, n) in names.withIndex()) OutlinedTextField(values[i], { values[i] = it.filter(Char::isDigit).take(3) }, Modifier.padding(top = 6.dp).widthIn(max = FIELD_WIDTH),
                        label = { Text(n.name) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = if (n.max >= 0) ({ Text("${n.min} – ${n.max}" + if (n.zero.isNotEmpty()) "  ·  0 = ${n.zero}" else "") }) else null)
                }
            },
            confirmButton = { TextButton(onClick = { onSet(c.slot, type, names.indices.map { i -> (values[i].toIntOrNull() ?: 0).coerceIn(names[i].min, if (names[i].max >= 0) names[i].max else 255) }); editing = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { editing = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}
