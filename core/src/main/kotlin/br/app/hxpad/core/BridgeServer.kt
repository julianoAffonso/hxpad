package br.app.hxpad.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * What a bridge's own screen is told, as it happens. Called from the server's threads, in the order things happen: whoever
 * listens must hand the news on and return.
 */
interface BridgeServerListener {
    /** an app was let in and has what it came for (its name and address), or has left (null) */
    fun device(who: String?) {}
    /** the unit was asked for by an app that proved the code: null when it opened, else why it did not */
    fun unit(failure: Exception?) {}
}

/** How the bridge puts its newer version in its own place when an app asks. [put] does it and says why not, or null; [leave] ends this one. */
class BridgeUpdater(val put: () -> String?, val leave: () -> Unit)

/**
 * The bridge's side of Bridge.kt: serves a Link to one app at a time. The link is opened when an app has proved the pairing
 * code and closed when it leaves, so the unit may be plugged in, pulled and plugged again while the bridge runs.
 *
 * The link is read on one thread and written on another, as the cable's is on Android.
 */
class BridgeServer(
    private val code: PairingCode,
    /** opens the unit; what it throws is told to the app as "no unit" */
    private val open: () -> Link,
    private val log: (String) -> Unit = {},
    private val pingMs: Long = BridgeWire.PING_MS,
    private val silenceMs: Int = BridgeWire.SILENCE_MS,
    private val handshakeMs: Int = 5000,
    /** how long a read of the unit waits before the thread looks at what else is due */
    private val pollMs: Int = 100,
    /** installs a firmware an app sends; null on a bridge that does not */
    private val installs: InstallJobs? = null,
    /** how long a connection has, from the moment it is taken, to prove the code; [handshakeMs] is only for one read of it */
    private val proofMs: Long = 10_000,
    private val listener: BridgeServerListener = object : BridgeServerListener {},
    /** told to the app, which says when a newer one is out; empty: not told */
    private val version: String = "",
    /** the protocol it speaks; another than this one's own is for tests, of an app and a bridge that are too far apart */
    private val speaks: Int = BridgeWire.VERSION,
    /** null on a bridge that cannot replace itself */
    private val updater: BridgeUpdater? = null,
) : AutoCloseable {
    private val identity = BridgeTls.server()
    private val random = SecureRandom()
    private val sockets = ArrayList<SSLServerSocket>()
    private val unproved = AtomicInteger()
    private val lock = Object()
    private var current: Client? = null
    @Volatile private var closing = false
    /** closes the connections that take longer than [proofMs]: a read's own limit starts again with every byte that comes */
    private val late = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-bridge-late").apply { isDaemon = true } }

    /** Listens on each address; port 0 takes a free one. The port it got. */
    fun listen(addresses: List<InetAddress>, port: Int): Int {
        var got = port
        for (a in addresses) {
            val s = identity.context.serverSocketFactory.createServerSocket(got, 8, a) as SSLServerSocket
            s.enabledProtocols = BridgeTls.restrict(s.enabledProtocols, s.supportedProtocols)
            got = s.localPort
            synchronized(sockets) { sockets += s }
            thread(name = "hx-bridge-accept", isDaemon = true) { accept(s) }
        }
        installs?.sweep()               // only once the port is this bridge's
        return got
    }

    private fun accept(server: SSLServerSocket) {
        while (!closing) {
            val socket = try { server.accept() as SSLSocket } catch (e: IOException) {
                if (closing || server.isClosed) return
                // too many files open, say: the next try would fail the same way at once, over and over
                Thread.sleep(ACCEPT_AGAIN_MS)
                continue
            }
            // the TLS handshake and the proof happen on the connection's own thread: somebody who connects and says nothing
            // holds up nobody, and only so many of them at a time
            if (unproved.incrementAndGet() > MAX_UNPROVED) { unproved.decrementAndGet(); runCatching { socket.close() }; continue }
            thread(name = "hx-bridge-client", isDaemon = true) { serve(socket) }
        }
    }

    private fun serve(socket: SSLSocket) {
        val from = socket.inetAddress.hostAddress
        var counted = true
        var asked = false
        val limit = try { late.schedule({ runCatching { socket.close() } }, proofMs, TimeUnit.MILLISECONDS) } catch (e: RejectedExecutionException) { null }      // the bridge is being stopped
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = handshakeMs
            socket.startHandshake()
            val out = socket.outputStream
            val input = DataInputStream(BufferedInputStream(socket.inputStream))
            val hello = BridgeWire.read(input, BridgeWire.MAX_UNPROVED)
            if (hello.type != BridgeWire.HELLO || hello.data.size < 1 + BridgeWire.NONCE) return
            val install = hello.data[0].toInt() == BridgeWire.VERSION_INSTALL && installs != null
            val update = hello.data[0].toInt() == BridgeWire.VERSION_UPDATE && updater != null
            if (hello.data[0].toInt() != speaks && !install && !update) {
                log("refused $from: it speaks version ${hello.data[0]}, this bridge version $speaks")
                return refuse(out, BridgeWire.NO_VERSION, BridgeWire.versionSaid(speaks))
            }
            val theirs = hello.data.copyOfRange(1, 1 + BridgeWire.NONCE)
            val name = BridgeWire.text(hello.data, 1 + BridgeWire.NONCE).filter { it >= ' ' && it != '\u007f' }.take(40).ifEmpty { "a device" }
            val mine = ByteArray(BridgeWire.NONCE).also { random.nextBytes(it) }
            BridgeWire.write(out, BridgeWire.CHALLENGE, byteArrayOf(speaks.toByte()) + mine + code.proof(true, theirs, mine, identity.fingerprint))
            asked = true
            val proof = BridgeWire.read(input, BridgeWire.MAX_UNPROVED)
            asked = false
            if (proof.type != BridgeWire.PROOF || !PairingCode.same(proof.data, code.proof(false, theirs, mine, identity.fingerprint))) {
                log("refused $from: wrong pairing code")
                return refuse(out, BridgeWire.NO_CODE, "the pairing code is not this bridge's")
            }
            if (limit?.cancel(false) != true) return            // too late: the socket is closed, or about to be
            unproved.decrementAndGet()
            counted = false
            val client = Client(socket, input, out, "$name ($from)")
            val busy = take(client)
            if (busy === client) return         // the bridge is being stopped
            if (busy != null) {
                log("refused ${client.who}: ${busy.who} is connected")
                return refuse(out, BridgeWire.NO_BUSY, "another device is using the bridge: ${busy.who}")
            }
            try {
                if (install) { announce(client); installs!!.serve(socket, input, out, client.who, pingMs, silenceMs, log) { client.heard() } }
                else if (installs?.running == true) {
                    log("refused ${client.who}: a firmware is being installed")
                    refuse(out, BridgeWire.NO_BUSY, "a firmware is being installed in the unit")
                } else if (update) client.update(updater!!)
                else client.run()
            } finally { release(client) }
        } catch (e: IOException) {
            // it went away, or was never a bridge's client: nothing to tell, but for one that saw this bridge's proof and left,
            // which is what the app does when the code it holds is another
            if (asked) log("refused $from: it left without proving the pairing code (a wrong code in the app?)")
        } finally {
            limit?.cancel(false)
            if (counted) unproved.decrementAndGet()
            runCatching { socket.close() }
        }
    }

    private fun refuse(out: OutputStream, why: Int, said: String) = BridgeWire.write(out, BridgeWire.REFUSED, byteArrayOf(why.toByte()) + said.toByteArray(Charsets.UTF_8))

    /** The bridge for this client, or the client that has it. One that has been silent past its PINGs is taken for gone. */
    private fun take(client: Client): Client? = synchronized(lock) {
        if (closing) return client
        val now = current
        if (now != null && now.silentMs() > 2 * pingMs + 500) {
            log("${now.who} went silent; ${client.who} takes its place")
            now.drop()
            val end = System.currentTimeMillis() + 3000
            while (current === now && System.currentTimeMillis() < end) lock.wait(100)
        }
        current?.let { return it }
        current = client
        null
    }

    /** Tells the listener who is in, unless it has been sent away meanwhile. Under the lock, so arrivals and leavings stay in order. */
    private fun announce(client: Client) = synchronized(lock) {
        if (current === client) { client.announced = true; listener.device(client.who) }
    }

    private fun release(client: Client) = synchronized(lock) {
        if (current === client) {
            current = null
            if (client.announced) listener.device(null)
        }
        lock.notifyAll()
    }

    /** whether a firmware is being installed */
    val installing: Boolean get() = installs?.running == true

    /**
     * Sends the connected app away, for the bridge's own screen; the bridge goes on listening. False when nobody is connected,
     * or a firmware is being installed (that connection is how the app follows it).
     */
    fun disconnect(): Boolean {
        val now = synchronized(lock) { current } ?: return false
        if (installing) return false
        now.leave("disconnected at the bridge", "was disconnected at the bridge")
        return true
    }

    /** Asked before a stop that must not cut an install: from here on none begins. False, and nothing changes, while one is running. */
    fun holdInstalls(): Boolean = installs?.hold() ?: true

    /** After [holdInstalls], when the stop is not to be after all. */
    fun allowInstalls() { installs?.allow() }

    /** Stops listening and sends the connected app away. */
    override fun close() {
        closing = true
        installs?.finish(log)           // an install that is writing is seen to its end first
        synchronized(sockets) { sockets.forEach { runCatching { it.close() } }; sockets.clear() }
        late.shutdownNow()
        synchronized(lock) {
            val now = current ?: return
            now.leave("the bridge was stopped")
            val end = System.currentTimeMillis() + 3000
            while (current === now && System.currentTimeMillis() < end) lock.wait(100)
        }
    }

    /** The connection cut with no word, as a Wi-Fi that goes does: for tests. */
    fun cut() { synchronized(lock) { current }?.drop() }

    /** who is connected, for the bridge's own screen; null when nobody is */
    val connected: String? get() = synchronized(lock) { current?.who }

    private inner class Client(private val socket: SSLSocket, private val input: DataInputStream, private val out: OutputStream, val who: String) {
        @Volatile private var done = false
        /** why this end put the client out, for the log; null when it left by itself */
        @Volatile private var putOut: String? = null
        var announced = false
        @Volatile private var lastSent = System.nanoTime()
        @Volatile private var lastHeard = System.nanoTime()
        private val frames = java.util.concurrent.atomic.AtomicLong()
        private var pings = 0
        private var rttSum = 0L
        private var rttMax = 0L

        fun heard() { lastHeard = System.nanoTime() }
        fun silentMs() = (System.nanoTime() - lastHeard) / 1_000_000

        private fun send(type: Int, data: ByteArray = ByteArray(0)) {
            synchronized(out) { BridgeWire.write(out, type, data) }
            lastSent = System.nanoTime()
        }

        fun drop() { done = true; runCatching { socket.close() } }

        fun leave(why: String, note: String? = null) { putOut = note; runCatching { send(BridgeWire.CLOSE, why.toByteArray(Charsets.UTF_8)) }; drop() }

        /** The app asked for the newer version: it is told how that ended before this bridge closes. */
        fun update(by: BridgeUpdater) {
            log("$who asked for the bridge's update")
            send(BridgeWire.READY, byteArrayOf(0, 0))
            announce(this)
            var why: String? = "it did not end"
            val work = thread(name = "hx-bridge-newer", isDaemon = true) { why = try { by.put() } catch (e: Exception) { e.message ?: e.toString() } }
            try {
                // the app may be gone (a phone in a pocket): what was begun goes to its end all the same
                while (work.isAlive) { heard(); runCatching { send(BridgeWire.PING, ByteArray(8)) }; work.join(pingMs) }
                runCatching { send(BridgeWire.UPDATED, byteArrayOf(if (why == null) 1 else 0) + why.orEmpty().toByteArray(Charsets.UTF_8)) }
            } finally {
                log(if (why == null) "updated: this bridge closes and the new one opens" else "not updated: $why")
                if (why == null) by.leave()
            }
        }

        fun run() {
            // a unit that is itself another remote control's is not given on: two devices would serve each other for ever
            val link = try { open().also { if (it.overNetwork) { it.close(); throw ProtocolException("no HX Stomp on USB: that one is over the network") } } } catch (e: Exception) {
                log("refused $who: ${e.message ?: e}")
                listener.unit(e)
                return refuse(out, BridgeWire.NO_UNIT, e.message ?: e.toString())
            }
            val started = System.currentTimeMillis()
            var ended = "left"
            var pump: Thread? = null
            val waker = Waker(link)         // the side with the cable wakes a unit that stopped: the app's heartbeats find it
            try {
                send(BridgeWire.READY, byteArrayOf((link.mtu shr 8).toByte(), link.mtu.toByte()))
                if (version.isNotEmpty()) send(BridgeWire.ABOUT, (if (updater != null) "$version\nupdate" else version).toByteArray(Charsets.UTF_8))
                socket.soTimeout = silenceMs
                lastHeard = System.nanoTime()
                log("connected: $who")
                listener.unit(null)
                announce(this)
                // every IN transfer, on its way the moment it comes
                pump = thread(name = "hx-bridge-in", isDaemon = true) {
                    try {
                        while (!done) {
                            val b = try { link.read(pollMs) } catch (e: Exception) {
                                if (!done) { ended = "the unit went away (${e.message ?: e})"; runCatching { send(BridgeWire.GONE, "the unit left the bridge's USB (${e.message ?: e})".toByteArray(Charsets.UTF_8)) } }
                                break
                            }
                            if (b.isNotEmpty()) { send(BridgeWire.IN, b); frames.incrementAndGet() }
                            if ((System.nanoTime() - lastSent) / 1_000_000 >= pingMs) send(BridgeWire.PING, ByteBuffer.allocate(8).putLong(System.nanoTime()).array())
                        }
                    } catch (e: IOException) {
                        // the app's side is gone: the reader below says so
                    } finally {
                        done = true
                        runCatching { socket.close() }      // wakes the reader
                    }
                }
                while (true) {
                    val f = BridgeWire.read(input)
                    lastHeard = System.nanoTime()
                    when (f.type) {
                        BridgeWire.OUT -> try { waker.watching { link.write(f.data) }; frames.incrementAndGet() } catch (e: Exception) {
                            if (!done) { ended = "the unit went away (${e.message ?: e})"; runCatching { send(BridgeWire.GONE, "the unit left the bridge's USB (${e.message ?: e})".toByteArray(Charsets.UTF_8)) } }
                            break
                        }
                        BridgeWire.PING -> send(BridgeWire.PONG, f.data)
                        BridgeWire.PONG -> if (f.data.size == 8) {
                            val rtt = (System.nanoTime() - ByteBuffer.wrap(f.data).long) / 1000
                            pings++; rttSum += rtt; if (rtt > rttMax) rttMax = rtt
                        }
                        BridgeWire.CLOSE -> break
                    }
                }
            } catch (e: SocketTimeoutException) {
                ended = "went silent for ${silenceMs / 1000} s"
            } catch (e: IOException) {
                if (ended == "left") ended = if (closing) "the bridge was stopped" else "the connection dropped"
            } finally {
                done = true
                runCatching { socket.close() }
                pump?.join(pollMs + 6000L)      // the unit is closed only once nothing reads it
                runCatching { link.close() }
                val rtt = if (pings > 0) ", there and back in %.1f ms on average, %.1f ms at worst".format(java.util.Locale.ROOT, rttSum / pings / 1000.0, rttMax / 1000.0) else ""
                log("disconnected: $who ${putOut ?: ended} after ${(System.currentTimeMillis() - started) / 1000} s, ${frames.get()} transfers$rtt")
            }
        }
    }

    private companion object {
        const val MAX_UNPROVED = 8
        const val ACCEPT_AGAIN_MS = 500L
    }
}
