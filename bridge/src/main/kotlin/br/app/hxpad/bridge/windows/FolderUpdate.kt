package br.app.hxpad.bridge.windows

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * The self-update of a program that is a folder with a launcher in it, as jpackage makes one on Windows; the Bridge's and HXpad's.
 * A running program's folder cannot be moved there, so the new copy does it: it is downloaded, checked against the published
 * SHA-256, unpacked beside the program and asked its version; then it is started with [SWAP], waits for the old one to end, copies
 * itself whole beside the program, moves the old folder aside and that copy into its place, and starts it. So there is a whole
 * program in the place at every moment but the one between two renames. When the second fails the old folder goes back.
 *
 * All of it is plain files and processes, tried on any system. Not tried on a Windows PC.
 */
object FolderUpdate {
    const val SWAP = "--swap"
    private const val END_MS = 120_000L
    private const val MOVE_MS = 30_000L
    private const val LEFT_MS = 3_600_000L

    /** The program's folder, when it is a package this user may replace; else null, and the page that says how is opened. */
    fun folder(launcher: File?): File? = launcher?.parentFile?.takeIf { File(it, "app").isDirectory && File(it, "runtime").isDirectory && it.canWrite() && it.parentFile?.canWrite() == true }

    /** where the new copy is made: on the program's own disk, beside it */
    fun stage(dest: File) = File(dest.parentFile, ".${dest.name}-update")

    /**
     * Downloads [asset] from [base], checks it and unpacks it; gives the new program's folder. [says] asks a launcher its
     * version, which is to be newer than [installed]. Throws, leaving nothing behind, for anything else.
     */
    fun prepare(dest: File, launcher: String, asks: String, base: String, asset: String, installed: Long, progress: (Int) -> Unit = {}, says: (File) -> String = ::version): File {
        val stage = stage(dest)
        stage.deleteRecursively()
        if (!stage.mkdirs()) throw IOException("no folder could be made beside the program")
        try {
            val want = get("$base/SHA256SUMS.txt").use { String(it.readNBytes(1 shl 20), Charsets.UTF_8) }.lines()
                .map { it.trim().split(Regex("\\s+\\*?")) }.firstOrNull { it.size == 2 && it[1] == asset }?.first() ?: throw IOException("no published sum for $asset")
            val zip = File(stage, asset)
            val sum = MessageDigest.getInstance("SHA-256")
            val c = connection("$base/$asset")
            if (c.responseCode != 200) throw IOException("$asset: ${c.responseCode}")
            val whole = c.contentLengthLong
            c.inputStream.use { from ->
                zip.outputStream().use { to ->
                    val buf = ByteArray(1 shl 16); var done = 0L
                    while (true) {
                        val n = from.read(buf); if (n < 0) break
                        to.write(buf, 0, n); sum.update(buf, 0, n); done += n
                        if (whole > 0) progress((done * 100 / whole).toInt())
                    }
                }
            }
            if (!sum.digest().joinToString("") { "%02x".format(it) }.equals(want, ignoreCase = true)) throw IOException("the download does not match the published SHA-256")
            val unpacked = File(stage, "new")
            unzip(zip, unpacked)
            zip.delete()
            val new = unpacked.walkTopDown().maxDepth(3).firstOrNull { it.isDirectory && File(it, launcher).isFile } ?: throw IOException("the package does not hold the program")
            // whatever else the person put in the program's folder would go away with the old one
            val extra = dest.list().orEmpty().filter { !File(new, it).exists() }
            if (extra.isNotEmpty()) throw IOException("the program's folder holds more than the program (${extra.first()}): replace it by hand")
            val said = says(File(new, asks))
            if ((said.trim().substringAfterLast('.').toLongOrNull() ?: 0) <= installed) throw IOException("the downloaded program is not a newer one: it says \"$said\"")
            return new
        } catch (e: Exception) { stage.deleteRecursively(); throw e as? IOException ?: IOException(e) }
    }

    fun unzip(zip: File, into: File) {
        into.mkdirs()
        val root = into.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val to = File(into, e.name)
                if (!to.canonicalPath.startsWith(root)) throw IOException("the package names a place outside itself")
                if (e.isDirectory) to.mkdirs() else { to.parentFile.mkdirs(); to.outputStream().use { z.copyTo(it) } }
            }
        }
    }

    private fun version(launcher: File): String {
        val out = File.createTempFile("hxpad", ".out")
        try {
            val p = ProcessBuilder(launcher.path, "--version").redirectErrorStream(true).redirectOutput(out).start()
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); throw IOException("the new program did not answer") }
            return out.readText().trim().lines().last()
        } finally { out.delete() }
    }

    private fun connection(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 60000 }
    private fun get(url: String) = connection(url).let { if (it.responseCode != 200) throw IOException("$url: ${it.responseCode}") else it.inputStream }

    /** This process, and the launcher that started it when that is the same program's (some launchers are two processes). */
    fun mine(launcher: File, me: ProcessHandle = ProcessHandle.current()): List<Long> = listOf(me.pid()) + listOfNotNull(
        me.parent().orElse(null)?.takeIf { p -> p.info().command().map { File(it).name.equals(launcher.name, ignoreCase = true) }.orElse(false) }?.pid())

    /** Starts the new copy at [new] to take [dest]'s place once the processes [pids] have ended, and to start it with [args]. */
    fun start(new: File, launcher: String, dest: File, pids: List<Long>, args: List<String>): Process =
        ProcessBuilder(listOf(File(new, launcher).path, SWAP, pids.joinToString(","), new.path, dest.path, launcher) + args)
            // not from inside a folder that is to be moved
            .directory(dest.parentFile).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { b -> b.environment().keys.removeAll { it.startsWith("_JPACKAGE") } }.start()

    private fun open(command: List<String>, at: File) {
        ProcessBuilder(command).directory(at).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { b -> b.environment().keys.removeAll { it.startsWith("_JPACKAGE") } }.start()
    }

    /** The new copy's part: `--swap PIDS NEW DEST LAUNCHER ARGS...`. Returns the exit code. */
    fun helper(args: List<String>, endMs: Long = END_MS, run: (List<String>, File) -> Unit = ::open): Int {
        if (args.size < 5 || args[0] != SWAP) return 2
        val pids = args[1].split(',').mapNotNull { it.toLongOrNull() }
        val new = File(args[2]); val dest = File(args[3]); val launcher = args[4]
        // only what [prepare] made may move, and only over a package
        if (!new.canonicalPath.startsWith(stage(dest).canonicalPath + File.separator) || !File(new, launcher).isFile || !File(dest, launcher).isFile) return 2
        val end = System.currentTimeMillis() + endMs
        for (pid in pids) {
            val p = ProcessHandle.of(pid).orElse(null) ?: continue
            try { p.onExit().get(maxOf(1, end - System.currentTimeMillis()), TimeUnit.MILLISECONDS) } catch (e: java.util.concurrent.TimeoutException) { return 1 }
        }
        val done = swap(dest, new)
        if (File(dest, launcher).isFile) run(listOf(File(dest, launcher).path) + args.drop(5), dest.parentFile)
        return if (done) 0 else 1
    }

    /**
     * [new] is copied whole beside [dest] (it runs this, and Windows moves no running file), and then takes its place by a rename,
     * the old folder kept aside. False: the old one is where it was.
     */
    fun swap(dest: File, new: File, moveMs: Long = MOVE_MS, copy: (File, File) -> Unit = ::copyWhole): Boolean {
        val old = File(stage(dest), "old"); val whole = File(stage(dest), "whole")
        try { whole.deleteRecursively(); copy(new, whole) } catch (e: Exception) { whole.deleteRecursively(); return false }
        if (!move(dest, old, moveMs)) return false
        if (move(whole, dest, moveMs)) return true
        move(old, dest, moveMs)
        return false
    }

    /** An antivirus may still be reading what has just ended, or what was just written: tried for [ms]. */
    private fun move(from: File, to: File, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (!from.renameTo(to)) {
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(500)
        }
        return true
    }

    /** On the disk, not only in the system's memory: a rename may outlive a loss of power that what it names does not. */
    private fun copyWhole(from: File, to: File) {
        if (!from.copyRecursively(to)) throw IOException("not copied")
        for (f in to.walkTopDown().filter { it.isFile }) FileChannel.open(f.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
    }

    /**
     * What an update left beside the program: gone once the swap was made, or when it is long abandoned. The old program is kept
     * for as long as the one in its place is not whole.
     */
    fun clean(dest: File, now: Long = System.currentTimeMillis()) {
        val stage = stage(dest)
        if (!dest.isDirectory || !stage.isDirectory) return
        if (if (File(stage, "old").exists()) whole(dest) else now - stage.lastModified() > LEFT_MS) stage.deleteRecursively()
    }

    /** Whether [dest] has every file of the new program that is still beside it; with none left, whether it is a program at all. */
    private fun whole(dest: File): Boolean {
        fun program(f: File) = File(f, "app").isDirectory && File(f, "runtime").isDirectory
        val new = File(stage(dest), "new").walkTopDown().maxDepth(3).firstOrNull(::program)
        return program(dest) && (new == null || new.walkTopDown().filter { it.isFile }.all { f -> File(dest, f.relativeTo(new).path).let { it.isFile && it.length() == f.length() } })
    }

    /** [clean] for a while, for the new copy may still be ending. */
    fun cleanLater(dest: File) {
        kotlin.concurrent.thread(name = "hx-update-clean", isDaemon = true) { repeat(12) { runCatching { clean(dest) }; if (!stage(dest).exists()) return@thread; Thread.sleep(5000) } }
    }
}
