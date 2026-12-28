package br.app.hxpad.desktop

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * One program at a time for each user, on a system that starts another copy for every launch and every link (a Mac does neither,
 * and does not use this). The first holds a lock on a file in [folder], the user's own, and listens on this computer's loopback;
 * where, and the secret that must come with a message, are in a file beside it. A later copy hands its message over and ends.
 * A message is "show" or a hxpad: link, and nothing else is taken.
 */
class Single(
    private val folder: File,
    /** what a later copy hears: [WINDOW], or [TERMINAL] from one that has no window to show */
    private val answer: String = WINDOW,
    /** run by a later copy before it hands its message over: where the system lets only the one in front give the screen away (Windows), it does so here */
    private val beforeSend: () -> Unit = {},
) : Closeable {
    private var lock: FileLock? = null
    private var server: ServerSocket? = null
    /** what the program that runs said to [claim]'s message */
    var toldBy: String? = null
        private set
    private var take: ((String?) -> Unit)? = null
    private val waiting = ArrayList<String>()      // messages that came before anyone listened
    private val at = File(folder, "single.at")

    /**
     * True when this is the program that runs; false when another has [message] and this one is to end. While another holds the lock
     * and does not answer (it is starting, or ending), this goes on trying for [patience] milliseconds, and takes its place when it
     * goes; after that, false all the same: two programs never ask the unit for itself.
     */
    fun claim(message: String, patience: Long = 10_000): Boolean {
        folder.mkdirs()
        val end = System.nanoTime() + patience * 1_000_000
        while (true) {
            if (locked()) {
                listenOn()
                if (message != SHOW) got(message)      // a link this program was started with
                return true
            }
            if (send(message)) return false
            if (System.nanoTime() >= end) { System.err.println("hxpad: HXpad is running and does not answer"); return false }
            Thread.sleep(100)
        }
    }

    /** [claim] without a message, for a program with no window: false at once when another one runs. */
    fun alone(): Boolean { folder.mkdirs(); return locked().also { if (it) listenOn() } }

    /** What arrives, on a thread of this class's: null to show the window, or a hxpad: link. What came before is given at once. */
    @Synchronized fun listen(take: (link: String?) -> Unit) {
        this.take = take
        waiting.forEach { take(it.takeIf { m -> m != SHOW }) }
        waiting.clear()
    }

    /** Stops answering. The lock stays until the process ends, which may still have the unit. */
    override fun close() {
        server?.let { runCatching { it.close() }; at.delete() }
        server = null
    }

    /** as the end of the process: for a program that has let the unit go */
    internal fun release() { close(); lock?.let { runCatching { it.channel().close() } }; lock = null }

    private fun locked(): Boolean {
        val file = RandomAccessFile(File(folder, "single.lock"), "rw")
        val got = try { file.channel.tryLock() } catch (e: OverlappingFileLockException) { null }
        if (got == null) file.close() else lock = got
        return got != null
    }

    // the program starts whatever happens here: at worst a later copy does not reach it
    private fun listenOn() {
        runCatching(::open).onFailure { System.err.println("hxpad: a later launch will not reach this one ($it)") }
    }

    private fun open() {
        at.delete()
        val socket = ServerSocket().apply { bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)) }
        server = socket
        val secret = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val next = Files.createTempFile(folder.toPath(), "single", ".new").toFile()      // made for the user's eyes alone
        next.writeText("${socket.localPort}\n$secret\n")
        kotlin.concurrent.thread(name = "single", isDaemon = true) {
            while (!socket.isClosed) {
                val from = try { socket.accept() } catch (e: IOException) { continue }
                runCatching { from.use { answer(it, secret) } }
            }
        }
        put(next)
    }

    /** [next] takes the place of [at]. Windows refuses while a later copy is reading it, which is over in a moment: tried for two seconds. */
    private fun put(next: File) {
        val end = System.nanoTime() + 2_000_000_000
        while (true) {
            try { Files.move(next.toPath(), at.toPath(), StandardCopyOption.REPLACE_EXISTING); return } catch (e: IOException) {
                if (System.nanoTime() >= end) { next.delete(); throw e }
                Thread.sleep(50)
            }
        }
    }

    private fun answer(from: Socket, secret: String) {
        val lines = read(from, 2) ?: return
        if (!MessageDigest.isEqual(lines[0].toByteArray(), secret.toByteArray()) || !accepted(lines[1])) return
        from.getOutputStream().write("$answer\n".toByteArray())
        got(lines[1])
    }

    @Synchronized private fun got(message: String) {
        val take = take
        if (take == null) { if (waiting.size < 8) waiting += message } else take(message.takeIf { it != SHOW })
    }

    private fun send(message: String): Boolean = runCatching {
        val (port, secret) = at.readText().lines()
        Socket().use { to ->
            to.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port.toInt()), 1000)
            runCatching(beforeSend)
            to.getOutputStream().write("$secret\n$message\n".toByteArray())
            toldBy = read(to, 1)?.first()
            toldBy == WINDOW || toldBy == TERMINAL
        }
    }.getOrDefault(false)

    /** [count] lines, all of them within two seconds and [MOST] bytes; else null. */
    private fun read(from: Socket, count: Int): List<String>? {
        val end = System.nanoTime() + 2_000_000_000
        val bytes = java.io.ByteArrayOutputStream()
        var lines = 0
        while (lines < count) {
            from.soTimeout = ((end - System.nanoTime()) / 1_000_000).toInt().takeIf { it > 0 } ?: return null
            val b = from.getInputStream().read()
            if (b < 0 || bytes.size() >= MOST) return null
            bytes.write(b)
            if (b == '\n'.code) lines++
        }
        return bytes.toString(Charsets.UTF_8).split('\n').take(count)
    }

    companion object {
        const val SHOW = "show"
        const val WINDOW = "ok"
        const val TERMINAL = "terminal"
        private const val MOST = 8192

        /** What a launch with these arguments tells the program that runs: the hxpad: link among them, else to show itself. */
        fun message(args: Array<String>): String = args.firstOrNull { it != SHOW && accepted(it) } ?: SHOW

        internal fun accepted(message: String) = message == SHOW ||
            message.startsWith("hxpad:") && message.length <= 4096 && message.none { it.isISOControl() }
    }
}
