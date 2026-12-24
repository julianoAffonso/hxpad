package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Start with the computer": the system's own way for a program of one user to start at login. A LaunchAgent on a Mac, a file
 * in the autostart folder on Linux, a value under the user's Run key on Windows. Nothing here needs an administrator.
 */
class Autostart(
    private val os: Os,
    private val home: File,
    /** the command that starts this program as it was started now */
    private val command: List<String>,
    private val env: (String) -> String? = System::getenv,
    /** runs a system command and says whether it succeeded; only Windows needs one */
    private val run: (List<String>) -> Boolean = ::system,
) {
    /** the file that holds it; null on Windows, where the registry does */
    val file: File? = when (os) {
        Os.MAC -> File(home, "Library/LaunchAgents/$LABEL.plist")
        Os.LINUX -> File(env("XDG_CONFIG_HOME")?.takeIf { it.isNotEmpty() }?.let(::File) ?: File(home, ".config"), "autostart/hxpad-bridge.desktop")
        Os.WINDOWS -> null
    }

    /**
     * A Mac runs a downloaded program that was never moved from a copy of its own, at a path that is gone afterwards: starting
     * that one at login would do nothing.
     */
    fun translocated(): Boolean = os == Os.MAC && command.firstOrNull()?.contains("/AppTranslocation/") == true

    fun enabled(): Boolean = file?.isFile ?: run(listOf("reg", "query", RUN_KEY, "/v", NAME))

    /** What is written: the plist, the desktop entry, or the .reg file that `reg import` reads. */
    fun contents(): String = when (os) {
        Os.MAC -> buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n")
            append("<plist version=\"1.0\">\n<dict>\n")
            append("  <key>Label</key>\n  <string>$LABEL</string>\n")
            append("  <key>ProgramArguments</key>\n  <array>\n")
            command.forEach { append("    <string>${xml(it)}</string>\n") }
            append("  </array>\n")
            append("  <key>RunAtLoad</key>\n  <true/>\n")
            append("  <key>ProcessType</key>\n  <string>Interactive</string>\n")
            append("</dict>\n</plist>\n")
        }
        Os.LINUX -> "[Desktop Entry]\nType=Application\nName=$NAME\nExec=${command.joinToString(" ", transform = ::desktop)}\nTerminal=false\nX-GNOME-Autostart-enabled=true\n"
        Os.WINDOWS -> {
            val value = command.joinToString(" ") { "\"$it\"" }.replace("\\", "\\\\").replace("\"", "\\\"")
            "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run]\r\n\"$NAME\"=\"$value\"\r\n"
        }
    }

    /** Whether it could be done. */
    fun set(on: Boolean): Boolean = runCatching {
        val f = file
        when {
            f != null && on -> { f.parentFile.mkdirs(); f.writeText(contents()); true }
            f != null -> !f.exists() || f.delete()
            on -> {
                val reg = File.createTempFile("hxpad-bridge", ".reg")
                try {
                    reg.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + contents().toByteArray(Charsets.UTF_16LE))
                    run(listOf("reg", "import", reg.path))
                } finally { reg.delete() }
            }
            else -> !enabled() || run(listOf("reg", "delete", RUN_KEY, "/v", NAME, "/f"))
        }
    }.getOrDefault(false)

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** An argument of a desktop entry's Exec line, quoted as its specification says. */
    private fun desktop(s: String): String {
        val plain = s.replace("%", "%%")
        if (plain.none { it in " \t\n\"'\\><~|&;\$*?#()`" }) return plain
        val quoted = plain.replace(Regex("([\"`\$\\\\])"), "\\\\$1")
        return "\"" + quoted.replace("\\", "\\\\") + "\""          // the file's own escaping of backslashes comes on top
    }

    companion object {
        const val LABEL = "br.app.hxpad.bridge"
        const val NAME = "HXpad Bridge"
        private const val RUN_KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""

        /**
         * The command for this program: the package's own launcher (jpackage says which), or else Java with the same classes.
         * The options it was started with go along, but not `--new-code`, which would turn every device away at each login. `--in-bar`: at login nobody asked for the window.
         */
        fun command(args: List<String>, property: (String) -> String? = System::getProperty, os: Os = Os.current()): List<String> {
            val kept = args.filter { it != "--new-code" && it != "--in-bar" } + "--in-bar"
            val pathed = kept.mapIndexed { i, a -> if (i > 0 && kept[i - 1] == "--config") File(a).absolutePath else a }
            property("jpackage.app-path")?.let { return listOf(it) + pathed }
            val java = File(property("java.home").orEmpty(), if (os == Os.WINDOWS) "bin/javaw.exe" else "bin/java").path
            return listOf(java, "--enable-native-access=ALL-UNNAMED", "-cp", property("java.class.path").orEmpty(), "br.app.hxpad.bridge.MainKt") + pathed
        }

        private fun system(command: List<String>): Boolean = runCatching {
            val p = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(10, TimeUnit.SECONDS)) { p.destroy(); false } else p.exitValue() == 0
        }.getOrDefault(false)
    }
}
