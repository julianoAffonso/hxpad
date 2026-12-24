package br.app.hxpad

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import java.util.Locale

@Composable
fun Editor(st: UiState, model: HxViewModel, onPresets: () -> Unit, onBrowse: (Int) -> Unit, onSettings: () -> Unit, onHolds: () -> Unit = {}, onCommands: () -> Unit = {}, onAbout: () -> Unit, onMeters: () -> Unit, onBackup: () -> Unit, onPickFile: () -> Unit, onTone: (String) -> Unit) {
    val levels = model.meter.levels.collectAsStateWithLifecycle()         // not read here: see LevelStrip
    val window = windowClass()
    val narrow = window.compactWidth      // a phone standing: the chain rolls sideways
    // a phone lying down is short: a block's values take the chain's place while they show
    val short = window.compactHeight
    val editing = st.selected != 0 || st.end != 0
    // a phone standing gives them the chain's place when asked to (the button before the block's name): more knobs in sight
    var focus by rememberSaveable { mutableStateOf(false) }
    // the values alone on the screen. Never while a block is being moved: the chain is where it goes
    val alone = editing && st.moving == 0 && (short || (narrow && focus))
    val back = { if (!short) focus = false else if (st.end != 0) model.selectEnd(st.end) else model.select(st.selected) }
    if (alone) BackHandler(onBack = back)
    // the preset the window to save, or the one to rename, was opened on; -1 while closed
    var saving by remember { mutableStateOf(-1) }
    var menu by remember { mutableStateOf(false) }
    var clearing by remember(st.preset) { mutableStateOf(false) }
    var removing by remember(st.preset) { mutableStateOf(0) }
    var renaming by remember(st.preset) { mutableStateOf(-1) }
    var naming by remember { mutableStateOf(-1) }
    // the unit went to another preset under them: what they ask is about one that is gone. The small windows below only close
    if ((saving >= 0 && saving != st.preset) || (naming >= 0 && naming != st.preset)) LaunchedEffect(Unit) { saving = -1; naming = -1; model.presetChanged() }
    var undoing by remember(st.preset) { mutableStateOf(false) }
    var timing by remember { mutableStateOf(false) }      // the tempo's window
    // the block's value whose list of IRs or captures is open: its cell, its index and the kind of file it takes
    var picking by remember(st.preset) { mutableStateOf<Triple<Int, Int, String>?>(null) }
    var deleting by remember { mutableStateOf<br.app.hxpad.core.Session.Ir?>(null) }
    var controlling by remember(st.preset, st.selected) { mutableStateOf(-1) }      // the value whose controller is being chosen
    var part by remember(st.preset, st.selected) { mutableStateOf(0) }             // which half of an amp with its cab shows: 0 the first
    var cabMenu by remember(st.preset) { mutableStateOf(false) }
    var inputPick by remember(st.preset) { mutableStateOf(false) }
    var fsLook by remember(st.preset) { mutableStateOf(-1) }         // the footswitch whose name and colour are being set
    var snapMenu by remember(st.preset) { mutableStateOf(false) }    // the selected snapshot's small menu
    var switching by remember(st.preset) { mutableStateOf(0) }       // the cell whose footswitch is being chosen
    var fsPanel by remember(st.preset) { mutableStateOf(0) }         // the footswitch whose press and hold are open, from that window
    var irPlacing by remember { mutableStateOf<br.app.hxpad.core.Session.Ir?>(null) }
    var irNaming by remember { mutableStateOf<br.app.hxpad.core.Session.Ir?>(null) }
    // the copied block, and the cell a paste was asked for (0 none)
    val clip by model.clip.collectAsStateWithLifecycle()
    // the settings copied from the input, the output, the split and the mixer, and which of them are news to this preset
    val endClips by model.endClips.collectAsStateWithLifecycle()
    val endNews = model.endsToPaste(st, endClips)
    val copyText = stringResource(R.string.block_copy)
    val pasteText = stringResource(R.string.block_paste_go)
    var told by remember { mutableStateOf<Pair<Int, String>?>(null) }      // what was just copied, said for a moment
    fun tell(text: String) { told = (told?.first ?: 0) + 1 to text }
    val app = androidx.compose.ui.platform.LocalResources.current
    fun endActions(end: Int, name: String) = listOfNotNull(PanelAction(copyText, keep = 2) { model.copyEnd(end); tell(app.getString(R.string.end_copied, name)) },
        if (end in endNews) PanelAction(pasteText, keep = 3) { model.pasteEnds(setOf(end)) } else null)
    val defaults by model.blockPrefs.defaults.collectAsStateWithLifecycle()
    var pasteAt by remember(st.preset) { mutableStateOf(0) }
    val clipName = clip?.let { model.catalog[it.model]?.name ?: "#${it.model}" }
    // the values are locked until asked for: a finger that scrolls them must not turn them
    var locked by rememberSaveable { mutableStateOf(true) }
    val undoText = stringResource(R.string.undo)
    val redoText = stringResource(R.string.redo)
    val prevText = stringResource(R.string.previous_preset)
    val nextText = stringResource(R.string.next_preset)
    val count = st.names.size
    val saveText = stringResource(R.string.save)
    val menuText = stringResource(R.string.menu)

    // the preset before and the one after, each in its place on a side of the name; the name itself opens the whole list
    val arrow = if (count > 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    @Composable
    fun Step(kind: String, text: String, by: Int) = Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = count > 1) { model.stepPreset(by) }
        .semantics { contentDescription = text }, contentAlignment = Alignment.Center) { ActionIcon(kind, arrow, Modifier.size(22.dp)) }
    // a tap opens the list; held, the name can be written again. A name longer than its place is written smaller, down to a
    // size still read at arm's length, and past that it ends in "…": never cut through a letter. The number keeps its size
    @Composable
    fun Name(modifier: Modifier) = Row(modifier.combinedClickable(onClick = onPresets, onLongClick = { naming = st.preset }).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val style = if (narrow) MaterialTheme.typography.titleMedium else if (window.expandedWidth) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
        // a preset on its way is named at once: the taps are counted, though the unit still takes its time
        Text("%03d".format(if (st.target >= 0) st.target else st.preset), style = style, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(if (narrow) 6.dp else 10.dp))
        Text((if (st.target >= 0) st.names.getOrNull(st.target).orEmpty() else st.name).take(NAME_MAX), Modifier.weight(1f, fill = false), style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize, stepSize = 1.sp))
        Text("▾", Modifier.padding(start = 4.dp).alpha(0.7f), style = if (narrow) style else MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)      // it opens the list
    }
    // both, one under the other: what the unit counts for the preset (it admits a block by this) and what the DSP
    // measures as it runs, when the firmware tells it
    @Composable
    fun Dsp() = Column(horizontalAlignment = Alignment.End) {
        Text(stringResource(R.string.counted_short, st.dsp / 100), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
            color = if (st.dsp > 9500) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Measured(model.load)
    }
    // a step back and forward again, and saving: the first two alive while there is a step, the last while the preset has edits
    @Composable
    fun Edits() {
        // they are of the preset that is here: with another on its way there is nothing of it to change or save
        val here = st.target < 0
        val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        val on = MaterialTheme.colorScheme.primary
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = here && st.canUndo) { model.undo() }.semantics { contentDescription = undoText }, contentAlignment = Alignment.Center) {
            ActionIcon("undo", if (here && st.canUndo) on else off, Modifier.size(24.dp))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = here && st.canRedo) { model.redo() }.semantics { contentDescription = redoText }, contentAlignment = Alignment.Center) {
            ActionIcon("redo", if (here && st.canRedo) on else off, Modifier.size(24.dp))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = here && st.modified) { saving = st.preset }.semantics { contentDescription = saveText }, contentAlignment = Alignment.Center) {
            ActionIcon("save", if (here && st.modified) on else off, Modifier.size(24.dp))
        }
    }
    @Composable
    fun Menu() = Box {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable { menu = true }.semantics { contentDescription = menuText }, contentAlignment = Alignment.Center) {
            Text("⋮", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.tempo_menu)) }, onClick = { menu = false; timing = true })
            DropdownMenuItem(text = { Text("Command Center") }, onClick = { menu = false; onCommands() })
            DropdownMenuItem(text = { Text(stringResource(R.string.preset_import)) }, onClick = { menu = false; model.askOpen() })
            DropdownMenuItem(text = { Text(stringResource(R.string.settings)) }, onClick = { menu = false; onSettings() })
            DropdownMenuItem(text = { Text(stringResource(R.string.save_as)) }, onClick = { menu = false; saving = st.preset })
            DropdownMenuItem(text = { Text(stringResource(R.string.clear_blocks)) }, enabled = st.blocks.isNotEmpty(), onClick = { menu = false; clearing = true })
            DropdownMenuItem(text = { Text(stringResource(R.string.discard_menu)) }, enabled = st.modified, onClick = { menu = false; undoing = true })
            DropdownMenuItem(text = { Text(stringResource(R.string.setlist_export)) }, onClick = { menu = false; model.exportSetlist() })
            DropdownMenuItem(text = { Text(stringResource(R.string.backup)) }, onClick = { menu = false; onBackup() })
            DropdownMenuItem(text = { Text(stringResource(R.string.about)) }, onClick = { menu = false; onAbout() })
        }
    }
    @Composable
    fun Snapshots(modifier: Modifier) = Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        st.snapshots.forEachIndexed { i, snap ->
            FilterChip(selected = i == st.snapshot, onClick = { if (i == st.snapshot) snapMenu = true else model.recallSnapshot(i) },
                label = { Text(snap.name.ifBlank { stringResource(R.string.snapshot_n, i + 1) }) })
        }
    }
    val snapshotsInBar = short && window.width < TOP_ONE_LINE && window.width >= TOP_TOOLS_UP && st.snapshots.isNotEmpty()
    val bar = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
    // a window too narrow for all of it on one line: the preset on the first, the levels and the DSP on a second, which
    // gives its place to the values while they have the screen
    if (window.width < TOP_ONE_LINE) {
        // on a phone standing the first line is the name's: undo and save go down to the second. While the values have the
        // screen there is no second line, and the two take the place of the arrows (the name still opens the list)
        val roomy = window.width >= TOP_TOOLS_UP
        Row(bar, verticalAlignment = Alignment.CenterVertically) {
            if (roomy || !alone) Step("prev", prevText, -1)
            Name(Modifier.weight(1f))
            if (roomy || !alone) Step("next", nextText, 1)
            if (roomy || alone) Edits()
            Menu()
        }
        if (!alone) Row(bar, verticalAlignment = Alignment.CenterVertically) {
            LevelStrip(st, levels, model::setVolume, model::setVolumeControls, onMeters, if (roomy) Modifier.padding(horizontal = 8.dp) else Modifier.weight(1f).padding(start = 4.dp), tight = !roomy)
            // a phone lying down has no height to give the snapshots a line of their own: they roll between the levels and the DSP
            if (snapshotsInBar) Snapshots(Modifier.weight(1f)) else if (roomy) Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Dsp()
            if (roomy) Spacer(Modifier.width(8.dp)) else { Spacer(Modifier.width(4.dp)); Edits() }
        }
    } else Row(bar, verticalAlignment = Alignment.CenterVertically) {
        Step("prev", prevText, -1)
        // on a tablet the name keeps the room of the unit's sixteen characters; in less, it takes what the rest leaves
        Name(if (window.expandedWidth) Modifier.width(310.dp) else Modifier.weight(1f))
        Step("next", nextText, 1)
        if (window.expandedWidth) Spacer(Modifier.weight(1f))
        LevelStrip(st, levels, model::setVolume, model::setVolumeControls, onMeters, Modifier.padding(horizontal = 8.dp))
        st.tempo?.takeIf { window.expandedWidth }?.let { bpm ->
            Column(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable { timing = true }.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(java.util.Locale.ROOT.let { String.format(it, "%.1f", bpm) }, style = MaterialTheme.typography.labelLarge, maxLines = 1, color = MaterialTheme.colorScheme.primary)
                Text("BPM", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        Dsp()
        Spacer(Modifier.width(8.dp))
        Edits()
        Menu()
    }
    val block = st.blocks.firstOrNull { it.cell == st.selected }
    // from here down is the preset itself: while another one is on its way, what is still here is the one that was left
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
    if (st.snapshots.isNotEmpty() && !alone && !snapshotsInBar) Snapshots(Modifier.fillMaxWidth())
    HorizontalDivider()
    if (!alone) Chain(st, model.catalog, window, onEnd = model::selectEnd, onDrop = model::drop,
        onHold = { cell -> if (clip != null && st.moving == 0) pasteAt = cell }) { cell, block ->
        when {
            st.moving != 0 -> if (block == null) model.moveTo(cell) else model.startMove(st.moving)
            block != null -> model.select(cell)
            clip != null -> pasteAt = cell      // a block waits to be pasted: that is asked first, and another one is a tap further
            st.blocks.size < st.maxBlocks -> onBrowse(cell)      // a full preset takes no more: its free cells are only places to move to
            else -> {}
        }
    }
    HorizontalDivider()
    val backText = stringResource(R.string.back_to_chain)
    val aloneText = stringResource(R.string.values_alone)
    // before the block's name: the way back to the chain while the values have its place, and on a phone standing the way there
    val lead: (@Composable () -> Unit)? = when {
        alone -> ({ Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = back).semantics { contentDescription = backText }, contentAlignment = Alignment.Center) {
            ActionIcon("prev", MaterialTheme.colorScheme.primary, Modifier.size(22.dp)) } })
        narrow -> ({ Box(Modifier.size(44.dp).clip(CircleShape).clickable { focus = true }.semantics { contentDescription = aloneText }, contentAlignment = Alignment.Center) {
            ActionIcon("prev", MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), Modifier.size(20.dp).rotate(90f)) } })
        else -> null
    }
    // a finger still on a knob is let go when another preset, another block or another model takes the place of what it was turning
    key(st.preset, st.selected, st.end, part, block?.let { if (part == 1) it.secondModel else it.model }) {
        when {
            st.moving != 0 -> Hint(stringResource(R.string.move_hint))
            st.end == HxViewModel.IN -> Knobs(stringResource(R.string.input), null, st.input.take(3), model.catalog[INPUT_MODEL]?.knobs ?: emptyList(), {},
                { i, v -> model.setEndValue(HxViewModel.IN, i, v, st.preset) }, locked = locked, onLock = { locked = it }, lead = lead,
                actions = listOf(PanelAction(stringResource(R.string.input_from, Preset.INPUTS[st.inputSource] ?: "#${st.inputSource}")) { inputPick = true }) + endActions(HxViewModel.IN, stringResource(R.string.input)))
            st.end == HxViewModel.OUT -> Knobs(stringResource(R.string.output), null, st.output.take(2), model.catalog[OUTPUT_MODEL]?.knobs ?: emptyList(), {},
                { i, v -> model.setEndValue(HxViewModel.OUT, i, v, st.preset) }, locked = locked, onLock = { locked = it }, lead = lead, actions = endActions(HxViewModel.OUT, stringResource(R.string.output)))
            st.end == HxViewModel.SPLIT && st.split != null -> {
                val m = model.catalog[st.split.model]
                // the last value is the split's own off switch, which the unit's screen does not show either
                Knobs("Split  ·  " + (m?.name ?: "#${st.split.model}"), null, st.split.values.dropLast(1), m?.knobs ?: emptyList(), {},
                    { i, v -> model.setEndValue(HxViewModel.SPLIT, i, v, st.preset) }, key = 1000 + st.split.model, locked = locked, onLock = { locked = it }, lead = lead,
                    actions = SPLITS.filter { it != st.split.model }.map { id -> PanelAction(model.catalog[id]?.name ?: "#$id") { model.setSplitModel(id) } } + endActions(HxViewModel.SPLIT, "Split"),
                    before = { Place(st.splitAt, 0..minOf(8, st.mergeAt)) { model.setRoutingPosition(HxViewModel.SPLIT, it) } })
            }
            st.end == HxViewModel.MERGE && st.merge != null -> {
                val m = model.catalog[st.merge.model]
                Knobs(m?.name ?: "Mixer", null, st.merge.values, m?.knobs ?: emptyList(), {},
                    { i, v -> model.setEndValue(HxViewModel.MERGE, i, v, st.preset) }, key = 2000, locked = locked, onLock = { locked = it }, lead = lead, actions = endActions(HxViewModel.MERGE, "Mixer"),
                    before = { Place(st.mergeAt, maxOf(1, st.splitAt)..9) { model.setRoutingPosition(HxViewModel.MERGE, it) } })
            }
            block == null -> Ends(st.split != null && st.merge != null, model::selectEnd,
                paste = listOf(HxViewModel.IN, HxViewModel.SPLIT, HxViewModel.MERGE, HxViewModel.OUT).filter { it in endNews }.map { endName(it) }) { model.pasteEnds(endNews) }
            else -> {
                // the half that shows (an amp, or its cab): its values, and the model whose starting values are kept
                val second = part == 1 && block.secondModel >= 0
                val shownModel = if (second) block.secondModel else block.model
                val half = model.catalog[shownModel]
                val actions = buildList {
                    // an amp takes a cab, a cab a second one: the pair is one block, each half with its own values
                    val family = model.catalog[block.model]?.category
                    if (family == "amp" || family == "cab" || family == "cab_ir_interp") {
                        if (block.secondModel >= 0) {
                            add(PanelAction(if (part == 0) (model.catalog[block.secondModel]?.name ?: "Cab") + "  ▸" else "◂  " + (model.catalog[block.model]?.name ?: "Amp"), keep = 6) { part = 1 - part })
                            add(PanelAction("Cab…", keep = 1) { cabMenu = true })
                        } else add(PanelAction(stringResource(R.string.add_cab), keep = 1) { onBrowse(-st.selected) })
                    }
                    // the footswitch that turns this block on and off in this preset
                    val fs = st.switches.firstOrNull { it.kind == 1 && it.cell == st.selected }
                    val heldAs = st.controllers.firstOrNull { it.bypass && it.source == 8 && it.cell == st.selected && it.number in 20..24 }?.number
                    add(PanelAction((if (fs == null) stringResource(R.string.fs_none_short) else "FS${fs.switch + 1}") + (if (heldAs != null) "  ·  FS${heldAs - 14}" else ""), keep = 3) { switching = st.selected; model.loadSettings() })
                    add(PanelAction(stringResource(R.string.model), keep = 5) { onBrowse(st.selected) })
                    add(PanelAction(stringResource(R.string.move), keep = 4) { model.startMove(st.selected) })
                    add(PanelAction(stringResource(R.string.block_copy), keep = 3) { model.copyBlock(st.selected); tell(app.getString(R.string.block_copied, half?.name ?: "#$shownModel")) })
                    add(PanelAction(stringResource(R.string.remove), keep = 2) { removing = st.selected })
                }
                // paste over, and this model's starting values: always in the "⋯" menu
                val more = buildList {
                    if (clipName != null) add(PanelAction(stringResource(R.string.block_paste, clipName)) { pasteAt = st.selected })
                    // Snapshot Bypass; a looper (kind 7) has no on and off of this sort
                    if (block.kind != 7) {
                        val apart = st.selected in st.apart
                        add(PanelAction(stringResource(if (apart) R.string.snapshot_follow else R.string.snapshot_apart)) { model.setSnapshotFollows(st.selected, apart) })
                    }
                    if (!half?.symbol.isNullOrEmpty()) add(PanelAction(stringResource(R.string.default_save, half?.name ?: "#$shownModel")) { model.saveDefault(st.selected, part) })
                    if (half != null && half.symbol in defaults) add(PanelAction(stringResource(R.string.default_clear, half.name)) { model.clearDefault(shownModel) })
                }
                // the knobs are named only when the values the unit sent are that model's: see Catalog.knobs
                val sent = if (second) block.second else block.values
                Knobs(half?.name ?: "#${block.model}", block.on, sent, model.catalog.knobs(shownModel, block.kind, sent, second),
                    onOn = { model.setOn(st.selected, it) },
                    onValue = { i, v -> if (second) model.setSecondValue(st.selected, i, v, st.preset) else model.setValue(st.selected, i, v, st.preset) },
                    key = st.selected * 2 + part, locked = locked, onLock = { locked = it },
                    slots = if (part == 1) emptyMap() else slotValues(block.model, model.catalog[block.model]), irs = st.irs,
                    onSlot = { i, kind -> model.loadIrs(); model.importInto(st.selected, i, kind); model.toneOpen(kind); picking = Triple(st.selected, i, kind) },
                    controls = if (part == 1) emptyMap() else st.controllers.filter { it.cell == st.selected && !it.bypass }.associate { it.param to sourceTag(it.source) },
                    onControl = if (part == 1) null else ({ controlling = it }),
                    tint = colour(model.catalog[block.model]?.category ?: ""), lead = lead, actions = actions, more = more)
            }
        }
    }
    }
    if (st.backup == null) {
        if (st.target >= 0) key("opening") { Working(Modifier.matchParentSize(), stringResource(R.string.preset_opening, "%03d".format(st.target), st.names.getOrNull(st.target).orEmpty())) }
        else if (st.busy) key("working") { Working(Modifier.matchParentSize()) }
    }
    Passing(told, Modifier.align(Alignment.BottomCenter))
    }
    if (pasteAt != 0 && clipName != null) {
        val target = st.blocks.firstOrNull { it.cell == pasteAt }
        PasteDialog(copied = clipName, replaced = target?.let { model.catalog[it.model]?.name ?: "#${it.model}" },
            full = st.blocks.size >= st.maxBlocks, onPaste = { model.pasteBlock(pasteAt) }, onOther = { model.forgetClip(); onBrowse(pasteAt) }, onDismiss = { pasteAt = 0 })
    }

    if (timing) TempoDialog(st.tempo, st.tempoGlobal, model::setTempo) { timing = false }
    ProgressDialog(st)
    if (naming >= 0) {
        var name by remember { mutableStateOf(st.name) }
        AppDialog(onDismissRequest = { naming = -1 },
            title = { Text(stringResource(R.string.rename_preset)) },
            text = { SelectedField(name, { name = it.take(NAME_MAX) }, supportingText = { Text("${name.length}/$NAME_MAX") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { model.renamePresetAt(naming, name.trim()); naming = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { naming = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (undoing) AppDialog(onDismissRequest = { undoing = false },
        title = { Text(stringResource(R.string.undo_title)) },
        text = { Text(stringResource(R.string.undo_text)) },
        confirmButton = { TextButton(onClick = { undoing = false; model.selectPreset(st.preset) }) { Text(stringResource(R.string.discard)) } },
        dismissButton = { TextButton(onClick = { undoing = false }) { Text(stringResource(R.string.cancel)) } })
    if (st.pendingPreset >= 0) AppDialog(onDismissRequest = { model.answerPending(null) },
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_text, st.name)) },
        confirmButton = { TextButton(onClick = { model.answerPending(true) }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { model.answerPending(null) }) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = { model.answerPending(false) }) { Text(stringResource(R.string.discard)) }
            }
        })
    picking?.let { (cell, index, kind) ->
        val now = st.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index).let { (it as? Mp.F32)?.value?.toInt() ?: (it as? Mp.Int)?.value?.toInt() ?: 0 }
        AppDialog(onDismissRequest = { picking = null },
            title = { Text(stringResource(if (kind == "nam") R.string.captures else R.string.irs)) },
            text = {
                Column(Modifier.rolling()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = st.importing.isEmpty(), onClick = onPickFile) { Text(stringResource(if (kind == "nam") R.string.import_nam else R.string.import_wav)) }
                    }
                    // TONE3000 without a browser here: a code to type at their address on any device, then the user's own tones
                    if (model.tone3000.available) {
                        if (st.toneCode.isNotEmpty()) {
                            Text(stringResource(R.string.tone_pair_how), Modifier.padding(top = 10.dp))
                            Text(st.toneCode, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        } else if (!st.toneSigned) TextButton(onClick = { model.tonePair(kind) }) { Text(stringResource(R.string.tone_pair)) }
                        else {
                            var query by remember { mutableStateOf("") }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(query, { query = it.take(60) }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.tone_search)) },
                                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { model.toneSearch(query, kind) }))
                                TextButton(enabled = !st.toneSearching, onClick = { model.toneSearch(query, kind) }) { Text(stringResource(R.string.tone_search_go)) }
                                TextButton(onClick = { model.toneSignOut() }) { Text(stringResource(R.string.tone_sign_out)) }
                            }
                            Text(stringResource(if (kind == "nam") R.string.tone_kind_nam else R.string.tone_kind_ir) + "  ·  Powered by TONE3000", style = MaterialTheme.typography.labelSmall, modifier = Modifier.alpha(0.7f))
                            if (st.toneSearching) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                        if (st.toneSigned && st.tone == null && st.toneMine.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().height(190.dp)) {
                            itemsIndexed(st.toneMine) { _, t ->
                                Row(Modifier.fillMaxWidth().clickable(enabled = st.importing.isEmpty()) { model.tonePick(t) }.padding(horizontal = 8.dp, vertical = 9.dp)) {
                                    // what it is, before its name: an IR or a NAM capture, and of what gear
                                    Text((if (t.format == "nam") "NAM" else t.format.uppercase()) + (if (t.gear.isNotEmpty()) " · ${t.gear}" else ""), Modifier.width(110.dp),
                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                    Text(t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(t.creator, Modifier.alpha(0.7f), maxLines = 1)
                                }
                            }
                        }
                        if (st.toneSigned && st.toneMine.isEmpty() && st.tone == null) Text(stringResource(R.string.tone_mine_none), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    // the tone picked at TONE3000, with its maker and licence, and its models when there is more than one to choose from
                    st.tone?.let { tone ->
                        Text(tone.title + (if (tone.creator.isNotEmpty()) "  ·  ${tone.creator}" else "") + (if (tone.license.isNotEmpty()) "  ·  ${tone.license}" else ""),
                            Modifier.padding(top = 10.dp), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("Powered by TONE3000", style = MaterialTheme.typography.labelSmall, modifier = Modifier.alpha(0.7f))
                        if (tone.models.size > 1) LazyColumn(Modifier.fillMaxWidth().height(150.dp)) {
                            itemsIndexed(tone.models) { _, m ->
                                Row(Modifier.fillMaxWidth().clickable(enabled = st.importing.isEmpty()) { model.toneModel(m) }.padding(horizontal = 8.dp, vertical = 9.dp)) {
                                    Text(m.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (m.size.isNotEmpty() && m.size != "null") Text(m.size, Modifier.alpha(0.7f))
                                }
                            }
                        }
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                    }
                    if (st.importing.isNotEmpty()) { Text(stringResource(R.string.importing, st.importing), Modifier.padding(top = 8.dp)); androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp)) }
                    if (st.message.isNotEmpty()) AlertCard(st.message, model::clearMessage, Modifier.padding(top = 8.dp))
                    if (st.irs.isEmpty() && st.importing.isEmpty()) Text(stringResource(R.string.no_irs), Modifier.padding(top = 12.dp).alpha(0.7f))
                    LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp).height(if (st.tone == null && st.toneMine.isEmpty()) 200.dp else 100.dp)) {
                        itemsIndexed(st.irs) { _, ir ->
                            Row(Modifier.fillMaxWidth().combinedClickable(onClick = { model.pickIr(cell, index, ir.slot); picking = null }, onLongClick = { irNaming = ir })
                                .background(if (ir.slot + 1 == now) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 8.dp, vertical = 10.dp)) {
                                Text("%3d".format(ir.slot + 1), Modifier.width(44.dp), fontWeight = FontWeight.Bold)
                                Text(ir.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null; model.clearMessage(); model.clearTone() }) { Text(stringResource(R.string.ok)) } })
    }
    if (controlling >= 0 && block != null) {
        val i = controlling
        val knob = model.catalog.knobs(block.model, block.kind, block.values).getOrNull(i)
        val v = block.values.getOrNull(i)
        val now = st.controllers.firstOrNull { it.cell == st.selected && it.param == i && !it.bypass }
        val lo = knob?.min ?: 0f
        val hi = (knob?.max ?: 1f).let { if (it > lo) it else lo + 1f }
        fun num(m: Mp?, or: Float) = (m as? Mp.F32)?.value ?: (m as? Mp.Int)?.value?.toFloat() ?: or
        var source by remember(i) { mutableStateOf(now?.source ?: 0) }
        var min by remember(i) { mutableStateOf(num(now?.min, lo)) }
        var max by remember(i) { mutableStateOf(num(now?.max, hi)) }
        var cc by remember(i) { mutableStateOf((now?.number?.takeIf { now.source == 8 } ?: 30).toString()) }
        fun end(x: Float): Mp = when (v) { is Mp.Bool -> Mp.Bool(x > (lo + hi) / 2); is Mp.Int -> Mp.Int(Math.round(x).toLong(), v.format); else -> Mp.F32(x) }
        fun said(x: Float) = if (v is Mp.Int) Math.round(x).let { knob?.label(it.toLong()) ?: it.toString() } else reading(knob, x, lo, hi).toString()
        AppDialog(onDismissRequest = { controlling = -1 },
            title = { Text(stringResource(R.string.control_title, knob?.name ?: stringResource(R.string.extra_value, i + 1))) },
            text = {
                Column(Modifier.rolling()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (src in listOf(0) + Preset.SOURCES + 8) FilterChip(selected = source == src, onClick = { source = src },
                            label = { Text(if (src == 0) stringResource(R.string.control_none) else sourceTag(src)) })
                    }
                    Text(stringResource(when (source) { 0 -> R.string.control_none_how; 1, 2 -> R.string.control_exp_how; 9 -> R.string.control_snap_how; 8 -> R.string.control_cc_how; else -> R.string.control_fs_how }),
                        Modifier.padding(top = 8.dp).alpha(0.8f), style = MaterialTheme.typography.bodySmall)
                    if (source == 8) OutlinedTextField(cc, { cc = it.filter(Char::isDigit).take(3) }, Modifier.padding(top = 8.dp), label = { Text("CC #") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    // the two ends the value moves between; an on/off has only its two states
                    if (source != 0 && source != 9 && source != 8 && v !is Mp.Bool) {
                        Row(Modifier.padding(top = 10.dp)) { Text(stringResource(R.string.control_min), Modifier.weight(1f)); Text(said(min)) }
                        Slider(value = min.coerceIn(lo, hi), onValueChange = { min = it }, valueRange = lo..hi)
                        Row { Text(stringResource(R.string.control_max), Modifier.weight(1f)); Text(said(max)) }
                        Slider(value = max.coerceIn(lo, hi), onValueChange = { max = it }, valueRange = lo..hi)
                    }
                }
            },
            confirmButton = { TextButton(enabled = v != null, onClick = {
                if (source == 8) model.setMidiController(st.selected, i, (cc.toIntOrNull() ?: 0).coerceIn(1, 127))
                else if (v is Mp.Bool) model.setController(st.selected, i, source, Mp.Bool(false), Mp.Bool(true))
                else if (source == 9) model.setController(st.selected, i, source, end(lo), end(hi))
                else model.setController(st.selected, i, source, end(min), end(max))
                controlling = -1
            }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { controlling = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (cabMenu) AppDialog(onDismissRequest = { cabMenu = false },
        title = { Text("Cab") },
        text = {
            Column(Modifier.rolling()) {
                TextButton(onClick = { cabMenu = false; onBrowse(-st.selected) }) { Text(stringResource(R.string.cab_other)) }
                TextButton(onClick = { cabMenu = false; part = 0; model.setCab(st.selected, -1) }) { Text(stringResource(R.string.cab_none)) }
            }
        },
        confirmButton = { TextButton(onClick = { cabMenu = false }) { Text(stringResource(R.string.cancel)) } })
    if (inputPick) AppDialog(onDismissRequest = { inputPick = false },
        title = { Text(stringResource(R.string.input)) },
        text = {
            Column(Modifier.rolling()) {
                for ((n, name) in Preset.INPUTS) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { model.setInputSource(n); inputPick = false }, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(selected = st.inputSource == n, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                    Text(name)
                }
            }
        },
        confirmButton = { TextButton(onClick = { inputPick = false }) { Text(stringResource(R.string.cancel)) } })
    if (fsLook >= 0) {
        val fs = fsLook
        val first = st.switches.firstOrNull { it.switch == fs }
        var label by remember(fs) { mutableStateOf(first?.custom.orEmpty()) }
        var colour by remember(fs) { mutableStateOf(first?.colour ?: 0) }
        AppDialog(onDismissRequest = { fsLook = -1 },
            title = { Text(stringResource(R.string.fs_look_title, fs + 1)) },
            text = {
                Column(Modifier.rolling()) {
                    SelectedField(label, { label = it.take(16) }, label = { Text(stringResource(R.string.fs_label)) },
                        supportingText = { Text(stringResource(R.string.fs_label_how, first?.label.orEmpty())) })
                    Colours(colour, model.labels) { colour = it }
                }
            },
            confirmButton = { TextButton(onClick = { model.setSwitchLook(fs, label.trim(), colour); fsLook = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { fsLook = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (snapMenu) {
        val i = st.snapshot
        AppDialog(onDismissRequest = { snapMenu = false },
            title = { Text(st.snapshots.getOrNull(i)?.name?.ifBlank { null } ?: stringResource(R.string.snapshot_n, i + 1)) },
            text = {
                Column(Modifier.rolling()) {
                    TextButton(onClick = { renaming = i; snapMenu = false }) { Text(stringResource(R.string.preset_rename)) }
                    TextButton(onClick = { model.copySnapshot(); snapMenu = false }) { Text(stringResource(R.string.preset_copy)) }
                    Colours(st.snapshots.getOrNull(i)?.colour ?: 0, model.labels) { model.setSnapshotColour(i, it); snapMenu = false }
                    if (st.snapCopied >= 0 && st.snapCopied != i) TextButton(onClick = { model.pasteSnapshot(); snapMenu = false }) {
                        Text(stringResource(R.string.snapshot_paste, st.snapshots.getOrNull(st.snapCopied)?.name?.ifBlank { null } ?: stringResource(R.string.snapshot_n, st.snapCopied + 1)))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { snapMenu = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (switching != 0) {
        val cell = switching
        SwitchDialog(st, model.settingDefs, model.labels, cell, blockRefs(st, model.catalog), onSwitch = { i, momentary -> model.setBypassSwitch(cell, i, momentary) },
            onHeldAs = { model.setBypassCc(cell, it) }, onSetting = model::setSetting, onLook = { fsLook = it }, onPanel = { fsPanel = it }, onDismiss = { switching = 0 })
    }
    if (fsPanel > 0) FootswitchDialog(fsPanel, st, model.settingDefs, model.labels, blockRefs(st, model.catalog), FsActions(model::setCommand, model::setSetting, model::setBypassCc), startHeld = true) { fsPanel = 0 }
    irNaming?.let { ir ->
        var name by remember(ir) { mutableStateOf(ir.name) }
        AppDialog(onDismissRequest = { irNaming = null },
            title = { Text(stringResource(R.string.ir_slot, ir.slot + 1)) },
            text = {
                Column(Modifier.rolling()) {
                    SelectedField(name, { name = it.take(HxViewModel.IR_NAME_MAX) }, label = { Text(stringResource(R.string.name)) },
                        supportingText = { Text("${name.length}/${HxViewModel.IR_NAME_MAX}") })
                    TextButton(onClick = { model.exportIr(ir.slot); irNaming = null }) { Text(stringResource(R.string.ir_export)) }
                    TextButton(onClick = { irPlacing = ir; irNaming = null }) { Text(stringResource(R.string.ir_place)) }
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { if (name.trim() != ir.name) model.renameIr(ir.slot, name.trim()); irNaming = null }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { Row {
                TextButton(onClick = { deleting = ir; irNaming = null }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { irNaming = null }) { Text(stringResource(R.string.cancel)) }
            } })
    }
    irPlacing?.let { ir -> IrPlaceDialog(ir, st.irs, onDo = { to, move -> model.copyIr(ir.slot, to, move); irPlacing = null }, onClose = { irPlacing = null }) }
    deleting?.let { ir ->
        AppDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_ir_title)) },
            text = { Text(stringResource(R.string.delete_ir_text, ir.slot + 1, ir.name)) },
            confirmButton = { TextButton(onClick = { model.deleteIr(ir.slot); deleting = null }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (saving >= 0) SaveDialog(st, onDismiss = { saving = -1 }, onSave = { slot, name -> val from = saving; saving = -1; model.save(slot, name, from) })
    if (clearing) AppDialog(onDismissRequest = { clearing = false },
        title = { Text(stringResource(R.string.clear_blocks_title)) },
        text = { Text(stringResource(R.string.clear_blocks_text)) },
        confirmButton = { TextButton(onClick = { model.clearBlocks(); clearing = false }) { Text(stringResource(R.string.clear_blocks_go)) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.cancel)) } })
    if (removing != 0) AppDialog(onDismissRequest = { removing = 0 },
        title = { Text(stringResource(R.string.remove_title)) },
        confirmButton = { TextButton(onClick = { model.remove(removing); removing = 0 }) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClick = { removing = 0 }) { Text(stringResource(R.string.cancel)) } })
    if (renaming >= 0) {
        var name by remember(renaming) { mutableStateOf(st.snapshots.getOrNull(renaming)?.name ?: "") }
        AppDialog(onDismissRequest = { renaming = -1 },
            title = { Text(stringResource(R.string.rename_snapshot)) },
            text = { SelectedField(name, { name = it.take(10) }, supportingText = { Text("${name.length}/10") }) },
            confirmButton = { TextButton(onClick = { model.renameSnapshot(renaming, name); renaming = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { renaming = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** Where an IR is to be copied or moved: a slot by its number, and what is there said before it is replaced. */
@Composable
internal fun IrPlaceDialog(ir: br.app.hxpad.core.Session.Ir, irs: List<br.app.hxpad.core.Session.Ir>, onDo: (to: Int, move: Boolean) -> Unit, onClose: () -> Unit) {
    var text by remember(ir) { mutableStateOf(((0 until HxViewModel.IR_SLOTS).firstOrNull { n -> irs.none { it.slot == n } }?.plus(1))?.toString().orEmpty()) }
    val to = (text.toIntOrNull() ?: 0) - 1
    val good = to in 0 until HxViewModel.IR_SLOTS && to != ir.slot
    AppDialog(onDismissRequest = onClose,
        title = { Text(stringResource(R.string.ir_place_title, ir.slot + 1)) },
        text = {
            Column(Modifier.rolling()) {
                SelectedField(text, { text = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.ir_place_slot)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                irs.firstOrNull { it.slot == to && good }?.let { Text(stringResource(R.string.ir_place_replaces, it.name), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
                Text(stringResource(R.string.ir_place_how), Modifier.padding(top = 8.dp).alpha(0.8f), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Row {
            TextButton(enabled = good, onClick = { onDo(to, false) }) { Text(stringResource(R.string.ir_copy_go)) }
            TextButton(enabled = good, onClick = { onDo(to, true) }) { Text(stringResource(R.string.ir_move_go)) }
        } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } })
}

/** The DSP's load as it runs: made again on its own as it changes, several times a second. */
@Composable
private fun Measured(of: kotlinx.coroutines.flow.StateFlow<Int>) {
    val load by of.collectAsStateWithLifecycle()
    if (load >= 0) Text(stringResource(R.string.measured, load), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
        color = if (load >= 95) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun endName(end: Int) = when (end) { HxViewModel.IN -> stringResource(R.string.input); HxViewModel.OUT -> stringResource(R.string.output); HxViewModel.SPLIT -> "Split"; else -> "Mixer" }

/** With nothing open: what to tap, and the parts of the chain that are no block, by name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ends(parted: Boolean, onEnd: (Int) -> Unit, /** the names of what was copied elsewhere and goes in here */ paste: List<String> = emptyList(), onPaste: () -> Unit = {}) = Column(Modifier.fillMaxSize().rolling().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally) {
    Text(stringResource(R.string.no_block), textAlign = TextAlign.Center)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onEnd(HxViewModel.IN) }) { Text(stringResource(R.string.input)) }
        if (parted) {
            OutlinedButton(onClick = { onEnd(HxViewModel.SPLIT) }) { Text("Split") }
            OutlinedButton(onClick = { onEnd(HxViewModel.MERGE) }) { Text("Mixer") }
        }
        OutlinedButton(onClick = { onEnd(HxViewModel.OUT) }) { Text(stringResource(R.string.output)) }
    }
    if (paste.isNotEmpty()) androidx.compose.material3.Button(onClick = onPaste) { Text(stringResource(R.string.ends_paste, paste.joinToString(", ")), textAlign = TextAlign.Center) }
    if (!parted) Text(stringResource(R.string.no_split), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Hint(text: String) = Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(text) }

@Composable
private fun SaveDialog(st: UiState, onDismiss: () -> Unit, onSave: (Int, String) -> Unit) {
    var name by remember { mutableStateOf(st.name) }
    var slot by remember { mutableStateOf(st.preset.toString()) }
    val n = slot.toIntOrNull()
    val valid = n != null && n in st.names.indices && name.isNotBlank()
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // On a tablet lying down the keyboard covers the buttons: its own Done saves. Over another preset it only goes away, so
    // that the line saying which one is replaced is read before Save is tapped.
    val done = { if (valid && n == st.preset) onSave(n, name.trim()) else { keyboard?.hide(); Unit } }
    AppDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // side by side, so both are over the keyboard
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SelectedField(name, { name = it.take(16) }, Modifier.weight(1.7f), label = { Text(stringResource(R.string.name)) }, supportingText = { Text("${name.length}/16") }, onDone = done)
                    OutlinedTextField(slot, { slot = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f), label = { Text(stringResource(R.string.slot_short)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { done() }))
                }
                if (n != null && n in st.names.indices && n != st.preset)
                    Text(stringResource(R.string.overwrites, "%03d".format(n), st.names[n]), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(n!!, name.trim()) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** The categories' colours as the HX Stomp lights its footswitches for them. */
fun colour(category: String) = when (category) {
    "amp", "preamp", "cab", "cab_ir_interp", "ir", "impulse" -> Color(0xFFE53935)
    "distortion", "nam" -> Color(0xFFFF8F00)
    "dynamics", "eq" -> Color(0xFFFDD835)
    "modulation" -> Color(0xFF2979FF)
    "delay" -> Color(0xFF2EBD59)
    "reverb" -> Color(0xFFFF6D3A)
    "pitch", "synth" -> Color(0xFFAB47BC)
    "filter", "wah" -> Color(0xFF7E57C2)
    "volume", "fxloop", "send", "return" -> Color(0xFF26C6DA)
    "looper" -> Color(0xFFE0E0E0)
    else -> Color(0xFF90A4AE)
}

/**
 * The signal chain as a drawing of the signal's way: a rail from the input to the output with the blocks sitting on it, and under
 * it the second row (path B), which leaves the first at the split and comes back at the merge when it holds a block.
 *
 * In a window too narrow for eight cells on a line (a phone standing) the same drawing rolls sideways: see [ChainStrip].
 *
 * Where room is short (a phone lying down) a path B that holds nothing is one line under the chain, dashed from the input to the
 * output as its way would go, that opens it; it is whole while a block is being moved, so every free position shows.
 */
@Composable
private fun Chain(st: UiState, catalog: Catalog, window: WindowClass, onEnd: (Int) -> Unit, onDrop: (Int, Int) -> Unit, onHold: (Int) -> Unit = {}, onCell: (Int, Preset.Block?) -> Unit) {
    if (window.compactWidth) return ChainStrip(st, catalog, onEnd, onDrop, onHold, onCell)
    val rail = MaterialTheme.colorScheme.outline
    val usesB = st.blocks.any { it.row == 1 }
    val full = st.blocks.size >= st.maxBlocks
    val folds = window.compactHeight
    var openB by rememberSaveable { mutableStateOf(false) }
    val showB = !folds || usesB || openB || st.moving != 0
    // a block held and dragged: where each cell is on the screen, which one is carried, and how far the finger went
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    val carry = remember { Carry() }
    fun under(): Int = if (carry.cell == 0) 0 else bounds[carry.cell]?.center?.plus(carry.by)?.let { at -> bounds.entries.firstOrNull { it.key != carry.cell && it.value.contains(at) }?.key } ?: 0
    // the cell under the finger, not the finger: the chain is made again when it comes over another one, not at every step
    val over by remember { derivedStateOf { under() } }
    // on a tablet lying down the blocks stand well apart; in less room the gaps are what the lines between the cells need
    val gap = if (window.expandedWidth) 26.dp else 14.dp
    val inner = if (window.expandedWidth) 30.dp else 26.dp       // between the two rows: the split's and the merge's nodes sit there
    val node = if (window.expandedWidth) 30.dp else 26.dp
    val end = 40.dp
    val padX = 8.dp
    val padY = 12.dp
    val foldHeight = 44.dp
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        val width = maxWidth - padX * 2
        val cellWidth = (width - end * 2 - gap * 9) / 8
        val lineHeight = maxOf(cellWidth / 1.15f, end)
        val rowsHeight = if (showB) lineHeight * 2 + inner else lineHeight
        // the middle of the first and of the second row, and the gap before a column (after the last: 8)
        val yA = lineHeight / 2
        val yB = yA + lineHeight + inner
        fun before(column: Int): Dp = end + gap / 2 + (cellWidth + gap) * column
        // where the split leaves the first row and the merge comes back: the gap before the cell of that number (9: after the last)
        val splitCell = st.splitAt.coerceIn(1, 8)
        val mergeCell = st.mergeAt.coerceIn(1, 9)
        val splitX = before(splitCell - 1)
        var mergeX = before(if (mergeCell == 1) 0 else mergeCell - 1)
        if (mergeX < splitX + 52.dp) mergeX = splitX + 52.dp      // room for the two names side by side

        Column(Modifier.fillMaxWidth().padding(horizontal = padX, vertical = padY).drawBehind {
            val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx()))
            val turn = (if (window.expandedWidth) 14.dp else 8.dp).toPx()
            fun at(x: Dp, y: Dp) = Offset(x.toPx(), y.toPx())
            val faint = rail.copy(alpha = 0.3f)
            drawPath(route(listOf(at(end / 2, yA), Offset(size.width - (end / 2).toPx(), yA.toPx())), turn), rail, style = stroke)
            when {
                // folded to its one line under the chain: from the input, along that line, to the output
                !showB -> {
                    val y = rowsHeight + foldHeight / 2
                    drawPath(route(listOf(at(end / 2, yA), at(end / 2, y), at(width - end / 2, y), at(width - end / 2, yA)), turn), faint, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
                }
                // open and holding nothing: its whole way, dashed
                !usesB -> drawPath(route(listOf(at(end / 2, yA), at(end / 2, yB), at(width - end / 2, yB), at(width - end / 2, yA)), turn), faint,
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
                else -> {
                    // down from the first row at the split, along the second, and up again at the merge
                    drawPath(route(listOf(at(splitX, yA), at(splitX, yB), at(mergeX, yB), at(mergeX, yA)), turn), rail, style = stroke)
                    // the second row's cells outside that stretch stay on a faint rail: nothing flows there
                    val dim = rail.copy(alpha = 0.25f)
                    if (splitX > end + gap) drawLine(dim, at(end, yB), at(splitX, yB), 3.dp.toPx(), StrokeCap.Round)
                    if (mergeX < width - end - gap) drawLine(dim, at(mergeX, yB), at(width - end, yB), 3.dp.toPx(), StrokeCap.Round)
                }
            }
        }) {
            @Composable
            fun Line(row: Int, cells: List<Int>) = Row(Modifier.fillMaxWidth().height(lineHeight), verticalAlignment = Alignment.CenterVertically) {
                End(if (row == 0) "IN" else "", rail, st.end == HxViewModel.IN) { onEnd(HxViewModel.IN) }
                Row(Modifier.weight(1f).padding(horizontal = gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (cell in cells) {
                        val block = st.blocks.firstOrNull { it.row == row && it.cell == cell }
                        val carried = carry.cell == cell
                        Cell(block, catalog, selected = st.selected == cell, moving = st.moving == cell,
                            target = (st.moving != 0 || carry.cell != 0) && block == null, aim = over == cell && block == null,
                            full = full, modifier = Modifier.weight(1f).zIndex(if (carried) 1f else 0f)
                                .onGloballyPositioned { bounds[cell] = it.boundsInRoot() }
                                .graphicsLayer { if (carried) lifted(carry.by) }
                                .then(if (block == null) Modifier else Modifier.carries(cell, carry, ::under, onDrop)), onHold = { onHold(cell) }) { onCell(cell, block) }
                    }
                }
                End(if (row == 0) "OUT" else "", rail, st.end == HxViewModel.OUT) { onEnd(HxViewModel.OUT) }
            }
            Line(0, Preset.ROW_A)
            if (showB) { Spacer(Modifier.height(inner)); Line(1, Preset.ROW_B) }
            // path B folded: the line that opens it, on its dashed way
            if (!showB) PathB(false, foldHeight) { openB = true }
            // opened by hand and still holding nothing: the way to fold it again
            else if (folds && !usesB && openB && st.moving == 0) PathB(true, foldHeight) { openB = false }
        }
        // the split and the merge themselves, each on its own junction between the rows: a tap opens its values
        if (usesB && st.split != null && st.merge != null) {
            Junctions(st, rail, padX + splitX, padX + mergeX, padY + (yA + yB) / 2, touch = 44.dp, node = node, letter = 11.sp, named = true, onEnd = onEnd)
        }
    }
}

/** A line through [points] with its corners rounded, each by [radius] or by what the shorter of its two sides allows. */
internal fun route(points: List<Offset>, radius: Float) = Path().apply {
    moveTo(points.first().x, points.first().y)
    for (i in 1 until points.lastIndex) {
        val corner = points[i]
        val back = points[i - 1] - corner
        val on = points[i + 1] - corner
        val r = minOf(radius, back.getDistance() / 2, on.getDistance() / 2)
        if (r <= 0f) { lineTo(corner.x, corner.y); continue }
        val from = corner + back / back.getDistance() * r
        val to = corner + on / on.getDistance() * r
        lineTo(from.x, from.y)
        quadraticTo(corner.x, corner.y, to.x, to.y)
    }
    lineTo(points.last().x, points.last().y)
}

/** The input and the output: the two ends of the rail, each opening its own values. */
@Composable
internal fun End(label: String, colour: Color, selected: Boolean, size: Dp = 40.dp, text: TextUnit = 10.sp, inset: Dp = 0.dp, onClick: () -> Unit) = Box(Modifier.size(size), contentAlignment = Alignment.Center) {
    val disc = Modifier.clip(CircleShape)
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
        .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else colour, CircleShape)
    // with an [inset] the circle is drawn smaller than what takes the finger
    val touch = if (inset == 0.dp) disc.clickable(onClick = onClick) else Modifier.clip(CircleShape).clickable(onClick = onClick).padding(inset).then(disc)
    if (label.isNotEmpty()) Box(Modifier.size(size).then(touch), contentAlignment = Alignment.Center) { Text(label, fontSize = text, fontWeight = FontWeight.Bold, maxLines = 1) }
}

@Composable
internal fun Cell(block: Preset.Block?, catalog: Catalog, selected: Boolean, moving: Boolean, target: Boolean, full: Boolean, modifier: Modifier, aim: Boolean = false, onHold: () -> Unit = {}, onClick: () -> Unit) {
    val m = block?.let { catalog[it.model] }
    val shape = RoundedCornerShape(12.dp)
    if (block == null) {
        // a free cell is a bead on the rail; while a block is moving, the places it may go to light up. Held, it takes the copied block
        Box(modifier.aspectRatio(1.15f).clip(shape).combinedClickable(onClick = onClick, onLongClick = onHold), contentAlignment = Alignment.Center) {
            val c = if (target) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            // with every block the preset may hold in place, a free cell is a plain point of the rail: nothing to add there
            if (full && !target) Box(Modifier.size(8.dp).clip(CircleShape).background(c.copy(alpha = 0.6f)))
            else Box(Modifier.size(if (aim) 48.dp else if (target) 34.dp else 22.dp).clip(CircleShape).background(if (aim) c.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainerLowest).border(2.dp, c, CircleShape),
                contentAlignment = Alignment.Center) { Text("+", fontSize = if (target) 18.sp else 12.sp, lineHeight = 12.sp, color = c) }
        }
        return
    }
    val tint = colour(m?.category ?: "")
    val lit = block.on
    Column(
        modifier.aspectRatio(1.15f)
            .shadow(if (selected) 10.dp else 2.dp, shape, ambientColor = tint, spotColor = tint)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer)))
            .border(if (selected || moving) 2.dp else 1.dp, if (selected || moving) tint else tint.copy(alpha = 0.35f), shape)
            .alpha(if (moving) 0.5f else 1f)
            .clickable(onClick = onClick),
    ) {
        // the category's colour as a lit strip, dark when the block is off: on and off read at a glance
        Box(Modifier.fillMaxWidth().height(7.dp).background(if (lit) tint else tint.copy(alpha = 0.18f)))
        Column(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Glyph(m?.category ?: "", tint.copy(alpha = if (lit) 1f else 0.4f), Modifier.weight(1f).aspectRatio(1f))
            WholeWords(m?.name ?: "#${block.model}", MaterialTheme.colorScheme.onSurface.copy(alpha = if (lit) 1f else 0.45f))
        }
    }
}

/**
 * A block's name under its drawing, on up to two lines. A word longer than the cell is wide is written smaller rather than cut
 * in two ("Transisto" over "r Tape"); at the smallest size it ends in "…".
 */
@Composable
private fun WholeWords(text: String, color: Color) {
    var size by remember(text) { mutableStateOf(11f) }
    Text(text, fontSize = size.sp, lineHeight = (size + 1).sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = color, fontWeight = FontWeight.SemiBold,
        onTextLayout = { r ->
            val cutWord = (0 until r.lineCount - 1).any { line -> r.getLineEnd(line).let { it in 1 until text.length && !text[it - 1].isWhitespace() && !text[it].isWhitespace() } }
            if ((cutWord || r.hasVisualOverflow) && size > 8f) size -= 0.5f
        })
}

private const val NAME_MAX = 16
/** From this width undo and save sit on the name's line of a top bar of two; in less they go to the second. */
private val TOP_TOOLS_UP = 480.dp
/** From this width the top bar is one line; in less, the levels and the DSP go to a second. */
private val TOP_ONE_LINE = 720.dp
private const val NAM_MODEL = 555
/** The twelve colours a footswitch or a snapshot takes, the first the unit's own choice. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Colours(now: Int, labels: Labels, onPick: (Int) -> Unit) = FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for ((i, name) in Preset.COLOURS.withIndex()) FilterChip(selected = now == i, onClick = { onPick(i) }, label = { Text(labels(name)) },
        leadingIcon = if (i in 1..10) ({ Box(Modifier.size(12.dp).clip(CircleShape).background(LED[i])) }) else null)
}
private val LED = listOf(Color.Transparent, Color.White, Color(0xFFE53935), Color(0xFFEF6C00), Color(0xFFFFA726), Color(0xFFFDD835), Color(0xFF43A047),
    Color(0xFF26C6DA), Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFFEC407A), Color.Transparent)

/** Where along the first row the split leaves or the merge comes back: one step to either side. */
@Composable
private fun Place(at: Int, range: IntRange, onMove: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    TextButton(enabled = at > range.first, onClick = { onMove(at - 1) }) { Text("◀") }
    Text(stringResource(R.string.place_at, at), style = MaterialTheme.typography.labelLarge)
    TextButton(enabled = at < range.last, onClick = { onMove(at + 1) }) { Text("▶") }
}

/** A controller source as the screen names it. */
private fun sourceTag(source: Int) = when (source) { 1 -> "EXP 1"; 2 -> "EXP 2"; in 3..7 -> "FS${source - 2}"; 9 -> "SNAP"; 8 -> "MIDI CC"; else -> "#$source" }
private val SPLITS = listOf(257, 256, 258, 563)        // Y, A/B, crossover, dynamic
private const val INPUT_MODEL = 516
private const val OUTPUT_MODEL = 517

/** Which of a model's values pick a User IR slot, and the kind of file each takes: NAM A2 Lite's Model, an IR block's IR Select. */
private fun slotValues(model: Int, m: Catalog.Model?): Map<Int, String> = when {
    model == NAM_MODEL && m?.symbol?.contains("NAM") == true -> m.knobs.indexOfFirst { it.name == "Model" }?.takeIf { it >= 0 }?.let { mapOf(it to "nam") } ?: emptyMap()
    m?.category == "ir" -> m.knobs.withIndex().filter { it.value.name.startsWith("IR Select") }.associate { it.index to "wav" }
    else -> emptyMap()
}

/** A float as the unit's screen would round it: 0..1 knobs as 0.0..10.0, the others as they are. */
fun shown(v: Float, lo: Float, hi: Float): String =
    if (lo == 0f && hi == 1f) String.format(Locale.ROOT, "%.1f", v * 10) else String.format(Locale.ROOT, if (hi - lo >= 1000) "%.0f" else if (hi - lo >= 20) "%.1f" else "%.2f", v)

/** What is being read from the unit or written to it, preset by preset, over whatever screen is open. */
@Composable
private fun ProgressDialog(st: UiState) {
    val (done, of) = st.backup ?: return
    AppDialog(onDismissRequest = {}, confirmButton = {},
        title = { Text(stringResource(if (st.listing) R.string.setlist_running else if (st.reordering) R.string.move_running else if (st.restoring) R.string.restore_running else R.string.backup_running)) },
        text = { Column { Text(stringResource(R.string.backup_progress, done, of)); androidx.compose.material3.LinearProgressIndicator(progress = { if (of == 0) 0f else done / of.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) } })
}

@Composable
fun PresetList(st: UiState, onPick: (Int) -> Unit, onClose: () -> Unit, onCopy: (Int) -> Unit = {}, onPaste: (Int) -> Unit = {}, onRename: (Int, String) -> Unit = { _, _ -> }, onExport: (Int) -> Unit = {}, onExportHlx: (Int) -> Unit = {},
               onCarry: (Int) -> Unit = {}, onMove: (to: Int, swap: Boolean) -> Unit = { _, _ -> }) {
    ProgressDialog(st)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (st.preset - 3).coerceAtLeast(0))
    var held by remember { mutableStateOf(-1) }           // the row whose small menu is open
    var pasting by remember { mutableStateOf(-1) }        // the row waiting for the paste to be confirmed
    var renaming by remember { mutableStateOf(-1) }       // the row whose name is being written
    var placing by remember { mutableStateOf(-1) }        // the row the carried preset was put on
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(stringResource(R.string.presets), onClose)
        // what is being moved, and that a tap puts it down
        if (st.carried >= 0) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.move_carrying, st.carried, st.names.getOrNull(st.carried).orEmpty()), Modifier.weight(1f))
            TextButton(onClick = { onCarry(-1) }) { Text(stringResource(R.string.cancel)) }
        }
        // what is copied, and how to paste it: said for as long as it waits
        if (st.copied >= 0) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.preset_copied, st.copied, st.names.getOrNull(st.copied).orEmpty()), Modifier.weight(1f))
            TextButton(onClick = { onCopy(-1) }) { Text(stringResource(R.string.cancel)) }
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            itemsIndexed(st.names) { i, name ->
                Row(Modifier.fillMaxWidth().combinedClickable(onClick = { if (st.carried < 0) onPick(i) else if (st.carried == i) onCarry(-1) else placing = i }, onLongClick = { if (st.carried < 0) held = i })
                    .background(when (i) { st.carried -> MaterialTheme.colorScheme.tertiaryContainer; st.copied -> MaterialTheme.colorScheme.secondaryContainer; st.preset -> MaterialTheme.colorScheme.primaryContainer; else -> Color.Transparent })
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("%03d".format(i), Modifier.width(56.dp), fontWeight = FontWeight.Bold)
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (held >= 0) {
        val i = held
        ActionMenu("%03d  %s".format(i, st.names.getOrNull(i).orEmpty()), buildList {
            add(PanelAction(stringResource(R.string.preset_copy)) { onCopy(i) })
            add(PanelAction(stringResource(R.string.preset_move)) { onCarry(i) })
            add(PanelAction(stringResource(R.string.preset_rename)) { renaming = i })
            add(PanelAction(stringResource(R.string.preset_export)) { onExport(i) })
            add(PanelAction(stringResource(R.string.preset_export_hlx)) { onExportHlx(i) })
            if (st.copied >= 0 && st.copied != i) add(PanelAction(stringResource(R.string.preset_paste, st.copied, st.names.getOrNull(st.copied).orEmpty())) { pasting = i })
        }) { held = -1 }
    }
    if (renaming >= 0) {
        val i = renaming
        var name by remember(i) { mutableStateOf(st.names.getOrNull(i).orEmpty()) }
        AppDialog(onDismissRequest = { renaming = -1 },
            title = { Text(stringResource(R.string.rename_preset)) },
            text = { SelectedField(name, { name = it.take(NAME_MAX) }, supportingText = { Text("${name.length}/$NAME_MAX") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onRename(i, name.trim()); renaming = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { renaming = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (placing >= 0 && st.carried >= 0) {
        val i = placing
        fun go(swap: Boolean) { placing = -1; onMove(i, swap) }
        AppDialog(onDismissRequest = { placing = -1 },
            title = { Text(stringResource(R.string.move_title, st.names.getOrNull(st.carried).orEmpty(), i)) },
            text = { Text(stringResource(R.string.move_text, i, st.names.getOrNull(i).orEmpty()) + if (st.modified) "\n\n" + stringResource(R.string.preset_paste_edits, st.name) else "", Modifier.rolling()) },
            confirmButton = { TextButton(onClick = { go(false) }) { Text(stringResource(R.string.move_go)) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { placing = -1 }) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { go(true) }) { Text(stringResource(R.string.move_swap)) }
                }
            })
    }
    if (pasting >= 0) {
        val i = pasting
        AppDialog(onDismissRequest = { pasting = -1 },
            title = { Text(stringResource(R.string.preset_paste_title)) },
            text = { Text(stringResource(R.string.preset_paste_text, i, st.names.getOrNull(i).orEmpty(), st.copied, st.names.getOrNull(st.copied).orEmpty()) +
                if (st.modified) "\n\n" + stringResource(R.string.preset_paste_edits, st.name) else "") },
            confirmButton = { TextButton(onClick = { onPaste(i); pasting = -1; onClose() }) { Text(stringResource(R.string.preset_paste_go)) } },
            dismissButton = { TextButton(onClick = { pasting = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}
