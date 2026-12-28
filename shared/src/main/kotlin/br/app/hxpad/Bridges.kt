package br.app.hxpad

import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.NoUnit
import br.app.hxpad.core.PairingCode
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.kept
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    private val prefs = context.kept("bridges")
    private val _saved = MutableStateFlow(load())
    val saved: StateFlow<List<Bridge>> = _saved

    private fun load(): List<Bridge> = runCatching {
        val list = JSONArray(prefs.getString("list", "[]"))
        List(list.length()) { i -> list.getJSONObject(i).let { Bridge(it.optString("name"), it.getString("host"), it.getInt("port"), it.getString("code")) } }
    }.getOrDefault(emptyList())

    private fun store(list: List<Bridge>) {
        _saved.value = list
        prefs.edit().putString("list", JSONArray(list.map { JSONObject().put("name", it.name).put("host", it.host).put("port", it.port).put("code", it.code) }).toString()).apply()
    }

    /** The last one used comes first; a bridge that changed address, or an address that changed bridge, is one entry. */
    fun remember(b: Bridge) = store(listOf(b) + _saved.value.filter { it.id != b.id && it.address != b.address })

    fun forget(b: Bridge) = store(_saved.value.filter { it != b })

    /**
     * The link through a bridge. It is remembered once the bridge took its code: when the link opens, and also when the bridge
     * is busy or has no unit, which it only tells a device that proved the code.
     */
    fun open(b: Bridge, device: String, /** false once nobody waits for it any more */ wanted: () -> Boolean = { true }): NetLink {
        val code = PairingCode.parse(b.code) ?: throw BridgeException(BridgeException.Reason.CODE, context.getString(R.string.net_err_code))
        try {
            return reached(wanted) { link(b.host, b.port, code, device) }.also { remember(b) }
        } catch (e: BridgeException) {
            if (e.reason == BridgeException.Reason.BUSY || e.reason == BridgeException.Reason.NO_UNIT) remember(b)
            throw e
        }
    }

    /** a Mac, where the person allows a program on the local network; a test says otherwise */
    internal var mac = "mac" in System.getProperty("os.name").orEmpty().lowercase()
    internal var link: (String, Int, PairingCode, String) -> NetLink = { host, port, code, device -> NetLink(host, port, code, device) }
    /** how long the Mac's question is waited for */
    internal var askedMs = 30_000L

    private fun barred(e: BridgeException) = mac && e.reason == BridgeException.Reason.UNREACHABLE && "no route to host" in e.message.orEmpty().lowercase()

    /**
     * The first connection to the local network is what makes a Mac ask the person, and it is refused at once, with the question
     * still on the screen: it is tried again until they allow it. An address where nobody is takes longer to fail, and is told.
     */
    private fun reached(wanted: () -> Boolean, open: () -> NetLink): NetLink {
        val end = System.nanoTime() + askedMs * 1_000_000
        while (true) {
            val began = System.nanoTime()
            try { return open() } catch (e: BridgeException) {
                val now = System.nanoTime()
                if (!barred(e) || now - began > 200_000_000 || now > end || !wanted()) throw e
            }
            Thread.sleep(500)
        }
    }

    /** Why a link through a bridge ended, in the app's language; null for an error that is not a bridge's. */
    fun said(e: Exception, b: Bridge?): String? = if (e !is BridgeException) null else when (e.reason) {
        BridgeException.Reason.UNREACHABLE -> context.getString(R.string.net_err_unreachable, b?.address.orEmpty()) +
            // what a Mac says of an address on its own network that it does not let this program reach
            if (barred(e)) " " + context.getString(R.string.net_err_mac) else ""
        BridgeException.Reason.NOT_A_BRIDGE -> context.getString(R.string.net_err_not_bridge, b?.address.orEmpty())
        BridgeException.Reason.BRIDGE_OLD -> context.getString(R.string.net_err_bridge_old)
        BridgeException.Reason.APP_OLD -> context.getString(R.string.net_err_app_old)
        BridgeException.Reason.NO_UPDATE -> context.getString(R.string.bridge_update_failed)
        BridgeException.Reason.CODE -> context.getString(R.string.net_err_code)
        BridgeException.Reason.BUSY -> context.getString(R.string.net_err_busy)
        BridgeException.Reason.NO_INSTALL -> context.getString(R.string.install_bridge_old)
        BridgeException.Reason.NO_UNIT -> when (NoUnit.of(e.message.orEmpty())) {
            NoUnit.ABSENT -> context.getString(R.string.net_err_no_unit)
            NoUnit.AT_WORK -> context.getString(R.string.net_err_unit_work)
            NoUnit.DRIVER -> context.getString(R.string.net_err_unit_driver)
            NoUnit.ACCESS -> context.getString(R.string.net_err_unit_access)
            NoUnit.ALLOW -> context.getString(R.string.net_err_unit_allow)
            NoUnit.TAKEN -> context.getString(R.string.net_err_unit_taken)
            NoUnit.OTHER -> context.getString(R.string.net_err_unit_other)
        }
        BridgeException.Reason.UNIT_GONE -> context.getString(R.string.net_err_unit_gone)
        BridgeException.Reason.LOST -> context.getString(R.string.net_err_lost)
    }

    /** True when a session ended as a pulled cable ends one: the unit left the bridge, or the bridge left the network. */
    fun gone(e: Exception) = e is BridgeException && (e.reason == BridgeException.Reason.UNIT_GONE || e.reason == BridgeException.Reason.LOST)

    companion object {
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
