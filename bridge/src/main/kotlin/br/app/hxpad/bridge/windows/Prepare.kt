package br.app.hxpad.bridge.windows

import br.app.hxpad.bridge.Os
import java.io.File
import java.io.PrintStream
import java.time.LocalDate

/**
 * "Prepare Windows": on a PC where nothing drives the unit's interface 0 (Line 6's driver was never installed), give that one
 * interface Microsoft's own WinUSB, which every Windows 10 and 11 has (INF\winusb.inf): what Device Manager does by hand under
 * "Universal Serial Bus devices > WinUsb Device". No driver file of ours, no certificate. It needs one consent of an
 * administrator, and it is said what it does before that is asked.
 *
 * Windows does not choose WinUSB by itself for this unit: it has no Microsoft OS descriptors (string 0xEE is refused; asked of a
 * unit with HXtra 3.80 on 2026-12-27), and with bcdUSB 2.00 Windows does not look for the newer ones.
 *
 * The rules, decided here and tried on any system; [Devices] is the thin native part (SetupApi.kt):
 * only VID_0E41&PID_4246, only its interface MI_00, only when it has no driver at all; an undo that removes only a binding
 * that carries HXpad's own mark.
 *
 * Not tried on a Windows PC.
 */
object Prepare {
    /** The device interface class written for what HXpad bound: libusb finds the interface by it, and undo knows it by it. */
    const val GUID = "{6A1D3C0E-9B57-4E55-9A2F-0C7C1B8E4D21}"

    /** One present device as Windows has it: its hardware ids, its driver's service and INF ("" for none), its interface classes. */
    data class Node(val ids: List<String>, val service: String = "", val inf: String = "", val guids: List<String> = emptyList())

    private val ZERO = Regex("""USB\\VID_0E41&PID_4246(&REV_[0-9A-F]{4})?&MI_00""", RegexOption.IGNORE_CASE)

    fun isInterfaceZero(n: Node) = n.ids.any { ZERO.matches(it) }
    fun needs(n: Node) = isInterfaceZero(n) && n.service.isEmpty() && n.inf.isEmpty()
    /** ours: still Microsoft's WinUSB from its own INF, with our mark. Line 6's package, once it took over, has another INF. */
    fun ours(n: Node) = isInterfaceZero(n) && n.service.equals("WinUSB", ignoreCase = true) && n.inf.equals("winusb.inf", ignoreCase = true) && n.guids.any { it.equals(GUID, ignoreCase = true) }

    /** The interface classes to write: what is there, and ours. */
    fun marked(there: List<String>) = if (there.any { it.equals(GUID, ignoreCase = true) }) there else there + GUID

    enum class State {
        /** interface 0 is there with no driver: this is what Prepare is for */
        NEEDED,
        /** it has a driver: nothing to do, whoever's it is */
        HAS_DRIVER,
        /** no unit, or Windows could not be asked */
        ABSENT,
    }

    fun state(nodes: List<Node>): State {
        val zero = nodes.filter(::isInterfaceZero)
        return when {
            zero.isEmpty() -> State.ABSENT
            zero.any(::needs) -> State.NEEDED
            else -> State.HAS_DRIVER
        }
    }

    /** How it ended; the number is the elevated program's exit code, which is all it says. */
    enum class Outcome(val code: Int) {
        DONE(0),
        /** there was nothing to do: no interface without a driver (or, to undo, none of ours) */
        NOTHING(10),
        /** Windows refused or failed; anything half done was taken back */
        FAILED(11),
        /** done, and Windows asks for a restart */
        RESTART(12),
        /** the person said no to the administrator's question */
        REFUSED(13);

        companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: FAILED }
    }

    /** What Windows is asked to do. Each call is one thing; a failure throws. */
    interface Devices {
        fun present(): List<Node>
        /** Microsoft's winusb.inf, its "WinUsb Device", on this one device; true when a restart is asked for */
        fun bind(node: Node): Boolean
        fun mark(node: Node, guids: List<String>)
        /** stops and starts the device, so that the driver reads what was written */
        fun restart(node: Node)
        /** removes the device and its driver binding, and has Windows look for devices again */
        fun remove(node: Node): Boolean
    }

    /** As the administrator. */
    fun prepare(windows: Devices): Outcome {
        val node = try { windows.present().firstOrNull(::needs) } catch (e: Throwable) { return Outcome.FAILED } ?: return Outcome.NOTHING
        val reboot = try { windows.bind(node) } catch (e: Throwable) { return Outcome.FAILED }
        return try {
            windows.mark(node, marked(node.guids))
            runCatching { windows.restart(node) }      // unplugging it does the same
            if (reboot) Outcome.RESTART else Outcome.DONE
        } catch (e: Throwable) {
            runCatching { windows.remove(node) }       // bound and found by nobody is worse than nothing
            Outcome.FAILED
        }
    }

    /** As the administrator: only what carries our mark. */
    fun undo(windows: Devices): Outcome = try {
        val mine = windows.present().filter(::ours)
        when {
            mine.isEmpty() -> Outcome.NOTHING
            mine.map { windows.remove(it) }.any { it } -> Outcome.RESTART
            else -> Outcome.DONE
        }
    } catch (e: Throwable) { Outcome.FAILED }

    // --- what is said ---

    class Words(private val portuguese: Boolean) {
        private fun t(en: String, pt: String) = if (portuguese) pt else en
        val title = t("Prepare Windows", "Preparar o Windows")
        val what = t("Windows has no driver for the HX Stomp's control interface, so it cannot be opened yet.\n\nPrepare gives that one interface Microsoft's own WinUSB driver, which is already part of Windows. Sound and MIDI are not touched, and no file or certificate is added. Windows asks for an administrator once.\n\nTo take it back: hxpad-bridge-cli --undo-windows (or HXpad.exe --undo-windows).",
            "O Windows não tem driver para a interface de controle do HX Stomp, então ainda não dá para abrir o aparelho.\n\nPreparar dá a essa única interface o driver WinUSB da própria Microsoft, que já faz parte do Windows. Áudio e MIDI não são tocados, e nenhum arquivo ou certificado é adicionado. O Windows pede um administrador uma vez.\n\nPara desfazer: hxpad-bridge-cli --undo-windows (ou HXpad.exe --undo-windows).")
        val yes = t("Prepare", "Preparar")
        fun told(o: Outcome) = when (o) {
            Outcome.DONE -> t("Done. If the HX Stomp is not found, unplug it and plug it in again.", "Pronto. Se o HX Stomp não aparecer, desligue o cabo e ligue de novo.")
            Outcome.RESTART -> t("Done. Restart Windows to finish.", "Pronto. Reinicie o Windows para terminar.")
            Outcome.NOTHING -> t("There was nothing to do. Plug the HX Stomp in and try again.", "Não havia nada a fazer. Ligue o HX Stomp e tente de novo.")
            Outcome.REFUSED -> t("Nothing was changed: an administrator did not agree.", "Nada foi mudado: faltou a permissão de um administrador.")
            Outcome.FAILED -> t("Windows did not accept it. As a last resort, installing HX Edit brings Line 6's driver.", "O Windows não aceitou. Em último caso, instalar o HX Edit traz o driver da Line 6.")
        }
    }

    const val PREPARE = "--prepare-windows"
    const val UNDO = "--undo-windows"
    /** the same program, started again as the administrator */
    const val PREPARE_ELEVATED = "--prepare-windows-elevated"
    const val UNDO_ELEVATED = "--undo-windows-elevated"
    private const val NOTE = "windows-driver-note.txt"

    /** Kept in the settings folder of who asked: what was done and how to take it back. No serial number. */
    fun note(folder: File, outcome: Outcome, undone: Boolean, today: String = LocalDate.now().toString()) {
        val file = File(folder, NOTE)
        if (outcome != Outcome.DONE && outcome != Outcome.RESTART) return
        if (undone) { file.delete(); return }
        folder.mkdirs()
        file.writeText("$today: HXpad gave the HX Stomp's interface 0 (USB\\VID_0E41&PID_4246&MI_00) Microsoft's WinUSB driver (winusb.inf), " +
            "with the device interface $GUID.\r\nTo take it back, with the unit plugged in: hxpad-bridge-cli $UNDO (or HXpad.exe $UNDO).\r\n")
    }

    /** What this PC has, read without any special right and without opening the unit. */
    fun look(os: Os = Os.current()): State = if (os != Os.WINDOWS) State.ABSENT else try { state(SetupApi().present()) } catch (e: Throwable) { State.ABSENT }

    /** The elevated program's whole work: its exit code. */
    fun elevated(argument: String, windows: () -> Devices = { SetupApi() }): Int =
        try { (if (argument == UNDO_ELEVATED) undo(windows()) else prepare(windows())).code } catch (e: Throwable) { Outcome.FAILED.code }

    /** Asks for the administrator, waits for the work and leaves the note in [folder]. Only in a package, which has its launcher. */
    fun ask(undo: Boolean, folder: File, launcher: String? = System.getProperty("jpackage.app-path"), elevate: (String, String) -> Int? = SetupApi::elevate): Outcome {
        val exe = launcher ?: return Outcome.FAILED
        val code = try { elevate(exe, if (undo) UNDO_ELEVATED else PREPARE_ELEVATED) ?: return Outcome.REFUSED } catch (e: Throwable) { return Outcome.FAILED }
        return Outcome.of(code).also { runCatching { note(folder, it, undo) } }
    }

    /** `--prepare-windows` and `--undo-windows` in a terminal: says what it does, and asks. */
    fun command(undo: Boolean, folder: File, out: PrintStream, answer: () -> String? = ::readlnOrNull, os: Os = Os.current(), state: () -> State = { look(os) }, work: () -> Outcome = { ask(undo, folder) }): Int {
        if (os != Os.WINDOWS) { out.println("${if (undo) UNDO else PREPARE} is for Windows."); return 2 }
        val words = Words(false)
        if (undo) out.println("This takes back the WinUSB binding HXpad made for the HX Stomp's interface 0, and nothing else. Windows asks for an administrator.")
        else when (state()) {
            State.HAS_DRIVER -> { out.println("The HX Stomp's interface 0 already has a driver: nothing is changed."); return 0 }
            State.ABSENT -> { out.println("No HX Stomp is seen: plug it in, turn it on and run this again."); return 1 }
            State.NEEDED -> out.println(words.what)
        }
        out.print("Go on? [y/N] ")
        out.flush()
        if (answer()?.trim()?.lowercase() !in listOf("y", "yes", "s", "sim")) { out.println("Nothing was changed."); return 1 }
        val o = work()
        out.println(if (undo && o == Outcome.DONE) "Taken back." else if (undo && o == Outcome.NOTHING) "Nothing of HXpad's was found (is the unit plugged in?)." else words.told(o))
        return if (o == Outcome.DONE || o == Outcome.RESTART) 0 else 1
    }
}
