package br.app.hxpad.core

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * A firmware installed through a bridge. The app sends the whole file first and the bridge's computer does the rest with its own
 * cable, so nothing that is written waits on the network: when the app's connection drops the install goes on, and the app
 * comes back to see how it is.
 *
 *     app     FILE       8 random bytes that name this install, the size (8), the SHA-256 (32), the file's name
 *     app     PART       the file's bytes, as many frames as it takes
 *     bridge  STATE      READY once the file is whole and is a firmware for the unit, or FAILED
 *     app     START      1 to write, 0 to only read
 *     app     STOP       give up; obeyed up to the first image's begin (Installer.write decides), and not after it
 *     bridge  STATE      at each step, and while the images go; also the first thing told to an app that connects
 *
 * PING, PONG and CLOSE are as for the unit.
 */
enum class InstallPhase { NONE, READY, REBOOT, UPDATER, WRITE, BACK, CHECKED, INSTALLED, NOT_BACK, FAILED;
    val ended get() = this >= CHECKED
    val busy get() = this in REBOOT..BACK
}

/** What a bridge tells of an install. [kind] is an Installer.Kind's name, or empty; [wrote]: something had been written when it failed. */
class RemoteState(val token: Long, val phase: InstallPhase, val done: Long = 0, val total: Long = 0, val wrote: Boolean = false, val kind: String = "", val message: String = "") {
    fun encode(): ByteArray {
        val said = "$kind\n$message".toByteArray(Charsets.UTF_8).let { if (it.size > 2000) it.copyOf(2000) else it }
        return ByteBuffer.allocate(26 + said.size).putLong(token).put(phase.ordinal.toByte()).putLong(done).putLong(total).put(if (wrote) 1 else 0).put(said).array()
    }

    companion object {
        fun decode(b: ByteArray): RemoteState? {
            if (b.size < 26) return null
            val r = ByteBuffer.wrap(b)
            val token = r.long
            val phase = InstallPhase.entries.getOrNull(r.get().toInt()) ?: return null
            val done = r.long; val total = r.long; val wrote = r.get().toInt() == 1
            val said = String(b, 26, b.size - 26, Charsets.UTF_8)
            return RemoteState(token, phase, done, total, wrote, said.substringBefore('\n'), said.substringAfter('\n'))
        }
    }
}

/** The bridge's side: at most one install, which belongs to the bridge and not to the connection that asked for it. */
class InstallJobs(
    /** where the file waits while it is used */
    private val dir: File,
    private val run: Runner,
) {
    fun interface Runner {
        /** Installs [plan] ([write] false: only reads), as Installer.install does; true when the unit came back on USB. */
        fun install(plan: Installer.Plan, options: Installer.Options, stage: (Installer.Stage) -> Unit, progress: (Installer.Progress) -> Unit, log: (String) -> Unit): Boolean
    }

    private val lock = Object()
    private var state = RemoteState(0, InstallPhase.NONE)
    private var version = 0
    private var plan: Installer.Plan? = null
    private var file: File? = null
    private var stop = false
    private var closing = false

    val running: Boolean get() = synchronized(lock) { state.phase.busy }

    private fun set(s: RemoteState) = synchronized(lock) { state = s; version++; lock.notifyAll() }

    private fun drop() = synchronized(lock) { plan = null; file?.delete(); file = null }

    /** Waits for an install that is writing; one that is not yet writing is given up. */
    fun finish(log: (String) -> Unit) = synchronized(lock) {
        closing = true
        stop = true
        if (state.phase.busy) log("a firmware is being installed: the bridge stops when that is over. Do not turn anything off")
        while (state.phase.busy) lock.wait(1000)
        drop()
    }

    /** One app's connection, already proved. */
    internal fun serve(socket: Socket, input: DataInputStream, out: OutputStream, who: String, pingMs: Long, silenceMs: Int, log: (String) -> Unit, heard: () -> Unit) {
        fun send(type: Int, data: ByteArray = ByteArray(0)) = synchronized(out) { BridgeWire.write(out, type, data) }
        var gone = false
        send(BridgeWire.READY, byteArrayOf(0, 0))
        socket.soTimeout = silenceMs
        heard()
        val teller = thread(name = "hx-install-tell", isDaemon = true) {
            var told = -1
            try {
                while (true) {
                    val now = synchronized(lock) {
                        if (!gone && version == told) lock.wait(pingMs)
                        if (gone) return@thread
                        if (version == told) null else { told = version; state }
                    }
                    if (now == null) send(BridgeWire.PING, ByteArray(8)) else send(BridgeWire.STATE, now.encode())
                }
            } catch (e: IOException) { runCatching { socket.close() } }
        }
        var coming: Coming? = null
        try {
            while (true) {
                val f = BridgeWire.read(input)
                heard()
                when (f.type) {
                    BridgeWire.FILE -> {
                        coming?.drop(); coming = null
                        if (running || f.data.size < 48) continue
                        drop()
                        val b = ByteBuffer.wrap(f.data)
                        val token = b.long; val size = b.long
                        val sum = ByteArray(32).also { b.get(it) }
                        val name = BridgeWire.text(f.data, 48).filter { it >= ' ' && it != '\u007f' }.take(80).ifEmpty { "the firmware" }
                        if (size !in 1..MAX_FILE) { set(RemoteState(token, InstallPhase.FAILED, kind = Installer.Kind.BAD_FILE.name, message = "$size bytes is no firmware")); continue }
                        set(RemoteState(token, InstallPhase.NONE))
                        log("$who sends a firmware: $name, ${size / 1024} KiB")
                        coming = Coming(token, size, sum, name, File.createTempFile("firmware", ".hxf", dir.also { it.mkdirs() }))
                    }
                    BridgeWire.PART -> coming?.let { c ->
                        if (!c.take(f.data)) return@let
                        coming = null
                        // read through away from this thread, which goes on answering the app
                        thread(name = "hx-install-plan", isDaemon = true) { check(c, log) }
                    }
                    BridgeWire.START -> start(f.data.firstOrNull()?.toInt() == 1, who, log)
                    BridgeWire.STOP -> synchronized(lock) { stop = true }
                    BridgeWire.PING -> send(BridgeWire.PONG, f.data)
                    BridgeWire.CLOSE -> return
                }
            }
        } catch (e: IOException) {
            if (running) log("$who left; the install goes on")
        } finally {
            synchronized(lock) { gone = true; lock.notifyAll() }
            coming?.drop()
            synchronized(lock) { if (!state.phase.busy) drop() }        // a file nobody started
            runCatching { socket.close() }
            teller.join(2000)
        }
    }

    /** A file on its way. */
    private class Coming(val token: Long, val size: Long, val sum: ByteArray, val name: String, val file: File) {
        private val out = file.outputStream()
        private val hash = MessageDigest.getInstance("SHA-256")
        private var got = 0L
        val whole: Boolean get() = got == size && MessageDigest.isEqual(hash.digest(), sum)

        /** true when it was the last part */
        fun take(b: ByteArray): Boolean { out.write(b); hash.update(b); got += b.size; if (got >= size) out.close(); return got >= size }
        fun drop() { runCatching { out.close() }; file.delete() }
    }

    private fun check(c: Coming, log: (String) -> Unit) {
        try {
            if (!c.whole) throw IOException("the file did not arrive whole")
            val p = Installer.plan({ c.file.inputStream() }, c.name)
            synchronized(lock) { plan = p; file = c.file; stop = false }
            set(RemoteState(c.token, InstallPhase.READY))
        } catch (e: Exception) {
            c.drop()
            log("${c.name} is refused: ${e.message ?: e}")
            set(RemoteState(c.token, InstallPhase.FAILED, kind = (e as? Installer.InstallException)?.kind?.name ?: Installer.Kind.DAMAGED_FILE.name, message = e.message ?: e.toString()))
        }
    }

    private fun start(write: Boolean, who: String, log: (String) -> Unit) {
        val (token, p) = synchronized(lock) {
            val p = plan
            if (state.phase != InstallPhase.READY || p == null || closing) return
            stop = false
            set(RemoteState(state.token, InstallPhase.REBOOT))
            state.token to p
        }
        log(if (write) "INSTALLING ${p.name}, asked by $who. Do not turn off the unit or this computer, nor pull the cable" else "checking ${p.name} against the unit, asked by $who (nothing is written)")
        // not a daemon: the program does not end under an install
        thread(name = "hx-install", isDaemon = false) {
            var writing = false
            var last = 0L
            val end = try {
                val back = run.install(p, Installer.Options(dryRun = !write, cancelled = { synchronized(lock) { stop } }),
                    stage = { s ->
                        if (s == Installer.Stage.Write && write) synchronized(lock) { writing = true }
                        set(RemoteState(token, when (s) { Installer.Stage.Reboot, Installer.Stage.Dfu -> InstallPhase.REBOOT; Installer.Stage.Updater -> InstallPhase.UPDATER; Installer.Stage.Write -> InstallPhase.WRITE; Installer.Stage.Back -> InstallPhase.BACK }))
                    },
                    progress = { q ->
                        val now = System.nanoTime() / 1_000_000
                        if (now - last >= TELL_MS || q.bytesDone == q.bytesTotal) { last = now; set(RemoteState(token, InstallPhase.WRITE, q.bytesDone, q.bytesTotal)) }
                    }, log = log)
                RemoteState(token, if (!write) InstallPhase.CHECKED else if (back) InstallPhase.INSTALLED else InstallPhase.NOT_BACK)
            } catch (e: Installer.InstallException) {
                RemoteState(token, InstallPhase.FAILED, wrote = e.wrote, kind = e.kind.name, message = e.message.orEmpty())
            } catch (e: Throwable) {
                RemoteState(token, InstallPhase.FAILED, wrote = writing, message = e.message ?: e.toString())
            }
            drop()
            log(when (end.phase) {
                InstallPhase.CHECKED -> "checked: the unit can take it. Nothing was written; turn the unit off and on"
                InstallPhase.INSTALLED -> "installed: the unit is back"
                InstallPhase.NOT_BACK -> "installed, but the unit did not come back on USB: turn it off and on"
                else -> "the install stopped: ${end.message}. " + if (end.wrote) "The firmware is half written: turn the unit off, hold PAGE > while turning it on, and install again" else "Nothing was written: turn the unit off and on"
            })
            set(end)
        }
    }

    companion object {
        const val MAX_FILE = 256L shl 20
        private const val TELL_MS = 200L
    }
}

/** The app's side: sends a file, has it checked or installed, and stays with it through dropped connections. */
class RemoteInstall(
    private val host: String, private val port: Int, private val code: PairingCode, private val name: String,
    private val connectMs: Int = 4000, private val pingMs: Long = BridgeWire.PING_MS, private val silenceMs: Int = BridgeWire.SILENCE_MS,
    /** how long it looks for the bridge again when the connection drops during the install, and how often */
    private val seekMs: Long = 15 * 60_000L, private val againMs: Long = 2000,
) {
    /** The connection dropped after the bridge had begun, and the bridge was not found again: the install went on without this device. */
    class LostSight(message: String) : IOException(message)

    private inner class Line : AutoCloseable {
        private val paired = Paired(host, port, code, name, connectMs, silenceMs, BridgeWire.VERSION_INSTALL)
        private val lock = Object()
        private var states = ArrayDeque<RemoteState>()
        private var failed: IOException? = null
        private var closed = false

        init {
            thread(name = "hx-install-in", isDaemon = true) {
                try {
                    while (true) {
                        val f = BridgeWire.read(paired.input)
                        when (f.type) {
                            BridgeWire.STATE -> RemoteState.decode(f.data)?.let { s -> synchronized(lock) { states += s; lock.notifyAll() } }
                            BridgeWire.PING -> send(BridgeWire.PONG, f.data)
                            BridgeWire.CLOSE -> throw IOException("the bridge closed the connection")
                        }
                    }
                } catch (e: IOException) { synchronized(lock) { failed = e; lock.notifyAll() }; runCatching { paired.socket.close() } }
            }
            thread(name = "hx-install-ping", isDaemon = true) {
                try { while (synchronized(lock) { !closed && failed == null }) { Thread.sleep(pingMs); send(BridgeWire.PING, ByteArray(8)) } } catch (e: IOException) { }
            }
        }

        fun send(type: Int, data: ByteArray = ByteArray(0)) = synchronized(paired.out) { BridgeWire.write(paired.out, type, data) }

        /** the next state told, null after [ms] of none */
        fun next(ms: Long): RemoteState? = synchronized(lock) {
            if (states.isEmpty() && failed == null) lock.wait(ms)
            states.removeFirstOrNull() ?: failed?.let { throw it }
        }

        override fun close() { synchronized(lock) { closed = true }; runCatching { send(BridgeWire.CLOSE) }; runCatching { paired.socket.close() } }
    }

    /**
     * The whole of it; returns how it ended. [open] gives the file, twice. [sent] tells the share of the file the bridge has, and
     * [told] each state after that. An IOException means nothing was started, but for [LostSight].
     */
    fun run(open: () -> InputStream, fileName: String, write: Boolean, cancelled: () -> Boolean, sent: (Float) -> Unit, told: (RemoteState) -> Unit): RemoteState {
        val hash = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(PART)
        var size = 0L
        open().use { while (true) { val n = it.read(buf); if (n < 0) break; hash.update(buf, 0, n); size += n } }
        val token = SecureRandom().nextLong()
        var line = Line()
        try {
            line.send(BridgeWire.FILE, ByteBuffer.allocate(48).putLong(token).putLong(size).put(hash.digest()).array() + fileName.take(80).toByteArray(Charsets.UTF_8))
            var at = 0L
            open().use {
                while (true) {
                    if (cancelled()) throw Installer.InstallException(Installer.Kind.CANCELLED, Installer.Step.STOPPED, "cancelled")
                    val n = it.read(buf); if (n < 0) break
                    line.send(BridgeWire.PART, buf.copyOf(n)); at += n; sent(at / size.toFloat())
                }
            }
            var started = false
            var stopped = false
            var seen: RemoteState? = null
            var lostAt = 0L
            while (true) {
                if (cancelled() && !stopped) {
                    if (!started) throw Installer.InstallException(Installer.Kind.CANCELLED, Installer.Step.STOPPED, "cancelled")
                    stopped = runCatching { line.send(BridgeWire.STOP) }.isSuccess
                }
                val s = try { line.next(200) } catch (e: IOException) {
                    if (!started) throw e
                    line.close()
                    if (lostAt == 0L) lostAt = System.nanoTime()
                    while (true) {
                        // a user who gives up here is given one more try, for the bridge to hear of it (the STOP goes again, below), and
                        // is then let go. Not once images are being written: that goes to its end, and the user is to see it
                        val leaving = cancelled() && (seen?.phase ?: InstallPhase.NONE) < InstallPhase.WRITE
                        if ((System.nanoTime() - lostAt) / 1_000_000 > seekMs) throw LostSight(e.message.orEmpty())
                        Thread.sleep(againMs)
                        line = try { Line() } catch (again: BridgeException) { if (leaving) throw LostSight(again.message.orEmpty()); continue }
                        break
                    }
                    stopped = false             // the one sent may have gone with the connection
                    continue
                } ?: continue
                if (s.token != token) {
                    // before the file is known the bridge may still tell of an earlier install; after a drop it means another took its place
                    if (started) throw LostSight("the bridge knows nothing of this install any more")
                    continue
                }
                lostAt = 0L
                if (s.phase == InstallPhase.READY && !started) { line.send(BridgeWire.START, byteArrayOf(if (write) 1 else 0)); started = true; continue }
                if (s.phase == InstallPhase.NONE || s.phase == InstallPhase.READY) {
                    // told again after a drop: the START never arrived, and the bridge has thrown the file away
                    if (started && seen == null && s.phase == InstallPhase.READY) throw IOException("the connection dropped before the install began")
                    continue
                }
                seen = s
                told(s)
                if (s.phase.ended) return s
            }
        } finally { line.close() }
    }

    private companion object { const val PART = 32 * 1024 }
}
