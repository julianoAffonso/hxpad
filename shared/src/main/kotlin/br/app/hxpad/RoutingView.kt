package br.app.hxpad

import androidx.compose.foundation.border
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
fun PathsOut(st: UiState, onPick: (Routes) -> Unit, modifier: Modifier = Modifier) {
    val route = st.route ?: return
    val r = route.routes
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val choices = listOf(ToB.MIXER to R.string.paths_together, ToB.MAIN_RIGHT to R.string.paths_left_right,
            ToB.MAIN_LEFT to R.string.paths_right_left, ToB.SEND_BOTH to R.string.paths_send)
        val whys = LinkedHashSet<Blocked>()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            for ((to, name) in choices) {
                val chosen = r != null && (r.toB == to || to.send != null && r.toB?.send != null)
                val asked = r?.goingTo(to)
                val why = if (chosen || asked == null) null else route.blocked[asked]
                why?.let { whys += it }
                FilterChip(selected = chosen, enabled = asked != null && why == null, onClick = { if (!chosen && asked != null) onPick(asked) }, label = { Text(stringResource(name)) })
            }
        }
        val said = when {
            r == null -> route.custom?.let { listOf(stringResource(R.string.route_custom) + ". " + stringResource(customText(it))) } ?: emptyList()
            r.toB?.leftToA != null -> listOf(stringResource(R.string.route_cables))
            else -> whys.map { stringResource(blockedText(it)) }
        }
        for (s in said) Text(s, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

/** Global Setting 158, Phones Monitor: 1 the Main L/R, 2 the Send (its options in the settings catalog). */
private const val PHONES_MONITOR = 158

/**
 * "Comes in from" and "goes out to" for each of the two paths, and one sentence of what is heard where. A choice that cannot
 * be made is there, dimmed, with why. A Return of path B's own is a block to add, and that is asked first.
 */
@Composable
fun RoutingDialog(st: UiState, onPick: (Routes) -> Unit, onReturn: (FromB) -> Unit, onDismiss: () -> Unit) {
    var adding by remember { mutableStateOf<FromB?>(null) }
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
    AppDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.routing)) }, widest = 840.dp,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val r = route?.routes
                if (r == null) {
                    if (route?.custom != null) {
                        Text(stringResource(R.string.route_custom), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(customText(route.custom)))
                    }
                    return@Column
                }
                Sentence(r, route.lateSplit, (st.settings[PHONES_MONITOR] as? br.app.hxpad.core.Mp.Int)?.value)
                @Composable
                fun Choice(to: Routes, chosen: Boolean, text: String, how: String? = null, pick: () -> Unit = { onPick(to) }) {
                    val why = route.blocked[to]
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(selected = chosen, enabled = why == null, role = Role.RadioButton) { if (!chosen) pick() }
                        .alpha(if (why == null || chosen) 1f else 0.45f), verticalAlignment = Alignment.CenterVertically) {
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
                fun Card(name: Int, modifier: Modifier, content: @Composable () -> Unit) = Column(modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).padding(12.dp)) {
                    Text(stringResource(name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    content()
                }
                @Composable
                fun A(modifier: Modifier) = Card(R.string.route_path_a, modifier) {
                    Head(R.string.route_from)
                    for (j in JackIn.entries) Choice(r.copy(fromA = j), r.fromA == j, Preset.INPUTS.getValue(j.source))
                    Head(R.string.route_to)
                    for (s in Side.entries) Choice(r.copy(toA = s), r.toA == s, mainName(s))
                    if (r.toB == ToB.MIXER) Text(stringResource(R.string.route_to_both), style = MaterialTheme.typography.bodySmall)
                }
                @Composable
                fun B(modifier: Modifier) = Card(R.string.route_path_b, modifier) {
                    if (r.toB == null) Text(stringResource(R.string.route_no_b), style = MaterialTheme.typography.bodySmall)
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
                    for (t in ToB.entries) Choice(r.goingTo(t), r.toB == t, toName(t))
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

/** What is heard where, said once. */
@Composable
private fun Sentence(r: Routes, lateSplit: Boolean, phones: Long?) {
    val a = Preset.INPUTS.getValue(r.fromA.source)
    val said = buildList {
        when (r.toB) {
            null -> add(stringResource(R.string.route_say_a, a, mainName(r.toA)))
            ToB.MIXER -> { add(stringResource(R.string.route_say_b_from, a, fromB(r.fromB, a))); add(stringResource(R.string.route_say_joined, mainName(r.toA))) }
            else -> {
                add(stringResource(R.string.route_say_b_from, a, fromB(r.fromB, a)))
                add(stringResource(R.string.route_say_apart, mainName(r.toA), toName(r.toB!!, short = true)))
            }
        }
        if (r.toB?.leftToA != null) add(stringResource(R.string.route_cables))
        if (lateSplit && r.fromB == FromB.SAME) add(stringResource(R.string.route_say_late))
        if (phones == 1L) add(stringResource(R.string.route_phones_main))
        if (phones == 2L) add(stringResource(R.string.route_phones_send))
    }
    Text(said.joinToString(" "))
}

@Composable
private fun fromB(f: FromB?, a: String) = when (f) {
    FromB.RIGHT_SIDE -> stringResource(R.string.route_say_right, a)
    FromB.RETURN_1, FromB.RETURN_2, FromB.RETURN_BOTH -> stringResource(R.string.route_say_own, fromName(f))
    else -> stringResource(R.string.route_say_same)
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
