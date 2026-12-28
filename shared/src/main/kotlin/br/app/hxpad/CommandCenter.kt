package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.LocalResources
import br.app.hxpad.platform.stringResource

/** What the screen's parts are drawn from: the preset's commands and the unit's settings, read once for all of them. */
private class Scene(val st: UiState, val labels: Labels, val holds: Holds, val blocks: Refs, val res: br.app.hxpad.platform.Resources, val selected: Int, val onPick: (slot: Int, held: Boolean) -> Unit) {
    fun command(slot: Int) = st.commands.getOrNull(slot)
    fun has(slot: Int) = (command(slot)?.type ?: 0) != 0
    /** the command of a place as the unit sends it: none for a footswitch the unit keeps for a function of its own, whatever the preset gives it */
    fun acting(slot: Int) = command(slot)?.takeIf { it.type != 0 && (slot !in 6..10 || holds.taken(slot - 5) == null) }
    /** the command of a place and, of a pedal, the blocks it turns on and off and the values it moves */
    fun short(slot: Int) = listOfNotNull(command(slot)?.takeIf { it.type != 0 }?.let { Commands.short(res, labels, it) }, if (slot in 11..12) cellNames(res, blocks.toggledBy(slot - 10), blocks).ifEmpty { null } else null, if (slot in 11..12) moves(blocks.byPedal(slot - 10)) else null).joinToString(" + ")
    fun colour(slot: Int): Color? = acting(slot)?.let { Commands.colour(it.type) }
    /** whether the unit sends its MIDI over USB too; null while that setting is not read */
    val usbMidi = (st.settings[11] as? Mp.Bool)?.value
    val empty = st.commands.none { it.type != 0 } && blocks.moved.none { it.source in 1..7 } && blocks.toggled.isEmpty() && st.switches.isEmpty() &&
        (1..5).none { n -> (holds.now(n) as? Holds.Through)?.let { it.stomp && (it.command != null || it.cells.isNotEmpty() || it.values.isNotEmpty()) } == true }
    /** the jacks commands of this preset go out by, each in the app's own colour */
    fun lit(tint: Color): Map<Jack, Color> = jackLights(st.commands.filter { acting(it.slot) != null }, usbMidi, -1, tint)
}

/** The jacks a command of that kind leaves by: the MIDI jack (and USB, where the unit sends its MIDI there too), USB for a keystroke, none for what the unit obeys itself. */
internal fun jacksOf(type: Int, usbMidi: Boolean?): List<Jack> = when (Commands.target(type)) {
    Commands.Target.MIDI -> if (usbMidi == true) listOf(Jack.MIDI_OUT, Jack.USB) else listOf(Jack.MIDI_OUT)
    Commands.Target.USB -> listOf(Jack.USB)
    else -> emptyList()
}

/**
 * The jacks to light on the drawing: every jack a command of this preset goes out by, and the jack the pedals and FS4/FS5 are
 * plugged in, ringed in [inUse]; and the jacks of the place in [focus] (the one open, or under a finger; -1 for none) in its
 * command's own colour, so the eye goes from the place along its line to where it leaves.
 */
internal fun jackLights(commands: List<Preset.Command>, usbMidi: Boolean?, focus: Int, inUse: Color): Map<Jack, Color> = buildMap {
    for (c in commands) if (c.type != 0) for (j in jacksOf(c.type, usbMidi)) put(j, inUse)
    if (commands.any { it.slot in 9..12 && it.type != 0 }) put(Jack.EXP, inUse)
    commands.firstOrNull { it.slot == focus && it.type != 0 }?.let { c -> for (j in jacksOf(c.type, usbMidi)) put(j, Commands.colour(c.type)) }
}

/**
 * The preset's Command Center, laid out on a drawing of the unit: each thing that fires a command is a place on it, lit in its
 * command's colour and saying in a few letters what it sends, with a line to the jack the command goes out by. At rest the lines
 * are thin and dim, so a preset with a command in every place still reads as the unit and its places; the line of the place that
 * is open, or under a finger, is drawn bright over the others, and its jack lights in the command's colour. The six Instant
 * commands (sent as the preset loads) are lightning slots beside the screen, FS1 to FS3 are the unit's own footswitches, and
 * FS4, FS5, EXP 1 and EXP 2 hang from the EXP 1/2 · FS 4/5 jack's tip and ring. A tap on one opens it: a footswitch by what a
 * press and what a hold do ([FootswitchPanel]), the others as their command ([CommandEditor]).
 *
 * The same as a list, a line a command, is a key away: the quickest way to read a whole preset, and a way in that needs no
 * drawing. What a slot is given goes to the unit as it did before ([FsActions.setCommand]).
 */
@Composable
internal fun CommandCenter(st: UiState, labels: Labels, defs: List<Settings.Def>, blocks: Refs, actions: FsActions, onClose: () -> Unit,
                           start: Int = -1, startHeld: Boolean = false, startList: Boolean = false, clip: CommandClip = CommandClip()) {
    var selected by rememberSaveable { mutableStateOf(start) }
    var held by rememberSaveable { mutableStateOf(startHeld) }
    var list by rememberSaveable { mutableStateOf(startList) }
    val window = windowClass()
    // the drawing with its lines needs a tablet's width; a pane beside it, a tablet lying down
    val wide = window.width >= 760.dp && !window.compactHeight
    val beside = window.expandedWidth && !window.compactHeight
    // all of it is the open preset's, by its name, and is kept by saving it
    val intro = stringResource(R.string.cmd_intro, presetSaid(st))
    val holds = remember(defs, st.settings, st.controllers, st.switches, st.commands, st.writesOwnSettings) { Holds(defs, st) }
    val scene = Scene(st, labels, holds, blocks, LocalResources.current, selected) { slot, h -> if (st.commands.getOrNull(slot) != null) { selected = slot; held = h } }

    @Composable
    fun Open(modifier: Modifier, rolls: Boolean = true) = Column(modifier) {
        SourceTitle(selected) { selected = -1 }
        SlotClip(st, selected, clip)
        Column((if (rolls) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            // what is not sent yet was meant for the preset it was written on
            key(selected, held, st.preset) {
                if (selected in 6..10) FootswitchPanel(selected - 5, st, defs, labels, blocks, actions, startHeld = held)
                else st.commands.getOrNull(selected)?.let { c ->
                    SettingsCard(Commands.whenText(scene.res, c.slot).replaceFirstChar { it.uppercase() }, Commands.colour(c.type)) {
                        if (selected in 11..12) Given(blocks.toggledBy(selected - 10), blocks.byPedal(selected - 10), blocks, "", actions.show)
                        CommandEditor(c, labels, scene.usbMidi, Modifier.padding(top = 4.dp)) { type, values -> actions.setCommand(c.slot, type, values) }
                    }
                }
            }
        }
    }

    // in a window with no room beside the drawing, an open command takes the screen; back comes back to the drawing
    if (!wide && selected >= 0) {
        BackHandler { selected = -1 }
        Open(Modifier.fillMaxSize())
        return
    }
    Column(Modifier.fillMaxSize()) {
        // what this screen is, in a sentence: beside its name where the line has the room, under it where it has not
        val keys = !window.compactWidth
        ScreenTitle(stringResource(R.string.cmd_title), onClose) {
            if (beside) Text(intro, Modifier.weight(2.6f).padding(horizontal = 16.dp).alpha(0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (keys) ViewKeys(list) { list = it }
            AllClip(st, clip)
        }
        HorizontalDivider()
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!beside) Text(intro, Modifier.widthIn(max = 900.dp).alpha(0.85f), style = if (wide) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall)
                if (!keys) ViewKeys(list) { list = it }
                if (scene.empty) Text(stringResource(R.string.cmd_empty), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (list) CommandList(scene) else if (wide) Stage(scene) else Stacked(scene)
                if (scene.usbMidi == true && st.commands.any { Commands.target(it.type) == Commands.Target.MIDI }) Text(stringResource(R.string.cmd_usb_midi_note), Modifier.alpha(0.65f), style = MaterialTheme.typography.bodySmall)
                if (wide && !beside) { if (selected >= 0) Open(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest), rolls = false) else Legend(scene) }
                if (!wide && holds.known) SettingsCard(stringResource(R.string.hold_virtual_title), FS_TINT, intro = stringResource(R.string.hold_virtual_note)) { HeldBehind(holds, labels, Modifier.padding(top = 6.dp)) }
            }
            if (beside) Column(Modifier.width(452.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                if (selected >= 0) Open(Modifier.fillMaxSize()) else Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { Legend(scene) }
            }
        }
    }
}

/** What the screen can do with a command besides setting it: copy and paste one or all, clear all. */
internal class CommandClip(val copy: (slot: Int) -> Unit = {}, val paste: (slot: Int) -> Unit = {}, val copyAll: () -> Unit = {}, val pasteAll: () -> Unit = {}, val clearAll: () -> Unit = {})

/** Under an open slot's name: its command copied, or the one copied pasted here, where the slot offers that kind. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotClip(st: UiState, slot: Int, clip: CommandClip) = FlowRow(Modifier.padding(horizontal = 8.dp)) {
    val copied = st.commandClip.singleOrNull()
    TextButton(onClick = { clip.copy(slot) }, enabled = (st.commands.getOrNull(slot)?.type ?: 0) != 0) { Text(stringResource(R.string.cmd_copy)) }
    TextButton(onClick = { clip.paste(slot) }, enabled = copied != null && copied.type in Commands.offered(slot)) {
        Text(if (copied == null) stringResource(R.string.cmd_paste) else stringResource(R.string.cmd_paste_what, Commands.name(copied.type)))
    }
}

/** The menu at the end of the screen's title: all the commands at once. */
@Composable
private fun AllClip(st: UiState, clip: CommandClip) = Box {
    var open by remember { mutableStateOf(false) }
    var clearing by remember(st.preset) { mutableStateOf(false) }
    val menuText = stringResource(R.string.menu)
    val any = st.commands.any { it.type != 0 }
    Box(Modifier.padding(start = 8.dp).size(44.dp).clip(CircleShape).clickable { open = true }.semantics { contentDescription = menuText }, contentAlignment = Alignment.Center) {
        Text("⋮", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(text = { Text(stringResource(R.string.cmd_copy_all)) }, enabled = any, onClick = { open = false; clip.copyAll() })
        DropdownMenuItem(text = { Text(stringResource(R.string.cmd_paste_all)) }, enabled = st.commandClip.size > 1, onClick = { open = false; clip.pasteAll() })
        DropdownMenuItem(text = { Text(stringResource(R.string.cmd_clear_all)) }, enabled = any, onClick = { open = false; clearing = true })
    }
    if (clearing) AppDialog(onDismissRequest = { clearing = false },
        title = { Text(stringResource(R.string.cmd_clear_all_title)) },
        text = { Text(stringResource(R.string.cmd_clear_all_text)) },
        confirmButton = { TextButton(onClick = { clearing = false; clip.clearAll() }) { Text(stringResource(R.string.clear_blocks_go)) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.cancel)) } })
}

/** The drawing or the list: two keys. */
@Composable
private fun ViewKeys(list: Boolean, onPick: (Boolean) -> Unit) =
    Segmented(stringResource(R.string.cmd_view), listOf(0 to stringResource(R.string.cmd_view_unit), 1 to stringResource(R.string.cmd_view_list)), if (list) 1 else 0, true, MaterialTheme.colorScheme.primary) { onPick(it == 1) }

/** The name of what is open, and the way back: a footswitch in its ring, a lightning slot, a pedal. */
@Composable
private fun SourceTitle(slot: Int, onClose: () -> Unit) {
    if (slot in 6..10) { FootswitchTitle(slot - 5, onClose); return }
    val back = stringResource(R.string.fs_panel_close)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClose).semantics(mergeDescendants = true) { contentDescription = back }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹", style = MaterialTheme.typography.headlineSmall)
        Glyph(if (slot < 6) "bolt" else "EXP Pedals", MaterialTheme.colorScheme.primary, Modifier.padding(start = 12.dp).size(26.dp))
        Text(Commands.slotName(slot), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

/** A small heading with its drawing: what the places under it have in common. */
@Composable
private fun Heading(glyph: String, text: String, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Glyph(glyph, MaterialTheme.colorScheme.primary, Modifier.size(16.dp).clearAndSetSemantics {})
    Caps(text, Modifier.padding(start = 6.dp).semantics { heading() })
}

/**
 * A place that fires a command, as a cell: lit in its command's colour with the command in a few letters, or dim with a "+".
 * A footswitch says what a press does and what a hold does, on a line each. [target]: say where the command goes, where no
 * line is drawn to show it.
 */
@Composable
private fun SourceChip(scene: Scene, slot: Int, modifier: Modifier = Modifier, target: Boolean = false, tall: Boolean = false, touch: MutableInteractionSource? = null) {
    val n = slot - 5
    val fs = slot in 6..10
    val tint = scene.colour(slot)
    val chosen = scene.selected == slot
    val press = if (fs) pressShort(scene.res, scene.labels, scene.holds, n, scene.blocks) else scene.short(slot)
    val hold = if (fs) holdShort(scene.res, scene.labels, scene.holds, n, scene.blocks) else null
    val name = Commands.slotName(slot)
    val none = stringResource(R.string.cmd_none)
    val pressed = stringResource(R.string.commands_press)
    val heldText = stringResource(R.string.commands_hold)
    val said = if (fs) "$name. $pressed: ${press.ifEmpty { none }}" + (hold?.let { ". $heldText: ${it.ifEmpty { none }}" } ?: "") else "$name: ${press.ifEmpty { none }}"
    val to = scene.acting(slot)?.let { targetText(Commands.target(it.type)) }.orEmpty()
    val shape = RoundedCornerShape(10.dp)
    val edge = tint ?: MaterialTheme.colorScheme.outline
    val lit = tint != null || press.isNotEmpty() || !hold.isNullOrEmpty()
    Row(modifier.heightIn(min = 44.dp).height(IntrinsicSize.Min).shadow(if (chosen) 10.dp else 0.dp, shape, ambientColor = edge, spotColor = edge).clip(shape)
        .background(Brush.verticalGradient(if (lit) listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh) else listOf(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.surfaceContainerLow)))
        .border(if (chosen) 2.dp else 1.dp, if (chosen) (tint ?: MaterialTheme.colorScheme.primary) else edge.copy(alpha = if (tint != null) 0.6f else 0.45f), shape)
        .clickable(interactionSource = touch, indication = LocalIndication.current, role = Role.Button) { scene.onPick(slot, false) }.semantics(mergeDescendants = true) { contentDescription = said },
        verticalAlignment = if (fs && tall) Alignment.Top else Alignment.CenterVertically) {   // the three under the drawing keep their names on one line
        Box(Modifier.width(5.dp).fillMaxHeight().background(tint ?: MaterialTheme.colorScheme.outline.copy(alpha = if (lit) 0.7f else 0.3f)))
        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp).clearAndSetSemantics {}) {
            @Composable fun Line(head: String, text: String, dim: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) {
                Caps(head, Modifier.padding(end = 6.dp), colour = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                Text(text.ifEmpty { "+" }, Modifier.alpha(if (dim) 0.5f else 1f), maxLines = if (tall || target) 2 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    lineHeight = MaterialTheme.typography.labelMedium.lineHeight)
            }
            if (fs && tall) {
                // a footswitch under the drawing: its name, then what a press and what a hold do, each under its word
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    if (tint != null) Glyph(Commands.glyph(scene.command(slot)!!.type), tint, Modifier.size(16.dp))
                }
                for ((head, text) in listOfNotNull(pressed to press, hold?.let { heldText to it })) {
                    Caps(head, Modifier.padding(top = 3.dp))
                    Text(text.ifEmpty { stringResource(R.string.fs_choose) }, Modifier.alpha(if (text.isEmpty()) 0.7f else 1f), minLines = if (head == pressed) 2 else 1, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        lineHeight = MaterialTheme.typography.labelMedium.lineHeight)
                }
            } else {
                Line(if (slot < 6) "⚡${slot + 1}" else name, press, press.isEmpty())
                if (fs && target && !hold.isNullOrEmpty()) Line(heldText, hold, false)
            }
            if (target && !tall && to.isNotEmpty()) Text(to, Modifier.alpha(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        if (tint != null && !(fs && tall)) Glyph(Commands.glyph(scene.command(slot)!!.type), tint, Modifier.padding(end = 8.dp).size(20.dp).clearAndSetSemantics {})
    }
}

/** What the tip and the ring of the EXP 1/2 · FS 4/5 jack are set to on this unit, when its settings were read. */
@Composable
private fun jackSaid(scene: Scene): String? {
    val tip = scene.holds.text(95) ?: return null
    val ring = scene.holds.text(96) ?: return null
    return stringResource(R.string.cmd_jack_set, tip, ring)
}

private val PANELS = listOf(Jack.LEFT, Jack.REAR, Jack.RIGHT)

@Composable
private fun faces() = listOf(stringResource(R.string.cmd_face_left), stringResource(R.string.cmd_face_rear), stringResource(R.string.cmd_face_right))

/** The light of each of the unit's three footswitches: its command's colour, the one the preset chose for it, its block's, that of a value it moves, or none. */
private fun rings(scene: Scene) = (1..3).map { n -> if (scene.holds.taken(n) != null) null else scene.colour(n + 5)
    ?: scene.st.switches.filter { it.switch == n - 1 && it.colour != 0 }.minByOrNull { it.place }?.let { LED.getOrNull(it.colour) }?.takeIf { it != Color.Transparent }
    ?: scene.holds.cells(n).firstOrNull()?.let { c -> scene.blocks.firstOrNull { it.cell == c } }?.let { colour(it.category) }
    ?: VALUE_LED.takeIf { scene.blocks.by(n).isNotEmpty() } }

/**
 * The drawing, where the window is a tablet's: the jacks along the top, the unit under them with its footswitches named below
 * it, the lightning slots and the jack's four places in a column beside the screen, and a line from each command to the jack
 * it leaves by (or into the screen, for one the unit obeys itself). Everything is placed by measure, so the lines meet their ends.
 *
 * The lines rest thin and dim, all one grey: with a command in every place they are a loom of thirteen, and in thirteen colours
 * they were what the eye saw first. The one of the place in focus (open, or with a finger or a pointer on it) is drawn last,
 * thick and in its command's colour, and the jack strip lights that command's jack in the same colour over the ones in use.
 */
@Composable
private fun Stage(scene: Scene) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val w = maxWidth
    val strip = JackStrip.HEIGHT
    val y0 = strip + 46.dp
    val column = if (w < 800.dp) 216.dp else 232.dp
    val gutter = 44.dp
    val unitX = column + gutter
    val unitW = minOf(w - unitX, 500.dp)
    val unitH = unitW * UnitShape.HEIGHT
    val row = 46.dp
    val jackY = y0 + 20.dp + row * 6 + 10.dp
    val chipsY = y0 + unitH + 8.dp
    val height = maxOf(jackY + 46.dp + row * 4, chipsY + 118.dp)
    val centres = JackStrip.centres(PANELS, w)
    val tint = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    val jackSources = listOf(9, 11, 10, 12)          // the tip's two, then the ring's
    // the place a finger (or a pointer) is on, while it is: its line shows before the place opens
    val touches = remember { List(Commands.SLOTS) { MutableInteractionSource() } }
    val touched = touches.map { it.collectIsPressedAsState().value || it.collectIsHoveredAsState().value }.indexOf(true)
    val focus = if (touched >= 0) touched else scene.selected
    fun columnY(slot: Int): Dp = if (slot < 6) y0 + 20.dp + row * slot + 22.dp else jackY + 46.dp + row * jackSources.indexOf(slot) + 22.dp
    Box(Modifier.width(w).height(height)) {
        JackStrip(PANELS, Modifier.width(w), faces(), jackLights(scene.st.commands.filter { scene.acting(it.slot) != null }, scene.usbMidi, focus, tint.copy(alpha = 0.55f)), stringResource(R.string.cmd_jacks_said))
        // the unit
        Box(Modifier.offset(unitX, y0).width(unitW)) { UnitTop(rings = rings(scene), chosen = scene.selected - 6) }
        // the lines, over the unit and under the cells
        Canvas(Modifier.width(w).height(height).clearAndSetSemantics {}) {
            val u = unitW.toPx()
            val ux = unitX.toPx()
            val uy = y0.toPx()
            val screen = UnitShape.screen(u)
            val end = (strip - 7.dp).toPx()
            var lane = 0
            // every line is laid first, in its lane, then drawn: the dim ones, and over them the one in focus
            val wires = mutableListOf<Triple<Int, Path, Offset>>()
            fun draw(slot: Int, path: Path, dot: Offset) {
                val colour = Commands.colour(scene.command(slot)!!.type)
                val corners = PathEffect.cornerPathEffect(7.dp.toPx())
                if (slot != focus) {
                    drawPath(path, rest, style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, pathEffect = corners))
                    drawCircle(rest, 2.dp.toPx(), dot)
                } else {
                    drawPath(path, colour.copy(alpha = 0.25f), style = Stroke(8.dp.toPx(), cap = StrokeCap.Round, pathEffect = corners))
                    drawPath(path, colour, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = corners))
                    drawCircle(colour, 4.dp.toPx(), dot)
                }
            }
            fun wire(slot: Int, from: Offset, up: Float, screenAt: Offset) {
                val c = scene.acting(slot) ?: return
                val jack = when (Commands.target(c.type)) { Commands.Target.MIDI -> Jack.MIDI_OUT; Commands.Target.USB -> Jack.USB; else -> null }
                val k = lane++
                val path = Path().apply {
                    moveTo(from.x, from.y)
                    if (jack != null) {
                        val jx = centres.getValue(jack).toPx() + (k - 3) * 1.5.dp.toPx()
                        val ty = strip.toPx() + 7.dp.toPx() + k * 2.8.dp.toPx()
                        lineTo(up, from.y); lineTo(up, ty); lineTo(jx, ty); lineTo(jx, end)
                    } else { lineTo(up, from.y); lineTo(up, screenAt.y); lineTo(screenAt.x, screenAt.y) }
                }
                wires += Triple(slot, path, if (jack != null) Offset(centres.getValue(jack).toPx() + (k - 3) * 1.5.dp.toPx(), end) else screenAt)
            }
            // from the column: out by the gutter between it and the unit
            for (slot in (0..5) + jackSources) {
                val y = columnY(slot).toPx()
                wire(slot, Offset(column.toPx(), y), column.toPx() + 6.dp.toPx() + lane * 3.5.dp.toPx(), Offset(ux + screen.left, (uy + screen.top + 10.dp.toPx() + lane * 5.dp.toPx())))
            }
            // from a footswitch: up the unit where it has nothing drawn, or into the foot of the screen
            for (i in 0..2) {
                val fs = UnitShape.footswitch(i, u, false)
                val from = Offset(ux + fs.x, uy + fs.y - UnitShape.FS_R * u)
                val c = scene.acting(i + 6) ?: continue
                val jack = when (Commands.target(c.type)) { Commands.Target.MIDI -> Jack.MIDI_OUT; Commands.Target.USB -> Jack.USB; else -> null }
                val k = lane++
                val up = ux + listOf(0.07f, 0.502f, 0.965f)[i] * u
                val bar = uy + UnitShape.BAR * u - 3.dp.toPx()
                val foot = Offset(ux + (0.2f + 0.1f * i) * u, uy + screen.bottom)
                val path = Path().apply {
                    moveTo(from.x, from.y); lineTo(up, bar)
                    if (jack != null) {
                        val jx = centres.getValue(jack).toPx() + (k - 3) * 1.5.dp.toPx()
                        val ty = strip.toPx() + 7.dp.toPx() + k * 2.8.dp.toPx()
                        lineTo(up, ty); lineTo(jx, ty); lineTo(jx, end)

                    } else { val under = uy + (UnitShape.SCREEN.bottom + 0.019f) * u; lineTo(up, under); lineTo(foot.x, under); lineTo(foot.x, foot.y) }
                }
                wires += Triple(i + 6, path, if (jack != null) Offset(centres.getValue(jack).toPx() + (k - 3) * 1.5.dp.toPx(), end) else foot)
            }
            for ((slot, path, dot) in wires) if (slot != focus) draw(slot, path, dot)
            for ((slot, path, dot) in wires) if (slot == focus) draw(slot, path, dot)
        }
        // the column: the lightning slots, then the jack's tip and ring
        Heading("bolt", stringResource(R.string.cmd_on_load), Modifier.offset(0.dp, y0).width(column))
        for (slot in 0..5) SourceChip(scene, slot, Modifier.offset(0.dp, columnY(slot) - 22.dp).width(column).height(44.dp), touch = touches[slot])
        Column(Modifier.offset(0.dp, jackY).width(column).height(46.dp)) {
            Heading("EXP Pedals", stringResource(R.string.cmd_jack))
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TrsPlug(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f), Modifier.size(76.dp, 20.dp))
                Caps(stringResource(R.string.fs_tip) + " · " + stringResource(R.string.fs_ring), Modifier.padding(start = 8.dp))
            }
        }
        for (slot in jackSources) SourceChip(scene, slot, Modifier.offset(0.dp, columnY(slot) - 22.dp).width(column).height(44.dp), touch = touches[slot])
        // the unit's footswitches: each a place to tap, and its cell under it
        val cell = minOf(unitW / 3 - 6.dp, 176.dp)
        for (i in 0..2) {
            val centre = unitX + unitW * UnitShape.FS_X[i]
            val reach = maxOf(48.dp, unitW * UnitShape.FS_R * 2)
            Box(Modifier.offset(centre - reach / 2, y0 + unitW * UnitShape.FS_Y - reach / 2).size(reach).clip(RoundedCornerShape(50)).clickable(interactionSource = touches[i + 6], indication = LocalIndication.current) { scene.onPick(i + 6, false) }.clearAndSetSemantics {})
            SourceChip(scene, i + 6, Modifier.offset((centre - cell / 2).coerceIn(unitX, unitX + unitW - cell), chipsY).width(cell), tall = true, touch = touches[i + 6])
        }
    }
}

/**
 * The same places where the window is a phone's: the jacks, the lightning slots, the unit cut to its bar of footswitches with
 * a cell under each, and the jack's four places, one under the other. No lines here: each cell says where its command goes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stacked(scene: Scene) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val w = maxWidth
    val tint = MaterialTheme.colorScheme.primary
    val across = maxOf(2, (w / 156.dp).toInt())
    @Composable
    fun Cells(slots: List<Int>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in slots.chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (slot in line) SourceChip(scene, slot, Modifier.weight(1f), target = true)
            repeat(across - line.size) { Box(Modifier.weight(1f)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val said = stringResource(R.string.cmd_jacks_said)
        Heading("Footswitches", stringResource(R.string.commands_switches))
        val unitW = minOf(w, if (windowClass().compactHeight) 320.dp else 440.dp)
        Column(Modifier.width(unitW).align(Alignment.CenterHorizontally)) {
            Box {
                UnitTop(rings = rings(scene), short = true, chosen = scene.selected - 6)
                for (i in 0..2) {
                    val reach = maxOf(48.dp, unitW * UnitShape.FS_R * 2)
                    val at = UnitShape.footswitch(i, 1f, true)
                    Box(Modifier.offset(unitW * at.x - reach / 2, unitW * at.y - reach / 2).size(reach).clip(RoundedCornerShape(50)).clickable { scene.onPick(i + 6, false) }.clearAndSetSemantics {})
                }
            }
            Row(Modifier.padding(top = 6.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..2) SourceChip(scene, i + 6, Modifier.weight(1f).fillMaxHeight(), target = true, tall = true)
            }
        }
        Heading("bolt", stringResource(R.string.commands_on_load))
        Cells((0..5).toList())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading("EXP Pedals", stringResource(R.string.cmd_jack))
            TrsPlug(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f), Modifier.padding(start = 10.dp).size(68.dp, 18.dp))
        }
        Cells(listOf(9, 11, 10, 12))
        jackSaid(scene)?.let { Text(it, Modifier.alpha(0.65f), style = MaterialTheme.typography.bodySmall) }
        // where the commands go out: the unit's jacks, the ones in use lit
        Heading("Ins/Outs", stringResource(R.string.cmd_out_by))
        if (w >= 560.dp) JackStrip(PANELS, names = faces(), lit = scene.lit(tint), said = said)
        else { JackStrip(listOf(Jack.REAR), names = listOf(faces()[1]), lit = scene.lit(tint), said = said); JackStrip(listOf(Jack.LEFT, Jack.RIGHT), names = listOf(faces()[0], faces()[2]), lit = scene.lit(tint)) }

    }
}

/** Every command of the preset on a line of its own, under what fires it: the whole preset read at once. */
@Composable
private fun CommandList(scene: Scene) {
    val none = stringResource(R.string.cmd_none)
    @Composable
    fun Line(slot: Int, head: String, text: String, type: Int, held: Boolean = false, to: String = "") = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
        .background(if (scene.selected == slot) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
        .clickable(role = Role.Button) { scene.onPick(slot, held) }.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val tint = if (type != 0) Commands.colour(type) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
        // a "+" only where there is nothing yet
        Glyph(if (type != 0 || text.isEmpty()) Commands.glyph(type) else if (held) "hold" else if (slot in 6..10) "Footswitches" else "EXP Pedals", if (type == 0 && text.isNotEmpty()) MaterialTheme.colorScheme.primary else tint, Modifier.size(22.dp).clearAndSetSemantics {})
        Text(head, Modifier.padding(start = 10.dp, end = 8.dp).width(124.dp), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 2)

        Text(text.ifEmpty { none }, Modifier.weight(1f).alpha(if (text.isEmpty()) 0.45f else 1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (to.isNotEmpty()) Text(to, Modifier.padding(start = 8.dp).alpha(0.6f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
    @Composable fun Slot(slot: Int, head: String) { val c = scene.command(slot); Line(slot, head, scene.short(slot), c?.type ?: 0, to = c?.let { targetText(Commands.target(it.type)) }.orEmpty()) }
    Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard(stringResource(R.string.commands_switches), FS_TINT) {
            for (n in 1..5) {
                val c = scene.acting(n + 5)
                Line(n + 5, "FS$n · " + stringResource(R.string.commands_press), pressShort(scene.res, scene.labels, scene.holds, n, scene.blocks), c?.type ?: 0, to = c?.let { targetText(Commands.target(it.type)) }.orEmpty())
                holdShort(scene.res, scene.labels, scene.holds, n, scene.blocks)?.let { Line(n + 5, "FS$n · " + stringResource(R.string.commands_hold), it, 0, held = true) }
            }
        }
        SettingsCard(stringResource(R.string.commands_pedals), Color(0xFFAB47BC)) { for (slot in 11..12) Slot(slot, Commands.slotName(slot)) }
        SettingsCard(stringResource(R.string.commands_on_load), MaterialTheme.colorScheme.primary) { for (slot in 0..5) Slot(slot, "⚡ ${slot + 1}") }
    }
}

/** What the drawing means, for when nothing is open: what fires a command, where its line goes, the kinds by their colours, and the footswitches behind a hold. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(scene: Scene) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SettingsCard(stringResource(R.string.cmd_legend), MaterialTheme.colorScheme.primary) {
        for ((glyph, text) in listOf("bolt" to R.string.cmd_legend_load, "Footswitches" to R.string.cmd_legend_fs, "EXP Pedals" to R.string.cmd_legend_jack, "Ins/Outs" to R.string.cmd_legend_line))
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(glyph, MaterialTheme.colorScheme.primary, Modifier.size(22.dp).clearAndSetSemantics {})
                Text(stringResource(text), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in listOf(1, 2, 4, 5, 6, 12, 14, 15, 16)) Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Commands.glyph(t), Commands.colour(t), Modifier.size(18.dp).clearAndSetSemantics {})
                Text(scene.labels(Commands.name(t)), Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
        jackSaid(scene)?.let { Text(it, Modifier.padding(top = 8.dp).alpha(0.65f), style = MaterialTheme.typography.bodySmall) }
    }
    if (scene.holds.known) SettingsCard(stringResource(R.string.hold_virtual_title), FS_TINT, intro = stringResource(R.string.hold_virtual_note)) { HeldBehind(scene.holds, scene.labels, Modifier.padding(top = 6.dp)) }
}
