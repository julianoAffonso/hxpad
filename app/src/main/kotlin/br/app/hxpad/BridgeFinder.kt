package br.app.hxpad

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import br.app.hxpad.core.BridgeWire
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The bridges, and the computers and phones with HXpad's remote control on, announced on this network (DNS-SD, "_hxpad._tcp"). Anybody can announce one: only the pairing code tells whose it is. */
class BridgeFinder(context: Context) {
    data class Found(val name: String, val host: String, val port: Int, val id: String) {
        val address get() = if (port == BridgeWire.PORT) host else "$host:$port"
    }

    private val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    val found = MutableStateFlow<List<Found>>(emptyList())
    /** the pairing id of this very device's remote control, which is not a place to go to */
    var own: () -> String = { "" }
    private var listener: NsdManager.DiscoveryListener? = null
    // Android resolves one service at a time
    private val waiting = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    fun start() {
        val nsd = nsd ?: return
        if (listener != null) return
        found.value = emptyList()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { if (listener === this) listener = null }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { synchronized(waiting) { waiting += info }; next() }
            override fun onServiceLost(info: NsdServiceInfo) = found.update { all -> all.filter { it.name != info.serviceName } }
        }
        listener = l
        runCatching { nsd.discoverServices(BridgeWire.SERVICE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
    }

    fun stop() {
        listener?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
        listener = null
        synchronized(waiting) { waiting.clear() }
    }

    private fun next() {
        val info = synchronized(waiting) { if (resolving) null else waiting.removeFirstOrNull()?.also { resolving = true } } ?: return
        fun done() { synchronized(waiting) { resolving = false }; next() }
        val resolved = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) = done()
            override fun onServiceResolved(info: NsdServiceInfo) {
                // the bridge listens on IPv4 and says where in its announcement; the resolved host may be its IPv6 one
                val host = info.attributes["a"]?.let { String(it, Charsets.UTF_8) }?.takeIf { Bridges.address(it) != null } ?: @Suppress("DEPRECATION") info.host?.hostAddress
                val id = info.attributes["id"]?.let { String(it, Charsets.UTF_8) }.orEmpty()
                if (host != null && info.port in 1..65535 && (id.isEmpty() || id != own())) found.update { all -> all.filter { it.name != info.serviceName } + Found(info.serviceName, host, info.port, id) }
                done()
            }
        }
        @Suppress("DEPRECATION")
        runCatching { nsd?.resolveService(info, resolved) }.onFailure { done() }
    }
}
