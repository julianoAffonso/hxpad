package br.app.hxpad.desktop

import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.RemoteControl
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.UnitSource
import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.PairingCode
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import br.app.hxpad.quick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The remote control, with a made-up unit on this computer's own address: who has the unit, and what is never cut short. */
class RemoteControlTest {
    private val app = testApp()
    private val folder = kotlin.io.path.createTempDirectory("remote").toFile()
    private val calls = CopyOnWriteArrayList<String>()
    @Volatile private var busy = false
    @Volatile private var stuck = false
    @Volatile private var there: Boolean? = true
    @Volatile private var barred: br.app.hxpad.Blocked? = null
    private val made = ArrayList<RemoteControl>()

    private fun remote(grace: Long = 300, away: Long = RemoteControl.AWAY_MS, lend: () -> Unit = { if (stuck) error("still at work"); calls += "lend" }, takeBack: () -> Unit = { calls += "back" }) =
        RemoteControl(app.kept("remote"), { busy }, lend, takeBack, BridgeOptions(port = 0, bind = "127.0.0.1", announce = false, config = folder, source = UnitSource.FAKE, updates = false), graceMs = grace, awayMs = away, barred = { barred }, unitHere = { there }).also { made += it }

    @After fun end() { made.forEach { it.close() }; folder.deleteRecursively() }

    private fun until(what: String, ms: Long = 15_000, done: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(10) } }
    private fun RemoteControl.up() = also { it.set(true); until("it serves") { it.view.value.serving != null } }
    private fun RemoteControl.device(): NetLink { val s = view.value.serving!!; return NetLink("127.0.0.1", s.port, PairingCode.parse(s.code)!!, "Tablet") }

    @Test fun `it is off until the user turns it on, and then as they left it`() {
        val first = remote()
        Thread.sleep(300)
        assertFalse(first.on.value); assertEquals(null, first.view.value.serving)
        val code = first.up().view.value.serving!!.code
        first.close()
        val second = remote()
        until("on by itself") { second.view.value.serving != null }
        assertEquals("the pairing goes on", code, second.view.value.serving!!.code)
        assertEquals("the Bridge's own file", code, File(folder, "bridge-code").readText().trim())
        second.set(false)
        until("off") { !second.on.value && second.view.value.serving == null }
        second.close()
        val third = remote(); Thread.sleep(300)
        assertFalse(third.on.value)
    }

    @Test fun `a device has the unit from when it asks to when it leaves, and then this window does`() {
        val r = remote().up()
        val tablet = r.device()
        until("told who") { r.away.value && r.view.value.device?.startsWith("Tablet") == true }
        assertEquals(listOf("lend"), calls)
        Thread.sleep(1200)
        assertEquals("nothing is taken back while it is there", listOf("lend"), calls)
        tablet.close()
        until("back") { !r.away.value }
        assertEquals(listOf("lend", "back"), calls)
    }

    @Test fun `a device back after a moment without Wi-Fi finds the unit still its own`() {
        val r = remote(grace = 5000).up()
        r.device().close(); Thread.sleep(700)
        val again = r.device()
        Thread.sleep(700)
        assertEquals(listOf("lend"), calls); assertTrue(r.away.value)
        again.close()
    }

    @Test fun `a device is never offered the Bridge's update for it`() {
        val r = remote().up()
        val tablet = r.device()
        until("it said its version") { tablet.bridgeVersion != null }
        assertTrue(tablet.bridgeVersion, tablet.bridgeVersion!!.startsWith("HXpad"))
        assertFalse(br.app.hxpad.core.BridgeVersion.newer("99.0.0", tablet.bridgeVersion!!)); assertFalse(tablet.bridgeUpdates)
        tablet.close()
    }

    @Test fun `taking the unit back sends the device away and does not wait`() {
        val r = remote(grace = 60_000).up()
        val tablet = r.device()
        until("told") { r.view.value.device != null }
        r.useHere()
        until("back") { !r.away.value }
        assertEquals(listOf("lend", "back"), calls)
        assertThrows(BridgeException::class.java) { repeat(100) { tablet.read(100) } }
    }

    @Test fun `turned off while a device has the unit, it comes back at once`() {
        val r = remote(grace = 60_000).up()
        r.device(); until("told") { r.view.value.device != null }
        r.set(false)
        until("back") { !r.away.value && calls.toList() == listOf("lend", "back") }
    }

    @Test fun `work of this window's is not cut short for a device, which is told so`() {
        val r = remote().up()
        busy = true
        val told = assertThrows(BridgeException::class.java) { r.device() }
        assertTrue(told.message, "at work on the unit" in told.message!!)
        assertEquals(emptyList<String>(), calls); assertFalse(r.away.value)
        busy = false; stuck = true
        assertEquals("a unit not let go in time is told the same way", br.app.hxpad.core.NoUnit.AT_WORK, br.app.hxpad.core.NoUnit.of(assertThrows(BridgeException::class.java) { r.device() }.message!!))
        assertFalse("a unit that was not let go is this window's", r.away.value)
        stuck = false
        r.device().close()
        until("and then it is lent") { "lend" in calls }
    }

    @Test fun `with no unit on this computer's USB, or with one of another device's, it is not turned on`() {
        val r = remote()
        for ((unit, other, why) in listOf(Triple(false, null, br.app.hxpad.Blocked.NO_UNIT), Triple(true, br.app.hxpad.Blocked.ELSEWHERE, br.app.hxpad.Blocked.ELSEWHERE), Triple(true, br.app.hxpad.Blocked.DEMO, br.app.hxpad.Blocked.DEMO))) {
            barred = other; there = unit      // in this order something bars it at every moment: a turn-on still on its way finds no gap
            r.set(true); until("$why") { r.blocked.value == why }
            assertFalse(r.on.value); assertEquals(null, r.view.value.serving)
        }
        barred = null; there = null
        r.up()      // not known is allowed
    }

    @Test fun `left on with no unit it waits, and starts when one is there`() {
        there = false; app.kept("remote").edit().putBoolean("on", true).apply()
        val r = remote()
        until("waits") { r.view.value.waiting }
        Thread.sleep(6000); assertEquals("a later look does not start it", null, r.view.value.serving); assertTrue(r.on.value)
        there = true
        until("by itself") { r.view.value.serving != null && !r.view.value.waiting }
        r.device().close()
    }

    @Test fun `a unit that goes away ends it only after the wait, and with nobody connected`() {
        val r = remote(away = 6000).up(); val port = r.view.value.serving!!.port
        val tablet = r.device(); until("told") { r.view.value.device != null }
        there = false; Thread.sleep(13_000)
        assertEquals("not under who is connected", port, r.view.value.serving?.port)
        assertEquals("and another is told there is none", br.app.hxpad.core.BridgeException.Reason.BUSY, assertThrows(BridgeException::class.java) { r.device() }.reason)
        tablet.close()
        until("ended") { r.view.value.waiting && r.view.value.serving == null }
        assertTrue(r.on.value); until("the unit is this window's again") { !r.away.value }
        there = true
        until("again") { r.view.value.serving != null }
    }

    @Test fun `asked while the cable is out, this window's session is left in peace`() {
        val r = remote().up(); there = false
        assertEquals(br.app.hxpad.core.NoUnit.ABSENT, br.app.hxpad.core.NoUnit.of(assertThrows(BridgeException::class.java) { r.device() }.message!!))
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `another code turns away the old one`() {
        val r = remote().up()
        val old = r.view.value.serving!!
        r.newCode()
        until("another code") { r.view.value.serving?.code.let { it != null && it != old.code } }
        assertThrows(BridgeException::class.java) { NetLink("127.0.0.1", r.view.value.serving!!.port, PairingCode.parse(old.code)!!, "Tablet") }
    }

    @Test fun `the window's own session ends before the device has the unit`() {
        val unit = FakeUnit()
        val vm = HxViewModel(app).quick()
        val r = remote(lend = { vm.lend(); calls += if (unit.closed) "closed" else "still open" }, takeBack = vm::takeBack).up()
        vm.connectTo { unit }
        until("connected") { vm.state.value.link == Link.Connected }
        val tablet = r.device()
        assertEquals(listOf("closed"), calls); assertEquals(Link.NoUnit, vm.state.value.link)
        tablet.close(); until("back") { !r.away.value }
        vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun checked(serving: br.app.hxpad.bridge.gui.Serving) = br.app.hxpad.core.RemoteInstall("127.0.0.1", serving.port, PairingCode.parse(serving.code)!!, "Tablet")
        .run({ java.io.ByteArrayInputStream(br.app.hxpad.core.InstallerFixtures.hxf()) }, "made-up.hxf", false, { false }, {}, {})

    /** A check leaves the unit in its updater, which is none to edit: the install that comes after it was refused as if no unit was there. */
    @Test fun `a firmware is sent to a unit that is in its updater, and a device still finds none to edit`() {
        val r = remote().up()
        assertEquals(br.app.hxpad.core.InstallPhase.CHECKED, checked(r.view.value.serving!!).phase)
        there = false
        assertEquals(br.app.hxpad.core.NoUnit.ABSENT, br.app.hxpad.core.NoUnit.of(assertThrows(BridgeException::class.java) { r.device() }.message!!))
        assertEquals(br.app.hxpad.core.InstallPhase.CHECKED, checked(r.view.value.serving!!).phase)
    }

    @Test fun `a unit left in its updater goes on being served, for the install to be done again`() {
        val r = RemoteControl(app.kept("remote"), { busy }, {}, {}, BridgeOptions(port = 0, bind = "127.0.0.1", announce = false, config = folder, source = UnitSource.FAKE, updates = false), awayMs = 1000, unitHere = { there }, recovering = { true }).also { made += it }
        r.up(); there = false; Thread.sleep(12_000)
        assertTrue(r.view.value.serving != null); assertFalse(r.view.value.waiting)
    }

    @Test fun `a disk that takes nothing does not keep it on`() {
        val dir = File(folder, "full").apply { mkdirs() }; val full = br.app.hxpad.platform.Store(File(dir, "remote.json"))
        val r = RemoteControl(full, { busy }, {}, {}, BridgeOptions(port = 0, bind = "127.0.0.1", announce = false, config = folder, source = UnitSource.FAKE, updates = false), unitHere = { true }).also { made += it }
        r.up(); val port = r.view.value.serving!!.port
        dir.setWritable(false)
        try { org.junit.Assume.assumeTrue("a system where a folder can refuse", runCatching { full.edit().putLong("x", 1).commit() }.isFailure); r.set(false); until("off") { !r.on.value && r.view.value.serving == null } } finally { dir.setWritable(true) }
        // Linux lets go of a port only once whoever listened there has woken up, a moment after it was closed. Asked by taking the
        // port: connecting to one left open fills its queue, and it then seems closed
        until("its port is free", 3000) { runCatching { java.net.ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1")).close() }.isSuccess }
    }
}
