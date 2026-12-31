package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.net.Socket
import javax.net.ssl.SSLSocket

/**
 * The app's side against the ESP32 firmware (bridge/esp32). Skipped unless `HXPAD_BOARD=host:port` and `HXPAD_BOARD_CODE` say
 * where one is: bridge/esp32/firmware/host/run.sh runs it against the firmware's code on this computer, with a made-up unit
 * under it. Against a real board only what writes nothing to the unit runs; the rest wants the made-up one (`HXPAD_BOARD_FAKE`).
 */
class BoardTest {
    private val where = System.getenv("HXPAD_BOARD").orEmpty()
    private val host get() = where.substringBeforeLast(':')
    private val port get() = where.substringAfterLast(':').toInt()
    private val fake = System.getenv("HXPAD_BOARD_FAKE") == "1"
    private val code get() = PairingCode.parse(System.getenv("HXPAD_BOARD_CODE").orEmpty())!!

    private fun board() = assumeTrue("no board to talk to", where.isNotEmpty())
    private fun made() { board(); assumeTrue("a made-up unit is needed", fake) }

    /** The board's place frees a moment after the last test left, and a unit that left is back a moment later. */
    private fun link(name: String = "test"): NetLink {
        val end = System.currentTimeMillis() + 8000
        while (true) try { return NetLink(host, port, code, name) } catch (e: BridgeException) {
            if (e.reason !in listOf(BridgeException.Reason.BUSY, BridgeException.Reason.NO_UNIT) || System.currentTimeMillis() > end) throw e
            Thread.sleep(200)
        }
    }

    private fun refusal(block: () -> Unit): BridgeException {
        try { block() } catch (e: BridgeException) { return e }
        throw AssertionError("nothing was refused")
    }

    private fun ends(link: NetLink): BridgeException = refusal { val end = System.currentTimeMillis() + 15_000; while (System.currentTimeMillis() < end) link.read(100) }

    private fun use(link: NetLink, work: (NetLink) -> Unit) = try { work(link) } finally { link.close() }

    private fun echo(link: NetLink, size: Int) {
        val data = ByteArray(size) { (it * 7 + size).toByte() }
        link.write(data)
        assertArrayEquals("transfer of $size bytes", data, link.read(3000))
    }

    @Test fun theBoardPairsAndSaysAVersionThatOffersNoUpdate() {
        board()
        use(link()) { l ->
            assertEquals(512, l.mtu)
            val end = System.currentTimeMillis() + 3000
            while (l.bridgeVersion == null && System.currentTimeMillis() < end) Thread.sleep(10)
            assertEquals("ESP32.1", l.bridgeVersion)
            assertEquals(false, l.bridgeUpdates)
            assertEquals(false, BridgeVersion.newer("9.9", l.bridgeVersion!!))
        }
    }

    @Test fun aWrongCodeIsRefused() { board(); assertEquals(BridgeException.Reason.CODE, refusal { NetLink(host, port, PairingCode.random(), "test") }.reason) }

    @Test fun anInstallAndAnUpdateAreRefusedAsSuch() {
        board()
        assertEquals(BridgeException.Reason.NO_INSTALL, refusal { Paired(host, port, code, "test", 4000, 6000, BridgeWire.VERSION_INSTALL) }.reason)
        assertEquals(BridgeException.Reason.NO_UPDATE, refusal { Paired(host, port, code, "test", 4000, 6000, BridgeWire.VERSION_UPDATE) }.reason)
    }

    @Test fun oneAppAtATimeAndItIsToldWho() {
        board()
        use(link("the first")) {
            val no = refusal { NetLink(host, port, code, "the second") }
            assertEquals(BridgeException.Reason.BUSY, no.reason)
            assertTrue(no.message!!, "the first" in no.message!!)
        }
        link().close()
    }

    @Test fun aBigFrameBeforeTheProofEndsTheConnection() {
        board()
        val socket = BridgeTls.client().socketFactory.createSocket(Socket(host, port), host, port, true) as SSLSocket
        socket.use {
            it.soTimeout = 5000
            it.startHandshake()
            BridgeWire.write(it.outputStream, BridgeWire.HELLO, ByteArray(BridgeWire.MAX_UNPROVED + 1) { 1 })
            assertTrue(runCatching { BridgeWire.read(DataInputStream(BufferedInputStream(it.inputStream))) }.isFailure)
        }
    }

    @Test fun anIdleSessionLivesByItsPings() {
        board()
        use(link()) { l ->        // longer than both ends wait for a word
            val end = System.currentTimeMillis() + 8000
            while (System.currentTimeMillis() < end) assertTrue(l.read(200).isEmpty())
        }
    }

    @Test fun transfersGoAndComeWhole() {
        made()
        use(link()) { l ->
            for (n in listOf(1, 16, 63, 64, 65, 511, 512)) echo(l, n)
            repeat(2000) { echo(l, 16 + 4 * (it % 100)) }
            l.write(ByteArray(2000) { 1 })      // more than the made-up unit echoes: it only has to go
            echo(l, 32)
        }
    }

    @Test fun aUnitPulledIsToldAndTheNextSessionHasItBack() {
        made()
        use(link()) { l ->
            l.write("!unplug".toByteArray())
            assertEquals(BridgeException.Reason.UNIT_GONE, ends(l).reason)
        }
        val no = refusal { NetLink(host, port, code, "test") }
        assertEquals(BridgeException.Reason.NO_UNIT, no.reason)
        assertEquals(NoUnit.ABSENT, NoUnit.of(no.message!!))
        use(link()) { echo(it, 64) }
    }

    @Test fun aWriteThatStopsIsWokenAndTheSessionGoesOn() {
        made()
        use(link()) { l ->
            l.write("!stall".toByteArray())
            echo(l, 128)
        }
    }

    @Test fun aUnitThatNeverTakesAWriteIsPoweredAgain() {
        made()
        use(link()) { l ->
            l.write("!hang".toByteArray())
            assertEquals(BridgeException.Reason.UNIT_GONE, ends(l).reason)
        }
        use(link()) { echo(it, 64) }
    }

    @Test fun moreThanTheBoardQueuesEndsTheSessionNotTheBoard() {
        made()
        use(link()) { l ->
            l.write("!flood".toByteArray())
            // it may keep up, on a fast computer: then every transfer comes, in order
            var got = 0
            val end = runCatching { while (got < 100) { if (l.read(2000).isEmpty()) break; got++ } }.exceptionOrNull()
            if (end != null) assertEquals(BridgeException.Reason.LOST, (end as BridgeException).reason) else assertEquals(100, got)
        }
        use(link()) { echo(it, 64) }
    }

    /** The diagnostic build's first exchange (diag.c), byte for byte the SYN a session of the app opens its editor with. */
    @Test fun theDiagnosticSendsWhatASessionSends() {
        val log = System.getenv("HXPAD_BOARD_DIAG").orEmpty()
        assumeTrue("no log of a diagnostic run", log.isNotEmpty())
        val sent = File(log).readLines().first { it.startsWith("fake: SYN ") }.removePrefix("fake: SYN ")
        val syn = Wire.packet(Wire.SYN or Wire.HEARTBEATS_WANTED, 1, Wire.RX_BUFFER.toLong(), 0x1000, 0x03ED, 512)
        assertEquals(syn.joinToString("") { "%02x".format(it) }, sent)
    }
}
