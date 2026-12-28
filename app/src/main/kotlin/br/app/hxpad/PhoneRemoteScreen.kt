package br.app.hxpad

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import br.app.hxpad.platform.NetworkAccess
import br.app.hxpad.platform.rememberNetworkAccess

internal fun phoneWords(context: Context) = Words(context.resources.configuration.locales[0].language == "pt", phone = true)

/**
 * What Android has its user decide about an app that goes on with the screen off, as it is now. [always]: the unit is a sound
 * card too, and Android lets an app be the one it always opens with only when that app may use the microphone (ResolverActivity,
 * resetAlwaysOrOnceButtonBar); without it a cable put back waits for somebody to unlock the device.
 */
internal class Leave(val notifications: Boolean, val battery: Boolean, val always: Boolean) {
    companion object {
        fun of(context: Context) = Leave(context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() != false,
            context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false, mayListen(context))
    }
}

/**
 * The remote control's window with what Android wants asked: the local network, without which it cannot be turned on, and the
 * notification, without which it goes on all the same. Both when it is turned on, and not before.
 */
@Composable
internal fun PhoneRemoteDialog(remote: PhoneRemote, /** the local network's permission, or a test's (Android 17 alone has it) */ access: @Composable (onAnswer: (Boolean) -> Unit) -> NetworkAccess = { rememberNetworkAccess(it) },
                               onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val words = remember(resources.configuration) { phoneWords(context) }
    val refused by remote.refused.collectAsState()
    var noNetwork by rememberSaveable { mutableStateOf(false) }
    var noMicrophone by rememberSaveable { mutableStateOf(false) }
    var leave by remember { mutableStateOf(Leave.of(context)) }
    // back from the system's own screens
    LifecycleResumeEffect(Unit) { leave = Leave.of(context); onPauseOrDispose {} }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { leave = Leave.of(context); remote.turn(true) }
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> leave = Leave.of(context); noMicrophone = !granted }
    fun goOn() { if (Build.VERSION.SDK_INT >= 33 && !leave.notifications) notify.launch(Manifest.permission.POST_NOTIFICATIONS) else remote.turn(true) }
    val network = access { granted -> noNetwork = !granted; if (granted) goOn() }
    RemoteDialog(remote.control, words, onTurn = { on -> if (!on) remote.turn(false) else if (!network.allowed()) network.ask() else { noNetwork = false; goOn() } }, onClose = onClose, more = { on ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!on && noNetwork) {
                Text(stringResource(R.string.remote_no_network), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { context.open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)) }) { Text(stringResource(R.string.remote_permissions)) }
            }
            if (!on && refused) Text(stringResource(R.string.remote_refused), color = MaterialTheme.colorScheme.error)
            if (on && !leave.notifications) Text(stringResource(R.string.remote_quiet), style = MaterialTheme.typography.bodySmall)
            if (on) Text(stringResource(if (leave.always) R.string.remote_always else R.string.remote_always_ask), style = MaterialTheme.typography.bodySmall)
            if (on && !leave.always) {
                // refused for good, Android asks no more: its own page of the app is what is left
                if (noMicrophone) OutlinedButton(onClick = { context.open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)) }) { Text(stringResource(R.string.remote_permissions)) }
                else OutlinedButton(onClick = { listen.launch(Manifest.permission.RECORD_AUDIO) }) { Text(stringResource(R.string.remote_always_allow)) }
            }
            if (on && !leave.battery) {
                Text(stringResource(R.string.remote_battery), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { context.open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) { Text(stringResource(R.string.remote_battery_open)) }
            }
            Text(stringResource(R.string.remote_limits), style = MaterialTheme.typography.bodySmall)
        }
    })
}

/** One of the system's screens; a device without it is left as it is. */
private fun Context.open(what: String, of: Uri? = null) { runCatching { startActivity(Intent(what, of)) }.onFailure { br.app.hxpad.platform.warn("no screen for $what", it) } }
