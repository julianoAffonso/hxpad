/**
 * What the files the two versions share (shared/) ask of the system, answered by Android. The computer's answers are in
 * desktop/src/main/kotlin/br/app/hxpad/platform, under the same names: a new need of the shared files is one more name in both.
 */
package br.app.hxpad.platform

import android.content.ComponentCallbacks
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/** Whether the person can open the folders HXpad keeps things in: on a computer yes, on a phone or tablet nobody can. */
const val COMPUTER = false

typealias Application = android.app.Application
typealias AndroidViewModel = androidx.lifecycle.AndroidViewModel
typealias Configuration = android.content.res.Configuration
typealias Context = android.content.Context
typealias Resources = android.content.res.Resources
typealias Uri = android.net.Uri
typealias Store = SharedPreferences

val LocalConfiguration get() = androidx.compose.ui.platform.LocalConfiguration
val LocalContext get() = androidx.compose.ui.platform.LocalContext
val LocalResources get() = androidx.compose.ui.platform.LocalResources

@Composable @ReadOnlyComposable inline fun stringResource(@StringRes id: Int): String = androidx.compose.ui.res.stringResource(id)
@Composable @ReadOnlyComposable inline fun stringResource(@StringRes id: Int, vararg args: Any): String = androidx.compose.ui.res.stringResource(id, *args)
@Composable inline fun painterResource(@DrawableRes id: Int) = androidx.compose.ui.res.painterResource(id)

@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

/** What this device is called on the bridge it goes through. */
val deviceName: String get() = Build.MODEL

/** The app's own small store of that name. */
fun Context.kept(name: String): SharedPreferences = getSharedPreferences(name, android.content.Context.MODE_PRIVATE)

/** The user's browser at an address; throws where there is none. */
fun Context.openPage(address: String) = startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(address)))

/** Tells of each change of language while the app lives, until what it gives back is called. */
fun Application.followLanguage(changed: (Configuration) -> Unit): () -> Unit {
    val c = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) = changed(newConfig)
        @Deprecated("the interface still asks for it") override fun onLowMemory() {}
    }
    registerComponentCallbacks(c)
    return { unregisterComponentCallbacks(c) }
}

/** On the thread of the screens: at once when this is it. */
fun onMain(work: () -> Unit) { val main = Looper.getMainLooper(); if (main.isCurrentThread) work() else Handler(main).post(work) }

fun warn(what: String, e: Throwable? = null) { Log.w("hxpad", what, e) }

/** The system's window to pick one file; the picked one, or null. */
@Composable fun rememberFilePicker(onPicked: (Uri?) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), onPicked)
    return { launcher.launch(arrayOf("*/*")) }
}

/** Whether the screens are scrolled by a finger that drags them; a mouse has its wheel. */
const val FINGER_SCROLLS = true
/** Whether a QR code can be read here. */
const val READS_QR = true
/** Whether a page in the browser can hand the app a link (hxpad://): TONE3000's own page answers so. */
const val TAKES_LINKS = true

/** The right to reach the local network, where the system has the user give it. */
class NetworkAccess internal constructor(val allowed: () -> Boolean, val ask: () -> Unit)

/** Android 17's (Manifest.permission.ACCESS_LOCAL_NETWORK, there from API 37) */
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable fun rememberNetworkAccess(onAnswer: (Boolean) -> Unit): NetworkAccess {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onAnswer)
    return NetworkAccess({ Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED }, { ask.launch(LOCAL_NETWORK) })
}

/** Asks Android to leave the app alive, and the device awake, while there is work on the unit. */
fun Context.keepAlive() { startService(Intent(this, br.app.hxpad.WorkService::class.java)) }

/** Asks to read this document again in the app's next lives, too. */
fun Context.keepReading(uri: Uri) { runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
/** Which of the documents picked before may still be read. */
fun Context.stillReadable(): (Uri) -> Boolean { val held = contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet(); return { it in held } }

/** A model that outlives its screen, for as long as the app's window is there. */
@Composable inline fun <reified T : androidx.lifecycle.ViewModel> lasting(crossinline make: (Application) -> T): T {
    val app = LocalContext.current.applicationContext as Application
    return androidx.lifecycle.viewmodel.compose.viewModel { make(app) }
}
