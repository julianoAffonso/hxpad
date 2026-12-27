package br.app.hxpad

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import br.app.hxpad.core.Blocks
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Blocked
import br.app.hxpad.core.Custom
import br.app.hxpad.core.FromB
import br.app.hxpad.core.JackIn
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Routes
import br.app.hxpad.core.Side
import br.app.hxpad.core.SymbolOf
import br.app.hxpad.core.ToB
import br.app.hxpad.core.blocked
import br.app.hxpad.core.custom
import br.app.hxpad.core.routes
import br.app.hxpad.platform.stringResource

/** The preset's routing as the screen shows it: what it is, or why it is custom, and what of the choices cannot be made. */
data class RouteState(val routes: Routes?, val custom: Custom?, val blocked: Map<Routes, Blocked>,
                      /** path A has blocks before the point where B leaves it */
                      val lateSplit: Boolean,
                      /** what each Return of B's own costs, in hundredths of a per cent of the DSP, by the catalog */
                      val returnCost: Map<FromB, Int> = emptyMap(),
                      /** what the split costs beside it, when that block is what makes path B; 0 while B is there */
                      val splitCost: Int = 0) {
    companion object {
        /** Every routing one choice away from `r`. */
        fun choices(r: Routes): List<Routes> = JackIn.entries.map { r.copy(fromA = it) } + Side.entries.map { r.copy(toA = it) } +
            FromB.entries.map { r.copy(fromB = it) } + ToB.entries.map { r.goingTo(it) }

        /** [cost]: of a model by its catalog's name; [dsp] is the unit's own count of the preset and [limit] its firmware's. */
        fun of(p: Preset, symbol: SymbolOf, maxBlocks: Int, dsp: Int, limit: Int, cost: (String) -> Int): RouteState {
            val now = p.routes(symbol)
            val returns = FromB.entries.mapNotNull { f -> f.symbol?.let { f to cost(it) } }.toMap()
            // a split Y is what the block opens when path B held nothing (`withOwnReturn`)
            val split = if (p.blocks.any { it.row == 1 }) 0 else cost(SPLIT_Y)
            fun room(c: Routes) = c.fromB == now?.fromB || returns[c.fromB]?.let { Blocks.fits(dsp, it + split, limit, 0) } != false
            val blocked = now?.let { r -> choices(r).mapNotNull { c -> (p.blocked(c, symbol, maxBlocks) ?: Blocked.NO_DSP.takeIf { c != r && !room(c) })?.let { c to it } }.toMap() } ?: emptyMap()
            val late = p.blocks.any { it.row == 1 } && p.blocks.any { it.row == 0 && it.cell < p.routingPosition(Preset.SPLIT) }
            return RouteState(now, p.custom(symbol), blocked, late, returns, split)
        }
    }
}

private const val SPLIT_Y = "HD2_AppDSPFlowSplitY"

/** A cost as the list of blocks writes it. */
internal fun dspShare(cost: Int): String = String.format(java.util.Locale.ROOT, "%.1f%%", cost / 100f)

/** The paths as the chain ends them when B does not come back to A: what A's end and B's end are called; null while they join. */
val UiState.ownEnds: Pair<String, String>? get() = if (ownSend) "OUT" to "SEND" else when (route?.routes?.toB) {
    ToB.MAIN_LEFT -> "R" to "L"
    ToB.MAIN_RIGHT -> "L" to "R"
    else -> null
}

/**
 * How the two paths go out, chosen where the split and the mixer are: one tap each, the same [Routes] as the Routing window.
 * On a custom routing none is chosen and why is said.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PathsOut(st: UiState, onPick: (Routes) -> Unit, modifier: Modifier = Modifier,
             /** in the Routing window: the four share the width (two rows on a phone) and the cables are told by its sentence */ inWindow: Boolean = false) {
    val route = st.route ?: return
    val r = route.routes
    Column(modifier.fillMaxWidth().padding(horizontal = if (inWindow) 0.dp else 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val choices = listOf(ToB.MIXER to R.string.paths_together, ToB.MAIN_RIGHT to R.string.paths_left_right,
            ToB.MAIN_LEFT to R.string.paths_right_left, ToB.SEND_BOTH to R.string.paths_send)
        val whys = LinkedHashSet<Blocked>()
        val wide = windowClass().width >= 700.dp
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), maxItemsInEachRow = if (inWindow && !wide) 2 else 4) {
            for ((to, name) in choices) {
                val chosen = r != null && (r.toB == to || to.send != null && r.toB?.send != null)
                val asked = r?.goingTo(to)
                val why = if (chosen || asked == null) null else route.blocked[asked]
                why?.let { whys += it }
                FilterChip(selected = chosen, enabled = asked != null && why == null, onClick = { if (!chosen && asked != null) onPick(asked) }, modifier = if (inWindow) Modifier.weight(1f) else Modifier,
                    label = { Text(stringResource(name), if (inWindow) Modifier.fillMaxWidth() else Modifier, textAlign = TextAlign.Center) })
            }
        }
        val said = when {
            r == null -> route.custom?.let { listOf(stringResource(R.string.route_custom) + ". " + stringResource(customText(it))) } ?: emptyList()
            r.toB?.leftToA != null -> if (inWindow) emptyList() else listOf(stringResource(R.string.route_cables))
            r.toB == null -> if (inWindow) emptyList() else listOf(stringResource(R.string.route_no_b))
            else -> whys.map { stringResource(blockedText(it)) }
        }
        for (s in said) Text(s, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

/** Global Setting 158, Phones Monitor: 1 the Main L/R, 2 the Send (its options in the settings catalog). */
private const val PHONES_MONITOR = 158

/** How many lines the preset has: one, the two rows as one of sixteen (HXtra's More Blocks), or two side by side. */
enum class Lines { ONE, LONG, TWO }

/** As the preset is, or as it was asked to be; null with a tail, which is none of the three. */
private val UiState.lines: Lines? get() = when {
    rows == Preset.SERIAL -> Lines.LONG
    rows != Preset.PARALLEL -> null
    wish != null || blocks.any { it.row == 1 } -> Lines.TWO
    else -> Lines.ONE
}

/**
 * The view's three steps, in the order of the sound: how many lines, what comes in, where it goes out. Each is one tap, and
 * the same [Routes] as the cards under "More options".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Steps(st: UiState, onPick: (Routes) -> Unit, onLines: (Lines) -> Unit, onWish: (FromB) -> Unit) {
    val route = st.route ?: return
    val r = route.routes
    val lines = st.lines
    val onB = st.blocks.any { it.row == 1 }
    @Composable
    fun Head(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    @Composable
    fun Why(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)
    @Composable
    fun Chips(content: @Composable () -> Unit) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    @Composable
    fun Chip(chosen: Boolean, can: Boolean, text: String, pick: () -> Unit) =
        FilterChip(selected = chosen, enabled = can || chosen, onClick = { if (!chosen) pick() }, label = { Text(text) })
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Head(R.string.lines_title)
        Chips {
            Chip(lines == Lines.ONE, !onB, stringResource(R.string.lines_one)) { onLines(Lines.ONE) }
            if (Preset.SERIAL in st.rowChoices) Chip(lines == Lines.LONG, true, stringResource(R.string.lines_long)) { onLines(Lines.LONG) }
            Chip(lines == Lines.TWO, true, stringResource(R.string.lines_two)) { onLines(Lines.TWO) }
        }
        if (onB && lines == Lines.TWO) Why(stringResource(R.string.lines_take_b))
        if (st.wish != null) Text(stringResource(R.string.lines_wait), fontWeight = FontWeight.Bold)
        if (lines == null) Why(stringResource(R.string.route_custom) + ". " + stringResource(R.string.route_custom_rows))
    }
    if (lines == Lines.LONG) { Why(stringResource(R.string.lines_long_ends)); return }
    if (lines == null) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Head(R.string.route_in)
        Chips {
            if (lines == Lines.TWO) for ((from, name) in listOf(FromB.SAME to R.string.route_one_instrument, FromB.RIGHT_SIDE to R.string.route_two_instruments)) {
                val asked = r?.copy(fromB = from)
                if (st.wish != null) Chip(st.wish == from, true, stringResource(name)) { onWish(from) }
                else Chip(r?.fromB == from, asked != null && route.blocked[asked] == null, stringResource(name)) { asked?.let(onPick) }
            } else for (j in JackIn.entries) {
                val asked = r?.copy(fromA = j)
                Chip(r?.fromA == j, asked != null && route.blocked[asked] == null, Preset.INPUTS.getValue(j.source)) { asked?.let(onPick) }
            }
        }
        if (lines == Lines.TWO && st.wish == null && r != null) {
            r.fromB?.takeIf { it.symbol != null }?.let { Why(stringResource(R.string.route_from_return, fromName(it))) }
            route.blocked[r.copy(fromB = FromB.RIGHT_SIDE)]?.let { Why(stringResource(blockedText(it))) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Head(R.string.route_out)
        if (lines == Lines.TWO) PathsOut(st, onPick, inWindow = true)
        else {
            Chips {
                for (s in Side.entries) {
                    val asked = r?.copy(toA = s)
                    Chip(r?.toA == s, asked != null && route.blocked[asked] == null, if (s == Side.BOTH) mainName(s) else stringResource(R.string.route_only, mainName(s))) { asked?.let(onPick) }
                }
            }
            if (r == null) route.custom?.let { Why(stringResource(R.string.route_custom) + ". " + stringResource(customText(it))) }
        }
    }
}

/** What the four one-tap choices cannot tell of a routing: the options under them are then open from the start. */
private fun beyondFour(r: Routes) = r.fromB != null && r.fromB != FromB.SAME || r.toB == ToB.SEND_LEFT || r.toB == ToB.SEND_RIGHT ||
    r.toB == ToB.MIXER && r.toA != Side.BOTH

/**
 * The present routing drawn, the four ways the paths go out one tap each, one sentence of what is heard where, and under
 * "More options" "comes in from" and "goes out to" for each path. A choice that cannot be made is there, dimmed, with why.
 * A Return of path B's own is a block to add, and that is asked first.
 */
@Composable
fun RoutingDialog(st: UiState, onPick: (Routes) -> Unit, onReturn: (FromB) -> Unit, onDismiss: () -> Unit,
                  /** the blocks' names and colours for the drawing; none: no drawing */ catalog: Catalog? = null,
                  onLines: (Lines) -> Unit = {}, onWish: (FromB) -> Unit = {}) {
    var adding by remember { mutableStateOf<FromB?>(null) }
    /** as the user last left it; null until it is touched */
    var opened by remember { mutableStateOf<Boolean?>(null) }
    val window = windowClass()
    val beside = window.width >= 700.dp
    val route = st.route
    adding?.let { from ->
        AppDialog(onDismissRequest = { adding = null }, title = { Text(stringResource(R.string.route_return_title, fromName(from))) },
            text = { Text(stringResource(R.string.route_return_text, fromName(from)) + "\n\n" + costText(route, from)) },
            confirmButton = { TextButton(onClick = { adding = null; onReturn(from) }) { Text(stringResource(R.string.route_return_add)) } },
            dismissButton = { TextButton(onClick = { adding = null }) { Text(stringResource(R.string.cancel)) } })
        return
    }
    AppDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.routing)) }, widest = 900.dp,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (route == null) return@Column
                // the drawing is of the two rows side by side: in series or with a tail the chain itself is the only picture
                if (catalog != null && st.rows == Preset.PARALLEL) RoutingDrawing(st, catalog)
                Steps(st, onPick, onLines, onWish)
                val r = route.routes ?: return@Column
                Sentence(r, route.lateSplit, (st.settings[PHONES_MONITOR] as? br.app.hxpad.core.Mp.Int)?.value)
                val open = opened ?: beyondFour(r)
                TextButton(onClick = { opened = !open }) { Text(stringResource(R.string.route_more) + if (open) "  ▴" else "  ▾") }
                if (!open) return@Column
                @Composable
                fun Choice(to: Routes, chosen: Boolean, text: String, how: String? = null, pick: () -> Unit = { onPick(to) }) {
                    val why = route.blocked[to]
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .selectable(selected = chosen, enabled = why == null, role = Role.RadioButton) { if (!chosen) pick() }
                        .alpha(if (why == null || chosen) 1f else 0.45f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = chosen, onClick = null, modifier = Modifier.padding(end = 10.dp))
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(text)
                            (why?.let { stringResource(blockedText(it)) } ?: how)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                @Composable
                fun Head(text: Int) = Text(stringResource(text), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                @Composable
                fun Card(letter: String, colour: Color, name: Int, line: Int, modifier: Modifier, content: @Composable () -> Unit) =
                    Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PathLetter(letter, colour)
                            Text(stringResource(name), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(stringResource(line), Modifier.padding(start = 8.dp).alpha(0.7f), style = MaterialTheme.typography.bodySmall)
                        }
                        content()
                    }
                @Composable
                fun A(modifier: Modifier) = Card("A", PATH_A, R.string.route_path_a, R.string.route_upper, modifier) {
                    Head(R.string.route_from)
                    for (j in JackIn.entries) Choice(r.copy(fromA = j), r.fromA == j, Preset.INPUTS.getValue(j.source))
                    Head(R.string.route_to)
                    for (s in Side.entries) Choice(r.copy(toA = s), r.toA == s, if (s == Side.BOTH) mainName(s) else stringResource(R.string.route_only, mainName(s)))
                    if (r.toB == ToB.MIXER) Text(stringResource(R.string.route_to_both), style = MaterialTheme.typography.bodySmall)
                }
                @Composable
                fun B(modifier: Modifier) = Card("B", PATH_B, R.string.route_path_b, R.string.route_lower, modifier) {
                    Head(R.string.route_from)
                    for (f in FromB.entries) {
                        val to = r.copy(fromB = f)
                        Choice(to, r.fromB == f, fromName(f), how = when (f) {
                            FromB.RIGHT_SIDE -> stringResource(R.string.route_right_how)
                            FromB.SAME -> null
                            else -> if (r.fromB == f) null else stringResource(R.string.route_adds_block, dspShare(route.returnCost[f] ?: 0))
                        }, pick = { if (f.symbol == null) onPick(to) else adding = f })
                    }
                    Head(R.string.route_to)
                    for (t in ToB.entries) Choice(r.goingTo(t), r.toB == t, toName(t),
                        how = t.leftToA?.takeIf { r.toB == t }?.let { stringResource(R.string.route_a_has, mainName(it)) })
                }
                if (beside) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { A(Modifier.weight(1f)); B(Modifier.weight(1f)) }
                else { A(Modifier.fillMaxWidth()); B(Modifier.fillMaxWidth()) }
            }
        })
}

@Composable
private fun costText(route: RouteState?, from: FromB): String {
    val block = dspShare(route?.returnCost?.get(from) ?: 0)
    return route?.splitCost?.takeIf { it > 0 }?.let { stringResource(R.string.route_return_cost_split, block, dspShare(it)) } ?: stringResource(R.string.route_return_cost, block)
}

/** What is heard where: where the lines come from and where they go; with a side each, how to cable it. */
@Composable
private fun Sentence(r: Routes, lateSplit: Boolean, phones: Long?) {
    val a = Preset.INPUTS.getValue(r.fromA.source)
    val said = buildList {
        add(when {
            r.fromB == null -> stringResource(R.string.route_say_a_in, a)
            r.fromB == FromB.SAME -> stringResource(R.string.route_say_same, a)
            r.fromB == FromB.RIGHT_SIDE -> stringResource(R.string.route_say_right, a)
            else -> stringResource(R.string.route_say_own, a, fromName(r.fromB!!))
        })
        add(when (r.toB) {
            null -> stringResource(R.string.route_say_a_out, mainName(r.toA))
            ToB.MIXER -> stringResource(R.string.route_say_joined, mainName(r.toA))
            else -> stringResource(R.string.route_say_apart, mainName(r.toA), toName(r.toB!!, short = true))
        })
        if (lateSplit && r.fromB == FromB.SAME) add(stringResource(R.string.route_say_late))
        if (phones == 1L) add(stringResource(R.string.route_phones_main))
        if (phones == 2L) add(stringResource(R.string.route_phones_send))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(said.joinToString(" "))
        if (r.toB?.leftToA != null) Text(stringResource(R.string.route_cables), Modifier.padding(top = 4.dp).alpha(0.8f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun mainName(s: Side) = when (s) { Side.BOTH -> "Main L/R"; Side.LEFT -> "Main L"; Side.RIGHT -> "Main R" }

@Composable
private fun fromName(f: FromB) = when (f) {
    FromB.SAME -> stringResource(R.string.route_same)
    FromB.RIGHT_SIDE -> stringResource(R.string.route_right)
    FromB.RETURN_1 -> "Return 1 (L)"
    FromB.RETURN_2 -> "Return 2 (R)"
    FromB.RETURN_BOTH -> "Return 1/2"
}

@Composable
private fun toName(t: ToB, short: Boolean = false) = when (t) {
    ToB.MIXER -> stringResource(R.string.route_mixer)
    ToB.MAIN_LEFT -> if (short) "Main L" else stringResource(R.string.route_apart, "Main L")
    ToB.MAIN_RIGHT -> if (short) "Main R" else stringResource(R.string.route_apart, "Main R")
    ToB.SEND_BOTH -> "Send L/R"
    ToB.SEND_LEFT -> "Send L"
    ToB.SEND_RIGHT -> "Send R"
}

private fun blockedText(why: Blocked) = when (why) {
    Blocked.NO_B -> R.string.route_no_block_b
    Blocked.SIDE_TAKEN -> R.string.route_side_taken
    Blocked.AFTER_MIXER -> R.string.route_after_mixer
    Blocked.BEFORE_SPLIT -> R.string.route_before_split
    Blocked.HAS_RETURN -> R.string.route_has_return
    Blocked.JACK_USED -> R.string.route_jack_used
    Blocked.A_ON_RETURN -> R.string.route_a_on_return
    Blocked.NO_ROOM -> R.string.route_no_room
    Blocked.FULL -> R.string.route_full
    Blocked.NO_DSP -> R.string.route_no_dsp
}

private fun customText(why: Custom) = when (why) {
    Custom.ROWS -> R.string.route_custom_rows
    Custom.OUTPUT -> R.string.route_custom_output
    Custom.INPUT -> R.string.route_custom_input
    Custom.PAN -> R.string.route_custom_pan
    Custom.ASSIGNED -> R.string.route_custom_assigned
    Custom.SPLIT -> R.string.route_custom_split
    Custom.MIXER -> R.string.route_custom_mixer
    Custom.RETURN -> R.string.route_custom_return
}
