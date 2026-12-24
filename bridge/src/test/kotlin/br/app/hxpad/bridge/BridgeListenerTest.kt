package br.app.hxpad.bridge

import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.NetLink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.ServerSocket
import java.nio.file.Files
import java.util.Collections

/** What a bridge tells its listener, from the server's own events. On the loopback, with a simulated unit or none. */
class BridgeListenerTest {
    private val dir = Files.createTempDirectory("hxpad-bridge-listener").toFile()
    private val text = ByteArrayOutputStream()
    private val out = PrintStream(text, true)
    private val told: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val closing = ArrayList<() -> Unit>()

    private val listener = object : BridgeListener {
        override fun device(who: String?) { told += "device ${who?.substringBefore(' ')}" }
        override fun unit(failure: Exception?) { told += "unit ${(failure as? UsbFailure)?.problem ?: failure?.let { "failed" } ?: "opened"}" }
        override fun presence(unit: UnitPresence) { told += "presence $unit" }
        override fun failed(problem: StartProblem) { told += "failed $problem" }
    }

    private fun options(source: UnitSource = UnitSource.FAKE, port: Int = 0, bind: String? = "127.0.0.1") =
        BridgeOptions(port = port, bind = bind, name = "test", announce = false, hideCode = true, config = dir, source = source)

    private fun start(o: BridgeOptions = options()) = BridgeCommand.start(o, out, listener = listener)!!.also { closing += { it.close() } }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what\n$told\n$text"); Thread.sleep(10) }
    }

    private fun told(prefix: String) = synchronized(told) { told.filter { it.startsWith(prefix) } }

    @After fun clean() {
        closing.asReversed().forEach { runCatching { it() } }
        dir.deleteRecursively()
    }

    @Test fun anAppComingAndLeavingIsTold() {
        val b = start()
        waitFor("the unit") { "presence SIMULATED" in told }
        val link = NetLink("127.0.0.1", b.port, b.code, "tablet")
        waitFor("the tablet") { "device tablet" in told }
        link.close()
        waitFor("it leaving") { told("device").size == 2 }
        assertEquals(listOf("device tablet", "device null"), told("device"))
        assertEquals(listOf("unit opened"), told("unit"))
    }

    @Test fun disconnectingFromTheBridgeSendsTheAppAwayAndKeepsListening() {
        val b = start()
        assertFalse(b.disconnect())
        val link = NetLink("127.0.0.1", b.port, b.code, "tablet").also { closing += { it.close() } }
        waitFor("the tablet") { "device tablet" in told }
        assertTrue(b.disconnect())
        waitFor("it gone") { "device null" in told && b.connected == null }
        try { repeat(200) { link.read(20) }; fail("still connected") } catch (e: BridgeException) { assertEquals(BridgeException.Reason.LOST, e.reason) }
        waitFor("the log") { text.toString().contains("was disconnected at the bridge") }
        NetLink("127.0.0.1", b.port, b.code, "phone").also { closing += { it.close() } }
        waitFor("another device") { "device phone" in told }
    }

    @Test fun aUnitThatDoesNotOpenIsToldAndNoDeviceIs() {
        val b = start(options(UnitSource.NONE))
        try { NetLink("127.0.0.1", b.port, b.code, "tablet").also { closing += { it.close() } }; fail("let in") } catch (e: BridgeException) { assertEquals(BridgeException.Reason.NO_UNIT, e.reason) }
        waitFor("the failure") { "unit failed" in told }
        assertTrue(told("device").isEmpty())
        assertTrue("presence NONE" in told)
    }

    @Test fun aTakenPortIsToldAsSuch() {
        val b = start()
        assertNull(BridgeCommand.start(options(port = b.port), out, listener = listener))
        assertEquals(listOf("failed PortBusy(port=${b.port})"), told("failed"))
    }

    @Test fun anAddressThisComputerDoesNotHaveIsNotATakenPort() {
        val free = ServerSocket(0).use { it.localPort }
        assertNull(BridgeCommand.start(options(port = free, bind = "192.0.2.77"), out, listener = listener))
        assertEquals(listOf("failed NoAddress(address=192.0.2.77)"), told("failed"))
    }

    @Test fun terminalIsAskedForByName() {
        assertTrue(BridgeCommand.parse(listOf("--terminal", "--fake")).terminal)
        assertFalse(BridgeCommand.parse(listOf("--fake")).terminal)
    }
}
