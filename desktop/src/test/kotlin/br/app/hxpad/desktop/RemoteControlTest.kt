package br.app.hxpad.desktop

import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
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
    private val made = ArrayList<RemoteControl>()

    private fun remote(grace: Long = 300, lend: () -> Unit = { if (stuck) error("still at work"); calls += "lend" }, takeBack: () -> Unit = { calls += "back" }) =
        RemoteControl(app.kept("remote"), { busy }, lend, takeBack, BridgeOptions(port = 0, bind = "127.0.0.1", announce = false, config = folder, source = UnitSource.FAKE, updates = false), graceMs = grace).also { made += it }

    @After fun end() { made.forEach { it.close() }; folder.deleteRecursively() }

    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(10) } }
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
}
