package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.testApp
import br.app.hxpad.platform.writes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream

/** What of the session is Android's own: its USB permission and its service. The rest is in shared/src/test (HxViewModelTest), for both versions. */
@RunWith(RobolectricTestRunner::class)
class AndroidSessionTest {
    private val app = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", error \"${st.error}\")"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected } }
    private fun into(uri: Uri) = app.writes(uri, ByteArrayOutputStream())

    @Test fun `a transfer that failed is a cable pulled only when the unit leaves the bus`() {
        var looks = 0
        assertEquals(br.app.hxpad.core.ProtocolException.Limit.GONE, AndroidLink.lost("x", 2000) { looks++ < 3 }.limit)
        assertEquals(br.app.hxpad.core.ProtocolException.Limit.SILENT, AndroidLink.lost("x", 120) { true }.limit)
    }

    @Test fun `the unit's USB refused by the user is not asked for again until they say so`() {
        val device = org.robolectric.shadow.api.Shadow.newInstanceOf(android.hardware.usb.UsbDevice::class.java)
        for ((field, value) in listOf("mName" to "/dev/bus/usb/001/002", "mVendorId" to AndroidLink.LINE6, "mProductId" to 0x4246)) org.robolectric.util.ReflectionHelpers.setField(device, field, value)
        val usb = app.getSystemService(android.content.Context.USB_SERVICE) as android.hardware.usb.UsbManager
        shadowOf(usb).addOrUpdateUsbDevice(device, false)
        var asked = 0
        vm.askPermission = { asked++ }
        vm.connect()
        assertEquals(1, asked)
        fun answer(granted: Boolean) {
            app.sendBroadcast(android.content.Intent(HxViewModel.PERMISSION).setPackage(app.packageName).putExtra(android.hardware.usb.UsbManager.EXTRA_PERMISSION_GRANTED, granted))
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        answer(false)
        assertEquals("the window does not come back by itself", 1, asked)
        assertEquals(Link.NeedsPermission, st.link)
        vm.connect()
        assertEquals("Try again asks", 2, asked)
    }

    @Test fun `a backup asks Android to keep the app alive until it ends`() {
        connect()
        shadowOf(app).clearStartedServices()
        unit.slow[FakeUnit.LIBRARIAN to 0x04] = 20
        val uri = Uri.parse("content://test/backup.zip")
        into(uri); vm.backup(uri)
        until("asked") { UnitWork.running.value == 1 }
        until("the service") { shadowOf(app).peekNextStartedService()?.component?.className == WorkService::class.java.name }
        until("said") { st.backupResult == "ok" }
        until("over") { UnitWork.running.value == 0 }
    }
}
