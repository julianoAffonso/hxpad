package br.app.hxpad

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.core.content.edit
import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.PairingCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * The bridges this device was paired with (core's Bridge.kt): where each one is and its pairing code, kept in the app's own
 * storage, which Android gives to no other app and this app keeps out of cloud backups. Forgetting one throws its code away.
 */
class Bridges(private val context: Context) {
    data class Bridge(val name: String, val host: String, val port: Int, val code: String) {
        val address get() = if (port == BridgeWire.PORT) host else "$host:$port"
        /** what the bridge announces of its code: tells a paired bridge from a new one, and gives nothing of the code away */
        val id get() = PairingCode.parse(code)?.id.orEmpty()
    }

    private val prefs = context.getSharedPreferences("bridges", Context.MODE_PRIVATE)
    private val _saved = MutableStateFlow(load())
    val saved: StateFlow<List<Bridge>> = _saved

    private fun load(): List<Bridge> = runCatching {
        val list = JSONArray(prefs.getString("list", "[]"))
        List(list.length()) { i -> list.getJSONObject(i).let { Bridge(it.optString("name"), it.getString("host"), it.getInt("port"), it.getString("code")) } }
    }.getOrDefault(emptyList())

    private fun store(list: List<Bridge>) {
        _saved.value = list
        prefs.edit { putString("list", JSONArray(list.map { JSONObject().put("name", it.name).put("host", it.host).put("port", it.port).put("code", it.code) }).toString()) }
    }

    /** The last one used comes first; a bridge that changed address, or an address that changed bridge, is one entry. */
    fun remember(b: Bridge) = store(listOf(b) + _saved.value.filter { it.id != b.id && it.address != b.address })

    fun forget(b: Bridge) = store(_saved.value.filter { it != b })

    /**
     * The link through a bridge. It is remembered once the bridge took its code: when the link opens, and also when the bridge
     * is busy or has no unit, which it only tells a device that proved the code.
     */
    fun open(b: Bridge, device: String): NetLink {
        val code = PairingCode.parse(b.code) ?: throw BridgeException(BridgeException.Reason.CODE, context.getString(R.string.net_err_code))
        try {
            return NetLink(b.host, b.port, code, device).also { remember(b) }
        } catch (e: BridgeException) {
            if (e.reason == BridgeException.Reason.BUSY || e.reason == BridgeException.Reason.NO_UNIT) remember(b)
            throw e
        }
    }

    /** Why a link through a bridge ended, in the app's language; null for an error that is not a bridge's. */
    fun said(e: Exception, b: Bridge?): String? = if (e !is BridgeException) null else when (e.reason) {
        BridgeException.Reason.UNREACHABLE -> context.getString(R.string.net_err_unreachable, b?.address.orEmpty())
        BridgeException.Reason.NOT_A_BRIDGE -> context.getString(R.string.net_err_not_bridge, b?.address.orEmpty())
        BridgeException.Reason.BRIDGE_OLD -> context.getString(R.string.net_err_bridge_old)
        BridgeException.Reason.APP_OLD -> context.getString(R.string.net_err_app_old)
        BridgeException.Reason.NO_UPDATE -> context.getString(R.string.bridge_update_failed)
        BridgeException.Reason.CODE -> context.getString(R.string.net_err_code)
        BridgeException.Reason.BUSY -> context.getString(R.string.net_err_busy)
        BridgeException.Reason.NO_INSTALL -> context.getString(R.string.install_bridge_old)
        BridgeException.Reason.NO_UNIT -> context.getString(R.string.net_err_no_unit, e.message.orEmpty())
        BridgeException.Reason.UNIT_GONE -> context.getString(R.string.net_err_unit_gone)
        BridgeException.Reason.LOST -> context.getString(R.string.net_err_lost)
    }

    /** True when a session ended as a pulled cable ends one: the unit left the bridge, or the bridge left the network. */
    fun gone(e: Exception) = e is BridgeException && (e.reason == BridgeException.Reason.UNIT_GONE || e.reason == BridgeException.Reason.LOST)

    companion object {
        /** Android 17's permission to reach the local network (Manifest.permission.ACCESS_LOCAL_NETWORK, there from API 37) */
        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

        /** "host" or "host:port" as typed; null when it is neither. */
        fun address(text: String): Pair<String, Int>? {
            val t = text.trim().removePrefix("hxpad://").trimEnd('/')
            val host = t.substringBeforeLast(':', t)
            val port = if (':' in t) t.substringAfterLast(':').toIntOrNull() ?: return null else BridgeWire.PORT
            return if (host.isNotEmpty() && host.all { it.isLetterOrDigit() || it == '.' || it == '-' } && port in 1..65535) host to port else null
        }

        /** The bridge of a link the bridge shows as a QR code: hxpad://bridge?a=host:port&c=code. */
        fun fromLink(uri: Uri): Bridge? {
            if (uri.scheme != "hxpad" || uri.host != "bridge") return null
            val (host, port) = address(uri.getQueryParameter("a").orEmpty()) ?: return null
            val code = PairingCode.parse(uri.getQueryParameter("c").orEmpty()) ?: return null
            return Bridge(host, host, port, code.text)
        }
    }
}

/** The bridges announced on this network (DNS-SD, "_hxpad._tcp"). Anybody can announce one: only the pairing code tells whose it is. */
class BridgeFinder(context: Context) {
    data class Found(val name: String, val host: String, val port: Int, val id: String) {
        val address get() = if (port == BridgeWire.PORT) host else "$host:$port"
    }

    private val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    val found = MutableStateFlow<List<Found>>(emptyList())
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
                if (host != null && info.port in 1..65535) found.update { all -> all.filter { it.name != info.serviceName } + Found(info.serviceName, host, info.port, id) }
                done()
            }
        }
        @Suppress("DEPRECATION")
        runCatching { nsd?.resolveService(info, resolved) }.onFailure { done() }
    }
}
