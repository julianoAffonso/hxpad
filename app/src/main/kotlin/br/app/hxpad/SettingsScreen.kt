package br.app.hxpad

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
fun SettingsScreen(st: UiState, model: HxViewModel, onClose: () -> Unit) {
    val defs = model.settingDefs
    val pages = remember(defs) { defs.map { it.page }.distinct() }
    var page by rememberSaveable { mutableStateOf(pages.firstOrNull() ?: "") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall)
        }
        if (st.settingsLoading) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        if (defs.isEmpty()) { Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_settings)) }; return@Column }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pages.forEach { p -> FilterChip(selected = p == page, onClick = { page = p }, label = { Text(p) }) }
        }
        if (st.message.isNotEmpty()) Text(stringResource(R.string.refused, st.message), Modifier.fillMaxWidth().clickable { model.clearMessage() }.padding(12.dp),
            color = MaterialTheme.colorScheme.error)
        LazyColumn(Modifier.fillMaxSize()) {
            items(defs.filter { it.page == page }, key = { it.id }) { d ->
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
            var open by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, Modifier.weight(1f))
                Box {
                    OutlinedButton(enabled = enabled, onClick = { open = true }) { Text(d.options.firstOrNull { it.first == now }?.second ?: now.toString()) }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        d.options.forEach { (value, text) ->
                            DropdownMenuItem(text = { Text(text) }, onClick = {
                                open = false
                                onChange(if (v is Mp.Bool) Mp.Bool(value != 0) else Mp.Int(value.toLong(), (v as Mp.Int).format))
                            })
                        }
                    }
                }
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
