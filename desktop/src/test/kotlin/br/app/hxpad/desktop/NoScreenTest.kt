package br.app.hxpad.desktop

import br.app.hxpad.RemoteControl
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.PairingCode
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** HXpad with no screen, with a made-up unit on this computer's own address, and as a whole program that is told it is on Linux. */
class NoScreenTest {
    private val app = testApp()
    private val folder = kotlin.io.path.createTempDirectory("noscreen").toFile()
    private val text = ByteArrayOutputStream()
    private val out = PrintStream(text, true)
    private val said get() = text.toString()
    private val ending = ArrayList<() -> Unit>()

    @After fun end() { ending.asReversed().forEach { it() }; folder.deleteRecursively() }

    private fun until(what: String, ms: Long = 30_000, done: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!done()) { assertTrue("$what\n$said", System.currentTimeMillis() < end); Thread.sleep(10) } }

    private fun options(port: Int = 0) = listOf("--fake", "--bind", "127.0.0.1", "--port", "$port", "--no-announce", "--no-update-check", "--config", folder.path)

    /** Runs it on a thread; what is returned stops it, as a Ctrl-C does, and gives the exit code. */
    private fun run(vararg more: String, port: Int = 0): () -> Int {
        val stop = CountDownLatch(1); var code = -1
        val t = kotlin.concurrent.thread { code = NoScreen.main(options(port) + more, Os.LINUX, out) { close -> stop.await(); close() } }
        return { stop.countDown(); t.join(20_000); assertFalse("it ends", t.isAlive); code }.also { ending += { it() } }
    }
    private fun port() = Regex("127\\.0\\.0\\.1:(\\d+)").findAll(said).last().groupValues[1].toInt()
    private fun code() = PairingCode.parse(File(folder, "bridge-code").readText())!!

    @Test fun `it shows the code, lets a device in and ends when it is stopped`() {
        val stop = run()
        until("it serves") { "unit: simulated" in said }
        assertTrue(said, "Pairing code  ${code().text}" in said && "▀" in said)
        assertTrue("what is typed for another code", "`hxpad --remote-control --new-code`" in said)
        assertFalse(said, Regex("\\bbridge\\b").containsMatchIn(said.lowercase()))
        val port = port()
        val tablet = NetLink("127.0.0.1", port, code(), "Tablet")
        until("it says who came") { "connected: Tablet" in said }
        until("and its version") { tablet.bridgeVersion != null }
        assertTrue(tablet.bridgeVersion, tablet.bridgeVersion!!.startsWith("HXpad"))
        assertEquals(0, stop())
        assertTrue("nobody listens any more", runCatching { NetLink("127.0.0.1", port, code(), "Tablet") }.isFailure)
        val again = Single(Context.home); assertTrue("the window may open now", again.alone()); again.release()
    }

    @Test fun `the window's remote control has the same code`() {
        run()().let { assertEquals(0, it) }
        until("a code was made") { File(folder, "bridge-code").isFile }
        val window = RemoteControl(app.kept("remote"), { false }, {}, {}, NoScreen.parse(options()).options!!)
        ending += { window.close() }
        window.set(true)
        until("it serves") { window.view.value.serving != null }
        assertEquals(code().text, window.view.value.serving!!.code)
    }

    @Test fun `a hidden code is not printed, and is asked for by itself`() {
        run("--hide-code")
        until("it serves") { "unit: simulated" in said }
        assertFalse(code().text in said)
        assertTrue(said, "`hxpad --remote-control code`" in said)
        assertEquals(0, NoScreen.main(listOf("code", "--bind", "127.0.0.1", "--config", folder.path), Os.LINUX, out))
        assertTrue(code().text in said)
    }

    @Test fun `a port in use is told once, and tried again until it is free`() {
        val other = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        run(port = other.localPort)
        until("told") { "It tries again by itself" in said }
        Thread.sleep(6000)      // more than one try
        assertEquals(1, Regex("could not listen").findAll(said).count())
        other.close()
        until("it serves in the end, and shows the code") { "Pairing code  " in said && "unit: simulated" in said }
    }

    @Test fun `with no unit it says once that it waits, and shows the code when there is one`() {
        var there = false; val stop = CountDownLatch(1)
        val t = kotlin.concurrent.thread { NoScreen.main(options(), Os.LINUX, out, awayMs = 1, there = { there }) { close -> stop.await(); close() } }
        ending += { stop.countDown(); t.join(20_000) }
        until("it waits") { NoScreen.waiting in said }
        Thread.sleep(6000)
        assertEquals(said, 1, said.split(NoScreen.waiting).size - 1); assertFalse(said, "Pairing code" in said)
        there = true; until("it serves") { "unit: simulated" in said && "Pairing code  " in said }
        there = false; until("it waits again") { said.split(NoScreen.waiting).size - 1 == 2 }
    }

    @Test fun `it does not run beside the window, and a window that is asked for is told of it`() {
        val window = Single(Context.home); ending += { window.release() }
        assertTrue(window.claim(Single.SHOW))
        assertEquals(1, NoScreen.main(options(), Os.LINUX, out))
        assertTrue(said, NoScreen.taken in said)
        window.release()
        run()
        until("it serves") { "unit: simulated" in said }
        val later = Single(Context.home); ending += { later.release() }
        assertFalse(later.claim(Single.SHOW)); assertEquals(Single.TERMINAL, later.toldBy)
    }

    @Test fun `it is for Linux alone, and takes no option of the Bridge's window`() {
        for (os in listOf(Os.MAC, Os.WINDOWS)) { text.reset(); assertEquals(2, NoScreen.main(emptyList(), os, out)); assertEquals(NoScreen.onlyLinux, said.trim()) }
        for (bad in listOf("--in-bar", "--terminal", "--prepare-windows", "--what")) assertEquals(bad, 2, NoScreen.parse(listOf(bad)).exit)
        assertTrue(NoScreen.parse(listOf("--help")).show!!.startsWith("usage: hxpad --remote-control"))
    }

    @Test fun `the command is the one that can be typed`() {
        val deb = File(folder, "opt/hxpad").apply { File(this, "bin").mkdirs(); File(this, "installed-by-deb").writeText("") }
        assertEquals("hxpad", NoScreen.command("$deb/bin/HXpad"))
        assertEquals("/home/ana/hxpad/bin/HXpad", NoScreen.command("/home/ana/hxpad/bin/HXpad"))
        assertEquals("'/home/ana/my hxpad/bin/HXpad'", NoScreen.command("/home/ana/my hxpad/bin/HXpad"))
        assertEquals("hxpad", NoScreen.command(null))
    }

    @Test fun `a unit the system refuses is told with what to do, once`() {
        val tell = NoScreen.told(out)
        repeat(2) { tell { s -> s.opened(UsbFailure(UnitProblem.ACCESS, "refused")) } }
        assertEquals(said, 1, Regex("udevadm control|system did not let").findAll(said).count())
        repeat(2) { tell { s -> s.failed(StartProblem.NoNetwork) } }
        assertEquals(1, Regex("tries again by itself").findAll(said).count())
    }

    private fun program(log: File, vararg args: String) = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-Dos.name=Linux", "-Djava.awt.headless=true", "-Dhxpad.language=en",
        "-Dhxpad.home=${File(folder, "home")}", "-Dhxpad.nousb=1", "-cp", System.getProperty("java.class.path"), "br.app.hxpad.desktop.MainKt", *args).redirectErrorStream(true).redirectOutput(log).start().also { ending += { it.destroyForcibly() } }

    @Test fun `the program with no display says so and names the option`() {
        val log = File(folder, "log")
        val p = program(log)
        assertTrue(p.waitFor(60, TimeUnit.SECONDS))
        assertEquals(log.readText(), 1, p.exitValue())
        assertEquals("HXpad could not open its window: there is no display here.\nTo use only the remote control, in this terminal:  hxpad --remote-control", log.readText().trim())
    }

    @Test fun `the whole program serves, and ends in order when it is told to`() {
        assumeFalse(Os.current() == Os.WINDOWS)
        val log = File(folder, "log")
        val p = program(log, "--remote-control", *options().toTypedArray())
        until("it serves", 60_000) { "unit: simulated" in log.readText() }
        p.destroy()      // TERM, which ends it by the same way as a Ctrl-C: a test process may have been told to ignore that one, and what it starts too
        assertTrue("it ends", p.waitFor(20, TimeUnit.SECONDS))
        assertTrue(log.readText(), log.readText().trimEnd().endsWith("stopped"))
        assertFalse("it leaves nothing for a window to find", File(folder, "home/single.at").exists())
    }
}
