package br.app.hxpad.bridge

import br.app.hxpad.bridge.windows.Prepare
import br.app.hxpad.bridge.windows.Windows
import br.app.hxpad.bridge.windows.WindowsCheck
import br.app.hxpad.core.BridgeServer
import br.app.hxpad.core.BridgeServerListener
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.InstallJobs
import br.app.hxpad.core.Installer
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.ProtocolException
import java.io.File
import java.io.PrintStream
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Where the unit comes from. [REAL] is the only one that opens USB. */
enum class UnitSource {
    /** the HX Stomp on this computer's USB, opened when the app connects */
    REAL,
    /** a simulated unit (core's FakeUnit): to see the pairing and the app work with no unit; USB is never touched */
    FAKE,
    /** no unit: every connection is told so; USB is never touched */
    NONE,
}

data class BridgeOptions(
    val port: Int = BridgeWire.PORT,
    val bind: String? = null,
    val name: String? = null,
    val newCode: Boolean = false,
    val announce: Boolean = true,
    val hideCode: Boolean = false,
    val config: File? = null,
    val source: UnitSource = UnitSource.REAL,
    /** whether an app may have a firmware installed in the unit */
    val install: Boolean = true,
    /** started at login: the graphical program shows only its icon */
    val inBar: Boolean = false,
    /** whether it looks for a newer version, once a day (Updates.kt) */
    val updates: Boolean = true,
    /** the process of the copy this one takes the place of, which is ending */
    val after: Long? = null,
    /** what a device on the network sees it named, with this computer's name */
    val title: String = "HXpad bridge",
    /** the version a device is told; the app offers the Bridge's update only over a plain number (core's BridgeVersion) */
    val says: String = BridgeCommand.version(),
)

/** What the unit on USB is, as far as a look at the USB list tells. */
enum class UnitPresence {
    PRESENT,
    ABSENT,
    /** `--fake` */
    SIMULATED,
    /** `--no-usb` */
    NONE,
    NO_LIBUSB,
    /** the USB list could not be read */
    UNKNOWN,
}

/** Why a bridge did not start. */
sealed class StartProblem {
    object NoNetwork : StartProblem()
    data class PortBusy(val port: Int) : StartProblem()
    /** `--bind` names an address this computer does not have */
    data class NoAddress(val address: String) : StartProblem()
    data class Other(val message: String) : StartProblem()
}

/** What [BridgeCommand.start] tells besides what it prints. Called from the bridge's threads: hand the news on and return. */
interface BridgeListener : BridgeServerListener {
    fun presence(unit: UnitPresence) {}
    fun installing(on: Boolean) {}
    fun failed(problem: StartProblem) {}
}

/**
 * The Bridge as a program: the unit on this computer's USB, served to the app over the local network (core's Bridge.kt).
 * It listens only on this computer's private address, lets in only an app that proves the pairing code, one at a time, and
 * opens the unit when that app connects, so HX Edit can have it in between.
 *
 * Both `hxpad-bridge` (this module's main) and the developer tool's `desk bridge` run this.
 */
object BridgeCommand {
    const val USAGE = "usage: bridge [--terminal | --in-bar] [--port N] [--bind ADDRESS] [--name NAME] [--new-code] [--no-announce] [--hide-code] [--no-install] [--no-update-check] [--config DIR] [--fake | --no-usb]\n" +
        "       (with a screen it opens in the bar; --terminal keeps it in the terminal, as it is with no screen; --in-bar opens no window)\n" +
        "       bridge code [--config DIR]       shows the pairing code kept by an earlier start\n" +
        "       bridge --check-libusb            whether libusb is found, and where (touches no USB device)\n" +
        "       bridge --windows-check           Windows: what the system has for the unit, to paste in a report (only reads)\n" +
        "       bridge --prepare-windows | --undo-windows   Windows: Microsoft's WinUSB for the unit's interface 0, when it has no driver\n" +
        "       bridge --version"

    /** What [parse] makes of the arguments: the options, or the sentence to show instead. */
    class Parsed(val options: BridgeOptions?, val show: String?, val exit: Int, val code: Boolean = false, val checkLibusb: Boolean = false, val terminal: Boolean = false,
        /** --windows-check, --prepare-windows or --undo-windows */
        val windows: String? = null)

    fun parse(args: List<String>): Parsed {
        var o = BridgeOptions()
        var code = false
        var check = false
        var terminal = false
        var windows: String? = null
        val rest = args.iterator()
        fun value() = if (rest.hasNext()) rest.next() else null
        fun bad(why: String? = null) = Parsed(null, (if (why != null) "bridge: $why\n" else "") + USAGE, 2)
        while (rest.hasNext()) {
            val a = rest.next()
            o = when (a) {
                "--port" -> o.copy(port = value()?.toIntOrNull()?.takeIf { it in 0..65535 } ?: return bad())
                "--bind" -> o.copy(bind = value() ?: return bad())
                "--name" -> o.copy(name = value() ?: return bad())
                "--new-code" -> o.copy(newCode = true)
                "--no-announce" -> o.copy(announce = false)
                "--no-install" -> o.copy(install = false)
                "--no-update-check" -> o.copy(updates = false)
                "--after" -> o.copy(after = value()?.toLongOrNull() ?: return bad())
                "--in-bar" -> o.copy(inBar = true)
                "--hide-code" -> o.copy(hideCode = true)
                "--config" -> o.copy(config = File(value() ?: return bad()))
                "--fake" -> o.copy(source = UnitSource.FAKE)
                "--no-usb" -> o.copy(source = UnitSource.NONE)
                "code" -> { code = true; o }
                "--check-libusb" -> { check = true; o }
                "--windows-check", Prepare.PREPARE, Prepare.UNDO -> { windows = a; o }
                "--terminal" -> { terminal = true; o }
                "--version" -> return Parsed(null, "HXpad Bridge ${version()}", 0)
                "--help", "-h" -> return Parsed(null, USAGE, 0)
                else -> return bad("what is \"$a\"?")
            }
        }
        return Parsed(o, null, 0, code, check, terminal, windows)
    }

    fun version(): String = BridgeCommand::class.java.`package`?.implementationVersion ?: "development"

    /** The program: returns the exit code once stopped (Ctrl-C or the service being stopped). */
    fun main(args: List<String>, out: PrintStream = System.out): Int {
        val p = parse(args)
        val o = p.options ?: return p.exit.also { out.println(p.show) }
        if (p.code) return showCode(o, out)
        if (p.checkLibusb) return LibUsbLocator.check(out)
        when (p.windows) {
            "--windows-check" -> return WindowsCheck.main(out)
            Prepare.PREPARE, Prepare.UNDO -> return Prepare.command(p.windows == Prepare.UNDO, Config.dir(o.config), out)
        }
        val running = start(o, out) ?: return 1
        if (o.updates) Updates().daily { v -> out.println(stamp() + "  " + Updates.told(v)) }
        val stopped = CountDownLatch(1)
        val done = CountDownLatch(1)
        Runtime.getRuntime().addShutdownHook(Thread {
            running.close()             // sends the app away and closes the unit
            stopped.countDown()
            done.await(1, TimeUnit.SECONDS)
        })
        stopped.await()
        out.println(stamp() + "  stopped")
        done.countDown()
        return 0
    }

    private val format = DateTimeFormatter.ofPattern("HH:mm:ss")
    private fun stamp() = LocalTime.now().format(format)

    /** `bridge code`: the code an earlier start kept, for a computer with no screen on the bridge. Never makes a new one. */
    fun showCode(o: BridgeOptions, out: PrintStream): Int {
        val file = Config.codeFile(o.config)
        val code = Config.read(file)
        if (code == null) {
            out.println("There is no pairing code yet: the bridge makes one when it starts for the first time (it keeps it in ${file.parent}).")
            return 1
        }
        out.println("Pairing code  ${code.text}")
        val address = (if (o.bind != null) listOf(InetAddress.getByName(o.bind)) else lan()).firstOrNull()
        if (address != null) {
            val link = pairingLink(address.hostAddress, o.port, code)
            out.println("Address       ${address.hostAddress}" + (if (o.port == BridgeWire.PORT) "" else ":${o.port}"))
            out.println()
            Qr.encode(link)?.let { Qr.terminal(it).forEach { line -> out.println("  $line") } }
        }
        out.println()
        out.println("Whoever has the code can change everything on the unit: keep it to yourself.")
        return 0
    }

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
            watcher?.interrupt()
            announced?.close()
            server.close()
        }
    }

    fun pairingLink(address: String, port: Int, code: PairingCode) = "hxpad://bridge?a=$address:$port&c=${code.text}"

    /**
     * Starts the bridge and says, on [out], how to reach it. Null when it cannot (nothing to listen on, the port taken): the
     * reason is already told. [presence] is the tests' way to say whether the unit is on USB. [lend] is called before the unit is
     * opened, for a program that has it too: it lets the unit go, or throws why it does not.
     */
    fun start(o: BridgeOptions, out: PrintStream, presence: (() -> Boolean?)? = null, listener: BridgeListener = object : BridgeListener {}, updater: br.app.hxpad.core.BridgeUpdater? = null, lend: () -> Unit = {}): Running? {
        val name = o.name ?: computerName()
        val addresses = if (o.bind != null) listOf(InetAddress.getByName(o.bind)) else lan()
        if (addresses.isEmpty()) {
            out.println("This computer has no address on a private network (10.x, 172.16-31.x, 192.168.x), and the bridge does not listen " +
                "anywhere else by itself. Join the Wi-Fi or plug the network in, or name the address: bridge --bind ADDRESS")
            listener.failed(StartProblem.NoNetwork)
            return null
        }
        for (a in addresses) if (!a.isSiteLocalAddress && !a.isLoopbackAddress && !a.isLinkLocalAddress)
            out.println("WARNING: ${a.hostAddress} is not a private network's address. Whoever reaches it can try the bridge; only the pairing code keeps them out.")

        val file = Config.codeFile(o.config)
        val code = (if (o.newCode) null else Config.read(file)) ?: PairingCode.random().also { Config.save(file, it) }

        // libusb is looked for when it is first needed; a computer without it says so at the first look, not at the first connection
        val os = Os.current()
        val usb: Lazy<LibUsb?> = lazy { try { LibUsbLocator.load(os) } catch (e: LinkageError) { null } }
        val fake = if (o.source == UnitSource.FAKE) FakeUnit().hxtra() else null
        val jobs = if (!o.install || o.source == UnitSource.NONE) null else InstallJobs(File(file.parentFile, "incoming")) { plan, options, stage, progress, log ->
            lend()
            if (o.source == UnitSource.FAKE) pretend(plan, options, stage, progress)
            else awake { Installer.install(UsbHost(), plan, options, stage, progress, log) }
        }
        val server = BridgeServer(code, installs = jobs, open = {
            lend()
            when (o.source) {
                UnitSource.FAKE -> fake!!.also { it.again() }
                UnitSource.NONE -> throw ProtocolException("this bridge was started with --no-usb: it has no unit")
                UnitSource.REAL -> UsbLink(usb = usb.value ?: throw UsbFailure(UnitProblem.NO_LIBUSB, LibUsbLocator.hint(os)), os = os)
            }
        }, log = { out.println(stamp() + "  " + it) }, listener = listener, version = o.says, updater = updater)
        val listening = try { server.listen(addresses, o.port) } catch (e: java.io.IOException) {
            out.println("The bridge could not listen on ${addresses.joinToString { it.hostAddress }} port ${o.port}: ${e.message}. Is another bridge running? Try --port N.")
            server.close()
            val elsewhere = addresses.firstOrNull { !it.isLoopbackAddress && !it.isAnyLocalAddress && NetworkInterface.getByInetAddress(it) == null }
            listener.failed(when {
                elsewhere != null -> StartProblem.NoAddress(elsewhere.hostAddress)
                e is java.net.BindException -> StartProblem.PortBusy(o.port)
                else -> StartProblem.Other(e.message ?: e.toString())
            })
            return null
        }
        val port = if (listening == BridgeWire.PORT) "" else ":$listening"
        val where = addresses.first().hostAddress + port
        val link = pairingLink(addresses.first().hostAddress, listening, code)

        out.println("${o.title} \"$name\" ${o.says}")
        out.println()
        out.println("  Address       " + addresses.joinToString("  or  ") { it.hostAddress + port })
        out.println("  Pairing code  " + if (o.hideCode) "(not shown here: run `bridge code` on this computer)" else code.text)
        out.println()
        out.println("In the app, with nothing on the tablet's USB: Connect over the network, then pick this bridge (or type $where) and")
        if (o.hideCode) out.println("type the code.")
        else {
            out.println("type the code. Or point the tablet's camera at this, on the same Wi-Fi:")
            out.println()
            Qr.encode(link)?.let { Qr.terminal(it).forEach { line -> out.println("  $line") } }
        }
        out.println()
        out.println("Whoever has the code can change everything on the unit: keep it to yourself. `bridge --new-code` makes another and")
        out.println("turns away every device that had this one. The unit is opened when the app connects: quit HX Edit first. Ctrl-C stops.")
        when (o.source) {
            UnitSource.FAKE -> out.println("\nSIMULATED UNIT (--fake): the app sees a unit that is not one. USB is not touched.")
            UnitSource.NONE -> out.println("\nNO UNIT (--no-usb): USB is not touched; every connection is told there is no unit.")
            UnitSource.REAL -> {}
        }
        out.println()

        val announced = if (o.announce) announce("${o.title} ($name)", addresses.first(), listening, code.id, os) else null
        if (o.announce && announced == null) out.println("(Not announced on the network: " + (if (os == Os.WINDOWS) "it could not be" else "no dns-sd or avahi-publish-service here") + ". The app needs the address typed.)")

        // the unit's state, told when it changes: it only looks at the USB list, it does not open the unit
        val look: () -> Boolean? = presence ?: when (o.source) {
            UnitSource.FAKE -> ({ true })
            UnitSource.NONE -> ({ false })
            UnitSource.REAL -> ({ usb.value?.let { runCatching { UsbLink.present(usb = it) }.getOrNull() } })
        }
        val watcher = Thread {
            var last: Boolean? = null
            var first = true
            var installing = false
            try {
                while (true) {
                    val busy = jobs?.running == true
                    if (busy != installing) { installing = busy; listener.installing(busy) }
                    if (busy) { Thread.sleep(WATCH_MS); continue }      // it leaves and comes back several times
                    val now = look()
                    if (first || now != last) {
                        out.println(stamp() + "  " + when (now) {
                            true -> if (o.source == UnitSource.FAKE) "unit: simulated" else "unit: HX Stomp is on USB"
                            false -> if (o.source == UnitSource.NONE) "unit: none (--no-usb)" else "unit: no HX Stomp on USB (off or unplugged?)"
                            null -> if (o.source == UnitSource.REAL && usb.value == null) "unit: cannot tell: ${LibUsbLocator.hint(os)}" else "unit: cannot tell (USB could not be listed)"
                        })
                        first = false
                        last = now
                        listener.presence(when (now) {
                            true -> if (o.source == UnitSource.FAKE) UnitPresence.SIMULATED else UnitPresence.PRESENT
                            false -> if (o.source == UnitSource.NONE) UnitPresence.NONE else UnitPresence.ABSENT
                            null -> if (o.source == UnitSource.REAL && usb.value == null) UnitPresence.NO_LIBUSB else UnitPresence.UNKNOWN
                        })
                    }
                    Thread.sleep(WATCH_MS)
                }
            } catch (e: InterruptedException) {
                // stopped
            }
        }.apply { isDaemon = true; this.name = "hx-bridge-unit"; start() }
        return Running(server, listening, code, announced, watcher, addresses)
    }

    private const val WATCH_MS = 2000L

    /**
     * This computer's name, as the system has it. Java's own way (InetAddress.getLocalHost) also looks the name up in the
     * network, and where no name server knows it that takes many seconds, in which the bridge would serve nobody.
     */
    internal fun computerName(command: List<String> = listOf("hostname"), limitMs: Long = 3000): String = runCatching {
        val p = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            p.outputStream.close()
            if (p.waitFor(limitMs, TimeUnit.MILLISECONDS)) p.inputStream.bufferedReader().readLine() else null
        } finally { p.destroy() }
    }.getOrNull().orEmpty().ifEmpty { runCatching { File("/proc/sys/kernel/hostname").readText() }.getOrDefault("") }      // a small Linux may not have the command
        .trim().substringBefore('.').ifEmpty { "bridge" }

    /** `--fake`: the steps of an install and their pace, with no unit and nothing written. */
    private fun pretend(plan: Installer.Plan, options: Installer.Options, stage: (Installer.Stage) -> Unit, progress: (Installer.Progress) -> Unit): Boolean {
        for (s in listOf(Installer.Stage.Reboot, Installer.Stage.Dfu, Installer.Stage.Updater)) {
            if (options.cancelled()) throw Installer.InstallException(Installer.Kind.CANCELLED, Installer.Step.STOPPED, "cancelled")
            stage(s); Thread.sleep(700)
        }
        stage(Installer.Stage.Write)
        if (options.dryRun) return false
        val total = plan.images.sumOf { it.header.bytes }
        for (i in 0..40) { progress(Installer.Progress(Installer.Step.CHUNK, 0, 0, 1, total * i / 40, total)); Thread.sleep(250) }
        stage(Installer.Stage.Back); Thread.sleep(1000)
        return true
    }

    /** `-w`: it ends with this program too, however that ends; left behind it would keep the Mac awake for good. */
    internal fun awakeCommand(pid: Long = ProcessHandle.current().pid()) = listOf("caffeinate", "-is", "-w", pid.toString())

    /**
     * Keeps a Mac from going to sleep for as long as [work] takes, also past a Ctrl-C, which the program itself waits out while
     * a firmware is installed. Windows is told the same (windows/Kernel.kt); on Linux the program can only ask the user. */
    internal fun <T> awake(work: () -> T): T {
        val p = if (Os.current() == Os.MAC) runCatching { tied(awakeCommand()) }.getOrNull() else null
        try { return Windows.awake(work) } finally { p?.let(::untie) }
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

    /**
     * Announces the bridge with the system's own DNS-SD tool, which runs for as long as the announcement lasts. Windows has
     * none unless Apple's Bonjour is there: without it the program answers for itself (Mdns.kt).
     */
    private fun announce(title: String, at: InetAddress, port: Int, id: String, os: Os): AutoCloseable? {
        val address = at.hostAddress
        // the address goes along: the bridge listens on IPv4, and a name may resolve to the computer's IPv6 address
        val txt = listOf("v=${BridgeWire.VERSION}", "id=$id", "a=$address")
        for (command in listOf(listOf("dns-sd", "-R", title, BridgeWire.SERVICE, "local", port.toString()) + txt,            // macOS (and Windows with Bonjour)
            listOf("avahi-publish-service", title, BridgeWire.SERVICE, port.toString()) + txt)) {                             // Linux (avahi-utils)
            val p = runCatching { tied(command) }.getOrNull() ?: continue
            Thread.sleep(300)
            if (p.isAlive) return AutoCloseable { untie(p) }
            runCatching { p.outputStream.close() }
        }
        if (os != Os.WINDOWS || at !is Inet4Address || at.isLoopbackAddress) return null
        return runCatching { Mdns.Responder(Mdns.Service(title, "hxpad-${id.lowercase()}", at, port, txt)) }.getOrNull()
    }

    /**
     * Starts a command that ends with this program, however that ends: closed by force, it runs no code of its own to stop
     * what it started. A shell holds the command and a pipe from here, which the system closes with the program. Windows has
     * no such shell: there it is started plainly.
     *
     * A terminal sends its Ctrl-C, and its closing, to everything started from it: the shell and the command pass both by (a
     * command may still choose otherwise), so that when they end is this program's to say.
     */
    fun tied(command: List<String>, os: Os = Os.current(), path: String = System.getenv("PATH").orEmpty(), out: ProcessBuilder.Redirect = ProcessBuilder.Redirect.DISCARD): Process {
        val whole = if (os == Os.WINDOWS) command else {
            // said at once, as ProcessBuilder does: the shell would only say it later
            if (path.split(File.pathSeparator).none { File(it, command.first()).canExecute() }) throw java.io.IOException("no ${command.first()} here")
            listOf("/bin/sh", "-c", TIED, "sh") + command
        }
        return ProcessBuilder(whole).redirectErrorStream(true).redirectOutput(out).start()
    }

    /** Ends what [tied] started. */
    internal fun untie(p: Process) { runCatching { p.outputStream.close() }; p.destroy() }

    // the pipe goes to `cat` alone (a command put in the background is given no input); when it closes the command is ended,
    // and when the command ends by itself so does the shell
    private const val TIED = """trap '' INT HUP; exec 3<&0; "$@" </dev/null 3<&- & c=$!; { cat <&3 >/dev/null; kill "${'$'}c"; } 2>/dev/null & w=$!; exec 3<&-; wait "${'$'}c"; r=$?; kill "${'$'}w" 2>/dev/null; exit "${'$'}r""""
}

/** Where the pairing code is kept. */
object Config {
    /** `--config DIR` when given; else the system's own place for a user's settings. On Mac and Linux this is where the code has always been. */
    fun dir(given: File?, os: Os = Os.current(), env: (String) -> String? = System::getenv, home: String = System.getProperty("user.home")): File {
        if (given != null) return given
        val base = when (os) {
            Os.WINDOWS -> env("APPDATA")?.takeIf { it.isNotEmpty() } ?: "$home/AppData/Roaming"
            else -> env("XDG_CONFIG_HOME")?.takeIf { it.isNotEmpty() } ?: "$home/.config"
        }
        return File(base, "hxpad")
    }

    fun codeFile(given: File?): File = File(dir(given), "bridge-code")

    fun read(file: File): PairingCode? = runCatching { PairingCode.parse(file.readText()) }.getOrNull()

    /** The code is kept so the app's pairing outlives a restart: in a file only this user reads (where the system has such files). */
    fun save(file: File, code: PairingCode) {
        file.parentFile.mkdirs()
        runCatching { Files.deleteIfExists(file.toPath()); Files.createFile(file.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) }
        file.writeText(code.text + "\n")
    }
}
