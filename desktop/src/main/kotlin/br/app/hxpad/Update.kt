package br.app.hxpad

import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.Updates
import br.app.hxpad.bridge.windows.FolderUpdate
import br.app.hxpad.core.PublishedVersion
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.onMain
import br.app.hxpad.platform.warn
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The program's own update, from the GitHub release "desktop": the package of this system is downloaded, checked against the
 * published SHA-256, unpacked beside this program and asked its version. Installing is then two renames, done by a small script
 * once this program has ended, which opens the new one; where the second rename fails the old copy goes back. On Windows a
 * running program's folder cannot be moved, and the new copy does it itself (bridge/…/windows/FolderUpdate.kt).
 */
class AppUpdater(
    context: Context,
    /** 0.1.N, by the package; a build that is not one has none and is never updated */
    running: String? = System.getProperty("hxpad.version"),
    /** the package's own launcher, which tells its path */
    private val launcher: File? = System.getProperty("jpackage.app-path")?.let(::File),
    private val os: Os = Os.current(),
    private val arch: String = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64",
    /** another place to download from: for tests */
    internal var base: String = System.getenv("HXPAD_DESKTOP_URL") ?: RELEASE,
) : Published(context, "$base/desktop-version.json") {
    val installedCode: Long = running?.substringAfterLast('.')?.toLongOrNull() ?: Long.MAX_VALUE
    private val packaged = launcher != null && installedCode != Long.MAX_VALUE

    /** the whole program: the .app on a Mac, the folder that has bin/ on Linux */
    private val root: File? = launcher?.let { l -> if (os == Os.MAC) l.parentFile?.parentFile?.parentFile?.takeIf { it.name.endsWith(".app") } else l.parentFile?.parentFile }
        ?.takeIf { packaged && os != Os.WINDOWS && !File(it, DEB).exists() && it.parentFile?.canWrite() == true && it.canWrite() }
    /** Windows: the program's folder, the one with HXpad.exe */
    private val folder: File? = if (packaged && os == Os.WINDOWS) FolderUpdate.folder(launcher) else null
    /** where the new copy is made whole: on the program's own disk, so that taking its place is a rename */
    private val stage = root?.let { File(it.parentFile, ".hxpad-update") }

    /** a copy put somewhere this user cannot write or one the system's packages own, is the person's to replace */
    override val page get() = PAGE.takeIf { root == null && folder == null }
    override fun published(maxAgeMs: Long): PublishedVersion? = if (packaged || versionUrl != "$RELEASE/desktop-version.json") super.published(maxAgeMs) else null

    /**
     * Each system's package is published when it is ready, and its own file tells of it (tools/desktop_publish.py). The one for
     * all, which older programs read, waits for the last of them; it serves while this system has none of its own.
     */
    override fun read(): PublishedVersion {
        val system = "${when (os) { Os.MAC -> "mac"; Os.WINDOWS -> "windows"; else -> "linux" }}-$arch"
        return try { PublishedVersion.parse(text(versionUrl.removeSuffix(".json") + "-$system.json")) } catch (_: ClientError) { super.read() }
    }
    override fun publishedBridge(): String? = if (packaged || bridgeUrl != br.app.hxpad.core.BridgeVersion.URL) super.publishedBridge() else null

    /** Downloads and checks the published package; gives the new program, ready to take this one's place. Never on the main thread. */
    fun download(progress: (Int) -> Unit): File {
        folder?.let { return FolderUpdate.prepare(it, launcher!!.name, launcher.name, base, "hxpad-desktop-windows-x64.zip", installedCode, progress) }
        val root = root ?: throw IOException("this copy of the program cannot be replaced")
        val stage = stage!!
        clean()
        if (!stage.mkdirs()) throw IOException("no folder could be made beside the program")
        try {
            val name = "hxpad-desktop-${if (os == Os.MAC) "mac" else "linux"}-$arch.tar.gz"
            val file = File(stage, name)
            val want = text("$base/SHA256SUMS.txt").lines().map { it.trim().split(Regex("\\s+\\*?")) }.firstOrNull { it.size == 2 && it[1] == name }?.first()
                ?: throw IOException("no published sum for $name")
            save("$base/$name", file, progress)
            if (!sum(file).equals(want, ignoreCase = true)) throw IOException("the download does not match the published SHA-256")
            val unpacked = File(stage, "new").apply { mkdirs() }
            run(120, "tar", "-xzf", file.path, "-C", unpacked.path)
            file.delete()
            val inside = launcher!!.relativeTo(root).path
            val new = unpacked.walkTopDown().maxDepth(2).firstOrNull { it.isDirectory && File(it, inside).isFile } ?: throw IOException("the package does not hold the program")
            val says = run(60, File(new, inside).path, "--version").trim().lines().last()
            if ((says.substringAfterLast('.').toLongOrNull() ?: 0) <= installedCode) throw IOException("the downloaded program is not a newer one: it says \"$says\"")
            return new
        } catch (e: Exception) { clean(); throw e as? IOException ?: IOException(e) }
    }

    /** Ends the program; false when it may not end now (work on the unit). The window sets it. */
    internal var leave: () -> Boolean = { false }

    /** [new] ([download]) takes this program's place once it has ended, and is opened. */
    fun install(@Suppress("UNUSED_PARAMETER") context: Context, new: File, free: () -> Unit, going: () -> Unit, stopped: () -> Unit, ended: (Boolean) -> Unit) {
        thread(name = "update-install") {
            val swap = try { swap(new, ProcessHandle.current().pid()) } catch (e: IOException) { warn("the new version did not go in", e); free(); ended(true); return@thread }
            going()
            onMain { if (!leave()) { swap.destroy(); free(); stopped() } else free() }
        }
    }

    /** The script that waits for the process [pid] to end and puts [new] in the program's place. */
    internal fun swap(new: File, pid: Long): Process {
        folder?.let { return FolderUpdate.start(new, launcher!!.name, it, if (pid == ProcessHandle.current().pid()) FolderUpdate.mine(launcher) else listOf(pid), emptyList()) }
        val root = root ?: throw IOException("this copy of the program cannot be replaced")
        val open = if (os == Os.MAC) "open -n \"\$dest\"" else "\"\$dest/${launcher!!.relativeTo(root).path}\" > /dev/null 2>&1 < /dev/null &"
        val script = "pid=\$1 new=\$2 dest=\$3 stage=\$4\n" +
            "n=0; while kill -0 \"\$pid\" 2>/dev/null; do sleep 0.2; n=\$((n+1)); [ \$n -lt 600 ] || exit 1; done\n" +
            "mv \"\$dest\" \"\$stage/old\" || exit 1\n" +
            "if mv \"\$new\" \"\$dest\"; then ok=0; else ok=1; mv \"\$stage/old\" \"\$dest\"; fi\n" +
            "[ -e \"\$dest\" ] && rm -rf \"\$stage\"\n$open\nexit \$ok\n"
        return ProcessBuilder("/bin/sh", "-c", script, "sh", "$pid", new.path, root.path, stage!!.path)
            .redirectInput(File("/dev/null")).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { Updates.clean(it.environment(), launcher!!) }.start()
    }

    fun forget(@Suppress("UNUSED_PARAMETER") ended: (Boolean) -> Unit) {}

    /** What an update that was left half way had brought; the old program is never in there while its place is empty. */
    fun clean() { folder?.let(FolderUpdate::clean); stage?.takeIf { root!!.exists() }?.deleteRecursively() }

    private fun sum(f: File): String = MessageDigest.getInstance("SHA-256").let { d ->
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        d.digest().joinToString("") { "%02x".format(it) }
    }

    private fun run(seconds: Long, vararg command: String): String {
        val out = File.createTempFile("hxpad", ".out")
        try {
            val p = ProcessBuilder(*command).redirectErrorStream(true).redirectOutput(out).also { Updates.clean(it.environment(), launcher!!) }.start()
            if (!p.waitFor(seconds, TimeUnit.SECONDS)) { p.destroyForcibly(); throw IOException("${command[0]} did not end") }
            if (p.exitValue() != 0) throw IOException("${command[0]}: ${p.exitValue()} ${out.readText().take(300)}")
            return out.readText()
        } finally { out.delete() }
    }

    companion object {
        internal const val RELEASE = "https://github.com/julianoAffonso/hxpad/releases/download/desktop"
        /** the file the .deb leaves in the program's folder (package/deb.sh), also for whoever runs it as root */
        internal const val DEB = "installed-by-deb"
        internal const val PAGE = "https://github.com/julianoAffonso/hxpad/releases/tag/desktop"
    }
}
