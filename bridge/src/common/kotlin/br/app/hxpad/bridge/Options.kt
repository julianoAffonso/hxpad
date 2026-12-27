package br.app.hxpad.bridge

import br.app.hxpad.core.BridgeServerListener
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.ProtocolException
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

// This folder (src/common) is what serving the unit is made of on any system: the computer's programs and the Android app compile it.
// It names no screen, no libusb and no command of the system (SharedPartTest).

enum class Os {
    MAC, LINUX, WINDOWS;

    companion object {
        fun of(name: String): Os = name.lowercase().let { if ("mac" in it || "darwin" in it) MAC else if ("win" in it) WINDOWS else LINUX }
        fun current(): Os = of(System.getProperty("os.name").orEmpty())
    }
}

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
    val says: String = ownVersion(),
    /** what starts it, as it is typed: said in what it prints */
    val command: String = "bridge",
) {
    /** what the person at this computer knows it as */
    val itself: String get() = if (command == "bridge") "the bridge" else "the remote control"
}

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

/** Why the unit did not open, for a screen that says it in its own words; the message is what the app is told. */
class UsbFailure(val problem: UnitProblem, message: String) : ProtocolException(message)

enum class UnitProblem {
    /** another program holds it (HX Edit, Line 6 Updater) */
    BUSY,
    /** the system refused this user */
    ACCESS,
    /** Windows: no driver libusb can use */
    DRIVER,
    /** not on the USB port, or it left while being opened */
    ABSENT,
    /** libusb did not load */
    NO_LIBUSB,
    OTHER;

    companion object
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
