package br.app.hxpad.bridge

import br.app.hxpad.core.Link
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Wire
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File

/** libusb, as much of it as the unit's two bulk endpoints need, and a request to wake it. */
interface LibUsb : Library {
    /** a struct of four 16-bit numbers (major, minor, micro, nano) and two strings; no USB is touched */
    fun libusb_get_version(): Pointer
    fun libusb_init(ctx: PointerByReference?): Int
    fun libusb_exit(ctx: Pointer?)
    /** the number of devices, or a negative error; the list is an array of device pointers ended by null */
    fun libusb_get_device_list(ctx: Pointer?, list: PointerByReference): Long
    fun libusb_free_device_list(list: Pointer, unrefDevices: Int)
    /** the 18 bytes of the device descriptor into [descriptor] */
    fun libusb_get_device_descriptor(dev: Pointer, descriptor: Pointer): Int
    fun libusb_open(dev: Pointer, handle: PointerByReference): Int
    fun libusb_set_auto_detach_kernel_driver(handle: Pointer, enable: Int): Int
    fun libusb_claim_interface(dev: Pointer, iface: Int): Int
    fun libusb_release_interface(dev: Pointer, iface: Int): Int
    fun libusb_bulk_transfer(dev: Pointer, endpoint: Byte, data: ByteArray, length: Int, transferred: IntByReference, timeout: Int): Int
    fun libusb_control_transfer(dev: Pointer, requestType: Byte, request: Byte, value: Short, index: Short, data: ByteArray?, length: Short, timeout: Int): Int
    fun libusb_close(dev: Pointer)
}

/**
 * Where libusb is, on each system, without a path written into the program. The places, in the order they are tried:
 * a file named by `-Dhxpad.libusb=FILE` or the environment's HXPAD_LIBUSB; the one that came in the package, next to the
 * program (`-Dhxpad.libdir`, which the package's launcher sets); the places the system's package manager puts it; at last
 * the bare name, left to the system's own search.
 *
 * libusb is LGPL-2.1 and is loaded as a separate file, as it came from its project: whoever wants another build puts it in
 * one of the first two places.
 */
object LibUsbLocator {
    fun candidates(
        os: Os, arch: String, property: (String) -> String?, env: (String) -> String?, exists: (String) -> Boolean = { File(it).isFile },
    ): List<String> {
        val names = when (os) {
            Os.MAC -> listOf("libusb-1.0.dylib", "libusb-1.0.0.dylib")
            Os.LINUX -> listOf("libusb-1.0.so.0", "libusb-1.0.so")
            Os.WINDOWS -> listOf("libusb-1.0.dll")
        }
        val dirs = ArrayList<String>()
        property("hxpad.libdir")?.takeIf { it.isNotEmpty() }?.let { dirs += it }
        dirs += when (os) {
            Os.MAC -> listOf("/opt/homebrew/lib", "/usr/local/lib", "/opt/local/lib")      // Homebrew on Apple silicon, on Intel, MacPorts
            Os.LINUX -> {
                val triplet = if (arch.contains("aarch64") || arch.contains("arm64")) "aarch64-linux-gnu" else "x86_64-linux-gnu"
                listOf("/usr/lib/$triplet", "/lib/$triplet", "/usr/lib64", "/usr/lib", "/usr/local/lib")
            }
            Os.WINDOWS -> emptyList()
        }
        val out = ArrayList<String>()
        (property("hxpad.libusb") ?: env("HXPAD_LIBUSB"))?.takeIf { it.isNotEmpty() }?.let { out += it }
        for (d in dirs) for (n in names) File(d, n).path.let { if (exists(it)) out += it }
        out += listOf("usb-1.0") + names.map { it.removeSuffix(".dylib").removeSuffix(".dll").removeSuffix(".so.0").removeSuffix(".so") }.distinct()
        return out.distinct()
    }

    fun hint(os: Os) = when (os) {
        Os.MAC -> "libusb is not on this Mac (brew install libusb), and the package's own copy did not load"
        Os.LINUX -> "libusb is not on this computer (sudo apt install libusb-1.0-0, or your system's package of the same name)"
        Os.WINDOWS -> "libusb-1.0.dll is not next to the program: reinstall the package, or put the DLL from libusb.info in the program's app folder"
    }

    /** The first of the places that loads, and which it was. A LinkageError, with every failure told, when none does. */
    fun find(os: Os = Os.current()): Pair<LibUsb, String> = find(LibUsb::class.java, os)

    /** The same library seen through another set of its functions. */
    fun <T : Library> find(functions: Class<T>, os: Os = Os.current()): Pair<T, String> {
        val tried = ArrayList<String>()
        for (c in candidates(os, System.getProperty("os.arch").orEmpty(), System::getProperty, System::getenv)) {
            try { return Native.load(c, functions) to c } catch (e: LinkageError) { tried += c }
        }
        throw UnsatisfiedLinkError(hint(os) + " (tried: ${tried.joinToString()})")
    }

    fun load(os: Os = Os.current()): LibUsb = find(os).first

    /** `bridge --check-libusb`: whether libusb loads, from where, which version. Loads the library and asks its version; no USB is touched. */
    fun check(out: java.io.PrintStream, os: Os = Os.current()): Int {
        val (usb, where) = try { find(os) } catch (e: LinkageError) { out.println(e.message); return 1 }
        val v = usb.libusb_get_version()
        out.println("libusb ${v.getShort(0)}.${v.getShort(2)}.${v.getShort(4)} loaded from $where")
        return 0
    }
}

/** What libusb's number means for a screen. */
fun UnitProblem.Companion.of(code: Int, os: Os = Os.current()): UnitProblem = when (code) {
    UsbProblem.BUSY -> UnitProblem.BUSY
    // Windows' WinUSB lets one program in: the next is refused access
    UsbProblem.ACCESS -> if (os == Os.WINDOWS) UnitProblem.BUSY else UnitProblem.ACCESS
    // and libusb finds no interface where Windows gave it no driver libusb knows
    UsbProblem.NOT_FOUND -> if (os == Os.WINDOWS) UnitProblem.DRIVER else UnitProblem.OTHER
    UsbProblem.NOT_SUPPORTED -> UnitProblem.DRIVER
    UsbProblem.NO_DEVICE -> UnitProblem.ABSENT
    else -> UnitProblem.OTHER
}

/** What libusb's error numbers mean to whoever is at the computer: what to do, not what the number is. */
object UsbProblem {
    private const val NO_DRIVER = "Windows has no driver for the HX Stomp's control interface: on that computer, use Prepare Windows (hxpad-bridge-cli --prepare-windows, or what the program there offers)"
    const val ACCESS = -3
    const val NO_DEVICE = -4
    const val NOT_FOUND = -5
    const val BUSY = -6
    const val NOT_SUPPORTED = -12

    fun opening(code: Int, os: Os): String = when (code) {
        ACCESS -> when (os) {
            Os.LINUX -> "USB access refused: this user may not open the HX Stomp. Install the udev rule (60-hxpad-bridge.rules, in docs/BRIDGE.md), unplug the unit and plug it in again; or run the bridge as root to test"
            Os.MAC -> "USB access refused by the system: another program may have the unit (quit HX Edit, Line 6 Updater and any program that uses it)"
            Os.WINDOWS -> "another program has the HX Stomp: quit HX Edit, Line 6 Updater and HXpad (Windows lets one program at a time use it)"
        }
        NOT_SUPPORTED -> if (os == Os.WINDOWS) NO_DRIVER else "this system cannot open the HX Stomp through libusb (error $code)"
        NOT_FOUND -> if (os == Os.WINDOWS) NO_DRIVER else "libusb could not open the HX Stomp (error $code)"
        NO_DEVICE -> "the HX Stomp left the USB port while it was being opened"
        BUSY -> "the HX Stomp is in use by another program: quit HX Edit and Line 6 Updater"
        else -> "libusb could not open the HX Stomp (error $code)"
    }

    fun claiming(code: Int, os: Os): String = when (code) {
        BUSY -> "interface 0 is taken: quit HX Edit and Line 6 Updater"
        ACCESS -> opening(ACCESS, os)
        NOT_SUPPORTED -> opening(NOT_SUPPORTED, os)
        NOT_FOUND -> if (os == Os.WINDOWS) NO_DRIVER else "libusb could not take the HX Stomp's interface 0 (error $code)"
        NO_DEVICE -> "the HX Stomp left the USB port"
        else -> "libusb could not take the HX Stomp's interface 0 (error $code)"
    }
}

/**
 * The HX Stomp's vendor interface from a computer: interface 0, bulk OUT 0x01 and bulk IN 0x81, 512-byte packets.
 * [usb] and [os] are the tests' way in; nothing else passes them.
 */
class UsbLink(private val product: Int = PRODUCT, private val usb: LibUsb = LibUsbLocator.load(), os: Os = Os.current()) : Link {
    private val dev: Pointer
    override val mtu = 512
    /** held by a wake, so that the handle is not closed under it */
    private val waking = Any()
    private var closed = false

    init {
        usb.libusb_init(null)
        var h: Pointer? = null
        try {
            val handle = openDevice(usb, product, os)
            h = handle
            usb.libusb_set_auto_detach_kernel_driver(handle, 1)         // Linux's own driver, if it holds the interface; the others say "not supported"
            val claimed = usb.libusb_claim_interface(handle, 0)
            if (claimed != 0) throw UsbFailure(UnitProblem.of(claimed, os), UsbProblem.claiming(claimed, os))
            dev = handle
            val end = System.currentTimeMillis() + 500      // stale inbound data, as Line 6 Updater discards it
            while (System.currentTimeMillis() < end) read(100)
        } catch (e: Throwable) {
            h?.let { runCatching { usb.libusb_close(it) } }
            usb.libusb_exit(null)
            throw e
        }
    }

    override fun write(data: ByteArray) {
        val n = IntByReference()
        val r = usb.libusb_bulk_transfer(dev, 0x01, data, data.size, n, 5000)
        if (r != 0 || n.value != data.size) throw lost(r, "bulk OUT failed ($r, ${n.value} of ${data.size})")
    }

    override fun read(timeoutMs: Int): ByteArray {
        val buf = ByteArray(mtu)
        val n = IntByReference()
        val r = usb.libusb_bulk_transfer(dev, 0x81.toByte(), buf, buf.size, n, timeoutMs)
        if (r != 0 && r != -7) throw lost(r, "bulk IN failed ($r)")        // -7: timeout
        return buf.copyOf(n.value)
    }

    override fun wake(): Boolean = synchronized(waking) {
        if (closed) return true
        val r = usb.libusb_control_transfer(dev, 0x80.toByte(), 0, 0, 0, ByteArray(2), 2, Wire.WAKE_TIMEOUT_MS)
        r >= 0 || r == NO_DEVICE
    }

    /**
     * A transfer that failed: with the unit off the bus it is gone (the cable, its power), and the list may show that a moment after
     * the failure, which a Mac tells as an error of input or output (28/12/2026); with it still there it did not answer.
     */
    private fun lost(code: Int, what: String): ProtocolException {
        val end = System.currentTimeMillis() + if (looked) 0 else LOOK_MS
        looked = true
        while (code != NO_DEVICE && present(product, usb)) {
            if (System.currentTimeMillis() >= end) return ProtocolException(what, ProtocolException.Limit.SILENT)
            Thread.sleep(50)
        }
        return ProtocolException(what, ProtocolException.Limit.GONE)
    }
    private var looked = false

    override fun close() = synchronized(waking) {
        closed = true
        usb.libusb_release_interface(dev, 0)
        usb.libusb_close(dev)
        usb.libusb_exit(null)
    }

    companion object {
        const val VENDOR = 0x0E41
        const val PRODUCT = 0x4246
        private const val NO_DEVICE = -4
        private const val LOOK_MS = 1500L

        /** The unit's device, found and opened. Told apart: not there at all, and there but not openable. */
        private fun openDevice(usb: LibUsb, product: Int, os: Os): Pointer {
            val list = PointerByReference()
            val count = usb.libusb_get_device_list(null, list)
            if (count < 0) throw ProtocolException("libusb could not list the USB devices (error $count)")
            try {
                val desc = Memory(18)
                for (i in 0 until count.toInt()) {
                    val d = list.value.getPointer(i * Native.POINTER_SIZE.toLong()) ?: break
                    if (usb.libusb_get_device_descriptor(d, desc) != 0) continue
                    if ((desc.getShort(8).toInt() and 0xFFFF) != VENDOR || (desc.getShort(10).toInt() and 0xFFFF) != product) continue
                    val handle = PointerByReference()
                    val r = usb.libusb_open(d, handle)
                    if (r != 0) throw UsbFailure(UnitProblem.of(r, os), UsbProblem.opening(r, os))
                    return handle.value
                }
            } finally {
                usb.libusb_free_device_list(list.value, 1)
            }
            throw UsbFailure(UnitProblem.ABSENT, "no HX Stomp on USB")
        }

        /** Opens the unit and its interface 0 and lets them go, with nothing sent or read; a [UsbFailure] says why not. */
        fun probe(usb: LibUsb, os: Os = Os.current(), product: Int = PRODUCT) {
            usb.libusb_init(null)
            try {
                val handle = openDevice(usb, product, os)
                try {
                    val claimed = usb.libusb_claim_interface(handle, 0)
                    if (claimed != 0) throw UsbFailure(UnitProblem.of(claimed, os), UsbProblem.claiming(claimed, os))
                    usb.libusb_release_interface(handle, 0)
                } finally { usb.libusb_close(handle) }
            } finally { usb.libusb_exit(null) }
        }

        /** Whether the unit is on the USB port. It only looks at the list: the unit is not opened, so a program that has it is not disturbed. */
        fun present(product: Int = PRODUCT, usb: LibUsb): Boolean = classOf(VENDOR, product, usb) != null

        /** The device class of the first such device on the list, null when there is none. The running unit's is 0xEF, its updater's 0. Nothing is opened. */
        fun classOf(vendor: Int, product: Int, usb: LibUsb): Int? {
            usb.libusb_init(null)
            try {
                val list = PointerByReference()
                val count = usb.libusb_get_device_list(null, list)
                if (count < 0) return null
                try {
                    val desc = Memory(18)
                    for (i in 0 until count.toInt()) {
                        val d = list.value.getPointer(i * Native.POINTER_SIZE.toLong()) ?: break
                        if (usb.libusb_get_device_descriptor(d, desc) == 0 &&
                            (desc.getShort(8).toInt() and 0xFFFF) == vendor && (desc.getShort(10).toInt() and 0xFFFF) == product) return desc.getByte(4).toInt() and 0xFF
                    }
                    return null
                } finally {
                    usb.libusb_free_device_list(list.value, 1)
                }
            } finally {
                usb.libusb_exit(null)
            }
        }
    }
}
