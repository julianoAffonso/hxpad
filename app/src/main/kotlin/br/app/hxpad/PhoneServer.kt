package br.app.hxpad

import android.content.Context
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import br.app.hxpad.bridge.BridgeListener
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Config
import br.app.hxpad.bridge.Running
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.Starter
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import br.app.hxpad.core.BridgeServer
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.Link
import br.app.hxpad.core.PairingCode
import java.io.PrintStream
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** The unit the remote control serves: the one on this device's USB, or a test's. */
internal interface ServedUnit {
    /** on this device's own USB; null when the system does not tell */
    fun present(): Boolean?
    /** Opens it; throws [UsbFailure] with what is in the way. */
    fun open(): Link
}

/** Puts the remote control where the other devices find it by name; null when it cannot, and the address is typed. */
internal fun interface Announcer { fun announce(title: String, port: Int, words: Map<String, String>): AutoCloseable? }

/** The unit through Android's USB host, with the user's leave, which Android gives one connection of the cable at a time. */
internal class UsbUnit(app: Context, /** Android's own window */ private val ask: () -> Unit = { AndroidCable(app).find()?.ask() }) : ServedUnit {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private var askedAt = 0L

    override fun present(): Boolean? = runCatching { AndroidLink.find(usb) != null }.getOrNull()

    @Synchronized override fun open(): Link {
        val device = AndroidLink.find(usb) ?: throw UsbFailure(UnitProblem.ABSENT, "no HX Stomp on USB")
        if (usb.hasPermission(device)) return AndroidLink(usb, device)
        // a device that tries again by itself does not put one window over another
        val now = System.nanoTime() / 1_000_000
        if (askedAt == 0L || now - askedAt > ASK_AGAIN_MS) { askedAt = now; runCatching(ask).onFailure { Log.w("hxpad", "the unit's USB could not be asked for", it) } }
        throw UsbFailure(UnitProblem.ACCESS, "Android is asking for the USB access on that device: unlock it, allow it and connect again")
    }

    private companion object { const val ASK_AGAIN_MS = 30_000L }
}

/** The addresses other devices on the user's own networks reach this one at. */
internal object PhoneNetwork {
    class Port(val name: String, val up: Boolean, val oneToOne: Boolean, val addresses: List<InetAddress>)

    /** what the mobile network and a VPN call theirs: a carrier hands out addresses that look like a home's (10.x) */
    private val NOT_HOME = Regex("(rmnet|ccmni|pdp|ppp|tun|tap|wwan|ipsec|v4-|clat).*|r_rmnet.*")

    /** Private IPv4 addresses alone, the Wi-Fi's before a hotspot's; [away] are the interfaces the system says are the mobile network's or a VPN's. */
    fun pick(ports: List<Port>, away: Set<String> = emptySet(), first: Set<String> = emptySet()): List<InetAddress> =
        ports.filter { it.up && !it.oneToOne && it.name !in away && !NOT_HOME.matches(it.name) }.sortedBy { if (it.name in first) 0 else 1 }
            .flatMap { p -> p.addresses.filter { it is Inet4Address && it.isSiteLocalAddress } }.distinct()

    /** Throws where the system does not tell its interfaces: that is no word of a network gone. */
    fun addresses(app: Context): List<InetAddress> {
        val away = HashSet<String>(); val first = HashSet<String>()
        val networks = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        @Suppress("DEPRECATION")        // each network as it is now, asked every few seconds: a callback would only keep the same list
        networks?.allNetworks.orEmpty().forEach { n ->
            val kind = networks?.getNetworkCapabilities(n); val name = networks?.getLinkProperties(n)?.interfaceName
            if (kind == null || name == null) return@forEach
            if (kind.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || kind.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) away += name else first += name
        }
        return pick(NetworkInterface.getNetworkInterfaces().asSequence().toList().map { i ->
            Port(i.name, runCatching { i.isUp && !i.isLoopback }.getOrDefault(false), runCatching { i.isPointToPoint }.getOrDefault(true), i.inetAddresses.toList())
        }, away, first)
    }
}

/** Android's own announcement (DNS-SD), the kind [BridgeFinder] looks for. */
internal class NsdAnnouncer(context: Context) : Announcer {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    override fun announce(title: String, port: Int, words: Map<String, String>): AutoCloseable? {
        val nsd = nsd ?: return null
        val info = NsdServiceInfo().apply { serviceName = title; serviceType = BridgeWire.SERVICE; setPort(port); words.forEach { (k, v) -> setAttribute(k, v) } }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) { Log.w("hxpad", "the remote control is not announced: $code") }
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        return runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.fold(
            // one that was never taken is not there to be ended: Android throws, and there is nothing to do about it
            { AutoCloseable { runCatching { nsd.unregisterService(listener) } } },
            { Log.w("hxpad", "the remote control is not announced", it); null })
    }
}

/**
 * How Android starts what a computer starts with BridgeCommand: the unit on this device's USB, served to one device at a time, on its
 * private addresses alone. No firmware is installed through it: Android asks on this screen for each of the USB devices the unit
 * becomes on the way (UnitUsb.kt), and nobody may be looking at it.
 */
internal class PhoneServer(
    private val unit: ServedUnit,
    private val addresses: () -> List<InetAddress>,
    private val name: String,
    private val announcer: Announcer,
    /** lets this app's own session go, or throws why it does not */
    private val lend: () -> Unit,
) : Starter {
    override fun start(options: BridgeOptions, out: PrintStream, listener: BridgeListener): Running? {
        val at = if (options.bind != null) listOf(InetAddress.getByName(options.bind)) else addresses()
        if (at.isEmpty()) { listener.failed(StartProblem.NoNetwork); return null }
        val file = Config.codeFile(options.config)
        val code = Config.read(file) ?: PairingCode.random().also { Config.save(file, it) }
        val server = BridgeServer(code, open = { lend(); unit.open() }, log = { Log.i("hxpad", "remote control: $it") }, listener = listener, version = options.says)
        val port = try { server.listen(at, options.port) } catch (e: java.io.IOException) {
            server.close()
            listener.failed(if (e is BindException) StartProblem.PortBusy(options.port) else StartProblem.Other(e.message ?: "$e"))
            return null
        }
        // the address goes along, as a computer's does: it listens on IPv4, and a name may be found by its IPv6 one
        val announced = if (!options.announce) null else announcer.announce("${options.title} ($name)", port,
            mapOf("v" to "${BridgeWire.VERSION}", "id" to code.id, "a" to at.first().hostAddress.orEmpty()))
        val watcher = Thread({
            var last: UnitPresence? = null
            try {
                while (true) {
                    val now = when (unit.present()) { true -> UnitPresence.PRESENT; false -> UnitPresence.ABSENT; null -> UnitPresence.UNKNOWN }
                    if (now != last) { last = now; listener.presence(now) }
                    Thread.sleep(WATCH_MS)
                }
            } catch (e: InterruptedException) {
                // stopped
            }
        }, "hx-remote-unit").apply { isDaemon = true; start() }
        return Running(server, port, code, announced, watcher, at)
    }

    private companion object { const val WATCH_MS = 2000L }
}
