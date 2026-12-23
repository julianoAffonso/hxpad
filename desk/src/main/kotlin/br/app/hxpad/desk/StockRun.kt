package br.app.hxpad.desk

import br.app.hxpad.core.Firmware
import br.app.hxpad.core.ModelList
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import java.io.File

/**
 * The checks of a unit against the catalog chosen for its firmware (core's Firmware.kt), from a computer:
 *   firmware   what the unit runs, as the app tells it: its version, Line 6's own or a customised one, and what follows
 *   sweep      every preset selected and read, each block held against the catalog: its model known, its knobs counted
 *   smoke N    the editing a player does, in the edit buffer of empty preset N, each step read back; nothing is saved
 *   foreign N  stored presets the unit loads empty (another build's knobs), written to the edit buffer of empty preset N as
 *              they are and as the app fits them to the unit; nothing is saved
 * Each takes --stock FILE and --hxtra FILE, the two catalogs (app/src/main/assets/catalog-stock.json and catalog.json);
 * sweep takes --files DIR to check presets read earlier (*.hxp, *.bin) in a unit's place, as that firmware.
 */
internal object StockRun {
    private fun option(args: List<String>, name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }

    private fun catalogs(args: List<String>): Pair<ModelList, ModelList> {
        fun read(name: String, default: String) = ModelList.parse(File(option(args, name) ?: default).readText())
        return read("--stock", "app/src/main/assets/catalog-stock.json") to read("--hxtra", "app/src/main/assets/catalog.json")
    }

    /** The three answers a session opens with, as the app asks them. */
    fun firmware(s: Session): Firmware = s.firmware()

    fun describe(f: Firmware) = buildString {
        append(when (f.kind) { Firmware.Kind.STOCK -> "Line 6's firmware"; Firmware.Kind.HXTRA -> "HXtra, telling what it has"; Firmware.Kind.HXTRA_UNTOLD -> "HXtra, from before it told what it has" })
        append(": version ${f.versionText.ifEmpty { "not named" }} (0x%08x), device \"${f.device}\", build \"${f.build}\"".format(f.version ?: 0))
        append(if (f.known) "; the catalogs are of this version" else "; NOT the version the catalogs were made from")
        if (f.kind == Firmware.Kind.HXTRA) append("\n  features: ${f.features.sorted().joinToString(" ")}; NAM slots ${f.namSlots}")
    }

    /** What is wrong with a block against the catalog, or null. */
    private fun fault(catalog: ModelList, model: Int, kind: Int, sent: List<Mp>, second: Boolean, what: String): String? {
        val m = catalog[model] ?: return "$what: model $model is not in the catalog"
        if (catalog.agrees(model, kind, sent, second)) return null
        val want = Firmware.values(m.category, m.knobs.map { it.id }, kind, second)
        return if (sent.size != want) "$what: ${m.name} ($model, kind $kind) came with ${sent.size} values, the catalog's model keeps $want (${m.knobs.size} knobs)"
        else "$what: ${m.name} ($model) has a value of another type than its knob: ${sent.zip(m.knobs).filter { (v, k) -> !Firmware.agrees("", listOf(k.id), listOf(k.type), 0, listOf(v)) }.map { (v, k) -> k.id + " " + k.type + " " + v::class.simpleName }}"
    }

    private fun faults(catalog: ModelList, p: Preset): List<String> = buildList {
        for (b in p.blocks) {
            val at = "row ${"AB"[b.row]} column ${b.column}"
            fault(catalog, b.model, b.kind, b.values, false, at)?.let(::add)
            if (b.secondModel >= 0) fault(catalog, b.secondModel, b.kind, b.second, true, "$at, second model")?.let(::add)
        }
        if (p.blocks.any { it.row == 1 }) for (c in listOf(Preset.SPLIT, Preset.MERGE)) p.routing(c)?.let { r -> fault(catalog, r.model, 0, r.values, false, if (c == Preset.SPLIT) "split" else "merge")?.let(::add) }
    }

    private fun counts(p: Preset) = p.blocks.map { Triple(it.model, it.values.size, it.second.size) }

    fun sweep(args: List<String>, open: () -> Session) {
        val (stock, hxtra) = catalogs(args)
        val files = option(args, "--files")
        if (files != null) {
            val firmware = Firmware(Firmware.Kind.valueOf(option(args, "--as") ?: "STOCK"), version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE)
            val catalog = stock.on(firmware, hxtra)
            var bad = 0; var blocks = 0
            val list = File(files).listFiles { f -> f.extension == "hxp" || f.extension == "bin" }.orEmpty().sortedBy { it.name }
            val stats = java.util.TreeMap<String, Int>()
            for (f in list) {
                val p = Preset.decode(f.readBytes())
                blocks += p.blocks.size
                for (b in p.blocks) {
                    val k = catalog[b.model]?.knobs?.size ?: -99
                    stats.merge("kind ${b.kind} ${catalog[b.model]?.category}: values-knobs ${b.values.size - k}, shown-knobs ${b.shown - k}", 1, Int::plus)
                    if (b.secondModel >= 0) stats.merge("kind ${b.kind} second ${catalog[b.secondModel]?.category}: values-knobs ${b.second.size - (catalog[b.secondModel]?.knobs?.size ?: -99)}", 1, Int::plus)
                }
                val l = faults(catalog, p)
                if (l.isNotEmpty()) { bad++; println("${f.name}: ${l.joinToString("; ")}") }
            }
            if ("--stats" in args) stats.forEach { (k, n) -> println("  $n x $k") }
            println("${list.size} files as ${firmware.kind}, $blocks blocks: ${list.size - bad} agree with the catalog, $bad do not")
            return
        }
        val s = open()
        try {
            val firmware = firmware(s)
            println(describe(firmware))
            val catalog = stock.on(firmware, hxtra)
            val start = s.current()
            val names = s.presetNames()
            var bad = 0; var blocks = 0; var differ = 0; var empty = 0
            try {
                for (n in names.indices) {
                    val stored = s.stored(n)?.let(Preset::decode)
                    val now = s.select(n)
                    val p = s.preset()
                    blocks += p.blocks.size
                    val l = faults(catalog, p).toMutableList()
                    if (now.preset != n) l += "the unit is on preset ${now.preset}"
                    if (stored == null) { empty++; if (p.blocks.isNotEmpty()) l += "no stored document, yet ${p.blocks.size} blocks loaded" }
                    // what this firmware made of the stored preset as it loaded it: said, not judged
                    val changed = stored != null && counts(stored) != counts(p)
                    if (changed) {
                        differ++
                        val was = stored!!.blocks; val got = p.blocks
                        val what = if (was.size != got.size) "${was.size} blocks stored, ${got.size} loaded" else was.zip(got).filter { (a, b) -> a.model != b.model || a.values.size != b.values.size || a.second.size != b.second.size }
                            .joinToString(", ") { (a, b) -> "${catalog[b.model]?.name ?: b.model} ${a.values.size}->${b.values.size} values" + if (a.model != b.model) " (model ${a.model}->${b.model})" else "" }
                        println("%03d \"%s\": stored by %s, loaded otherwise: %s".format(n, names[n].trim(), stored.firmwareVersion?.let { "0x%08x".format(it) }, what))
                    }
                    if (l.isNotEmpty()) { bad++; println("%03d \"%s\": MISMATCH %s".format(n, names[n].trim(), l.joinToString("; "))) }
                    else if (!changed) println("%03d \"%s\": %d blocks, all as the catalog".format(n, names[n].trim(), p.blocks.size))
                }
            } finally {
                println("back on ${s.select(start.preset, start.setlist)}")
            }
            println("${names.size} presets, $blocks blocks: ${names.size - bad} agree with the catalog, $bad do not; $differ loaded with other counts than stored; $empty with no stored document")
        } finally { s.close() }
    }

    fun foreign(args: List<String>, open: () -> Session) {
        val slot = args.getOrNull(1)?.toIntOrNull() ?: return println("usage: foreign N [--stock FILE] [--hxtra FILE]")
        val (stock, hxtra) = catalogs(args)
        val s = open()
        try {
            val firmware = firmware(s)
            println(describe(firmware))
            val catalog = stock.on(firmware, hxtra)
            val start = s.current()
            val names = s.presetNames()
            s.select(slot)
            if (s.preset().blocks.isNotEmpty()) { println("preset $slot is not empty: nothing done"); s.select(start.preset, start.setlist); return }
            var asIs = 0; var kept = 0; var n = 0
            try {
                for (i in names.indices) {
                    val doc = s.stored(i)?.let(Preset::decode) ?: continue
                    val fitted = catalog.fit(doc, hxtra)
                    if (fitted === doc) continue
                    n++
                    val change = doc.blocks.zip(fitted.blocks).filter { (a, b) -> a != b }.joinToString { (a, b) -> "${catalog[a.model]?.name}: ${a.values.size}->${b.values.size} values, ${a.shown}->${b.shown} shown" }
                    s.select(slot)
                    val plain = try { s.write(doc); asIs++; "kept" } catch (e: br.app.hxpad.core.NotTakenException) { "left empty, twice, and noticed" }
                    s.select(slot)
                    val now = try { s.write(fitted); s.preset() } catch (e: br.app.hxpad.core.NotTakenException) { null }
                    val good = now != null && now.blocks == fitted.blocks && faults(catalog, now).isEmpty()
                    if (good) kept++
                    println("%03d \"%s\" (%s): as stored %s; fitted %s".format(i, names[i].trim(), change, plain, if (good) "kept, every block and value as sent" else if (now == null) "left empty" else "kept otherwise: ${now.blocks.size} of ${fitted.blocks.size} blocks, ${faults(catalog, now)}"))
                }
            } finally {
                s.select(slot)
                println("preset $slot holds ${s.preset().blocks.size} blocks; back on ${s.select(start.preset, start.setlist)}")
            }
            println("$n presets with another build's knobs: $asIs kept as stored, $kept kept fitted")
        } finally { s.close() }
    }

    fun smoke(args: List<String>, open: () -> Session) {
        val slot = args.getOrNull(1)?.toIntOrNull() ?: return println("usage: smoke N [--stock FILE] [--hxtra FILE]")
        val (stock, hxtra) = catalogs(args)
        val s = open()
        var pass = 0
        val failed = ArrayList<String>()
        fun check(what: String, ok: Boolean, detail: String = "") { if (ok) { pass++; println("  ok    $what") } else { failed += what; println("  FAIL  $what${if (detail.isEmpty()) "" else " ($detail)"}") } }
        fun cell(b: Preset.Block) = (if (b.row == 0) 1 else 11) + b.column
        fun block(c: Int) = s.preset().blocks.firstOrNull { cell(it) == c }
        /** what the unit kept its old preset for shows in the step after, which reads it back */
        fun write(p: Preset) = try { s.write(p) } catch (e: br.app.hxpad.core.NotAppliedException) { println("  note  ${e.message}") }
        try {
            val firmware = firmware(s)
            println(describe(firmware))
            val catalog = stock.on(firmware, hxtra)
            fun id(symbol: String) = catalog.models.entries.first { it.value.symbol == symbol }.key
            val start = s.current()
            s.select(slot)
            if (s.preset().blocks.isNotEmpty()) { println("preset $slot is not empty: nothing done"); s.select(start.preset, start.setlist); return }
            try {
                println("blocks")
                val drive = id("HD2_DistAlpacaRougeMono"); val delay = id("HD2_DelayAdriaticDelayMono")
                s.setModel(1, drive)
                var b = block(1)
                check("a block is added", b?.model == drive)
                check("with the values the catalog's model keeps", b != null && catalog.agrees(drive, b.kind, b.values), "${b?.values?.size} values, ${catalog[drive]!!.knobs.size} knobs")
                s.setValue(1, 0, Mp.F32(0.42f)); Thread.sleep(300)
                check("a float value is taken", (block(1)?.values?.get(0) as? Mp.F32)?.value == 0.42f)
                s.setModel(3, delay)
                b = block(3)
                check("a second block is added, with the values the catalog's model keeps", b?.model == delay && catalog.agrees(delay, b.kind, b.values), "${b?.values?.size} values, ${catalog[delay]!!.knobs.size} knobs")
                val knobs = catalog[delay]!!.knobs
                val whole = knobs.indexOfFirst { it.type == "int" }; val flag = knobs.indexOfFirst { it.type == "bool" }
                (b?.values?.getOrNull(whole) as? Mp.Int)?.let { was ->
                    val to = if (was.value == 2L) 1L else 2L
                    s.setValue(3, whole, was.copy(value = to)); Thread.sleep(300)
                    check("an int value is taken (${knobs[whole].name})", (block(3)?.values?.get(whole) as? Mp.Int)?.value == to)
                } ?: check("the delay's value $whole is an int", false, "${b?.values?.getOrNull(whole)}")
                (b?.values?.getOrNull(flag) as? Mp.Bool)?.let { was ->
                    s.setValue(3, flag, Mp.Bool(!was.value)); Thread.sleep(300)
                    check("a bool value is taken (${knobs[flag].name})", (block(3)?.values?.get(flag) as? Mp.Bool)?.value == !was.value)
                } ?: check("the delay's value $flag is a bool", false, "${b?.values?.getOrNull(flag)}")
                s.setOn(1, false); Thread.sleep(300)
                check("a block is turned off", block(1)?.on == false)
                s.setOn(1, true); Thread.sleep(300)
                check("and on", block(1)?.on == true)

                println("footswitch")
                write(s.preset().withBypass(1, 0, "Alpaca Rouge", Preset.switchColour("distortion")))
                check("the block's on/off goes to FS1", s.preset().bypassSwitch(1) == 0)
                write(s.preset().withBypass(1, -1, "Alpaca Rouge", Preset.switchColour("distortion")))
                check("and leaves it", s.preset().bypassSwitch(1) == -1)

                println("on/off by a MIDI CC (the way a customised firmware's held footswitch reaches a block)")
                s.setBypassCc(1, 20)
                check("the block's on/off goes to CC 20", s.preset().controllers.any { it.bypass && it.cell == 1 && it.source == Preset.MIDI_CC && it.number == 20 })
                s.setBypassCc(1, 0)
                check("and leaves it", s.preset().controllers.none { it.bypass && it.cell == 1 })

                println("controllers")
                val current = block(1)!!.values[0]
                write(s.preset().withController(1, 0, 1, Mp.F32(0f), Mp.F32(1f), current, "Drive"))
                check("a value goes to the expression pedal", s.preset().controllers.any { !it.bypass && it.cell == 1 && it.param == 0 && it.source == 1 })
                write(s.preset().withController(1, 0, 0, Mp.F32(0f), Mp.F32(1f), current, "Drive"))
                check("and leaves it", s.preset().controllers.none { !it.bypass && it.cell == 1 && it.param == 0 })
                s.assignController(1, 0, Preset.MIDI_CC, 30)
                check("a value goes to a MIDI CC", s.preset().controllers.any { !it.bypass && it.cell == 1 && it.param == 0 && it.source == Preset.MIDI_CC && it.number == 30 })
                s.assignController(1, 0, 0)
                check("and leaves it", s.preset().controllers.none { !it.bypass && it.cell == 1 && it.param == 0 })

                println("two rows, split and merge")
                s.setModel(13, delay)
                var p = s.preset()
                check("a block goes on the second row", p.blocks.any { it.row == 1 && it.model == delay })
                val y = p.routing(Preset.SPLIT)
                check("the split is there, with its catalog's knobs", y != null && catalog.agrees(y.model, 0, y.values), "$y")
                val crossover = id("HD2_AppDSPFlowSplitXOver")
                write(p.withSplit(crossover, catalog[crossover]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0.0); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default.toFloat()) } }))
                p = s.preset()
                check("the split changes kind", p.routing(Preset.SPLIT)?.model == crossover, "${p.blocks.size} blocks, ${p.routing(Preset.SPLIT)}")
                val mix = p.routing(Preset.MERGE)
                check("the merge is there, with its catalog's knobs", mix != null && catalog.agrees(mix.model, 0, mix.values), "$mix")
                s.setValue(Preset.MERGE, 0, Mp.F32(-3f)); Thread.sleep(300)
                check("a value of the merge is taken", (s.preset().routing(Preset.MERGE)?.values?.get(0) as? Mp.F32)?.value == -3f)

                println("snapshots")
                s.renameSnapshot(0, "Limpo"); Thread.sleep(300)
                check("a snapshot takes a name", s.preset().snapshots[0].name == "Limpo", s.preset().snapshots[0].name)
                s.recallSnapshot(1)
                check("another snapshot is recalled", s.currentRaw()[92]?.long == 1L)
                s.recallSnapshot(0)
                check("and the first again", s.currentRaw()[92]?.long == 0L)

                println("command center")
                s.setCommand(0, 18, listOf(0, 1, 64, 0))
                check("an instant command is kept", s.preset().commands.any { it.slot == 0 && it.type == 18 })
                s.setCommand(6, 15, listOf(0, 0, 0))
                p = s.preset()
                check("a footswitch's command is kept", p.commands.any { it.slot == 6 && it.type == 15 })
                check("and the unit made the footswitch's own node for it", p.switches.any { it.switch == 0 && it.kind != 1 }, "${p.switches}")

                println("move and remove")
                s.move(1, 2)
                check("a block moves to a free cell", block(2)?.model == drive && block(1) == null)
                write(s.preset().withoutBlock(2))
                p = s.preset()
                check("a block is removed", p.blocks.none { cell(it) == 2 } && p.blocks.any { cell(it) == 3 && it.model == delay }, "it holds ${p.blocks.map { cell(it) to it.model }}")
            } finally {
                println("leaving")
                s.select(slot)
                check("every change is discarded", s.preset().blocks.isEmpty())
                val back = s.select(start.preset, start.setlist)
                check("back on the preset it started on", back.preset == start.preset)
            }
        } finally { s.close() }
        println("\n$pass passed, ${failed.size} failed"); failed.forEach { println("  failed: $it") }
    }
}
