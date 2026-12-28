package br.app.hxpad.bridge

import br.app.hxpad.core.BridgeServer
import br.app.hxpad.core.PairingCode
import java.io.PrintStream
import java.net.InetAddress

// What serving the unit is made of that no system is asked for: it, and gui/BridgeKeeper.kt over it, are for every program that
// has a remote control (SharedPartTest: no screen, no libusb, no command of the system).

/** A bridge that is running. */
class Running(
    private val server: BridgeServer, val port: Int, val code: PairingCode, private val announced: AutoCloseable?, private val watcher: Thread?,
    val addresses: List<InetAddress>,
) : AutoCloseable {
    /** the first address, the one in [link] */
    val address: String get() = addresses.first().hostAddress
    /** what the QR code holds */
    val link: String get() = pairingLink(address, port, code)
    /** sends the connected app away; false when there is none or a firmware is being installed */
    fun disconnect(): Boolean = server.disconnect()
    val installing: Boolean get() = server.installing
    /** asked before closing by hand: from here on no install begins; false, and nothing changes, while one is running */
    fun holdInstalls(): Boolean = server.holdInstalls()
    /** after [holdInstalls], when it is not closed after all */
    fun allowInstalls() = server.allowInstalls()
    /** who is connected (the device's name and address), or null */
    val connected: String? get() = server.connected
    override fun close() {
        // waited for: what it was about to say is said before whoever closes says it stopped
        watcher?.let { it.interrupt(); if (it !== Thread.currentThread()) it.join(1000) }
        announced?.close()
        server.close()
    }
}

/** How a system starts one: null when it cannot, with the reason already told to the listener. On a computer, [BridgeCommand.start]. */
fun interface Starter { fun start(options: BridgeOptions, out: PrintStream, listener: BridgeListener): Running? }

fun pairingLink(address: String, port: Int, code: PairingCode) = "hxpad://bridge?a=$address:$port&c=${code.text}"

/** this program's version, by its package; one made from a checkout has none */
internal fun ownVersion(): String = BridgeOptions::class.java.`package`?.implementationVersion ?: "development"
