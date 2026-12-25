package br.app.hxpad

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** Whether these say Android reached the internet through the network; a bridge's Wi-Fi alone, with no way out, does not. */
internal fun reachesInternet(c: NetworkCapabilities?) =
    c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

/** Whether this device has the internet now, kept up to date while it is on the screen. */
@Composable
internal fun rememberOnline(): State<Boolean> {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }
    val online = remember { mutableStateOf(manager == null || reachesInternet(manager.getNetworkCapabilities(manager.activeNetwork))) }
    DisposableEffect(manager) {
        val heard = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { online.value = reachesInternet(capabilities) }
            override fun onLost(network: Network) { online.value = false }
        }
        val on = runCatching { manager?.registerDefaultNetworkCallback(heard) }.isSuccess
        onDispose { if (on) runCatching { manager?.unregisterNetworkCallback(heard) } }
    }
    return online
}
