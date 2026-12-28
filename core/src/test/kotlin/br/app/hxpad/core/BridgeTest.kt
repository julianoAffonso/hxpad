package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** The bridge and the app's side of it, over the loopback, with a link that is no unit. Nothing here leaves the machine. */
class BridgeTest {
    private class FakeLink(private val echo: Boolean = false) : Link {
        override val mtu = 512
        val written = LinkedBlockingQueue<ByteArray>()
        val incoming = LinkedBlockingQueue<ByteArray>()
        @Volatile var broken: String? = null
        @Volatile var closed = false

        override fun write(data: ByteArray) {
            broken?.let { throw ProtocolException(it) }
            written += data
            if (echo) incoming += data
        }

        override fun read(timeoutMs: Int): ByteArray {
            broken?.let { throw ProtocolException(it) }
            return incoming.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) ?: ByteArray(0)
        }

        override fun close() { closed = true }
    }

    private val loopback = InetAddress.getLoopbackAddress()
    private val code = PairingCode.random()
    private val log = LinkedBlockingQueue<String>()
    private val servers = ArrayList<BridgeServer>()
    private val links = ArrayList<NetLink>()

    private fun bridge(open: () -> Link, pingMs: Long = BridgeWire.PING_MS, silenceMs: Int = BridgeWire.SILENCE_MS): Pair<BridgeServer, Int> {
        val s = BridgeServer(code, open, { log += it }, pingMs = pingMs, silenceMs = silenceMs, pollMs = 20)
        servers += s
        return s to s.listen(listOf(loopback), 0)
    }

    private fun client(port: Int, with: PairingCode = code, pingMs: Long = BridgeWire.PING_MS, silenceMs: Int = BridgeWire.SILENCE_MS) =
        NetLink("127.0.0.1", port, with, "test", pingMs = pingMs, silenceMs = silenceMs).also { links += it }

    /** The app's side by hand, as far as the handshake goes: the socket, its streams and the bridge's last answer. */
    private class Raw(val socket: SSLSocket, val input: DataInputStream, val out: OutputStream, val answer: BridgeWire.Frame)

    private fun raw(port: Int, with: PairingCode = code, tls: String? = null): Raw {
        val socket = BridgeTls.client().socketFactory.createSocket(Socket("127.0.0.1", port), "127.0.0.1", port, true) as SSLSocket
        if (tls != null) socket.enabledProtocols = arrayOf(tls)
        socket.startHandshake()
        if (tls != null) assertEquals(tls, socket.session.protocol)
        val out = socket.outputStream
        val input = DataInputStream(BufferedInputStream(socket.inputStream))
        val mine = ByteArray(32) { it.toByte() }
        BridgeWire.write(out, BridgeWire.HELLO, byteArrayOf(1) + mine + "raw".toByteArray())
        val challenge = BridgeWire.read(input)
        assertEquals(BridgeWire.CHALLENGE, challenge.type)
        BridgeWire.write(out, BridgeWire.PROOF, with.proof(false, mine, challenge.data.copyOfRange(1, 33), BridgeTls.peer(socket)))
        return Raw(socket, input, out, BridgeWire.read(input))
    }

    private fun refusal(block: () -> Unit): BridgeException {
        try { block() } catch (e: BridgeException) { return e }
        throw AssertionError("nothing was refused")
    }

    private fun waitFor(what: String, ms: Long = 5000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what"); Thread.sleep(5) }
    }

    @After fun stop() {
        links.forEach { runCatching { it.close() } }
        servers.forEach { it.close() }
    }

    // --- the pairing code ---

    @Test fun aCodeIsReadAsItIsTyped() {
        val c = PairingCode.random()
        assertTrue(Regex("([0-9A-HJKMNP-TV-Z]{5}-){4}[0-9A-HJKMNP-TV-Z]{5}").matches(c.text))
        assertEquals(c, PairingCode.parse(c.text))
        assertEquals(c, PairingCode.parse(" " + c.text.lowercase().replace("-", " ") + "\n"))
        assertEquals(PairingCode.parse("00000-11111-00000-11111-ABCDE"), PairingCode.parse("OOooo-IiLl1-00000-11111-abcde"))
        assertNull(PairingCode.parse(c.text.dropLast(1)))
        assertNull(PairingCode.parse(c.text + "A"))
        assertNull(PairingCode.parse("U" + c.text.drop(1)))
        assertNotEquals(c, PairingCode.random())
    }

    @Test fun aCodesNameAndProofsGiveNothingOfItAway() {
        val c = PairingCode.random()
        assertEquals(12, c.id.length)
        assertEquals(c.id, PairingCode.parse(c.text)!!.id)
        assertFalse(c.toString().contains(c.text.take(5)))
        val (a, b, f) = Triple(ByteArray(32) { 1 }, ByteArray(32) { 2 }, ByteArray(32) { 3 })
        assertEquals(32, c.proof(true, a, b, f).size)
        // an end's proof is no use as the other's, on another connection, or under another certificate
        assertFalse(c.proof(true, a, b, f).contentEquals(c.proof(false, a, b, f)))
        assertFalse(c.proof(true, a, b, f).contentEquals(c.proof(true, b, a, f)))
        assertFalse(c.proof(true, a, b, f).contentEquals(c.proof(true, a, b, a)))
        assertFalse(c.proof(true, a, b, f).contentEquals(PairingCode.random().proof(true, a, b, f)))
    }

    @Test fun theBridgeMakesACertificateTlsTakes() {
        val one = BridgeTls.server()
        one.certificate.verify(one.certificate.publicKey)
        assertEquals("CN=HXpad bridge", one.certificate.subjectX500Principal.name)
        assertEquals(32, one.fingerprint.size)
        assertFalse(one.fingerprint.contentEquals(BridgeTls.server().fingerprint))      // a new one each start
    }

    // --- the link ---

    @Test fun transfersKeepTheirBoundsAndOrderBothWays() {
        val unit = FakeLink()
        val (_, port) = bridge({ unit })
        val link = client(port)
        assertEquals(512, link.mtu)
        val sizes = listOf(1, 3, 4, 16, 511, 512, 8, 512, 512, 2)
        for ((i, n) in sizes.withIndex()) unit.incoming += ByteArray(n) { (i + it).toByte() }
        for ((i, n) in sizes.withIndex()) assertArrayEquals("IN transfer $i", ByteArray(n) { (i + it).toByte() }, link.read(2000))
        for ((i, n) in sizes.withIndex()) link.write(ByteArray(n) { (2 * i + it).toByte() })
        for ((i, n) in sizes.withIndex()) assertArrayEquals("OUT transfer $i", ByteArray(n) { (2 * i + it).toByte() }, unit.written.poll(2, TimeUnit.SECONDS))
        assertTrue(link.read(1).isEmpty())
    }

    @Test fun aUnitReachedOverTheNetworkIsNotGivenOn() {
        val unit = FakeLink()
        val (_, first) = bridge({ unit })
        val (_, second) = bridge({ client(first) })
        val e = refusal { client(second) }
        assertEquals(BridgeException.Reason.NO_UNIT, e.reason); assertEquals(NoUnit.ABSENT, NoUnit.of(e.message!!))
        // and the one in the middle has let the first go
        val until = System.currentTimeMillis() + 5000
        while (true) try { client(first).close(); break } catch (b: BridgeException) { if (System.currentTimeMillis() > until) throw b; Thread.sleep(50) }
    }

    @Test fun aReadWithNothingToReadIsEmptyWhenItsTimeIsUp() {
        val unit = FakeLink()
        val (_, port) = bridge({ unit })
        val link = client(port)
        for (ms in listOf(1, 50, 150)) {
            val t = System.nanoTime()
            assertEquals(0, link.read(ms).size)
            val took = (System.nanoTime() - t) / 1_000_000
            assertTrue("a read of $ms ms came back after $took", took >= ms - 1 && took < ms + 250)
        }
        // what comes during the wait ends it
        thread { Thread.sleep(60); unit.incoming += byteArrayOf(7, 7) }
        val t = System.nanoTime()
        assertArrayEquals(byteArrayOf(7, 7), link.read(3000))
        assertTrue((System.nanoTime() - t) / 1_000_000 < 1500)
        // a wait longer than the keep-alive is still only a wait
        assertEquals(0, link.read(1300).size)
    }

    @Test fun aWrongCodeIsRefusedAndTheUnitIsNeverOpened() {
        var opened = 0
        val (_, port) = bridge({ opened++; FakeLink() })
        // the app's side sees it first, by the bridge's own proof, and says nothing more
        assertEquals(BridgeException.Reason.CODE, refusal { client(port, PairingCode.random()) }.reason)
        waitFor("the bridge's note of it") { log.any { "without proving the pairing code" in it } }
        // an app that sends its wrong proof all the same is told no
        val r = raw(port, PairingCode.random())
        assertEquals(BridgeWire.REFUSED, r.answer.type)
        assertEquals(BridgeWire.NO_CODE, r.answer.data[0].toInt())
        assertEquals(-1, r.input.read())        // and the bridge hangs up
        assertEquals(0, opened)
        assertTrue(log.any { "wrong pairing code" in it })
        assertFalse("the code is in the bridge's log", log.any { code.text in it })
        client(port).close()                    // the right code still gets in
        assertEquals(1, opened)
    }

    @Test fun somebodyInTheMiddleIsFoundOutByTheCertificate() {
        var opened = 0
        val (_, port) = bridge({ opened++; FakeLink() })
        // a relay that ends TLS on each side with a certificate of its own and passes on what is said inside
        val forged = BridgeTls.server()
        val door = forged.context.serverSocketFactory.createServerSocket(0, 1, loopback)
        fun pipe(from: InputStream, to: OutputStream) = thread(isDaemon = true) {
            runCatching { val b = ByteArray(4096); while (true) { val n = from.read(b); if (n < 0) break; to.write(b, 0, n); to.flush() } }
            runCatching { to.close() }
        }
        thread(isDaemon = true) {
            runCatching {
                val app = door.accept() as SSLSocket
                val real = BridgeTls.client().socketFactory.createSocket("127.0.0.1", port) as SSLSocket
                pipe(app.inputStream, real.outputStream); pipe(real.inputStream, app.outputStream)
            }
        }
        val e = refusal { client(door.localPort) }
        assertEquals(BridgeException.Reason.CODE, e.reason)
        assertEquals(0, opened)
        door.close()
    }

    /** The client's side of a TLS record that never ends: its header, then a byte now and then, each well inside a read's limit. */
    private fun trickle(port: Int): Socket {
        val s = Socket("127.0.0.1", port).also { it.soTimeout = 1 }
        thread(isDaemon = true) { runCatching { s.getOutputStream().write(byteArrayOf(0x16, 3, 1, 0x40, 0, 1)); while (true) { Thread.sleep(50); s.getOutputStream().write(0) } } }
        return s
    }

    @Test fun whoeverDribblesBytesBeforeTheProofIsSentAwayWhenTheTimeIsUp() {
        // time enough for the app with the code to prove it on a slow machine too: it is held to the same limit
        val s = BridgeServer(code, { FakeLink() }, { log += it }, pollMs = 20, proofMs = 2500).also { servers += it }
        val port = s.listen(listOf(loopback), 0)
        val slow = List(8) { trickle(port) }            // every place there is for those who proved nothing
        Thread.sleep(300)
        assertTrue("the places are taken", runCatching { client(port) }.isFailure)
        waitFor("a place for an app with the code", 20_000) { runCatching { client(port) }.isSuccess }
        // and one that proved it is not sent away when that time comes
        Thread.sleep(3000)
        assertNotNull(s.connected)
        slow.forEach { it.close() }
    }

    private fun tls(port: Int): SSLSocket = (BridgeTls.client().socketFactory.createSocket(Socket("127.0.0.1", port), "127.0.0.1", port, true) as SSLSocket)
        .also { it.startHandshake(); it.soTimeout = 2000 }

    @Test fun aBigFrameBeforeTheProofEndsTheConnectionAtItsHeader() {
        val port = bridge({ FakeLink() }).second
        val s = tls(port)
        s.outputStream.write(byteArrayOf(BridgeWire.HELLO.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        assertEquals("closed without waiting for the rest", -1, s.inputStream.read())
        // as a PROOF too
        val p = tls(port)
        BridgeWire.write(p.outputStream, BridgeWire.HELLO, byteArrayOf(1) + ByteArray(32))
        assertEquals(BridgeWire.CHALLENGE, BridgeWire.read(DataInputStream(p.inputStream)).type)
        p.outputStream.write(byteArrayOf(BridgeWire.PROOF.toByte(), 0x40, 0))
        assertEquals(-1, p.inputStream.read())
    }

    @Test fun theLongestNameAnAppSendsIsTaken() {
        val (s, port) = bridge({ FakeLink() })
        links += NetLink("127.0.0.1", port, code, "\u6f22".repeat(60))
        waitFor("connected") { s.connected?.startsWith("\u6f22".repeat(40)) == true }
    }

    @Test fun aSecondAppIsRefusedWhileTheFirstIsThere() {
        val (server, port) = bridge({ FakeLink() })
        val first = client(port)
        assertNotNull(server.connected)
        val e = refusal { client(port) }
        assertEquals(BridgeException.Reason.BUSY, e.reason)
        assertTrue(e.message!!.contains("test"))        // it says who has the bridge
        first.write(byteArrayOf(1))                     // and the first goes on
        first.close()
        waitFor("the first one's leaving") { server.connected == null }
        client(port)
    }

    @Test fun anAppThatWentSilentGivesItsPlaceToTheNext() {
        val units = ArrayList<FakeLink>()
        val (_, port) = bridge({ FakeLink().also { units += it } }, pingMs = 100)
        val stuck = raw(port)           // proved, then says nothing: a tablet that left the Wi-Fi
        assertEquals(BridgeWire.READY, stuck.answer.type)
        assertEquals(BridgeException.Reason.BUSY, refusal { client(port) }.reason)
        Thread.sleep(900)
        val next = client(port)
        next.write(byteArrayOf(9))
        assertTrue(units[0].closed)     // the unit was closed before it was opened again
        assertArrayEquals(byteArrayOf(9), units[1].written.poll(2, TimeUnit.SECONDS))
    }

    @Test fun aUnitThatLeavesTheUsbIsToldToTheApp() {
        val unit = FakeLink()
        val (server, port) = bridge({ unit })
        val link = client(port)
        unit.incoming += byteArrayOf(1, 2, 3)
        waitFor("the transfer on its way") { unit.incoming.isEmpty() }
        Thread.sleep(100)
        unit.broken = "bulk IN failed (-4)"
        Thread.sleep(200)
        assertArrayEquals(byteArrayOf(1, 2, 3), link.read(1000))     // what came before the end is still read
        val e = refusal { link.read(3000) }
        assertEquals(BridgeException.Reason.UNIT_GONE, e.reason)
        assertTrue(e.message!!.contains("bulk IN failed (-4)"))
        assertEquals(BridgeException.Reason.UNIT_GONE, refusal { link.write(byteArrayOf(1)) }.reason)
        waitFor("the unit closed") { unit.closed }
        waitFor("the bridge free") { server.connected == null }
        assertTrue(log.any { "the unit went away" in it })
    }

    @Test fun aWriteTheUnitDoesNotTakeEndsTheSessionToo() {
        val unit = FakeLink()
        // only the write fails: the read side of this fake goes on answering "nothing"
        val failing = object : Link by unit { override fun write(data: ByteArray) = throw ProtocolException("bulk OUT failed (-4, 0 of 4)") }
        val (_, port2) = bridge({ failing })
        val second = client(port2)
        second.write(byteArrayOf(1, 2, 3, 4))
        val e = refusal { repeat(100) { second.read(100) } }
        assertEquals(BridgeException.Reason.UNIT_GONE, e.reason)
        assertTrue(e.message!!.contains("bulk OUT failed"))
    }

    @Test fun aBridgeWithNoUnitSaysSoAndIsFreeForTheNextTry() {
        var there = false
        val (server, port) = bridge({ if (there) FakeLink() else throw ProtocolException("no HX Stomp on USB") })
        val e = refusal { client(port) }
        assertEquals(BridgeException.Reason.NO_UNIT, e.reason)
        assertEquals("no HX Stomp on USB", e.message)
        waitFor("the bridge free") { server.connected == null }
        there = true
        client(port).write(byteArrayOf(1))
    }

    @Test fun anAppThatLeavesFreesTheUnit() {
        val units = ArrayList<FakeLink>()
        val (server, port) = bridge({ FakeLink().also { units += it } })
        // the tidy way: what was written before the close reaches the unit, then the unit is closed
        val link = client(port)
        repeat(50) { link.write(byteArrayOf(it.toByte())) }
        link.close()
        waitFor("the unit closed") { units[0].closed }
        assertEquals((0 until 50).toList(), units[0].written.map { it[0].toInt() })
        assertEquals(BridgeException.Reason.LOST, refusal { link.write(byteArrayOf(1)) }.reason)       // a closed link is no link
        // the rough way: the connection just ends
        val r = raw(port)
        assertEquals(BridgeWire.READY, r.answer.type)
        BridgeWire.write(r.out, BridgeWire.OUT, byteArrayOf(5))
        r.socket.close()
        waitFor("the second unit closed") { units.size == 2 && units[1].closed }
        waitFor("the bridge free") { server.connected == null }
        assertEquals(2, log.count { it.startsWith("connected: ") })
        assertEquals(2, log.count { it.startsWith("disconnected: ") })
        client(port)
    }

    @Test fun aBridgeThatStopsSendsTheAppAway() {
        val unit = FakeLink()
        val (server, port) = bridge({ unit })
        val link = client(port)
        server.close()
        val e = refusal { repeat(100) { link.read(100) } }
        assertEquals(BridgeException.Reason.LOST, e.reason)
        assertEquals("the bridge was stopped", e.message)
        assertTrue(unit.closed)
        assertEquals(BridgeException.Reason.UNREACHABLE, refusal { client(port) }.reason)
    }

    @Test fun anEndThatGoesSilentIsTakenForGone() {
        // a bridge that never hears from its app: the keep-alive is what it would have heard
        val unit = FakeLink()
        val (server, port) = bridge({ unit }, silenceMs = 400)
        val r = raw(port)
        assertEquals(BridgeWire.READY, r.answer.type)
        waitFor("the silent app dropped") { server.connected == null && unit.closed }
        assertTrue(log.any { "went silent" in it })
        // an app that never hears from its bridge
        val (_, port2) = bridge({ FakeLink() }, pingMs = 60_000)
        val link = client(port2, pingMs = 60_000, silenceMs = 400)
        val e = refusal { repeat(100) { link.read(100) } }
        assertEquals(BridgeException.Reason.LOST, e.reason)
        // and with the keep-alive both stay, with nothing else said
        val (server3, port3) = bridge({ FakeLink() }, pingMs = 100, silenceMs = 400)
        val quiet = client(port3, pingMs = 100, silenceMs = 400)
        Thread.sleep(1500)
        assertEquals(0, quiet.read(1).size)
        assertNotNull(server3.connected)
        assertTrue("the way there and back was timed", quiet.rttMicros in 0..1_000_000)
    }

    @Test fun whatIsNoBridgeIsToldApart() {
        val nothing = ServerSocket(0, 1, loopback).let { s -> s.localPort.also { s.close() } }
        assertEquals(BridgeException.Reason.UNREACHABLE, refusal { client(nothing) }.reason)
        val other = ServerSocket(0, 1, loopback)
        thread(isDaemon = true) { runCatching { other.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()); Thread.sleep(200) } } }
        assertEquals(BridgeException.Reason.NOT_A_BRIDGE, refusal { client(other.localPort) }.reason)
        other.close()
    }

    @Test fun theBridgeTellsItsVersionAndAnOlderOneIsKnownByItsSilence() {
        for ((says, heard) in listOf("0.1.350" to "0.1.350", "" to "")) {
            val s = BridgeServer(code, { FakeLink() }, { log += it }, pingMs = 100, pollMs = 20, version = says).also { servers += it }
            val c = client(s.listen(listOf(loopback), 0))
            waitFor("the bridge's first word") { c.bridgeVersion != null }
            assertEquals(heard, c.bridgeVersion)
            c.close()
        }
    }

    @Test fun anAppHasTheBridgeUpdatedWhateverProtocolItSpeaks() {
        for (speaks in listOf(BridgeWire.VERSION, 4)) for (fails in listOf(null, "no internet")) {
            val left = java.util.concurrent.CountDownLatch(1)
            val s = BridgeServer(code, { error("no unit is opened") }, { log += it }, pingMs = 50, pollMs = 20, speaks = speaks,
                updater = BridgeUpdater({ Thread.sleep(300); fails }, { left.countDown() })).also { servers += it }
            val port = s.listen(listOf(loopback), 0)
            assertEquals(fails, RemoteUpdate("127.0.0.1", port, code, "test").run())
            assertEquals("it closes only for a new one", fails == null, left.await(if (fails == null) 2000 else 300, TimeUnit.MILLISECONDS))
        }
    }

    @Test fun anUpdateWantsTheCodeAndABridgeThatCan() {
        fun port(updater: BridgeUpdater?) = BridgeServer(code, { FakeLink() }, { log += it }, pollMs = 20, version = "0.1.350", updater = updater).also { servers += it }.listen(listOf(loopback), 0)
        val asked = java.util.concurrent.atomic.AtomicInteger()
        val able = port(BridgeUpdater({ asked.incrementAndGet(); null }, { }))
        assertEquals(BridgeException.Reason.CODE, refusal { RemoteUpdate("127.0.0.1", able, PairingCode.random(), "test").run() }.reason)
        assertEquals("nobody without the code begins one", 0, asked.get())
        // a session holds the bridge: the update waits for it to be over, and is refused when it is not
        val c = client(able); waitFor("its word") { c.bridgeVersion != null }
        assertTrue(c.bridgeUpdates); assertEquals("0.1.350", c.bridgeVersion)
        assertEquals(BridgeException.Reason.BUSY, refusal { RemoteUpdate("127.0.0.1", able, code, "test", busyMs = 300).run() }.reason)
        c.close()
        assertNull(RemoteUpdate("127.0.0.1", able, code, "test").run())
        val not = port(null)
        assertEquals(BridgeException.Reason.NO_UPDATE, refusal { RemoteUpdate("127.0.0.1", not, code, "test").run() }.reason)
        val d = client(not); waitFor("its word") { d.bridgeVersion != null }
        assertFalse(d.bridgeUpdates)
    }

    @Test fun whicheverOfTheTwoIsTooOldIsSaid() {
        fun why(speaks: Int): BridgeException {
            val s = BridgeServer(code, { error("no unit is opened") }, { log += it }, pollMs = 20, speaks = speaks).also { servers += it }
            return refusal { client(s.listen(listOf(loopback), 0)) }
        }
        assertEquals(BridgeException.Reason.APP_OLD, why(4).reason)
        assertEquals(BridgeException.Reason.BRIDGE_OLD, why(0).reason)
        // as the bridges published before this wrote it (0.1.283 to 0.1.343): the sentence may not change
        assertEquals("this bridge speaks version 1 of the protocol: update the bridge or the app", BridgeWire.versionSaid(1))
        assertEquals(1, BridgeWire.versionIn(BridgeWire.versionSaid(1)))
        assertNull(BridgeWire.versionIn("something else"))
    }

    @Test fun aLaterVersionsFramesArePassedOverAndAnotherVersionIsRefused() {
        val unit = FakeLink()
        val (_, port) = bridge({ unit })
        val r = raw(port)
        BridgeWire.write(r.out, 0x7F, byteArrayOf(1, 2, 3))
        BridgeWire.write(r.out, BridgeWire.OUT, byteArrayOf(4))
        assertArrayEquals(byteArrayOf(4), unit.written.poll(2, TimeUnit.SECONDS))
        r.socket.close()

        val socket = BridgeTls.client().socketFactory.createSocket(Socket("127.0.0.1", port), "127.0.0.1", port, true) as SSLSocket
        BridgeWire.write(socket.outputStream, BridgeWire.HELLO, byteArrayOf(2) + ByteArray(32))
        val answer = BridgeWire.read(DataInputStream(socket.inputStream))
        assertEquals(BridgeWire.REFUSED, answer.type)
        assertEquals(BridgeWire.NO_VERSION, answer.data[0].toInt())
        socket.close()
    }

    @Test fun bothTlsVersionsAnAndroidMayBringAreServed() {
        val unit = FakeLink()
        val (server, port) = bridge({ unit })
        for (tls in listOf("TLSv1.2", "TLSv1.3")) {         // Android 9 has no 1.3
            val r = raw(port, tls = tls)
            assertEquals(tls, BridgeWire.READY, r.answer.type)
            BridgeWire.write(r.out, BridgeWire.CLOSE)
            r.socket.close()
            waitFor("the bridge free") { server.connected == null }
        }
        // and nothing older
        val older = BridgeTls.client().socketFactory.createSocket(Socket("127.0.0.1", port), "127.0.0.1", port, true) as SSLSocket
        assertTrue(runCatching { older.enabledProtocols = arrayOf("TLSv1.1"); older.startHandshake() }.isFailure)
    }

    // --- the unit's own protocol through it ---

    /** As much of a unit as answers a stream's SYN with its own and counts the heartbeats. */
    private class SynUnit : Link {
        override val mtu = 512
        val incoming = LinkedBlockingQueue<ByteArray>()
        val heartbeats = LinkedBlockingQueue<Int>()
        val fins = LinkedBlockingQueue<Int>()
        override fun write(data: ByteArray) {
            for (m in Wire.parse(data)) {
                val f = m.flags ?: continue
                if (f and Wire.SYN != 0) incoming += Wire.packet(Wire.SYN, 7, Wire.RX_BUFFER.toLong(), m.dst, m.src, 512)
                if (f and Wire.HEARTBEAT != 0) heartbeats += m.src
                if (f and Wire.FIN != 0) fins += m.src
            }
        }
        override fun read(timeoutMs: Int): ByteArray = incoming.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) ?: ByteArray(0)
        override fun close() {}
    }

    @Test fun threeStreamsOpenBeatAndCloseThroughTheBridge() {
        val unit = SynUnit()
        val (_, port) = bridge({ unit })
        val streams = Streams(client(port))
        val open = listOf(0x101, 0x102, 0x103).map { streams.stream(it, 0x10 + (it and 0xF), 1000) }
        assertTrue(open.all { it.connected && it.peerMtu == 512 })
        val end = System.currentTimeMillis() + 2300
        while (System.currentTimeMillis() < end) streams.poll(100)
        // each stream's heartbeat, about one a second, whichever is being waited on
        for (local in listOf(0x101, 0x102, 0x103)) {
            waitFor("two heartbeats of stream ${local.toString(16)}") { unit.heartbeats.count { it == local } >= 2 }
            assertTrue(unit.heartbeats.count { it == local } <= 3)
        }
        streams.closeAll()
        waitFor("the three FINs at the unit") { unit.fins.size == 3 }
    }

    // --- many, and how long they take ---

    @Test fun thousandsOfSmallWritesArriveInOrderWithTheirAnswers() {
        val unit = FakeLink(echo = true)
        val (_, port) = bridge({ unit })
        val link = client(port)
        val n = 20_000
        // the app's way: one thread that writes and reads; here it writes in bursts, as a turned knob does
        var next = 0
        var read = 0
        while (read < n) {
            repeat(minOf(1 + next % 7, n - next)) { link.write(ByteBuffer.allocate(4 + next % 9).putInt(next).array()); next++ }
            while (read < next) {
                val b = link.read(2000)
                assertEquals("answer $read", 4 + read % 9, b.size)
                assertEquals(read, ByteBuffer.wrap(b).int)
                read++
            }
        }
        assertEquals(n, unit.written.size)
        unit.written.forEachIndexed { i, b -> assertEquals(i, ByteBuffer.wrap(b).int) }
        assertEquals(0, link.read(20).size)
    }

    @Test fun aValueAndItsAnswerAreTimedOverTheLoopback() {
        val unit = FakeLink(echo = true)
        val (_, port) = bridge({ unit })
        val link = client(port)
        val message = ByteArray(40) { it.toByte() }         // about what a knob's value is on the wire
        fun once(l: Link): Long { val t = System.nanoTime(); l.write(message); check(l.read(2000).size == 40); return System.nanoTime() - t }
        repeat(3000) { once(link) }                          // the JIT's share
        val through = LongArray(5000) { once(link) }.sorted()
        val direct = FakeLink(echo = true).let { d -> repeat(3000) { once(d) }; LongArray(5000) { once(d) }.sorted() }
        fun line(name: String, t: List<Long>) = "%-28s median %6.1f µs   99%% %7.1f µs   worst %8.1f µs".format(java.util.Locale.ROOT, name, t[t.size / 2] / 1000.0, t[t.size * 99 / 100] / 1000.0, t.last() / 1000.0)
        val report = listOf("One 40-byte OUT transfer and its 40-byte IN answer, 5000 times, on the loopback (TLS, one frame each way):",
            line("through the bridge", through), line("the fake link alone", direct)).joinToString("\n")
        println(report)
        File(System.getProperty("hxpad.reports", "build/reports")).also { it.mkdirs() }.resolve("bridge-latency.txt").writeText(report + "\n")
        assertTrue("median ${through[through.size / 2] / 1000} µs", through[through.size / 2] < 5_000_000)
    }
}
