package br.app.hxpad

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

private const val DONATE = "https://buymeacoffee.com/julianoaffonso"

@Composable
fun About(checking: Boolean = false, firmware: br.app.hxpad.core.BuildInfo? = null,
          /** what the unit in the session runs; null with no unit */
          runs: br.app.hxpad.core.Firmware? = null, onUpdate: () -> Unit = {}, onTrial: () -> Unit = {}, onClose: () -> Unit,
          /** the address of the bridge the session goes through; null with the cable */
          bridge: String? = null, onLeaveBridge: () -> Unit = {}) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.about), style = MaterialTheme.typography.headlineSmall)
        }
        HorizontalDivider()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), Modifier.alpha(0.7f))
            androidx.compose.material3.OutlinedButton(onClick = onUpdate, enabled = !checking) { Text(stringResource(if (checking) R.string.update_checking else R.string.update_check)) }
            if (runs != null) Text(when {
                !runs.known -> stringResource(R.string.about_unit_unknown, runs.versionText.ifEmpty { "?" }, runs.device.ifEmpty { "?" })
                runs.kind == br.app.hxpad.core.Firmware.Kind.STOCK -> stringResource(R.string.about_unit_stock, runs.versionText)
                runs.kind == br.app.hxpad.core.Firmware.Kind.HXTRA_UNTOLD -> stringResource(R.string.about_unit_untold, runs.versionText)
                else -> stringResource(R.string.about_unit_custom, runs.versionText)
            }, Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
            if (firmware != null) Text(stringResource(R.string.about_firmware, firmware.features.joinToString(", ")), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
            if (bridge != null) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.net_via, bridge), Modifier.weight(1f, fill = false))
                androidx.compose.material3.OutlinedButton(onClick = onLeaveBridge) { Text(stringResource(R.string.net_leave)) }
            }
            Text(stringResource(R.string.about_what))
            Text(stringResource(R.string.about_free))
            Button(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DONATE))) } }) { Text(stringResource(R.string.donate)) }
            Text(stringResource(R.string.about_privacy))
            Text(stringResource(R.string.about_disclaimer), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            // for who builds a firmware of their own: asked about before it opens
            androidx.compose.material3.TextButton(onClick = onTrial) { Text(stringResource(R.string.ram_trial)) }
        }
    }
}
