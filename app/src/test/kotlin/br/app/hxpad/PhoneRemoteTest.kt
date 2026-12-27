package br.app.hxpad

import android.app.Notification
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Looper
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.RamRun
import br.app.hxpad.core.RemoteInstall
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The remote control of a phone, with a made-up unit on its USB and the other device on the phone's own address: the service and what it
 * holds, whose the unit is, and what a change of network does. No real USB, Wi-Fi or screen that is off is in it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35])
class PhoneRemoteTest {
    private val app = testApp()
    private val unit = FakeUnit().also { it.buffer = FakeUnit.sample() }
    @Volatile private var plugged = true
    @Volatile private var addresses = listOf(HOME)
    private val announced = CopyOnWriteArrayList<Map<String, String>>()
    private val withdrawn = CopyOnWriteArrayList<Int>()
    private val models = ArrayList<HxViewModel>()
    private val services = ArrayList<ServiceController<RemoteService>>()

    /** the phone's USB, for the remote control */
    private val served = object : ServedUnit {
        override fun present() = plugged
        override fun open() = if (plugged) unit.also { it.again() } else throw UsbFailure(UnitProblem.ABSENT, "no HX Stomp on that device's USB")
    }

    private fun remote(grace: Long = 300) = PhoneRemote.put(PhoneRemote(app, served, { addresses }, { title, port, words -> announced += words + ("title" to title); AutoCloseable { withdrawn += port } },
        BridgeOptions(port = 0, updates = false, install = false, config = File(app.noBackupFilesDir, "remote")), grace))

    @After fun end() {
        services.forEach { runCatching { it.destroy() } }
        PhoneRemote.forget()
        models.forEach { it.lend() }
        while (UnitWork.running.value > 0) UnitWork.end(firmware = true)
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun until(what: String, ms: Long = 20_000, done: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (true) { idle(); if (done()) return; if (System.currentTimeMillis() > end) fail("never happened: $what"); Thread.sleep(10) } }
    private fun PhoneRemote.up() = also { turn(true); until("it serves") { control.view.value.serving != null } }
    private fun PhoneRemote.device(): NetLink { val s = control.view.value.serving!!; return NetLink(s.address, s.port, PairingCode.parse(s.code)!!, "Tablet") }
    private fun service() = Robolectric.buildService(RemoteService::class.java).create().also { services += it }

    /** This phone's own editor, with the same unit on the cable. */
    private fun editor() = HxViewModel(app, cable = object : Cable {
        override fun find() = if (!plugged) null else object : Cable.Plugged { override val allowed = true; override fun open() = unit.also { it.again() }; override fun ask() {} }
        override fun any(ids: List<RamRun.UsbId>) = false
        override fun watch(arrived: (Boolean) -> Unit, gone: () -> Unit) {}
        override fun close() {}
    }).quick().also { models += it }

    // ---- the service

    @Test fun `the service holds the device awake while it is on, says where it is reached and never the code, and lets all go with it`() {
        val r = remote().up()
        until("asked for") { shadowOf(app).peekNextStartedService()?.component?.className == RemoteService::class.java.name }
        val s = service().startCommand(0, 1); val shadow = shadowOf(s.get())
        fun shown() = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).getNotification(2) ?: shadow.lastForegroundNotification
        until("ready") { "127.0.0.1" in shown().extras.getString(Notification.EXTRA_TEXT).orEmpty() }
        val said = shown()
        assertEquals(app.getString(R.string.remote_control), said.extras.getString(Notification.EXTRA_TITLE))
        assertFalse("the code", r.control.view.value.serving!!.code in "${said.extras}")
        assertTrue("it stays", said.flags and Notification.FLAG_ONGOING_EVENT != 0)
        val awake = ShadowPowerManager.getLatestWakeLock(); val wifi = shadowOf(app.getSystemService(android.net.wifi.WifiManager::class.java))
        assertTrue(awake.isHeld); assertEquals(1, wifi.activeLockCount)
        val tablet = r.device()
        until("who") { "Tablet" in shown().extras.getString(Notification.EXTRA_TEXT).orEmpty() }
        assertEquals("asked again, it holds no second lock", 1, s.startCommand(0, 2).let { wifi.activeLockCount })
        // Stop, from the notification
        assertEquals(app.getString(R.string.remote_stop), said.actions.single().title)
        s.withIntent(Intent(app, RemoteService::class.java).setAction(RemoteService.STOP)).startCommand(0, 3)
        until("off") { !r.control.on.value && shadow.isStoppedBySelf }
        assertFalse(awake.isHeld); assertEquals(0, wifi.activeLockCount); assertFalse(RemoteService.runs)
        assertThrows(BridgeException::class.java) { repeat(100) { tablet.read(100) } }
        assertFalse("and it stays off", PhoneRemote.wanted(app))
    }

    @Test fun `a service ended by Android lets the locks go, and is started again only while it is on`() {
        val r = remote().up()
        val s = service(); assertEquals(android.app.Service.START_STICKY, s.get().onStartCommand(null, 0, 1))
        val awake = ShadowPowerManager.getLatestWakeLock(); assertTrue(awake.isHeld)
        s.destroy(); services.clear()
        assertFalse(awake.isHeld); assertEquals(0, shadowOf(app.getSystemService(android.net.wifi.WifiManager::class.java)).activeLockCount)
        r.turn(false); until("off") { !r.control.on.value }
        val again = service().startCommand(0, 1)
        until("nothing to stay for") { shadowOf(again.get()).isStoppedBySelf }
    }

    @Test fun `refused by Android it is turned off and says so, and holds nothing`() {
        val r = remote().up()
        ShadowPowerManager.clearWakeLocks()
        val s = service(); shadowOf(s.get()).setThrowInStartForeground(IllegalStateException("not from the background"))
        s.startCommand(0, 1)
        assertTrue(shadowOf(s.get()).isStoppedBySelf); assertNull(ShadowPowerManager.getLatestWakeLock()); assertFalse(RemoteService.runs)
        until("off") { !r.control.on.value && r.control.view.value.serving == null }
        assertTrue(r.refused.value)
        r.turn(true); until("on") { r.control.on.value }
        assertFalse("turned on again, it is no longer said", r.refused.value)
    }

    @Test fun `nothing starts it when the device is turned on, and a phone that never used it has none`() {
        assertFalse(PhoneRemote.wanted(app))
        @Suppress("DEPRECATION") val asked = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertFalse(android.Manifest.permission.RECEIVE_BOOT_COMPLETED in asked)
        assertTrue(android.Manifest.permission.POST_NOTIFICATIONS in asked)
        val boot = app.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(app.packageName), 0)
        assertEquals(emptyList<String>(), boot.map { it.activityInfo.name })
    }

    @Test fun `opened again it is on as it was left, and the screen may go off while another device has the unit`() {
        val r = remote().up()
        shadowOf(app).clearStartedServices()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup()
        until("its service") { shadowOf(app).peekNextStartedService()?.component?.className == RemoteService::class.java.name }
        fun lit() = a.get().window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        until("the editor's screen stays on") { lit() }
        val tablet = r.device()
        until("and not under another device's editing") { r.control.away.value && !lit() }
        tablet.close()
        until("on again") { !r.control.away.value && lit() }
        a.pause().stop().destroy()
        assertTrue("the screen is gone, and it is not", r.control.on.value && r.control.view.value.serving != null)
        r.device().close()
    }

    // ---- the network

    @Test fun `it is announced as a computer is, and taken back when it ends`() {
        val r = remote().up()
        val s = r.control.view.value.serving!!
        val words = announced.single()
        assertEquals(PairingCode.parse(s.code)!!.id, words["id"]); assertEquals("127.0.0.1", words["a"]); assertEquals("${br.app.hxpad.core.BridgeWire.VERSION}", words["v"])
        assertTrue(words["title"], words["title"]!!.startsWith("HXpad (")); assertFalse("never the code", words.values.any { s.code in it })
        r.turn(false); until("off") { r.control.view.value.serving == null }
        assertEquals(listOf(s.port), withdrawn.toList())
    }

    @Test fun `Android's own announcement is made and withdrawn`() {
        val made = NsdAnnouncer(app).announce("HXpad (x)", 4246, mapOf("v" to "2", "id" to "abc", "a" to "192.168.0.7"))
        assertTrue(made != null); made!!.close(); made.close()
    }

    @Test fun `with no network it waits, and it follows the phone to another one with the same pairing`() {
        addresses = emptyList()
        val r = remote(); r.turn(true)
        until("said") { r.control.view.value.start == StartProblem.NoNetwork }
        addresses = listOf(HOME)
        until("on by itself") { r.control.view.value.serving?.address == "127.0.0.1" }
        val code = r.control.view.value.serving!!.code
        val tablet = r.device()
        addresses = listOf(OTHER)
        Thread.sleep(6000)
        assertTrue("not under who is connected", r.control.view.value.device != null)
        tablet.close()
        until("the other network") { r.control.view.value.serving?.address == OTHER.hostAddress }
        assertEquals(code, r.control.view.value.serving!!.code)
        assertEquals(OTHER.hostAddress, announced.last()["a"])
        r.device().close()
    }

    @Test fun `only private addresses, and never the mobile network's or a VPN's that look like them`() {
        fun at(name: String, vararg a: String, up: Boolean = true, oneToOne: Boolean = false) = PhoneNetwork.Port(name, up, oneToOne, a.map(InetAddress::getByName))
        fun said(vararg p: PhoneNetwork.Port, away: Set<String> = emptySet(), first: Set<String> = emptySet()) = PhoneNetwork.pick(p.toList(), away, first).map { it.hostAddress }
        assertEquals(listOf("192.168.0.7"), said(at("wlan0", "192.168.0.7", "fe80::1", "8.8.8.8"), at("lo", "127.0.0.1")))
        assertEquals("a carrier's own 10.x", emptyList<String>(), said(at("rmnet_data0", "10.20.30.40"), at("ccmni1", "10.1.2.3"), at("seth_x", "10.9.9.9"), away = setOf("seth_x")))
        assertEquals("a VPN", emptyList<String>(), said(at("tun0", "10.8.0.2", oneToOne = true), at("wg0", "10.7.0.2", oneToOne = true)))
        assertEquals("the phone's own hotspot, with the Wi-Fi off", listOf("192.168.43.1"), said(at("rmnet0", "10.20.30.40"), at("ap0", "192.168.43.1"), at("wlan0", up = false)))
        assertEquals("the Wi-Fi goes in the QR code", listOf("192.168.0.7", "192.168.43.1"), said(at("ap0", "192.168.43.1"), at("wlan0", "192.168.0.7"), first = setOf("wlan0")))
    }

    // ---- whose the unit is

    @Test fun `edited from another device over the network, and then here again`() {
        val here = editor(); until("this phone's own session") { here.state.value.link == Link.Connected }
        val r = remote().up(); r.attach(here)
        val s = r.control.view.value.serving!!
        val there = HxViewModel(app, cable = none).quick().also { models += it }
        there.connectBridge(Bridges.Bridge("phone", s.address, s.port, s.code))
        until("the other device has the unit's preset") { there.state.value.link == Link.Connected && there.state.value.blocks.isNotEmpty() }
        assertTrue(r.control.away.value); assertEquals("this one has let it go", Link.NoUnit, here.state.value.link)
        // what this screen does of itself meanwhile (the cable's news, a screen made again) opens nothing
        here.connect(); val made = editor(); Thread.sleep(300)
        assertEquals(Link.NoUnit, here.state.value.link); assertEquals(Link.NoUnit, made.state.value.link)
        assertNull("no update of the Bridge is offered for a phone", there.state.value.bridgeUpdate)
        // edited there
        val block = there.state.value.blocks.first { it.values.firstOrNull() is Mp.F32 }
        there.setValue(block.cell, 0, Mp.F32(0.321f))
        until("the unit has it") { (unit.buffer.blocks.first { it.cell == block.cell }.values[0] as Mp.F32).value == 0.321f }
        there.leaveBridge()
        until("back here") { !r.control.away.value && here.state.value.link == Link.Connected }
        until("with what was edited there") { (here.state.value.blocks.first { it.cell == block.cell }.values[0] as Mp.F32).value == 0.321f }
        here.setValue(block.cell, 0, Mp.F32(0.654f))
        until("and it goes on being edited here") { (unit.buffer.blocks.first { it.cell == block.cell }.values[0] as Mp.F32).value == 0.654f }
        made.lend()
    }

    private val none = object : Cable { override fun find() = null; override fun any(ids: List<RamRun.UsbId>) = false; override fun watch(arrived: (Boolean) -> Unit, gone: () -> Unit) {}; override fun close() {} }

    @Test fun `work of this phone's on the unit is not cut short for a device`() {
        val r = remote().up()
        r.device().let { first -> until("it said its version") { first.bridgeVersion != null }; assertTrue(first.bridgeVersion, first.bridgeVersion!!.startsWith("HXpad.")); assertFalse(first.bridgeUpdates); first.close() }
        until("free") { !r.control.away.value }
        UnitWork.begin(firmware = true)
        val told = assertThrows(BridgeException::class.java) { r.device() }
        assertTrue(told.message, "at work on the unit" in told.message!!)
        assertFalse(r.control.away.value); assertFalse(UnitWork.away.value)
        UnitWork.end(firmware = true)
        r.device().close()
    }

    @Test fun `no firmware is installed through a phone`() {
        val s = remote().up().control.view.value.serving!!
        val e = assertThrows(BridgeException::class.java) { RemoteInstall(s.address, s.port, PairingCode.parse(s.code)!!, "Tablet").run({ ByteArray(8).inputStream() }, "x.hxf", false, { false }, {}, {}) }
        assertEquals(BridgeException.Reason.NO_INSTALL, e.reason)
    }

    @Test fun `with the app's screen gone it goes on, and the unit is no one's when the device leaves`() {
        val here = editor(); until("connected") { here.state.value.link == Link.Connected }
        val r = remote().up(); r.attach(here); r.detach(here)
        val first = r.device(); until("who") { r.control.away.value }
        first.close(); until("free") { !r.control.away.value }
        r.device().close()
    }

    @Test fun `a unit pulled out and plugged in again is found again`() {
        val r = remote().up()
        until("seen") { r.control.view.value.unit == UnitPresence.PRESENT }
        plugged = false
        until("gone") { r.control.view.value.unit == UnitPresence.ABSENT }
        assertThrows(BridgeException::class.java) { r.device() }
        until("why") { r.control.view.value.failure?.problem == UnitProblem.ABSENT }
        plugged = true
        until("back") { r.control.view.value.unit == UnitPresence.PRESENT && r.control.view.value.failure == null }
        r.device().close()
    }

    @Test fun `without the USB's permission Android is asked, once, and the device is told why`() {
        var asked = 0
        val usb = UsbUnit(app) { asked++ }
        assertFalse(usb.present()); assertEquals(UnitProblem.ABSENT, assertThrows(UsbFailure::class.java) { usb.open() }.problem)
        val device = org.robolectric.shadow.api.Shadow.newInstanceOf(UsbDevice::class.java)
        for ((field, value) in listOf("mName" to "/dev/bus/usb/001/002", "mVendorId" to AndroidLink.LINE6, "mProductId" to 0x4246)) org.robolectric.util.ReflectionHelpers.setField(device, field, value)
        shadowOf(app.getSystemService(UsbManager::class.java)).addOrUpdateUsbDevice(device, false)
        assertTrue(usb.present())
        repeat(3) { assertEquals(UnitProblem.ACCESS, assertThrows(UsbFailure::class.java) { usb.open() }.problem) }
        assertEquals("a device that tries again and again opens one window", 1, asked)
    }

    @Test fun `there is one for the app, whatever its screens`() {
        val r = remote(); assertSame(r, PhoneRemote.of(app))
    }

    private companion object { val HOME: InetAddress = InetAddress.getByName("127.0.0.1"); val OTHER: InetAddress = InetAddress.getByName("::1") }
}
