package br.app.hxpad.desk

import br.app.hxpad.core.Link
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Session
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/** libusb, as much of it as the unit's two bulk endpoints need. */
private interface LibUsb : Library {
    fun libusb_init(ctx: PointerByReference?): Int
    fun libusb_open_device_with_vid_pid(ctx: Pointer?, vid: Short, pid: Short): Pointer?
    fun libusb_claim_interface(dev: Pointer, iface: Int): Int
    fun libusb_release_interface(dev: Pointer, iface: Int): Int
    fun libusb_bulk_transfer(dev: Pointer, endpoint: Byte, data: ByteArray, length: Int, transferred: IntByReference, timeout: Int): Int
    fun libusb_close(dev: Pointer)
    fun libusb_exit(ctx: Pointer?)
}

/** The HX Stomp's vendor interface from a computer: interface 0, bulk OUT 0x01 and bulk IN 0x81, 512-byte packets. */
class UsbLink : Link {
    private val usb = Native.load("usb-1.0", LibUsb::class.java)
    private val dev: Pointer
    override val mtu = 512

    init {
        usb.libusb_init(null)
        dev = usb.libusb_open_device_with_vid_pid(null, 0x0E41, 0x4246) ?: throw ProtocolException("no HX Stomp on USB")
        if (usb.libusb_claim_interface(dev, 0) != 0) throw ProtocolException("interface 0 is taken: quit HX Edit and Line 6 Updater")
        val end = System.currentTimeMillis() + 500      // stale inbound data, as Line 6 Updater discards it
        while (System.currentTimeMillis() < end) read(100)
    }

    override fun write(data: ByteArray) {
        val n = IntByReference()
        val r = usb.libusb_bulk_transfer(dev, 0x01, data, data.size, n, 5000)
        if (r != 0 || n.value != data.size) throw ProtocolException("bulk OUT failed ($r, ${n.value} of ${data.size})")
    }

    override fun read(timeoutMs: Int): ByteArray {
        val buf = ByteArray(mtu)
        val n = IntByReference()
        val r = usb.libusb_bulk_transfer(dev, 0x81.toByte(), buf, buf.size, n, timeoutMs)
        if (r != 0 && r != -7) throw ProtocolException("bulk IN failed ($r)")        // -7: timeout
        return buf.copyOf(n.value)
    }

    override fun close() {
        usb.libusb_release_interface(dev, 0)
        usb.libusb_close(dev)
        usb.libusb_exit(null)
    }
}

fun main(args: Array<String>) {
    val s = Session(UsbLink())
    try {
        when (args.firstOrNull() ?: "status") {
            "status" -> {
                val c = s.current()
                println("setlist ${c.setlist} preset ${c.preset} \"${c.name}\"")
                for (b in s.preset().blocks) println("  row ${"AB"[b.row]} column ${b.column}: model ${b.model} kind ${b.kind} ${if (b.on) "on" else "off"}, ${b.values.size} values, ${b.shown} shown")
            }
            "presets" -> s.presetNames().forEachIndexed { i, n -> println("%03d  %s".format(i, n)) }
            "select" -> println(s.select(args[1].toInt()))
            "roundtrip" -> {        // the edit buffer read, written back as it came, and read again
                val before = s.preset().encode()
                s.write(br.app.hxpad.core.Preset.decode(before))
                val after = s.preset()
                if (before.contentEquals(after.encode())) println("the edit buffer came back the same (${before.size} bytes)")
                else {
                    val was = br.app.hxpad.core.Preset.decode(before)
                    for ((k, v) in was.sections.entries) {
                        val key = (k as br.app.hxpad.core.Mp.Int).value
                        val now = after.sections[key]
                        if (now != v) println("section $key differs: ${br.app.hxpad.core.Mp.encode(v).size} bytes before, ${now?.let { br.app.hxpad.core.Mp.encode(it).size }} after")
                    }
                    println("blocks the same: ${was.blocks == after.blocks}")
                }
            }
            "raw17" -> println(s.currentRaw().entries.joinToString("\n") { (k, v) -> "  $k = $v" })
            "knob" -> {         // knob CELL INDEX VALUE: a float value, live
                val (cell, index) = args[1].toInt() to args[2].toInt()
                s.setValue(cell, index, br.app.hxpad.core.Mp.F32(args[3].toFloat()))
                Thread.sleep(400)
                val b = s.preset().blocks.first { (if (it.row == 0) 1 else 11) + it.column == cell }
                println("cell $cell value $index is now ${b.values[index]}")
            }
            "on", "off" -> {
                s.setOn(args[1].toInt(), args[0] == "on")
                Thread.sleep(400)
                println(s.preset().blocks.first { (if (it.row == 0) 1 else 11) + it.column == args[1].toInt() }.let { "cell ${args[1]} is ${if (it.on) "on" else "off"}" })
            }
            "extras" -> repeat(args.getOrNull(1)?.toInt() ?: 1) { println(s.extras()); Thread.sleep(200) }
            "global" -> println("global ${args[1]} = ${s.global(args[1].toInt())}")
            "setglobal" -> {        // setglobal ID VALUE: in the type the unit holds for it
                val id = args[1].toInt()
                val now = s.global(id)
                val v = when (now) {
                    is br.app.hxpad.core.Mp.Bool -> br.app.hxpad.core.Mp.Bool(args[2] == "true" || args[2] == "1")
                    is br.app.hxpad.core.Mp.F32 -> br.app.hxpad.core.Mp.F32(args[2].toFloat())
                    else -> br.app.hxpad.core.Mp.Int(args[2].toLong())
                }
                println("global $id was $now")
                println(runCatching { s.setGlobal(id, v); "written" }.getOrElse { it.message })
                println("global $id = ${s.global(id)}")
            }
            else -> println("usage: status | presets | select N | roundtrip | raw17 | knob CELL INDEX VALUE | on CELL | off CELL | extras [N] | global ID | setglobal ID VALUE")
        }
    } finally {
        s.close()
    }
}
