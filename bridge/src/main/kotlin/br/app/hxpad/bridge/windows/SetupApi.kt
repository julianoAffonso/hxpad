package br.app.hxpad.bridge.windows

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.io.IOException

/**
 * The calls to Windows behind [Prepare]: setupapi, newdev, cfgmgr32, advapi32 and shell32, by name, with their structures written
 * byte by byte at the offsets of 64-bit Windows ([Layout], which the tests check). Nothing is decided here. Not tried on Windows.
 */
internal class SetupApi : Prepare.Devices {
    /** offsets of the structures of setupapi.h and shellapi.h, 64-bit */
    object Layout {
        const val DEVINFO = 32                  // SP_DEVINFO_DATA: cbSize, ClassGuid at 4, DevInst at 20, Reserved at 24
        const val INSTALL_PARAMS = 584          // SP_DEVINSTALL_PARAMS_W
        const val FLAGS = 4
        const val FLAGS_EX = 8
        const val DRIVER_PATH = 60
        const val DRVINFO = 1568                // SP_DRVINFO_DATA_W
        const val DETAIL = 1584                 // SP_DRVINFO_DETAIL_DATA_W
        const val DETAIL_HARDWARE_ID = 1576
        const val SHELL_EXECUTE = 112           // SHELLEXECUTEINFOW
        const val SHELL_PROCESS = 104
    }

    private fun library(name: String) = NativeLibrary.getInstance(name)
    private val setup = library("setupapi")
    private val registry = library("advapi32")
    private fun NativeLibrary.f(name: String): Function = getFunction(name)

    /** a call that answers FALSE when it fails */
    private fun ok(name: String, vararg args: Any?, from: NativeLibrary = setup) {
        if (from.f(name).invokeInt(args) == 0) throw IOException("$name failed (${Native.getLastError()})")
    }

    private fun handle(p: Pointer?): Pointer? = p?.takeIf { Pointer.nativeValue(it) != -1L }

    private fun strings(bytes: ByteArray) = String(bytes, Charsets.UTF_16LE).split('\u0000').filter { it.isNotEmpty() }

    /** every present USB device, with its set and its data, for as long as [work] runs */
    private fun <T> each(work: (set: Pointer, info: Memory) -> T?): List<T> {
        val set = handle(setup.f("SetupDiGetClassDevsW").invokePointer(arrayOf(null, wide("USB"), null, DIGCF_PRESENT or DIGCF_ALLCLASSES))) ?: throw IOException("no device list")
        try {
            val out = ArrayList<T>()
            var i = 0
            while (true) {
                val info = Memory(Layout.DEVINFO.toLong()).apply { clear(); setInt(0, Layout.DEVINFO) }
                if (setup.f("SetupDiEnumDeviceInfo").invokeInt(arrayOf(set, i++, info)) == 0) return out
                work(set, info)?.let { out += it }
            }
        } finally { setup.f("SetupDiDestroyDeviceInfoList").invokeInt(arrayOf(set)) }
    }

    private fun property(set: Pointer, info: Memory, which: Int): List<String> {
        val buf = Memory(4096).apply { clear() }
        val size = IntByReference()
        if (setup.f("SetupDiGetDeviceRegistryPropertyW").invokeInt(arrayOf(set, info, which, null, buf, 4096, size)) == 0) return emptyList()
        return strings(buf.getByteArray(0, size.value.coerceIn(0, 4096)))
    }

    /** a value of the device's own key ([DIREG_DEV]) or of its driver's ([DIREG_DRV]) */
    private fun value(set: Pointer, info: Memory, key: Int, name: String): List<String> {
        val k = handle(setup.f("SetupDiOpenDevRegKey").invokePointer(arrayOf(set, info, DICS_FLAG_GLOBAL, 0, key, KEY_READ))) ?: return emptyList()
        try {
            val buf = Memory(4096).apply { clear() }
            val size = IntByReference(4096)
            if (registry.f("RegQueryValueExW").invokeInt(arrayOf(k, wide(name), null, null, buf, size)) != 0) return emptyList()
            return strings(buf.getByteArray(0, size.value.coerceIn(0, 4096)))
        } finally { registry.f("RegCloseKey").invokeInt(arrayOf(k)) }
    }

    override fun present(): List<Prepare.Node> = each { set, info ->
        Prepare.Node(property(set, info, SPDRP_HARDWAREID), property(set, info, SPDRP_SERVICE).firstOrNull().orEmpty(),
            value(set, info, DIREG_DRV, "InfPath").firstOrNull().orEmpty(), value(set, info, DIREG_DEV, "DeviceInterfaceGUIDs") + value(set, info, DIREG_DEV, "DeviceInterfaceGUID"))
    }

    /** [work] on the device that is [wanted], which is looked for again by its ids */
    private fun <T : Any> on(wanted: Prepare.Node, work: (set: Pointer, info: Memory) -> T): T =
        each { set, info -> if (property(set, info, SPDRP_HARDWAREID) == wanted.ids) work(set, info) else null }.firstOrNull() ?: throw IOException("the device left")

    override fun bind(node: Prepare.Node): Boolean = on(node) { set, info ->
        // the class of "Universal Serial Bus devices", whose list winusb.inf is of
        val guid = wide(USB_DEVICE_CLASS)
        ok("SetupDiSetDeviceRegistryPropertyW", set, info, SPDRP_CLASSGUID, guid, guid.size().toInt())
        val params = Memory(Layout.INSTALL_PARAMS.toLong()).apply { clear(); setInt(0, Layout.INSTALL_PARAMS) }
        ok("SetupDiGetDeviceInstallParamsW", set, info, params)
        params.setInt(Layout.FLAGS.toLong(), params.getInt(Layout.FLAGS.toLong()) or DI_ENUMSINGLEINF)
        params.setInt(Layout.FLAGS_EX.toLong(), params.getInt(Layout.FLAGS_EX.toLong()) or DI_FLAGSEX_ALLOWEXCLUDEDDRVS)
        // the folder is asked of Windows: an environment's SystemRoot is whatever who started this program said
        val folder = Memory(1040).apply { clear() }
        library("kernel32").f("GetSystemWindowsDirectoryW").invokeInt(arrayOf(folder, 260))
        val path = (strings(folder.getByteArray(0, 520)).first() + "\\INF\\winusb.inf\u0000").toByteArray(Charsets.UTF_16LE)
        params.write(Layout.DRIVER_PATH.toLong(), path, 0, path.size)
        ok("SetupDiSetDeviceInstallParamsW", set, info, params)
        ok("SetupDiBuildDriverInfoList", set, info, SPDIT_CLASSDRIVER)
        var i = 0
        var reboot: Boolean? = null
        while (reboot == null) {
            val driver = Memory(Layout.DRVINFO.toLong()).apply { clear(); setInt(0, Layout.DRVINFO) }
            if (setup.f("SetupDiEnumDriverInfoW").invokeInt(arrayOf(set, info, SPDIT_CLASSDRIVER, i++, driver)) == 0) throw IOException("winusb.inf has no WinUsb Device")
            val detail = Memory(8192).apply { clear(); setInt(0, Layout.DETAIL) }
            setup.f("SetupDiGetDriverInfoDetailW").invokeInt(arrayOf(set, info, driver, detail, 8192, null))
            // by the id it is written for, not by its name, which a Windows in another language says in another way
            val id = strings(detail.getByteArray(Layout.DETAIL_HARDWARE_ID.toLong(), 80)).firstOrNull().orEmpty()
            if (!id.equals(WINUSB_ID, ignoreCase = true)) continue
            val asks = IntByReference()
            ok("DiInstallDevice", null, set, info, driver, 0, asks, from = library("newdev"))
            reboot = asks.value != 0
        }
        reboot
    }

    override fun mark(node: Prepare.Node, guids: List<String>) {
        on(node) { set, info ->
            val k = handle(setup.f("SetupDiCreateDevRegKeyW").invokePointer(arrayOf(set, info, DICS_FLAG_GLOBAL, 0, DIREG_DEV, null, null))) ?: throw IOException("the device's key could not be made")
            try {
                val data = wide(guids.joinToString("\u0000") + "\u0000")
                val r = registry.f("RegSetValueExW").invokeInt(arrayOf(k, wide("DeviceInterfaceGUIDs"), 0, REG_MULTI_SZ, data, data.size().toInt()))
                if (r != 0) throw IOException("the device interface could not be written ($r)")
            } finally { registry.f("RegCloseKey").invokeInt(arrayOf(k)) }
        }
    }

    override fun restart(node: Prepare.Node) {
        on(node) { set, info ->
            // SP_PROPCHANGE_PARAMS: the header (size 8, DIF_PROPERTYCHANGE), DICS_PROPCHANGE, DICS_FLAG_CONFIGSPECIFIC, profile 0
            val change = Memory(20).apply { setInt(0, 8); setInt(4, DIF_PROPERTYCHANGE); setInt(8, DICS_PROPCHANGE); setInt(12, DICS_FLAG_CONFIGSPECIFIC); setInt(16, 0) }
            ok("SetupDiSetClassInstallParamsW", set, info, change, 20)
            ok("SetupDiCallClassInstaller", DIF_PROPERTYCHANGE, set, info)
        }
    }

    override fun remove(node: Prepare.Node): Boolean {
        val reboot = on(node) { set, info ->
            val asks = IntByReference()
            ok("DiUninstallDevice", null, set, info, 0, asks, from = library("newdev"))
            asks.value != 0
        }
        val config = library("cfgmgr32")
        val root = IntByReference()
        if (config.f("CM_Locate_DevNodeW").invokeInt(arrayOf(root, null, 0)) == 0) config.f("CM_Reenumerate_DevNode").invokeInt(arrayOf(root.value, 0))
        return reboot
    }

    companion object {
        /** A string as Windows takes it: UTF-16, ended by a zero. */
        fun wide(s: String) = Memory((s.length + 1) * 2L).apply { clear(); val b = s.toByteArray(Charsets.UTF_16LE); if (b.isNotEmpty()) write(0, b, 0, b.size) }

        /** Starts [exe] with [argument] as the administrator and waits: its exit code, or null when the person said no. */
        fun elevate(exe: String, argument: String): Int? {
            val verb = wide("runas"); val file = wide(exe); val args = wide(argument)
            val info = Memory(Layout.SHELL_EXECUTE.toLong()).apply {
                clear(); setInt(0, Layout.SHELL_EXECUTE); setInt(4, SEE_MASK_NOCLOSEPROCESS); setPointer(16, verb); setPointer(24, file); setPointer(32, args); setInt(48, 0)      // hidden
            }
            if (NativeLibrary.getInstance("shell32").getFunction("ShellExecuteExW").invokeInt(arrayOf(info)) == 0) return null
            val process = info.getPointer(Layout.SHELL_PROCESS.toLong()) ?: return Prepare.Outcome.FAILED.code
            val kernel = NativeLibrary.getInstance("kernel32")
            try {
                kernel.getFunction("WaitForSingleObject").invokeInt(arrayOf(process, 180_000))
                val code = IntByReference()
                return if (kernel.getFunction("GetExitCodeProcess").invokeInt(arrayOf(process, code)) == 0) Prepare.Outcome.FAILED.code else code.value
            } finally { kernel.getFunction("CloseHandle").invokeInt(arrayOf(process)) }
        }

        private const val DIGCF_PRESENT = 0x02
        private const val DIGCF_ALLCLASSES = 0x04
        private const val SPDRP_HARDWAREID = 0x01
        private const val SPDRP_SERVICE = 0x04
        private const val SPDRP_CLASSGUID = 0x08
        private const val DICS_FLAG_GLOBAL = 0x01
        private const val DICS_FLAG_CONFIGSPECIFIC = 0x02
        private const val DICS_PROPCHANGE = 3
        private const val DIF_PROPERTYCHANGE = 0x12
        private const val DIREG_DEV = 0x01
        private const val DIREG_DRV = 0x02
        private const val KEY_READ = 0x20019
        private const val REG_MULTI_SZ = 7
        private const val DI_ENUMSINGLEINF = 0x00010000
        private const val DI_FLAGSEX_ALLOWEXCLUDEDDRVS = 0x00000800
        private const val SPDIT_CLASSDRIVER = 1
        private const val SEE_MASK_NOCLOSEPROCESS = 0x40
        private const val USB_DEVICE_CLASS = "{88BAE032-5A81-49F0-BC3D-A4FF138216D6}"
        private const val WINUSB_ID = "USB\\MS_COMP_WINUSB"
    }
}
