package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import java.util.Locale

@Composable
fun Editor(st: UiState, model: HxViewModel, onPresets: () -> Unit, onBrowse: (Int) -> Unit, onSettings: () -> Unit, onAbout: () -> Unit, onMeters: () -> Unit, onBackup: () -> Unit) {
    val levels by model.meter.levels.collectAsStateWithLifecycle()
    val narrow = LocalConfiguration.current.screenWidthDp < 600      // a phone: the chain wraps, four cells a line
    var saving by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(0) }
    var renaming by remember { mutableStateOf(-1) }

    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onPresets).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%03d".format(st.preset), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(st.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (st.modified) Text(stringResource(R.string.modified), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = { saving = true }) { Text(stringResource(R.string.save)) }
        Box {
            TextButton(onClick = { menu = true }) { Text("⋮", fontSize = 22.sp) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.settings)) }, onClick = { menu = false; onSettings() })
                DropdownMenuItem(text = { Text(stringResource(R.string.backup)) }, onClick = { menu = false; onBackup() })
                DropdownMenuItem(text = { Text(stringResource(R.string.about)) }, onClick = { menu = false; onAbout() })
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LevelStrip(st, levels, model::setVolume, model::setVolumeControls, onMeters, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        // one number: what the DSP measures as it runs when the firmware tells it, else what the unit counts for the preset
        // (the count is what admits a block: the model browser shows it)
        val load = if (st.load >= 0) st.load else st.dsp / 100
        Text("${stringResource(R.string.dsp)} $load%", style = MaterialTheme.typography.titleMedium,
            color = if (load >= 95) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
    if (st.snapshots.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        st.snapshots.forEachIndexed { i, snap ->
            FilterChip(selected = i == st.snapshot, onClick = { if (i == st.snapshot) renaming = i else model.recallSnapshot(i) },
                label = { Text(snap.name.ifBlank { stringResource(R.string.snapshot_n, i + 1) }) })
        }
    }
    HorizontalDivider()
    Chain(st, model.catalog, if (narrow) 4 else 8, onEnd = model::selectEnd) { cell, block ->
        when {
            st.moving != 0 -> if (block == null) model.moveTo(cell) else model.startMove(st.moving)
            block != null -> model.select(cell)
            else -> onBrowse(cell)
        }
    }
    if (st.message.isNotEmpty()) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).clickable { model.clearMessage() }.padding(12.dp)) {
        Text(stringResource(R.string.refused, st.message), color = MaterialTheme.colorScheme.onErrorContainer)
    }
    HorizontalDivider()
    val block = st.blocks.firstOrNull { HxViewModel.cell(it) == st.selected }
    when {
        st.moving != 0 -> Hint(stringResource(R.string.move_hint))
        st.end == HxViewModel.IN -> Knobs(stringResource(R.string.input), null, st.input.take(3), model.catalog[INPUT_MODEL]?.knobs ?: emptyList(), {},
            { i, v -> model.setEndValue(HxViewModel.IN, i, v) }) {}
        st.end == HxViewModel.OUT -> Knobs(stringResource(R.string.output), null, st.output.take(2), model.catalog[OUTPUT_MODEL]?.knobs ?: emptyList(), {},
            { i, v -> model.setEndValue(HxViewModel.OUT, i, v) }) {}
        block == null -> Hint(stringResource(R.string.no_block))
        else -> Knobs(model.catalog[block.model]?.name ?: "#${block.model}", block.on, block.values, model.catalog[block.model]?.knobs ?: emptyList(),
            onOn = { model.setOn(st.selected, it) }, onValue = { i, v -> model.setValue(st.selected, i, v) }, key = st.selected) {
            OutlinedButton(onClick = { onBrowse(st.selected) }) { Text(stringResource(R.string.model)) }
            OutlinedButton(onClick = { model.startMove(st.selected) }) { Text(stringResource(R.string.move)) }
            OutlinedButton(onClick = { removing = st.selected }) { Text(stringResource(R.string.remove)) }
        }
    }

    st.backup?.let { (done, of) ->
        AlertDialog(onDismissRequest = {}, confirmButton = {},
            title = { Text(stringResource(R.string.backup_running)) },
            text = { Column { Text(stringResource(R.string.backup_progress, done, of)); androidx.compose.material3.LinearProgressIndicator(progress = { if (of == 0) 0f else done / of.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) } })
    }
    if (st.backupResult.isNotEmpty()) AlertDialog(onDismissRequest = { model.clearBackupResult() },
        title = { Text(stringResource(R.string.backup)) },
        text = { Text(if (st.backupResult == "ok") stringResource(R.string.backup_done) else stringResource(R.string.backup_failed, st.backupResult)) },
        confirmButton = { TextButton(onClick = { model.clearBackupResult() }) { Text(stringResource(R.string.ok)) } })
    if (saving) SaveDialog(st, onDismiss = { saving = false }, onSave = { slot, name -> saving = false; model.save(slot, name) })
    if (removing != 0) AlertDialog(onDismissRequest = { removing = 0 },
        title = { Text(stringResource(R.string.remove_title)) },
        confirmButton = { TextButton(onClick = { model.remove(removing); removing = 0 }) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClick = { removing = 0 }) { Text(stringResource(R.string.cancel)) } })
    if (renaming >= 0) {
        var name by remember(renaming) { mutableStateOf(st.snapshots.getOrNull(renaming)?.name ?: "") }
        AlertDialog(onDismissRequest = { renaming = -1 },
            title = { Text(stringResource(R.string.rename_snapshot)) },
            text = { OutlinedTextField(name, { name = it.take(10) }, singleLine = true) },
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
                OutlinedTextField(name, { name = it.take(16) }, label = { Text(stringResource(R.string.name)) }, singleLine = true)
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
    "distortion" -> Color(0xFFFF8F00)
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
private fun Chain(st: UiState, catalog: Catalog, perLine: Int, onEnd: (Int) -> Unit, onCell: (Int, Preset.Block?) -> Unit) {
    val rail = MaterialTheme.colorScheme.outline
    val usesB = st.blocks.any { it.row == 1 }
    val whole = perLine >= 8
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 8.dp, vertical = 12.dp)
        .drawBehind {
            if (!whole) return@drawBehind
            // both rows are equally tall: their rails run at a quarter and at three quarters of the height
            val ya = size.height * 0.25f
            val yb = size.height * 0.75f
            val w = 3.dp.toPx()
            val end = 40.dp.toPx()
            drawLine(rail, Offset(end / 2, ya), Offset(size.width - end / 2, ya), w, StrokeCap.Round)
            val dim = rail.copy(alpha = if (usesB) 1f else 0.3f)
            val path = Path().apply {
                moveTo(end, ya); cubicTo(end, yb, end, yb, end * 1.9f, yb)
                lineTo(size.width - end * 1.9f, yb)
                cubicTo(size.width - end, yb, size.width - end, yb, size.width - end, ya)
            }
            drawPath(path, dim, style = Stroke(w, cap = StrokeCap.Round,
                pathEffect = if (usesB) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 8.dp.toPx()))))
        },
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Row(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (cell in line) {
                        val block = st.blocks.firstOrNull { it.row == row && HxViewModel.cell(it) == cell }
                        Cell(block, catalog, selected = st.selected == cell, moving = st.moving == cell, target = st.moving != 0 && block == null,
                            modifier = Modifier.weight(1f)) { onCell(cell, block) }
                    }
                }
                End(if (row == 0 && n == lines.lastIndex) "OUT" else "", rail, st.end == HxViewModel.OUT) { onEnd(HxViewModel.OUT) }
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
private fun Cell(block: Preset.Block?, catalog: Catalog, selected: Boolean, moving: Boolean, target: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val m = block?.let { catalog[it.model] }
    val shape = RoundedCornerShape(12.dp)
    if (block == null) {
        // a free cell is a bead on the rail; while a block is moving, the places it may go to light up
        Box(modifier.aspectRatio(1.15f).clip(shape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            val c = if (target) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            Box(Modifier.size(if (target) 34.dp else 22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).border(2.dp, c, CircleShape),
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

private const val INPUT_MODEL = 516
private const val OUTPUT_MODEL = 517

/** The values of a block, or of an end of the chain: a name, a switch when it can be bypassed, its actions, and one control a value. */
@Composable
private fun Knobs(title: String, on: Boolean?, values: List<Mp>, knobs: List<Catalog.Knob>, onOn: (Boolean) -> Unit, onValue: (Int, Mp) -> Unit,
                  key: Int = 0, actions: @Composable RowScope.() -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(key, title) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        val narrow = LocalConfiguration.current.screenWidthDp < 600
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!narrow) actions()
            if (on != null) Switch(checked = on, onCheckedChange = onOn)
        }
        if (narrow) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            itemsIndexed(values) { i, v ->
                val knob = knobs.getOrNull(i)
                val name = knob?.name ?: stringResource(R.string.extra_value, i + 1)
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    when (v) {
                        is Mp.Bool -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            Switch(checked = v.value, onCheckedChange = { onValue(i, Mp.Bool(it)) })
                        }
                        is Mp.F32 -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 1f).let { if (it > lo) it else lo + 1f }
                            Row { Text(name, Modifier.weight(1f)); Text(shown(v.value, lo, hi), Modifier.alpha(0.8f)) }
                            Slider(value = v.value.coerceIn(lo, hi), onValueChange = { onValue(i, Mp.F32(it)) }, valueRange = lo..hi)
                        }
                        is Mp.Int -> {
                            val lo = knob?.min ?: 0f
                            val hi = (knob?.max ?: 127f).let { if (it > lo) it else lo + 1f }
                            Row { Text(name, Modifier.weight(1f)); Text(v.value.toString(), Modifier.alpha(0.8f)) }
                            Slider(value = v.value.toFloat().coerceIn(lo, hi), onValueChange = { onValue(i, Mp.Int(Math.round(it).toLong(), v.format)) },
                                valueRange = lo..hi, steps = (hi - lo).toInt().minus(1).coerceIn(0, 200))
                        }
                        else -> Text("$name: $v")
                    }
                }
            }
        }
    }
}

/** A float as the unit's screen would round it: 0..1 knobs as 0.0..10.0, the others as they are. */
fun shown(v: Float, lo: Float, hi: Float): String =
    if (lo == 0f && hi == 1f) String.format(Locale.ROOT, "%.1f", v * 10) else String.format(Locale.ROOT, if (hi - lo >= 1000) "%.0f" else if (hi - lo >= 20) "%.1f" else "%.2f", v)

@Composable
fun PresetList(st: UiState, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (st.preset - 3).coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.presets), style = MaterialTheme.typography.headlineSmall)
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            itemsIndexed(st.names) { i, name ->
                Row(Modifier.fillMaxWidth().clickable { onPick(i) }
                    .background(if (i == st.preset) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("%03d".format(i), Modifier.width(56.dp), fontWeight = FontWeight.Bold)
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
