package br.app.hxpad.bridge

import br.app.hxpad.bridge.windows.FolderUpdate
import br.app.hxpad.core.BridgeVersion
import br.app.hxpad.core.PublishedVersion
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A newer version of the Bridge: looked for in its GitHub release, once a day. Nothing of the person or of the computer is sent,
 * only the request for the file. On a Mac and on Linux the copy docs/bridge.sh installed is replaced by that same script, which
 * goes in this program and checks what it downloads against the published SHA-256; on Windows the program's folder is replaced
 * (windows/FolderUpdate.kt). Any other copy (unzipped somewhere on a Mac or Linux, a .deb) is the person's to replace, and the
 * page that says how is opened.
 */
class Updates(
    private val running: String = BridgeCommand.version(),
    private val os: Os = Os.current(),
    private val property: (String) -> String? = System::getProperty,
    private val env: (String) -> String? = System::getenv,
) {
    /** another place to download from, the script's own variable: for tests */
    private val base = env("HXPAD_BRIDGE_URL")

    /** The published version when it is newer than this one; null when it is not, or cannot be known now. */
    fun newer(): String? = try {
        val c = URI(base?.let { "$it/bridge-version.json" } ?: BridgeVersion.URL).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 20000
        try {
            if (c.responseCode != 200) null
            else PublishedVersion.parse(String(c.inputStream.use { it.readNBytes(MOST) }, Charsets.UTF_8)).versionName.takeIf { BridgeVersion.newer(it, running) }
        } finally { c.disconnect() }
    } catch (e: IOException) { null } catch (e: IllegalArgumentException) { null }

    /** Looks now and then once a day, on a thread of its own, and tells each newer version once. */
    fun daily(tell: (String) -> Unit) {
        if (running == HOME) return
        var told: String? = null
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-bridge-update").apply { isDaemon = true } }
            .scheduleWithFixedDelay({ runCatching { newer()?.takeIf { it != told }?.let { told = it; tell(it) } } }, FIRST_S, DAY_S, TimeUnit.SECONDS)
    }

    /** The program where the script puts it, when that is the one that runs: null for any other copy. */
    private val installed: File? get() {
        val home = property("user.home") ?: return null
        val place = when (os) {
            Os.MAC -> File(home, "Applications/HXpad Bridge.app/Contents/MacOS/HXpad Bridge")
            Os.LINUX -> File(env("XDG_DATA_HOME")?.takeIf { it.isNotEmpty() } ?: "$home/.local/share", "hxpad-bridge/bin/hxpad-bridge")
            Os.WINDOWS -> return null
        }
        val mine = property("jpackage.app-path") ?: return null
        return place.takeIf { runCatching { it.canonicalFile == File(mine).canonicalFile }.getOrDefault(false) }
    }

    /** Windows: the program's own folder, when it is a package that may be replaced */
    private val folder: File? get() = if (os != Os.WINDOWS) null else FolderUpdate.folder(property("jpackage.app-path")?.let(::File))

    /** Whether [replace] can do it here. */
    val able: Boolean get() = installed != null || folder != null

    /**
     * [quietly]: it was not asked for at this computer, so no window opens.
     *
     * Runs the script and, once the new copy is in its place, starts it with [args]: it waits for this process to end before it
     * serves. True: end this program now. False: nothing changed (the script undoes what it began), and [log] was told why.
     * One command does both, so that nothing is asked of this copy's files after they are gone. On Windows the new copy is only
     * ready and waiting at the return: it takes the place once this program has ended.
     */
    fun replace(args: List<String>, quietly: Boolean = false, log: (String) -> Unit): Boolean {
        folder?.let { return replaceFolder(it, args, quietly, log) }
        val program = installed ?: return false
        var script: File? = null
        try {
            script = File.createTempFile("hxpad-bridge", ".sh")
            Updates::class.java.getResourceAsStream("/bridge.sh")!!.use { from -> script.outputStream().use { from.copyTo(it) } }
            val next = br.app.hxpad.bridge.gui.Autostart.again(args) + listOfNotNull("--in-bar".takeIf { quietly }, "--after", ProcessHandle.current().pid().toString())
            val p = ProcessBuilder(listOf("/bin/sh", "-c", if (os == Os.MAC) MAC else LINUX, "sh", script.path, program.path) + next).redirectErrorStream(true).also { clean(it.environment(), program) }.start()
            p.outputStream.close()
            p.inputStream.bufferedReader().forEachLine { log(it) }
            return p.waitFor() == 0
        } catch (e: IOException) {
            log(e.message ?: e.toString())
            return false
        } finally { script?.delete() }
    }

    private fun replaceFolder(dest: File, args: List<String>, quietly: Boolean, log: (String) -> Unit): Boolean = try {
        val launcher = File(property("jpackage.app-path")!!)
        log("downloading the new version")
        val new = FolderUpdate.prepare(dest, launcher.name, "hxpad-bridge-cli.exe", base ?: BridgeVersion.URL.substringBeforeLast('/'),
            "hxpad-bridge-windows-x64.zip", running.substringAfterLast('.').toLongOrNull() ?: Long.MAX_VALUE)
        FolderUpdate.start(new, launcher.name, dest, FolderUpdate.mine(launcher), br.app.hxpad.bridge.gui.Autostart.again(args) + listOfNotNull("--in-bar".takeIf { quietly }))
        log("it goes in when this one has closed")
        true
    } catch (e: IOException) {
        log(e.message ?: e.toString())
        false
    }

    companion object {
        /**
         * The launcher of a package on Linux starts itself twice and tells the second by a mark in the environment, with the program's own
         * folder in the library path: a launcher that found them in what it got from this one would take its options for Java's.
         */
        fun clean(env: MutableMap<String, String>, program: File) {
            env.keys.removeAll { it.startsWith("_JPACKAGE") }
            val home = program.parentFile.parentFile.path
            env["LD_LIBRARY_PATH"]?.let { path -> path.split(':').filter { it.isNotEmpty() && !it.startsWith(home) }.let { if (it.isEmpty()) env.remove("LD_LIBRARY_PATH") else env["LD_LIBRARY_PATH"] = it.joinToString(":") } }
        }

        const val PAGE_EN = "https://hxpad.app.br/help/#bridge-update"
        const val PAGE_PT = "https://hxpad.app.br/ajuda/#bridge-update"
        /** what a build made from a checkout, and not packaged, calls itself */
        private const val HOME = "development"
        private const val MOST = 1 shl 20
        private const val FIRST_S = 10L
        private const val DAY_S = 24 * 3600L
        private const val MAC = "s=\$1; p=\$2; shift 2; /bin/sh \"\$s\" && open -n \"\${p%/Contents/MacOS/*}\" --args \"\$@\""
        private const val LINUX = "s=\$1; p=\$2; shift 2; /bin/sh \"\$s\" && { \"\$p\" \"\$@\" > /dev/null 2>&1 < /dev/null & }"

        fun told(version: String) = "a new version of the bridge is out: $version. How to update: $PAGE_EN"
    }
}
