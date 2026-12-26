package br.app.hxpad.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A firmware installed through a bridge, over the loopback, in core's made-up updater app (SimulatedUpdater). */
class RemoteInstallTest {
    @get:Rule val folder = TemporaryFolder()
    private val loopback = InetAddress.getLoopbackAddress()
    private val code = PairingCode.random()
    private val log = LinkedBlockingQueue<String>()
    private val closers = ArrayList<AutoCloseable>()
    private val file = InstallerFixtures.hxf()

    /** The unit of these tests: it can be held at the first image, and counts how many installs were asked of it. */
    private inner class Unit : InstallJobs.Runner {
        val sim = SimulatedUpdater()
        val runs = AtomicInteger()
        val writing = CountDownLatch(1)
        var go = CountDownLatch(0)
        var beforeWrite = CountDownLatch(0)
        val rebooting = CountDownLatch(1)
        override fun install(plan: Installer.Plan, options: Installer.Options, stage: (Installer.Stage) -> kotlin.Unit, progress: (Installer.Progress) -> kotlin.Unit, log: (String) -> kotlin.Unit): Boolean {
            runs.incrementAndGet()
            stage(Installer.Stage.Reboot); rebooting.countDown(); beforeWrite.await(20, TimeUnit.SECONDS)
            if (options.cancelled()) throw Installer.InstallException(Installer.Kind.CANCELLED, Installer.Step.STOPPED, "cancelled")
            stage(Installer.Stage.Dfu); stage(Installer.Stage.Updater); stage(Installer.Stage.Write)
            Installer.write(sim, plan, options) { p -> progress(p); writing.countDown(); go.await(20, TimeUnit.SECONDS) }
            if (options.dryRun) return false
            stage(Installer.Stage.Back)
            return true
        }
    }

    private fun bridge(unit: InstallJobs.Runner?): Pair<BridgeServer, Int> = bridgeOf(unit?.let { InstallJobs(folder.root, it) })

    private fun bridgeOf(jobs: InstallJobs?): Pair<BridgeServer, Int> {
        val s = BridgeServer(code, { throw ProtocolException("no unit in this test") }, { log += it }, pollMs = 20, installs = jobs)
        closers += s
        return s to s.listen(listOf(loopback), 0)
    }

    private fun app(port: Int, with: PairingCode = code, seekMs: Long = 20_000) = RemoteInstall("127.0.0.1", port, with, "test", seekMs = seekMs, againMs = 50)

    private fun RemoteInstall.go(write: Boolean = true, bytes: ByteArray = file, cancelled: () -> Boolean = { false }, told: (RemoteState) -> kotlin.Unit = {}) =
        run({ ByteArrayInputStream(bytes) }, "made-up.hxf", write, cancelled, {}, told)

    /** Something between the two whose cable can be pulled. */
    private inner class Between(val to: Int) : AutoCloseable {
        private val server = ServerSocket(0, 8, loopback)
        private val open = ArrayList<Socket>()
        @Volatile var deaf = false
        val port get() = server.localPort
        init {
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val a = server.accept(); val b = Socket(loopback, to)
                        synchronized(open) { open += a; open += b }
                        for ((x, y) in listOf(a to b, b to a)) thread(isDaemon = true) { runCatching { pour(x.getInputStream(), y) }; runCatching { x.close() }; runCatching { y.close() } }
                    }
                }
            }
        }
        private fun pour(from: InputStream, to: Socket) { val buf = ByteArray(8192); while (true) { val n = from.read(buf); if (n < 0) return; if (!deaf) to.getOutputStream().write(buf, 0, n) } }
        fun pull() = synchronized(open) { open.forEach { runCatching { it.close() } }; open.clear() }
        override fun close() { server.close(); pull() }
    }

    @After fun end() { closers.reversed().forEach { runCatching { it.close() } } }

    private fun nothingLeft() {
        val until = System.currentTimeMillis() + 3000
        while (folder.root.list()!!.isNotEmpty() && System.currentTimeMillis() < until) Thread.sleep(20)
        assertEquals("the file is not kept", emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test fun `a file sent by the app is installed by the bridge, and never the bootloader`() {
        val unit = Unit()
        val seen = ArrayList<InstallPhase>()
        val end = app(bridge(unit).second).go { seen += it.phase }
        assertEquals(end.message, InstallPhase.INSTALLED, end.phase)
        assertEquals(listOf(0) + (2 until 15), unit.sim.begun)
        assertFalse(unit.sim.bootloaderCopied)
        assertTrue(unit.sim.restarted)
        assertEquals("the steps in their order", seen.sorted(), seen)
        nothingLeft()
    }

    @Test fun `a check writes nothing`() {
        val unit = Unit()
        assertEquals(InstallPhase.CHECKED, app(bridge(unit).second).go(write = false).phase)
        assertEquals(0, unit.sim.writes)
        assertEquals(1, unit.runs.get())
        nothingLeft()
    }

    @Test fun `the network drops while the images are written, the install goes on and the app finds it again`() {
        val unit = Unit().apply { go = CountDownLatch(1) }
        val between = Between(bridge(unit).second).also { closers += it }
        var end: RemoteState? = null
        val phone = thread { end = app(between.port).go() }
        assertTrue(unit.writing.await(20, TimeUnit.SECONDS))
        between.pull()
        Thread.sleep(200)
        unit.go.countDown()
        phone.join(30_000)
        assertEquals(InstallPhase.INSTALLED, end?.phase)
        assertEquals(1, unit.runs.get())
        assertEquals(14, unit.sim.begun.size)
    }

    @Test fun `the app that does not come back leaves an install that ends all the same`() {
        val unit = Unit().apply { go = CountDownLatch(1) }
        val between = Between(bridge(unit).second)
        var why: Throwable? = null
        val phone = thread { why = runCatching { app(between.port, seekMs = 300).go() }.exceptionOrNull() }
        assertTrue(unit.writing.await(20, TimeUnit.SECONDS))
        between.close()
        phone.join(20_000)
        assertTrue("$why", why is RemoteInstall.LostSight)
        unit.go.countDown()
        val until = System.currentTimeMillis() + 10_000
        while (!unit.sim.restarted && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue(unit.sim.restarted)
        nothingLeft()
    }

    @Test fun `while it writes the bridge takes nobody else and does not stop`() {
        val unit = Unit().apply { go = CountDownLatch(1) }
        val (server, port) = bridge(unit)
        val between = Between(port).also { closers += it }
        thread(isDaemon = true) { runCatching { app(between.port, seekMs = 100).go() } }
        assertTrue(unit.writing.await(20, TimeUnit.SECONDS))
        between.close()
        Thread.sleep(300)
        try { NetLink("127.0.0.1", port, code).close(); fail("it was let in") } catch (e: BridgeException) { assertEquals(BridgeException.Reason.BUSY, e.reason) }
        val stopping = thread { server.close() }
        stopping.join(500)
        assertTrue("the bridge waits for the install", stopping.isAlive)
        unit.go.countDown()
        stopping.join(20_000)
        assertFalse(stopping.isAlive)
        assertTrue(unit.sim.restarted)
    }

    @Test fun `a stop is obeyed before the writing and not during it`() {
        val early = Unit().apply { beforeWrite = CountDownLatch(1) }
        var stop = false
        var end: RemoteState? = null
        val phone = thread { end = app(bridge(early).second).go(cancelled = { stop }) }
        assertTrue(early.rebooting.await(20, TimeUnit.SECONDS))
        stop = true; Thread.sleep(800); early.beforeWrite.countDown()
        phone.join(20_000)
        assertEquals(InstallPhase.FAILED, end?.phase); assertEquals("CANCELLED", end?.kind); assertFalse(end!!.wrote)
        assertEquals(0, early.sim.writes)

        val late = Unit().apply { go = CountDownLatch(1) }
        stop = false
        val again = thread { end = app(bridge(late).second).go(cancelled = { stop }) }
        assertTrue(late.writing.await(20, TimeUnit.SECONDS))
        stop = true; Thread.sleep(800); late.go.countDown()
        again.join(20_000)
        assertEquals(InstallPhase.INSTALLED, end?.phase)
    }

    @Test fun `the bridge stops an install that waits for the unit, through the installer's own look`() {
        // the unit accepts the restart and never shows in update mode; the host, as the bridge's, knows nothing of giving up
        val asked = CountDownLatch(1)
        val host = object : Installer.Host {
            val unit = RamFixtures.Stomp()
            override fun present(id: RamRun.UsbId) = id == RamRun.UNIT && !unit.entered
            override fun unit(id: RamRun.UsbId): Link = unit
            override fun control(id: RamRun.UsbId): ControlPort = throw IllegalStateException("must not open")
            override fun updaterPresent(): Boolean { if (unit.entered) asked.countDown(); return false }
            override fun updater(): Link = throw IllegalStateException("must not open")
            override fun now() = if (unit.entered) System.nanoTime() / 1_000_000 else unit.clock
            override fun sleep(ms: Long) { if (unit.entered) asked.countDown(); Thread.sleep(ms) }
        }
        var stop = false
        var end: RemoteState? = null
        val port = bridge { plan, options, stage, progress, say -> Installer.install(host, plan, options, stage, progress, say) }.second
        val phone = thread { end = app(port).go(cancelled = { stop }) }
        assertTrue(asked.await(20, TimeUnit.SECONDS))
        stop = true
        phone.join(10_000)
        assertEquals("CANCELLED", end?.kind)
        assertFalse(end!!.wrote)
    }

    @Test fun `a stop that went with the connection is sent again`() {
        val unit = Unit().apply { beforeWrite = CountDownLatch(1) }
        val between = Between(bridge(unit).second).also { closers += it }
        var stop = false
        var end: RemoteState? = null
        val phone = thread { end = app(between.port).go(cancelled = { stop }) }
        assertTrue(unit.rebooting.await(20, TimeUnit.SECONDS))
        // the cable is pulled in the middle: what the app sends from here arrives nowhere, and it does not know it yet
        between.deaf = true
        stop = true
        Thread.sleep(800)
        between.pull(); between.deaf = false
        Thread.sleep(1500)
        unit.beforeWrite.countDown()
        phone.join(20_000)
        assertEquals("CANCELLED", end?.kind)
        assertEquals(0, unit.sim.writes)
    }

    @Test fun `giving up while the bridge is looked for lets the user go, but not once images are written`() {
        val early = Unit().apply { beforeWrite = CountDownLatch(1) }
        val gone = Between(bridge(early).second)
        var stop = false
        var why: Throwable? = null
        val phone = thread { why = runCatching { app(gone.port).go(cancelled = { stop }) }.exceptionOrNull() }
        assertTrue(early.rebooting.await(20, TimeUnit.SECONDS))
        Thread.sleep(300); gone.close(); Thread.sleep(300)
        stop = true
        phone.join(8000)
        assertTrue("$why", why is RemoteInstall.LostSight)
        early.beforeWrite.countDown()

        val late = Unit().apply { go = CountDownLatch(1) }
        val away = Between(bridge(late).second)
        stop = false
        val again = thread { why = runCatching { app(away.port).go(cancelled = { stop }) }.exceptionOrNull() }
        assertTrue(late.writing.await(20, TimeUnit.SECONDS))
        Thread.sleep(300); away.close(); Thread.sleep(300)
        stop = true
        again.join(1500)
        assertTrue("it goes on looking", again.isAlive)
        late.go.countDown()
        again.interrupt()
    }

    @Test fun `a file still being read through when its app left does not disturb the next one's install`() {
        val unit = Unit().apply { beforeWrite = CountDownLatch(1) }
        val reading = CountDownLatch(1)
        val hold = CountDownLatch(1)
        val times = AtomicInteger()
        val jobs = InstallJobs(folder.root, unit)
        val plain = jobs.read
        jobs.read = { f, name -> plain(f, name).also { if (times.getAndIncrement() == 0) { reading.countDown(); hold.await(20, TimeUnit.SECONDS) } } }
        val port = bridgeOf(jobs).second
        val between = Between(port).also { closers += it }
        val first = thread { runCatching { app(between.port).go() } }
        assertTrue(reading.await(20, TimeUnit.SECONDS))
        between.close()
        first.join(20_000)
        var end: RemoteState? = null
        val second = thread { end = app(port).go() }
        assertTrue(unit.rebooting.await(20, TimeUnit.SECONDS))
        hold.countDown()                    // the first file is found good only now, in the middle of the second's install
        Thread.sleep(500)
        assertTrue("the bridge still knows it is installing", jobs.running)
        unit.beforeWrite.countDown()
        second.join(20_000)
        assertEquals(InstallPhase.INSTALLED, end?.phase)
        assertEquals(1, unit.runs.get())
        nothingLeft()
    }

    @Test fun `a file whose app left while it was read through is not kept`() {
        val reading = CountDownLatch(1)
        val hold = CountDownLatch(1)
        val unit = Unit()
        val jobs = InstallJobs(folder.root, unit)
        val plain = jobs.read
        jobs.read = { f, name -> reading.countDown(); hold.await(20, TimeUnit.SECONDS); plain(f, name) }
        val between = Between(bridgeOf(jobs).second)
        val phone = thread { runCatching { app(between.port).go() } }
        assertTrue(reading.await(20, TimeUnit.SECONDS))
        between.close()
        phone.join(20_000)
        Thread.sleep(500)                   // the bridge has seen it leave
        hold.countDown()
        nothingLeft()
    }

    @Test fun `what a bridge that was cut off left behind is taken away as the next one starts, and nothing else is`() {
        val hour = System.currentTimeMillis() - 2 * 3_600_000L
        fun file(name: String, old: Boolean) = java.io.File(folder.root, name).also { it.writeText("x"); if (old) it.setLastModified(hour) }
        file("firmware1234567890.hxf", old = true)
        file("firmware42.hxf", old = false)         // perhaps another bridge's, being installed
        file("firmware.hxf", old = true); file("my firmware 1.hxf", old = true); file("notes.txt", old = true)
        bridge(Unit())
        assertEquals(setOf("firmware42.hxf", "firmware.hxf", "my firmware 1.hxf", "notes.txt"), folder.root.list()!!.toSet())
    }

    @Test fun `a file that is damaged, cut or changed on the way never reaches the unit`() {
        val unit = Unit()
        val port = bridge(unit).second
        val bad = file.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        for (b in listOf(bad, file.copyOf(file.size / 2), ByteArray(5000) { 7 })) assertEquals(InstallPhase.FAILED, app(port).go(bytes = b).phase)
        // the bytes differ from what their checksum was taken of
        var times = 0
        val end = app(port).run({ ByteArrayInputStream(if (times++ == 0) file else bad) }, "x", true, { false }, {}, {})
        assertEquals("DAMAGED_FILE", end.kind)
        assertEquals(0, unit.runs.get())
        nothingLeft()
        assertEquals("and a good one is taken after them", InstallPhase.INSTALLED, app(port).go().phase)
    }

    @Test fun `a unit that fails is told as it was`() {
        val end = app(bridge { plan, options, stage, progress, _ ->
            stage(Installer.Stage.Write); Installer.write(SimulatedUpdater(corrupt = 3 to 0), plan, options, progress); true
        }.second).go()
        assertEquals(InstallPhase.FAILED, end.phase)
        assertTrue(end.wrote)
    }

    @Test fun `an older bridge, a wrong code and a bridge that is not there are told apart`() {
        fun why(block: () -> Any?) = (runCatching(block).exceptionOrNull() as BridgeException).reason
        val unit = Unit()
        assertEquals(BridgeException.Reason.NO_INSTALL, why { app(bridge(null).second).go() })
        assertEquals(BridgeException.Reason.CODE, why { app(bridge(unit).second, PairingCode.random()).go() })
        val free = ServerSocket(0, 1, loopback).use { it.localPort }
        assertEquals(BridgeException.Reason.UNREACHABLE, why { app(free).go() })
        assertEquals(0, unit.runs.get())
    }

    @Test fun `a bridge about to be stopped by hand lets no install begin, and does not stop over one`() {
        val busy = Unit().apply { go = CountDownLatch(1) }
        val (server, port) = bridge(busy)
        var end: RemoteState? = null
        val phone = thread { end = app(port).go() }
        assertTrue(busy.writing.await(20, TimeUnit.SECONDS))
        assertFalse(server.holdInstalls())
        busy.go.countDown(); phone.join(20_000)
        assertEquals("nothing changed for the one that ran", InstallPhase.INSTALLED, end?.phase)
        app(port).go()                      // the made-up updater takes one install, so how this one ends is not looked at
        assertEquals("the refusal left the next free to begin", 2, busy.runs.get())
        assertTrue(server.holdInstalls())
        var late: RemoteState? = null
        val other = thread { late = runCatching { app(port, seekMs = 200).go() }.getOrNull() }
        other.join(20_000)
        assertEquals("none begins after that", 2, busy.runs.get())
        assertEquals("and the one that asks is told", "NOT_BEGUN", late?.kind)
        server.close()
        nothingLeft()
    }

    /** The app's connection, held from the moment the bridge says the file is ready: the START comes when the test says. */
    private fun readyLine(port: Int): Pair<Paired, java.util.concurrent.BlockingQueue<RemoteState>> {
        val p = Paired("127.0.0.1", port, code, "test", 4000, 20_000, BridgeWire.VERSION_INSTALL).also { closers += AutoCloseable { it.socket.close() } }
        val told = LinkedBlockingQueue<RemoteState>()
        thread(isDaemon = true) { runCatching { while (true) { val f = BridgeWire.read(p.input); if (f.type == BridgeWire.STATE) told += RemoteState.decode(f.data)!! } } }
        val sum = java.security.MessageDigest.getInstance("SHA-256").digest(file)
        synchronized(p.out) {
            BridgeWire.write(p.out, BridgeWire.FILE, java.nio.ByteBuffer.allocate(48).putLong(7).putLong(file.size.toLong()).put(sum).array() + "x.hxf".toByteArray())
            for (at in file.indices step 32768) BridgeWire.write(p.out, BridgeWire.PART, file.copyOfRange(at, minOf(at + 32768, file.size)))
        }
        while (true) { val s = told.poll(20, TimeUnit.SECONDS) ?: throw AssertionError("not ready"); if (s.token == 7L && s.phase == InstallPhase.READY) return p to told }
    }
    private fun java.util.concurrent.BlockingQueue<RemoteState>.end(): RemoteState? = generateSequence { poll(5, TimeUnit.SECONDS) }.firstOrNull { it.phase.ended }

    @Test fun `a start that comes as the bridge is being stopped is told that nothing began`() {
        val unit = Unit()
        val (server, port) = bridge(unit)
        val (line, told) = readyLine(port)
        assertTrue(server.holdInstalls())
        BridgeWire.write(line.out, BridgeWire.START, byteArrayOf(1))
        val end = told.end()
        assertEquals(InstallPhase.FAILED, end?.phase); assertEquals("NOT_BEGUN", end?.kind); assertFalse(end!!.wrote)
        assertEquals(0, unit.runs.get())
        nothingLeft()
    }

    @Test fun `a bridge that stops with a file ready says so before it goes`() {
        for (i in 0 until 20) {             // it is a race: the last word against the closing of the line
            val unit = Unit()
            val (server, port) = bridge(unit)
            val (_, told) = readyLine(port)
            server.close()
            assertEquals("time $i", "NOT_BEGUN", told.end()?.kind)
            assertEquals(0, unit.runs.get())
        }
        nothingLeft()
    }

    @Test fun `a bridge that stops as an install ends says how it ended before it goes`() {
        val unit = Unit().apply { go = CountDownLatch(1) }
        val (server, port) = bridge(unit)
        var end: RemoteState? = null
        val phone = thread { end = runCatching { app(port, seekMs = 500).go() }.getOrNull() }
        assertTrue(unit.writing.await(20, TimeUnit.SECONDS))
        val stopping = thread { server.close() }
        Thread.sleep(200); unit.go.countDown()
        stopping.join(20_000); phone.join(20_000)
        assertEquals(InstallPhase.INSTALLED, end?.phase)
    }

    @Test fun `a file that is being read through as the bridge is stopped is not ready afterwards`() {
        val reading = CountDownLatch(1)
        val hold = CountDownLatch(1)
        val unit = Unit()
        val jobs = InstallJobs(folder.root, unit)
        val plain = jobs.read
        jobs.read = { f, name -> reading.countDown(); hold.await(20, TimeUnit.SECONDS); plain(f, name) }
        val (server, port) = bridgeOf(jobs)
        val seen = java.util.Collections.synchronizedList(ArrayList<InstallPhase>())
        var end: RemoteState? = null
        val phone = thread { end = runCatching { app(port).go { seen += it.phase } }.getOrNull() }
        assertTrue(reading.await(20, TimeUnit.SECONDS))
        assertTrue(server.holdInstalls()); hold.countDown()
        phone.join(20_000)
        assertEquals("NOT_BEGUN", end?.kind); assertEquals(listOf(InstallPhase.FAILED), seen.toList())
        assertEquals(0, unit.runs.get())
        nothingLeft()
    }

    @Test fun `a second start while one is written changes nothing`() {
        val unit = Unit().apply { go = CountDownLatch(1) }
        val (line, told) = readyLine(bridge(unit).second)
        BridgeWire.write(line.out, BridgeWire.START, byteArrayOf(1))
        assertTrue(unit.writing.await(20, TimeUnit.SECONDS))
        BridgeWire.write(line.out, BridgeWire.START, byteArrayOf(1)); Thread.sleep(200)
        unit.go.countDown()
        assertEquals(InstallPhase.INSTALLED, told.end()?.phase)
        assertEquals(1, unit.runs.get())
    }
}
