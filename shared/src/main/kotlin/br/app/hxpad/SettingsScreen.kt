package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.stringResource
import java.text.Normalizer

/**
 * The unit's Global Settings, page by page as its own menu has them, drawn as the editor is. A change holds at once and stays
 * in the unit.
 *
 * The pages are told apart as the chain's blocks are, each by a drawing and a colour of its own: down the side where the window
 * is wide (a tablet, a phone lying down, where the names give way to the drawings alone), along the top on a phone standing.
 * A page is its settings in groups, a card a group (SettingsPages.kt says which, SettingsControls.kt draws the controls); three
 * of them are drawings: the signal's way for Ins/Outs, the pedal for Footswitches, the curve for the Global EQ.
 *
 * The title's line looks for a setting by its name over every page: in a wide window it has the field itself; on a phone
 * standing, a key that opens the field over the title, with the way back out of it at its start. What is found is drawn the
 * same at any width, each page's under its name; the pages' line stays, none chosen, and a tap on a page ends the search.
 */
@Composable
fun SettingsScreen(st: UiState, model: HxViewModel, onClose: () -> Unit, start: String = "", /** shows a footswitch where the preset's own is chosen */ onPreset: ((n: Int, held: Boolean) -> Unit)? = null,
                   /** the footswitch its page comes with open, and whether at its hold */ footswitch: Pair<Int, Boolean> = 0 to false, onStarted: () -> Unit = {}) {
    val defs = model.settingDefs
    val pages = remember(defs) { defs.map { it.page }.distinct() }
    var page by rememberSaveable { mutableStateOf(start.takeIf { it in pages } ?: pages.firstOrNull() ?: "") }
    var query by rememberSaveable { mutableStateOf("") }
    // on a phone standing: the field is open over the title
    var searching by rememberSaveable { mutableStateOf(false) }
    val window = windowClass()
    val wide = !window.compactWidth
    // the settings with their names and their values' texts in full, in the reader's language
    val shown = remember(defs, st.writesOwnSettings, model.labels.language) { defs.map { it.shown(model.labels, st.writesOwnSettings) } }
    val on = remember(defs) { defs.mapNotNull { d -> onValue(d)?.let { d.id to it } }.toMap() }
    Column(Modifier.fillMaxSize()) {
        val search = stringResource(R.string.settings_search)
        val closeSearch = stringResource(R.string.settings_search_close)
        if (!wide && searching && defs.isNotEmpty()) {
            BackHandler { searching = false; query = "" }
            // as tall as the title it takes the place of, so nothing under it moves
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = if (window.compactHeight) 8.dp else 16.dp, bottom = if (window.compactHeight) 8.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { searching = false; query = "" }.semantics { contentDescription = closeSearch }, contentAlignment = Alignment.Center) {
                    Text("‹", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall)
                }
                SearchField(stringResource(R.string.settings_search), query, { query = it }, Modifier.weight(1f), focused = true)
            }
        } else ScreenTitle(stringResource(R.string.settings), onClose) {
            if (defs.isEmpty()) Unit
            else if (wide) SearchField(stringResource(R.string.settings_search), query, { query = it }, Modifier.width(if (window.expandedWidth) 300.dp else 220.dp))
            else Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { searching = true }.semantics { contentDescription = search }, contentAlignment = Alignment.Center) {
                Glyph("search", MaterialTheme.colorScheme.primary, Modifier.size(22.dp).clearAndSetSemantics {})
            }
        }
        if (st.settingsLoading) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        if (defs.isEmpty()) { Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_settings)) }; return@Column }
        if (!wide) PageStrip(pages, page.takeIf { query.isBlank() }.orEmpty(), model.labels) { page = it; query = ""; searching = false }
        Row(Modifier.fillMaxSize()) {
            // lying down on a phone the rail is its drawings alone: the page's name is over its settings
            val names = !window.compactHeight
            if (wide) PageRail(pages, page.takeIf { query.isBlank() }, model.labels, names) { page = it; query = "" }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val room = maxWidth - 32.dp
                val columns = if (room >= 720.dp) 2 else 1
                val look = SettingsLook(st.settings, SettingsPages.colour(page), narrow = room / columns < 430.dp, ring = if (window.expandedWidth) 72.dp else 64.dp, on = on) { id, v -> model.setSetting(id, v) }
                // a page starts at its top; what is looked for, too
                key(page, query.isBlank()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (query.isNotBlank()) Found(query.trim(), pages, defs, shown, model.labels, look, columns)
                        else {
                            val mine = shown.filter { it.page == page }
                            val name = model.labels(page)
                            if (wide && !names) Row(verticalAlignment = Alignment.CenterVertically) {
                                Glyph(page, look.tint, Modifier.size(22.dp).clearAndSetSemantics {})
                                Text(name, Modifier.padding(start = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                            when (page) {
                                "Ins/Outs" -> InsOutsPage(mine, look.copy(narrow = room >= 780.dp || room < 430.dp), across = room >= 780.dp)
                                "Footswitches" -> FootswitchesPage(mine, look.copy(narrow = room < 430.dp), room, window.compactHeight,
                                    FsContext(st, defs, model.labels, blockRefs(st, model.catalog), FsActions(model::setCommand, model::setSetting, model::setBypassCc, { model.show(it); onClose() }, onPreset), footswitch, onStarted))
                                "Global EQ" -> GlobalEqPage(mine, look, room, window.compactHeight)
                                else -> GroupsPage(page, mine, look, columns)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The settings whose name has [query] in it, of every page, each page's under its name and in its colour. */
@Composable
private fun Found(query: String, pages: List<String>, defs: List<Settings.Def>, shown: List<Settings.Def>, labels: Labels, look: SettingsLook, columns: Int) {
    val found = remember(query, defs, shown) {
        val wanted = fold(query)
        // by the name in the reader's language and by the one the unit writes
        val own = defs.associate { it.id to it.name }
        shown.filter { wanted in fold(it.name) || wanted in fold(own[it.id].orEmpty()) }
    }
    if (found.isEmpty()) { Text(stringResource(R.string.settings_search_none, query), Modifier.padding(8.dp).alpha(0.8f)); return }
    val by = pages.map { p -> p to found.filter { it.page == p } }.filter { it.second.isNotEmpty() }
    Columns(columns, by.map { it.second.size }) { i ->
        val (p, list) = by[i]
        SettingsCard(labels(p), SettingsPages.colour(p)) { SettingsList(list, look.copy(tint = SettingsPages.colour(p))) }
    }
}

/** Of a setting that is an on and off (the unit's texts for its two values say so), the value that is "on". */
private fun onValue(d: Settings.Def): Int? {
    if (d.options.size != 2) return null
    val texts = d.options.map { it.second }.toSet()
    return when (texts) {
        setOf("Off", "On") -> d.options.first { it.second == "On" }.first
        setOf("Bypassed", "Active") -> d.options.first { it.second == "Active" }.first
        else -> null
    }
}

/**
 * A page's tile, drawn as a block's cell: a dark card with the page's colour as a lit strip and its drawing; the chosen one is
 * edged in its colour and glows, as the selected block does.
 */
@Composable
private fun PageTile(page: String, name: String, chosen: Boolean, showName: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint = SettingsPages.colour(page)
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.heightIn(min = 48.dp).height(IntrinsicSize.Min)
        .shadow(if (chosen) 10.dp else 0.dp, shape, ambientColor = tint, spotColor = tint)
        .clip(shape)
        .background(if (chosen) Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh))
            else Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainer)))
        .border(if (chosen) 2.dp else 1.dp, if (chosen) tint else tint.copy(alpha = 0.3f), shape)
        .selectable(selected = chosen, role = Role.Tab, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = name },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(6.dp).fillMaxHeight().background(if (chosen) tint else tint.copy(alpha = 0.25f)))
        Glyph(page, tint.copy(alpha = if (chosen) 1f else 0.75f), Modifier.padding(start = if (showName) 8.dp else 9.dp, end = if (showName) 0.dp else 9.dp).size(26.dp))
        if (showName) Text(name, Modifier.padding(start = 8.dp, end = 12.dp).clearAndSetSemantics {}, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
            lineHeight = MaterialTheme.typography.labelMedium.lineHeight, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (chosen) 1f else 0.75f))
    }
}

/** The pages down the side of a wide window. */
@Composable
private fun PageRail(pages: List<String>, page: String?, labels: Labels, names: Boolean, onPick: (String) -> Unit) {
    val said = stringResource(R.string.settings_pages)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (pages.indexOf(page) - 3).coerceAtLeast(0))
    LazyColumn(Modifier.width(if (names) 196.dp else 68.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLowest).selectableGroup().semantics { contentDescription = said },
        state = state, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(pages, key = { it }) { p -> PageTile(p, labels(p), p == page, names, Modifier.fillMaxWidth()) { onPick(p) } }
    }
}

/** The pages along the top of a narrow one, all in sight: on one line up to five, on two past that. */
@Composable
private fun PageStrip(pages: List<String>, page: String, labels: Labels, onPick: (String) -> Unit) {
    val said = stringResource(R.string.settings_pages)
    val across = if (pages.size <= 5) pages.size else (pages.size + 1) / 2
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).selectableGroup().semantics { contentDescription = said }.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in pages.chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (p in line) PageCell(p, labels(p), p == page, Modifier.weight(1f)) { onPick(p) }
            repeat(across - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A page as a cell of the chain: its colour as a lit strip, its drawing, and its name under it. */
@Composable
private fun PageCell(page: String, name: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint = SettingsPages.colour(page)
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.height(56.dp).clip(shape).background(if (chosen) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer)
        .border(if (chosen) 2.dp else 1.dp, if (chosen) tint else tint.copy(alpha = 0.3f), shape)
        .selectable(selected = chosen, role = Role.Tab, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(if (chosen) tint else tint.copy(alpha = 0.25f)))
        Glyph(page, tint.copy(alpha = if (chosen) 1f else 0.8f), Modifier.padding(top = 4.dp).size(18.dp))
        Box(Modifier.weight(1f).padding(horizontal = 2.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) { WholeWords(name, MaterialTheme.colorScheme.onSurface.copy(alpha = if (chosen) 1f else 0.8f), 11f) }
    }
}

/** The setting with its name and its values' texts in full, in the reader's language. */
private fun Settings.Def.shown(labels: Labels, writable: Boolean) = copy(name = labels(name), options = options.map { (v, t) -> v to labels(t) }, readonly = Settings.locked(this, writable))
