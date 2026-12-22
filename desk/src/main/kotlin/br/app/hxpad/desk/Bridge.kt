package br.app.hxpad.desk

import br.app.hxpad.core.BridgeServer
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.ProtocolException
import java.io.File
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch

/**
 * `bridge`: the unit on this computer's USB, served to the app over the local network (core's Bridge.kt). It listens only on
 * this computer's private address, lets in only an app that proves the pairing code, one at a time, and opens the unit when
 * that app connects.
 */
object Bridge {
    private const val USAGE = "usage: bridge [--port N] [--bind ADDRESS] [--name NAME] [--new-code] [--no-announce]"

    fun run(args: List<String>) {
        var port = BridgeWire.PORT
        var bind: String? = null
        var name = runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrDefault("").ifEmpty { "bridge" }
        var newCode = false
        var announce = true
        val rest = args.iterator()
        fun value() = if (rest.hasNext()) rest.next() else null
        while (rest.hasNext()) when (val a = rest.next()) {
            "--port" -> port = value()?.toIntOrNull()?.takeIf { it in 0..65535 } ?: return println(USAGE)
            "--bind" -> bind = value() ?: return println(USAGE)
            "--name" -> name = value() ?: return println(USAGE)
            "--new-code" -> newCode = true
            "--no-announce" -> announce = false
            else -> return println(if (a == "--help" || a == "-h") USAGE else "bridge: what is \"$a\"?\n$USAGE")
        }

        val addresses = if (bind != null) listOf(InetAddress.getByName(bind)) else lan()
        if (addresses.isEmpty()) return println("This computer has no address on a private network (10.x, 172.16-31.x, 192.168.x), and the bridge does not listen " +
            "anywhere else by itself. Join the Wi-Fi or plug the network in, or name the address: bridge --bind ADDRESS")
        for (a in addresses) if (!a.isSiteLocalAddress && !a.isLoopbackAddress && !a.isLinkLocalAddress)
            println("WARNING: ${a.hostAddress} is not a private network's address. Whoever reaches it can try the bridge; only the pairing code keeps them out.")

        val file = codeFile()
        val code = (if (newCode) null else runCatching { PairingCode.parse(file.readText()) }.getOrNull()) ?: PairingCode.random().also { save(file, it) }
        val stamp = DateTimeFormatter.ofPattern("HH:mm:ss")
        val server = BridgeServer(code, open = {
            try { UsbLink() } catch (e: LinkageError) { throw ProtocolException("the bridge's computer has no libusb (macOS: brew install libusb; Linux: apt install libusb-1.0-0)") }
        }, log = { println(LocalTime.now().format(stamp) + "  " + it) })
        val listening = try { server.listen(addresses, port) } catch (e: java.io.IOException) {
            return println("The bridge could not listen on ${addresses.joinToString { it.hostAddress }} port $port: ${e.message}. Is another bridge running? Try --port N.")
        }
        val where = addresses.first().hostAddress + (if (listening == BridgeWire.PORT) "" else ":$listening")
        val link = "hxpad://bridge?a=${addresses.first().hostAddress}:$listening&c=${code.text}"

        println("HXpad bridge \"$name\"")
        println()
        println("  Address       " + addresses.joinToString("  or  ") { it.hostAddress + (if (listening == BridgeWire.PORT) "" else ":$listening") })
        println("  Pairing code  ${code.text}")
        println()
        println("In the app, with nothing on the tablet's USB: Connect over the network, then pick this bridge (or type $where) and")
        println("type the code. Or point the tablet's camera at this, on the same Wi-Fi:")
        println()
        Qr.encode(link)?.let { Qr.terminal(it).forEach { line -> println("  $line") } }
        println()
        println("Whoever has the code can change everything on the unit: keep it to yourself. `bridge --new-code` makes another and")
        println("turns away every device that had this one. The unit is opened when the app connects: quit HX Edit first. Ctrl-C stops.")
        println()

        val announced = if (announce) announce(name, addresses.first().hostAddress, listening, code.id) else null
        if (announce && announced == null) println("(Not announced on the network: no dns-sd or avahi-publish-service here. The app needs the address typed.)")

        val stopped = CountDownLatch(1)
        val done = CountDownLatch(1)
        Runtime.getRuntime().addShutdownHook(Thread {
            announced?.destroy()
            server.close()              // sends the app away and closes the unit
            stopped.countDown()
            done.await(1, java.util.concurrent.TimeUnit.SECONDS)
        })
        stopped.await()
        println(LocalTime.now().format(stamp) + "  stopped")
        done.countDown()
    }

    /**
     * The address this computer has on its private network. The one it reaches the rest of the world from, when that is a
     * private one (the usual home network); otherwise every private IPv4 address of an interface that is up. Never a public
     * address, a VPN's or the loopback.
     */
    fun lan(): List<InetAddress> {
        val main = runCatching {
            // no packet is sent: connecting a datagram socket only asks the system which address it would use (192.0.2.1 is
            // an address reserved for documentation)
            DatagramSocket().use { it.connect(InetAddress.getByName("192.0.2.1"), 9); it.localAddress }
        }.getOrNull()
        if (main is Inet4Address && main.isSiteLocalAddress) return listOf(main)
        return NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.isVirtual }.getOrDefault(false) }
            .flatMap { it.inetAddresses.asSequence() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .toList()
    }

    private fun codeFile(): File {
        val base = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotEmpty() } ?: (System.getProperty("user.home") + "/.config")
        return File(base, "hxpad/bridge-code")
    }

    /** The code is kept so the app's pairing outlives a restart: in a file only this user reads. */
    private fun save(file: File, code: PairingCode) {
        file.parentFile.mkdirs()
        runCatching { Files.deleteIfExists(file.toPath()); Files.createFile(file.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) }
        file.writeText(code.text + "\n")
    }

    /** Announces the bridge with the system's own DNS-SD tool, which runs for as long as the announcement lasts. */
    private fun announce(name: String, address: String, port: Int, id: String): Process? {
        val title = "HXpad bridge ($name)"
        // the address goes along: the bridge listens on IPv4, and a name may resolve to the computer's IPv6 address
        val txt = listOf("v=${BridgeWire.VERSION}", "id=$id", "a=$address")
        for (command in listOf(listOf("dns-sd", "-R", title, BridgeWire.SERVICE, "local", port.toString()) + txt,            // macOS
            listOf("avahi-publish-service", title, BridgeWire.SERVICE, port.toString()) + txt)) {                             // Linux (avahi-utils)
            val p = runCatching { ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull() ?: continue
            Thread.sleep(300)
            if (p.isAlive) return p
        }
        return null
    }
}
