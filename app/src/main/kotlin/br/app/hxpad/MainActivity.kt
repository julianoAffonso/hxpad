package br.app.hxpad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model: HxViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App(model) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.connect()          // opened by plugging the unit in
    }
}

@Composable
private fun App(model: HxViewModel) {
    val st by model.state.collectAsStateWithLifecycle()
    var presets by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (st.link) {
            Link.Connected -> if (presets) PresetList(st, onPick = { presets = false; model.selectPreset(it) }, onClose = { presets = false })
            else Editor(st, model, onPresets = { presets = true })
            else -> Waiting(st, model::connect)
        }
    }
}

@Composable
private fun Waiting(st: UiState, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(when (st.link) {
            Link.NoUnit -> stringResource(R.string.no_unit)
            Link.NeedsPermission -> stringResource(R.string.needs_permission)
            Link.Connecting -> stringResource(R.string.connecting)
            else -> st.error
        }, style = MaterialTheme.typography.titleMedium)
        if (st.link != Link.Connecting) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = retry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun Editor(st: UiState, model: HxViewModel, onPresets: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onPresets).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("%03d".format(st.preset), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(st.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (st.modified) Text(stringResource(R.string.modified), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
        Text("${stringResource(R.string.dsp)} ${st.dsp / 100}%", style = MaterialTheme.typography.titleMedium,
            color = if (st.dsp > 9000) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
    HorizontalDivider()
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((row, cells) in listOf(Preset.ROW_A, Preset.ROW_B).withIndex()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (cell in cells) {
                val block = st.blocks.firstOrNull { it.row == row && HxViewModel.cell(it) == cell }
                Cell(block, model.catalog, selected = st.selected == cell, modifier = Modifier.weight(1f)) { if (block != null) model.select(cell) }
            }
        }
    }
    HorizontalDivider()
    val block = st.blocks.firstOrNull { HxViewModel.cell(it) == st.selected }
    if (block == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_block)) }
    else Knobs(block, model.catalog[block.model], onOn = { model.setOn(st.selected, it) }, onValue = { i, v -> model.setValue(st.selected, i, v) })
}

private fun colour(category: String) = when (category) {
    "amp", "preamp" -> Color(0xFFD32F2F)
    "cab", "impulse" -> Color(0xFF8D6E63)
    "distortion" -> Color(0xFFF57C00)
    "dynamics" -> Color(0xFFFBC02D)
    "eq" -> Color(0xFFFDD835)
    "modulation" -> Color(0xFF1E88E5)
    "delay" -> Color(0xFF43A047)
    "reverb" -> Color(0xFFE64A19)
    "pitch", "synth" -> Color(0xFF8E24AA)
    "filter", "wah" -> Color(0xFF7E57C2)
    "volume" -> Color(0xFF00ACC1)
    "fxloop", "send", "return" -> Color(0xFF26A69A)
    "looper" -> Color(0xFF9E9E9E)
    else -> Color(0xFF607D8B)
}

@Composable
private fun Cell(block: Preset.Block?, catalog: Catalog, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val m = block?.let { catalog[it.model] }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.aspectRatio(1f).clip(shape)
            .background(if (block == null) Color.Transparent else colour(m?.category ?: "").copy(alpha = if (block.on) 1f else 0.35f))
            .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color.White.copy(alpha = 0.25f), shape)
            .clickable(onClick = onClick).padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (block != null) Text(m?.name ?: "#${block.model}", fontSize = 10.sp, lineHeight = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
            color = Color.Black, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Knobs(block: Preset.Block, m: Catalog.Model?, onOn: (Boolean) -> Unit, onValue: (Int, Mp) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(block.row, block.column) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(m?.name ?: "#${block.model}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Switch(checked = block.on, onCheckedChange = onOn)
        }
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            itemsIndexed(block.values) { i, v ->
                val knob = m?.knobs?.getOrNull(i)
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
private fun shown(v: Float, lo: Float, hi: Float): String =
    if (lo == 0f && hi == 1f) String.format(Locale.ROOT, "%.1f", v * 10) else String.format(Locale.ROOT, if (hi - lo >= 100) "%.0f" else "%.2f", v)

@Composable
private fun PresetList(st: UiState, onPick: (Int) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (st.preset - 3).coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text(stringResource(R.string.presets), style = MaterialTheme.typography.headlineSmall)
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
