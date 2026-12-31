package br.app.hxpad

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.stringResource
import java.util.Locale
import kotlinx.coroutines.flow.first

@Composable
fun Editor(st: UiState, model: HxViewModel, onPresets: () -> Unit, onBrowse: (Int) -> Unit, onSettings: () -> Unit, onHolds: (Int, Boolean) -> Unit = { _, _ -> }, onCommands: () -> Unit = {}, onAbout: () -> Unit, onMeters: () -> Unit, onBackup: () -> Unit, onPickFile: () -> Unit, onTone: (String) -> Unit,
           /** what was kept of what was replaced or erased */ onKept: () -> Unit = {},
           /** "Match volumes"; null: not on this device */ onEqualize: (() -> Unit)? = null,
           /** on a computer: opens the remote control */ onRemote: (() -> Unit)? = null,
           /** and the AI assistant's window */ onAssistant: (() -> Unit)? = null,
           /** the list of presets is over it, and says itself what is going on */ covered: Boolean = false,
           /** a list stands over it: back closes that, and not what is behind */ behind: Boolean = false) {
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
    if (alone && !behind) BackHandler(onBack = back)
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
    var teaching by remember { mutableStateOf(false) }    // the names read from the user's firmware file
    if (teaching) LearnDialog(st, model) { teaching = false }
    // the block's value whose list of IRs or captures is open: its cell, its index and the kind of file it takes
    var picking by remember(st.preset) { mutableStateOf<Triple<Int, Int, String>?>(null) }
    var pickingTones by remember { mutableStateOf(false) }      // opened again for a tone that came back: at TONE3000's side
    st.pickAgain?.let { p -> LaunchedEffect(p) { pickingTones = p.tones; picking = Triple(p.cell, p.index, p.kind); if (!p.tones) model.toneOpen(p.kind); model.pickedAgain() } }
    var deleting by remember { mutableStateOf<br.app.hxpad.core.Session.Ir?>(null) }
    var controlling by remember(st.preset, st.selected, st.end) { mutableStateOf(-1) }      // the value whose controller is being chosen
    var part by remember(st.preset, st.selected) { mutableStateOf(0) }             // which half of an amp with its cab shows: 0 the first
    var cabMenu by remember(st.preset) { mutableStateOf(false) }
    var inputPick by remember(st.preset) { mutableStateOf(false) }
    var makingSnaps by remember(st.preset) { mutableStateOf(false) }    // asked before snapshots 4 to 6, or 7 to 9, are made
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
    val app = br.app.hxpad.platform.LocalResources.current
    var choosing by remember(st.preset, st.selected, st.end) { mutableStateOf(false) }       // the list of values one is picked from to be controlled
    var splitPick by remember(st.preset) { mutableStateOf(false) }
    var rowsPick by remember(st.preset) { mutableStateOf(false) }
    var sendPick by remember(st.preset) { mutableStateOf(false) }
    var routing by remember(st.preset) { mutableStateOf(false) }
    val routingText = stringResource(R.string.routing)
    val openRouting = { routing = true; model.readRoutes(); model.loadSettings() }
    val modeText = stringResource(R.string.split_mode)
    val moveText = stringResource(R.string.move)
    val fsNone = stringResource(R.string.fs_none_short)
    val holds = remember(st.settings, st.controllers, st.switches, st.commands, st.writesOwnSettings) { Holds(model.settingDefs, st) }
    var heldAsk by remember(st.preset) { mutableStateOf<Asked?>(null) }
    // what moves a block's values, or those of the input, the output, the split and the mixer: a tag under each
    fun tags(cell: Int) = st.controllers.filter { it.cell == cell && !it.bypass && it.part == 0 }.associate { it.param to ((if (it.source == 8) holds.heldBy(it.number)?.let { n -> app.getString(R.string.held_tag, n) } else null) ?: sourceTag(it.source)) }
    // the same buttons as a block's, in the same order, each doing what it does there
    // with nothing in the preset, its routing is what the input's panel is looked at for: that action stands first
    fun routingFirst(end: Int) = end == HxViewModel.IN && st.blocks.isEmpty()
    fun endActions(end: Int, name: String, model1: PanelAction? = null) = listOfNotNull(
        if (routingFirst(end)) PanelAction(routingText, keep = 6, onClick = openRouting) else null,
        PanelAction(tags(HxViewModel.endCell(end)).values.distinct().joinToString(" · ").ifEmpty { fsNone }, keep = 4) { choosing = true },
        model1,
        // first into "⋯" where the line is short (it is in the top menu too): the others stay as they were
        if (routingFirst(end)) null else PanelAction(routingText, keep = 1, onClick = openRouting),
        // a mixer that is not drawn, because each path has its own end, has no place to be moved to
        if (end == HxViewModel.SPLIT || end == HxViewModel.MERGE && st.ownEnds == null) PanelAction(moveText, keep = 5) { model.startMove(HxViewModel.endCell(end)) } else null,
        PanelAction(copyText, keep = 2) { model.copyEnd(end); model.tell(app.getString(R.string.end_copied, name)) },
        if (end in endNews) PanelAction(pasteText, keep = 3) { model.pasteEnds(setOf(end)) } else null)
    val defaults by model.blockPrefs.defaults.collectAsStateWithLifecycle()
    var pasteAt by remember(st.preset) { mutableStateOf(0) }
    val clipName = clip?.let { model.catalog[it.model]?.name ?: "#${it.model}" }
    val undoText = stringResource(R.string.undo)
    // the snapshots' line, shown or put away by the camera in the top bar: kept as last chosen
    val screenPrefs = br.app.hxpad.platform.LocalContext.current.let { c -> remember { c.kept("screen") } }
    // the values are locked until asked for, where a finger that scrolls them must not turn them; a mouse has its wheel, so on a
    // computer they are open, or as last left (issue 31)
    var locked by rememberSaveable { mutableStateOf(br.app.hxpad.platform.FINGER_SCROLLS || screenPrefs.getBoolean("locked", false)) }
    val lockedText = stringResource(R.string.values_locked)
    val lock = { on: Boolean -> locked = on; if (!br.app.hxpad.platform.FINGER_SCROLLS) screenPrefs.edit().putBoolean("locked", on).apply() }
    val sayLocked = remember(lockedText) { { model.tell(lockedText) } }
    var snapsShown by remember { mutableStateOf(screenPrefs.getBoolean("snapshots", true)) }
    val snapsText = stringResource(if (snapsShown) R.string.snapshots_hide else R.string.snapshots_show)
    val cameraInBar = window.width >= TOP_TOOLS_UP
    val redoText = stringResource(R.string.redo)
    val prevText = stringResource(R.string.previous_preset)
    val nextText = stringResource(R.string.next_preset)
    val count = st.names.size
    val saveText = stringResource(R.string.save)
    val menuText = stringResource(R.string.menu)

    // the preset before and the one after, each in its place on a side of the name; the name itself opens the whole list
    val arrow = if (count > 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    @Composable
    fun Step(kind: String, text: String, by: Int) = Named(text) { Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = count > 1) { model.stepPreset(by) }
        .semantics { contentDescription = text }, contentAlignment = Alignment.Center) { ActionIcon(kind, arrow, Modifier.size(22.dp)) } }
    // a tap opens the list; held, the name can be written again. A name longer than its place is written smaller, down to a
    // size still read at arm's length, and past that it ends in "…": never cut through a letter. The number keeps its size
    @Composable
    fun Name(modifier: Modifier) = Row(modifier.rightClick { naming = st.preset }.combinedClickable(onClick = onPresets, onLongClick = { naming = st.preset }).padding(horizontal = 4.dp, vertical = 6.dp),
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
            color = if (st.dsp > st.runs.dspLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Measured(model.load)
    }
    // a step back and forward again, and saving: the first two alive while there is a step, the last while the preset has edits
    @Composable
    fun Edits() {
        // they are of the preset that is here: with another on its way there is nothing of it to change or save
        val here = st.target < 0
        val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        val on = MaterialTheme.colorScheme.primary
        // on a phone standing the line has no room for a fourth button: there the menu has it
        if (st.snapshots.isNotEmpty() && cameraInBar) Named(snapsText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable { snapsShown = !snapsShown; screenPrefs.edit().putBoolean("snapshots", snapsShown).apply() }
            .semantics { contentDescription = snapsText }, contentAlignment = Alignment.Center) {
            ActionIcon("snaps", if (snapsShown) on else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), Modifier.size(24.dp))
        } }
        Named(undoText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = here && st.canUndo) { model.undo() }.semantics { contentDescription = undoText }, contentAlignment = Alignment.Center) {
            ActionIcon("undo", if (here && st.canUndo) on else off, Modifier.size(24.dp))
        } }
        Named(redoText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = here && st.canRedo) { model.redo() }.semantics { contentDescription = redoText }, contentAlignment = Alignment.Center) {
            ActionIcon("redo", if (here && st.canRedo) on else off, Modifier.size(24.dp))
        } }
        Named(saveText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = here && st.modified) { saving = st.preset }.semantics { contentDescription = saveText }, contentAlignment = Alignment.Center) {
            ActionIcon("save", if (here && st.modified) on else off, Modifier.size(24.dp))
        } }
    }
    @Composable
    fun Menu() = Box {
        Named(menuText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable { menu = true }.semantics { contentDescription = menuText }, contentAlignment = Alignment.Center) {
            Text("⋮", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
        } }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            @Composable
            fun Item(text: String, enabled: Boolean = true, under: String = "", onClick: () -> Unit) = DropdownMenuItem(enabled = enabled, onClick = { menu = false; onClick() },
                text = { if (under.isEmpty()) Text(text) else Column { Text(text); Text(under, Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall) } })
            // what the HX Stomp itself has, from the preset that is open to the whole unit, and then what is only this app's
            // where the three groups one under the other are taller than a wide window (a tablet lying down), they stand side by side: none out of sight
            val aside = window.expandedWidth && window.height < 900.dp
            @Composable
            fun ThePreset() {
                MenuGroup(stringResource(R.string.menu_preset), first = true)
                Item(routingText) { openRouting() }
                Item(stringResource(R.string.cmd_menu), under = "Command Center") { onCommands() }
                Item(stringResource(R.string.tempo_menu)) { timing = true }
                Item(stringResource(R.string.save_as)) { saving = st.preset }
                Item(stringResource(R.string.discard_menu), enabled = st.modified) { undoing = true }
                Item(stringResource(R.string.clear_blocks), enabled = st.blocks.isNotEmpty()) { clearing = true }
            }
            @Composable
            fun TheUnit() {
                MenuGroup("HX Stomp", first = aside)
                Item(stringResource(R.string.settings)) { onSettings() }
                Item(stringResource(R.string.preset_import)) { model.askOpen() }
                Item(stringResource(R.string.setlist_export)) { model.exportSetlist() }
                Item(stringResource(R.string.bundle_export)) { model.exportSetlist(bundle = true) }
                Item(stringResource(R.string.backup)) { onBackup() }
                Item(stringResource(R.string.kept_title)) { onKept() }
            }
            @Composable
            fun TheApp() {
                MenuGroup("HXpad", first = aside)
                if (onEqualize != null) Item(stringResource(R.string.eq_title)) { onEqualize() }
                if (st.snapshots.isNotEmpty() && !cameraInBar) Item(snapsText) { snapsShown = !snapsShown; screenPrefs.edit().putBoolean("snapshots", snapsShown).apply() }
                if (onRemote != null) Item(stringResource(R.string.remote_control)) { onRemote() }
                if (onAssistant != null) Item(stringResource(R.string.assistant)) { onAssistant() }
                Item(stringResource(R.string.learn_menu)) { teaching = true }
                Item(stringResource(R.string.about)) { onAbout() }
            }
            if (aside) Row {
                Column(Modifier.width(IntrinsicSize.Max)) { ThePreset() }
                Column(Modifier.width(IntrinsicSize.Max)) { TheUnit() }
                Column(Modifier.width(IntrinsicSize.Max)) { TheApp() }
            } else { ThePreset(); TheUnit(); TheApp() }
        }
    }
    // the keyboard's own keys for them, while the preset is what is on the screen and its buttons can be reached
    Shortcuts.Here(!behind && !menu) {
        val free = st.target < 0 && !st.busy && st.backup == null
        Shortcuts.Set(save = if (free && st.modified) ({ saving = st.preset }) else null, undo = if (free && st.canUndo) model::undo else null, redo = if (free && st.canRedo) model::redo else null)
    }
    // in the middle of the width while they fit it; when they do not, the line is dragged, with the one that plays always in sight
    @Composable
    fun Snapshots(modifier: Modifier) = BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val (brief, fits) = snapshotShort(st, maxWidth)
        val whole = (1..9).map { stringResource(R.string.snapshot_n, it) }
        val chips = (0..8).filter { st.snapshotName(it) != null } + listOfNotNull(st.snapsToMake?.let { MAKE })
        @Composable
        fun Chip(i: Int) = if (i == MAKE) st.snapsToMake?.let { first ->
            // the firmware can give this preset three more
            val what = stringResource(R.string.snapshots_make, first + 1, first + 3)
            FilterChip(modifier = Modifier.semantics { contentDescription = what }, selected = false, onClick = { makingSnaps = true }, label = { Text("+ ${first + 1}–${first + 3}") })
        } ?: Unit
        else FilterChip(selected = i == st.snapshot, onClick = { if (i == st.snapshot) snapMenu = true else model.recallSnapshot(i) }, label = {
            val said = snapshotLabel(st.snapshotName(i).orEmpty(), i, brief)
            // a number alone is said whole to who does not see it
            Text(said, if (said == "${i + 1}") Modifier.semantics { contentDescription = whole[i] } else Modifier)
        })
        if (fits) Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { for (i in chips) Chip(i) }
        else SnapshotsLine(chips, chips.indexOf(st.snapshot), st.preset) { Chip(it) }
    }
    val snapshotsInBar = short && window.width < TOP_ONE_LINE && window.width >= TOP_TOOLS_UP && st.snapshots.isNotEmpty() && snapsShown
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
    // the block whose actions the mouse's right button asked for
    var blockMenu by remember(st.preset) { mutableStateOf(0) }
    val block = st.blocks.firstOrNull { it.cell == st.selected }
    // from here down is the preset itself: while another one is on its way, what is still here is the one that was left
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
    if (st.snapshots.isNotEmpty() && !alone && !snapshotsInBar && snapsShown) Snapshots(Modifier.fillMaxWidth())
    HorizontalDivider()
    if (!alone) Chain(st, model.catalog, window, onEnd = model::selectEnd, onPlace = model::setRoutingPosition, onDrop = model::drop,
        onHold = { cell -> if (clip != null && st.moving == 0) pasteAt = cell },
        onMenu = { cell -> if (st.moving == 0) { if (st.selected != cell) model.select(cell); blockMenu = cell } }) { cell, block ->
        when {
            st.moving != 0 -> if (block == null && st.movesBlock) model.moveTo(cell) else model.startMove(st.moving)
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
        alone -> ({ Named(backText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = back).semantics { contentDescription = backText }, contentAlignment = Alignment.Center) {
            ActionIcon("prev", MaterialTheme.colorScheme.primary, Modifier.size(22.dp)) } } })
        narrow -> ({ Named(aloneText) { Box(Modifier.size(44.dp).clip(CircleShape).clickable { focus = true }.semantics { contentDescription = aloneText }, contentAlignment = Alignment.Center) {
            ActionIcon("prev", MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), Modifier.size(20.dp).rotate(90f)) } } })
        else -> null
    }
    // a finger still on a knob is let go when another preset, another block or another model takes the place of what it was turning
    key(st.preset, st.selected, st.end, part, block?.let { if (part == 1) it.secondModel else it.model }) {
        when {
            st.moving != 0 -> Hint(if (st.movesBlock) stringResource(R.string.move_hint) else stringResource(R.string.move_end_hint, if (st.moving == Preset.SPLIT) "Split" else "Mixer"))
            st.end == HxViewModel.IN -> Knobs(stringResource(R.string.input), null, st.input.take(3), model.catalog[INPUT_MODEL]?.knobs ?: emptyList(), {},
                { i, v -> model.setEndValue(HxViewModel.IN, i, v, st.preset) }, controls = tags(HxViewModel.endCell(HxViewModel.IN)), onControl = { controlling = it }, locked = locked, onLock = lock, onLocked = sayLocked, lead = lead,
                actions = endActions(HxViewModel.IN, stringResource(R.string.input), PanelAction(stringResource(R.string.input_from, Preset.INPUTS[st.inputSource] ?: "#${st.inputSource}")) { inputPick = true }))
            st.end == HxViewModel.OUT -> Knobs(stringResource(R.string.output), null, st.output.take(2), model.catalog[OUTPUT_MODEL]?.knobs ?: emptyList(), {},
                { i, v -> model.setEndValue(HxViewModel.OUT, i, v, st.preset) }, controls = tags(HxViewModel.endCell(HxViewModel.OUT)), onControl = { controlling = it }, locked = locked, onLock = lock, onLocked = sayLocked, lead = lead, actions = endActions(HxViewModel.OUT, stringResource(R.string.output),
                if (st.rowChoices.isEmpty()) null else PanelAction(stringResource(R.string.rows_now, stringResource(rowsName(st.rows)).replaceFirstChar { it.lowercase() }), keep = 3) { rowsPick = true }))
            st.end == HxViewModel.SPLIT && st.split != null -> {
                val m = model.catalog[st.split.model]
                Column(Modifier.fillMaxSize()) {
                // where there is room for it over the split's own values; the mixer's panel always has it
                if (!window.compactWidth && !window.compactHeight) PathsOut(st, model::setWiring)
                Box(Modifier.weight(1f)) {
                // the last value is the split's own off switch, which the unit's screen does not show either
                Knobs("Split  ·  " + (m?.name ?: "#${st.split.model}"), null, st.split.values.dropLast(1), m?.knobs ?: emptyList(), {},
                    { i, v -> model.setEndValue(HxViewModel.SPLIT, i, v, st.preset) }, controls = tags(HxViewModel.endCell(HxViewModel.SPLIT)), onControl = { controlling = it }, key = 1000 + st.split.model, locked = locked, onLock = lock, onLocked = sayLocked, lead = lead,
                    actions = endActions(HxViewModel.SPLIT, "Split", PanelAction(modeText, keep = 3) { splitPick = true }))
                } }
            }
            st.end == HxViewModel.MERGE && st.merge != null && st.ownSend ->
                Column(Modifier.fillMaxSize().rolling().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.b_send_how), textAlign = TextAlign.Center)
                    PathsOut(st, model::setWiring)
                    // a routing of its own has no choice to tap there: the two places of B are still chosen from a list
                    if (st.route?.wiring == null) OutlinedButton(onClick = { sendPick = true }) { Text(stringResource(R.string.b_out, stringResource(R.string.b_send))) }
                    androidx.compose.material3.TextButton(onClick = openRouting) { Text(routingText) }
                }
            st.end == HxViewModel.MERGE && st.merge != null -> {
                val m = model.catalog[st.merge.model]
                Column(Modifier.fillMaxSize()) {
                PathsOut(st, model::setWiring)
                Box(Modifier.weight(1f)) {
                Knobs(m?.name ?: "Mixer", null, st.merge.values, m?.knobs ?: emptyList(), {},
                    { i, v -> model.setEndValue(HxViewModel.MERGE, i, v, st.preset) }, controls = tags(HxViewModel.endCell(HxViewModel.MERGE)), onControl = { controlling = it }, key = 2000, locked = locked, onLock = lock, onLocked = sayLocked, lead = lead,
                    // a routing of its own keeps the choice of where B goes, and the line as it was: Routing is then in the other panels and the top menu
                    actions = if (st.rows != Preset.PARALLEL || st.route?.wiring != null) endActions(HxViewModel.MERGE, "Mixer")
                        else endActions(HxViewModel.MERGE, "Mixer", PanelAction(stringResource(R.string.b_out, "Mixer"), keep = 3) { sendPick = true }).filter { it.text != routingText })
                } }
            }
            block == null -> Ends(st.split != null && st.merge != null, model::selectEnd, series = st.rows == Preset.SERIAL,
                paste = listOf(HxViewModel.IN, HxViewModel.SPLIT, HxViewModel.MERGE, HxViewModel.OUT).filter { it in endNews }.map { endName(it) }) { model.pasteEnds(endNews) }
            else -> {
                // the half that shows (an amp, or its cab): its values, and the model whose starting values are kept
                val second = part == 1 && block.secondModel >= 0
                val shownModel = if (second) block.secondModel else block.model
                val half = model.catalog.named(shownModel)
                val actions = buildList {
                    // an amp takes a cab, a cab a second one: the pair is one block, each half with its own values
                    val family = model.catalog.named(block.model)?.category
                    if (family == "amp" || family == "cab" || family == "cab_ir_interp") {
                        if (block.secondModel >= 0) {
                            add(PanelAction(if (part == 0) (model.catalog[block.secondModel]?.name ?: "Cab") + "  ▸" else "◂  " + (model.catalog[block.model]?.name ?: "Amp"), keep = 6) { part = 1 - part })
                            add(PanelAction("Cab…", keep = 1) { cabMenu = true })
                        } else add(PanelAction(stringResource(R.string.add_cab), keep = 1) { onBrowse(-st.selected) })
                    }
                    // the footswitch that turns this block on and off in this preset
                    val fs = st.switches.firstOrNull { it.kind == 1 && it.cell == st.selected }
                    val heldAs = st.controllers.firstOrNull { it.bypass && it.source == 8 && it.cell == st.selected && it.number in 20..24 }?.number.takeIf { st.runs.has(br.app.hxpad.core.Firmware.LONG_PRESS) }
                    add(PanelAction((if (fs == null) stringResource(R.string.fs_none_short) else "FS${fs.switch + 1}") + (if (heldAs != null) "  ·  FS${heldAs - 14}" else ""), keep = 3) { switching = st.selected; model.loadSettings() })
                    add(PanelAction(stringResource(R.string.model), keep = 5) { onBrowse(st.selected) })
                    add(PanelAction(stringResource(R.string.move), keep = 4) { model.startMove(st.selected) })
                    add(PanelAction(stringResource(R.string.block_copy), keep = 3) { model.copyBlock(st.selected); model.tell(app.getString(R.string.block_copied, half?.name ?: "#$shownModel")) })
                    add(PanelAction(stringResource(R.string.remove), keep = 5) { removing = st.selected })
                }
                // paste over, and this model's starting values: always in the "⋯" menu
                val more = buildList {
                    if (clipName != null) add(PanelAction(stringResource(R.string.block_paste, clipName)) { pasteAt = st.selected })
                    // Snapshot Bypass; a looper (kind 7) has no on and off of this sort
                    if (block.kind != 7) {
                        val apart = st.selected in st.apart
                        add(PanelAction(stringResource(if (apart) R.string.snapshot_follow else R.string.snapshot_apart)) { model.setSnapshotFollows(st.selected, apart) })
                    }
                    if (st.selected > 10) add(PanelAction(routingText, onClick = openRouting))
                    // a block or a value the app has no name for: the unit's firmware file has it
                    if (half == null || (if (second) block.second else block.values).let { v -> model.catalog.knobs(shownModel, block.kind, v, second).let { k -> k.isEmpty() && v.isNotEmpty() || k.any { it.unknown } } })
                        add(PanelAction(stringResource(R.string.learn_offer), keep = 4) { teaching = true })
                    if (!half?.symbol.isNullOrEmpty()) add(PanelAction(stringResource(R.string.default_save, half?.name ?: "#$shownModel")) { model.saveDefault(st.selected, part) })
                    if (half != null && half.symbol in defaults) add(PanelAction(stringResource(R.string.default_clear, half.name)) { model.clearDefault(shownModel) })
                }
                // the knobs are named only when the values the unit sent are that model's: see Catalog.knobs
                val sent = if (second) block.second else block.values
                Knobs(half?.name ?: "#${block.model}", block.on, sent, model.catalog.knobs(shownModel, block.kind, sent, second),
                    onOn = { model.setOn(st.selected, it) },
                    onValue = { i, v -> if (second) model.setSecondValue(st.selected, i, v, st.preset) else model.setValue(st.selected, i, v, st.preset) },
                    key = st.selected * 2 + part, locked = locked, onLock = lock, onLocked = sayLocked,
                    slots = if (part == 1) emptyMap() else slotValues(block.model, model.catalog[block.model]), irs = st.irs,
                    onSlot = { i, kind -> model.loadIrs(); model.importInto(st.selected, i, kind); model.toneOpen(kind); pickingTones = false; picking = Triple(st.selected, i, kind) },
                    controls = if (part == 1) emptyMap() else tags(st.selected),
                    onControl = if (part == 1) null else ({ controlling = it }),
                    tint = colour(model.catalog.named(block.model)?.category ?: ""), lead = lead, actions = actions, more = more, menu = blockMenu == st.selected, onMenuSeen = { blockMenu = 0 })
            }
        }
    }
    }
    if (st.backup == null && !covered) {
        if (st.target >= 0) key("opening") { Working(Modifier.matchParentSize(), stringResource(R.string.preset_opening, "%03d".format(st.target), st.names.getOrNull(st.target).orEmpty())) }
        else if (st.busy) key("working") { Working(Modifier.matchParentSize()) }
    }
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
        text = { Text(stringResource(R.string.undo_text) + editsNote(st, R.string.preset_paste_edits)) },
        confirmButton = { TextButton(onClick = { undoing = false; model.selectPreset(st.preset) }) { Text(stringResource(R.string.discard)) } },
        dismissButton = { TextButton(onClick = { undoing = false }) { Text(stringResource(R.string.cancel)) } })
    if (st.pendingPreset >= 0) AppDialog(onDismissRequest = { model.answerPending(null) },
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_text, st.name) + editsNote(st, R.string.leave_edits)) },
        confirmButton = { TextButton(onClick = { model.answerPending(true) }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { model.answerPending(null) }) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = { model.answerPending(false) }) { Text(stringResource(R.string.discard)) }
            }
        })
    picking?.let { (cell, index, kind) ->
        val now = st.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index).let { (it as? Mp.F32)?.value?.toInt() ?: (it as? Mp.Int)?.value?.toInt() ?: 0 }
        TonePicker(st, model, kind, now, onPick = { model.pickIr(cell, index, it.slot); picking = null; model.clearTone() }, onMore = { irNaming = it }, onFile = onPickFile, onSite = { onTone(kind) }, first = if (pickingTones) 1 else 0,
            onClose = { picking = null; model.clearMessage(); model.clearTone() })
    }
    val controlled = if (st.end != 0) HxViewModel.endCell(st.end) else st.selected
    val there = if (controlling >= 0 && (st.end != 0 || block != null)) model.valuesAt(st, controlled) else null
    if (choosing) model.valuesAt(st, controlled)?.let { (knobs, values) ->
        val now = tags(controlled)
        // a split's last value is its own off switch, which the unit's screen does not show either
        val shown = if (st.end == HxViewModel.SPLIT) values.size - 1 else if (st.end != 0) values.size else block?.shown ?: 0
        AppDialog(onDismissRequest = { choosing = false }, title = { Text(stringResource(R.string.control_which)) },
            text = {
                Column(Modifier.rolling()) {
                    for (i in 0 until minOf(shown, values.size)) if (knobs.getOrNull(i)?.hidden != true) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                        .clickable { choosing = false; controlling = i }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(knobs.getOrNull(i)?.name ?: stringResource(R.string.extra_value, i + 1), Modifier.weight(1f))
                        Text(now[i] ?: "–", color = if (i in now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (i in now) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (sendPick) AppDialog(onDismissRequest = { sendPick = false }, title = { Text(stringResource(R.string.b_out_title)) },
        text = {
            Column(Modifier.rolling()) {
                for (own in listOf(false, true)) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = st.ownSend == own, role = Role.RadioButton) { sendPick = false; model.setOwnSend(own) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(selected = st.ownSend == own, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                    Column {
                        Text(if (own) stringResource(R.string.b_send) else "Mixer")
                        Text(stringResource(if (own) R.string.b_send_how else R.string.b_mixer_how), Modifier.alpha(0.8f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { sendPick = false }) { Text(stringResource(R.string.cancel)) } })
    if (routing) RoutingDialog(st, onPick = model::setWiring, onDismiss = { routing = false }, catalog = model.catalog, onShape = model::setShape, onLines = model::setLines)
    if (rowsPick) RowsDialog(st, onPick = { rowsPick = false; model.setRows(it) }) { rowsPick = false }
    if (splitPick) AppDialog(onDismissRequest = { splitPick = false }, title = { Text("Split  ·  $modeText") },
        text = {
            Column(Modifier.rolling()) {
                for (id in SPLITS) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = st.split?.model == id, role = Role.RadioButton) { splitPick = false; if (id != st.split?.model) model.setSplitModel(id) }, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(selected = st.split?.model == id, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(model.catalog[id]?.name ?: "#$id")
                        Text(stringResource(when (id) { 257 -> R.string.split_y; 256 -> R.string.split_ab; 258 -> R.string.split_crossover; else -> R.string.split_dynamic }), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { splitPick = false }) { Text(stringResource(R.string.cancel)) } })
    if (there != null) {
        val i = controlling
        val knob = there.first.getOrNull(i)
        val v = there.second.getOrNull(i)
        val now = st.controllers.firstOrNull { it.cell == controlled && it.param == i && !it.bypass }
        val lo = knob?.min ?: 0f
        val hi = (knob?.max ?: 1f).let { if (it > lo) it else lo + 1f }
        fun num(m: Mp?, or: Float) = (m as? Mp.F32)?.value ?: (m as? Mp.Int)?.value?.toFloat() ?: or
        // a held footswitch is offered as a source of its own (HELD + 1..5); the CC it goes by is worked out
        var source by remember(i) { mutableStateOf(now?.takeIf { it.source == 8 }?.let { holds.heldBy(it.number) }?.let { HELD + it } ?: now?.source ?: 0) }
        var min by remember(i) { mutableStateOf(num(now?.min, lo)) }
        var max by remember(i) { mutableStateOf(num(now?.max, hi)) }
        var cc by remember(i) { mutableStateOf((now?.number?.takeIf { now.source == 8 } ?: 30).toString()) }
        val ccKept = source == 8 && (cc.toIntOrNull() ?: 0) in Preset.RESERVED_CC      // the unit would drop it
        // a footswitch's name and colour on the unit: its own, whatever it moves
        val switchNow = st.switches.firstOrNull { it.switch == source - 3 }
        var fsName by remember(i, source) { mutableStateOf(switchNow?.custom.orEmpty()) }
        var fsColour by remember(i, source) { mutableStateOf(switchNow?.colour ?: 0) }
        val look = (fsName.trim() to fsColour).takeIf { source in 3..7 && it != (switchNow?.custom.orEmpty() to (switchNow?.colour ?: 0)) }
        fun end(x: Float): Mp = when (v) { is Mp.Bool -> Mp.Bool(x > (lo + hi) / 2); is Mp.Int -> Mp.Int(Math.round(x).toLong(), v.format); else -> Mp.F32(x) }
        fun said(x: Float) = if (v is Mp.Int) Math.round(x).let { knob?.label(it.toLong()) ?: it.toString() } else reading(knob, x, lo, hi).toString()
        AppDialog(onDismissRequest = { controlling = -1 },
            title = { Text(stringResource(R.string.control_title, knob?.name ?: stringResource(R.string.extra_value, i + 1))) },
            text = {
                Column(Modifier.rolling()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (src in listOf(0) + Preset.SOURCES + 8) FilterChip(selected = source == src, onClick = { source = src },
                            label = { Text(if (src == 0) stringResource(R.string.control_none) else sourceTag(src)) })
                    }
                    if (holds.writable) {
                        Text(stringResource(R.string.fs_held_go), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in 1..5) FilterChip(selected = source == HELD + n, onClick = { source = HELD + n }, label = { Text("FS$n") },
                                modifier = Modifier.semantics { contentDescription = app.getString(R.string.held_tag, n) })
                        }
                    }
                    Text(stringResource(when (source) { 0 -> R.string.control_none_how; in HELD + 1..HELD + 5 -> R.string.control_held_how; 1, 2 -> R.string.control_exp_how; 9 -> R.string.control_snap_how; 8 -> R.string.control_cc_how; else -> R.string.control_fs_how }),
                        Modifier.padding(top = 8.dp).alpha(0.8f), style = MaterialTheme.typography.bodySmall)
                    if (source == 8) {
                        var learning by remember(i) { mutableStateOf(false) }
                        val ears = rememberMidiEars(learning)
                        LaunchedEffect(ears.heard) { ears.heard?.let { cc = it.cc.toString() } }
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(cc, { cc = it.filter(Char::isDigit).take(3) }, Modifier.width(110.dp), label = { Text("CC #") }, singleLine = true, isError = ccKept,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            OutlinedButton(onClick = { learning = !learning }) { Text(stringResource(if (learning) R.string.learn_stop else R.string.learn)) }
                        }
                        if (ccKept) Text(stringResource(R.string.control_cc_kept, Preset.RESERVED_CC.first, Preset.RESERVED_CC.last), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        if (learning) LearnPanel(ears)
                    }
                    // the two ends the value moves between; an on/off has only its two states
                    if (source != 0 && source != 9 && source != 8 && v !is Mp.Bool) {
                        Row(Modifier.padding(top = 10.dp)) { Text(stringResource(R.string.control_min), Modifier.weight(1f)); Text(said(min)) }
                        Slider(value = min.coerceIn(lo, hi), onValueChange = { min = it }, valueRange = lo..hi)
                        Row { Text(stringResource(R.string.control_max), Modifier.weight(1f)); Text(said(max)) }
                        Slider(value = max.coerceIn(lo, hi), onValueChange = { max = it }, valueRange = lo..hi)
                    }
                    if (source in 3..7) {
                        SwitchLook(fsName, { fsName = it }, fsColour, { fsColour = it }, switchNow?.label ?: knob?.name.orEmpty(), model.labels, stringResource(R.string.fs_label_of, source - 2))
                    }
                }
            },
            confirmButton = { TextButton(enabled = v != null && !ccKept, onClick = {
                if (source > HELD) {
                    val n = source - HELD
                    val cell = controlled
                    val ends = if (v is Mp.Bool) null else end(min) to end(max)
                    fun go(p: Holds.Plan) = model.setHeldController(cell, i, Holds.cc(p.via!!), ends)
                    holds.perPreset(n, 6..10)?.let { plan -> if (plan.changes.isEmpty()) go(plan) else heldAsk = Asked(plan, { holds.perPreset(n, 6..10, it) }, ::go) }
                }
                else if (source == 8) model.setMidiController(controlled, i, (cc.toIntOrNull() ?: 0).coerceIn(1, 127))
                else if (v is Mp.Bool) model.setController(controlled, i, source, Mp.Bool(false), Mp.Bool(true), look)
                else if (source == 9) model.setController(controlled, i, source, end(lo), end(hi))
                else model.setController(controlled, i, source, end(min), end(max), look)
                controlling = -1
            }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { controlling = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    heldAsk?.let { a -> HoldConfirm(a, model.labels, blockRefs(st, model.catalog), { heldAsk = it }) { heldAsk = null; for (c in a.plan.changes) holds.value(c)?.let { model.setSetting(c.id, it) }; a.then(a.plan) } }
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
                for ((n, name) in Preset.INPUTS) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(selected = st.inputSource == n, role = Role.RadioButton) { model.setInputSource(n); inputPick = false }, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(selected = st.inputSource == n, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                    Text(name)
                }
            }
        },
        confirmButton = { TextButton(onClick = { inputPick = false }) { Text(stringResource(R.string.cancel)) } })
    if (makingSnaps) st.snapsToMake?.let { first ->
        AppDialog(onDismissRequest = { makingSnaps = false },
            title = { Text(stringResource(R.string.snapshots_make, first + 1, first + 3)) },
            text = { Text(stringResource(R.string.snapshots_make_text, first + 1, first + 3)) },
            confirmButton = { TextButton(onClick = { makingSnaps = false; model.makeSnapshots() }) { Text(stringResource(R.string.snapshots_make_ok)) } },
            dismissButton = { TextButton(onClick = { makingSnaps = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (snapMenu) {
        val i = st.snapshot
        AppDialog(onDismissRequest = { snapMenu = false },
            title = { Text(st.snapshotName(i)?.ifBlank { null } ?: stringResource(R.string.snapshot_n, i + 1)) },
            text = {
                Column(Modifier.rolling()) {
                    TextButton(onClick = { renaming = i; snapMenu = false }) { Text(stringResource(R.string.preset_rename)) }
                    TextButton(onClick = { model.copySnapshot(); snapMenu = false }) { Text(stringResource(R.string.preset_copy)) }
                    // a snapshot's LED colour is in the document an editor is given, which holds only the first three: the
                    // others' are there on a build whose banks command gives them
                    st.snapshotColour(i)?.let { now -> Colours(now, model.labels) { model.setSnapshotColour(i, it); snapMenu = false } }
                    // the unit pastes within the bank that plays
                    if (st.snapCopied >= 0 && st.snapCopied != i && st.snapCopied / 3 == i / 3) TextButton(onClick = { model.pasteSnapshot(); snapMenu = false }) {
                        Text(stringResource(R.string.snapshot_paste, st.snapshotName(st.snapCopied)?.ifBlank { null } ?: stringResource(R.string.snapshot_n, st.snapCopied + 1)))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { snapMenu = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (switching != 0) {
        val cell = switching
        SwitchDialog(st, model.settingDefs, model.labels, cell, st.blocks.firstOrNull { it.cell == cell }?.let { model.catalog.named(it.model)?.name }.orEmpty(), blockRefs(st, model.catalog), onSwitch = { i, momentary, look -> model.setBypassSwitch(cell, i, momentary, look) },
            onHeldAs = { model.setBypassCc(cell, it) }, onSetting = model::setSetting, onPanel = { fsPanel = it }, onValues = { choosing = true }, onDismiss = { switching = 0 })
    }
    if (fsPanel > 0) FootswitchDialog(fsPanel, st, model.settingDefs, model.labels, blockRefs(st, model.catalog), FsActions(model::setCommand, model::setSetting, model::setBypassCc, { fsPanel = 0; model.show(it) }, { n, held -> fsPanel = 0; onHolds(n, held) }), startHeld = true) { fsPanel = 0 }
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
                TextButton(onClick = { deleting = ir; irNaming = null }) { Text(stringResource(R.string.kept_delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { irNaming = null }) { Text(stringResource(R.string.cancel)) }
            } })
    }
    irPlacing?.let { ir -> IrPlaceDialog(ir, st.irs, onDo = { to, move -> model.copyIr(ir.slot, to, move); irPlacing = null }, onClose = { irPlacing = null }) }
    deleting?.let { ir ->
        AppDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_ir_title)) },
            text = { Text(stringResource(R.string.delete_ir_text, ir.slot + 1, ir.name)) },
            confirmButton = { TextButton(onClick = { model.deleteIr(ir.slot); deleting = null }) { Text(stringResource(R.string.kept_delete), color = MaterialTheme.colorScheme.error) } },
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
        var name by remember(renaming) { mutableStateOf(st.snapshotName(renaming) ?: "") }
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

private fun rowsName(rows: Int) = when (rows) { Preset.SERIAL -> R.string.rows_serial; Preset.TAIL -> R.string.rows_tail; else -> R.string.rows_parallel }

/** How the two rows run, on a unit with HXtra's More Blocks: the ways it has for this preset, each with what it does. */
@Composable
private fun RowsDialog(st: UiState, onPick: (Int) -> Unit, onClose: () -> Unit) = AppDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.rows_title)) },
    text = {
        Column(Modifier.rolling()) {
            for (rows in st.rowChoices) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = st.rows == rows, role = Role.RadioButton) { if (rows == st.rows) onClose() else onPick(rows) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.RadioButton(selected = st.rows == rows, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                Column {
                    Text(stringResource(rowsName(rows)))
                    Text(stringResource(when (rows) { Preset.SERIAL -> R.string.rows_serial_how; Preset.TAIL -> R.string.rows_tail_how; else -> R.string.rows_parallel_how }), Modifier.alpha(0.8f), style = MaterialTheme.typography.bodySmall)
                }
            }
            // the firmware takes no preset in parallel over this one once it is in series: said before, not after
            val low = st.blocks.filter { it.row == 1 }
            if (st.rows == Preset.PARALLEL && low.isNotEmpty() && st.blocks.none { a -> a.row == 0 && low.any { it.column == a.column } })
                Text(stringResource(R.string.rows_way_back), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall)
        }
    },
    confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } })

/** With nothing open: what to tap, and the parts of the chain that are no block, by name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ends(parted: Boolean, onEnd: (Int) -> Unit, /** HXtra's rows one after the other: no split nor mixer plays */ series: Boolean = false, /** the names of what was copied elsewhere and goes in here */ paste: List<String> = emptyList(), onPaste: () -> Unit = {}) = Column(Modifier.fillMaxSize().rolling().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally) {
    Text(stringResource(R.string.no_block), textAlign = TextAlign.Center)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onEnd(HxViewModel.IN) }) { Text(stringResource(R.string.input)) }
        if (parted && !series) {
            OutlinedButton(onClick = { onEnd(HxViewModel.SPLIT) }) { Text("Split") }
            OutlinedButton(onClick = { onEnd(HxViewModel.MERGE) }) { Text("Mixer") }
        }
        OutlinedButton(onClick = { onEnd(HxViewModel.OUT) }) { Text(stringResource(R.string.output)) }
    }
    if (paste.isNotEmpty()) androidx.compose.material3.Button(onClick = onPaste) { Text(stringResource(R.string.ends_paste, paste.joinToString(", ")), textAlign = TextAlign.Center) }
    if (series) Text(stringResource(R.string.rows_series), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
    else if (!parted) Text(stringResource(R.string.no_split), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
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
private fun Chain(st: UiState, catalog: Catalog, window: WindowClass, onEnd: (Int) -> Unit, onPlace: (Int, Int) -> Unit, onDrop: (Int, Int) -> Unit, onHold: (Int) -> Unit = {}, onMenu: (Int) -> Unit = {}, onCell: (Int, Preset.Block?) -> Unit) {
    if (window.compactWidth) return ChainStrip(st, catalog, onEnd, onPlace, onDrop, onHold, onMenu, onCell)
    val rail = MaterialTheme.colorScheme.outline
    val usesB = st.blocks.any { it.row == 1 }
    val full = st.blocks.size >= st.maxBlocks
    val folds = window.compactHeight
    var openB by rememberSaveable { mutableStateOf(false) }
    val showB = !folds || usesB || openB || st.moving != 0 || st.wish != null
    // a block held and dragged: where each cell is on the screen, which one is carried, and how far the finger went
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    val carry = remember(st.preset) { Carry() }
    fun under(): Int = if (carry.cell == 0) 0 else bounds[carry.cell]?.center?.plus(carry.by)?.let { at -> bounds.entries.firstOrNull { it.key != carry.cell && it.value.contains(at) }?.key } ?: 0
    // the cell under the finger, not the finger: the chain is made again when it comes over another one, not at every step
    val over by remember(carry) { derivedStateOf { under() } }
    val inner = if (window.expandedWidth) 30.dp else 26.dp       // between the two rows: the split's and the merge's nodes sit there
    val node = if (window.expandedWidth) 30.dp else 26.dp
    val end = 40.dp
    // a tablet lying down is short once Android's bars have their share: the room is the knobs'
    val low = window.expandedWidth && window.height < 620.dp
    val padY = if (low) 4.dp else 12.dp
    val foldHeight = 44.dp
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        val (cellWidth, gap) = chainCells(maxWidth - 16.dp, window)
        val width = end * 2 + cellWidth * 8 + gap * 9
        val padX = (maxWidth - width) / 2
        val ratio = if (low) 1.45f else CELL_RATIO
        val lineHeight = maxOf(cellWidth / ratio, end)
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
            val outX = size.width - (end / 2).toPx()
            val yM = ((yA + yB) / 2).toPx()
            // HXtra's rows in series: one line, as the unit draws it. Along the first row, down at its end, back between the
            // rows, down into the second and along it to the output, which then stands at the second row's height
            if (st.rows == Preset.SERIAL && showB) {
                val inX = (end / 2).toPx()
                drawPath(route(listOf(Offset(inX, yA.toPx()), Offset(outX, yA.toPx()), Offset(outX, yM), Offset(inX, yM), Offset(inX, yB.toPx()), Offset(outX, yB.toPx())), turn), rail, style = stroke)
                return@drawBehind
            }
            val tail = st.rows == Preset.TAIL && usesB && showB
            if (!tail) drawPath(route(listOf(at(end / 2, yA), Offset(outX, yA.toPx())), turn), rail, style = stroke)
            // a tail: past the merge the first row's cells play, then the second row's: down at the first row's end, back
            // between the rows to just past the merge, down into the second row and on to the output
            else (mergeX + node).toPx().let { back ->
                drawPath(route(listOf(at(end / 2, yA), Offset(outX, yA.toPx()), Offset(outX, yM), Offset(back, yM), Offset(back, yB.toPx()), Offset(outX, yB.toPx())), turn), rail, style = stroke)
            }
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
                    // (or on to an output of its own)
                    drawPath(route(if (st.ownEnds != null) listOf(at(splitX, yA), at(splitX, yB), Offset(outX, yB.toPx())) else listOf(at(splitX, yA), at(splitX, yB), at(mergeX, yB), at(mergeX, yA)), turn), rail, style = stroke)
                    // the second row's cells outside that stretch stay on a faint rail: nothing flows there
                    val dim = rail.copy(alpha = 0.25f)
                    val placing = st.moving != 0 || carry.cell != 0
                    if (placing && splitX > end + gap) drawLine(dim, at(end, yB), at(splitX, yB), 3.dp.toPx(), StrokeCap.Round)
                    if (placing && !tail && mergeX < width - end - gap) drawLine(dim, at(mergeX, yB), at(width - end, yB), 3.dp.toPx(), StrokeCap.Round)
                }
            }
        }) {
            val outLow = showB && (st.rows == Preset.SERIAL || st.rows == Preset.TAIL && usesB)
            fun idleOutside(position: Int) = usesB && st.rows != Preset.SERIAL && st.moving == 0 && carry.cell == 0 &&
                (position < splitCell || position >= mergeCell && st.rows != Preset.TAIL)
            @Composable
            fun Line(row: Int, cells: List<Int>) = Row(Modifier.fillMaxWidth().height(lineHeight), verticalAlignment = Alignment.CenterVertically) {
                End(if (row == 0) "IN" else "", rail, st.end == HxViewModel.IN) { onEnd(HxViewModel.IN) }
                Row(Modifier.weight(1f).padding(horizontal = gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (cell in cells) {
                        val block = st.blocks.firstOrNull { it.row == row && it.cell == cell }
                        val carried = carry.cell == cell
                        // a free place of the second row where nothing flows (before the split, past the merge) is not drawn:
                        // it comes up while a block is on its way, which may be put there
                        if (block == null && row == 1 && idleOutside(cell % 10)) { Spacer(Modifier.weight(1f)); continue }
                        Cell(block, catalog, ratio = ratio, selected = st.selected == cell, moving = st.moving == cell,
                            target = (st.movesBlock || carry.cell != 0) && block == null, aim = over == cell && block == null,
                            full = full, text = if (cellWidth > 130.dp) 13f else 11f, modifier = Modifier.weight(1f).zIndex(if (carried) 1f else 0f)
                                .onGloballyPositioned { bounds[cell] = it.boundsInRoot() }
                                .graphicsLayer { if (carried) lifted(carry.by) }
                                .then(if (block == null) Modifier else Modifier.carries(cell, carry, ::under, onDrop)).rightClick { if (block == null) onHold(cell) else onMenu(cell) }, onHold = { onHold(cell) }) { onCell(cell, block) }
                    }
                }
                // the output stands where the signal ends: on the second row when the rows run one after the other
                val ends = st.ownEnds
                if (row == 1 && usesB && ends != null) End(ends.second, rail, st.end == HxViewModel.MERGE) { onEnd(HxViewModel.MERGE) }
                else End(if (row == (if (outLow) 1 else 0)) ends?.first ?: "OUT" else "", rail, st.end == HxViewModel.OUT) { onEnd(HxViewModel.OUT) }
            }
            Line(0, Preset.ROW_A)
            if (showB) { Spacer(Modifier.height(inner)); Line(1, Preset.ROW_B) }
            // path B folded: the line that opens it, on its dashed way
            if (!showB) PathB(false, foldHeight) { openB = true }
            // opened by hand and still holding nothing: the way to fold it again
            else if (folds && !usesB && openB && st.moving == 0) PathB(true, foldHeight) { openB = false }
        }
        // the split and the merge themselves, each on its own junction between the rows: a tap opens its values
        if (usesB && st.split != null && st.merge != null && st.rows != Preset.SERIAL) {
            Junctions(st, rail, padX + splitX, padX + mergeX, padY + (yA + yB) / 2, touch = 44.dp, node = node, letter = 11.sp, named = true, gap = { padX + before(it - 1) }, onPlace = onPlace, onEnd = onEnd)
        }
    }
}

/**
 * How wide the wide chain's cells are, and the gaps between them, in this much width. The cells grow with the window up to what a
 * tablet lying down gives them; past that only as far as the two rows leave most of the window's height to the block's knobs (a
 * computer's window over the whole screen), the gaps then open a little, and what is left stays at the sides.
 */
internal fun chainCells(room: Dp, window: WindowClass): Pair<Dp, Dp> {
    // on a tablet lying down the blocks stand well apart; in less room the gaps are what the lines between the cells need
    val gap = if (window.expandedWidth) 26.dp else 14.dp
    val rows = room - 80.dp       // less the input and the output
    val fill = (rows - gap * 9) / 8
    val most = maxOf(CELL_FULL, (window.height * 0.3f - 54.dp) / 2 * 1.15f)
    return if (fill <= most) fill to gap else most to minOf((rows - most * 8) / 9, 48.dp)
}
private val CELL_FULL = 120.dp
/** A block's width over its height; on a tablet lying down it is flatter. */
private const val CELL_RATIO = 1.15f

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
internal fun Cell(block: Preset.Block?, catalog: Catalog, selected: Boolean, moving: Boolean, target: Boolean, full: Boolean, modifier: Modifier, aim: Boolean = false, ratio: Float = CELL_RATIO, /** the name's size, in sp */ text: Float = 11f, onHold: () -> Unit = {}, onClick: () -> Unit) {
    val m = block?.let { catalog.named(it.model) }
    val shape = RoundedCornerShape(12.dp)
    if (block == null) {
        // a free cell is a bead on the rail; while a block is moving, the places it may go to light up. Held, it takes the copied block
        Box(modifier.aspectRatio(ratio).clip(shape).combinedClickable(onClick = onClick, onLongClick = onHold), contentAlignment = Alignment.Center) {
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
        modifier.aspectRatio(ratio)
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
            WholeWords(m?.name ?: "#${block.model}", MaterialTheme.colorScheme.onSurface.copy(alpha = if (lit) 1f else 0.45f), text)
        }
    }
}

/**
 * A block's name under its drawing, on up to two lines. A word longer than the cell is wide is written smaller rather than cut
 * in two ("Transisto" over "r Tape"); at the smallest size it ends in "…".
 */
@Composable
internal fun WholeWords(text: String, color: Color, largest: Float) {
    var size by remember(text, largest) { mutableStateOf(largest) }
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
@Composable
private fun Colours(now: Int, labels: Labels, /** what the unit's own choice comes to here, where that is known */ auto: Color? = null, how: String? = null, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val autoName = if (auto == null) labels(Preset.COLOURS[0]) else stringResource(R.string.led_auto)
    val name = if (now == 0) autoName else labels(Preset.COLOURS.getOrElse(now) { Preset.COLOURS[0] })
    // a square of the colour; "off", and the unit's own choice where it is not known, have only the outline
    @Composable
    fun Square(i: Int) = Box(Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)).background(if (i == 0) auto ?: Color.Transparent else LED.getOrElse(i) { Color.Transparent }).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)))
    Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        val what = stringResource(R.string.led_colour)
        // the same frame and label as the name's field over it; what is tapped is the sheet laid over the field
        OutlinedTextField(name, {}, Modifier.fillMaxWidth().clearAndSetSemantics {}, readOnly = true, singleLine = true, label = { Text(what) },
            leadingIcon = { Square(now) }, trailingIcon = { Text("▾", color = MaterialTheme.colorScheme.onSurfaceVariant) }, supportingText = how?.let { { Text(it) } })
        Box(Modifier.matchParentSize().clip(RoundedCornerShape(4.dp)).clickable { open = true }.semantics { contentDescription = "$what: $name" })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (i in Preset.COLOURS.indices) DropdownMenuItem(text = { Text(if (i == 0) autoName else labels(Preset.COLOURS[i])) }, leadingIcon = { Square(i) }, onClick = { open = false; onPick(i) },
                modifier = if (i == now) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
        }
    }
}

/** A footswitch's name and colour on the unit, the same wherever they are set: from a block, the split, the mixer or an end. */
@Composable
internal fun SwitchLook(name: String, onName: (String) -> Unit, colour: Int, onColour: (Int) -> Unit, /** what the unit writes when it is left empty */ own: String, labels: Labels, title: String,
                        /** the LED's colour when none is chosen: the block's category's, or that of a value */ auto: Color = VALUE_LED) = Column {
    OutlinedTextField(name, { onName(it.take(16)) }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(title) }, singleLine = true, supportingText = { Text(stringResource(R.string.fs_label_how, own)) })
    Colours(colour, labels, auto, stringResource(R.string.led_how), onColour)
}
internal val VALUE_LED = Color(0xFF26C6DA)
internal val LED = listOf(Color.Transparent, Color.White, Color(0xFFE53935), Color(0xFFEF6C00), Color(0xFFFFA726), Color(0xFFFDD835), Color(0xFF43A047),
    Color(0xFF26C6DA), Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFFEC407A), Color.Transparent)

/** A controller source as the screen names it. */
private fun sourceTag(source: Int) = when (source) { 1 -> "EXP 1"; 2 -> "EXP 2"; in 3..7 -> "FS${source - 2}"; 9 -> "SNAP"; 8 -> "MIDI CC"; else -> "#$source" }
/** added to a footswitch's number: that footswitch held, among the sources of the control window */
private const val HELD = 100
private val SPLITS = listOf(257, 256, 258, 563)        // Y, A/B, crossover, dynamic
internal const val INPUT_MODEL = 516
internal const val OUTPUT_MODEL = 517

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
               onCarry: (Int) -> Unit = {}, onMove: (to: Int, swap: Boolean) -> Unit = { _, _ -> }, onErase: (Int) -> Unit = {}) {
    var erasing by remember { mutableStateOf(-1) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (st.preset - 3).coerceAtLeast(0))
    var held by remember { mutableStateOf(-1) }           // the row whose small menu is open
    var pasting by remember { mutableStateOf(-1) }        // the row waiting for the paste to be confirmed
    var renaming by remember { mutableStateOf(-1) }       // the row whose name is being written
    var placing by remember { mutableStateOf(-1) }        // the row the carried preset was put on
    var query by rememberSaveable { mutableStateOf("") }
    val found = rememberLazyListState()
    val wanted = fold(query.trim())
    val rows = remember(st.names, wanted) { st.names.indices.filter { wanted.isEmpty() || wanted in fold(st.names[it]) || wanted in "%03d".format(it) } }
    LaunchedEffect(wanted) { found.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        TitleWithSearch(stringResource(R.string.presets), stringResource(R.string.preset_search), query, { query = it }, onClose)
        // what is being moved, and that a tap puts it down
        if (st.carried >= 0) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.move_carrying, st.carried, st.names.getOrNull(st.carried).orEmpty()), Modifier.weight(1f))
            TextButton(onClick = { onCarry(-1) }) { Text(stringResource(R.string.cancel)) }
        }
        HorizontalDivider()
        if (rows.isEmpty() && wanted.isNotEmpty()) Text(stringResource(R.string.preset_search_none, query.trim()), Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize(), state = if (wanted.isEmpty()) list else found) {
            items(rows, key = { it }) { i ->
                val name = st.names.getOrNull(i).orEmpty()
                val more = stringResource(R.string.preset_more, i)
                Row(Modifier.fillMaxWidth().rightClick(st.carried < 0) { held = i }.combinedClickable(onClick = { if (st.carried < 0) onPick(i) else if (st.carried == i) onCarry(-1) else placing = i }, onLongClick = { if (st.carried < 0) held = i })
                    .background(when (i) { st.carried -> MaterialTheme.colorScheme.tertiaryContainer; st.copied -> MaterialTheme.colorScheme.secondaryContainer; st.preset -> MaterialTheme.colorScheme.primaryContainer; else -> Color.Transparent })
                    .heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    // an empty position gives way to the ones that hold something
                    val ink = if (name.trim() == br.app.hxpad.core.HxbRestore.NEW) 0.6f else 1f
                    Text("%03d".format(i), Modifier.width(56.dp).alpha(ink), fontWeight = FontWeight.Bold)
                    Text(name, Modifier.weight(1f).alpha(ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // while one is being moved a tap anywhere puts it down
                    if (st.carried < 0) Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = more) { held = i }.semantics { contentDescription = more }, contentAlignment = Alignment.Center) { Text("⋮", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge) }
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
            add(PanelAction(stringResource(R.string.preset_erase)) { erasing = i })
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
            text = { Text(stringResource(R.string.move_text, i, st.names.getOrNull(i).orEmpty()) + editsNote(st, R.string.preset_paste_edits), Modifier.rolling()) },
            confirmButton = { TextButton(onClick = { go(false) }) { Text(stringResource(R.string.move_go)) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { placing = -1 }) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { go(true) }) { Text(stringResource(R.string.move_swap)) }
                }
            })
    }
    if (erasing >= 0) {
        val i = erasing
        AppDialog(onDismissRequest = { erasing = -1 },
            title = { Text(stringResource(R.string.preset_erase_title, i, st.names.getOrNull(i).orEmpty())) },
            text = { Text(stringResource(R.string.preset_erase_text) + editsNote(st, R.string.preset_paste_edits)) },
            confirmButton = { TextButton(onClick = { onErase(i); erasing = -1; onClose() }) { Text(stringResource(R.string.preset_erase_go), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { erasing = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (pasting >= 0) {
        val i = pasting
        AppDialog(onDismissRequest = { pasting = -1 },
            title = { Text(stringResource(R.string.preset_paste_title)) },
            text = { Text(stringResource(R.string.preset_paste_text, i, st.names.getOrNull(i).orEmpty(), st.copied, st.names.getOrNull(st.copied).orEmpty()) +
                editsNote(st, R.string.preset_paste_edits)) },
            confirmButton = { TextButton(onClick = { onPaste(i); pasting = -1; onClose() }) { Text(stringResource(R.string.preset_paste_go)) } },
            dismissButton = { TextButton(onClick = { pasting = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
}

/**
 * What a snapshot's button says: its name, or for one never named (the unit calls it "SNAPSHOT 1", or gives no name) the same
 * words for every one of them, shorter when the bar holds six.
 */
@Composable
internal fun snapshotLabel(name: String, index: Int, short: Int): String =
    when {
        short == 2 && (name.isBlank() || UNNAMED_SNAPSHOT.matches(name.trim())) -> "${index + 1}"
        short == 1 && (name.isBlank() || UNNAMED_SNAPSHOT.matches(name.trim())) -> stringResource(R.string.snapshot_short, index + 1)
        name.isBlank() -> stringResource(R.string.snapshot_n, index + 1)
        else -> name          // with the unit's three, as the unit writes them
    }

/**
 * How short the snapshots never named are written: whole (0) while there are three, SNAP and the number (1) with more, and the number
 * alone (2). One way for all of them, the first of these with which the line fits [room], or the shortest: nothing is put out of sight
 * that a shorter word would show.
 */
@Composable
private fun snapshotShort(st: UiState, room: Dp): Pair<Int, Boolean> {
    val measure = rememberTextMeasurer(); val style = MaterialTheme.typography.labelLarge; val density = LocalDensity.current
    val names = (0..8).mapNotNull { i -> st.snapshotName(i)?.let { i to it } }
    val said = ((if (names.size > 3) 1 else 0)..2).map { short -> short to names.map { (i, name) -> snapshotLabel(name, i, short) } + listOfNotNull(st.snapsToMake?.let { "+ ${it + 1}–${it + 3}" }) }
    // measured again only for other names or another width, not at each level read
    return remember(said, room, measure, style, density) {
        val fit = said.firstOrNull { (_, line) ->
            val wide = with(density) { line.fold(0) { sum, t -> sum + measure.measure(t, style).size.width }.toDp() }
            // each chip's own margins and what is between two of them, and the line's ends
            wide + 40.dp * line.size + 16.dp <= room
        }
        (fit?.first ?: 2) to (fit != null)
    }
}

/** in the snapshots' line, what is no snapshot: the way to make more */
private const val MAKE = -1

/**
 * [chips], wider together than the line, dragged sideways. When the one at [playing] changes, or its name, the line moves just as much as it takes to have
 * it whole in sight, with a bit of its neighbour; between two changes it stays where the user left it.
 */
@Composable
private fun SnapshotsLine(chips: List<Int>, playing: Int, preset: Int, chip: @Composable (Int) -> Unit) {
    val line = rememberScrollState()
    val sight = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val beside = with(LocalDensity.current) { 28.dp.toPx() }
    LaunchedEffect(playing, chips.size, preset, size) { withFrameNanos { }; sight.bringIntoView(Rect(-beside, 0f, size.width + beside, size.height.toFloat())) }
    Row(Modifier.turnedByMouse(line).horizontalScroll(line).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        chips.forEachIndexed { at, i -> Box(if (at == playing) Modifier.bringIntoViewRequester(sight).onSizeChanged { size = it } else Modifier) { chip(i) } }
    }
}

/** A line that rolls sideways takes a finger and a trackpad by itself, and neither the wheel of a mouse nor its drag: here it takes both. */
private fun Modifier.turnedByMouse(line: ScrollState) = pointerInput(line) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val by = event.changes.first().scrollDelta
            if (by.x == 0f && by.y != 0f) { line.dispatchRawDelta(by.y * 24.dp.toPx()); event.changes.forEach { it.consume() } }
        }
    }
}.pointerInput(line) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.type != PointerType.Mouse) return@awaitEachGesture
        val from = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> change.consume(); line.dispatchRawDelta(-over) } ?: return@awaitEachGesture
        horizontalDrag(from.id) { line.dispatchRawDelta(-it.positionChange().x); it.consume() }
    }
}


private val UNNAMED_SNAPSHOT = Regex("(?i)snapshot ?[1-9]")

/** A group's name in the ⋮ menu, with a line between it and the group before. */
@Composable
private fun MenuGroup(name: String, first: Boolean = false) {
    if (!first) androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(name, Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}

/** What a question adds when it would drop edits not saved: that they are kept, and what of them no copy holds. Empty with none. */
@Composable
internal fun editsNote(st: UiState, id: Int): String = if (!st.modified) "" else
    "\n\n" + stringResource(id, st.name) + if (st.editsHidden) " " + stringResource(R.string.kept_edits_45) else ""
