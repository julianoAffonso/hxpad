package br.app.hxpad.bridge.windows

import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.LibUsb
import br.app.hxpad.bridge.LibUsbLocator
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import br.app.hxpad.bridge.UsbLink
import java.io.PrintStream
import java.util.concurrent.TimeUnit

/**
 * `hxpad-bridge-cli --windows-check`: what a person with a Windows PC can run and paste. It reads: the list of devices, which
 * driver Windows gave each interface, and whether libusb opens the one the Bridge uses, which is let go at once, with nothing
 * sent to the unit. What it prints has no serial number, user name, computer name or folder: every word that comes from the
 * system passes [field] first.
 */
object WindowsCheck {
    /** one of the unit's device (`device`) or interfaces (`MI_00`) as Windows has it */
    data class Part(val part: String, val service: String, val provider: String, val version: String, val status: String, val problem: String)

    data class Facts(
        val windows: String,
        /** libusb's version, null when it did not load */
        val libusb: String?,
        /** null: could not be told */
        val present: Boolean?,
        /** null: Windows could not be asked */
        val parts: List<Part>?,
        /** null: opened and claimed; else why not */
        val problem: UnitProblem?,
        val tried: Boolean,
        /** Line 6's programs that are running, by their names here, never their folders */
        val running: List<String>,
    )

    /** Each line `HX|part|service|provider|version|status|problem`. PowerShell puts no instance id in it: that one has the serial number. */
    internal val SCRIPT = "\$ErrorActionPreference='SilentlyContinue'; " +
        "Get-PnpDevice -PresentOnly | Where-Object { \$_.InstanceId -like 'USB\\VID_0E41&PID_4246*' } | ForEach-Object { " +
        "\$p = if (\$_.InstanceId -match '&MI_([0-9A-F]{2})\\\\') { 'MI_' + \$Matches[1] } else { 'device' }; " +
        "\$d = @{}; Get-PnpDeviceProperty -InstanceId \$_.InstanceId -KeyName 'DEVPKEY_Device_Service','DEVPKEY_Device_DriverProvider','DEVPKEY_Device_DriverVersion','DEVPKEY_Device_ProblemCode' | ForEach-Object { \$d[\$_.KeyName] = \$_.Data }; " +
        "'HX|{0}|{1}|{2}|{3}|{4}|{5}' -f \$p, \$d['DEVPKEY_Device_Service'], \$d['DEVPKEY_Device_DriverProvider'], \$d['DEVPKEY_Device_DriverVersion'], \$_.Status, \$d['DEVPKEY_Device_ProblemCode'] }; 'HX-END'"

    private fun field(s: String, allowed: Regex) = s.trim().let { if (it.isEmpty()) "-" else if (allowed.matches(it)) it else "?" }

    private val PART = Regex("device|MI_[0-9A-F]{2}")
    private val SERVICE = Regex("[A-Za-z0-9_.-]{1,32}")
    private val PROVIDERS = Regex("(Microsoft|Line 6|Yamaha|libusb|libwdi|Generic|\\(Standard [A-Za-z ]{1,32}\\))(, Inc\\.| Corporation|-win32)?")
    private val VERSION = Regex("[0-9]{1,6}(\\.[0-9]{1,6}){0,3}")
    private val STATUS = Regex("OK|Error|Degraded|Unknown")
    private val NUMBER = Regex("[0-9]{1,3}")

    /** The parts of [output]; null when the script did not get to its end. */
    fun parse(output: String): List<Part>? {
        val lines = output.lines().map { it.trim() }
        if ("HX-END" !in lines) return null
        return lines.mapNotNull { l ->
            val f = l.split('|')
            if (f.size != 7 || f[0] != "HX" || !PART.matches(f[1])) return@mapNotNull null
            Part(f[1], field(f[2], SERVICE), field(f[3], PROVIDERS), field(f[4], VERSION), field(f[5], STATUS), field(f[6], NUMBER))
        }.sortedBy { if (it.part == "device") "" else it.part }
    }

    fun report(f: Facts): List<String> = buildList {
        add("HXpad Bridge ${BridgeCommand.version()}, Windows check. It only reads; no serial number, user or computer name is in it.")
        add("Windows: ${f.windows}")
        add("libusb: ${f.libusb ?: "did not load"}")
        add("HX Stomp on USB (libusb's list): ${when (f.present) { true -> "yes"; false -> "no"; null -> "could not tell" }}")
        when {
            f.parts == null -> add("Windows' drivers: could not be read (PowerShell's Get-PnpDevice)")
            f.parts.isEmpty() -> add("Windows' drivers: Windows lists no HX Stomp")
            else -> {
                add("Windows' drivers (part: service, maker, version, status, problem):")
                f.parts.forEach { add("  ${it.part}: ${it.service}, ${it.provider}, ${it.version}, ${it.status}, ${it.problem}") }
            }
        }
        add("libusb opening interface 0: " + when {
            !f.tried -> "not tried"
            f.problem == null -> "opened, and let go"
            else -> "no (${f.problem.name.lowercase()})"
        })
        add("Line 6 programs or HXpad running: ${f.running.ifEmpty { listOf("none seen") }.joinToString()}")
        add("What to do: ${advice(f)}")
    }

    fun advice(f: Facts): String {
        val zero = f.parts?.firstOrNull { it.part == "MI_00" }
        return when {
            f.libusb == null -> "unzip the package again, whole: libusb-1.0.dll belongs in the program's app folder."
            f.present == false && f.parts.isNullOrEmpty() -> "plug the HX Stomp into this PC with a data cable, turn it on, and run this again."
            f.tried && f.problem == null -> "nothing: the Bridge can open the unit. Start hxpad-bridge.exe and connect from the app."
            f.problem == UnitProblem.BUSY || f.problem == UnitProblem.ACCESS -> "quit HX Edit, Line 6 Updater, HXpad and any other HXpad Bridge, then run this again."
            zero != null && zero.service == "-" -> "interface 0 has no driver. Run hxpad-bridge-cli ${Prepare.PREPARE}: it gives it Microsoft's own WinUSB. (Last resort: HX Edit, which brings Line 6's driver.)"
            zero != null && !zero.service.equals("WinUSB", ignoreCase = true) -> "interface 0 has another driver (${zero.service}), which is left as it is. Paste all of this in an issue at github.com/julianoAffonso/hxpad."
            else -> "open an issue at github.com/julianoAffonso/hxpad and paste all of this."
        }
    }

    private val PROGRAMS = listOf("HX Edit", "Line 6 Updater", "HXpad")

    private fun running(): List<String> = runCatching {
        val me = ProcessHandle.current().pid()
        ProcessHandle.allProcesses().filter { it.pid() != me }.map { it.info().command().orElse("") }.toList()
            .map { it.substringAfterLast('\\').substringAfterLast('/').removeSuffix(".exe") }.mapNotNull { n -> PROGRAMS.firstOrNull { it.equals(n, ignoreCase = true) } }.distinct()
    }.getOrDefault(emptyList())

    private fun powershell(): String? = runCatching {
        val out = java.io.File.createTempFile("hxpad-check", ".txt")
        try {
            val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", SCRIPT).redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(out).start()
            p.outputStream.close()
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); null } else out.readText(Charsets.ISO_8859_1)
        } finally { out.delete() }
    }.getOrNull()

    fun gather(load: () -> Pair<LibUsb, String> = { LibUsbLocator.find(Os.WINDOWS) }, windows: () -> String? = ::powershell): Facts {
        val usb = try { load().first } catch (e: LinkageError) { null }
        val version = usb?.let { runCatching { it.libusb_get_version().let { v -> "${v.getShort(0)}.${v.getShort(2)}.${v.getShort(4)}" } }.getOrNull() }
        val present = usb?.let { runCatching { UsbLink.present(usb = it) }.getOrNull() }
        var problem: UnitProblem? = null
        val tried = usb != null && present == true
        if (tried) try { UsbLink.probe(usb!!, Os.WINDOWS) } catch (e: UsbFailure) { problem = e.problem } catch (e: Exception) { problem = UnitProblem.OTHER }
        val name = "${System.getProperty("os.name")} ${System.getProperty("os.version")}, ${System.getProperty("os.arch")}"
        return Facts(name, version, present, windows()?.let(::parse), problem, tried, running())
    }

    fun main(out: PrintStream, os: Os = Os.current()): Int {
        if (os != Os.WINDOWS) { out.println("--windows-check is for Windows. Here: --check-libusb."); return 2 }
        report(gather()).forEach(out::println)
        return 0
    }
}
