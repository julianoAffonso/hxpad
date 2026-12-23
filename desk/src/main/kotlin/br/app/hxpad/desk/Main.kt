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
class UsbLink(product: Int = 0x4246) : Link {
    private val usb = Native.load("usb-1.0", LibUsb::class.java)
    private val dev: Pointer
    override val mtu = 512

    init {
        usb.libusb_init(null)
        dev = usb.libusb_open_device_with_vid_pid(null, 0x0E41, product.toShort()) ?: throw ProtocolException("no HX Stomp on USB")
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
    if (args.firstOrNull() in setOf("ramplan", "ramrun")) return ramCommand(args)       // these open the devices themselves
    if (args.firstOrNull() == "bridge") return Bridge.run(args.drop(1))     // serves the unit to the app over the network; opens it only then
    // a unit held against the catalog of its firmware (StockRun.kt); sweep --files opens no unit
    if (args.firstOrNull() == "sweep") return StockRun.sweep(args.toList()) { Session(UsbLink()) }
    if (args.firstOrNull() == "foreign") return StockRun.foreign(args.toList()) { Session(UsbLink()) }
    if (args.firstOrNull() == "smoke") return StockRun.smoke(args.toList()) { Session(UsbLink()) }
    val s = Session(UsbLink())
    try {
        when (args.firstOrNull() ?: "status") {
            "firmware" -> println(StockRun.describe(StockRun.firmware(s)))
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
            "buildinfo" -> println(s.buildInfo() ?: "this firmware does not tell what it has")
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
            "stored" -> {           // stored N [FILE]: a slot's document as the unit keeps it, without loading it
                val doc = s.stored(args[1].toInt())
                println(if (doc == null) "slot ${args[1]} has no document" else "slot ${args[1]}: ${doc.size} bytes, md5 ${md5(doc)}")
                if (doc != null && args.size > 2) java.io.File(args[2]).writeBytes(doc)
            }
            "restore" -> {          // restore N FILE: a document back into slot N, under the name the slot has
                val n = args[1].toInt()
                s.restore(n, s.presetNames()[n].trim(), java.io.File(args[2]).readBytes())
                println("slot $n: ${s.stored(n)?.size} bytes stored; loaded ${s.current()}")
            }
            "audit" -> {            // audit DIR: every slot against its backup file by what a player set, not byte by byte
                val names = s.presetNames()
                var same = 0; var exact = 0
                for (n in names.indices) {
                    val f = java.io.File(args[1], "%03d.hxp".format(n))
                    val raw = s.stored(n)
                    if (raw == null) { println("%03d \"%s\": NO DOCUMENT".format(n, names[n])); continue }
                    if (!f.exists()) { val e = br.app.hxpad.core.Preset.decode(raw); println("%03d \"%s\": no backup file; %d blocks on the unit".format(n, names[n], e.blocks.size)); continue }
                    if (raw.contentEquals(f.readBytes())) { exact++; same++; continue }
                    val got = br.app.hxpad.core.Preset.decode(raw); val want = br.app.hxpad.core.Preset.decode(f.readBytes())
                    val bad = ArrayList<String>()
                    // a firmware that adds knobs to a model gives them their defaults on load: the file's values lead the unit's
                    fun same(a: br.app.hxpad.core.Preset.Block, b: br.app.hxpad.core.Preset.Block) = a.row == b.row && a.column == b.column && a.model == b.model &&
                        a.secondModel == b.secondModel && a.on == b.on && a.values.take(b.values.size) == b.values && a.second.take(b.second.size) == b.second
                    if (got.blocks.size != want.blocks.size || got.blocks.zip(want.blocks).any { !same(it.first, it.second) }) bad += "blocks"
                    if (got.switches.map { it.copy(label = "") } != want.switches.map { it.copy(label = "") }) bad += "footswitches"
                    if (got.controllers.toSet() != want.controllers.toSet()) bad += "controllers"
                    if (got.commands != want.commands) bad += "commands"
                    if (got.snapshots.map { it.name to it.colour } != want.snapshots.map { it.name to it.colour }) bad += "snapshot names"
                    for (i in want.snapshots.indices) if (want.snapshots[i].valid && got.snapshotStates(i) != want.snapshotStates(i)) bad += "snapshot ${i + 1} states"
                    if (got.inputSource != want.inputSource || got.tempo != want.tempo) bad += "input ${got.inputSource}/${want.inputSource} tempo ${got.tempo}/${want.tempo}"
                    for (c in listOf(br.app.hxpad.core.Preset.SPLIT, br.app.hxpad.core.Preset.MERGE)) if (got.routing(c) != want.routing(c)) bad += "routing $c"
                    if (bad.isEmpty()) same++ else println("%03d \"%s\": %s".format(n, names[n], bad.joinToString(", ")))
                }
                println("$same of ${names.size} slots as their backup files in everything a player set ($exact of them byte for byte)")
            }
            "globals" -> {          // globals: every Global Setting the unit answers, one "id value" a line
                for (id in 0..255) when (val v = s.global(id)) {
                    is br.app.hxpad.core.Mp.Bool -> println("$id ${v.value}")
                    is br.app.hxpad.core.Mp.Int -> println("$id ${v.value}")
                    is br.app.hxpad.core.Mp.F32 -> println("$id ${v.value}")
                    else -> {}
                }
            }
            "irs" -> println(s.irs().joinToString("\n").ifEmpty { "no IRs" })
            "irput" -> {            // irput SLOT: a known ramp, to read back
                val b = java.nio.ByteBuffer.allocate(4 * 2048).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until 2048) b.putFloat(if (i == 0) 0.5f else (2048 - i) / 409600f)
                s.sendIr(args[1].toInt(), "probe-ir", b.array())
                println("sent, md5 ${md5(b.array())}; ${s.irs()}")
            }
            "irdel" -> { s.deleteIr(args[1].toInt()); println(s.irs().joinToString("\n").ifEmpty { "no IRs" }) }
            "probe" -> {            // probe e|l CMDHEX [PARAMS as MessagePack hex]: a command as it is, its answer and the notices after it
                val params = if (args.size > 3) br.app.hxpad.core.Mp.decode(args.drop(3).joinToString("").chunked(2).map { it.toInt(16).toByte() }.toByteArray()) else br.app.hxpad.core.Mp.Nil
                val (r, n) = s.probe(args[1] == "l", args[2].toInt(16), params)
                println(show(r)); n.forEach { println("  notify ${show(it)}") }
            }
            else -> println("usage: bridge [--port N] | firmware | sweep [--files DIR [--as KIND]] | smoke N | buildinfo | status | presets | select N | roundtrip | raw17 | knob CELL INDEX VALUE | on CELL | off CELL | extras [N] | global ID | setglobal ID VALUE | globals | stored N [FILE] | restore N FILE | audit DIR | irs | irput SLOT | irdel SLOT | probe e|l CMDHEX [HEX] | ramplan IMAGE --stock FILE [--installed FILE] | ramrun IMAGE --stock FILE [--installed FILE]")
        }
    } finally {
        s.close()
    }
}

private fun md5(b: ByteArray) = java.security.MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

/** A MessagePack value on one line, long byte strings as their length and first bytes. */
private fun show(v: br.app.hxpad.core.Mp): String = when (v) {
    is br.app.hxpad.core.Mp.Str -> if (v.bytes.size > 48) "str[${v.bytes.size}:" + v.bytes.take(32).joinToString("") { "%02x".format(it) } + "…]"
        else "\"" + v.bytes.joinToString("") { val c = it.toInt().toChar(); if (c in ' '..'~') c.toString() else "\\x%02x".format(it) } + "\""
    is br.app.hxpad.core.Mp.Bin -> "bin[${v.bytes.size}:" + v.bytes.take(32).joinToString("") { "%02x".format(it) } + "…]"
    is br.app.hxpad.core.Mp.Map -> "{" + v.entries.joinToString(", ") { (k, x) -> show(k) + ": " + show(x) } + "}"
    is br.app.hxpad.core.Mp.Arr -> "[" + v.items.take(40).joinToString(", ") { show(it) } + (if (v.items.size > 40) ", …${v.items.size}" else "") + "]"
    is br.app.hxpad.core.Mp.Int -> if (v.value > 9) "0x%x".format(v.value) else v.value.toString()
    is br.app.hxpad.core.Mp.Bool -> v.value.toString()
    is br.app.hxpad.core.Mp.F32 -> v.value.toString()
    is br.app.hxpad.core.Mp.F64 -> v.value.toString()
    else -> "nil"
}
