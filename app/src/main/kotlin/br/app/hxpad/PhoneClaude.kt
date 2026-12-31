package br.app.hxpad

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.core.content.ContextCompat
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.kept
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

/**
 * Claude on a phone or tablet: the [Relay] and what answers it, on the screen's model. It belongs to the app, for [ClaudeService]
 * keeps it while the screen is off, and ends with the screen's model: an HXpad that was closed answers nobody, and the relay
 * tells Claude so. There is none until the user opens its window, or left it on ([wanted]).
 */
internal class PhoneClaude(
    val app: Application,
    val model: HxViewModel,
    url: String = Relay.ADDRESS,
    client: OkHttpClient = OkHttpClient(),
    vault: Vault = KeystoreVault,
    retryMs: Long = 1000,
    now: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val kept = app.kept(KEPT)
    val assistant: Assistant = Assistant(app.kept("relay-assistant"), { by, id -> tools(by, id) }, listens = false)
    val relay: Relay = Relay(kept, assistant, ::tools, url, client, retryMs, vault, now)
    private fun tools(by: String, id: String) = AssistantTools(model, { assistant }, by, who = id, elsewhere = { UnitWork.away.value || model.givenAway })

    private val _refused = MutableStateFlow(false)
    /** Android did not let the service stay, and Claude was turned off: said in its window until it is turned on again */
    val refused = _refused.asStateFlow()

    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val network = object : ConnectivityManager.NetworkCallback() {
        private var last: Network? = null
        private var had = connectivity?.activeNetwork != null

        // the first one told, when there was one already, is the one the connection is on
        override fun onAvailable(network: Network) {
            if (!had || (last != null && last != network)) relay.network(true)
            had = true; last = network
        }
        override fun onLost(network: Network) { had = false; last = null; relay.network(false) }
    }

    init {
        if (connectivity?.activeNetwork == null) relay.network(false)
        runCatching { connectivity?.registerDefaultNetworkCallback(network) }.onFailure { Log.w("hxpad", "changes of network are not followed", it) }
    }

    /** The "Claude" switch. */
    fun turn(on: Boolean) {
        if (on) _refused.value = false
        relay.set(on)
        keepUp()
    }

    /** The service, asked for while the app is seen: Android starts none for an app that is not. And the relay, when its quota renewed meanwhile. */
    fun keepUp() {
        if (!relay.state.value.on) return
        relay.keepUp()
        runCatching { ContextCompat.startForegroundService(app, Intent(app, ClaudeService::class.java)) }
            .onFailure { Log.w("hxpad", "Claude's service did not start", it); if (!ClaudeService.runs) refuse() }
    }

    fun refuse() { _refused.value = true; relay.set(false) }

    /** Closed, not turned off: the switch is found as it was left. */
    override fun close() {
        runCatching { connectivity?.unregisterNetworkCallback(network) }
        relay.close()
        assistant.close()
        runCatching { app.stopService(Intent(app, ClaudeService::class.java)) }
    }

    companion object {
        private const val KEPT = "relay"
        @Volatile var current: PhoneClaude? = null
            private set

        /** Whether the user left it on. */
        fun wanted(app: Context) = app.kept(KEPT).getBoolean(Relay.ON, false)

        @Synchronized fun of(app: Application, model: HxViewModel): PhoneClaude = current?.takeIf { it.model === model } ?: put(PhoneClaude(app, model))
        /** This one from now on, in the last one's place. */
        @Synchronized internal fun put(claude: PhoneClaude): PhoneClaude { current?.takeIf { it !== claude }?.close(); current = claude; return claude }
        /** The screen of [model] is gone for good (null: whichever). */
        @Synchronized fun forget(model: HxViewModel? = null) { current?.takeIf { model == null || it.model === model }?.let { it.close(); current = null } }
    }
}
