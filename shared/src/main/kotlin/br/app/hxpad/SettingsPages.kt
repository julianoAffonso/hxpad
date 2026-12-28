package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.Mp
import br.app.hxpad.platform.LocalResources
import br.app.hxpad.platform.stringResource
import kotlin.math.ln
import kotlin.math.pow

/**
 * How the Global Settings are laid out: each page's settings in groups under a heading, a line of help for a setting whose
 * name does not say what it does, and the unit a number is in. The settings themselves are the catalog's (Settings.kt); a
 * setting no group names is still shown, in a last group: nothing the catalog has is ever left out.
 */
internal object SettingsPages {
    /** [title] is null where the page is one group: its name is the page's, which is in sight already. */
    class Group(val title: Int?, val ids: List<Int>, val intro: Int? = null)

    /** The pages that are cards of lines; Ins/Outs, Footswitches and Global EQ are drawings of their own. */
    val GROUPS: Map<String, List<Group>> = mapOf(
        "Preferences" to listOf(Group(R.string.set_g_signal, listOf(81, 127, 136, 65)), Group(R.string.set_g_snapshots, listOf(73, 103, 27)), Group(R.string.fs_jack, listOf(95, 96, 68, 69))),
        "EXP Pedals" to listOf(Group(R.string.set_g_pedals, listOf(66, 71), R.string.set_h_66)),
        "MIDI/Tempo" to listOf(Group(R.string.set_g_midi, listOf(9, 10, 11)), Group(R.string.set_g_clock, listOf(13, 76)), Group(R.string.set_g_pc, listOf(12, 77, 135)), Group(R.string.set_g_tempo, listOf(14, 15))),
        "Displays" to listOf(Group(R.string.set_g_leds, listOf(25, 26)), Group(R.string.set_g_meters, listOf(253, 254))),
        "DSP Usage Display" to listOf(Group(R.string.set_g_dsp, listOf(229, 227, 228), R.string.set_dsp_intro)),
        "More Blocks" to listOf(Group(null, listOf(245), R.string.set_more_intro)),
    )

    val HELP: Map<Int, Int> = mapOf(
        31 to R.string.set_h_31, 94 to R.string.set_h_94, 154 to R.string.set_h_154, 153 to R.string.set_h_153, 158 to R.string.set_h_158, 244 to R.string.set_h_244, 156 to R.string.set_h_244,
        81 to R.string.set_h_81, 73 to R.string.set_h_73, 65 to R.string.set_h_65, 95 to R.string.set_h_95, 96 to R.string.set_h_96, 103 to R.string.set_h_103, 127 to R.string.set_h_127,
        17 to R.string.set_h_17, 252 to R.string.set_h_252, 10 to R.string.set_h_10, 11 to R.string.set_h_11, 13 to R.string.set_h_13, 76 to R.string.set_h_76, 12 to R.string.set_h_12,
        77 to R.string.set_h_77, 135 to R.string.set_h_135, 14 to R.string.set_h_14, 25 to R.string.set_h_25, 26 to R.string.set_h_26, 253 to R.string.set_h_253, 202 to R.string.set_h_202,
    )

    /** As the unit and its panel print them: not translated. */
    val UNIT: Map<Int, String> = mapOf(153 to "dB", 15 to "BPM", 190 to "Hz", 193 to "Hz", 196 to "Hz", 199 to "Hz", 200 to "Hz", 192 to "dB", 195 to "dB", 198 to "dB")

    /** A page's colour, of the ones the HX Stomp lights its footswitches in: a page is told from the others as a block is. */
    fun colour(page: String) = when (page) {
        "Ins/Outs" -> Color(0xFF26C6DA)
        "Preferences" -> Color(0xFF7E57C2)
        "Footswitches" -> Color(0xFFE53935)
        "EXP Pedals" -> Color(0xFFAB47BC)
        "MIDI/Tempo" -> Color(0xFF2979FF)
        "Displays" -> Color(0xFFFF8F00)
        "DSP Usage Display" -> Color(0xFF2EBD59)
        "More Blocks" -> Color(0xFFFF6D3A)
        "Global EQ" -> Color(0xFFFDD835)
        else -> Color(0xFF90A4AE)
    }

    /** The page's groups with the settings the catalog has for each, and after them a group of the ones no group names. */
    fun groups(page: String, defs: List<Settings.Def>): List<Pair<Group, List<Settings.Def>>> {
        val by = defs.associateBy { it.id }
        val named = (GROUPS[page] ?: emptyList()).map { g -> g to g.ids.mapNotNull { by[it] } }.filter { it.second.isNotEmpty() }
        val placed = named.flatMap { it.second }.map { it.id }.toSet()
        val rest = defs.filter { it.id !in placed }
        return if (rest.isEmpty()) named else named + (Group(if (named.isEmpty()) null else R.string.settings_other, rest.map { it.id }) to rest)
    }
}

/** Cards side by side in [columns] columns where there is room, each going to the column that is shorter so far ([weights]: how tall each is, roughly). */
@Composable
internal fun Columns(columns: Int, weights: List<Int>, item: @Composable (Int) -> Unit) {
    val gap = 12.dp
    if (columns <= 1 || weights.size <= 1) {
        // a single card on a wide page keeps a width a line reads across
        Column(Modifier.widthIn(max = 680.dp), verticalArrangement = Arrangement.spacedBy(gap)) { for (i in weights.indices) item(i) }
        return
    }
    val heights = IntArray(columns)
    val into = List(columns) { mutableListOf<Int>() }
    for (i in weights.indices) { val c = heights.indices.minBy { heights[it] }; into[c] += i; heights[c] += weights[i] + 2 }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        for (c in into) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) { for (i in c) item(i) }
    }
}

/** A page of cards: the page's groups, each with its heading. */
@Composable
internal fun GroupsPage(page: String, defs: List<Settings.Def>, look: SettingsLook, columns: Int) {
    val groups = SettingsPages.groups(page, defs)
    Columns(columns, groups.map { it.second.size }) { i ->
        val (g, list) = groups[i]
        SettingsCard(g.title?.let { stringResource(it) }.orEmpty(), look.tint, intro = g.intro?.let { stringResource(it) }) { SettingsList(list, look) }
    }
}

/** What the page's drawing has no place for (a setting a later firmware adds to it): a last card, so it is still there. */
@Composable
private fun Rest(defs: List<Settings.Def>, placed: Set<Int>, look: SettingsLook, title: String = stringResource(R.string.settings_other)) {
    val rest = defs.filter { it.id !in placed }
    if (rest.isNotEmpty()) SettingsCard(title, look.tint) { SettingsList(rest, look) }
}

/** An end of the signal's way: the jacks themselves, as the unit has them printed, lit in the page's colour. */
@Composable
private fun Node(jacks: List<Jack>, tint: Color) = JackStrip(listOf(jacks), Modifier.width(maxOf(84.dp, 62.dp * jacks.size)), lit = jacks.associateWith { tint })

/**
 * Ins/Outs as the signal goes: in at the input, out and back by Send/Return, out at the main outputs, with the USB audio beside
 * the input and the phones beside the outputs. Each station on the rail is the unit's own jacks, drawn as they are printed on
 * its back and sides, and under them the card of the settings that are those jacks': their level, their kind, what they listen
 * to. [across]: the three stations side by side, where the window has the room.
 */
@Composable
internal fun InsOutsPage(defs: List<Settings.Def>, look: SettingsLook, across: Boolean) {
    val by = defs.associateBy { it.id }
    val rail = MaterialTheme.colorScheme.outline
    val gap = 12.dp
    val node = JackStrip.BARE
    val placed = setOf(31, 153, 2, 3, 154, 94, 158, 244, 156)        // 156: Line 6's Volume Controls, where a customised firmware has 244

    /** [first]: nothing above it in its column; [tap]: it hangs from the rail (USB, the phones) and is not on the signal's way. */
    @Composable
    fun Station(jacks: List<Jack>, title: String, ids: List<Int>, first: Boolean, tap: Boolean = false) {
        val mine = ids.mapNotNull { by[it] }
        if (mine.isEmpty()) return
        Column(Modifier.fillMaxWidth().drawBehind {
            val x = size.width / 2
            val w = 3.dp.toPx()
            val dashes = if (tap) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx())) else null
            // from what is above to these jacks, and from the jacks down to their settings
            if (!first) drawLine(rail.copy(alpha = if (tap) 0.5f else 1f), Offset(x, -gap.toPx()), Offset(x, 2.dp.toPx()), w, StrokeCap.Round, dashes)
            drawLine(rail, Offset(x, node.toPx() - 2.dp.toPx()), Offset(x, node.toPx() + 10.dp.toPx()), w)
        }, horizontalAlignment = Alignment.CenterHorizontally) {
            Node(jacks, look.tint)
            SettingsCard(title, look.tint, Modifier.padding(top = 8.dp)) {
                for (d in mine) {
                    if (isKnob(d, look.values[d.id])) Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingKnob(d, look, width = look.ring + 56.dp)
                        helpOf(d)?.let { Text(it, Modifier.padding(start = 10.dp).alpha(0.65f), style = MaterialTheme.typography.bodySmall) }
                    } else SettingLine(d, look)
                }
            }
        }
    }
    @Composable fun Input(first: Boolean = true) = Station(listOf(Jack.INPUT_L, Jack.INPUT_R), stringResource(R.string.set_io_input), listOf(31), first)
    @Composable fun Loop(first: Boolean) = Station(listOf(Jack.SEND, Jack.RETURN_L, Jack.RETURN_R), "Send/Return", listOf(2, 3, 154), first)
    @Composable fun Output(first: Boolean) = Station(listOf(Jack.OUTPUT_L, Jack.OUTPUT_R), stringResource(R.string.set_io_output), listOf(94), first)
    @Composable fun Usb() = Station(listOf(Jack.USB), stringResource(R.string.set_io_usb), listOf(153), first = false, tap = true)
    @Composable fun Phones() = Station(listOf(Jack.PHONES), stringResource(R.string.set_io_phones), listOf(158, 244, 156), first = false, tap = true)

    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        if (across) Row(Modifier.fillMaxWidth().drawBehind {
            // the rail from the input's jacks to the output's, through Send/Return's, with the way it goes
            val column = (size.width - 2 * gap.toPx()) / 3
            val y = node.toPx() / 2
            drawLine(rail, Offset(column / 2, y), Offset(size.width - column / 2, y), 3.dp.toPx(), StrokeCap.Round)
            val a = 5.dp.toPx()
            for (x in listOf(size.width / 3, size.width * 2 / 3)) drawPath(Path().apply { moveTo(x - a, y - a); lineTo(x, y); lineTo(x - a, y + a) }, rail,
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }, horizontalArrangement = Arrangement.spacedBy(gap)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) { Input(); Usb() }
            Column(Modifier.weight(1f)) { Loop(true) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) { Output(true); Phones() }
        } else Column(Modifier.widthIn(max = 680.dp), verticalArrangement = Arrangement.spacedBy(gap)) { Input(); Loop(false); Output(false); Usb(); Phones() }
        Rest(defs, placed, look)
    }
}

/** What the Footswitches page needs beyond its settings to open a footswitch whole: the preset's state and where a change goes. */
internal class FsContext(val st: UiState, val raw: List<Settings.Def>, val labels: Labels, val blocks: Refs, val actions: FsActions,
                         /** the footswitch the page comes with open (0 none), and whether at its hold; [onStarted] once it has, so that it is once */ val start: Pair<Int, Boolean> = 0 to false, val onStarted: () -> Unit = {})

/**
 * The footswitches on a drawing of the unit: the three on its bar, the two of the EXP 1/2 · FS 4/5 jack at the tip and the ring
 * of its plug, and the five more a customised firmware has, which exist only for a held footswitch to act as. Under each, what
 * a press does (its function on the unit, where it has one) and what a hold does, in plain words: a tap on the footswitch or
 * on its hold opens it whole ([FootswitchDialog]), where a hold is chosen by its result.
 */
@Composable
internal fun FootswitchesPage(defs: List<Settings.Def>, look: SettingsLook, width: Dp, short: Boolean = false, context: FsContext) {
    val by = defs.associateBy { it.id }
    val edge = MaterialTheme.colorScheme.outline
    val used = setOf(97, 98, 99, 210, 211, 212, 213, 214, 218, 219, 220, 221, 222)
    val byMode = stringResource(R.string.fs_by_mode)
    val res = LocalResources.current
    val holds = remember(context.raw, context.st.settings, context.st.controllers, context.st.switches, context.st.commands, context.st.writesOwnSettings) { Holds(context.raw, context.st) }
    LaunchedEffect(Unit) { context.onStarted() }
    var open by remember(context.st.preset) { mutableStateOf(context.start) }      // the footswitch that is open, and whether at its hold: its press and hold are this preset's

    @Composable
    fun Function(n: Int, label: String, id: Int?) = Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Caps(label, Modifier.padding(bottom = 3.dp))
        val d = id?.let { by[it] }
        val name = stringResource(R.string.fs_function, "FS$n", label)
        val v = d?.let { look.values[it.id] }
        val now = number(v)
        @Composable fun Said(text: String, strong: Boolean) = Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) { contentDescription = name }, contentAlignment = Alignment.Center) {
            Text(text, Modifier.alpha(if (strong) 1f else 0.65f), textAlign = TextAlign.Center, maxLines = 2, style = MaterialTheme.typography.labelMedium, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
        }
        when {
            d == null -> Said(byMode, false)
            v == null || now == null -> Said("…", false)
            d.readonly -> Said(d.options.firstOrNull { it.first == now }?.second ?: now.toString(), true)
            else -> Picker(name, d.options, now, enabled = true, modifier = Modifier.fillMaxWidth(), small = true) { look.onChange(d.id, typed(v, it)) }
        }
    }

    /** What a hold of the footswitch does, in plain words, on a key that opens the footswitch at its hold. */
    @Composable
    fun Hold(n: Int) = Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val label = stringResource(R.string.fs_hold)
        Caps(label, Modifier.padding(bottom = 3.dp))
        val name = stringResource(R.string.fs_function, "FS$n", label)
        val text = everywhere(res, context.labels, holds, context.st, context.raw, n, held = true) ?: "…"
        val shape = RoundedCornerShape(12.dp)
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape).border(1.dp, look.tint.copy(alpha = 0.6f), shape).clickable(role = Role.Button) { open = n to true }
            .semantics(mergeDescendants = true) { contentDescription = name; stateDescription = text }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f).clearAndSetSemantics {}, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            Text("›", Modifier.padding(start = 6.dp).alpha(0.7f).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
        }
    }

    /**
     * A footswitch: its name on a key that opens it, and what a press and a hold of it do. One of the jack ([caption]) or one
     * the unit does not have ([extra], in a broken ring, with the footswitch that presses it when held) is drawn here; the three
     * of the unit are on its drawing.
     */
    @Composable
    fun Switch(n: Int, press: Int?, hold: Int?, modifier: Modifier, caption: String? = null, extra: Boolean = false, drawn: Boolean = true) = Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (caption != null) Caps(caption, Modifier.padding(bottom = 4.dp))
        val cap = MaterialTheme.colorScheme.surfaceContainerHighest
        val ink = MaterialTheme.colorScheme.onSurface
        val said = if (extra) "FS$n" else stringResource(R.string.fs_said, "FS$n", everywhere(res, context.labels, holds, context.st, context.raw, n, held = false) ?: "…", everywhere(res, context.labels, holds, context.st, context.raw, n, held = true)?.ifEmpty { "—" } ?: "…")
        Column((if (extra) Modifier else Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open = n to false }).widthIn(min = 56.dp).heightIn(min = 44.dp)
            .semantics(mergeDescendants = true) { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (drawn) Box(Modifier.size(if (extra) 44.dp else 54.dp).drawBehind {
                val r = size.minDimension / 2
                drawCircle(look.tint, r - 2.dp.toPx(), style = Stroke(3.dp.toPx(), pathEffect = if (extra) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null))
                drawCircle(Brush.verticalGradient(listOf(ink.copy(alpha = 0.22f), cap)), r * 0.66f)
                drawCircle(edge, r * 0.66f, style = Stroke(1.5.dp.toPx()))
            }.clearAndSetSemantics {}, contentAlignment = Alignment.Center) { Text("$n", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall) }
            Text("FS$n" + if (extra) "" else "  ›", Modifier.padding(top = 2.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        // one the unit does not have: who presses it
        if (extra) holds.holders(n).let { by -> Caps(if (by.isEmpty()) res.getString(R.string.hold_virtual_free) else by.joinToString(" · ") { res.getString(R.string.hold_virtual_by, "FS$it") }, colour = if (by.isEmpty()) ink.copy(alpha = 0.5f) else look.tint) }
        Function(n, stringResource(R.string.fs_press), press)
        if (hold != null && by[hold] != null) Hold(n)
    }
    fun has(switches: List<Triple<Int, Int?, Int?>>) = switches.any { (_, p, h) -> by[p] != null || by[h] != null }

    val unit = listOf(Triple(1, null, 210), Triple(2, null, 211), Triple(3, 97, 212))
    val jack = listOf(Triple(4, 98, 213), Triple(5, 99, 214))
    val more = (6..10).map { Triple(it, 212 + it, null as Int?) }
    val body = Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer))

    /** The unit from above, and under each of its three footswitches what it does. */
    @Composable
    fun Pedal(modifier: Modifier) = Column(modifier.clip(RoundedCornerShape(22.dp)).background(body).border(1.dp, look.tint.copy(alpha = 0.3f), RoundedCornerShape(22.dp)).padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth(if (short) 0.6f else 0.78f).widthIn(max = 460.dp)) {
            val w = maxWidth
            UnitTop(rings = List(3) { look.tint }, short = short, chosen = open.first - 1)
            for (i in 0..2) {
                val at = UnitShape.footswitch(i, 1f, short)
                val reach = maxOf(48.dp, w * UnitShape.FS_R * 2)
                Box(Modifier.offset(w * at.x - reach / 2, w * at.y - reach / 2).size(reach).clip(CircleShape).clickable { open = (i + 1) to false }.clearAndSetSemantics {})
            }
        }
        Text(stringResource(R.string.fs_page_hint, presetSaid(context.st)), Modifier.padding(top = 8.dp).alpha(0.7f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) { for ((n, p, h) in unit) Switch(n, p, h, Modifier.weight(1f), drawn = false) }
    }

    /** The EXP 1/2 · FS 4/5 jack as the unit has it, and its plug: the tip one footswitch and the ring the other. */
    @Composable
    fun Jack(modifier: Modifier) = Column(modifier.clip(RoundedCornerShape(22.dp)).background(body).border(1.dp, look.tint.copy(alpha = 0.3f), RoundedCornerShape(22.dp)).padding(horizontal = 10.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            JackStrip(listOf(listOf(br.app.hxpad.Jack.EXP)), Modifier.width(88.dp), lit = mapOf(br.app.hxpad.Jack.EXP to look.tint))
            TrsPlug(look.tint, look.tint.copy(alpha = 0.55f), Modifier.padding(start = 12.dp).size(108.dp, 26.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Switch(4, jack[0].second, jack[0].third, Modifier.weight(1f), stringResource(R.string.fs_tip))
            Switch(5, jack[1].second, jack[1].third, Modifier.weight(1f), stringResource(R.string.fs_ring))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val side = width >= 700.dp && has(unit) && has(jack)
        if (side) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pedal(Modifier.weight(3f)); Jack(Modifier.weight(2f)) }
        else { if (has(unit)) Pedal(Modifier.fillMaxWidth()); if (has(jack)) Jack(Modifier.fillMaxWidth()) }
        if (has(more)) SettingsCard(stringResource(R.string.fs_more), look.tint, intro = stringResource(R.string.hold_virtual_note)) {
            val perRow = ((width - 28.dp) / 104.dp).toInt().coerceIn(2, 5)
            for (row in more.chunked(perRow)) Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                for ((n, p, h) in row) Switch(n, p, h, Modifier.weight(1f), extra = true)
                repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (defs.any { it.readonly && it.id in used }) Text(stringResource(R.string.on_unit_only_note), Modifier.alpha(0.6f), style = MaterialTheme.typography.bodySmall)
        Box(Modifier.widthIn(max = 680.dp)) { Rest(defs, used, look, stringResource(R.string.fs_general)) }
    }
    if (open.first > 0) FootswitchDialog(open.first, context.st, context.raw, context.labels, context.blocks, context.actions, startHeld = open.second, global = true) { open = 0 to false }
}

private const val EQ_LOW = 20f
private const val EQ_HIGH = 20000f
/** The drawing's height either way from 0 dB: the three bands at their most, one over the other, go past it and are cut there. */
private const val EQ_SPAN = 18f

/**
 * The Global EQ: its switch and where it acts, the curve its values make, and under the curve the knobs of its three bands and
 * of its two cuts. The curve is worked out from the same values the knobs show ([EqCurve]): turn one and it moves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlobalEqPage(defs: List<Settings.Def>, look: SettingsLook, width: Dp, short: Boolean) {
    val by = defs.associateBy { it.id }
    fun value(id: Int) = (look.values[id] as? Mp.F32)?.value
    val placed = setOf(203, 202, 199, 192, 190, 191, 195, 193, 194, 198, 196, 197, 200)
    val bands = listOf(Triple(190, 192, 191), Triple(193, 195, 194), Triple(196, 198, 197)).mapNotNull { (f, g, q) -> value(f)?.let { freq -> EqCurve.Band(freq, value(g) ?: 0f, value(q) ?: 1f) } }
    val lowCut = value(199) ?: Float.NaN
    val highCut = value(200) ?: Float.NaN
    val active = look.on[203]?.let { number(look.values[203]) == it } ?: true
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard("", look.tint) {
            val lines = look.copy(narrow = width < 520.dp)
            if (width >= 700.dp) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                by[203]?.let { Box(Modifier.weight(1f)) { SettingLine(it, lines) } }
                by[202]?.let { Box(Modifier.weight(1.6f)) { SettingLine(it, lines) } }
            } else { by[203]?.let { SettingLine(it, lines) }; by[202]?.let { SettingLine(it, lines) } }
            EqDrawing(lowCut, bands, highCut, active, look.tint, Modifier.fillMaxWidth().padding(top = 8.dp).height(if (short) 120.dp else if (width < 520.dp) 140.dp else 220.dp))
        }
        SettingsCard("", look.tint) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((title, ids) in listOf(R.string.set_eq_low to listOf(192, 190, 191), R.string.set_eq_mid to listOf(195, 193, 194), R.string.set_eq_high to listOf(198, 196, 197), R.string.set_eq_cuts to listOf(199, 200))) {
                    val mine = ids.mapNotNull { by[it] }
                    if (mine.isEmpty()) continue
                    // on a phone standing a band takes the line, its knobs spread over it
                    Column((if (width < 430.dp) Modifier.fillMaxWidth() else Modifier).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)).padding(horizontal = 6.dp, vertical = 8.dp)) {
                        Caps(stringResource(title), Modifier.padding(start = 6.dp), look.tint)
                        Row(if (width < 430.dp) Modifier.fillMaxWidth() else Modifier, horizontalArrangement = Arrangement.SpaceEvenly) { for (d in mine) if (isKnob(d, look.values[d.id])) SettingKnob(d, look.copy(ring = 64.dp), width = 82.dp) else Box(Modifier.widthIn(max = 220.dp)) { SettingLine(d, look.copy(narrow = true)) } }
                    }
                }
            }
            Text(stringResource(R.string.set_eq_note), Modifier.padding(top = 8.dp).alpha(0.6f), style = MaterialTheme.typography.bodySmall)
        }
        Rest(defs, placed, look)
    }
}

/** Where a frequency is across the drawing, 0 to 1: each octave as wide as the next, as the ear has them. */
private fun across(f: Float) = (ln(f / EQ_LOW) / ln(EQ_HIGH / EQ_LOW)).coerceIn(0f, 1f)

@Composable
private fun EqDrawing(lowCut: Float, bands: List<EqCurve.Band>, highCut: Float, active: Boolean, tint: Color, modifier: Modifier) {
    val said = stringResource(R.string.set_eq_curve)
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.onSurface
    val small = TextStyle(fontSize = 10.sp, color = ink.copy(alpha = 0.55f), fontWeight = FontWeight.Bold)
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).semantics { contentDescription = said }) {
        val left = 30.dp.toPx()
        val bottom = 16.dp.toPx()
        val w = size.width - left - 8.dp.toPx()
        val h = size.height - bottom - 6.dp.toPx()
        val top = 6.dp.toPx()
        fun x(f: Float) = left + w * across(f)
        fun y(db: Float) = top + h * (0.5f - db.coerceIn(-EQ_SPAN, EQ_SPAN) / (2 * EQ_SPAN))
        // the scale: a line a decade (and its 2 and 5, fainter), a line every 6 dB
        for (decade in listOf(10f, 100f, 1000f, 10000f)) for (m in listOf(1f, 2f, 5f)) {
            val f = decade * m
            if (f < EQ_LOW || f > EQ_HIGH) continue
            drawLine(grid.copy(alpha = if (m == 1f) 0.45f else 0.18f), Offset(x(f), top), Offset(x(f), top + h), 1.dp.toPx())
        }
        for ((f, text) in listOf(100f to "100", 1000f to "1k", 10000f to "10k")) measurer.measure(text, small).let { drawText(it, topLeft = Offset(x(f) - it.size.width / 2, top + h + 1.dp.toPx())) }
        for (db in listOf(-12f, -6f, 0f, 6f, 12f)) {
            drawLine(grid.copy(alpha = if (db == 0f) 0.7f else 0.18f), Offset(left, y(db)), Offset(left + w, y(db)), 1.dp.toPx())
            if (db % 12f == 0f) measurer.measure(if (db > 0) "+12" else if (db < 0) "−12" else "0 dB", small).let { drawText(it, topLeft = Offset(left - it.size.width - 4.dp.toPx(), y(db) - it.size.height / 2)) }
        }
        // the curve, from the values
        val colour = if (active) tint else ink.copy(alpha = 0.4f)
        val curve = Path()
        val area = Path().apply { moveTo(left, y(0f)) }
        val points = 240
        for (i in 0..points) {
            val f = EQ_LOW * (EQ_HIGH / EQ_LOW).pow(i / points.toFloat())
            val at = Offset(left + w * i / points, y(EqCurve.db(f, lowCut, bands, highCut)))
            if (i == 0) curve.moveTo(at.x, at.y) else curve.lineTo(at.x, at.y)
            area.lineTo(at.x, at.y)
        }
        area.lineTo(left + w, y(0f)); area.close()
        drawPath(area, colour.copy(alpha = 0.14f))
        drawPath(curve, colour, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // each band where it is: at its frequency, as high as its gain
        for (b in bands) {
            val at = Offset(x(b.freq), y(b.gain))
            drawCircle(colour, 5.dp.toPx(), at)
            drawCircle(ink, 5.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
        }
        // and each cut's corner, on the scale's foot
        for (f in listOf(lowCut, highCut)) if (!f.isNaN() && f in EQ_LOW..EQ_HIGH) drawLine(colour, Offset(x(f), top + h - 8.dp.toPx()), Offset(x(f), top + h), 3.dp.toPx(), StrokeCap.Round)
    }
}
