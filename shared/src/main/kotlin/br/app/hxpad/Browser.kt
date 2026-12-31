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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Blocks
import br.app.hxpad.platform.stringResource
import java.util.Locale

/** the favourites' own shelf, first in the list while there is any */
private const val FAVOURITES = "\u2605"

private val IR_LENGTH = Regex("ImpulseResponse(\\d+)")

/** The models a cell may take, by category; each with the DSP it costs as the unit counts it. [limit] is the firmware's own ([br.app.hxpad.core.Firmware.dspLimit]). */
@Composable
fun Browser(catalog: Catalog, labels: Labels, counted: Int, limit: Int, current: Int?, onPick: (Int) -> Unit, onClose: () -> Unit, only: Set<String>? = null,
            favourites: Set<String> = emptySet(), onFavourite: (String, Boolean) -> Unit = { _, _ -> }) {
    // `only`: the shelves offered, when what is picked must be of a kind (a cab for an amp)
    val offered = catalog.browser.filter { only == null || it.first in only }
    // the models marked with the star, of the shelves offered, on a shelf of their own before the others
    // a cab marked when its pair's half was still on a line of its own
    val marked = favourites.map { it.removeSuffix(Catalog.PAIR) }.toSet()
    val starred = Blocks.favourites(offered, marked) { it.second.symbol }
    val groups = if (starred.isEmpty()) offered else listOf(FAVOURITES to starred) + offered
    var picked by rememberSaveable { mutableStateOf(current?.let { catalog[it]?.let(Catalog::shelf) } ?: groups.firstOrNull()?.first ?: "") }
    // the last favourite unmarked takes its shelf away: the first of the others shows
    val category = if (groups.any { it.first == picked }) picked else groups.firstOrNull()?.first ?: ""
    val addText = stringResource(R.string.favourite_add)
    val removeText = stringResource(R.string.favourite_remove)
    var query by rememberSaveable { mutableStateOf("") }
    val wanted = fold(query.trim())
    // what is looked for is looked for on every shelf, each model once, with its shelf's name
    val found = remember(offered, wanted) { if (wanted.isEmpty()) emptyList() else offered.flatMap { (c, all) -> all.filter { wanted in fold(it.second.name) }.map { c to it } } }
    // a phone standing: a narrower list of shelves, and each model on two lines, so its name has the line
    val narrow = windowClass().compactWidth
    Column(Modifier.fillMaxSize()) {
        TitleWithSearch(stringResource(R.string.pick_model), stringResource(R.string.model_search), query, { query = it }, onClose) {
            // what admits a block: the preset's counted total against the unit's limit
            Text(stringResource(R.string.counted, counted / 100, limit / 100), Modifier.padding(start = 8.dp).alpha(0.8f), maxLines = 1, softWrap = false,
                style = if (narrow) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge)
        }
        HorizontalDivider()
        Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.width(if (narrow) 128.dp else 200.dp).fillMaxHeight()) {
                items(groups) { (c, _) ->
                    Row(Modifier.fillMaxWidth().clickable { picked = c; query = "" }
                        .background(if (c == category && wanted.isEmpty()) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .heightIn(min = 48.dp).padding(horizontal = if (narrow) 10.dp else 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (c == FAVOURITES) Text("\u2605", Modifier.width(12.dp), color = MaterialTheme.colorScheme.primary, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        else Box(Modifier.size(12.dp).clip(CircleShape).background(colour(c)))
                        Spacer(Modifier.width(if (narrow) 8.dp else 10.dp))
                        Text(if (c == FAVOURITES) stringResource(R.string.favourites) else labels(c), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = if (narrow) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (wanted.isNotEmpty() && found.isEmpty()) Text(stringResource(R.string.model_search_none, query.trim()), Modifier.padding(16.dp))
            // a shelf, and what is found, each from its top
            else key(category, wanted) { LazyColumn(Modifier.fillMaxSize()) {
                items(if (wanted.isNotEmpty()) found else groups.firstOrNull { it.first == category }?.second.orEmpty().map { category to it }) { (shelf, model) ->
                    val (id, m) = model
                    val stereo = m.symbol.endsWith("Stereo")
                    // the catalogue calls every IR block "IR": the two lengths are told apart by what their symbol says
                    val title = IR_LENGTH.find(m.symbol)?.let { "${m.name} ${it.groupValues[1]}" } ?: m.name
                    Row(Modifier.fillMaxWidth().clickable { onPick(id) }
                        .background(if (id == current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .heightIn(min = 48.dp).padding(start = if (narrow) 12.dp else 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val ways = if (stereo) "Stereo" else if (m.symbol.endsWith("Mono")) "Mono" else ""
                        val cost = String.format(Locale.ROOT, "%.1f%%", m.cost / 100f)
                        val from = if (wanted.isEmpty()) "" else labels(shelf)
                        if (narrow) Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(from, ways, cost).filter { it.isNotEmpty() }.joinToString("  ·  "), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        } else {
                            Text(listOf(title, ways, from).filter { it.isNotEmpty() }.joinToString("  ·  "), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(cost, Modifier.alpha(0.7f))
                        }
                        // the star: this model on the favourites' shelf, or off it
                        val on = m.symbol in marked
                        if (m.symbol.isEmpty()) Spacer(Modifier.size(44.dp))
                        else Box(Modifier.size(44.dp).clip(CircleShape).clickable { onFavourite(m.symbol, !on); if (on && m.symbol + Catalog.PAIR in favourites) onFavourite(m.symbol + Catalog.PAIR, false) }.semantics { contentDescription = if (on) removeText else addText },
                            contentAlignment = Alignment.Center) {
                            Text(if (on) "\u2605" else "\u2606", color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            } }
        }
    }
}
