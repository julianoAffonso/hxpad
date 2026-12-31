package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.openPage
import br.app.hxpad.platform.stringResource

private const val DONATE = "https://buymeacoffee.com/julianoaffonso"

@Composable
fun About(checking: Boolean = false, firmware: br.app.hxpad.core.BuildInfo? = null,
          /** what the unit in the session runs; null with no unit */
          runs: br.app.hxpad.core.Firmware? = null, onUpdate: () -> Unit = {}, onTrial: () -> Unit = {}, onInstall: () -> Unit = {}, onClose: () -> Unit,
          /** the address of the bridge the session goes through; null with the cable */
          bridge: String? = null, /** that bridge is the ESP32 board: what it cannot do is said and off */ board: Boolean = false, onLeaveBridge: () -> Unit = {},
          /** opens the remote control, on a computer */ onRemote: (() -> Unit)? = null,
          /** and the AI assistant's window */ onAssistant: (() -> Unit)? = null) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.about), style = MaterialTheme.typography.headlineSmall)
        }
        HorizontalDivider()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 720.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                androidx.compose.material3.OutlinedButton(onClick = onUpdate, enabled = !checking) { Text(stringResource(if (checking) R.string.update_checking else R.string.update_check)) }
            }
            if (onRemote != null) androidx.compose.material3.OutlinedButton(onClick = onRemote) { Text(stringResource(R.string.remote_control)) }
            if (onAssistant != null) androidx.compose.material3.OutlinedButton(onClick = onAssistant) { Text(stringResource(R.string.assistant)) }
            if (runs != null || firmware != null || bridge != null) Part(stringResource(R.string.about_unit)) {
                if (runs != null) Text(when {
                    !runs.known -> stringResource(R.string.about_unit_unknown, runs.versionText.ifEmpty { "?" }, runs.device.ifEmpty { "?" })
                    runs.kind == br.app.hxpad.core.Firmware.Kind.STOCK -> stringResource(R.string.about_unit_stock, runs.versionText)
                    runs.kind == br.app.hxpad.core.Firmware.Kind.HXTRA_UNTOLD -> stringResource(R.string.about_unit_untold, runs.versionText)
                    else -> stringResource(R.string.about_unit_custom, runs.versionText)
                }, style = MaterialTheme.typography.bodyMedium)
                if (firmware != null && firmware.features.isNotEmpty()) {
                    Text(stringResource(R.string.about_extras), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (f in firmware.features) Text(f.replace('_', ' '), Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (bridge != null) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.net_via, bridge), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.OutlinedButton(onClick = onLeaveBridge) { Text(stringResource(R.string.net_leave)) }
                }
            }
            Part(stringResource(R.string.about_app)) {
                Text(stringResource(R.string.about_what), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.about_free), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { runCatching { context.openPage(DONATE) } }) { Text(stringResource(R.string.donate)) }
                androidx.compose.material3.TextButton(onClick = { runCatching { context.openPage("https://stagebook.app.br") } }) { Text(stringResource(R.string.about_stagebook)) }
            }
            Part(stringResource(R.string.about_privacy_title)) {
                SaidBody(Said.of(stringResource(R.string.about_privacy)))
                HorizontalDivider()
                val on by ErrorReports.on.collectAsState()
                Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { ErrorReports.turn(it, context.kept(ErrorReports.KEPT)) },
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.reports_on), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.reports_what), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = on, onCheckedChange = null)
                }
            }
            Part(stringResource(R.string.about_credits)) { SaidBody(Said.of(stringResource(R.string.about_credits_text))) }
            Text(stringResource(R.string.about_disclaimer), Modifier.widthIn(max = 720.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            // for who builds a firmware of their own: asked about before it opens
            if (board) Text(stringResource(R.string.about_board), Modifier.widthIn(max = 720.dp), style = MaterialTheme.typography.bodyMedium)
            androidx.compose.material3.TextButton(onClick = onInstall, enabled = !board) { Text(stringResource(R.string.install_title)) }
            androidx.compose.material3.TextButton(onClick = onTrial, enabled = !board) { Text(stringResource(R.string.ram_trial)) }
        }
    }
}

/** A part of the page under its own name. A line of text is never wider than the eye follows. */
@Composable
private fun Part(title: String, content: @Composable () -> Unit) = Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    content()
}
