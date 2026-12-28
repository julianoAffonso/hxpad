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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.LocalResources
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.stringResource

/** The colour the footswitches' own things are drawn in: the Footswitches page's. */
internal val FS_TINT = Color(0xFFE53935)

/** The preset that is on, as the bar above has it: what is this preset's own says whose it is, the window of the global settings too. */
internal fun presetSaid(st: UiState): String = "%03d".format(st.preset) + st.names.getOrNull(st.preset)?.trim().orEmpty().let { if (it.isEmpty()) "" else " · $it" }

/** What is at those cells, by name: a block, or the split, the mixer, the input or the output whose value something moves. */
internal fun cellNames(res: Resources, cells: List<Int>, blocks: Refs) = cells.map { c -> blocks.firstOrNull { it.cell == c }?.name ?: blocks.moved.firstOrNull { it.cell == c }?.placeSaid(res)?.ifEmpty { null } ?: "#$c" }.joinToString(", ")

/** The names of values a footswitch or a pedal moves, or null for none. */
internal fun moves(values: List<Moved>) = values.joinToString(", ") { it.name }.ifEmpty { null }

/** What pressing footswitch [n] does in this preset, in a few letters: its command, the blocks it turns on and off, or its function on the unit. */
internal fun pressShort(res: Resources, labels: Labels, holds: Holds, n: Int, blocks: Refs): String {
    holds.taken(n)?.let { return labels(it) }      // the preset's own does not act while a function of the unit has the footswitch
    return given(res, labels, holds, n, blocks).ifEmpty { holds.function(n)?.takeIf { it != Holds.stomp(n) }?.let { labels(it) }.orEmpty() }
}

/** What the preset that is on gives footswitch [n], whatever the unit's own function does with it. */
private fun given(res: Resources, labels: Labels, holds: Holds, n: Int, blocks: Refs): String {
    val parts = listOfNotNull(holds.command(n)?.let { Commands.short(res, labels, it) }, cellNames(res, holds.cells(n), blocks).ifEmpty { null }, moves(blocks.by(n)))
    // under the name the preset gives it, as the unit's own screen has it
    return parts.joinToString(" + ").let { what -> holds.own(n).let { if (it.isEmpty() || what.isEmpty() || it.equals(what, true)) what else "$it: $what" } }
}

/** What holding footswitch [n] does, in a few letters; null where the unit has no hold functions, or they are not read yet. */
internal fun holdShort(res: Resources, labels: Labels, holds: Holds, n: Int, blocks: Refs): String? = when (val now = holds.now(n)) {
    Holds.Unknown -> null
    Holds.Idle -> ""
    is Holds.Function -> labels(now.text)
    is Holds.Through -> when {
        !now.stomp -> labels(now.function ?: "…")
        else -> listOfNotNull(now.command?.let { Commands.short(res, labels, it) }, cellNames(res, now.cells, blocks).ifEmpty { null }, moves(blocks.by(now.via))).joinToString(" + ")
    }
}

/** What a press, or a hold ([held]), of footswitch [n] is for every preset, whatever the one that is on gives it: null while it is not known. */
internal fun everywhere(res: Resources, labels: Labels, holds: Holds, st: UiState, defs: List<Settings.Def>, n: Int, held: Boolean): String? {
    if (held) return when (val now = holds.now(n)) {
        Holds.Unknown -> null
        Holds.Idle -> res.getString(R.string.cmd_none)
        is Holds.Function -> labels(now.text)
        is Holds.Through -> if (now.stomp) res.getString(R.string.fs_by_preset) else labels(now.function ?: "…")
    }
    val d = Holds.functionId(n)?.let { id -> defs.firstOrNull { it.id == id } } ?: return res.getString(R.string.fs_by_mode)
    return number(st.settings[d.id])?.let { v -> d.options.firstOrNull { it.first == v }?.let { labels(it.second) } }
}

/** The same in a sentence that says for which presets it holds. */
internal fun holdSentence(res: Resources, labels: Labels, holds: Holds, n: Int, blocks: Refs): String = when (val now = holds.now(n)) {
    Holds.Unknown -> "…"
    Holds.Idle -> res.getString(R.string.hold_now_nothing, "FS$n")
    is Holds.Function -> res.getString(R.string.hold_now_function, "FS$n", labels(now.text))
    is Holds.Through -> when {
        !now.stomp -> res.getString(R.string.hold_now_function, "FS$n", labels(now.function ?: "…"))
        now.command == null && now.cells.isEmpty() && now.values.isEmpty() -> res.getString(R.string.hold_now_idle, "FS$n")
        else -> listOfNotNull(now.command?.let { res.getString(R.string.hold_now_command, "FS$n", Commands.short(res, labels, it)) },
            now.cells.takeIf { it.isNotEmpty() }?.let { res.getString(R.string.hold_now_blocks, "FS$n", cellNames(res, it, blocks)) },
            if (now.values.isNotEmpty()) res.getString(R.string.hold_now_values, "FS$n") else null).joinToString(" ")
    }
}

/**
 * One footswitch, by the two things a foot does to it: what a press does and what a hold does, each said in plain words with
 * where it was set, and changed here by its result. A press: the command it sends in this preset, and its function on the unit.
 * A hold: nothing, a function of the unit, a block of this preset turned on and off, or a command; the settings and the
 * assignment that takes are worked out by [Holds] and written by the writes the app already had ([actions]); what is for every
 * preset is said so and asked first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FootswitchPanel(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, blocks: Refs, actions: FsActions, modifier: Modifier = Modifier, startHeld: Boolean = false,
                             /** opened from the global settings: what is for every preset, and of the preset that is on only a line that leads to it */ global: Boolean = false) {
    val res = LocalResources.current
    val holds = remember(defs, st.settings, st.controllers, st.switches, st.commands, st.writesOwnSettings) { Holds(defs, st) }
    // a hold does something only on a customised firmware with the held footswitches: without them there is the press alone
    val holdable = st.runs.has(br.app.hxpad.core.Firmware.LONG_PRESS)
    var held by rememberSaveable(n, holdable) { mutableStateOf(startHeld && holdable) }
    val usbMidi = (st.settings[11] as? br.app.hxpad.core.Mp.Bool)?.value
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (holdable) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HalfTab(stringResource(R.string.commands_press), "press", (if (global) everywhere(res, labels, holds, st, defs, n, false) ?: "…" else pressShort(res, labels, holds, n, blocks)).ifEmpty { stringResource(R.string.fs_choose) }, !held, Modifier.weight(1f).fillMaxHeight()) { held = false }
            HalfTab(stringResource(R.string.commands_hold), "hold", (if (global) everywhere(res, labels, holds, st, defs, n, true) else holdShort(res, labels, holds, n, blocks))?.ifEmpty { stringResource(R.string.fs_choose) } ?: if (st.settingsLoading) "…" else "—", held, Modifier.weight(1f).fillMaxHeight()) { held = true }

        }
        if (!held) Press(n, st, defs, labels, holds, blocks, usbMidi, actions, global) else Hold(n, st, defs, labels, holds, blocks, usbMidi, actions, global)
    }
}

/** One of the two halves, as a tab: what the foot does, and under it what that does now. */
@Composable
private fun HalfTab(title: String, glyph: String, now: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.heightIn(min = 56.dp).height(IntrinsicSize.Min).shadow(if (chosen) 10.dp else 0.dp, shape, ambientColor = FS_TINT, spotColor = FS_TINT).clip(shape)
        .background(Brush.verticalGradient(if (chosen) listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh) else listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer)))
        .border(if (chosen) 2.dp else 1.dp, if (chosen) FS_TINT else FS_TINT.copy(alpha = 0.3f), shape)
        .selectable(selected = chosen, role = Role.Tab, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = title; stateDescription = now },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(6.dp).fillMaxHeight().background(if (chosen) FS_TINT else FS_TINT.copy(alpha = 0.25f)))
        Glyph(glyph, FS_TINT.copy(alpha = if (chosen) 1f else 0.7f), Modifier.padding(start = 8.dp).size(24.dp))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).clearAndSetSemantics {}) {
            Caps(title, colour = MaterialTheme.colorScheme.onSurface.copy(alpha = if (chosen) 0.9f else 0.6f))
            Text(now, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (chosen) 1f else 0.75f))
        }
    }
}

/** A setting of the unit as a line with its list: its name, that it is for every preset, and the chosen value on a key. */
@Composable
private fun GlobalPick(d: Settings.Def, st: UiState, labels: Labels, enabled: Boolean, actions: FsActions) {
    val v = st.settings[d.id]
    val now = number(v) ?: return
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(labels(d.name), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.fs_kept_at_once), Modifier.alpha(0.6f), style = MaterialTheme.typography.bodySmall)
        }
        Picker(labels(d.name), d.options.map { it.first to labels(it.second) }, now, enabled, Modifier.widthIn(max = 190.dp)) { actions.setSetting(d.id, typed(v!!, it)) }
    }
}

@Composable
private fun Press(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, holds: Holds, blocks: Refs, usbMidi: Boolean?, actions: FsActions, global: Boolean) {
    if (global) PressEverywhere(n, st, defs, labels, actions) else PressHere(n, st, defs, labels, holds, blocks, usbMidi, actions)
    Across(n, st, defs, labels, holds, blocks, actions, global, held = false)
}

/** The other half of what footswitch [n] does, in one line that leads to where it is chosen: from the global settings, the preset's; from the preset, the global. */
@Composable
private fun Across(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, holds: Holds, blocks: Refs, actions: FsActions, global: Boolean, held: Boolean) {
    val res = LocalResources.current
    val title = if (global) stringResource(R.string.fs_in_preset, presetSaid(st)) else stringResource(R.string.fs_p_function)
    val said = if (!global) everywhere(res, labels, holds, st, defs, n, held) ?: "…" else {
        val now = holds.now(n)
        // the unit's own function is not the preset's doing
        if (held) (if (now is Holds.Through && now.stomp) holdShort(res, labels, holds, n, blocks) else null) else given(res, labels, holds, n, blocks)
    }.orEmpty().ifEmpty { stringResource(R.string.cmd_none) }
    val go = actions.across
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .then(if (go != null) Modifier.clickable(role = Role.Button) { go(n, held) } else Modifier).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Caps(title)
            Text(said, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (go != null) Text(if (global) stringResource(R.string.fs_across_preset) else stringResource(R.string.fs_across_global), Modifier.alpha(0.75f), style = MaterialTheme.typography.bodySmall)
        }
        if (go != null) Text("›", Modifier.clearAndSetSemantics {}, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
    }
}

/** What a press does in the preset that is on, by its name: it goes with the preset, so it is kept by saving it. */
@Composable
private fun PressHere(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, holds: Holds, blocks: Refs, usbMidi: Boolean?, actions: FsActions) {
    SettingsCard(stringResource(R.string.fs_in_preset, presetSaid(st)), FS_TINT) {
        Taken(n, st, defs, labels, holds, actions.setSetting)
        Given(holds.cells(n), blocks.by(n), blocks, holds.own(n), actions.show)
        val c = st.commands.getOrNull(n + 5)
        if (c == null) Text("…", Modifier.alpha(0.6f)) else CommandEditor(c, labels, usbMidi, Modifier.padding(top = 4.dp)) { type, values -> actions.setCommand(c.slot, type, values) }
        SaveNote()
    }
}

/** Over what a preset gives footswitch [n]: that it waits while the unit's own function has it, and the way to give it back to the presets. */
@Composable
internal fun Taken(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, holds: Holds, onSetting: (Int, Mp) -> Unit) {
    val by = holds.taken(n) ?: return
    val own = labels(Holds.stomp(n))
    val d = defs.firstOrNull { it.id == Holds.functionId(n) } ?: return
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.tertiaryContainer).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)) {
        Text(stringResource(R.string.fs_taken, "FS$n", labels(by), own), color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium)
        val value = d.options.firstOrNull { it.second == Holds.stomp(n) }?.first
        val v = st.settings[d.id]
        if (value != null && v != null && (!d.readonly || st.writesOwnSettings)) TextButton(onClick = { onSetting(d.id, typed(v, value)) }) {
            Text(stringResource(R.string.fs_give, own), color = MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * What the preset gives a footswitch or a pedal besides a command: the blocks it turns on and off, and the values it moves with
 * their two ends. Each is a key to where it is changed, the block (or the mixer, the split) in the editor.
 */
@Composable
internal fun Given(cells: List<Int>, values: List<Moved>, blocks: Refs, own: String, show: ((Int) -> Unit)?) {
    if (cells.isEmpty() && values.isEmpty()) return
    val res = LocalResources.current
    @Composable fun Line(cell: Int, title: String, under: String) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .then(if (show != null) Modifier.clickable(role = Role.Button) { show(cell) } else Modifier).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (under.isNotEmpty()) Text(under, Modifier.alpha(0.75f), style = MaterialTheme.typography.bodySmall)
        }
        if (show != null) Text("›", Modifier.clearAndSetSemantics {}, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
    }
    Column(Modifier.padding(top = 6.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caps(if (own.isEmpty()) stringResource(R.string.fs_does) else stringResource(R.string.fs_does_as, own))
        for (c in cells) Line(c, blocks.firstOrNull { it.cell == c }?.name ?: "#$c", stringResource(R.string.fs_does_block))
        for (v in values) Line(v.cell, v.name + v.placeSaid(res).let { if (it.isEmpty()) "" else "  ·  $it" }, if (v.from.isEmpty()) stringResource(R.string.fs_does_flag) else stringResource(R.string.fs_does_value, v.from, v.to))
    }
}

/** What is the preset's own is lost with the next preset, unless it is saved. */
@Composable
private fun SaveNote() = Text(stringResource(R.string.fs_save_note), Modifier.padding(top = 10.dp).alpha(0.7f), style = MaterialTheme.typography.bodySmall)

/** The footswitch's function on the unit: a global setting. */
@Composable
private fun PressEverywhere(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, actions: FsActions) {
    SettingsCard(stringResource(R.string.fs_p_function), FS_TINT) {
        val d = Holds.functionId(n)?.let { id -> defs.firstOrNull { it.id == id } }
        if (d == null) Text(stringResource(R.string.fs_p_mode), Modifier.alpha(0.8f), style = MaterialTheme.typography.bodyMedium)
        else if (st.settings[d.id] == null) Text("…", Modifier.alpha(0.6f))
        else GlobalPick(d, st, labels, !d.readonly || st.writesOwnSettings, actions)
    }
}

/** What is to be asked before settings of the whole unit are written: the plan, what to do once it is carried out, and the plan again by another footswitch. */
internal class Asked(val plan: Holds.Plan, val again: (Int) -> Holds.Plan?, val then: (Holds.Plan) -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hold(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, holds: Holds, blocks: Refs, usbMidi: Boolean?, actions: FsActions, global: Boolean) {
    val res = LocalResources.current
    val fs = "FS$n"
    var asked by remember { mutableStateOf<Asked?>(null) }
    var done by rememberSaveable(n) { mutableStateOf("") }
    var wiring by rememberSaveable(n) { mutableStateOf(false) }
    val now = holds.now(n)

    fun carryOut(plan: Holds.Plan, then: (Holds.Plan) -> Unit) { for (c in plan.changes) holds.value(c)?.let { actions.setSetting(c.id, it) }; then(plan) }
    /** A plan that writes nothing for the whole unit is carried out at once; one that does is asked first. */
    fun go(plan: Holds.Plan?, again: (Int) -> Holds.Plan?, then: (Holds.Plan) -> Unit) { if (plan == null) return; if (plan.changes.isEmpty()) carryOut(plan, then) else asked = Asked(plan, again, then) }

    /** What a hold is and how long it takes: said once, under what there is to choose. */
    @Composable
    fun About() {
        defs.firstOrNull { it.id == Holds.HOLD_TIME }?.takeIf { st.settings[it.id] != null }?.let { d ->
            val v = st.settings[d.id]
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(labels(d.name), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.hold_time_how), Modifier.alpha(0.6f), style = MaterialTheme.typography.bodySmall)
                }
                Picker(labels(d.name), d.options.map { it.first to labels(it.second) }, number(v) ?: 0, holds.writable, Modifier.widthIn(max = 150.dp)) { actions.setSetting(d.id, typed(v!!, it)) }
            }
        }
        Text(stringResource(R.string.hold_what), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
    }
    if (now == Holds.Unknown) {
        Text(stringResource(if (st.settingsLoading) R.string.hold_reading else R.string.hold_needs_firmware), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.hold_what), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
        return
    }
    // what it does now, and the hold time beside it
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(FS_TINT))
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Caps(stringResource(R.string.hold_now), colour = FS_TINT)
            Text(holdSentence(res, labels, holds, n, blocks), Modifier.padding(top = 3.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
            if (now is Holds.Through) Text(stringResource(R.string.hold_wire, fs, "FS${now.via}") + (now.function?.let { " " + stringResource(R.string.hold_wire_function, "FS${now.via}", labels(it)) } ?: ""),
                Modifier.padding(top = 2.dp).alpha(0.65f), style = MaterialTheme.typography.bodySmall)
            if (done.isNotEmpty()) Text("✓ $done", Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
    }
    if (!holds.writable) { Text(stringResource(R.string.hold_read_only), style = MaterialTheme.typography.bodyMedium); About(); return }

    // the choices, by what the hold will do
    val kind = when (now) { Holds.Idle -> 0; is Holds.Function -> 1; is Holds.Through -> if (!now.stomp) 1 else if (now.via >= 6) 2 else 3; else -> -1 }
    var open by rememberSaveable(n) { mutableStateOf(kind) }
    Text(stringResource(R.string.hold_choose, fs), Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    // what is for every preset is chosen in the global settings, and what is one preset's with the preset
    if (global) Choice(stringResource(R.string.hold_c_off), "", "cmd none", kind == 0, false, { open = 0; go(holds.off(n), { null }) { done = res.getString(R.string.hold_done_off, fs) } }) {}
    if (global) Choice(stringResource(R.string.hold_c_function), stringResource(R.string.hold_scope_all), "unit", kind == 1, open == 1, { open = 1 }) {
        val mine = when (now) { is Holds.Function -> now.text; is Holds.Through -> now.function.takeIf { !now.stomp }; else -> null }
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in holds.functions(n)) Pill(labels(f), f == mine, FS_TINT) {
                go(holds.function(n, f), { holds.function(n, f, it) }) { p ->
                    done = if (p.via == null) res.getString(R.string.hold_done_function, fs, labels(f)) else res.getString(R.string.hold_done_via, fs, "FS${p.via}", labels(f))
                }
            }
        }
    }
    if (!global) Choice(stringResource(R.string.hold_c_block), stringResource(R.string.fs_in_preset, presetSaid(st)), "Footswitches", kind == 2, open == 2, { open = 2 }) {
        if (blocks.isEmpty()) Text(stringResource(R.string.hold_block_none), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
        val on = (now as? Holds.Through)?.takeIf { it.stomp && it.via >= 6 }?.cells.orEmpty()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (b in blocks) BlockKey(b, b.cell in on) {
                if (b.cell in on) { actions.setBypassCc(b.cell, 0); done = res.getString(R.string.hold_done_block_off, fs, b.name) }
                else go(holds.perPreset(n, 6..10), { holds.perPreset(n, 6..10, it) }) { p -> actions.setBypassCc(b.cell, Holds.cc(p.via!!)); done = res.getString(R.string.hold_done_block, fs, b.name, "FS${p.via}") }
            }
        }
        SaveNote()
    }
    if (!global) Choice(stringResource(R.string.hold_c_command), stringResource(R.string.fs_in_preset, presetSaid(st)), "cmd cc", kind == 3, open == 3, { open = 3 }) {
        Text(stringResource(R.string.hold_command_note), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
        val via = (now as? Holds.Through)?.takeIf { it.stomp && it.via in 4..5 }?.via
        val c = via?.let { st.commands.getOrNull(it + 5) }
        if (c != null) CommandEditor(c, labels, usbMidi, Modifier.padding(top = 8.dp), heldBy = n) { type, values -> actions.setCommand(c.slot, type, values) }
        else OutlinedButton(onClick = { go(holds.perPreset(n, 4..5), { holds.perPreset(n, 4..5, it) }) { p -> done = res.getString(R.string.hold_done_command, fs, "FS${p.via}") } }, Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.hold_command_setup))
        }
        SaveNote()
    }

    Across(n, st, defs, labels, holds, blocks, actions, global, held = true)
    About()
    // for who wants it: the settings behind all this, as the unit has them
    if (global) TextButton(onClick = { wiring = !wiring }) { Text(stringResource(if (wiring) R.string.hold_wiring_hide else R.string.hold_wiring_show)) }
    if (global && wiring) SettingsCard(stringResource(R.string.hold_virtual_title), FS_TINT, intro = stringResource(R.string.hold_virtual_note)) {
        defs.firstOrNull { it.id == Holds.holdId(n) }?.let { GlobalPick(it, st, labels, true, actions) }
        (now as? Holds.Through)?.let { t -> Holds.functionId(t.via)?.let { id -> defs.firstOrNull { it.id == id } } }?.let { GlobalPick(it, st, labels, true, actions) }
        HeldBehind(holds, labels, Modifier.padding(top = 8.dp))
    }

    asked?.let { a -> HoldConfirm(a, labels, blocks, { asked = it }) { asked = null; carryOut(a.plan, a.then) } }
}

/**
 * The question before settings of the whole unit are written: each setting with what it is and what it becomes, who else the
 * change reaches (another footswitch that, held, acts as the same one; blocks of this preset that stop answering), and, when
 * there is a footswitch to act as that reaches nobody, the offer to use that one instead.
 */
@Composable
internal fun HoldConfirm(a: Asked, labels: Labels, blocks: Refs, onAsk: (Asked?) -> Unit, onApply: () -> Unit) =
    AppDialog(onDismissRequest = { onAsk(null) },
        title = { Text(stringResource(R.string.hold_confirm_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.hold_confirm_intro))
                for (c in a.plan.changes) Text("•  " + stringResource(R.string.hold_change, labels(c.name), c.before?.let { labels(it) } ?: "…", labels(c.after)), fontWeight = FontWeight.SemiBold)
                for (m in a.plan.shared) Text(stringResource(R.string.hold_shared, "FS$m", "FS${a.plan.via}"), color = MaterialTheme.colorScheme.error)
                if (a.plan.stops.isNotEmpty()) Text(stringResource(R.string.hold_stops, "FS${a.plan.via}", cellNames(LocalResources.current, a.plan.stops, blocks)), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onApply) { Text(stringResource(R.string.hold_apply)) } },
        dismissButton = {
            Row {
                val other = a.plan.other?.takeIf { a.plan.shared.isNotEmpty() || a.plan.stops.isNotEmpty() }?.let { k -> a.again(k) }
                if (other != null) TextButton(onClick = { onAsk(Asked(other, a.again, a.then)) }) { Text(stringResource(R.string.hold_use_other, "FS${other.via}")) }
                TextButton(onClick = { onAsk(null) }) { Text(stringResource(R.string.cancel)) }
            }
        })


/** One thing a hold can do: its name, for which presets it holds, a mark when it is what the hold does now; open, it shows what there is to choose. */
@Composable
private fun Choice(title: String, scope: String, glyph: String, now: Boolean, open: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val state = if (now) stringResource(R.string.hold_is_now) else ""
    Column(Modifier.fillMaxWidth().clip(shape).background(if (open || now) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
        .border(if (now) 2.dp else 1.dp, if (now) FS_TINT else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), shape)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { stateDescription = state }.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Glyph(glyph, if (now) FS_TINT else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), Modifier.size(24.dp).clearAndSetSemantics {})
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (now) FontWeight.Bold else FontWeight.Medium)
                if (scope.isNotEmpty()) Caps(scope)
            }
            if (now) Text("●", color = FS_TINT) else Text("○", Modifier.alpha(0.5f))
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), content = content)
    }
}

/** A block of the preset as a key that is on or off: its category's drawing and its name. */
@Composable
private fun BlockKey(b: BlockRef, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val tint = colour(b.category)
    Row(Modifier.heightIn(min = 44.dp).clip(shape).background(if (on) tint.copy(alpha = 0.25f) else Color.Transparent).border(if (on) 2.dp else 1.dp, if (on) tint else tint.copy(alpha = 0.4f), shape)
        .toggleable(on, role = Role.Checkbox) { onClick() }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(b.category, tint, Modifier.size(20.dp).clearAndSetSemantics {})
        Text(b.name, Modifier.padding(start = 8.dp), maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
    }
}

/**
 * The footswitches a hold acts as, FS6 to FS10, for who wants to see them: each in its broken ring (the unit has no such
 * footswitch), with the real one that presses it when held and what it does on the unit.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeldBehind(holds: Holds, labels: Labels, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val res = LocalResources.current
    FlowRow(modifier,horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (k in 6..10) {
            val by = holds.holders(k)
            val f = holds.function(k) ?: continue
            val who = if (by.isEmpty()) res.getString(R.string.hold_virtual_free) else by.joinToString(" · ") { res.getString(R.string.hold_virtual_by, "FS$it") }
            Row(Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 6.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).drawBehind {
                    drawCircle(if (by.isEmpty()) ink.copy(alpha = 0.4f) else FS_TINT, size.minDimension / 2 - 2.dp.toPx(), style = Stroke(2.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
                }, contentAlignment = Alignment.Center) { Text("$k", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium) }
                Column(Modifier.padding(start = 8.dp)) {
                    Text("FS$k  $who", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = ink.copy(alpha = if (by.isEmpty()) 0.6f else 1f))
                    Text(labels(f), Modifier.alpha(0.7f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** The panel in a window of its own, over the screen it was asked from: the whole screen on a phone, a sheet in the middle of a tablet. */
@Composable
internal fun FootswitchDialog(n: Int, st: UiState, defs: List<Settings.Def>, labels: Labels, blocks: Refs, actions: FsActions, startHeld: Boolean = false, global: Boolean = false, onDismiss: () -> Unit) {
    val window = windowClass()
    val whole = window.compactWidth || window.compactHeight
    CoversScreen()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(if (whole) Modifier.fillMaxSize() else Modifier.width(640.dp).heightIn(max = window.height - 64.dp), shape = if (whole) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column {
                FootswitchTitle(n, onDismiss)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    FootswitchPanel(n, st, defs, labels, blocks, actions, startHeld = startHeld, global = global)
                }
            }
        }
    }
}

/** The panel's own title: the footswitch in its ring, and the way back. */
@Composable
internal fun FootswitchTitle(n: Int, onClose: () -> Unit) {
    val back = stringResource(R.string.fs_panel_close)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClose).semantics(mergeDescendants = true) { contentDescription = back }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹", style = MaterialTheme.typography.headlineSmall)
        Box(Modifier.padding(start = 12.dp).size(36.dp).border(4.dp, FS_TINT, CircleShape).padding(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)))
        Text("FS$n", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (n >= 4) Text("  ·  " + stringResource(if (n == 4) R.string.fs_tip else R.string.fs_ring) + ", EXP 1/2 · FS 4/5", Modifier.alpha(0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}
