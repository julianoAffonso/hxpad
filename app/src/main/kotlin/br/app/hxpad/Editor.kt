package br.app.hxpad

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import java.util.Locale

@Composable
fun Editor(st: UiState, model: HxViewModel, onPresets: () -> Unit, onBrowse: (Int) -> Unit, onSettings: () -> Unit, onHolds: () -> Unit = {}, onCommands: () -> Unit = {}, onAbout: () -> Unit, onMeters: () -> Unit, onBackup: () -> Unit, onPickFile: () -> Unit, onTone: (String) -> Unit) {
    val levels by model.meter.levels.collectAsStateWithLifecycle()
    val narrow = LocalConfiguration.current.screenWidthDp < 600      // the chain wraps, four cells a line
    // a phone lying down is short: a block's values take the chain's place while they show
    val short = LocalConfiguration.current.screenHeightDp < 480
    val editing = st.selected != 0 || st.end != 0
    if (short && editing) BackHandler { if (st.end != 0) model.selectEnd(st.end) else model.select(st.selected) }
    var saving by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(0) }
    var renaming by remember { mutableStateOf(-1) }
    var naming by remember { mutableStateOf(false) }
    var undoing by remember { mutableStateOf(false) }
    // the block's value whose list of IRs or captures is open: its cell, its index and the kind of file it takes
    var picking by remember { mutableStateOf<Triple<Int, Int, String>?>(null) }
    var deleting by remember { mutableStateOf<br.app.hxpad.core.Session.Ir?>(null) }
    var controlling by remember(st.selected) { mutableStateOf(-1) }      // the value whose controller is being chosen
    var part by remember(st.selected) { mutableStateOf(0) }             // which half of an amp with its cab shows: 0 the first
    var cabMenu by remember { mutableStateOf(false) }
    var inputPick by remember { mutableStateOf(false) }
    var fsLook by remember { mutableStateOf(-1) }         // the footswitch whose name and colour are being set
    var snapMenu by remember { mutableStateOf(false) }    // the selected snapshot's small menu
    var switching by remember { mutableStateOf(0) }       // the cell whose footswitch is being chosen
    var irNaming by remember { mutableStateOf<br.app.hxpad.core.Session.Ir?>(null) }
    // the copied block, the selected block's small menu, and the cell a paste was asked for (0 none)
    val clip by model.clip.collectAsStateWithLifecycle()
    val defaults by model.blockPrefs.defaults.collectAsStateWithLifecycle()
    var blockMenu by remember(st.selected) { mutableStateOf(false) }
    var pasteAt by remember { mutableStateOf(0) }
    val clipName = clip?.let { model.catalog[it.model]?.name ?: "#${it.model}" }
    // the values are locked until asked for: a finger that scrolls them must not turn them
    var locked by rememberSaveable { mutableStateOf(true) }
    val undoText = stringResource(R.string.undo)
    val prevText = stringResource(R.string.previous_preset)
    val nextText = stringResource(R.string.next_preset)
    val count = st.names.size
    val saveText = stringResource(R.string.save)

    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // the preset before and the one after, each in its place on a side of the name; the name itself opens the whole list
        val arrow = if (count > 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = count > 1) { model.changePreset((st.preset - 1 + count) % count) }
            .semantics { contentDescription = prevText }, contentAlignment = Alignment.Center) { ActionIcon("prev", arrow, Modifier.size(22.dp)) }
        // a tap opens the list; held, the name can be written again. A name longer than its place rolls by
        Row(Modifier.width(250.dp).combinedClickable(onClick = onPresets, onLongClick = { naming = true }).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("%03d".format(st.preset), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text(st.name.take(NAME_MAX), Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Text("▾", Modifier.padding(start = 4.dp).alpha(0.7f), style = MaterialTheme.typography.titleLarge)      // it opens the list
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = count > 1) { model.changePreset((st.preset + 1) % count) }
            .semantics { contentDescription = nextText }, contentAlignment = Alignment.Center) { ActionIcon("next", arrow, Modifier.size(22.dp)) }
        Spacer(Modifier.weight(1f))
        LevelStrip(st, levels, model::setVolume, model::setVolumeControls, onMeters, Modifier.padding(horizontal = 8.dp))
        // both, one under the other: what the unit counts for the preset (it admits a block by this) and what the DSP
        // measures as it runs, when the firmware tells it
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.counted_short, st.dsp / 100), style = MaterialTheme.typography.labelLarge,
                color = if (st.dsp > 9500) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (st.load >= 0) Text(stringResource(R.string.measured, st.load), style = MaterialTheme.typography.labelLarge,
                color = if (st.load >= 95) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.width(8.dp))
        val tint = if (st.modified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        // taking the edits back and saving them: both alive only while the preset has edits
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = st.modified) { undoing = true }.semantics { contentDescription = undoText }, contentAlignment = Alignment.Center) {
            ActionIcon("undo", tint, Modifier.size(24.dp))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = st.modified) { saving = true }.semantics { contentDescription = saveText }, contentAlignment = Alignment.Center) {
            ActionIcon("save", tint, Modifier.size(24.dp))
        }
        Box {
            TextButton(onClick = { menu = true }) { Text("⋮", fontSize = 22.sp) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Command Center") }, onClick = { menu = false; onCommands() })
                DropdownMenuItem(text = { Text(stringResource(R.string.preset_import)) }, onClick = { menu = false; model.askOpen() })
                DropdownMenuItem(text = { Text(stringResource(R.string.settings)) }, onClick = { menu = false; onSettings() })
                DropdownMenuItem(text = { Text(stringResource(R.string.save_as)) }, onClick = { menu = false; saving = true })
                DropdownMenuItem(text = { Text(stringResource(R.string.backup)) }, onClick = { menu = false; onBackup() })
                DropdownMenuItem(text = { Text(stringResource(R.string.about)) }, onClick = { menu = false; onAbout() })
            }
        }
    }
    if (st.snapshots.isNotEmpty() && !(short && editing)) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        st.snapshots.forEachIndexed { i, snap ->
            FilterChip(selected = i == st.snapshot, onClick = { if (i == st.snapshot) snapMenu = true else model.recallSnapshot(i) },
                label = { Text(snap.name.ifBlank { stringResource(R.string.snapshot_n, i + 1) }) })
        }
    }
    HorizontalDivider()
    if (!(short && editing)) Chain(st, model.catalog, if (narrow) 4 else 8, onEnd = model::selectEnd, onDrop = model::drop,
        onHold = { cell -> if (clip != null && st.moving == 0) pasteAt = cell }) { cell, block ->
        when {
            st.moving != 0 -> if (block == null) model.moveTo(cell) else model.startMove(st.moving)
            block != null -> model.select(cell)
            st.blocks.size < st.maxBlocks -> onBrowse(cell)      // a full preset takes no more: its free cells are only places to move to
            else -> {}
        }
    }
    if (st.message.isNotEmpty()) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).clickable { model.clearMessage() }.padding(12.dp)) {
        Text(stringResource(R.string.refused, st.message), color = MaterialTheme.colorScheme.onErrorContainer)
    }
    if (clipName != null && !(short && editing)) ClipBanner(clipName, model::forgetClip)
    HorizontalDivider()
    val block = st.blocks.firstOrNull { HxViewModel.cell(it) == st.selected }
    when {
        st.moving != 0 -> Hint(stringResource(R.string.move_hint))
        st.end == HxViewModel.IN -> Knobs(stringResource(R.string.input), null, st.input.take(3), model.catalog[INPUT_MODEL]?.knobs ?: emptyList(), {},
            { i, v -> model.setEndValue(HxViewModel.IN, i, v) }, locked = locked, onLock = { locked = it }) {
            OutlinedButton(onClick = { inputPick = true }) { Text(stringResource(R.string.input_from, Preset.INPUTS[st.inputSource] ?: "#${st.inputSource}")) }
        }
        st.end == HxViewModel.OUT -> Knobs(stringResource(R.string.output), null, st.output.take(2), model.catalog[OUTPUT_MODEL]?.knobs ?: emptyList(), {},
            { i, v -> model.setEndValue(HxViewModel.OUT, i, v) }, locked = locked, onLock = { locked = it }) {}
        st.end == HxViewModel.SPLIT && st.split != null -> {
            val m = model.catalog[st.split.model]
            // the last value is the split's own off switch, which the unit's screen does not show either
            Knobs("Split  ·  " + (m?.name ?: "#${st.split.model}"), null, st.split.values.dropLast(1), m?.knobs ?: emptyList(), {},
                { i, v -> model.setEndValue(HxViewModel.SPLIT, i, v) }, key = 1000 + st.split.model, locked = locked, onLock = { locked = it }) {
                Place(st.splitAt, 0..minOf(8, st.mergeAt)) { model.setRoutingPosition(HxViewModel.SPLIT, it) }
                for (id in SPLITS) if (id != st.split.model) OutlinedButton(onClick = { model.setSplitModel(id) }) { Text(model.catalog[id]?.name ?: "#$id") }
            }
        }
        st.end == HxViewModel.MERGE && st.merge != null -> {
            val m = model.catalog[st.merge.model]
            Knobs(m?.name ?: "Mixer", null, st.merge.values, m?.knobs ?: emptyList(), {},
                { i, v -> model.setEndValue(HxViewModel.MERGE, i, v) }, key = 2000, locked = locked, onLock = { locked = it }) {
                Place(st.mergeAt, maxOf(1, st.splitAt)..9) { model.setRoutingPosition(HxViewModel.MERGE, it) }
            }
        }
        block == null -> Hint(stringResource(R.string.no_block))
        else -> Knobs(model.catalog[if (part == 1 && block.secondModel >= 0) block.secondModel else block.model]?.name ?: "#${block.model}", block.on,
            if (part == 1 && block.secondModel >= 0) block.second else block.values,
            model.catalog[if (part == 1 && block.secondModel >= 0) block.secondModel else block.model]?.knobs ?: emptyList(),
            onOn = { model.setOn(st.selected, it) },
            onValue = { i, v -> if (part == 1 && block.secondModel >= 0) model.setSecondValue(st.selected, i, v) else model.setValue(st.selected, i, v) },
            key = st.selected * 2 + part, locked = locked, onLock = { locked = it },
            slots = if (part == 1) emptyMap() else slotValues(block.model, model.catalog[block.model]), irs = st.irs,
            onSlot = { i, kind -> model.loadIrs(); model.importInto(st.selected, i, kind); model.toneOpen(kind); picking = Triple(st.selected, i, kind) },
            controls = if (part == 1) emptyMap() else st.controllers.filter { it.cell == st.selected && !it.bypass }.associate { it.param to sourceTag(it.source) },
            onControl = if (part == 1) null else ({ controlling = it })) {
            // an amp takes a cab, a cab a second one: the pair is one block, each half with its own values
            val family = model.catalog[block.model]?.category
            if (family == "amp" || family == "cab" || family == "cab_ir_interp") {
                if (block.secondModel >= 0) {
                    OutlinedButton(onClick = { part = 1 - part }) { Text(if (part == 0) (model.catalog[block.secondModel]?.name ?: "Cab") + "  ▸" else "◂  " + (model.catalog[block.model]?.name ?: "Amp")) }
                    OutlinedButton(onClick = { cabMenu = true }) { Text("Cab…") }
                } else OutlinedButton(onClick = { onBrowse(-st.selected) }) { Text(stringResource(R.string.add_cab)) }
            }
            // the footswitch that turns this block on and off in this preset
            val fs = st.switches.firstOrNull { it.kind == 1 && it.cell == st.selected }
            val heldAs = st.controllers.firstOrNull { it.bypass && it.source == 8 && it.cell == st.selected && it.number in 20..24 }?.number
            OutlinedButton(onClick = { switching = st.selected; model.loadSettings() }) {
                Text((if (fs == null) stringResource(R.string.fs_none_short) else "FS${fs.switch + 1}") + (if (heldAs != null) "  ·  FS${heldAs - 14}" else ""))
            }
            OutlinedButton(onClick = { onBrowse(st.selected) }) { Text(stringResource(R.string.model)) }
            OutlinedButton(onClick = { model.startMove(st.selected) }) { Text(stringResource(R.string.move)) }
            OutlinedButton(onClick = { removing = st.selected }) { Text(stringResource(R.string.remove)) }
            // copy, paste over, and this model's starting values
            val moreText = stringResource(R.string.block_more)
            OutlinedButton(onClick = { blockMenu = true }, modifier = Modifier.semantics { contentDescription = moreText }) { Text("⋯") }
        }
    }
    if (blockMenu && block != null) {
        // the half that shows (an amp, or its cab) is the one whose starting values are kept
        val shownModel = if (part == 1 && block.secondModel >= 0) block.secondModel else block.model
        val m = model.catalog[shownModel]
        BlockMenu(title = model.catalog[block.model]?.name ?: "#${block.model}", model = m?.name ?: "#$shownModel", copied = clipName,
            canDefault = !m?.symbol.isNullOrEmpty(), hasDefault = m != null && m.symbol in defaults,
            onCopy = { model.copyBlock(st.selected) }, onPaste = { pasteAt = st.selected },
            onSaveDefault = { model.saveDefault(st.selected, part) }, onClearDefault = { model.clearDefault(shownModel) }, onDismiss = { blockMenu = false })
    }
    if (pasteAt != 0 && clipName != null) {
        val target = st.blocks.firstOrNull { HxViewModel.cell(it) == pasteAt }
        PasteDialog(copied = clipName, replaced = target?.let { model.catalog[it.model]?.name ?: "#${it.model}" },
            full = st.blocks.size >= st.maxBlocks, onPaste = { model.pasteBlock(pasteAt) }, onDismiss = { pasteAt = 0 })
    }

    st.backup?.let { (done, of) ->
        AlertDialog(onDismissRequest = {}, confirmButton = {},
            title = { Text(stringResource(if (st.restoring) R.string.restore_running else R.string.backup_running)) },
            text = { Column { Text(stringResource(R.string.backup_progress, done, of)); androidx.compose.material3.LinearProgressIndicator(progress = { if (of == 0) 0f else done / of.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) } })
    }
    if (st.backupResult.isNotEmpty()) AlertDialog(onDismissRequest = { model.clearBackupResult() },
        title = { Text(stringResource(R.string.backup)) },
        text = { Text(if (st.backupResult == "ok") stringResource(R.string.backup_done) else stringResource(R.string.backup_failed, st.backupResult)) },
        confirmButton = { TextButton(onClick = { model.clearBackupResult() }) { Text(stringResource(R.string.ok)) } })
    if (naming) {
        var name by remember { mutableStateOf(st.name) }
        AlertDialog(onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.rename_preset)) },
            text = { SelectedField(name, { name = it.take(NAME_MAX) }, supportingText = { Text("${name.length}/$NAME_MAX") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { model.renamePreset(name.trim()); naming = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (undoing) AlertDialog(onDismissRequest = { undoing = false },
        title = { Text(stringResource(R.string.undo_title)) },
        text = { Text(stringResource(R.string.undo_text)) },
        confirmButton = { TextButton(onClick = { undoing = false; model.selectPreset(st.preset) }) { Text(stringResource(R.string.undo)) } },
        dismissButton = { TextButton(onClick = { undoing = false }) { Text(stringResource(R.string.cancel)) } })
    if (st.pendingPreset >= 0) AlertDialog(onDismissRequest = { model.answerPending(null) },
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
        val now = st.blocks.firstOrNull { HxViewModel.cell(it) == cell }?.values?.getOrNull(index).let { (it as? Mp.F32)?.value?.toInt() ?: (it as? Mp.Int)?.value?.toInt() ?: 0 }
        AlertDialog(onDismissRequest = { picking = null },
            title = { Text(stringResource(if (kind == "nam") R.string.captures else R.string.irs)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
                    if (st.message.isNotEmpty()) Text(st.message, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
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
        val knob = model.catalog[block.model]?.knobs?.getOrNull(i)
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
        fun said(x: Float) = if (v is Mp.Int) Math.round(x).toString() else shown(x, lo, hi)
        AlertDialog(onDismissRequest = { controlling = -1 },
            title = { Text(stringResource(R.string.control_title, knob?.name ?: stringResource(R.string.extra_value, i + 1))) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
    if (cabMenu) AlertDialog(onDismissRequest = { cabMenu = false },
        title = { Text("Cab") },
        text = {
            Column {
                TextButton(onClick = { cabMenu = false; onBrowse(-st.selected) }) { Text(stringResource(R.string.cab_other)) }
                TextButton(onClick = { cabMenu = false; part = 0; model.setCab(st.selected, -1) }) { Text(stringResource(R.string.cab_none)) }
            }
        },
        confirmButton = { TextButton(onClick = { cabMenu = false }) { Text(stringResource(R.string.cancel)) } })
    if (inputPick) AlertDialog(onDismissRequest = { inputPick = false },
        title = { Text(stringResource(R.string.input)) },
        text = {
            Column {
                for ((n, name) in Preset.INPUTS) Row(Modifier.fillMaxWidth().clickable { model.setInputSource(n); inputPick = false }, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(selected = st.inputSource == n, onClick = null, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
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
        AlertDialog(onDismissRequest = { fsLook = -1 },
            title = { Text(stringResource(R.string.fs_look_title, fs + 1)) },
            text = {
                Column {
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
        AlertDialog(onDismissRequest = { snapMenu = false },
            title = { Text(st.snapshots.getOrNull(i)?.name?.ifBlank { null } ?: stringResource(R.string.snapshot_n, i + 1)) },
            text = {
                Column {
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
        val now = st.switches.firstOrNull { it.kind == 1 && it.cell == cell }
        var momentary by remember(cell) { mutableStateOf(now?.momentary ?: false) }
        AlertDialog(onDismissRequest = { switching = 0 },
            title = { Text(stringResource(R.string.fs_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (i in -1..4) {
                        // what else the footswitch already does here, so the choice is made knowing it
                        val others = st.switches.filter { it.switch == i && !(it.kind == 1 && it.cell == cell) }.joinToString(", ") { it.custom.ifEmpty { it.label } }
                        Row(Modifier.fillMaxWidth().clickable { model.setBypassSwitch(cell, i, momentary && i >= 0); switching = 0 }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = (now?.switch ?: -1) == i, onClick = null, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                            Text(if (i < 0) stringResource(R.string.fs_none) else "FS${i + 1}", fontWeight = FontWeight.Bold)
                            if (others.isNotEmpty()) Text("  ·  $others", Modifier.alpha(0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (i >= 3) Text("  " + stringResource(R.string.fs_external), Modifier.alpha(0.6f), style = MaterialTheme.typography.bodySmall)
                            if (i >= 0 && st.switches.any { it.switch == i }) Text("  ✎", Modifier.clip(CircleShape).clickable { fsLook = i; switching = 0 }.padding(horizontal = 8.dp, vertical = 2.dp),
                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                            // what the firmware does when this footswitch is held: one choice for the whole unit, shown here to be seen together
                            if (i >= 0) model.settingDefs.firstOrNull { it.id == 210 + i }?.let { d ->
                                val v = st.settings[d.id]?.long?.toInt()
                                val label = d.options.firstOrNull { it.first == v }?.second
                                if (label != null) { Spacer(Modifier.weight(1f)); Text(stringResource(R.string.fs_held, model.labels(label)), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().clickable { momentary = !momentary }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = momentary, onCheckedChange = null, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        Text(stringResource(R.string.fs_momentary))
                    }
                    // held, a footswitch acts as one of FS6..FS10, which this firmware presses through MIDI CC 20..24
                    if (st.writesOwnSettings) {
                        Text(stringResource(R.string.fs_hold_block), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val held = st.controllers.firstOrNull { it.bypass && it.source == 8 && it.cell == cell }?.number ?: 0
                            for (n in listOf(0, 6, 7, 8, 9, 10)) {
                                // which footswitch, held, acts as this one on this unit
                                val by = (1..5).filter { k -> model.settingDefs.firstOrNull { it.id == 209 + k }?.options?.firstOrNull { o -> o.first == st.settings[209 + k]?.long?.toInt() }?.second == "FS$n" }
                                FilterChip(selected = if (n == 0) held !in 20..24 else held == 14 + n, onClick = { model.setBypassCc(cell, if (n == 0) 0 else 14 + n); switching = 0 },
                                    label = { Text(if (n == 0) stringResource(R.string.control_none) else "FS$n" + (if (by.isNotEmpty()) "  (" + by.joinToString(", ") { "FS$it" } + ")" else "")) })
                            }
                        }
                    }
                    if (st.writesOwnSettings) TextButton(onClick = { switching = 0; onHolds() }) { Text(stringResource(R.string.fs_holds)) }
                }
            },
            confirmButton = { TextButton(onClick = { switching = 0 }) { Text(stringResource(R.string.cancel)) } })
    }
    irNaming?.let { ir ->
        var name by remember(ir) { mutableStateOf(ir.name) }
        AlertDialog(onDismissRequest = { irNaming = null },
            title = { Text(stringResource(R.string.ir_slot, ir.slot + 1)) },
            text = { SelectedField(name, { name = it.take(HxViewModel.IR_NAME_MAX) }, label = { Text(stringResource(R.string.name)) },
                supportingText = { Text("${name.length}/${HxViewModel.IR_NAME_MAX}") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { if (name.trim() != ir.name) model.renameIr(ir.slot, name.trim()); irNaming = null }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { Row {
                TextButton(onClick = { deleting = ir; irNaming = null }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { irNaming = null }) { Text(stringResource(R.string.cancel)) }
            } })
    }
    deleting?.let { ir ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_ir_title)) },
            text = { Text(stringResource(R.string.delete_ir_text, ir.slot + 1, ir.name)) },
            confirmButton = { TextButton(onClick = { model.deleteIr(ir.slot); deleting = null }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (saving) SaveDialog(st, onDismiss = { saving = false }, onSave = { slot, name -> saving = false; model.save(slot, name) })
    if (removing != 0) AlertDialog(onDismissRequest = { removing = 0 },
        title = { Text(stringResource(R.string.remove_title)) },
        confirmButton = { TextButton(onClick = { model.remove(removing); removing = 0 }) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClick = { removing = 0 }) { Text(stringResource(R.string.cancel)) } })
    if (renaming >= 0) {
        var name by remember(renaming) { mutableStateOf(st.snapshots.getOrNull(renaming)?.name ?: "") }
        AlertDialog(onDismissRequest = { renaming = -1 },
            title = { Text(stringResource(R.string.rename_snapshot)) },
            text = { SelectedField(name, { name = it.take(10) }, supportingText = { Text("${name.length}/10") }) },
            confirmButton = { TextButton(onClick = { model.renameSnapshot(renaming, name); renaming = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { renaming = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun Hint(text: String) = Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(text) }

@Composable
private fun SaveDialog(st: UiState, onDismiss: () -> Unit, onSave: (Int, String) -> Unit) {
    var name by remember { mutableStateOf(st.name) }
    var slot by remember { mutableStateOf(st.preset.toString()) }
    val n = slot.toIntOrNull()
    val valid = n != null && n in st.names.indices && name.isNotBlank()
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SelectedField(name, { name = it.take(16) }, label = { Text(stringResource(R.string.name)) }, supportingText = { Text("${name.length}/16") })
                OutlinedTextField(slot, { slot = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.slot)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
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
 * it the second row, which leaves the first at the split and comes back at the merge when it holds a block.
 */
@Composable
private fun Chain(st: UiState, catalog: Catalog, perLine: Int, onEnd: (Int) -> Unit, onDrop: (Int, Int) -> Unit, onHold: (Int) -> Unit = {}, onCell: (Int, Preset.Block?) -> Unit) {
    val rail = MaterialTheme.colorScheme.outline
    val usesB = st.blocks.any { it.row == 1 }
    val whole = perLine >= 8
    val full = st.blocks.size >= st.maxBlocks
    // a block held and dragged: where each cell is on the screen, which one is carried, and how far the finger went
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    var dragged by remember { mutableStateOf(0) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    fun under(): Int = bounds[dragged]?.center?.plus(drag)?.let { at -> bounds.entries.firstOrNull { it.value.contains(at) }?.key } ?: 0
    val over = if (dragged != 0) under() else 0
    var inner by remember { mutableStateOf(IntSize.Zero) }
    // with the whole chain on one line the blocks stand apart, so the split's and the merge's lines and nodes have room between them
    val cellGap = if (whole) 26.dp else 6.dp
    val rowGap = if (whole) 30.dp else 10.dp
    val density = LocalDensity.current
    // where the split leaves the first row and the merge comes back: the gap before the cell of that number (9: after the last)
    fun junction(p: Int, width: Float): Float = with(density) {
        val gapX = cellGap.toPx(); val left = 40.dp.toPx() + gapX
        val cellW = (width - 2 * left - 7 * gapX) / 8
        left + (p.coerceIn(1, 9) - 1) * (cellW + gapX) - gapX / 2
    }
    Box {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 8.dp, vertical = 12.dp)
        .onSizeChanged { inner = it }
        .drawBehind {
            if (!whole) return@drawBehind
            // both rows are equally tall: each rail runs through its row's middle, where the free cells' points are
            val gap = rowGap.toPx()                // this is drawn inside the padding: the height is the two rows and their gap
            val h = (size.height - gap) / 2
            val ya = h / 2
            val yb = h + gap + h / 2
            val w = 3.dp.toPx()
            val end = 40.dp.toPx()
            drawLine(rail, Offset(end / 2, ya), Offset(size.width - end / 2, ya), w, StrokeCap.Round)
            val dim = rail.copy(alpha = if (usesB) 1f else 0.3f)
            val path = Path()
            if (!usesB) path.apply {
                moveTo(end, ya); cubicTo(end, yb, end, yb, end * 1.9f, yb)
                lineTo(size.width - end * 1.9f, yb)
                cubicTo(size.width - end, yb, size.width - end, yb, size.width - end, ya)
            } else {
                // a plain elbow down from the first row at the split, along the second row, and up again at the merge
                val xs = junction(st.splitAt, size.width)
                val xm = junction(st.mergeAt, size.width).coerceAtLeast(xs + 40.dp.toPx())
                val r = 14.dp.toPx()
                path.apply {
                    moveTo(xs, ya); lineTo(xs, yb - r); quadraticBezierTo(xs, yb, xs + r, yb)
                    lineTo(xm - r, yb); quadraticBezierTo(xm, yb, xm, yb - r); lineTo(xm, ya)
                }
                // the second row's cells outside that stretch stay on a faint rail: nothing flows there
                val faint = rail.copy(alpha = 0.25f)
                drawLine(faint, Offset(end, yb), Offset(xs, yb), w, StrokeCap.Round)
                drawLine(faint, Offset(xm, yb), Offset(size.width - end, yb), w, StrokeCap.Round)
            }
            drawPath(path, dim, style = Stroke(w, cap = StrokeCap.Round,
                pathEffect = if (usesB) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx()))))
        },
        verticalArrangement = Arrangement.spacedBy(rowGap)) {
        for ((row, cells) in listOf(Preset.ROW_A, Preset.ROW_B).withIndex()) {
            val lines = cells.chunked(perLine)
            // wrapped (a phone): each line has its own rail, the second row's dashed while it holds nothing
            if (!whole && row == 1) Text("B", Modifier.padding(start = 6.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = rail)
            for ((n, line) in lines.withIndex()) Row(Modifier.fillMaxWidth().drawBehind {
                if (whole) return@drawBehind
                val dim = rail.copy(alpha = if (row == 0 || usesB) 1f else 0.3f)
                drawLine(dim, Offset(20.dp.toPx(), size.height / 2), Offset(size.width - 20.dp.toPx(), size.height / 2), 3.dp.toPx(), StrokeCap.Round,
                    pathEffect = if (row == 0 || usesB) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx())))
            }, verticalAlignment = Alignment.CenterVertically) {
                End(if (row == 0 && n == 0) "IN" else "", rail, st.end == HxViewModel.IN) { onEnd(HxViewModel.IN) }
                Row(Modifier.weight(1f).padding(horizontal = cellGap), horizontalArrangement = Arrangement.spacedBy(cellGap)) {
                    for (cell in line) {
                        val block = st.blocks.firstOrNull { it.row == row && HxViewModel.cell(it) == cell }
                        val carried = dragged == cell
                        Cell(block, catalog, selected = st.selected == cell, moving = st.moving == cell,
                            target = (st.moving != 0 || dragged != 0) && block == null, aim = over == cell && block == null && dragged != 0,
                            full = full, modifier = Modifier.weight(1f).zIndex(if (carried) 1f else 0f)
                                .onGloballyPositioned { bounds[cell] = it.boundsInRoot() }
                                .graphicsLayer { if (carried) { translationX = drag.x; translationY = drag.y; scaleX = 1.08f; scaleY = 1.08f; alpha = 0.9f } }
                                .then(if (block == null) Modifier else Modifier.pointerInput(cell) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { dragged = cell; drag = Offset.Zero },
                                        onDrag = { change, by -> change.consume(); drag += by },
                                        onDragEnd = { val to = under(); val from = dragged; dragged = 0; drag = Offset.Zero; if (to != 0 && to != from) onDrop(from, to) },
                                        onDragCancel = { dragged = 0; drag = Offset.Zero })
                                }), onHold = { onHold(cell) }) { onCell(cell, block) }
                    }
                }
                End(if (row == 0 && n == lines.lastIndex) "OUT" else "", rail, st.end == HxViewModel.OUT) { onEnd(HxViewModel.OUT) }
            }
        }
    }
    // the split and the merge themselves, each on its own junction between the rows: a tap opens its values
    if (usesB && whole && inner != IntSize.Zero && st.split != null && st.merge != null) {
        val (padX, padY, half) = with(density) { listOf(8.dp.toPx(), 12.dp.toPx(), 15.dp.toPx()) }
        val y = padY + inner.height / 2f                       // midway between the two rows (the size is the rows' own, inside the padding)
        val w = inner.width.toFloat()
        val xs = junction(st.splitAt, w)
        val xm = junction(st.mergeAt, w).coerceAtLeast(xs + with(density) { 40.dp.toPx() })
        for ((x, label, end) in listOf(Triple(xs, "S", HxViewModel.SPLIT), Triple(xm, "M", HxViewModel.MERGE))) {
            val on = st.end == end
            Box(Modifier.offset { IntOffset((padX + x - half).toInt(), (y - half).toInt()) }.size(30.dp).clip(CircleShape)
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(2.dp, if (on) MaterialTheme.colorScheme.primary else rail, CircleShape).clickable { onEnd(end) },
                contentAlignment = Alignment.Center) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
    }
    }
}

/** The input and the output: the two ends of the rail, each opening its own values. */
@Composable
private fun End(label: String, colour: Color, selected: Boolean, onClick: () -> Unit) = Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
    if (label.isNotEmpty()) Box(Modifier.size(40.dp).clip(CircleShape)
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
        .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else colour, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) { Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
}

@Composable
private fun Cell(block: Preset.Block?, catalog: Catalog, selected: Boolean, moving: Boolean, target: Boolean, full: Boolean, modifier: Modifier, aim: Boolean = false, onHold: () -> Unit = {}, onClick: () -> Unit) {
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
            Text(m?.name ?: "#${block.model}", fontSize = 11.sp, lineHeight = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (lit) 1f else 0.45f), fontWeight = FontWeight.SemiBold)
        }
    }
}

private const val NAME_MAX = 16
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

/** The values of a block, or of an end of the chain: a name, a switch when it can be bypassed, its actions, and one control a value. */
@Composable
private fun Knobs(title: String, on: Boolean?, values: List<Mp>, knobs: List<Catalog.Knob>, onOn: (Boolean) -> Unit, onValue: (Int, Mp) -> Unit,
                  key: Int = 0, locked: Boolean = false, onLock: (Boolean) -> Unit = {}, slots: Map<Int, String> = emptyMap(), irs: List<br.app.hxpad.core.Session.Ir> = emptyList(),
                  onSlot: (Int, String) -> Unit = { _, _ -> }, controls: Map<Int, String> = emptyMap(), onControl: ((Int) -> Unit)? = null, actions: @Composable RowScope.() -> Unit) {
    // a value's name, with what moves it (a pedal, a footswitch, the snapshots) beside it; a tap on it opens that choice
    @Composable
    fun RowScope.Label(i: Int, name: String) = Row(Modifier.weight(1f).then(if (onControl != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable { onControl(i) } else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        controls[i]?.let {
            Text(it, Modifier.padding(start = 8.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
    // the value being typed in: its index
    var typing by remember(key, title) { mutableStateOf(-1) }
    val list = rememberLazyGridState()
    LaunchedEffect(key, title) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        val narrow = LocalConfiguration.current.screenWidthDp < 600
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!narrow) actions()
            val lockText = stringResource(if (locked) R.string.unlock_values else R.string.lock_values)
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (locked) Color.Transparent else MaterialTheme.colorScheme.primaryContainer)
                .clickable { onLock(!locked) }.semantics { contentDescription = lockText }, contentAlignment = Alignment.Center) {
                ActionIcon(if (locked) "locked" else "unlocked", if (locked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) else MaterialTheme.colorScheme.primary, Modifier.size(24.dp))
            }
            if (on != null) Switch(checked = on, onCheckedChange = onOn)
        }
        if (narrow) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        // lying down the screen is wide: the values sit side by side, as many columns as fit
        LazyVerticalGrid(GridCells.Adaptive(280.dp), Modifier.fillMaxSize(), state = list) {
            gridItemsIndexed(values) { i, v ->
                val knob = knobs.getOrNull(i)
                val name = knob?.name ?: stringResource(R.string.extra_value, i + 1)
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    val kind = slots[i]
                    // a value that picks a User IR slot shows what the slot holds and opens the list, with the imports
                    if (kind != null) {
                        val n = (v as? Mp.F32)?.value?.toInt() ?: (v as? Mp.Int)?.value?.toInt() ?: 0
                        Text(name)
                        OutlinedButton(onClick = { onSlot(i, kind) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text("$n  ·  " + (irs.firstOrNull { it.slot + 1 == n }?.name ?: "…"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else when (v) {
                        is Mp.Bool -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Label(i, name)
                            Switch(checked = v.value, enabled = !locked, onCheckedChange = { onValue(i, Mp.Bool(it)) })
                        }
                        is Mp.F32 -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 1f).let { if (it > lo) it else lo + 1f }
                            Row(verticalAlignment = Alignment.CenterVertically) { Label(i, name); Exact(shown(v.value, lo, hi), !locked) { typing = i } }
                            Slider(value = v.value.coerceIn(lo, hi), enabled = !locked, onValueChange = { onValue(i, Mp.F32(it)) }, valueRange = lo..hi)
                        }
                        is Mp.Int -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 127f).let { if (it > lo) it else lo + 1f }
                            Row(verticalAlignment = Alignment.CenterVertically) { Label(i, name); Exact(v.value.toString(), !locked) { typing = i } }
                            Slider(value = v.value.toFloat().coerceIn(lo, hi), enabled = !locked, onValueChange = { onValue(i, Mp.Int(Math.round(it).toLong(), v.format)) },
                                valueRange = lo..hi, steps = (hi - lo).toInt().minus(1).coerceIn(0, 200))
                        }
                        else -> Text("$name: $v")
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
        AlertDialog(onDismissRequest = { typing = -1 },
            title = { Text(knob?.name ?: stringResource(R.string.extra_value, typing + 1)) },
            text = { SelectedField(text, { text = it.take(12) }, supportingText = { Text(range) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) },
            confirmButton = { TextButton(enabled = typed != null, onClick = {
                val x = (if (tenths) typed!! / 10f else typed!!).coerceIn(lo, hi)
                onValue(typing, if (v is Mp.Int) Mp.Int(Math.round(x).toLong(), v.format) else Mp.F32(x)); typing = -1
            }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { typing = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** A value's text: with the values unlocked, a tap on it opens the exact entry. */
@Composable
private fun Exact(text: String, enabled: Boolean, onClick: () -> Unit) =
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = enabled, onClick = onClick)
        .background(if (enabled) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent).padding(horizontal = 8.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.8f))

/** Which of a model's values pick a User IR slot, and the kind of file each takes: NAM A2 Lite's Model, an IR block's IR Select. */
private fun slotValues(model: Int, m: Catalog.Model?): Map<Int, String> = when {
    model == NAM_MODEL -> m?.knobs?.indexOfFirst { it.name == "Model" }?.takeIf { it >= 0 }?.let { mapOf(it to "nam") } ?: emptyMap()
    m?.category == "ir" -> m.knobs.withIndex().filter { it.value.name.startsWith("IR Select") }.associate { it.index to "wav" }
    else -> emptyMap()
}

/** A float as the unit's screen would round it: 0..1 knobs as 0.0..10.0, the others as they are. */
fun shown(v: Float, lo: Float, hi: Float): String =
    if (lo == 0f && hi == 1f) String.format(Locale.ROOT, "%.1f", v * 10) else String.format(Locale.ROOT, if (hi - lo >= 1000) "%.0f" else if (hi - lo >= 20) "%.1f" else "%.2f", v)

@Composable
fun PresetList(st: UiState, onPick: (Int) -> Unit, onClose: () -> Unit, onCopy: (Int) -> Unit = {}, onPaste: (Int) -> Unit = {}, onRename: (Int, String) -> Unit = { _, _ -> }, onExport: (Int) -> Unit = {}, onExportHlx: (Int) -> Unit = {}) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (st.preset - 3).coerceAtLeast(0))
    var held by remember { mutableStateOf(-1) }           // the row whose small menu is open
    var pasting by remember { mutableStateOf(-1) }        // the row waiting for the paste to be confirmed
    var renaming by remember { mutableStateOf(-1) }       // the row whose name is being written
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.presets), style = MaterialTheme.typography.headlineSmall)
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
                Row(Modifier.fillMaxWidth().combinedClickable(onClick = { onPick(i) }, onLongClick = { held = i })
                    .background(when (i) { st.copied -> MaterialTheme.colorScheme.secondaryContainer; st.preset -> MaterialTheme.colorScheme.primaryContainer; else -> Color.Transparent })
                    .padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("%03d".format(i), Modifier.width(56.dp), fontWeight = FontWeight.Bold)
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (held >= 0) {
        val i = held
        AlertDialog(onDismissRequest = { held = -1 },
            title = { Text("%03d  %s".format(i, st.names.getOrNull(i).orEmpty())) },
            text = {
                Column {
                    TextButton(onClick = { onCopy(i); held = -1 }) { Text(stringResource(R.string.preset_copy)) }
                    TextButton(onClick = { renaming = i; held = -1 }) { Text(stringResource(R.string.preset_rename)) }
                    TextButton(onClick = { onExport(i); held = -1 }) { Text(stringResource(R.string.preset_export)) }
                    TextButton(onClick = { onExportHlx(i); held = -1 }) { Text(stringResource(R.string.preset_export_hlx)) }
                    if (st.copied >= 0 && st.copied != i) TextButton(onClick = { pasting = i; held = -1 }) {
                        Text(stringResource(R.string.preset_paste, st.copied, st.names.getOrNull(st.copied).orEmpty()))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { held = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (renaming >= 0) {
        val i = renaming
        var name by remember(i) { mutableStateOf(st.names.getOrNull(i).orEmpty()) }
        AlertDialog(onDismissRequest = { renaming = -1 },
            title = { Text(stringResource(R.string.rename_preset)) },
            text = { SelectedField(name, { name = it.take(NAME_MAX) }, supportingText = { Text("${name.length}/$NAME_MAX") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onRename(i, name.trim()); renaming = -1 }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { renaming = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (pasting >= 0) {
        val i = pasting
        AlertDialog(onDismissRequest = { pasting = -1 },
            title = { Text(stringResource(R.string.preset_paste_title)) },
            text = { Text(stringResource(R.string.preset_paste_text, i, st.names.getOrNull(i).orEmpty(), st.copied, st.names.getOrNull(st.copied).orEmpty()) +
                if (st.modified) "\n\n" + stringResource(R.string.preset_paste_edits, st.name) else "") },
            confirmButton = { TextButton(onClick = { onPaste(i); pasting = -1; onClose() }) { Text(stringResource(R.string.preset_paste_go)) } },
            dismissButton = { TextButton(onClick = { pasting = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}
