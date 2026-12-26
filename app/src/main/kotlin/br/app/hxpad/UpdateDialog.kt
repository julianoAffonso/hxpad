package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.VersionNotes
import kotlinx.coroutines.delay

/** how long Android may take to answer an install before the window offers to ask again: its own check of the file can end without a word */
internal const val INSTALL_QUIET_MS = 30_000L

/** New app version: asks, shows the download and opens the Android installer. */
@Composable
fun UpdateDialog(offer: UpdateOffer, onUpdate: () -> Unit, onLater: () -> Unit, onInstall: () -> Unit, onClose: () -> Unit, onAutoBlocker: (() -> Unit)? = null, onQuiet: () -> Unit = {}) {
    val busy = offer is UpdateOffer.Downloading || offer is UpdateOffer.Installing
    var quiet by remember(offer) { mutableStateOf(false) }
    if (offer is UpdateOffer.Installing) LaunchedEffect(offer) { delay(INSTALL_QUIET_MS); quiet = true }
    AppDialog(
        // downloading or installing: tapping outside doesn't close it. Only "Not now" puts the version off: a stray tap outside would
        // hide it until tomorrow
        onDismissRequest = { if (!busy) onClose() },
        dismissOnClickOutside = !busy,
        title = { Text(stringResource(if (offer is UpdateOffer.UpToDate) R.string.update_check else R.string.update_offer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (offer) {
                    is UpdateOffer.Available -> {
                        // several versions: each one's number heads its list, and the first is this one
                        if (offer.notes.size < 2) Text(stringResource(R.string.update_version, offer.versionName.substringBefore(' ')), style = MaterialTheme.typography.bodyLarge)
                        // the list gives way on a short screen: the buttons stay
                        ReleaseNotes(offer.notes, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
                        Text(stringResource(R.string.update_offer_keeps), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is UpdateOffer.Downloading -> {
                        val percent by offer.percent.collectAsState()
                        Text(stringResource(R.string.update_downloading, percent), style = MaterialTheme.typography.bodyLarge)
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    is UpdateOffer.Ready -> {
                        Text(stringResource(R.string.update_offer_ready), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.update_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (onAutoBlocker != null) {
                            Text(stringResource(R.string.update_auto_blocker), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = onAutoBlocker) { Text(stringResource(R.string.update_auto_blocker_open)) }
                        }
                    }
                    is UpdateOffer.Installing -> {
                        Text(stringResource(R.string.update_installing), style = MaterialTheme.typography.bodyLarge)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (quiet) Text(stringResource(R.string.update_quiet), style = MaterialTheme.typography.bodyMedium)
                    }
                    UpdateOffer.Failed -> Text(stringResource(R.string.update_failed), style = MaterialTheme.typography.bodyLarge)
                    UpdateOffer.OtherSigner -> Text(stringResource(R.string.update_other_signer), style = MaterialTheme.typography.bodyLarge)
                    UpdateOffer.UpToDate -> Text(stringResource(R.string.update_latest), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            when (offer) {
                is UpdateOffer.Available -> TextButton(onClick = onUpdate) { Text(stringResource(R.string.update_offer_update)) }
                is UpdateOffer.Ready -> TextButton(onClick = onInstall) { Text(stringResource(R.string.update_install)) }
                UpdateOffer.Failed -> TextButton(onClick = onUpdate) { Text(stringResource(R.string.update_offer_retry)) }
                UpdateOffer.UpToDate, UpdateOffer.OtherSigner -> TextButton(onClick = onClose) { Text("OK") }
                is UpdateOffer.Installing -> if (quiet) TextButton(onClick = onQuiet) { Text(stringResource(R.string.update_offer_retry)) }
                is UpdateOffer.Downloading -> Unit
            }
        },
        dismissButton = {
            when (offer) {
                is UpdateOffer.Available -> TextButton(onClick = onLater) { Text(stringResource(R.string.update_offer_later)) }
                UpdateOffer.Failed -> TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
                else -> Unit
            }
        },
    )
}

/** The bridge in use and the one that is out. [running] is empty for a bridge from before they told their version. */
data class BridgeUpdate(
    val running: String, val published: String,
    /** the app could not connect to it for that */
    val needed: Boolean = false,
    /** it can be done from here; of a bridge that did not let the app in that is only known by asking */
    val able: Boolean = needed,
    val step: Step = Step.OFFER,
    /** the one it is about */
    val bridge: Bridges.Bridge? = null,
    /** what the window says when it failed */
    val why: Int = R.string.bridge_update_failed,
) { enum class Step { OFFER, WORKING, FAILED } }

/** A newer Bridge is out: updated from here when it can be, else the page that shows how is offered. */
@Composable
fun BridgeUpdateDialog(update: BridgeUpdate, onUpdate: () -> Unit, onHow: () -> Unit, onClose: () -> Unit) {
    val working = update.step == BridgeUpdate.Step.WORKING
    val failed = update.step == BridgeUpdate.Step.FAILED
    val here = update.able
    AppDialog(
        onDismissRequest = { if (!working) onClose() },
        title = { Text(stringResource(when { working -> R.string.bridge_update_working_title; failed -> R.string.bridge_update_failed_title; update.needed -> R.string.bridge_update_needed_title; else -> R.string.bridge_update_title })) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when {
                    working -> stringResource(R.string.bridge_update_working)
                    failed -> stringResource(update.why)
                    update.needed -> stringResource(R.string.bridge_update_needed)
                    update.running.isEmpty() -> stringResource(R.string.bridge_update_old, update.published)
                    else -> stringResource(R.string.bridge_update_versions, update.published, update.running)
                }, style = MaterialTheme.typography.bodyLarge)
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (failed) { if (here) TextButton(onClick = onHow) { Text(stringResource(R.string.bridge_update_how)) } }
                else {
                    Text(stringResource(if (here && update.needed) R.string.bridge_update_try else if (here) R.string.bridge_update_here else R.string.bridge_update_there), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.bridge_update_keeps), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { if (!working) TextButton(onClick = if (here) onUpdate else onHow) { Text(stringResource(if (here && failed) R.string.bridge_update_again else if (here) R.string.bridge_update_go else R.string.bridge_update_how)) } },
        dismissButton = { if (!working) TextButton(onClick = onClose) { Text(stringResource(R.string.update_offer_later)) } },
    )
}

/** What's new, in the app's language: one version under "What's new", several under their numbers. */
@Composable
fun ReleaseNotes(notes: List<VersionNotes>, modifier: Modifier = Modifier) {
    val portuguese = LocalConfiguration.current.locales[0].language == "pt"
    val versions = notes.map { it.versionName to if (portuguese) it.pt else it.en }.filter { it.second.isNotEmpty() }
    if (versions.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        versions.forEach { (name, items) ->
            Text(if (versions.size == 1) stringResource(R.string.update_notes_title) else stringResource(R.string.update_version, name.substringBefore(' ')),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items.forEach { item -> Row { Text("•  ", style = MaterialTheme.typography.bodyMedium); Text(item, style = MaterialTheme.typography.bodyMedium) } }
            }
        }
    }
}
