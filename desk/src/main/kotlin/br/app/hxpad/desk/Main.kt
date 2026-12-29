package br.app.hxpad.desk

import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.UsbLink
import br.app.hxpad.core.Session

fun main(args: Array<String>) {
    if (args.firstOrNull() == "install") return installCommand(args)        // plan opens no device; probe and write open the unit themselves
    if (args.firstOrNull() in setOf("ramplan", "ramrun")) return ramCommand(args)       // these open the devices themselves
    if (args.firstOrNull() == "bridge") return BridgeCommand.main(args.drop(1)).let { if (it != 0) System.exit(it) }     // (the :bridge module) serves the unit to the app over the network; opens it only then
    if (args.firstOrNull() in setOf("check", "rt", "idle")) return Check.run(args.toList())     // by the cable or through a bridge: they open the link themselves
    // a unit held against the catalog of its firmware (StockRun.kt); sweep --files opens no unit
    if (args.firstOrNull() == "sweep") return StockRun.sweep(args.toList()) { Session(UsbLink()) }
    if (args.firstOrNull() == "foreign") return StockRun.foreign(args.toList()) { Session(UsbLink()) }
    if (args.firstOrNull() == "smoke") return StockRun.smoke(args.toList()) { Session(UsbLink()) }
    if (args.firstOrNull() == "timing") return Session(UsbLink(), settleMs = 0).let { try { EditCheck.timing(it, args.drop(1).map(String::toInt)) } finally { it.close() } }
    if (args.firstOrNull() == "answers") return Session(UsbLink(), settleMs = 0).let { try { EditCheck.answers(it, args[1].toInt(), args[2].toInt()) } finally { it.close() } }
    val s = Session(UsbLink())
    try {
        when (args.firstOrNull() ?: "status") {
            "firmware" -> println(StockRun.describe(StockRun.firmware(s)))
            "status" -> {
                val c = s.current()
                println("setlist ${c.setlist} preset ${c.preset} \"${c.name}\"")
                s.snapBanks()?.let { println("snapshot ${it.current + 1}${if (it.other) ", of the second bank: the blocks as they play" else ""}") }
                for (b in s.preset(asPlayed = true).blocks) println("  row ${"AB"[b.row]} column ${b.column}: model ${b.model} kind ${b.kind} ${if (b.on) "on" else "off"} first ${b.values.firstOrNull()?.let(::show)}, ${b.values.size} values, ${b.shown} shown")
            }
            "banks" -> {            // banks: HXtra's More Snapshots as the app uses it, on the edit buffer alone (nothing is saved); the unit ends on snapshot 1
                fun say(what: String, b: Session.SnapBanks?) = println("$what: " + (b?.let { "second bank ${it.second}, live ${it.live}, current ${it.current}, names ${it.names}" } ?: "no answer (refused)"))
                val run = s.running()
                println("firmware ${run.firmware.kind}, features ${run.build?.features}")
                say("as the session starts", run.banks)
                if (run.banks == null) return
                println("edit buffer read in the first bank: ${s.preset().blocks.size} blocks, snapshot ${s.preset().snapshot + 1}")
                for (n in listOf(3, 4, 5)) {
                    say("select ${n + 1}", s.selectSnapshot(n))
                    println("  read of the edit buffer: " + s.preset(asPlayed = true).blocks.joinToString { "${it.cell} ${if (it.on) "on" else "off"}" })
                    say("  asked again", s.snapBanks())
                }
                say("select 2 (back to the first bank)", s.selectSnapshot(1))
                println("  edit buffer read: snapshot ${s.preset().snapshot + 1}")
                say("select 1", s.selectSnapshot(0))
            }
            "presets" -> s.presetNames().forEachIndexed { i, n -> println("%03d  %s".format(i, n)) }
            "select" -> println(s.select(args[1].toInt()))
            "recalled" -> {         // recalled FROM TO: whether another snapshot alone is told from an edit, one never saved too, in each of those slots; nothing is saved, and each is loaded again after
                val was = s.current().preset
                var told = 0; var asked = 0; var missed = 0
                for (n in args[1].toInt()..args[2].toInt()) {
                    s.select(n)
                    val slot = br.app.hxpad.core.Preset.decode(s.stored(n)!!); val loaded = s.preset()
                    // for a recall taken for an edit, what was found over the slot: in words, with nothing of the preset's
                    val seen = (slot.snapshots.indices + listOf(1, 0)).map { i -> s.recallSnapshot(i); s.overSlot(followed = true, loaded).also { if (it == null) told++ else asked++ } ?: "recall" }
                    // an edit beside it must never pass for a recall
                    val pedal = slot.controllers.filter { it.source in 1..2 && !it.bypass && it.param == 0 }.map { it.cell }      // where a pedal stands is no edit
                    val b = s.preset().blocks.firstOrNull { it.cell !in pedal && it.values.firstOrNull() is br.app.hxpad.core.Mp.F32 }
                    val edit = b?.let { val v = (it.values[0] as br.app.hxpad.core.Mp.F32).value; s.setValue(it.cell, 0, br.app.hxpad.core.Mp.F32(if (v > 0.5f) v - 0.05f else v + 0.05f)); Thread.sleep(60); s.onlyRecalled(followed = true, loaded) }
                    if (edit == true) missed++
                    println("$n $seen${if (slot.snapshots.all { it.valid }) "" else " some never saved"}${if (edit == true) " AN EDIT WAS NOT SEEN" else ""}")
                }
                s.select(was)
                println("told as a recall $told, still asked about $asked, edits missed $missed")
            }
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
                val b = s.preset().blocks.first { it.cell == cell }
                println("cell $cell value $index is now ${b.values[index]}")
            }
            "model" -> {        // model CELL ID: a block in that cell, as the app puts it there; the edit buffer only
                val cell = args[1].toInt()
                s.setModel(cell, args[2].toInt())
                println(s.preset().blocks.firstOrNull { it.cell == cell }?.let { "cell $cell: model ${it.model} kind ${it.kind} ${if (it.on) "on" else "off"} ${it.values.map(::show)}" } ?: "cell $cell is empty")
            }
            "irlimit" -> {      // irlimit PRESET: which IRs and cabs the unit takes together, in an EMPTY preset; the edit buffer only, nothing is saved
                val was = s.current().preset; val at = args[1].toInt()
                // the edits of a preset someone is building would go when another is selected
                check(at !in setOf(117, 118, 119, 121, 122, 124)) { "preset $at is the owner's" }
                check((s.currentRaw()[117L] as? br.app.hxpad.core.Mp.Bool)?.value != true) { "the open preset ($was) has edits that are not saved" }
                try {
                    // the last ones are the owner's two cases, and one that is short of DSP and of nothing else
                    for (row in listOf("150", "150 150", "149 149", "149 149 149", "150 149", "149 150", "708", "708 149", "708 150", "708 708", "719", "719 719", "719 719 719", "719+", "719+ 719",
                        "719+ 719+", "719 150", "150 719", "719 149", "719 149 149", "719 719 149", "719+ 149", "719+ 150", "719 708", "50 150", "50 150 149", "6/719", "6/719 149", "6/719 150", "150 6/719", "6/50 150", "150 6/50", "6 6 6 6 6")) {
                        s.select(at)
                        check(s.preset().blocks.none { it.cell in 1..8 || it.cell in 11..18 }) { "preset $at is not empty" }
                        val said = ArrayList<String>()
                        for ((i, m) in row.split(' ').withIndex()) {
                            val pair = m.endsWith("+"); val (model, cab) = m.removeSuffix("+").split('/').let { it[0].toInt() to (it.getOrNull(1)?.toInt() ?: -1) }
                            said += try {
                                if (pair) s.setModel(i + 1, WITH_PAN.getValue(model), WITH_PAN.getValue(model)) else s.setModel(i + 1, model, cab)
                                "$m ok"
                            } catch (e: br.app.hxpad.core.RefusedException) { "$m REFUSED ${e.error ?: e.status}" }
                        }
                        println(said.joinToString("; "))
                    }
                } finally { s.select(was); println("back on preset ${s.current().preset}") }
            }
            "on", "off" -> {
                s.setOn(args[1].toInt(), args[0] == "on")
                Thread.sleep(400)
                println(s.preset().blocks.first { it.cell == args[1].toInt() }.let { "cell ${args[1]} is ${if (it.on) "on" else "off"}" })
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
            "keep" -> { val b = s.preset().encode(); java.io.File(args[1]).writeBytes(b); println("${b.size} bytes of the edit buffer kept") }        // keep FILE: the edit buffer, unsaved edits and all
            "savetest" -> {         // savetest: the edit buffer saved into slot 125, the test slot, and no other; with a snapshot of the second bank playing or not
                val c = s.current()
                if (c.preset != 125) { println("only on preset 125: the unit is on ${c.preset}") } else {
                    val b = s.snapBanks()
                    println("saving with snapshot ${(b?.current ?: 0) + 1} playing")
                    s.save(125, c.name)
                    println("saved; now snapshot ${(s.snapBanks()?.current ?: 0) + 1} plays; the slot holds ${s.stored(125)?.size} bytes")
                }
            }
            "bankcheck" -> {        // bankcheck: whole writes while a snapshot of the second bank plays, on the edit buffer alone

                fun played() = s.preset(asPlayed = true).blocks.joinToString { "${it.cell} ${if (it.on) "on" else "off"} ${it.values.firstOrNull()?.let(::show)}" }
                val at = s.snapBanks()!!.current; val before = played()
                println("snapshot ${at + 1}: $before")
                fun step(what: String, change: (br.app.hxpad.core.Preset) -> br.app.hxpad.core.Preset, done: (br.app.hxpad.core.Preset) -> Boolean) {
                    val r = runCatching { s.write(change(s.preset())) }.exceptionOrNull()
                    val raw = s.preset()
                    println("$what: ${r?.let { "FAILED ${it.message}" } ?: if (done(raw)) "done" else "NOT THERE (split ${raw.routingPosition(br.app.hxpad.core.Preset.SPLIT)}, mixer ${raw.routingPosition(br.app.hxpad.core.Preset.MERGE)})"}; snapshot ${s.snapBanks()!!.current + 1}; played the same: ${played() == before}")
                }
                step("rows in parallel", { it.withRows(0) }) { it.rows == 0 }
                step("split before 3", { it.withRoutingPosition(br.app.hxpad.core.Preset.SPLIT, 2) }) { it.routingPosition(br.app.hxpad.core.Preset.SPLIT) == 2 }
                step("mixer before 6", { it.withRoutingPosition(br.app.hxpad.core.Preset.MERGE, 5) }) { it.routingPosition(br.app.hxpad.core.Preset.MERGE) == 5 }
                step("FS1 turns block 3 on and off", { it.withBypass(3, 0, "Hedgehog", 1 to 1) }) { it.bypassSwitch(3) == 0 }
                step("EXP 1 moves block 3's first value", { p -> p.withController(3, 0, 1, br.app.hxpad.core.Mp.F32(0f), br.app.hxpad.core.Mp.F32(1f), p.blocks.first { it.cell == 3 }.values[0], "Gain") }) { p -> p.controllers.any { it.cell == 3 && it.param == 0 && it.source == 1 } }
                step("rows in series again", { it.withRows(1) }) { it.rows == 1 }
            }
            "importcheck" -> ImportCheck.run(s).let { if (it != 0) { s.close(); System.exit(1) } }     // importcheck: snapshots 4 to 6 through imports, saves and restores; slot 125 only, which ends as it was
            "rowscheck" -> RowsCheck.run(s).let { if (it != 0) { s.close(); System.exit(1) } }     // rowscheck: More Blocks' rows in parallel, in series and with a tail, as the app writes them; the edit buffer of slot 125 only
            "latercheck" -> LaterCheck.run(s).let { if (it != 0) { s.close(); System.exit(1) } }     // latercheck: snapshots 4 on keep each value through undo and moves, and a block goes out of a preset with no room; the edit buffer of slot 125 only
            "waycheck" -> WayCheck.run(s, args.getOrNull(1) == "series").let { if (it != 0) { s.close(); System.exit(1) } }     // waycheck [series]: the way round More Blocks' refusal; the edit buffer of slot 125 only
            "controlcheck" -> ControlCheck.run(s, args.getOrElse(1) { "" }).let { if (it != 0) { s.close(); System.exit(1) } }     // controlcheck: an assignment taken away while snapshots 4 to 6 keep values of others; the edit buffer of slot 125 only
            "discardcheck" -> {     // discardcheck: in snapshot 5, block 1 turned the other way, then a read and a whole write, in one session; the edit buffer alone
                println("Snapshot Edits (0 Recall, 1 Discard): ${s.global(73)}")
                s.snapBanks(); s.selectSnapshot(4)
                fun one() = s.preset(asPlayed = true).blocks.first { it.cell == 1 }.on
                val was = one()
                s.setOn(1, !was)
                println("block 1 was ${if (was) "on" else "off"}; after the change and a read: ${if (one()) "on" else "off"}")
                s.write(s.preset())
                println("after a whole write: snapshot ${s.snapBanks()!!.current + 1}, block 1 ${if (one()) "on" else "off"}")
            }
            "rows" -> {             // rows 0|1|2: HXtra's More Blocks runs the rows of the edit buffer in parallel, in series or with a tail; not saved
                val p = s.preset().withRows(args[1].toInt()); s.write(p)
                val back = s.preset()
                println("rows asked ${args[1]}, the unit now gives ${back.rows}; blocks as kept: ${back.blocks == p.blocks}")
            }
            "putback" -> {          // putback FILE: into the edit buffer of the preset that is loaded; not saved
                val p = br.app.hxpad.core.Preset.decode(java.io.File(args[1]).readBytes()); s.write(p)
                println("blocks as kept: ${s.preset().blocks == p.blocks}")
            }
            "restore" -> {          // restore N FILE: a document back into slot N, under the name the slot has
                val n = args[1].toInt()
                s.restore(n, s.presetNames()[n].trim(), java.io.File(args[2]).readBytes())
                println("slot $n: ${s.stored(n)?.size} bytes stored; loaded ${s.current()}; the slot holds what is loaded: ${s.holds(n, s.preset())}")
            }
            "edits" -> EditCheck.edits(s, args[1].toInt(), args[2].toInt())      // edits FULL EMPTY: the edit buffer only
            "audit" -> Audit.run(s, java.io.File(args[1])).let { if (it != 0) { s.close(); System.exit(it) } }     // audit DIR: every slot against its backup file
            "globals" -> {          // globals: every Global Setting the unit answers, one "id value" a line
                for (id in 0..255) when (val v = s.global(id)) {
                    is br.app.hxpad.core.Mp.Bool -> println("$id ${v.value}")
                    is br.app.hxpad.core.Mp.Int -> println("$id ${v.value}")
                    is br.app.hxpad.core.Mp.F32 -> println("$id ${v.value}")
                    else -> {}
                }
            }
            "irs" -> println(s.irs().joinToString("\n").ifEmpty { "no IRs" })
            "irput" -> {            // irput SLOT [FILE.wav NAME]: a known ramp to read back, or the samples of a 2,048-sample mono float .wav (tools/nam2ir.py of HXtra writes one)
                val b = java.nio.ByteBuffer.allocate(4 * 2048).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                if (args.size > 2) b.put(java.io.File(args[2]).readBytes().takeLast(4 * 2048).toByteArray())
                else for (i in 0 until 2048) b.putFloat(if (i == 0) 0.5f else (2048 - i) / 409600f)
                s.sendIr(args[1].toInt(), args.getOrNull(3) ?: "probe-ir", b.array())
                println("sent, md5 ${md5(b.array())}; ${s.irs()}")
            }
            "irdel" -> { s.deleteIr(args[1].toInt()); println(s.irs().joinToString("\n").ifEmpty { "no IRs" }) }
            "probe" -> {            // probe e|l CMDHEX [PARAMS as MessagePack hex]: a command as it is, its answer and the notices after it
                val params = if (args.size > 3) br.app.hxpad.core.Mp.decode(args.drop(3).joinToString("").chunked(2).map { it.toInt(16).toByte() }.toByteArray()) else br.app.hxpad.core.Mp.Nil
                val (r, n) = s.probe(args[1] == "l", args[2].toInt(16), params)
                println(show(r)); n.forEach { println("  notify ${show(it)}") }
            }
            else -> println("usage: check SLOT [--parts a,b] [--from PART] [--whole N,N] [--bridge HOST:PORT --code CODE] | rt [N] | idle [SECONDS] | bridge [--port N] | firmware | sweep [--files DIR [--as KIND]] | smoke N | foreign N | buildinfo | status | presets | select N | roundtrip | raw17 | knob CELL INDEX VALUE | model CELL ID | on CELL | off CELL | extras [N] | global ID | setglobal ID VALUE | globals | stored N [FILE] | restore N FILE | audit DIR | irs | irput SLOT | irdel SLOT | probe e|l CMDHEX [HEX] | ramplan IMAGE --stock FILE [--installed FILE] | ramrun IMAGE --stock FILE [--installed FILE]")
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

/** A cab as one of two in a block is another model of the catalog. */
private val WITH_PAN = mapOf(719 to 740)
