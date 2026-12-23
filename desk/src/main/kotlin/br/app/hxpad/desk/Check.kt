package br.app.hxpad.desk

import br.app.hxpad.bridge.UsbLink
import br.app.hxpad.core.Json
import br.app.hxpad.core.Link
import br.app.hxpad.core.Mp
import br.app.hxpad.core.NetLink
import br.app.hxpad.core.NotAppliedException
import br.app.hxpad.core.NotTakenException
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import java.io.File

/**
 * `check`: every way the app talks to the unit, walked on a real one from the computer, each step read back from the unit.
 * `rt` and `idle` time the way there and back and hold the streams with nothing to say. All three go by the cable or, with
 * `--bridge`, through a bridge.
 *
 * The walk works only in the edit buffer of one preset, which must be an empty one, and loads another preset at the end of
 * each part, so every change is thrown away: it never saves, never writes a stored preset, an IR or a Global Setting. A
 * command the unit refuses ends the walk there (exit code 3, with the part to go on from): a refusal is a reason to stop
 * and look, and to switch the unit off and on before the next part, not to try again.
 */
object Check {
    private const val USAGE = "usage: check SLOT [--parts a,b,…] [--from PART] [--whole N,N,…] [--bridge HOST:PORT --code CODE] [--catalog FILE]\n" +
        "       rt [N] [--bridge HOST:PORT --code CODE]\n       idle [SECONDS] [--bridge HOST:PORT --code CODE]"

    private class Stop(val why: String) : Exception(why)

    private class Options(args: List<String>) {
        val plain = ArrayList<String>()
        val named = HashMap<String, String>()
        init {
            val it = args.iterator()
            while (it.hasNext()) { val a = it.next(); if (a.startsWith("--")) named[a.drop(2)] = if (it.hasNext()) it.next() else "" else plain += a }
        }
        fun link(): Link {
            val bridge = named["bridge"] ?: return UsbLink()
            val code = PairingCode.parse(named["code"].orEmpty()) ?: throw Stop("--bridge needs --code, the bridge's pairing code")
            return NetLink(bridge.substringBeforeLast(':'), bridge.substringAfterLast(':').toInt(), code, "desk check")
        }
    }

    fun run(args: List<String>) {
        val o = Options(args.drop(1))
        try {
            when (args.first()) {
                "rt" -> rt(o)
                "idle" -> idle(o)
                else -> System.exit(walk(o))
            }
        } catch (e: Stop) { println(e.why); println(USAGE); System.exit(2) }
    }

    private fun ms(from: Long) = (System.nanoTime() - from) / 1_000_000.0

    /** The way there and back of the smallest command, N times. */
    private fun rt(o: Options) {
        val n = o.plain.firstOrNull()?.toInt() ?: 100
        val s = Session(o.link())
        try {
            s.current()
            val times = DoubleArray(n) { val t = System.nanoTime(); s.current(); ms(t) }.sorted()
            val big = System.nanoTime(); val bytes = s.preset().encode().size; val whole = ms(big)
            println("%d times \"current preset\" %s: least %.1f ms, median %.1f ms, 95%% under %.1f ms, most %.1f ms; the edit buffer (%d bytes) in %.0f ms".format(
                n, if (o.named["bridge"] != null) "through the bridge" else "on the cable", times.first(), times[n / 2], times[(n * 95) / 100 - 1], times.last(), bytes, whole))
        } finally { s.close() }
    }

    /** The three streams open and nothing asked for a while: do they hold? */
    private fun idle(o: Options) {
        val seconds = o.plain.firstOrNull()?.toInt() ?: 300
        val s = Session(o.link())
        try {
            val before = s.current()
            val names = s.presetNames().size          // opens the librarian's stream: three are open from here on
            val start = System.nanoTime()
            var heard = 0
            while (ms(start) < seconds * 1000.0) heard += s.notifications(1000).size
            val after = s.current()
            val still = s.presetNames().size
            println("three streams idle for $seconds s: all answer after it (editor: preset ${after.preset}, as before: ${after == before}; librarian: $still names, $names before; " +
                "notify: $heard messages meanwhile)")
        } catch (e: Exception) {
            println("the streams did not hold: ${e.message ?: e}")
            System.exit(1)
        } finally { runCatching { s.close() } }
    }

    // ---- the walk

    private val PARTS = listOf("read", "block", "footswitch", "controllers", "hold", "commands", "rows", "twins", "cab", "snapshots", "ends", "whole", "moreblocks", "buildinfo")
    /** the parts a plain `check` walks: `buildinfo` asks a command an older firmware refuses, and is walked only when named */
    private val USUAL = PARTS - "buildinfo"

    private const val DRIVE = 553       // Alpaca Rouge, mono
    private const val DRIVE_STEREO = 554
    private const val DELAY = 75        // Adriatic Delay, mono
    private const val AMP = 0           // Cali 400 Ch1
    private const val CAB = 45          // 1x12 Blue Bell
    private const val CROSSOVER = 258
    private const val SPLIT_AB = 256
    private const val MORE_BLOCKS = 245

    private fun cell(b: Preset.Block) = (if (b.row == 0) 1 else 11) + b.column

    private fun walk(o: Options): Int {
        val slot = o.plain.firstOrNull()?.toIntOrNull() ?: throw Stop("check: which empty preset?")
        val wanted = (o.named["parts"]?.split(',') ?: USUAL).let { l -> o.named["from"]?.let { f -> l.dropWhile { it != f } } ?: l }
        wanted.firstOrNull { it !in PARTS }?.let { throw Stop("check: no part \"$it\"; the parts are ${PARTS.joinToString(", ")}") }
        val whole = o.named["whole"]?.split(',')?.map { it.toInt() } ?: emptyList()
        val catalog = (listOfNotNull(o.named["catalog"]) + listOf("app/src/main/assets/catalog.json", "../app/src/main/assets/catalog.json")).map(::File).firstOrNull { it.isFile }
            ?.let { Json.parse(it.readText()) as? Map<*, *> }
        return walk(Session(o.link()), slot, wanted, whole, catalog, o.named["bridge"] != null)
    }

    /** The walk over a session already open (a test gives one over a unit that is none); the exit code. */
    internal fun walk(s: Session, slot: Int, wanted: List<String> = USUAL, whole: List<Int> = emptyList(), catalog: Map<*, *>? = null, bridged: Boolean = false): Int {
        var passed = 0
        val failed = ArrayList<String>()
        var exit = 0
        val began = System.nanoTime()
        fun ok(what: String, good: Boolean, detail: String = "") {
            if (good) { passed++; println("  ok    $what" + if (detail.isEmpty()) "" else "  ($detail)") } else { failed += what; println("  FAIL  $what" + if (detail.isEmpty()) "" else "  ($detail)") }
        }
        fun block(c: Int) = s.preset().blocks.firstOrNull { cell(it) == c }
        /** A whole preset written; says when the unit dropped the first sending. */
        fun write(what: String, p: Preset) {
            val before = s.rewrites
            val t = System.nanoTime()
            // the step after reads the preset back and fails by itself; here it is only said that the session noticed
            try { s.write(p) } catch (e: NotAppliedException) { println("  note  $what: ${e.message}, and the session said so"); return }
            if (s.rewrites > before) println("  note  $what: the unit said yes to the preset and dropped it; sent again, kept  (%.0f ms in all)".format(ms(t)))
        }
        fun defaults(model: Int): List<Mp>? = ((catalog?.get(model.toString()) as? Map<*, *>)?.get("knobs") as? List<*>)?.map { k ->
            val m = k as Map<*, *>; val d = (m["default"] as? Double) ?: 0.0
            when (m["type"]) { "bool" -> Mp.Bool(d != 0.0); "int" -> Mp.Int(d.toLong()); else -> Mp.F32(d.toFloat()) }
        }

        try {
            val start = s.current()
            if (start.preset == slot) throw Stop("the unit is on preset $slot itself: load another one first, so there is one to go back to")
            val names = s.presetNames()
            val storedBefore = s.stored(slot)
            if (storedBefore != null && Preset.decode(storedBefore).blocks.isNotEmpty()) throw Stop("preset $slot (\"${names[slot].trim()}\") is not empty: nothing done")
            println("on preset ${start.preset} \"${start.name}\"; walking in the edit buffer of $slot \"${names[slot].trim()}\"" + if (bridged) ", through the bridge" else "")

            /** Each part starts from the empty preset freshly loaded, whatever the part before left in the edit buffer. */
            fun fresh() {
                if (s.current().preset == slot) s.select(start.preset)
                val now = s.select(slot)
                if (now.preset != slot || s.preset().blocks.isNotEmpty()) throw Stop("preset $slot did not load empty: stopped")
            }

            for (part in wanted) {
                println(part)
                try {
                    when (part) {
                        "read" -> {
                            fresh()
                            ok("the list has its 126 names", names.size == 126, "${names.size}")
                            val raw = s.currentRaw()
                            ok("the unit counts the preset's DSP", raw[83]?.list?.firstOrNull()?.long != null, "${raw[83]?.list?.firstOrNull()?.long} hundredths of a per cent")
                            ok("and says whether it was edited", raw[117] is Mp.Bool, "${raw[117]}")
                            val e = s.extras()
                            println("  note  editor extras (0x36): " + (e?.let { "load ${it.load}%, input ${it.input}, output ${it.output}, takes its own settings: ${it.writesOwnSettings}" } ?: "this firmware has none"))
                            val irs = s.irs()
                            ok("the IR list is read", true, "${irs.size} in use")
                            ok("a stored preset is read without being loaded", s.stored(start.preset) != null && s.current().preset == slot)
                            val t = s.global(16)
                            ok("a Global Setting is read (the tempo)", t is Mp.F32, "$t")
                            // what a copy of a preset to another position relies on: a loaded preset's tempo is the tempo a save writes
                            s.select(start.preset)
                            val stored = Preset.decode(s.stored(start.preset)!!).tempo
                            val running = (s.global(16) as? Mp.F32)?.value
                            ok("a loaded preset's tempo is the unit's running tempo", running != null && Math.abs(running - stored) < 0.01f, "stored $stored, running $running")
                            s.select(slot)
                        }
                        "block" -> {
                            fresh()
                            s.setModel(1, DRIVE)
                            val b = block(1)
                            ok("a block is added (0x28)", b?.model == DRIVE, "${b?.values?.size} values, ${b?.shown} shown")
                            ok("the preset now counts as edited", (s.currentRaw()[117] as? Mp.Bool)?.value == true)
                            s.setValue(1, 0, Mp.F32(0.61f))
                            ok("a knob is set (0x1e)", (block(1)?.values?.get(0) as? Mp.F32)?.value == 0.61f)
                            s.setOn(1, false)
                            ok("the block is switched off (0x29)", block(1)?.on == false)
                            s.setOn(1, true)
                            ok("and on", block(1)?.on == true)
                            s.move(1, 3)
                            ok("it moves to a free position (0x2b)", block(3)?.model == DRIVE && block(1) == null)
                            ok("with its value", (block(3)?.values?.get(0) as? Mp.F32)?.value == 0.61f)
                            s.move(3, 14)
                            ok("and to the second row", block(14)?.model == DRIVE)
                            s.setModel(14, DRIVE_STEREO)
                            ok("its model is changed", block(14)?.model == DRIVE_STEREO)
                            write("remove", s.preset().withoutBlock(14))
                            ok("it is removed (the whole preset written, 0x15)", s.preset().blocks.isEmpty())
                        }
                        "footswitch" -> {
                            fresh()
                            s.setModel(1, DRIVE)
                            write("FS1", s.preset().withBypass(1, 0, "Alpaca Rouge", Preset.switchColour("distortion")))
                            ok("the block's on/off goes to FS1", s.preset().bypassSwitch(1) == 0)
                            write("FS2 momentary", s.preset().withBypass(1, 1, "Alpaca Rouge", Preset.switchColour("distortion"), momentary = true))
                            ok("to FS2, momentary", s.preset().switches.singleOrNull()?.let { it.switch == 1 && it.momentary } == true)
                            write("look", s.preset().withSwitchLook(1, "Dirty", 2))
                            ok("the footswitch takes a name and a colour", s.preset().switches.singleOrNull()?.let { it.custom == "Dirty" && it.colour == 2 } == true, "${s.preset().switches.singleOrNull()}")
                            write("none", s.preset().withBypass(1, -1, "", 0 to 0))
                            ok("and to none", s.preset().bypassSwitch(1) == -1)
                        }
                        "controllers" -> {
                            fresh()
                            s.setModel(1, DRIVE)
                            val now = block(1)!!.values[0]
                            fun has(source: Int) = s.preset().controllers.any { it.cell == 1 && it.param == 0 && it.source == source && !it.bypass }
                            write("EXP 1", s.preset().withController(1, 0, 1, Mp.F32(0.1f), Mp.F32(0.8f), now, "Drive"))
                            ok("a value goes to EXP 1 with its two ends", s.preset().controllers.any { it.cell == 1 && it.source == 1 && it.min == Mp.F32(0.1f) && it.max == Mp.F32(0.8f) })
                            write("FS2", s.preset().withController(1, 0, 4, Mp.F32(0.2f), Mp.F32(0.9f), now, "Drive"))
                            ok("to FS2", has(4) && s.preset().switches.any { it.switch == 1 && it.kind == 2 })
                            write("snapshots", s.preset().withController(1, 0, 9, Mp.F32(0f), Mp.F32(1f), now, "Drive"))
                            ok("to the snapshots", has(9))
                            write("nothing", s.preset().withController(1, 0, 0, Mp.F32(0f), Mp.F32(1f), now, "Drive"))
                            ok("and to nothing", s.preset().controllers.none { it.cell == 1 })
                            s.assignController(1, 0, Preset.MIDI_CC, 11)
                            val made = s.preset().controllers.firstOrNull { it.cell == 1 && it.source == Preset.MIDI_CC }
                            ok("to a MIDI CC, by the unit's own command (0x25)", made?.number == 11, "$made")
                            write("the CC's ends", s.preset().withControllerRange(1, 0, 0, Mp.F32(0.25f), Mp.F32(0.75f)))
                            ok("the CC's two ends are written", s.preset().controllers.firstOrNull { it.source == Preset.MIDI_CC }?.let { it.min == Mp.F32(0.25f) && it.max == Mp.F32(0.75f) } == true)
                            s.assignController(1, 0, 0)
                            ok("and the CC is taken away", s.preset().controllers.none { it.cell == 1 })
                        }
                        "hold" -> {
                            fresh()
                            s.setModel(1, DRIVE)
                            s.setBypassCc(1, 20)
                            val c = s.preset().controllers.firstOrNull { it.bypass && it.cell == 1 }
                            ok("the block's on/off goes to CC 20, a held footswitch's (0x3f)", c?.number == 20 && c.source == Preset.MIDI_CC, "$c")
                            println("  note  the unit marks the preset as edited after it: ${(s.currentRaw()[117] as? Mp.Bool)?.value}")
                            s.setBypassCc(1, 0)
                            ok("and comes away", s.preset().controllers.none { it.bypass && it.cell == 1 })
                        }
                        "commands" -> {
                            fresh()
                            // each with the values the app's own window starts it with
                            s.setCommand(0, 18, listOf(0, 0, 0, 0))
                            ok("an instant command is kept (0x31)", s.preset().commands[0] == Preset.Command(0, 18, listOf(0, 0, 0, 0, 0, 0)), "${s.preset().commands[0]}")
                            println("  note  the unit marks the preset as edited after it: ${(s.currentRaw()[117] as? Mp.Bool)?.value}")
                            s.setCommand(6, 15, listOf(0, 0, 0))
                            ok("a footswitch's command is kept", s.preset().commands[6].type == 15, "${s.preset().commands[6]}")
                            ok("and the unit made the footswitch's own node for it", s.preset().switches.any { it.switch == 0 && it.kind == 3 }, "${s.preset().switches}")
                            s.setCommand(11, 3, listOf(0, 0, 0, 0))
                            ok("a pedal's command is kept", s.preset().commands[11].type == 3, "${s.preset().commands[11]}")
                            for (c in listOf(11, 6, 0)) s.setCommand(c, 0, emptyList())
                            ok("and each is taken away again", s.preset().commands.all { it.type == 0 }, "${s.preset().commands.filter { it.type != 0 }}")
                            ok("with the footswitch's node", s.preset().switches.none { it.kind == 3 }, "${s.preset().switches}")
                        }
                        "rows" -> {
                            fresh()
                            // in different columns: with two blocks in one, More Blocks refuses every whole preset ("twins" below)
                            s.setModel(1, DRIVE); s.setModel(13, DELAY)
                            ok("a block goes on the second row", block(13)?.model == DELAY)
                            val split = s.preset().routing(Preset.SPLIT); val merge = s.preset().routing(Preset.MERGE)
                            ok("the split and the merge are there", split != null && merge != null, "split model ${split?.model}, merge ${merge?.model}")
                            val values = defaults(CROSSOVER)
                            if (values == null) println("  skip  the split's kinds: no catalog file found (--catalog FILE)") else {
                                write("crossover", s.preset().withSplit(CROSSOVER, values))
                                ok("the split changes kind", s.preset().routing(Preset.SPLIT)?.model == CROSSOVER)
                                val at = 0             // its Frequency, in Hz
                                s.setValue(Preset.SPLIT, at, Mp.F32(1200f))
                                ok("a value of the split is set", s.preset().routing(Preset.SPLIT)?.values?.get(at) == Mp.F32(1200f), "${s.preset().routing(Preset.SPLIT)?.values}")
                            }
                            // the mixer's own Level (its sixth value, in dB)
                            val was = s.preset().routing(Preset.MERGE)!!.values.getOrNull(5) as? Mp.F32
                            if (was == null) println("  skip  the merge keeps its values another way: ${s.preset().routing(Preset.MERGE)?.values}") else {
                                s.setValue(Preset.MERGE, 5, Mp.F32(was.value - 1f))
                                ok("a value of the merge is set", s.preset().routing(Preset.MERGE)?.values?.get(5) == Mp.F32(was.value - 1f))
                            }
                            write("split at 2", s.preset().withRoutingPosition(Preset.SPLIT, 2))
                            write("merge at 8", s.preset().withRoutingPosition(Preset.MERGE, 8))
                            ok("the split and the merge move along the path", s.preset().routingPosition(Preset.SPLIT) == 2 && s.preset().routingPosition(Preset.MERGE) == 8,
                                "${s.preset().routingPosition(Preset.SPLIT)}, ${s.preset().routingPosition(Preset.MERGE)}")
                        }
                        "twins" -> {
                            // two blocks in one column: a customised firmware's More Blocks says yes to a whole preset there and
                            // keeps the old one, by design. Made or noticed, the walk goes on; what may not be is neither.
                            fresh()
                            s.setModel(1, DRIVE); s.setModel(3, DELAY); s.setModel(13, DELAY)
                            fun wrote(what: String, p: Preset, there: (Preset) -> Boolean) {
                                val said = try { s.write(p); null } catch (e: NotAppliedException) { e.message } catch (e: NotTakenException) { e.message }
                                val took = there(s.preset())
                                ok("$what is done, or said not to be", took == (said == null), if (took) "done" + (said?.let { ", but said not to be: $it" } ?: "") else said?.let { "NOT done, and noticed: $it" } ?: "NOT done, and nobody said")
                            }
                            val kind = if (s.preset().routing(Preset.SPLIT)?.model == CROSSOVER) SPLIT_AB else CROSSOVER
                            defaults(kind)?.let { v -> wrote("with two blocks in one column, the split's kind", s.preset().withSplit(kind, v)) { it.routing(Preset.SPLIT)?.model == kind } }
                            wrote("a block's removal", s.preset().withoutBlock(1)) { p -> p.blocks.none { cell(it) == 1 } && p.blocks.size == 2 }
                        }
                        "cab" -> {
                            fresh()
                            s.setModel(5, AMP, CAB)
                            ok("an amp takes a cab", block(5)?.let { it.model == AMP && it.secondModel == CAB } == true, "${block(5)?.second?.size} values of the cab")
                            // the cab's Level (its fifth value, in dB)
                            val was = block(5)?.second?.getOrNull(4) as? Mp.F32
                            if (was == null) println("  skip  the cab keeps its values another way: ${block(5)?.second}") else {
                                s.setValue(5, 4, Mp.F32(was.value - 3f), part = 1)
                                ok("a value of the cab is set", block(5)?.second?.get(4) == Mp.F32(was.value - 3f), "${was.value} to ${was.value - 3f}")
                            }
                            s.setModel(5, AMP)
                            ok("and the cab is taken away", block(5)?.let { it.model == AMP && it.secondModel == -1 } == true)
                        }
                        "snapshots" -> {
                            fresh()
                            s.setModel(1, DRIVE)
                            println("  note  the preset holds ${s.preset().snapshots.size} snapshots")
                            s.recallSnapshot(1)
                            ok("a snapshot is recalled (0x58)", s.currentRaw()[92]?.long == 1L)
                            s.renameSnapshot(1, "Check")
                            ok("and named (0x59)", s.preset().snapshots[1].name == "Check")
                            write("colour", s.preset().withSnapshotColour(1, 6))
                            ok("and coloured", s.preset().snapshots[1].colour == 6)
                            s.setOn(1, false)
                            s.copySnapshot(); s.recallSnapshot(2); s.pasteSnapshot()
                            ok("it is copied and pasted over another (0x5a, 0x5b)", s.preset().snapshots[2].name == "Check" && block(1)?.on == false, "${s.preset().snapshots[2]}, block on: ${block(1)?.on}")
                            // a pasted block's on and off in each snapshot is written straight into the preset: snapshot 2 has the
                            // block off; from snapshot 1, it is written as on there, and snapshot 2 recalled must have it on
                            s.recallSnapshot(0)
                            write("a snapshot's on/off", s.preset().withSnapshotState(1, 1, true))
                            ok("the preset keeps a block's on/off written for another snapshot", s.preset().snapshotStates(1).getOrNull(1) == true, "${s.preset().snapshotStates(1)}")
                            s.recallSnapshot(1)
                            ok("and that snapshot, recalled, has the block that way", block(1)?.on == true, "block on: ${block(1)?.on}")
                        }
                        "ends" -> {
                            fresh()
                            val was = s.preset().inputSource
                            write("input", s.preset().withInputSource(4))
                            ok("the input is taken from the Return", s.preset().inputSource == 4)
                            write("input back", s.preset().withInputSource(was))
                            ok("and from where it was", s.preset().inputSource == was, "$was")
                            // the input gate's Threshold and the output's Level: each its end's second value, in dB
                            for ((end, name) in listOf(0 to "input", 9 to "output")) {
                                val values = s.preset().endValues(end)
                                val at = 1
                                if (values.getOrNull(at) !is Mp.F32) { println("  skip  the $name keeps its values another way: $values"); continue }
                                val v = (values[at] as Mp.F32).value
                                val to = v - 2f
                                s.setValue(end, at, Mp.F32(to))
                                ok("a value of the $name is set", s.preset().endValues(end)[at] == Mp.F32(to), "$v to $to; now ${s.preset().endValues(end)}")
                            }
                            write("tempo", s.preset().withTempo(97f))
                            ok("the preset takes a tempo", s.preset().tempo == 97f, "${s.preset().tempo}; the unit runs at ${s.global(16)}")
                        }
                        "whole" -> {
                            // stored presets written whole into the empty one's edit buffer, as a file or a backup's preset comes in
                            fresh()
                            for (n in whole.ifEmpty { listOf(start.preset) }) {
                                val doc = s.stored(n)
                                if (doc == null) { println("  skip  $n has no document"); continue }
                                val p = Preset.decode(doc)
                                val before = s.rewrites
                                val t = System.nanoTime()
                                try {
                                    s.write(p)
                                    val got = s.preset()
                                    ok("preset $n comes whole into the edit buffer", got.blocks.map { it.model } == p.blocks.map { it.model },
                                        "${p.blocks.size} blocks, %.0f ms".format(ms(t)) + if (s.rewrites > before) "; DROPPED the first time, kept the second" else "")
                                } catch (e: NotAppliedException) {
                                    ok("preset $n comes whole into the edit buffer", false, "the unit kept the preset before it: the guard stopped there")
                                } catch (e: NotTakenException) {
                                    ok("preset $n comes whole into the edit buffer", false, "dropped twice: the guard stopped there (${e.message})")
                                }
                            }
                            val back = s.preset()
                            write("as it came", back)
                            ok("the edit buffer written back as it came reads the same", s.preset().encode().contentEquals(back.encode()))
                        }
                        "moreblocks" -> {
                            fresh()
                            if (s.global(MORE_BLOCKS)?.long != 1L) println("  skip  More Blocks is off (or this firmware has none): a ninth block would be refused, and is not asked for") else {
                                for (c in (1..8) + listOf(11)) s.setModel(c, DRIVE)
                                ok("with More Blocks on, a ninth block is taken", s.preset().blocks.size == 9, "DSP ${s.currentRaw()[83]?.list?.firstOrNull()?.long}")
                            }
                        }
                        "buildinfo" -> {
                            val info = s.buildInfo()
                            println("  note  build info (0x50): " + (info?.let { "version ${it.version}, ${it.features.size} features (${it.features.joinToString(" ")}), ${it.namSlots} NAM slots" }
                                ?: "refused: this firmware does not tell what it has"))
                            ok("the session goes on after it", s.current().preset >= 0)
                        }
                    }
                } catch (e: RefusedException) {
                    println("  REFUSED  $part: ${e.message}")
                    println("stopped: switch the unit off and on, then go on with --from ${PARTS.getOrNull(PARTS.indexOf(part) + 1) ?: "(nothing: it was the last part)"}")
                    failed += "$part: refused"
                    exit = 3
                    break
                }
            }
            // every change thrown away
            if (exit == 0) {
                val end = s.select(start.preset)
                ok("back on the preset it started on", end.preset == start.preset && end.name == start.name, "${end.preset} \"${end.name}\"")
                ok("and the test preset is stored as it was", s.stored(slot).let { (it == null && storedBefore == null) || (it != null && storedBefore != null && it.contentEquals(storedBefore)) })
                ok("with no edits waiting", (s.currentRaw()[117] as? Mp.Bool)?.value == false)
            }
        } catch (e: Stop) {
            println(e.why); exit = 2
        } catch (e: ProtocolException) {
            println("  STOPPED ANSWERING  ${e.message}")
            println("stopped: switch the unit off and on before anything else")
            failed += "the unit stopped answering"; exit = 3
        } finally { runCatching { s.close() } }
        println()
        println("$passed passed, ${failed.size} failed, in %.0f s".format(ms(began) / 1000))
        failed.forEach { println("  failed: $it") }
        return if (exit != 0) exit else if (failed.isEmpty()) 0 else 1
    }
}
