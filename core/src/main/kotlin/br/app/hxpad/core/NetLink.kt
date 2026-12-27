package br.app.hxpad.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * A connection to a bridge on which both ends proved the pairing code, for the use [version] names. A BridgeException says what
 * went wrong on the way.
 */
internal class Paired(host: String, port: Int, code: PairingCode, name: String, connectMs: Int, silenceMs: Int, version: Int) {
    val socket: SSLSocket
    val out: OutputStream
    val input: DataInputStream
    /** what READY said: the unit's packet size, 0 when the connection is not for the unit */
    val mtu: Int

    init {
        val plain = Socket()
        try {
            plain.tcpNoDelay = true         // a knob's value leaves when it is written, not when a packet fills
            plain.keepAlive = true
            try {
                plain.connect(InetSocketAddress(host, port), connectMs)
            } catch (e: IOException) {
                throw BridgeException(BridgeException.Reason.UNREACHABLE, "no bridge answered at $host:$port (${e.message ?: e.javaClass.simpleName})")
            }
            plain.soTimeout = connectMs
            try {
                socket = (BridgeTls.client().socketFactory.createSocket(plain, host, port, true) as SSLSocket).apply {
                    useClientMode = true
                    enabledProtocols = BridgeTls.restrict(enabledProtocols, supportedProtocols)
                    startHandshake()
                }
                out = socket.outputStream
                input = DataInputStream(BufferedInputStream(socket.inputStream))
                val fingerprint = BridgeTls.peer(socket)
                val mine = ByteArray(BridgeWire.NONCE).also { SecureRandom().nextBytes(it) }
                BridgeWire.write(out, BridgeWire.HELLO, byteArrayOf(version.toByte()) + mine + name.take(40).toByteArray(Charsets.UTF_8))
                val challenge = answer(version)
                if (challenge.type != BridgeWire.CHALLENGE || challenge.data.size != 1 + 2 * BridgeWire.NONCE) throw BridgeException(BridgeException.Reason.NOT_A_BRIDGE, "what answered at $host:$port is not an HXpad bridge")
                val theirs = challenge.data.copyOfRange(1, 1 + BridgeWire.NONCE)
                // the bridge first: a wrong code, or somebody between the two, ends here, before this end has said anything of its own
                if (!PairingCode.same(challenge.data.copyOfRange(1 + BridgeWire.NONCE, challenge.data.size), code.proof(true, mine, theirs, fingerprint)))
                    throw BridgeException(BridgeException.Reason.CODE, "the pairing code is not this bridge's")
                BridgeWire.write(out, BridgeWire.PROOF, code.proof(false, mine, theirs, fingerprint))
                val ready = answer(version)
                if (ready.type != BridgeWire.READY || ready.data.size != 2) throw BridgeException(BridgeException.Reason.NOT_A_BRIDGE, "what answered at $host:$port is not an HXpad bridge")
                mtu = ((ready.data[0].toInt() and 0xFF) shl 8) or (ready.data[1].toInt() and 0xFF)
                socket.soTimeout = silenceMs
            } catch (e: BridgeException) {
                throw e
            } catch (e: SSLException) {
                throw BridgeException(BridgeException.Reason.NOT_A_BRIDGE, "what answered at $host:$port is not an HXpad bridge (${e.message})")
            } catch (e: IOException) {
                throw BridgeException(BridgeException.Reason.UNREACHABLE, "the bridge at $host:$port stopped answering (${e.message ?: e.javaClass.simpleName})")
            }
        } catch (e: BridgeException) {
            runCatching { plain.close() }
            throw e
        }
    }

    /** The bridge's next frame of the handshake; its refusal as the exception it means. */
    private fun answer(version: Int): BridgeWire.Frame {
        val f = BridgeWire.read(input)
        if (f.type != BridgeWire.REFUSED || f.data.isEmpty()) return f
        val said = BridgeWire.text(f.data, 1)
        throw BridgeException(when (f.data[0].toInt()) {
            BridgeWire.NO_CODE -> BridgeException.Reason.CODE
            BridgeWire.NO_BUSY -> BridgeException.Reason.BUSY
            BridgeWire.NO_UNIT -> BridgeException.Reason.NO_UNIT
            BridgeWire.NO_VERSION -> {
                val speaks = BridgeWire.versionIn(said)
                when {
                    version == BridgeWire.VERSION_UPDATE -> BridgeException.Reason.NO_UPDATE
                    speaks != null && speaks > BridgeWire.VERSION -> BridgeException.Reason.APP_OLD
                    version == BridgeWire.VERSION_INSTALL -> BridgeException.Reason.NO_INSTALL
                    else -> BridgeException.Reason.BRIDGE_OLD
                }
            }
            else -> BridgeException.Reason.NOT_A_BRIDGE
        }, said.ifEmpty { "the bridge refused" })
    }
}

/**
 * The unit through a bridge (Bridge.kt): a Link like the cable's. Opening it connects, checks the bridge against the pairing
 * code and proves the code to it; a BridgeException says which of those went wrong. After that a write is one frame sent at
 * once, and a read waits on the IN transfers the bridge has pushed, each whole and in order.
 */
class NetLink(
    host: String, port: Int, code: PairingCode,
    /** what the bridge's log calls this device */
    name: String = "",
    connectMs: Int = 4000,
    private val pingMs: Long = BridgeWire.PING_MS,
    silenceMs: Int = BridgeWire.SILENCE_MS,
) : Link {
    private val socket: SSLSocket
    private val out: OutputStream
    private val input: DataInputStream
    override val mtu: Int
    override val overNetwork get() = true

    private val inbound = LinkedBlockingQueue<ByteArray>()
    @Volatile private var failure: BridgeException? = null
    @Volatile private var closed = false
    @Volatile private var lastSent = System.nanoTime()

    /** The bridge's version; empty when it is one from before they told it; null until its first word after the handshake. */
    @Volatile var bridgeVersion: String? = null
        private set
    /** whether it can update itself when [RemoteUpdate] asks; known with [bridgeVersion] */
    @Volatile var bridgeUpdates = false
        private set

    /** The last PING's way there and back, in microseconds; -1 before the first answer. */
    @Volatile var rttMicros = -1L
        private set

    init {
        val paired = Paired(host, port, code, name, connectMs, silenceMs, BridgeWire.VERSION)
        socket = paired.socket
        out = paired.out
        input = paired.input
        mtu = paired.mtu
        thread(name = "hx-net-in", isDaemon = true) { receive() }
        thread(name = "hx-net-ping", isDaemon = true) { keepAlive() }
    }

    private fun send(type: Int, data: ByteArray = ByteArray(0)) {
        synchronized(out) { BridgeWire.write(out, type, data) }
        lastSent = System.nanoTime()
    }

    private fun fail(reason: BridgeException.Reason, message: String) {
        if (failure == null) failure = BridgeException(reason, message)
        runCatching { socket.close() }
        inbound += ByteArray(0)         // wakes a read that is waiting, which then tells
    }

    private fun receive() {
        try {
            while (true) {
                val f = BridgeWire.read(input)
                if (bridgeVersion == null) {
                    val about = if (f.type == BridgeWire.ABOUT) BridgeWire.text(f.data).lines() else listOf("")
                    bridgeUpdates = "update" in about.drop(1)
                    bridgeVersion = about[0].filter { it.isLetterOrDigit() || it == '.' }.take(40)
                }
                when (f.type) {
                    BridgeWire.IN -> inbound += f.data
                    BridgeWire.PING -> send(BridgeWire.PONG, f.data)
                    BridgeWire.PONG -> if (f.data.size == 8) rttMicros = (System.nanoTime() - java.nio.ByteBuffer.wrap(f.data).long) / 1000
                    BridgeWire.GONE -> return fail(BridgeException.Reason.UNIT_GONE, BridgeWire.text(f.data).ifEmpty { "the unit left the bridge's USB" })
                    BridgeWire.CLOSE -> return fail(BridgeException.Reason.LOST, BridgeWire.text(f.data).ifEmpty { "the bridge closed the connection" })
                }
            }
        } catch (e: SocketTimeoutException) {
            fail(BridgeException.Reason.LOST, "the bridge went silent")
        } catch (e: IOException) {
            if (!closed) fail(BridgeException.Reason.LOST, "the connection to the bridge was lost")
        }
    }

    private fun keepAlive() {
        try {
            while (!closed && failure == null) {
                Thread.sleep(minOf(pingMs, 250))
                if ((System.nanoTime() - lastSent) / 1_000_000 >= pingMs) send(BridgeWire.PING, java.nio.ByteBuffer.allocate(8).putLong(System.nanoTime()).array())
            }
        } catch (e: IOException) {
            if (!closed) fail(BridgeException.Reason.LOST, "the connection to the bridge was lost")
        }
    }

    override fun write(data: ByteArray) {
        failure?.let { throw it }
        try {
            send(BridgeWire.OUT, data)
        } catch (e: IOException) {
            if (failure == null) fail(BridgeException.Reason.LOST, "the connection to the bridge was lost")
            throw failure ?: e
        }
    }

    override fun read(timeoutMs: Int): ByteArray {
        if (inbound.isEmpty()) failure?.let { throw it }
        val b = inbound.poll(maxOf(timeoutMs, 1).toLong(), TimeUnit.MILLISECONDS)
        if (b != null && b.isNotEmpty()) return b
        if (inbound.isEmpty()) failure?.let { throw it }        // what had arrived before the end is still read, in order
        return ByteArray(0)
    }

    override fun close() {
        if (closed) return
        closed = true
        if (failure == null) runCatching { send(BridgeWire.CLOSE) }
        runCatching { socket.close() }
    }
}

/** Asks the bridge to put its newer version in its place (Bridge.kt, VERSION_UPDATE). The session with the unit is to be over: a bridge has one app at a time. */
class RemoteUpdate(
    private val host: String, private val port: Int, private val code: PairingCode, private val name: String,
    private val connectMs: Int = 4000, private val silenceMs: Int = BridgeWire.SILENCE_MS,
    /** how long the bridge may take to notice that the session is over */
    private val busyMs: Long = 8000,
    /** what the whole may take: a bridge whose download stands still goes on saying that it is there */
    private val mostMs: Long = 10 * 60_000L,
) {
    /** Null when it was done and the bridge is on its way back; else why it was not. A BridgeException: nothing was begun, but for LOST. */
    fun run(): String? {
        val until = System.currentTimeMillis() + busyMs
        val last = System.currentTimeMillis() + mostMs
        while (true) {
            val line = try { Paired(host, port, code, name, connectMs, silenceMs, BridgeWire.VERSION_UPDATE) } catch (e: BridgeException) {
                if (e.reason != BridgeException.Reason.BUSY || System.currentTimeMillis() > until) throw e
                Thread.sleep(500)
                continue
            }
            try {
                while (true) {
                    if (System.currentTimeMillis() > last) throw IOException("it took too long")
                    val f = BridgeWire.read(line.input)
                    if (f.type == BridgeWire.UPDATED && f.data.isNotEmpty()) return if (f.data[0].toInt() == 1) null else BridgeWire.text(f.data, 1).ifEmpty { "the bridge did not say why" }
                }
            } catch (e: IOException) {
                throw BridgeException(BridgeException.Reason.LOST, "the bridge went away during its update (${e.message ?: e.javaClass.simpleName})")
            } finally { runCatching { line.socket.close() } }
        }
    }
}
