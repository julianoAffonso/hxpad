package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Mp
import java.util.Locale

/** The unit's Global Settings, page by page as its own menu has them. A change holds at once and stays in the unit. */
@Composable
fun SettingsScreen(st: UiState, model: HxViewModel, onClose: () -> Unit, start: String = "") {
    val defs = model.settingDefs
    val pages = remember(defs) { defs.map { it.page }.distinct() }
    var page by rememberSaveable { mutableStateOf(start.takeIf { it in pages } ?: pages.firstOrNull() ?: "") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall)
        }
        if (st.settingsLoading) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        if (defs.isEmpty()) { Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_settings)) }; return@Column }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pages.forEach { p -> FilterChip(selected = p == page, onClick = { page = p }, label = { Text(model.labels(p)) }) }
        }
        if (st.message.isNotEmpty()) Text(stringResource(R.string.refused, st.message), Modifier.fillMaxWidth().clickable { model.clearMessage() }.padding(12.dp),
            color = MaterialTheme.colorScheme.error)
        if (page == "Footswitches") { Footswitches(defs.filter { it.page == page }.map { it.shown(model.labels, st.writesOwnSettings) }, st.settings) { id, v -> model.setSetting(id, v) }; return@Column }
        LazyColumn(Modifier.fillMaxSize()) {
            items(defs.filter { it.page == page }.map { it.shown(model.labels, st.writesOwnSettings) }, key = { it.id }) { d ->
                val v = st.settings[d.id]
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).alpha(if (d.readonly) 0.6f else 1f)) {
                    Setting(d, v) { model.setSetting(d.id, it) }
                }
            }
        }
    }
}

@Composable
private fun Setting(d: Settings.Def, v: Mp?, onChange: (Mp) -> Unit) {
    val enabled = !d.readonly
    when {
        v == null -> Row { Text(d.name, Modifier.weight(1f)); Text("…", Modifier.alpha(0.6f)) }
        v is Mp.Bool && d.options.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.name, Modifier.weight(1f))
            Switch(checked = v.value, enabled = enabled, onCheckedChange = { onChange(Mp.Bool(it)) })
        }
        d.options.isNotEmpty() && (v is Mp.Int || v is Mp.Bool) -> {
            // the value goes back in the type the unit gave it: some two-choice settings are a bool, others an integer
            val now = if (v is Mp.Bool) (if (v.value) 1 else 0) else (v as Mp.Int).value.toInt()
            fun typed(value: Int): Mp = if (v is Mp.Bool) Mp.Bool(value != 0) else Mp.Int(value.toLong(), (v as Mp.Int).format)
            // side by side where there is room; in a narrow window the name takes a line of its own and the choices roll under it
            if (windowClass().compactWidth) {
                Text(d.name)
                Row(Modifier.horizontalScroll(rememberScrollState())) { Choice(d.options, now, enabled) { onChange(typed(it)) } }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, Modifier.weight(1f))
                Choice(d.options, now, enabled) { onChange(typed(it)) }
            }
        }
        v is Mp.Int -> {
            val lo = d.min ?: 0f
            val hi = (d.max ?: 127f).let { if (it > lo) it else lo + 1f }
            Row { Text(d.name, Modifier.weight(1f)); Text(v.value.toString(), Modifier.alpha(0.8f)) }
            Slider(value = v.value.toFloat().coerceIn(lo, hi), enabled = enabled, onValueChange = { onChange(Mp.Int(Math.round(it).toLong(), v.format)) },
                valueRange = lo..hi, steps = (hi - lo).toInt().minus(1).coerceIn(0, 200))
        }
        v is Mp.F32 -> {
            val lo = d.min ?: 0f
            val hi = (d.max ?: 1f).let { if (it > lo) it else lo + 1f }
            Row { Text(d.name, Modifier.weight(1f)); Text(String.format(Locale.ROOT, "%.1f", v.value), Modifier.alpha(0.8f)) }
            Slider(value = v.value.coerceIn(lo, hi), enabled = enabled && d.min != null && d.max != null, onValueChange = { onChange(Mp.F32(it)) }, valueRange = lo..hi)
        }
        else -> Row { Text(d.name, Modifier.weight(1f)); Text(v.toString(), Modifier.alpha(0.6f)) }
    }
}

/** One of a setting's values: up to four sit side by side, one tap away; more open a list. */
@Composable
private fun Choice(options: List<Pair<Int, String>>, now: Int, enabled: Boolean, onPick: (Int) -> Unit) {
    if (options.size <= 4) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, text) -> FilterChip(selected = value == now, enabled = enabled || value == now, onClick = { if (enabled && value != now) onPick(value) }, label = { Text(text) }) }
    } else {
        var open by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(enabled = enabled, onClick = { open = true }) { Text(options.firstOrNull { it.first == now }?.second ?: now.toString()) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) }) }
            }
        }
    }
}

private fun number(v: Mp?) = when (v) { is Mp.Bool -> if (v.value) 1 else 0; is Mp.Int -> v.value.toInt(); else -> null }

/**
 * The footswitches as they sit: the three on the unit, the two of the EXP/FS jack, the five more a customised firmware reads,
 * each with what a press and what a hold does. A function the unit only takes from its own menu shows what it is set to.
 */
@Composable
private fun Footswitches(defs: List<Settings.Def>, values: Map<Int, Mp>, onChange: (Int, Mp) -> Unit) {
    val byId = defs.associateBy { it.id }
    @Composable
    fun Function(label: String, id: Int?) {
        val d = id?.let { byId[it] }
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f).alpha(0.7f), style = MaterialTheme.typography.labelLarge)
            if (d == null) { Text(stringResource(R.string.fs_by_mode), Modifier.alpha(0.6f)); return@Row }
            val v = values[d.id]
            val now = number(v)
            if (now == null) { Text("…"); return@Row }
            if (d.readonly) Text(d.options.firstOrNull { it.first == now }?.second ?: now.toString(), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            else {
                var open by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { open = true }) { Text(d.options.firstOrNull { it.first == now }?.second ?: now.toString()) }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        d.options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text) }, onClick = {
                            open = false
                            onChange(d.id, if (v is Mp.Bool) Mp.Bool(value != 0) else Mp.Int(value.toLong(), (v as Mp.Int).format))
                        }) }
                    }
                }
            }
        }
    }
    @Composable
    fun Switch(n: Int, press: Int?, hold: Int?, modifier: Modifier) = Column(modifier.clip(RoundedCornerShape(14.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).border(3.dp, MaterialTheme.colorScheme.outline, CircleShape), contentAlignment = Alignment.Center) {
                Text("$n", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            Text("  FS$n", style = MaterialTheme.typography.titleMedium)
        }
        Function(stringResource(R.string.fs_press), press)
        if (hold != null && byId[hold] != null) Function(stringResource(R.string.fs_hold), hold)
    }
    @Composable
    fun Group(title: String, switches: List<Triple<Int, Int?, Int?>>) {
        if (switches.none { (_, p, h) -> byId[p] != null || byId[h] != null }) return
        Text(title, Modifier.padding(top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        val perRow = (LocalConfiguration.current.screenWidthDp / 250).coerceIn(1, switches.size.coerceAtMost(5))
        switches.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (n, p, h) -> Switch(n, p, h, Modifier.weight(1f)) }
                repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
    val used = setOf(97, 98, 99, 210, 211, 212, 213, 214, 218, 219, 220, 221, 222)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Group(stringResource(R.string.fs_unit), listOf(Triple(1, null, 210), Triple(2, null, 211), Triple(3, 97, 212)))
        Group(stringResource(R.string.fs_jack), listOf(Triple(4, 98, 213), Triple(5, 99, 214)))
        Group(stringResource(R.string.fs_more), (6..10).map { Triple(it, 212 + it, null) })
        if (defs.any { it.readonly }) Text(stringResource(R.string.on_unit_only_note), Modifier.padding(vertical = 4.dp).alpha(0.6f), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.fs_general), Modifier.padding(top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        defs.filter { it.id !in used }.forEach { d ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).alpha(if (d.readonly) 0.6f else 1f)) { Setting(d, values[d.id]) { onChange(d.id, it) } }
        }
    }
}

/** The setting with its name and its values' texts in full, in the reader's language. */
private fun Settings.Def.shown(labels: Labels, writable: Boolean) = copy(name = labels(name), options = options.map { (v, t) -> v to labels(t) }, readonly = readonly && !writable)
