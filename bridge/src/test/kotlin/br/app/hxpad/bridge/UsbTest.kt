package br.app.hxpad.bridge

import br.app.hxpad.core.NoUnit
import br.app.hxpad.core.ProtocolException
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** libusb's place on each system and what the link says when the unit cannot be opened. libusb itself is never loaded: a fake stands in. */
class UsbTest {
    /** A libusb that is no libusb: USB devices as a list of (vendor, product), what opening and claiming answer, and a note of every call. */
    private class FakeUsb(val devices: List<Pair<Int, Int>>, val open: Int = 0, val claim: Int = 0, val listing: Long? = null) : LibUsb {
        val calls = ArrayList<String>()
        val sent = ArrayList<ByteArray>()
        /** what a transfer answers from now on, 0 for well; and how many more times the bus's list shows the devices */
        var fails = 0
        var listings = Int.MAX_VALUE
        private val pointers = devices.indices.map { Pointer(0x1000L + it) }
        private val vid = HashMap<Long, Pair<Int, Int>>().also { m -> devices.forEachIndexed { i, d -> m[0x1000L + i] = d } }

        override fun libusb_get_version(): Pointer = Memory(32)
        override fun libusb_init(ctx: PointerByReference?): Int { calls += "init"; return 0 }
        override fun libusb_exit(ctx: Pointer?) { calls += "exit" }
        override fun libusb_get_device_list(ctx: Pointer?, list: PointerByReference): Long {
            calls += "list"
            listing?.let { return it }
            if (listings-- <= 0) { list.value = Memory(Native.POINTER_SIZE.toLong()).also { it.clear() }; return 0 }
            val m = Memory(Native.POINTER_SIZE * (devices.size + 1L)).also { it.clear() }
            pointers.forEachIndexed { i, p -> m.setPointer(i * Native.POINTER_SIZE.toLong(), p) }
            list.value = m
            return devices.size.toLong()
        }
        override fun libusb_free_device_list(list: Pointer, unrefDevices: Int) { calls += "free" }
        override fun libusb_get_device_descriptor(dev: Pointer, descriptor: Pointer): Int {
            val (v, p) = vid.getValue(Pointer.nativeValue(dev))
            descriptor.setShort(8, v.toShort()); descriptor.setShort(10, p.toShort())
            return 0
        }
        override fun libusb_open(dev: Pointer, handle: PointerByReference): Int {
            calls += "open"
            if (open == 0) handle.value = Pointer(0x2000L)
            return open
        }
        override fun libusb_set_auto_detach_kernel_driver(handle: Pointer, enable: Int): Int { calls += "detach"; return -12 }
        override fun libusb_claim_interface(dev: Pointer, iface: Int): Int { calls += "claim"; return claim }
        override fun libusb_release_interface(dev: Pointer, iface: Int): Int { calls += "release"; return 0 }
        override fun libusb_bulk_transfer(dev: Pointer, endpoint: Byte, data: ByteArray, length: Int, transferred: IntByReference, timeout: Int): Int {
            if (fails != 0) { transferred.value = 0; return fails }
            if (endpoint == 0x01.toByte()) { sent += data.copyOf(length); transferred.value = length; return 0 }
            transferred.value = 0
            Thread.sleep(minOf(timeout, 20).toLong())
            return -7
        }
        /** what the control requests answer, in turn */
        val answers = ArrayDeque<Int>()
        val requests = ArrayList<String>()
        override fun libusb_control_transfer(dev: Pointer, requestType: Byte, request: Byte, value: Short, index: Short, data: ByteArray?, length: Short, timeout: Int): Int {
            requests += "%02x %d %d %d %d %d".format(requestType, request, value, index, length, timeout)
            return answers.removeFirst()
        }
        override fun libusb_close(dev: Pointer) { calls += "close" }
    }

    private val stomp = 0x0E41 to 0x4246
    private fun problem(usb: LibUsb, os: Os = Os.LINUX): String {
        try { UsbLink(usb = usb, os = os).close() } catch (e: ProtocolException) { return e.message!! }
        fail("it opened"); throw AssertionError()
    }

    /** What a computer answers reaches a person as one of the app's own sentences: each reason here is known there by its words. */
    @Test fun `every reason has its own sentence on the device`() {
        val means = mapOf(UnitProblem.BUSY to NoUnit.TAKEN, UnitProblem.DRIVER to NoUnit.DRIVER, UnitProblem.ABSENT to NoUnit.ABSENT, UnitProblem.OTHER to NoUnit.OTHER)
        for (os in Os.entries) for (code in listOf(-1, -3, -4, -5, -6, -12)) for (said in listOf(UsbProblem.opening(code, os), UsbProblem.claiming(code, os))) {
            val expected = when (val p = UnitProblem.of(code, os)) {
                UnitProblem.ACCESS -> if (os == Os.LINUX) NoUnit.ACCESS else NoUnit.TAKEN        // a Mac refuses while another program has it
                UnitProblem.DRIVER -> if (os == Os.WINDOWS) NoUnit.DRIVER else NoUnit.OTHER       // Prepare Windows is for Windows
                else -> means.getValue(p)
            }
            assertEquals("$os $code: $said", expected, NoUnit.of(said))
        }
        assertEquals(NoUnit.ABSENT, NoUnit.of("no HX Stomp on USB")); assertEquals(NoUnit.OTHER, NoUnit.of(""))
    }

    private fun failing(code: Int, seen: Int, what: (UsbLink) -> Unit): ProtocolException.Limit {
        val usb = FakeUsb(listOf(stomp)); val link = UsbLink(usb = usb)
        usb.fails = code; usb.listings = seen
        try { what(link) } catch (e: ProtocolException) { assertTrue(e.message, "($code" in e.message!!); return e.limit } finally { link.close() }
        fail("it did not fail"); throw AssertionError()
    }

    @Test fun `a transfer that fails with the unit off the bus is the unit gone, at once or a moment later`() {
        for (what in listOf<(UsbLink) -> Unit>({ it.read(10) }, { it.write(ByteArray(8)) })) {
            for (code in listOf(-1, -4, -9)) assertEquals("$code", ProtocolException.Limit.GONE, failing(code, 0, what))
            assertEquals("still listed a moment", ProtocolException.Limit.GONE, failing(-1, 4, what))
            assertEquals("said by libusb itself", ProtocolException.Limit.GONE, failing(-4, Int.MAX_VALUE, what))
        }
    }

    @Test fun `a unit is woken with a GET_STATUS, and no more once closed or gone`() {
        val usb = FakeUsb(listOf(stomp)); val link = UsbLink(usb = usb)
        usb.answers.addAll(listOf(-7, 2, -4))
        assertFalse(link.wake()); assertTrue(link.wake()); assertTrue("gone: none will answer", link.wake())
        assertEquals(List(3) { "80 0 0 0 2 80" }, usb.requests)
        link.close()
        assertTrue(link.wake())
        assertEquals(3, usb.requests.size)
    }

    @Test fun `one that fails with the unit still there did not answer`() {
        assertEquals(ProtocolException.Limit.SILENT, failing(-1, Int.MAX_VALUE) { it.read(10) })
    }

    // --- where libusb is

    @Test fun libusbIsLookedForWhereEachSystemKeepsIt() {
        val none = { _: String -> null }
        val all = { _: String -> true }
        val mac = LibUsbLocator.candidates(Os.MAC, "aarch64", none, none, all)
        fun at(path: String) = File(path).path       // with the separators of the system the test runs on
        assertEquals(at("/opt/homebrew/lib/libusb-1.0.dylib"), mac.first())
        assertTrue(at("/usr/local/lib/libusb-1.0.dylib") in mac)
        val arm = LibUsbLocator.candidates(Os.LINUX, "aarch64", none, none, all)
        assertEquals(at("/usr/lib/aarch64-linux-gnu/libusb-1.0.so.0"), arm.first())
        assertFalse(arm.any { "x86_64" in it })
        val x64 = LibUsbLocator.candidates(Os.LINUX, "amd64", none, none, all)
        assertEquals(at("/usr/lib/x86_64-linux-gnu/libusb-1.0.so.0"), x64.first())
        val win = LibUsbLocator.candidates(Os.WINDOWS, "amd64", none, none, all)
        assertEquals(listOf("usb-1.0", "libusb-1.0"), win)       // the DLL comes with the package: its folder is the first place
    }

    @Test fun thePackagesOwnCopyComesBeforeTheSystemsAndAnOverrideBeforeBoth() {
        val props = mapOf("hxpad.libdir" to "/app/dir")
        val c = LibUsbLocator.candidates(Os.WINDOWS, "amd64", props::get, { null }, { true })
        assertEquals(File("/app/dir", "libusb-1.0.dll").path, c.first())
        val o = LibUsbLocator.candidates(Os.MAC, "aarch64", (props + ("hxpad.libusb" to "/mine/libusb.dylib"))::get, { null }, { true })
        assertEquals(listOf("/mine/libusb.dylib", File("/app/dir", "libusb-1.0.dylib").path), o.take(2))
        val e = LibUsbLocator.candidates(Os.MAC, "aarch64", { null }, { if (it == "HXPAD_LIBUSB") "/env/libusb.dylib" else null }, { false })
        assertEquals("/env/libusb.dylib", e.first())
        // a file that is not there is not tried, but the bare names are left to the system
        assertEquals(listOf("/env/libusb.dylib", "usb-1.0"), e.take(2))
        assertTrue(e.none { it.startsWith("/opt") })
    }

    @Test fun osNamesAreRecognised() {
        assertEquals(Os.MAC, Os.of("Mac OS X"))
        assertEquals(Os.WINDOWS, Os.of("Windows 11"))
        assertEquals(Os.LINUX, Os.of("Linux"))
    }

    // --- opening the unit

    @Test fun aUnitThatIsNotThereIsToldSoAndNothingIsLeftOpen() {
        val usb = FakeUsb(listOf(0x1234 to 0x4246, 0x0E41 to 0x9999))        // another vendor's, and a Line 6 with another product
        assertEquals("no HX Stomp on USB", problem(usb))
        assertFalse("open" in usb.calls)
        assertEquals(usb.calls.count { it == "init" }, usb.calls.count { it == "exit" })
        assertEquals(usb.calls.count { it == "list" }, usb.calls.count { it == "free" })
    }

    @Test fun aUnitThatIsThereButRefusesSaysWhatToDoOnEachSystem() {
        val usb = { FakeUsb(listOf(stomp), open = UsbProblem.ACCESS) }
        assertTrue(problem(usb(), Os.LINUX).contains("udev"))
        assertTrue(problem(usb(), Os.MAC).contains("quit HX Edit"))
        // Windows refuses the second program, and finds no interface where it gave no driver
        assertTrue(problem(usb(), Os.WINDOWS).contains("quit HX Edit"))
        for (code in listOf(UsbProblem.NOT_SUPPORTED, UsbProblem.NOT_FOUND)) assertTrue(problem(FakeUsb(listOf(stomp), open = code), Os.WINDOWS).contains("--prepare-windows"))
        assertEquals(UnitProblem.BUSY, UnitProblem.of(UsbProblem.ACCESS, Os.WINDOWS))
        assertEquals(UnitProblem.DRIVER, UnitProblem.of(UsbProblem.NOT_FOUND, Os.WINDOWS))
        assertEquals(UnitProblem.ACCESS, UnitProblem.of(UsbProblem.ACCESS, Os.LINUX))
        for ((code, problem) in listOf(0 to null, UsbProblem.BUSY to UnitProblem.BUSY)) {
            val p = FakeUsb(listOf(stomp), claim = code)
            assertEquals(problem, runCatching { UsbLink.probe(p, Os.WINDOWS) }.exceptionOrNull()?.let { (it as UsbFailure).problem })
            assertEquals(p.calls.count { it == "init" }, p.calls.count { it == "exit" })
            assertTrue("close" in p.calls && "bulk" !in p.calls.joinToString())
        }
        assertTrue(problem(FakeUsb(listOf(stomp), open = -99)).contains("-99"))
        val u = usb()
        problem(u)
        assertFalse("claim" in u.calls)
        assertEquals(u.calls.count { it == "init" }, u.calls.count { it == "exit" })
    }

    @Test fun aUnitAnotherProgramHasIsToldSoAndLetGo() {
        val usb = FakeUsb(listOf(0x1234 to 1, stomp), claim = UsbProblem.BUSY)
        assertEquals("interface 0 is taken: quit HX Edit and Line 6 Updater", problem(usb))
        assertEquals(1, usb.calls.count { it == "close" })      // the handle is given back
        assertEquals(usb.calls.count { it == "init" }, usb.calls.count { it == "exit" })
    }

    @Test fun aUnitThatOpensCarriesBulkTransfersAndIsClosedInOrder() {
        val usb = FakeUsb(listOf(stomp))
        val link = UsbLink(usb = usb, os = Os.LINUX)
        assertEquals(512, link.mtu)
        link.write(byteArrayOf(1, 2, 3))
        assertEquals(listOf(listOf<Byte>(1, 2, 3)), usb.sent.map { it.toList() })
        assertEquals(0, link.read(10).size)
        link.close()
        assertEquals(listOf("release", "close", "exit"), usb.calls.takeLast(3))
    }

    @Test fun lookingForTheUnitDoesNotOpenIt() {
        val there = FakeUsb(listOf(0x1234 to 1, stomp))
        assertTrue(UsbLink.present(usb = there))
        assertFalse("open" in there.calls)
        assertFalse(UsbLink.present(usb = FakeUsb(listOf(0x1234 to 1))))
        assertFalse(UsbLink.present(usb = FakeUsb(emptyList(), listing = -1)))
        assertEquals(there.calls.count { it == "init" }, there.calls.count { it == "exit" })
    }
}
