package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What is copied, and how to paste it: said for as long as it waits. */
@Composable
fun ClipBanner(name: String, onForget: () -> Unit) = Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(R.string.block_copied, name), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
    TextButton(onClick = onForget) { Text(stringResource(R.string.cancel)) }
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
