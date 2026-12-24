package br.app.hxpad

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** A word on what was just done, low on the screen, that goes away by itself. [said]: the text, and a number that is new each time. */
@Composable
fun Passing(said: Pair<Int, String>?, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(said) { if (said != null) { shown = said.second; delay(maxOf(PASSING_MS, said.second.length * 60L)); shown = null } }
    shown?.let { Text(it, modifier.padding(16.dp).widthIn(max = 560.dp).shadow(6.dp, RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(14.dp))
        .padding(horizontal = 18.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodyMedium) }
}
/** Long enough to be read: this, or more for a longer text. */
private const val PASSING_MS = 3500L

/**
 * While the unit does what was asked: what is under it is dimmed and takes no finger. Something done at once shows nothing,
 * and it comes in softly, so that what takes a third of a second does not blink.
 * [text] names what is awaited and covers what is there, which is no longer what it will be; without it, it stays in sight.
 */
@Composable
fun Working(modifier: Modifier, text: String? = null) {
    var shows by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(if (text == null) 300 else 150); shows = true }
    val there by animateFloatAsState(if (shows) 1f else 0f, tween(if (text == null) 350 else 0, easing = FastOutLinearInEasing), label = "working")
    if (shows) Column(modifier.graphicsLayer { alpha = there }.background(MaterialTheme.colorScheme.background.copy(alpha = if (text == null) 0.6f else 1f))
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        val what = stringResource(R.string.working)
        CircularProgressIndicator(Modifier.size(44.dp).semantics { contentDescription = what })
        if (text != null) Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * A short list of things to do, each one tap: what a panel's line had no room for, a block's copy and paste, a preset's own
 * menu. It rolls when the window is shorter than the list, and lying down on a phone the choices sit two side by side.
 */
@Composable
fun ActionMenu(title: String, items: List<PanelAction>, onDismiss: () -> Unit) {
    val short = windowClass().compactHeight
    AppDialog(onDismissRequest = onDismiss,
        title = { Text(title, maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis, style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.rolling()) {
                for (row in items.chunked(if (short) 2 else 1)) Row {
                    for (a in row) TextButton(onClick = { onDismiss(); a.onClick() }, modifier = Modifier.weight(1f)) { Text(a.text, Modifier.fillMaxWidth()) }
                    if (short && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/**
 * The paste asked for at a cell: over a block (`replaced` is its name) it is confirmed as a replacement; at a free cell it
 * is confirmed as it is, or refused with the reason when the preset already holds every block it may (`full`).
 */
@Composable
fun PasteDialog(copied: String, replaced: String?, full: Boolean, onPaste: () -> Unit, onDismiss: () -> Unit, onOther: () -> Unit = {}) {
    if (replaced == null && full) return AppDialog(onDismissRequest = onDismiss,
        text = { Text(stringResource(R.string.block_paste_full)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } })
    AppDialog(onDismissRequest = onDismiss,
        title = { Text(if (replaced == null) stringResource(R.string.block_paste_here, copied) else stringResource(R.string.block_replace_title)) },
        text = if (replaced == null) null else ({ Text(stringResource(R.string.block_replace_text, replaced, copied)) }),
        confirmButton = { TextButton(onClick = { onPaste(); onDismiss() }) { Text(stringResource(if (replaced == null) R.string.block_paste_go else R.string.preset_paste_go)) } },
        dismissButton = { Row {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            // at a free cell the copy may not be what is wanted there
            if (replaced == null) TextButton(onClick = { onDismiss(); onOther() }) { Text(stringResource(R.string.block_paste_other)) }
        } })
}
