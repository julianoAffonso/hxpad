package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

/** The models a cell may take, by category; each with the DSP it costs as the unit counts it. */
private const val LIMIT = 95

@Composable
fun Browser(catalog: Catalog, labels: Labels, counted: Int, current: Int?, onPick: (Int) -> Unit, onClose: () -> Unit, only: Set<String>? = null) {
    // `only`: the shelves offered, when what is picked must be of a kind (a cab for an amp)
    val groups = catalog.browser.filter { only == null || it.first in only }
    var category by rememberSaveable { mutableStateOf(current?.let { catalog[it]?.let(Catalog::shelf) } ?: groups.firstOrNull()?.first ?: "") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.pick_model), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // what admits a block: the preset's counted total against the unit's limit
            Text(stringResource(R.string.counted, counted / 100, LIMIT), Modifier.alpha(0.8f))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.width(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 132.dp else 200.dp).fillMaxHeight()) {
                items(groups) { (c, _) ->
                    Row(Modifier.fillMaxWidth().clickable { category = c }
                        .background(if (c == category) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(colour(c)))
                        Spacer(Modifier.width(10.dp))
                        Text(labels(c))
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(groups.firstOrNull { it.first == category }?.second ?: emptyList()) { (id, m) ->
                    val stereo = m.symbol.endsWith("Stereo")
                    Row(Modifier.fillMaxWidth().clickable { onPick(id) }
                        .background(if (id == current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(m.name + if (stereo) "  ·  Stereo" else if (m.symbol.endsWith("Mono")) "  ·  Mono" else "",
                            Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(String.format(Locale.ROOT, "%.1f%%", m.cost / 100f), Modifier.alpha(0.7f))
                    }
                }
            }
        }
    }
}
