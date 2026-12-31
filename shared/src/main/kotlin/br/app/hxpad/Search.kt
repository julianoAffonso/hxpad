package br.app.hxpad

import androidx.compose.foundation.layout.RowScope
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

/** A text as it is looked for: without its accents, in small letters. */
internal fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()
private val ACCENTS = Regex("\\p{M}+")

/** The field that looks for something by its name ([hint] says what): on the title's line, a finger high. */
@Composable
internal fun SearchField(hint: String, query: String, onChange: (String) -> Unit, modifier: Modifier, focused: Boolean = false) {
    val clear = stringResource(R.string.settings_search_clear)
    val ink = MaterialTheme.colorScheme.onSurface
    // opened by its key, it is ready to be typed in
    val focus = remember { FocusRequester() }
    if (focused) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BasicTextField(query, { onChange(it.take(40)) }, modifier.height(44.dp).focusRequester(focus).semantics { contentDescription = hint }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        decorationBox = { field ->
            Row(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Glyph("search", ink.copy(alpha = 0.7f), Modifier.size(18.dp).clearAndSetSemantics {})
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, Modifier.alpha(0.5f).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (query.isNotEmpty()) Box(Modifier.size(44.dp).clip(CircleShape).clickable { onChange("") }.semantics { contentDescription = clear }, contentAlignment = Alignment.Center) {
                    Text("×", style = MaterialTheme.typography.titleLarge)
                }
            }
        })
}

/** A list's title with the field that looks in it: under the title, or beside it where there is no height to spare. [trailing] stays on the title's line. */
@Composable
internal fun TitleWithSearch(title: String, hint: String, query: String, onChange: (String) -> Unit, onClose: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    val short = windowClass().compactHeight
    ScreenTitle(title, onClose) { if (short) SearchField(hint, query, onChange, Modifier.width(180.dp)); trailing() }
    if (!short) SearchField(hint, query, onChange, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
}
