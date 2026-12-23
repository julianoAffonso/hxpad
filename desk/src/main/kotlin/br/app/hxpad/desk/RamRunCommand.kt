package br.app.hxpad.desk

import br.app.hxpad.bridge.UsbLink
import br.app.hxpad.core.ControlPort
import br.app.hxpad.core.Link
import br.app.hxpad.core.RamImage
import br.app.hxpad.core.RamRun
import br.app.hxpad.core.RamRunException
import br.app.hxpad.core.Session
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.io.IOException

/** libusb, as much of it as a device's control pipe needs. */
private interface LibUsbControl : Library {
    fun libusb_init(ctx: PointerByReference?): Int
    fun libusb_open_device_with_vid_pid(ctx: Pointer?, vid: Short, pid: Short): Pointer?
    fun libusb_get_configuration(dev: Pointer, config: IntByReference): Int
    fun libusb_set_configuration(dev: Pointer, config: Int): Int
    fun libusb_claim_interface(dev: Pointer, iface: Int): Int
    fun libusb_release_interface(dev: Pointer, iface: Int): Int
    fun libusb_control_transfer(dev: Pointer, requestType: Byte, request: Byte, value: Short, index: Short, data: ByteArray?, length: Short, timeout: Int): Int
    fun libusb_close(dev: Pointer)
}

/** The unit's three USB devices from a computer, through libusb. */
internal class DeskHost : RamRun.Host {
    private val usb = Native.load("usb-1.0", LibUsbControl::class.java).also { it.libusb_init(null) }

    private fun open(id: RamRun.UsbId) = usb.libusb_open_device_with_vid_pid(null, id.vendor.toShort(), id.product.toShort())

    override fun present(id: RamRun.UsbId): Boolean = open(id)?.also { usb.libusb_close(it) } != null

    override fun unit(id: RamRun.UsbId): Link = UsbLink(id.product)

    override fun control(id: RamRun.UsbId): ControlPort {
        val dev = open(id) ?: throw IOException("$id is not on USB")
        val config = IntByReference()
        if (usb.libusb_get_configuration(dev, config) == 0 && config.value == 0) usb.libusb_set_configuration(dev, 1)
        val claimed = usb.libusb_claim_interface(dev, 0) == 0       // requests to the device itself need no interface
        return object : ControlPort {
            override fun out(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int) {
                val n = usb.libusb_control_transfer(dev, requestType.toByte(), request.toByte(), value.toShort(), index.toShort(), data.takeIf { it.isNotEmpty() }, data.size.toShort(), timeoutMs)
                if (n != data.size) throw IOException("$id: request 0x%02x failed ($n)".format(request))
            }

            override fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int): ByteArray {
                val buf = ByteArray(length)
                val n = usb.libusb_control_transfer(dev, requestType.toByte(), request.toByte(), value.toShort(), index.toShort(), buf, length.toShort(), timeoutMs)
                if (n < 0) throw IOException("$id: request 0x%02x failed ($n)".format(request))
                return buf.copyOf(n)
            }

            override fun close() {
                if (claimed) usb.libusb_release_interface(dev, 0)
                usb.libusb_close(dev)
            }
        }
    }
}

private fun usage(): Nothing {
    System.err.println("""usage: ramplan IMAGE.hxf --stock STOCK.hxf [--installed INSTALLED.hxf] [--hook ramboot-hook.bin]
       ramrun  IMAGE.hxf --stock STOCK.hxf [--installed INSTALLED.hxf] [--hook ramboot-hook.bin] [--loader firmware-ramboot.dfu]
  --installed: what the unit holds installed, when that is not the stock firmware
  --hook, --loader: HXtra's tools/ramboot files; taken from HXTRA_DIR when it names a checkout of HXtra
  ramplan touches no device. ramrun runs IMAGE from the unit's RAM: nothing is installed, and turning the unit off and on undoes it.""")
    kotlin.system.exitProcess(2)
}

/** `ramplan` and `ramrun`: a firmware run from the unit's RAM, as HXtra's tools/hxf_ram.py and its ramrun script do it. */
fun ramCommand(args: Array<String>) {
    val options = HashMap<String, String>()
    val files = ArrayList<String>()
    var i = 1
    while (i < args.size) {
        if (args[i].startsWith("--")) { options[args[i].drop(2)] = args.getOrNull(i + 1) ?: usage(); i += 2 } else files += args[i++]
    }
    val image = files.singleOrNull()?.let(::File) ?: usage()
    val stock = options["stock"]?.let(::File) ?: usage()
    val installed = options["installed"]?.let(::File)
    fun hxtra(option: String, name: String): File =
        (options[option]?.let(::File) ?: System.getenv("HXTRA_DIR")?.let { File(it, "tools/ramboot/$name") })?.takeIf { it.isFile }
            ?: run { System.err.println("$name not found: give --$option FILE, or set HXTRA_DIR to a checkout of HXtra"); kotlin.system.exitProcess(2) }
    try {
        val plan = RamImage.plan({ image.inputStream() }, { stock.inputStream() }, installed?.let { f -> { f.inputStream() } }, hxtra("hook", "ramboot-hook.bin").readBytes())
        println("${plan.unit} application: entry 0x%x, ".format(plan.entry) + plan.segments.joinToString(", ") { "0x%x+0x%x".format(it.first, it.second) })
        for (c in plan.changed) println("entry ${c.entry}: 0x%x -> 0x%x bytes, ${c.sectors} sectors (${c.sectors * RamImage.SECTOR / 1024} KiB) in the overlay".format(c.before, c.after))
        if (plan.changed.isEmpty()) println("no entry but the application differs from ${if (installed != null) "what is installed" else "stock"}: no overlay")
        println("overlay ${plan.overlaySectors} sectors in ${plan.runs} runs at 0x%x; write pool ${plan.poolSectors} sectors; SDRAM used up to 0x%x; writes: RAM only".format(plan.table, plan.end))
        println("check of the internal memory: ${plan.checks.sumOf { it.count }} sectors in ${plan.checks.size} pieces")
        println("${plan.bytes / 1024} KiB to send in ${plan.regions.size} regions")
        if (args[0] == "ramplan") return
        val loader = hxtra("loader", "firmware-ramboot.dfu").readBytes()
        val host = DeskHost()
        val back = RamRun.run(host, plan, loader, object : RamRun.Listener {
            private var shown = -1
            override fun stage(stage: RamRun.Stage) {
                shown = -1
                println(when (stage) {
                    RamRun.Stage.Reboot -> "1/3 asking the unit to restart in update mode"
                    RamRun.Stage.Dfu -> "2/3 update mode (${RamRun.DFU}): sending the RAM loader"
                    RamRun.Stage.Loader -> "3/3 the RAM loader (${RamRun.LOADER})"
                    RamRun.Stage.Check -> "    checking what the unit holds installed"
                    RamRun.Stage.Upload -> "    sending the firmware to SDRAM"
                    RamRun.Stage.Start -> "    starting the firmware"
                    RamRun.Stage.Back -> "waiting for the unit to come back on USB"
                })
            }
            override fun progress(fraction: Float) { val tenth = (fraction * 10).toInt(); if (tenth != shown) { shown = tenth; println("    ${tenth * 10}%") } }
            override fun log(text: String) = println("    $text")
        })
        if (!back) { println("the firmware was started, but the unit did not come back on USB in 30 s. Turn it off and on to return to what is installed."); kotlin.system.exitProcess(1) }
        // on USB a few seconds before it answers
        val unit = listOf(RamRun.UNIT, RamRun.UNIT_XL).first { host.present(it) }
        var said: String? = null
        for (attempt in 1..30) {
            said = runCatching { val s = Session(UsbLink(unit.product)); try { s.current().let { "preset ${it.preset} \"${it.name}\"" } } finally { s.close() } }.getOrNull()
            if (said != null) break
            Thread.sleep(1000)
        }
        println(if (said != null) "the unit answers, running from RAM: $said. Turn it off and on to return to what is installed."
            else "the unit is on USB but does not answer. Turn it off and on to return to what is installed.")
        if (said == null) kotlin.system.exitProcess(1)
    } catch (e: RamRunException) {
        System.err.println("ramrun: ${e.message}")
        kotlin.system.exitProcess(1)
    } catch (e: br.app.hxpad.core.ProtocolException) {
        System.err.println("ramrun: ${e.message}")
        kotlin.system.exitProcess(1)
    } catch (e: IOException) {
        System.err.println("ramrun: USB: ${e.message}. If the unit hangs, turn it off and on: nothing was installed.")
        kotlin.system.exitProcess(1)
    }
}
