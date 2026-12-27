package br.app.hxpad.platform

import java.io.File

/** What Linux does its own way, each decision apart from the system it is asked of. */
object Linux {
    val here get() = System.getProperty("os.name").lowercase().let { "linux" in it }

    /** where the packages' menu entries are: the .deb's, and the one the .tar.gz's install.sh writes */
    fun entries(env: (String) -> String? = System::getenv, user: String = System.getProperty("user.home")) =
        listOf(File(env("XDG_DATA_HOME")?.takeIf { it.startsWith("/") } ?: "$user/.local/share", "applications/hxpad.desktop"), File("/usr/share/applications/hxpad.desktop"))

    /**
     * Whether a page in the browser reaches this copy with a hxpad: link: a menu entry that declares the scheme starts [launcher].
     * A copy that was only unpacked has none, and TONE3000 is then signed in to with a code. The first entry there is, is the one
     * the system takes: the user's own hides the package's.
     */
    fun takesLinks(launcher: String?, entries: List<File> = entries()): Boolean {
        val lines = entries.firstOrNull { it.isFile }?.let { runCatching { it.readLines() }.getOrNull() } ?: return false
        // a menu entry writes a backslash twice (install.sh)
        return launcher != null && "TryExec=${launcher.replace("\\", "\\\\")}" in lines && lines.any { it.startsWith("MimeType=") && "x-scheme-handler/hxpad;" in it }
    }

    /** holds the computer awake for as long as its standard input is open, so also no longer than this program lives */
    val INHIBIT = listOf("systemd-inhibit", "--what=idle:sleep", "--who=HXpad", "--why=Work on the HX Stomp", "cat")

    /** the udev rules that let a user open the unit: the .deb's, and the one copied by hand (also the Bridge's package's) */
    val RULES = listOf("/usr/lib/udev/rules.d/60-hxpad-desktop.rules", "/etc/udev/rules.d/60-hxpad-bridge.rules")

    /** What is said when the system refuses the unit to this user; [rule] is the file in the .tar.gz's folder, where there is one. */
    fun refused(portuguese: Boolean, installed: Boolean, rule: File?): String {
        if (installed) return if (portuguese) "O sistema não deixou abrir o HX Stomp. Desligue o cabo USB e ligue de novo. Se continuar, reinicie o computador."
            else "The system did not let HXpad open the HX Stomp. Unplug the USB cable and plug it in again. If it goes on, restart the computer."
        // in quotes the shell takes as they are: a folder may have any name
        val from = "'" + (rule?.path ?: "60-hxpad-bridge.rules").replace("'", "'\\''") + "'"
        val command = "sudo cp $from /etc/udev/rules.d/ && sudo udevadm control --reload && sudo udevadm trigger"
        return if (portuguese) "O seu usuário ainda não pode abrir o HX Stomp. Rode no terminal, depois desligue o cabo USB e ligue de novo:\n$command"
            else "Your user may not open the HX Stomp yet. Run this in a terminal, then unplug the USB cable and plug it in again:\n$command"
    }

    /** the .tar.gz's folder has the rule beside the program's own folder: …/hxpad/bin/HXpad → …/60-hxpad-bridge.rules */
    fun ruleBeside(launcher: String?) = launcher?.let { File(it).parentFile?.parentFile?.parentFile }?.let { File(it, "60-hxpad-bridge.rules") }?.takeIf { it.isFile }
}
