package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Presets HX Edit exported, each against the same preset as the unit stores it. They are their owner's and stay outside the
 * repository: the test runs when HLX_DIR (files named by their slot, 000.hlx…) and HXP_DIR (the unit's, "000 name.hxp"…)
 * say where they are, and is skipped otherwise. HLX_OUT, when given, takes the full account.
 */
class HlxRealFilesTest {
    private val models = HlxFixtures.models

    private val tally = sortedMapOf<String, Int>()
    private val out = StringBuilder()
    private fun note(kind: String, line: String = "") { tally[kind] = (tally[kind] ?: 0) + 1; if (line.isNotEmpty() && (tally[kind] ?: 0) <= 6) out.append("$kind: $line\n") }
    private fun count(kind: String, by: Int = 1) { tally[kind] = (tally[kind] ?: 0) + by }

    private fun same(v: Mp?, g: Any?): Boolean = when (v) {
        is Mp.Bool -> g == v.value || g == (if (v.value) 1.0 else 0.0)
        is Mp.F32 -> g is Double && Math.abs(g - v.value.toDouble()) <= 1e-4 * maxOf(1.0, Math.abs(g))
        is Mp.Int -> g == v.value.toDouble() || g == (v.value != 0L)
        else -> false
    }
    private fun cellOf(b: Preset.Block) = (if (b.row == 0) Preset.ROW_A else Preset.ROW_B)[b.column]

    private fun bare(p: Preset) = HlxFixtures.bare(p)
    private fun looks(p: Preset) = HlxFixtures.looks(p)
    private fun moves(p: Preset) = HlxFixtures.moves(p)

    @Suppress("UNCHECKED_CAST")
    private fun diff(path: String, real: Any?, ours: Any?) {
        val at = path.replace(Regex("(block|cab|snapshot|commandInst)\\d+"), "$1N")
        when {
            real is Map<*, *> && ours is Map<*, *> -> {
                for (k in real.keys) if (k !in ours.keys) note("EXPORT key of HX Edit's not written: $at/${if (at.endsWith("blockN") || at.endsWith("cabN")) (if ((k as String).startsWith("@")) k else "<knob>") else k}", "$path/$k")
                for (k in ours.keys) if (k !in real.keys) note("EXPORT key written that HX Edit's has not: $at/${if (at.endsWith("blockN") || at.endsWith("cabN")) (if ((k as String).startsWith("@")) k else "<knob>") else k}", "$path/$k")
                for (k in real.keys) if (k in ours.keys) diff("$path/$k", real[k], ours[k])
            }
            real is Double && ours is Double -> { count("export values compared"); if (Math.abs(real - ours) > 1e-4 * maxOf(1.0, Math.abs(real))) note("EXPORT value differs: ${at.substringAfterLast('/').let { if (it.startsWith("@")) "$at" else at.substringBeforeLast('/') + "/<value>" }}", "$path real=$real ours=$ours") }
            real == ours -> count("export values compared")
            else -> note("EXPORT value differs: $at", "$path real=$real ours=$ours")
        }
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun `every file of HX Edit's against the unit's own preset`() {
        val hlxDir = File(System.getenv("HLX_DIR") ?: "")
        val hxpDir = File(System.getenv("HXP_DIR") ?: "")
        assumeTrue("no files of HX Edit at HLX_DIR and HXP_DIR", System.getenv("HLX_DIR") != null && hlxDir.isDirectory && hxpDir.isDirectory)
        for (h in hlxDir.listFiles { f -> f.extension == "hlx" }!!.sortedBy { it.name }) {
            val n = h.name.take(3)
            val text = h.readText()
            val file = Hlx.read(text)
            count("files read")
            val x = hxpDir.listFiles()!!.firstOrNull { it.name.startsWith("$n ") && it.name.endsWith(".hxp") } ?: run { note("no unit file", n); continue }
            val unit = Preset.decode(x.readBytes())
            for (l in file.left) note("left by the reader: ${l.what}", "$n $l")

            // the blocks: models, values
            val plan = Hlx.plan(file, models)
            for (l in plan.left) note("LEFT by the plan: ${l.what}", "$n $l")
            if (plan.blocks.map { it.cell }.toSet() != unit.blocks.map { cellOf(it) }.toSet()) { note("PLACES DIFFER", n); continue }
            for (b in unit.blocks) {
                count("blocks")
                val got = plan.blocks.single { it.cell == cellOf(b) }
                if (got.model != b.model) note("MODEL DIFFERS", "$n unit=${models.symbol(b.model)} file=${got.block.model} ${got.block.stereo} -> ${models.symbol(got.model)}")
                if (got.cab != b.secondModel) note("CAB DIFFERS", "$n unit=${models.symbol(b.secondModel)} file=${got.block.cab?.model}")
                if (got.block.on != b.on) note("ON DIFFERS", n)
                for (v in got.values) {
                    val stored = if (v.part == 0) b.values.take(b.shown) else b.second.take(models.knobs(b.secondModel).size)
                    count("values compared")
                    if (v.index >= stored.size) note("file knob the stored preset is too old to hold", "$n ${models.symbol(if (v.part == 0) b.model else b.secondModel)} ${v.knob}")
                    else if (!same(stored[v.index], v.value)) note("VALUE DIFFERS", "$n ${models.symbol(b.model)} ${v.knob} unit=${stored[v.index]} file=${v.value}")
                }
                for ((part, id, stored) in listOf(Triple(0, b.model, b.values.take(b.shown)), Triple(1, b.secondModel, b.second))) if (id >= 0)
                    for ((i, k) in models.knobs(id).withIndex()) if (i < stored.size && got.values.none { it.part == part && it.index == i })
                        note("unit knob the file has not: ${Hlx.family(models.symbol(id)!!).first} $k", "$n")
            }
            // the split and the merge
            for ((r, c) in listOf(file.split to Preset.SPLIT, file.join to Preset.MERGE)) {
                val u = unit.routing(c)!!
                if (models.find(r!!.model) != u.model) note("ROUTING MODEL DIFFERS", "$n ${r.model} ${models.symbol(u.model)}")
                else for ((k, v) in r.values) { val i = Hlx.knob(models, u.model, k); count("values compared"); if (i < 0) note("ROUTING KNOB UNKNOWN", "$n ${r.model} $k") else if (!same(u.values[i], v)) note("ROUTING VALUE DIFFERS", "$n ${r.model} $k ${u.values[i]} $v") }
            }
            // the snapshots
            if (file.current != unit.snapshot) note("CURRENT SNAPSHOT DIFFERS", n)
            file.snapshots.forEachIndexed { i, s ->
                val u = unit.snapshots[i]
                if (s.name != u.name || s.valid != u.valid || s.colour != u.colour) note("SNAPSHOT DIFFERS", "$n $i $s $u")
                val states = unit.snapshotStates(i)
                for ((place, on) in s.states) { count("snapshot states compared"); if (states[(if (place.first == 0) Preset.ROW_A else Preset.ROW_B)[place.second]] != on) note("SNAPSHOT STATE DIFFERS", "$n $i $place") }
            }
            // the rest, given to the unit's preset stripped of it
            val stripped = bare(unit)
            if (stripped.controllers.any { !it.bypass } || stripped.switches.isNotEmpty() || stripped.commands.any { it.type != 0 }) note("THE STRIPPED PRESET STILL HOLDS SOMETHING", n)
            count("controllers", unit.controllers.size); count("footswitch assignments", unit.switches.size); count("commands", unit.commands.count { it.type != 0 })
            val (dressed, left) = Hlx.dress(stripped, file, models)
            for (l in left) note("LEFT by the dressing: ${l.what}", "$n $l")
            fun check(what: String, a: Any?, b: Any?) { count("dressing: things compared"); if (a != b) note("DRESSING DIFFERS: $what", "$n\n   unit=$a\n   ours=$b") }
            check("blocks", unit.blocks, dressed.blocks)
            check("split and merge places", listOf(Preset.SPLIT, Preset.MERGE).map { unit.routingPosition(it) }, listOf(Preset.SPLIT, Preset.MERGE).map { dressed.routingPosition(it) })
            check("tempo", unit.tempo, dressed.tempo)
            check("snapshots", unit.snapshots, dressed.snapshots)
            // HX Edit writes a number a hair off the unit's (0.1 as 0.10000002)
            fun near(l: List<Mp>) = l.map { if (it is Mp.F32) "%.4f".format(it.value) else it.toString() }
            check("input", listOf(near(unit.endValues(0)), unit.inputImpedance, unit.inputPad, unit.inputSource), listOf(near(dressed.endValues(0)), dressed.inputImpedance, dressed.inputPad, dressed.inputSource))
            check("output", near(unit.endValues(9)), near(dressed.endValues(9)))
            check("footswitches", looks(unit), looks(dressed))
            check("controllers", moves(unit), moves(dressed))
            check("commands", unit.commands to (0 until 3).map { s -> unit.commands.map { unit.snapshotCommand(s, it.slot) } }, dressed.commands to (0 until 3).map { s -> dressed.commands.map { dressed.snapshotCommand(s, it.slot) } })
            check("counts beside the snapshots", listOf(7L, 8L).map { unit.sections[10]?.map?.get(it) }, listOf(7L, 8L).map { dressed.sections[10]?.map?.get(it) })

            // the unit's preset written as a file, against HX Edit's
            val real = Json.parse(text) as Map<String, Any?>
            val ours = (Json.parse(Hlx.write(unit, file.name, models)) as Map<String, Any?>).toMutableMap()
            // what is this app's own to say, and where HX Edit's cursor was
            val data = (ours["data"] as Map<String, Any?>).toMutableMap(); ours["data"] = data
            data["meta"] = (data["meta"] as Map<String, Any?>) - setOf("application", "modifieddate", "appversion")
            fun tone(m: Map<String, Any?>) = (m["data"] as Map<String, Any?>)["tone"] as Map<String, Any?>
            fun uncursored(m: Map<String, Any?>) = m + ("data" to ((m["data"] as Map<String, Any?>) + ("tone" to (tone(m) + ("global" to ((tone(m)["global"] as Map<String, Any?>).filterKeys { !it.startsWith("@cursor") && it != "@DtSelect" }))
                + ("variax" to emptyMap<String, Any?>())))))
            diff("", uncursored(real), uncursored(ours))
            // and what was written reads back as the file HX Edit wrote
            val back = Hlx.read(Hlx.write(unit, file.name, models))
            if (back.blocks.map { it.copy(values = emptyMap(), cab = null) } != file.blocks.map { it.copy(values = emptyMap(), cab = null) }) note("WRITTEN AND READ BLOCKS DIFFER", n)
            if (back.controllers.map { it.copy(min = 0, max = 0, snapshots = emptyList()) }.toSet() != file.controllers.map { it.copy(min = 0, max = 0, snapshots = emptyList()) }.toSet()) note("WRITTEN AND READ CONTROLLERS DIFFER", "$n\n  ${back.controllers}\n  ${file.controllers}")
            if (back.switches.toSet() != file.switches.toSet()) note("WRITTEN AND READ FOOTSWITCHES DIFFER", "$n\n  ${back.switches}\n  ${file.switches}")
            if (back.commands != file.commands) note("WRITTEN AND READ COMMANDS DIFFER", n)
        }
        val account = tally.entries.joinToString("\n") { "${it.value}\t${it.key}" } + "\n\n" + out
        System.getenv("HLX_OUT")?.let { File(it).writeText(account) }
        // capitals are what must not happen
        assertEquals(account, emptyList<String>(), tally.keys.filter { k -> k.takeWhile { it != ':' }.let { it == it.uppercase() && it.any { c -> c.isLetter() } } })
    }
}
