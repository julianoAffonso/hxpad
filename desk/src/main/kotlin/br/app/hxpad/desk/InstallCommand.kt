package br.app.hxpad.desk

import br.app.hxpad.bridge.UsbLink
import br.app.hxpad.core.ControlPort
import br.app.hxpad.core.Installer
import br.app.hxpad.core.Link
import br.app.hxpad.core.RamRun
import java.io.File
import java.io.IOException

private fun usage(): Nothing {
    System.err.println("""usage: install plan  FILE.hxf [--baseline OLD.hxf]
       install probe FILE.hxf
       install write FILE.hxf [--baseline OLD.hxf] [--dry-run] --owner-is-beside-the-unit
  plan: reads the file through and says what would be sent. Touches no device. The bootloader (image 1) is never sent.
  probe: asks the unit in update mode (Page Right held at power-on) only what it holds, with the commands that read. It loads
         FILE's updater app into the unit's RAM first. Nothing is written; turn the unit off and on afterwards.
  write: installs. Refused unless --owner-is-beside-the-unit says someone is by the unit who can power it off and on.
         --dry-run sends only the commands that read and says what it would write.""")
    kotlin.system.exitProcess(2)
}

/** The unit's devices from a computer, for an install that starts with the unit in update mode (1fc9:000c). */
private class InstallHost(private val base: DeskHost = DeskHost()) : Installer.Host, RamRun.Host by base {
    private var loaded = false

    /** The updater app and the running unit have the same USB id: the updater's device class is 0, the unit's is not. */
    override fun updaterPresent(): Boolean {
        if (!loaded || !base.present(RamRun.UNIT)) return false
        val port = try { base.control(RamRun.UNIT) } catch (_: IOException) { return false }
        return try { port.into(0x80, 6, 0x0100, 0, 18, 1000).let { it.size == 18 && it[4].toInt() == 0 } } catch (_: IOException) { false } finally { port.close() }
    }

    override fun updater(): Link = UsbLink(RamRun.UNIT.product)

    override fun control(id: RamRun.UsbId): ControlPort {
        val port = base.control(id)
        if (id != RamRun.DFU) return port
        return object : ControlPort by port {
            override fun close() { port.close(); loaded = true }
        }
    }
}

/** `install plan`, `install probe`, `install write`: the firmware installer of core/Installer.kt. */
fun installCommand(args: Array<String>) {
    val what = args.getOrNull(1) ?: usage()
    val options = HashMap<String, String?>()
    val files = ArrayList<String>()
    var i = 2
    while (i < args.size) {
        val a = args[i]
        when {
            a == "--baseline" -> { options["baseline"] = args.getOrNull(i + 1) ?: usage(); i += 2 }
            a.startsWith("--") -> { options[a.drop(2)] = null; i++ }
            else -> { files += a; i++ }
        }
    }
    val file = files.singleOrNull()?.let(::File)?.takeIf { it.isFile } ?: usage()
    val baseline = options["baseline"]?.let(::File)
    try {
        val plan = Installer.plan({ file.inputStream() }, file.name, baseline?.let { b -> { b.inputStream() } })
        plan.describe().forEach(::println)
        when (what) {
            "plan" -> return
            "probe" -> {
                val host = InstallHost()
                if (host.present(RamRun.DFU)) {
                    println("the unit is in update mode: loading the updater app into its RAM (nothing is written)")
                    val port = host.control(RamRun.DFU)
                    try { RamRun.dfuDownload(port, plan.updater, host::sleep) } finally { runCatching { port.close() } }
                    var waited = 0
                    while (!host.updaterPresent() && waited < 60) { Thread.sleep(500); waited++ }
                }
                val link = UsbLink(RamRun.UNIT.product)
                try {
                    val probe = Installer.probe(Installer.open(link))
                    probe.describe().forEach(::println)
                } finally { runCatching { link.close() } }
                println("only commands that read were sent. Turn the unit off and on to leave update mode.")
            }
            "write" -> {
                if ("owner-is-beside-the-unit" !in options) {
                    System.err.println("install write: refused. It writes the unit's storage for several minutes; it needs --owner-is-beside-the-unit, said by someone who is by the unit and can turn it off and on (hold Page Right at power-on to recover). Use --dry-run to see what it would write.")
                    kotlin.system.exitProcess(2)
                }
                val host = InstallHost()
                if (!host.present(RamRun.DFU)) {
                    System.err.println("install write: put the unit in update mode first (turn it off, hold Page Right, turn it on): this does not restart a running unit.")
                    kotlin.system.exitProcess(2)
                }
                var shown = -1
                val back = Installer.install(host, plan, Installer.Options(dryRun = "dry-run" in options),
                    stage = { println(it) }, log = { println("    $it") },
                    progress = { p ->
                        val tenth = if (p.bytesTotal > 0) (p.bytesDone * 10 / p.bytesTotal).toInt() else 0
                        if (tenth != shown) { shown = tenth; println("    ${tenth * 10}%  image ${p.image ?: "-"}") }
                    })
                println(if ("dry-run" in options) "dry run: only commands that read were sent. Turn the unit off and on to leave update mode." else if (back) "done: the unit is back on USB." else "done, but the unit did not come back on USB in two minutes: turn it off and on.")
            }
            else -> usage()
        }
    } catch (e: Installer.InstallException) {
        System.err.println("install ${args[1]}: ${e.message}")
        System.err.println(e.advice)
        kotlin.system.exitProcess(1)
    } catch (e: IOException) {
        System.err.println("install ${args[1]}: USB: ${e.message}. ${"Turn the unit off and on (hold Page Right to return to update mode)."}")
        kotlin.system.exitProcess(1)
    } catch (e: br.app.hxpad.core.ProtocolException) {
        System.err.println("install ${args[1]}: ${e.message}")
        kotlin.system.exitProcess(1)
    }
}
