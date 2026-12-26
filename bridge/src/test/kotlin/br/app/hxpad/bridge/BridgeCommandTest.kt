package br.app.hxpad.bridge

import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.Session
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files

/** The Bridge as a program, on the loopback with a simulated unit or none. No test here opens USB, and none reads the user's own pairing code. */
class BridgeCommandTest {
    private val dir = Files.createTempDirectory("hxpad-bridge-test").toFile()
    private val text = ByteArrayOutputStream()
    private val out = PrintStream(text, true)
    private val running = ArrayList<BridgeCommand.Running>()
    private val links = ArrayList<NetLink>()

    private fun options(source: UnitSource = UnitSource.FAKE, newCode: Boolean = false, hide: Boolean = false) =
        BridgeOptions(port = 0, bind = "127.0.0.1", name = "test", newCode = newCode, announce = false, hideCode = hide, config = dir, source = source)

    private fun start(o: BridgeOptions = options(), presence: (() -> Boolean?)? = null) =
        BridgeCommand.start(o, out, presence)!!.also { running += it }

    private fun said() = text.toString()
    private fun waitFor(what: String, ms: Long = 5000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what\n${said()}"); Thread.sleep(10) }
    }

    @After fun clean() {
        links.forEach { runCatching { it.close() } }
        running.forEach { it.close() }
        dir.deleteRecursively()
    }

    /** The Mac with an Intel processor of the packages' trial took more than 10 s to look its own name up, and the bridge served nobody until then. */
    @Test fun startingAsksTheNetworkForNoName() {
        Lookups.asked.clear()
        start(options().copy(name = null))
        assertEquals(emptyList<String>(), Lookups.asked.toList())
        assertTrue(said().contains("HXpad bridge \"${BridgeCommand.computerName()}\""))
        // and the lookups are really seen
        runCatching { java.net.InetAddress.getByName("nobody.invalid") }
        assertEquals(listOf("nobody.invalid"), Lookups.asked.toList())
    }

    @Test fun aComputerThatDoesNotSayItsNameHoldsNothingUp() {
        assumeFalse(Os.current() == Os.WINDOWS)
        assertEquals("stage", BridgeCommand.computerName(listOf("echo", "stage.local")))
        val began = System.nanoTime()
        assertFalse(BridgeCommand.computerName(listOf("sleep", "20"), 200).isEmpty())
        assertFalse(BridgeCommand.computerName(listOf("no-such-command-here")).isEmpty())
        assertTrue((System.nanoTime() - began) / 1_000_000 < 10_000)
    }

    @Test fun anAppPairsAndTalksToTheSimulatedUnitAndTheBridgeSaysSo() {
        val b = start()
        val log = said()
        assertTrue(log.contains("Pairing code  ${b.code.text}"))
        assertTrue(log.contains("SIMULATED UNIT"))
        waitFor("the unit's state") { said().contains("unit: simulated") }
        val link = NetLink("127.0.0.1", b.port, b.code, "tablet").also { links += it }
        val s = Session(link)
        assertEquals("New Preset", s.current().name)
        assertTrue(b.connected!!.startsWith("tablet"))
        s.close()
        waitFor("the tablet leaving") { said().contains("disconnected: tablet") && b.connected == null }
    }

    @Test fun aWrongCodeIsTurnedAway() {
        val b = start()
        try { NetLink("127.0.0.1", b.port, PairingCode.random(), "tablet").also { links += it }; fail("let in") }
        catch (e: BridgeException) { assertEquals(BridgeException.Reason.CODE, e.reason) }
    }

    @Test fun aSecondDeviceIsToldTheBridgeIsBusy() {
        val b = start()
        links += NetLink("127.0.0.1", b.port, b.code, "first")
        try { NetLink("127.0.0.1", b.port, b.code, "second").also { links += it }; fail("let in") }
        catch (e: BridgeException) { assertEquals(BridgeException.Reason.BUSY, e.reason) }
    }

    @Test fun withNoUnitTheAppIsToldThereIsNone() {
        val b = start(options(UnitSource.NONE))
        waitFor("the state") { said().contains("unit: none (--no-usb)") }
        try { NetLink("127.0.0.1", b.port, b.code, "tablet").also { links += it }; fail("let in") }
        catch (e: BridgeException) { assertEquals(BridgeException.Reason.NO_UNIT, e.reason) }
    }

    @Test fun theUnitComingAndGoingIsToldOnceEach() {
        // the real source, with the presence told by the test: nobody connects, so USB is never opened
        val present = java.util.concurrent.atomic.AtomicReference<Boolean?>(false)
        val b = start(options(UnitSource.REAL), presence = { present.get() })
        waitFor("absent") { said().contains("no HX Stomp on USB") }
        present.set(true)
        waitFor("present", 6000) { said().contains("unit: HX Stomp is on USB") }
        present.set(null)
        waitFor("unknown", 6000) { said().contains("unit: cannot tell") }
        b.close()
        assertEquals(1, Regex("unit: HX Stomp is on USB").findAll(said()).count())
    }

    @Test fun theCodeIsKeptFromOneStartToTheNextUntilAskedForAnother() {
        val first = start().also { it.close() }.code
        assertEquals(first, start().also { it.close() }.code)
        assertNotEquals(first, start(options(newCode = true)).also { it.close() }.code)
        val file = File(dir, "bridge-code")
        assertEquals(first.let { PairingCode.parse(file.readText()) }, PairingCode.parse(file.readText()))
        if (file.toPath().fileSystem.supportedFileAttributeViews().contains("posix"))
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
    }

    @Test fun aHiddenCodeIsNotPrintedAndNoQrIsDrawn() {
        val b = start(options(hide = true))
        assertFalse(said().contains(b.code.text))
        assertFalse(said().contains("█") || said().contains("▀") || said().contains("▄"))
        assertTrue(said().contains("bridge code"))
    }

    @Test fun theCodeCommandShowsTheKeptCodeAndNeverMakesOne() {
        val o = options()
        assertEquals(1, BridgeCommand.showCode(o, out))
        assertTrue(said().contains("no pairing code yet"))
        assertFalse(File(dir, "bridge-code").exists())
        val b = start(o).also { it.close() }
        text.reset()
        assertEquals(0, BridgeCommand.showCode(o, out))
        assertTrue(said().contains(b.code.text))
    }

    @Test fun aPortAlreadyTakenIsToldAndTheBridgeDoesNotStart() {
        val b = start()
        text.reset()
        assertNull(BridgeCommand.start(options().copy(port = b.port), out))
        assertTrue(said().contains("could not listen"))
    }

    @Test fun anAddressThatIsNotPrivateIsWarnedAbout() {
        val o = options().copy(bind = "0.0.0.0")
        val b = BridgeCommand.start(o, out)!!.also { running += it }
        assertTrue(said().contains("WARNING"))
        assertNotNull(b)
    }

    @Test fun theArgumentsAreRead() {
        val p = BridgeCommand.parse(listOf("--port", "5000", "--bind", "10.0.0.2", "--name", "stage", "--new-code", "--no-announce", "--hide-code", "--config", "/x", "--no-usb"))
        assertEquals(BridgeOptions(5000, "10.0.0.2", "stage", true, false, true, File("/x"), UnitSource.NONE), p.options)
        assertEquals(UnitSource.REAL, BridgeCommand.parse(emptyList()).options!!.source)
        assertEquals(UnitSource.FAKE, BridgeCommand.parse(listOf("--fake")).options!!.source)
        assertTrue(BridgeCommand.parse(listOf("code")).code)
        assertEquals(2, BridgeCommand.parse(listOf("--port", "x")).exit)
        assertEquals(2, BridgeCommand.parse(listOf("--port", "70000")).exit)
        assertEquals(2, BridgeCommand.parse(listOf("--name")).exit)
        assertTrue(BridgeCommand.parse(listOf("--wat")).show!!.contains("what is \"--wat\""))
        assertEquals(0, BridgeCommand.parse(listOf("--help")).exit)
        assertTrue(BridgeCommand.parse(listOf("--version")).show!!.startsWith("HXpad Bridge"))
    }

    @Test fun theCodeIsKeptWhereEachSystemKeepsSettings() {
        val none = { _: String -> null }
        assertEquals(File("/h/.config/hxpad"), Config.dir(null, Os.LINUX, none, "/h"))
        assertEquals(File("/h/.config/hxpad"), Config.dir(null, Os.MAC, none, "/h"))
        assertEquals(File("/x/hxpad"), Config.dir(null, Os.LINUX, { if (it == "XDG_CONFIG_HOME") "/x" else null }, "/h"))
        assertEquals(File("/a/hxpad"), Config.dir(null, Os.WINDOWS, { if (it == "APPDATA") "/a" else null }, "/h"))
        assertEquals(File("/given"), Config.dir(File("/given"), Os.WINDOWS, none, "/h"))
    }
}
