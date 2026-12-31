package br.app.hxpad

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Equalize
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.stringResource
import java.util.Locale
import kotlin.math.abs

private val TONES = listOf(Color(0xFF26C6DA), Color(0xFFFFA726), Color(0xFFB39DDB), Color(0xFF9CCC65))
private val GOOD = Color(0xFF81D995)
private val CARE = Color(0xFFFFB74D)

private fun tone(st: Equalizer.State, instrument: Int) = TONES[maxOf(0, st.instruments.indexOfFirst { it.id == instrument }) % TONES.size]

/** A number of dB as the language writes it: one place, the true minus. */
@Composable
private fun db(x: Double, signed: Boolean = false, places: Int = 1): String {
    val rounded = if (abs(x) < 0.05) 0.0 else x
    val s = String.format(Locale.ROOT, if (signed && rounded != 0.0) "%+.${places}f" else "%.${places}f", rounded).replace("-", "−").replace(".", stringResource(R.string.eq_point))
    return (if (rounded == 0.0) "0" else s) + " dB"
}

@Composable
private fun said(s: Equalizer.Said): String = stringResource(s.id, *s.args.map { if (it is Double) db(it).removeSuffix(" dB") else it }.toTypedArray())

/**
 * "Match volumes" (Equalizer.kt): three numbered steps all in sight, then on the same screen what changes in each preset and the
 * button that writes it. Side by side in a wide window, one under the other in a narrow one.
 */
@Composable
internal fun EqualizeScreen(st: UiState, model: HxViewModel, onClose: () -> Unit) {
    val eq = model.equalizer
    val s by eq.state.collectAsState()
    LaunchedEffect(st.demo) { eq.open() }
    val phase = s.phase
    BackHandler {
        when {
            s.busy -> eq.stop()
            s.reading != null -> eq.stop()
            phase == Equalizer.Phase.LISTENING -> eq.back()
            phase == Equalizer.Phase.RESULTS || phase == Equalizer.Phase.WRITTEN -> eq.cancel()
            else -> onClose()
        }
    }
    val short = windowClass().compactHeight
    // the line last touched in the results, which "Listen" takes
    var chosen by remember(phase == Equalizer.Phase.SETUP) { mutableStateOf(-1) }
    Column(Modifier.fillMaxSize()) {
        // leaving in the middle of something is first out of it: nothing is left sounding or changed behind the person
        ScreenTitle(stringResource(R.string.eq_title), { if (s.busy || s.reading != null) eq.stop() else { eq.back(); onClose() } })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (phase) {
                Equalizer.Phase.SETUP -> Steps(st, s, eq)
                Equalizer.Phase.MEASURING, Equalizer.Phase.WRITING, Equalizer.Phase.CHECKING -> Working(s, eq)
                else -> Changes(s, eq, chosen) { chosen = it }
            }
        }
        HorizontalDivider()
        Bar(st, s, eq, short, chosen)
    }
    if (s.asking) AppDialog(onDismissRequest = { eq.answer(null) },
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_text, st.name) + editsNote(st, R.string.leave_edits)) },
        confirmButton = { TextButton(onClick = { eq.answer(true) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row { TextButton(onClick = { eq.answer(null) }) { Text(stringResource(R.string.cancel)) }; TextButton(onClick = { eq.answer(false) }) { Text(stringResource(R.string.discard)) } } })
    s.reading?.let { r ->
        AppDialog(onDismissRequest = {}, dismissOnClickOutside = false,
            title = { Text(s.instruments.firstOrNull { it.id == r.instrument }?.name.orEmpty()) },
            text = { Text(if (r.waiting) stringResource(R.string.eq_reading_wait) else stringResource(R.string.eq_reading_left, r.left), style = MaterialTheme.typography.titleMedium) },
            confirmButton = { TextButton(onClick = eq::stop) { Text(stringResource(R.string.cancel)) } })
    }
}

/** One of the three: its number and name stay in sight, what is in it is under them. */
@Composable
private fun Step(title: String?, modifier: Modifier, beside: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
            if (title != null) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Heading(title) }; beside() }
            content()
        }
    }

@Composable
private fun Heading(title: String) = Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(4.dp).height(18.dp).background(MaterialTheme.colorScheme.primary))
    Spacer(Modifier.width(8.dp))
    Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
}

@Composable
private fun note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = color)

@Composable
private fun Steps(st: UiState, s: Equalizer.State, eq: Equalizer) {
    val wide = windowClass().expandedWidth
    var naming by remember { mutableStateOf<Int?>(null) }      // an instrument's id; 0: a new one
    @Composable
    fun One(modifier: Modifier) = Step(stringResource(R.string.eq_step_instruments), modifier, {
        // in a narrow window the button that adds one is beside the title: each instrument is one line
        if (!wide) Text(stringResource(R.string.eq_add), Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { naming = 0 }.padding(horizontal = 10.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }) { Instruments(s, eq, wide) { naming = it } }
    @Composable
    fun Two(modifier: Modifier) = Step(stringResource(R.string.eq_step_presets), modifier) { Presets(st, s, eq) }
    @Composable
    fun Three(modifier: Modifier, titled: Boolean = true) = Step(if (titled) stringResource(R.string.eq_step_volume) else null, modifier) { Volume(st, s, eq) }
    if (wide) Row(Modifier.fillMaxSize().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        One(Modifier.weight(0.29f).fillMaxHeight()); Two(Modifier.weight(0.42f).fillMaxHeight()); Three(Modifier.weight(0.29f).fillMaxHeight())
    } else BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp)) {
        // the first and the third take what they need, the list of presets all the rest
        val most = maxHeight * 0.4f
        // on a low phone the two lines of the third step say what they are by themselves: the list has the room of their title
        val low = maxHeight < 500.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            One(Modifier.heightIn(max = most).fillMaxWidth()); Two(Modifier.weight(1f).fillMaxWidth()); Three(Modifier.fillMaxWidth(), titled = !low)
        }
    }
    naming?.let { Naming(s, eq, it) { naming = null } }
}

@Composable
private fun Instruments(s: Equalizer.State, eq: Equalizer, wide: Boolean, name: (Int) -> Unit) =
    Column(Modifier.rolling(MaterialTheme.colorScheme.surfaceContainer), verticalArrangement = Arrangement.spacedBy(if (wide) 6.dp else 4.dp)) {
        for (i in s.instruments) Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            @Composable
            fun Reading(modifier: Modifier = Modifier) = if (i.strength != null) Text(stringResource(R.string.eq_strength, db(i.strength, places = 0)), modifier, style = MaterialTheme.typography.bodySmall, color = GOOD)
                else Text(stringResource(R.string.eq_unread), modifier, style = MaterialTheme.typography.bodySmall, color = CARE)
            @Composable
            fun Play(modifier: Modifier = Modifier) = OutlinedButton(onClick = { eq.read(i.id) }, modifier, enabled = !eq.elsewhere, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text(stringResource(if (i.strength != null) R.string.eq_play_again else R.string.eq_play))
            }
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).height(if (wide) 56.dp else 36.dp).background(tone(s, i.id)))
                if (wide) Column(Modifier.weight(1f).clickable { name(i.id) }.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(i.name, fontWeight = FontWeight.SemiBold)
                    Reading()
                } else Row(Modifier.weight(1f).clickable { name(i.id) }.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(i.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Reading(Modifier.padding(start = 6.dp))
                }
                Play(if (wide) Modifier else Modifier.height(32.dp))
            }
        }
        if (wide) OutlinedButton(onClick = { name(0) }) { Text(stringResource(R.string.eq_add)) }
        s.said?.let { note(said(it), MaterialTheme.colorScheme.error) }
    }

@Composable
private fun Naming(s: Equalizer.State, eq: Equalizer, id: Int, close: () -> Unit) {
    var name by remember(id) { mutableStateOf(s.instruments.firstOrNull { it.id == id }?.name.orEmpty()) }
    AppDialog(onDismissRequest = close,
        title = { Text(stringResource(if (id == 0) R.string.eq_add_title else R.string.eq_rename_title)) },
        text = { OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.eq_name)) }, singleLine = true) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { if (id == 0) eq.add(name) else eq.rename(id, name); close() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = {
            Row {
                if (id != 0) TextButton(onClick = { eq.remove(id); close() }) { Text(stringResource(R.string.eq_remove), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
            }
        })
}

/** A small button that opens a list: the instrument of a preset, the part of a snapshot. */
@Composable
private fun Choose(said: String, color: Color, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text("$said ▾", Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f)).border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable { open = true }.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        DropdownMenu(open, { open = false }) { for ((text, pick) in options) DropdownMenuItem(text = { Text(text) }, onClick = { open = false; pick() }) }
    }
}

/** The positions that hold a preset of somebody's: the empty ones are not offered. All of them where every one is empty. */
private fun held(st: UiState) = st.names.indices.filter { st.names[it].isNotBlank() && st.names[it].trim() != br.app.hxpad.core.HxbRestore.NEW }.ifEmpty { st.names.indices.toList() }

private class Listed(val slot: Int, val snapshot: Int = -1, val name: String = "")

@Composable
private fun Presets(st: UiState, s: Equalizer.State, eq: Equalizer) {
    val list = rememberLazyListState()
    val items = remember(st.names, s.snapshots, s.choice.marks.keys) {
        held(st).flatMap { slot -> listOf(Listed(slot)) + (if (slot in s.choice.marks) s.snapshots[slot].orEmpty().map { Listed(slot, it.first, it.second) } else emptyList()) }
    }
    val several = s.instruments.size > 1
    val base = stringResource(R.string.eq_base)
    LazyColumn(Modifier.fillMaxSize().fadesBelow(MaterialTheme.colorScheme.surfaceContainer) { list.canScrollForward }, state = list) {
        items(items, key = { "${it.slot}/${it.snapshot}" }) { item ->
            val mark = s.choice.marks[item.slot]
            val way = s.ways[item.slot]
            // with one side asked for, one whose sides are not apart stays, and its line says it
            val joined = way?.why != null && s.choice.outputs != Equalizer.Outputs.TOGETHER
            // read where it is stored as its line comes into sight
            if (item.snapshot < 0 && s.choice.outputs != Equalizer.Outputs.TOGETHER) LaunchedEffect(item.slot, way == null) { if (way == null) eq.look(item.slot) }
            if (item.snapshot < 0) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { eq.mark(item.slot, mark == null) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(mark != null, { eq.mark(item.slot, it) })
                Column(Modifier.weight(1f)) {
                    Text("%03d  %s".format(item.slot, st.names[item.slot]), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (mark == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    if (joined) Text(stringResource(R.string.eq_stays_joined), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (mark == null) { if (!joined) Text(stringResource(R.string.eq_as_is), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else if (several && !s.stays(item.slot)) {
                    val of = s.instruments.firstOrNull { it.id == mark.instrument } ?: s.instruments.first()
                    Choose(of.name.let { if (it.length > 18) it.take(17) + "…" else it }, tone(s, of.id), s.instruments.map { i -> i.name to { eq.instrument(item.slot, i.id) } })
                }
            } else if (mark != null && !s.stays(item.slot)) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                val solo = mark.solos[item.snapshot] ?: 0
                Text(stringResource(R.string.eq_snapshot, item.snapshot + 1, item.name), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val solos = (1..Equalize.MOST_SOLO).map { stringResource(R.string.eq_solo, it) }
                Choose(if (solo == 0) base else solos[solo - 1], if (solo == 0) tone(s, mark.instrument) else GOOD,
                    listOf(base to { eq.solo(item.slot, item.snapshot, 0) }) + listOf(Equalize.SOLO_DB, 1, 2, 4, 6, 9).map { n -> solos[n - 1] to { eq.solo(item.slot, item.snapshot, n) } })
            }
            HorizontalDivider()
        }
    }
}

/** A choice of the third step, one line: what it is and what is chosen, whole. */
@Composable
private fun Line(said: String, tap: () -> Unit) = Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
    .clickable(role = Role.Button, onClick = tap).padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
    Text("$said ▾", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Volume(st: UiState, s: Equalizer.State, eq: Equalizer) {
    var picking by remember { mutableStateOf(false) }
    var sides by remember { mutableStateOf(false) }
    val outputs = listOf(Equalizer.Outputs.TOGETHER to stringResource(R.string.eq_together), Equalizer.Outputs.LEFT to stringResource(R.string.eq_left_only),
        Equalizer.Outputs.RIGHT to stringResource(R.string.eq_right_only), Equalizer.Outputs.EACH to stringResource(R.string.eq_apart))
    val slot = eq.referenceSlot(s.choice)
    val followed = if (s.choice.safe) stringResource(R.string.eq_safe) else if (slot == null) stringResource(R.string.eq_first_marked) else "%03d %s".format(slot, st.names.getOrElse(slot) { "" })
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Line(stringResource(R.string.eq_follow_line, followed)) { picking = true }
        Box {
            Line(stringResource(R.string.eq_outputs_line, outputs.first { it.first == s.choice.outputs }.second)) { sides = true }
            DropdownMenu(sides, { sides = false }) { for ((which, text) in outputs) DropdownMenuItem(text = { Text(text) }, onClick = { sides = false; eq.outputs(which) }) }
        }
    }
    if (picking) AppDialog(onDismissRequest = { picking = false }, title = { Text(stringResource(R.string.eq_reference_title)) },
        text = {
            val list = rememberLazyListState()
            LazyColumn(Modifier.heightIn(max = 360.dp).fadesBelow(MaterialTheme.colorScheme.surfaceContainerHigh) { list.canScrollForward }, state = list) {
                item {
                    Text(stringResource(R.string.eq_safe), Modifier.fillMaxWidth().clickable { eq.safe(true); picking = false }.padding(vertical = 12.dp), fontWeight = if (s.choice.safe) FontWeight.Bold else FontWeight.Normal)
                    HorizontalDivider()
                }
                // the marked ones first: it is most often one of them
                items(held(st).sortedBy { it !in s.choice.marks }) { slot ->
                    Text("%03d  %s".format(slot, st.names[slot]), Modifier.fillMaxWidth().clickable { eq.reference(slot); picking = false }.padding(vertical = 12.dp),
                        fontWeight = if (!s.choice.safe && slot == eq.referenceSlot(s.choice)) FontWeight.Bold else FontWeight.Normal)
                }
            }
        },
        confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Working(s: Equalizer.State, eq: Equalizer) = Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(stringResource(if (s.phase == Equalizer.Phase.WRITING) R.string.eq_writing else R.string.eq_measuring, minOf(s.done + 1, s.of), s.of), style = MaterialTheme.typography.titleMedium)
    Text(s.now, Modifier.padding(vertical = 8.dp))
    LinearProgressIndicator(progress = { if (s.of == 0) 0f else s.done / s.of.toFloat() }, modifier = Modifier.fillMaxWidth(0.7f))
    if (s.phase != Equalizer.Phase.WRITING) Text(stringResource(R.string.eq_sounding), Modifier.padding(top = 12.dp), color = CARE)
}

/** Where a level stands on a line that goes from 24 dB under the goal to 12 over it. */
private fun at(x: Double, goal: Double) = ((x - goal + 24) / 36).toFloat().coerceIn(0f, 1f)

@Composable
private fun Meter(cell: Equalizer.Cell, goal: Double, modifier: Modifier) = BoxWithConstraints(modifier.height(22.dp), contentAlignment = Alignment.CenterStart) {
    val w: Dp = maxWidth
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
    Box(Modifier.width(w * at(cell.now, goal)).height(10.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outline))
    // nothing to reach, and nothing that moves, on an output left as it is
    if (cell.stays) return@BoxWithConstraints
    Box(Modifier.offset(x = w * at(goal, goal) - 1.dp).width(2.dp).height(22.dp).background(GOOD.copy(alpha = 0.8f)))
    Box(Modifier.offset(x = w * at(cell.then, goal) - 2.dp).width(4.dp).height(18.dp).background(MaterialTheme.colorScheme.primary))
}

@Composable
private fun changeText(cell: Equalizer.Cell?): String = if (cell == null) stringResource(R.string.eq_no_sound) else if (cell.stays) stringResource(R.string.eq_as_is) else db(cell.change.db, signed = true)

@Composable
private fun Value(cell: Equalizer.Cell?, goal: Double, side: String, modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    if (side.isNotEmpty()) Text(side, Modifier.width(20.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (cell != null) Meter(cell, goal, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
    val change = cell?.change?.db ?: 0.0
    Text(changeText(cell), Modifier.width(104.dp).padding(start = 8.dp), style = if (cell?.stays == true) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelLarge, maxLines = 2,
        color = if (cell == null || change == 0.0) MaterialTheme.colorScheme.onSurface else if (change > 0) GOOD else CARE)
}

@Composable
private fun limits(row: Equalizer.Row): List<String> = listOf(row.left to (if (row.joined) "" else "L: "), row.right to "R: ").mapNotNull { (cell, side) ->
    val limit = cell?.change?.limit ?: return@mapNotNull null
    side + stringResource(when (limit) { Equalize.Limit.CLIP -> R.string.eq_limit_clip; Equalize.Limit.TOP -> R.string.eq_limit_top; Equalize.Limit.BOTTOM -> R.string.eq_limit_bottom }, db(cell.change.wanted, signed = true))
}

@Composable
private fun Changes(s: Equalizer.State, eq: Equalizer, chosen: Int, choose: (Int) -> Unit) {
    val wide = windowClass().width >= 700.dp
    val results = s.results
    val selected = if (s.heard >= 0) s.heard else chosen
    Surface(Modifier.fillMaxSize().padding(8.dp), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            Heading(stringResource(R.string.eq_changes))
            if (wide && results.rows.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(stringResource(R.string.eq_preset), Modifier.weight(0.26f), style = MaterialTheme.typography.labelMedium)
                Text(stringResource(if (results.apart) R.string.eq_output_l else R.string.eq_output_both), Modifier.weight(0.37f), style = MaterialTheme.typography.labelMedium)
                if (results.apart) Text(stringResource(R.string.eq_output_r), Modifier.weight(0.37f), style = MaterialTheme.typography.labelMedium)
            }
            val list = rememberLazyListState()
            LazyColumn(Modifier.weight(1f).fadesBelow(MaterialTheme.colorScheme.surfaceContainer) { list.canScrollForward }, state = list) {
                itemsIndexed(results.rows) { n, row ->
                    val color = tone(s, row.instrument)
                    @Composable
                    fun Named(modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 8.dp, height = 28.dp).clip(RoundedCornerShape(4.dp)).background(color))
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("%03d · %s".format(row.slot, row.snapshotName?.let { "${row.snapshot + 1} $it" } ?: row.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (row.reference) Text(stringResource(R.string.eq_reference), style = MaterialTheme.typography.bodySmall, color = GOOD)
                            if (row.boost > 0) Text(stringResource(R.string.eq_solo, row.boost), style = MaterialTheme.typography.bodySmall, color = GOOD)
                        }
                    }
                    Column(Modifier.fillMaxWidth().background(if (n == selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                        .clickable { choose(n) }.padding(vertical = 4.dp)) {
                        // one that was not played has its name and why
                        if (row.left == null && row.right == null && row.alone != null) Named(Modifier.fillMaxWidth())
                        else if (wide) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Named(Modifier.weight(0.26f))
                            Value(row.left, row.goalLeft, "", Modifier.weight(0.37f))
                            if (results.apart) Value(row.right, row.goalRight, "", Modifier.weight(0.37f))
                        } else {
                            Named(Modifier.fillMaxWidth())
                            Value(row.left, row.goalLeft, if (row.joined) "" else "L", Modifier.fillMaxWidth())
                            if (!row.joined) Value(row.right, row.goalRight, "R", Modifier.fillMaxWidth())
                        }
                        for (text in limits(row)) note("⚠ " + text, CARE)
                        // one that simply is not for one side alone is no warning
                        row.alone?.let { if (it.id == R.string.eq_stays_joined) note(said(it)) else note("⚠ " + said(it), CARE) }
                    }
                    HorizontalDivider()
                }
                item {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        if (results.rows.isNotEmpty()) note(stringResource(R.string.eq_legend))
                        // what is said on a line of its own is not said again
                        for (n in results.notes) if (results.rows.none { it.alone == n }) note("⚠ " + said(n), CARE)
                    }
                }
            }
        }
    }
}

/** What is said and done at the foot of the screen, always in sight. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bar(st: UiState, s: Equalizer.State, eq: Equalizer, short: Boolean, chosen: Int) {
    val wide = windowClass().expandedWidth
    val count = s.count
    val writes = s.results.plans.size

    val text: @Composable () -> Unit = {
        val barred = remember(st, s.phase) { eq.barred() }
        val style = MaterialTheme.typography.bodySmall
        when (s.phase) {
            Equalizer.Phase.SETUP -> if (barred != null) Text(said(barred), color = CARE, style = style) else {
                val before = stringResource(R.string.eq_warn_before); val quiet = stringResource(R.string.eq_warn_quiet); val after = stringResource(R.string.eq_warn_after)
                Text(buildAnnotatedString { append("$before "); withStyle(SpanStyle(color = CARE, fontWeight = FontWeight.Bold)) { append(quiet) }; append(" $after") }, style = style)
            }
            Equalizer.Phase.RESULTS -> {
                val line = s.said ?: barred?.takeIf { eq.elsewhere }
                Text(line?.let { said(it) } ?: stringResource(R.string.eq_copies), style = style, color = if (line != null) CARE else Color.Unspecified)
            }
            Equalizer.Phase.LISTENING -> Text(stringResource(R.string.eq_listening, s.results.rows.getOrNull(s.heard)?.let { "%03d %s".format(it.slot, it.snapshotName ?: it.name) }.orEmpty()), style = style)
            Equalizer.Phase.WRITTEN -> Column(Modifier.heightIn(max = 90.dp).rolling(MaterialTheme.colorScheme.surface)) { s.said?.let { Text(said(it), style = style) } }
            else -> Text(stringResource(R.string.eq_stop_about), style = style)
        }
    }
    val buttons: @Composable () -> Unit = {
        val big = Modifier.heightIn(min = if (short) 40.dp else 48.dp)
        when (s.phase) {
            Equalizer.Phase.SETUP -> Button(eq::measure, big, enabled = count > 0 && eq.barred() == null) { Text(if (count == 1) stringResource(R.string.eq_measure_one) else stringResource(R.string.eq_measure, count)) }
            Equalizer.Phase.RESULTS -> {
                TextButton(eq::cancel) { Text(stringResource(R.string.cancel)) }
                val row = chosen.takeIf { n -> s.results.rows.getOrNull(n)?.let { r -> s.results.plans.any { it.slot == r.slot } } == true }
                    ?: s.results.rows.indexOfFirst { r -> r.changes && s.results.plans.any { it.slot == r.slot } }
                OutlinedButton({ eq.listen(row) }, big, enabled = row >= 0 && !eq.elsewhere, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(stringResource(R.string.eq_listen)) }
                Button(eq::write, big, enabled = writes > 0, contentPadding = PaddingValues(horizontal = 16.dp)) { Text(if (writes == 0) stringResource(R.string.eq_write_none) else if (writes == 1) stringResource(R.string.eq_write_one) else stringResource(R.string.eq_write, writes)) }
            }
            Equalizer.Phase.LISTENING -> Button(eq::back, big) { Text(stringResource(R.string.eq_back)) }
            Equalizer.Phase.WRITTEN -> {
                if (s.results.plans.isNotEmpty()) OutlinedButton(eq::check, big) { Text(stringResource(R.string.eq_check)) }
                Button(eq::cancel, big) { Text(stringResource(R.string.eq_done)) }
            }
            else -> Button(eq::stop, big, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.eq_stop)) }
        }
    }
    if (wide) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { text() }
        buttons()
    } else Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        text()
        // what does not fit beside the others goes to a line of its own, not squeezed
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically) { buttons() }
    }
}
