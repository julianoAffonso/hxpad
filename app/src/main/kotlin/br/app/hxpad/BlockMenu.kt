package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
 * A block's small menu: copy it, paste the copied one over it, and keep its values as what its model starts with.
 * `model` is the half that shows (an amp, or its cab): the default is that model's.
 */
@Composable
fun BlockMenu(title: String, model: String, copied: String?, canDefault: Boolean, hasDefault: Boolean,
              onCopy: () -> Unit, onPaste: () -> Unit, onSaveDefault: () -> Unit, onClearDefault: () -> Unit, onDismiss: () -> Unit) =
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                TextButton(onClick = { onCopy(); onDismiss() }) { Text(stringResource(R.string.block_copy)) }
                if (copied != null) TextButton(onClick = { onDismiss(); onPaste() }) { Text(stringResource(R.string.block_paste, copied)) }
                if (canDefault) TextButton(onClick = { onSaveDefault(); onDismiss() }) { Text(stringResource(R.string.default_save, model)) }
                if (hasDefault) TextButton(onClick = { onClearDefault(); onDismiss() }) { Text(stringResource(R.string.default_clear, model)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })

/**
 * The paste asked for at a cell: over a block (`replaced` is its name) it is confirmed as a replacement; at a free cell it
 * is confirmed as it is, or refused with the reason when the preset already holds every block it may (`full`).
 */
@Composable
fun PasteDialog(copied: String, replaced: String?, full: Boolean, onPaste: () -> Unit, onDismiss: () -> Unit) {
    if (replaced == null && full) return AlertDialog(onDismissRequest = onDismiss,
        text = { Text(stringResource(R.string.block_paste_full)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } })
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (replaced == null) stringResource(R.string.block_paste_here, copied) else stringResource(R.string.block_replace_title)) },
        text = if (replaced == null) null else ({ Text(stringResource(R.string.block_replace_text, replaced, copied)) }),
        confirmButton = { TextButton(onClick = { onPaste(); onDismiss() }) { Text(stringResource(if (replaced == null) R.string.block_paste_go else R.string.preset_paste_go)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
