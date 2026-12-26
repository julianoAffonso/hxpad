package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * What a whole restore of HX Edit's backup works out with no unit: which positions differ from what the unit stores, the
 * order they are taken in, and what is passed over. The backup is put together here (no one's presets); the unit's stored
 * presets are what the unit would hold once it had built the backup's ([HlxFixtures.made], then [Hlx.dress]).
 */
class HxbRestoreTest {
    private val models = HlxFixtures.models

    private fun preset(name: String, drive: Double, on: Boolean = true, snapshot: String = "SNAPSHOT 1", tempo: Int = 92) = """{"meta": {"name": "$name"}, "device": 2162694, "tone": {
        "dsp0": {"block0": {"@model": "HD2_DistHorizonDrive", "@path": 0, "@position": 3, "@enabled": $on, "@stereo": false, "@type": 0, "Drive": $drive, "Level": 0.6},
                 "inputA": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 1, "noiseGate": false, "threshold": -48, "decay": 0.5},
                 "outputA": {"@model": "HelixStomp_AppDSPFlowOutputMain", "@output": 1, "pan": 0.5, "gain": 0}},
        "dsp1": {}, "snapshot0": {"@name": "$snapshot", "@valid": true, "@ledcolor": 0, "@tempo": $tempo, "blocks": {"dsp0": {"block0": $on}}},
        "global": {"@model": "@global_params", "@current_snapshot": 0, "@tempo": $tempo, "@topology0": "A"}}}"""

    @Suppress("UNCHECKED_CAST")
    private fun entry(slot: Int, json: String) = (Json.parse(json) as Map<String, Any?>).let { Hxb.Entry(slot, (it["meta"] as Map<String, Any?>)["name"] as String, it) }
    private fun backup(vararg entries: Hxb.Entry) = Hxb.Opened(2162694, 0x03800000, 1700000000, emptyList(), "PRESETS", entries.toList())

    /** The document a unit stores once it built that preset and it was saved. */
    private fun stored(json: String): Preset {
        @Suppress("UNCHECKED_CAST") val file = Hlx.of(Json.parse(json) as Map<String, Any?>)
        return Hlx.dress(HlxFixtures.made(Hlx.plan(file, models)), file, models).first
    }
    private fun file(e: Hxb.Entry) = Hlx.of(e.data)

    @Test fun `a stored preset built from the backup's is the same, and one thing changed makes it differ`() {
        val a = entry(0, preset("Limpo", 0.25))
        val unit = stored(preset("Limpo", 0.25))
        assertEquals(emptyList<String>(), HxbRestore.differences(unit, file(a), models))
        assertTrue(HxbRestore.same(unit, file(a), models))
        // the name is not the preset: the same blocks under another name are the same
        assertTrue(HxbRestore.same(unit, file(entry(0, preset("Outro nome", 0.25))), models))
        // a hair off, as HX Edit writes a number, is the same value
        assertTrue(HxbRestore.same(unit, file(entry(0, preset("Limpo", 0.25000002))), models))
        for ((what, other) in listOf("a value" to preset("Limpo", 0.26), "on or off" to preset("Limpo", 0.25, on = false), "a snapshot's name" to preset("Limpo", 0.25, snapshot = "VERSO"),
            "the tempo" to preset("Limpo", 0.25, tempo = 120)))
            assertFalse(what, HxbRestore.same(unit, file(entry(0, other)), models))
        // another model in the same place
        assertFalse(HxbRestore.same(unit, file(entry(0, preset("Limpo", 0.25).replace("HD2_DistHorizonDrive", "HD2_DistScream808"))), models))
        // a block more in the unit than in the backup
        val more = HlxFixtures.withBlock(unit, Preset.ROW_A[5], models.find("HD2_DistScream808Mono") ?: models.find("HD2_DistScream808")!!, values = emptyList())
        assertFalse(HxbRestore.same(more, file(a), models))
    }

    @Test fun `rows in series are not the file's, and a preset built after such a one does not have them`() {
        val a = entry(0, preset("Limpo", 0.25)); val unit = stored(preset("Limpo", 0.25)).withRows(Preset.SERIAL)
        assertEquals(listOf("how the rows run"), HxbRestore.differences(unit, file(a), models))
        assertEquals(Preset.PARALLEL, HxbRestore.stripped(unit, models).rows); assertEquals(Preset.PARALLEL, HxbRestore.blank(unit, models).rows)
    }

    @Test fun `what differs is told in a few words`() {
        val unit = stored(preset("Limpo", 0.25))
        val said = HxbRestore.differences(unit, file(entry(0, preset("Limpo", 0.6, tempo = 120))), models)
        assertTrue(said.toString(), said.any { it.endsWith(": Drive") } && "the tempo" in said)
    }

    @Test fun `a command, a footswitch or a controller left in the unit's preset makes it differ, and stripped it is bare`() {
        val a = entry(0, preset("Limpo", 0.25))
        val unit = stored(preset("Limpo", 0.25))
        val cell = Preset.ROW_A[3]
        val withCommand = unit.withCommand(0, 18, listOf(1, 64, 127, 0))
        assertFalse(HxbRestore.same(withCommand, file(a), models))
        val withSwitch = unit.withBypass(cell, 1, "Horizon", 0 to 0)
        assertFalse(HxbRestore.same(withSwitch, file(a), models))
        val withController = unit.withController(cell, 0, 1, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.25f), "Drive")
        assertFalse(HxbRestore.same(withController, file(a), models))
        // what the edit buffer is made before a preset is built in it: nothing of the one before
        for (p in listOf(withCommand, withSwitch, withController)) {
            val bare = HxbRestore.stripped(p, models)
            assertEquals(emptyList<Preset.Command>(), bare.commands.filter { it.type != 0 })
            assertEquals(emptyList<Preset.Controller>(), bare.controllers.filter { !it.bypass })
            assertEquals(emptyList<Preset.Switch>(), bare.switches.filter { it.kind == 1 })
            assertEquals(120f, bare.tempo)
        }
        // the same as the tests' own "bare"
        assertEquals(HlxFixtures.bare(withController).encode().toList(), HxbRestore.stripped(withController, models).encode().toList())
    }

    @Test fun `only the positions that differ are written, in the order of their positions, and a name alone is told apart`() {
        // the backup lists them out of order, as nothing says it will not
        val backup = backup(entry(7, preset("Solo", 0.75)), entry(0, preset("Limpo", 0.25)), entry(3, preset("Base", 0.5)), entry(5, preset("Novo nome", 0.4)), entry(9, preset("Vazio lá", 0.1)))
        val unit = mapOf(0 to stored(preset("Limpo", 0.25)), 3 to stored(preset("Base", 0.55)), 5 to stored(preset("x", 0.4)), 7 to stored(preset("Solo", 0.75)))
        val names = List(126) { when (it) { 0 -> "Limpo"; 3 -> "Base"; 5 -> "Nome velho"; 7 -> "Solo "; else -> "New Preset" } }
        val asked = ArrayList<Int>()
        val plan = HxbRestore.plan(backup, { asked += it; unit[it]?.encode() }, names, models)
        assertEquals(listOf(0, 3, 5, 7, 9), plan.map { it.slot })
        assertEquals(listOf(0, 3, 5, 7, 9), asked)
        assertEquals(listOf(HxbRestore.Need.NOTHING, HxbRestore.Need.WRITE, HxbRestore.Need.RENAME, HxbRestore.Need.NOTHING, HxbRestore.Need.WRITE), plan.map { it.need })
        assertEquals(listOf("Limpo", "Base", "Novo nome", "Solo", "Vazio lá"), plan.map { it.name })
        // a position the backup has empty is not in it: nothing is planned for 1, 2, 4…
        assertTrue(plan.none { it.slot in setOf(1, 2, 4, 6, 8) })
        assertTrue(plan.all { it.file != null && it.why.isEmpty() })
    }

    @Test fun `what cannot be restored is passed over and said`() {
        val names = List(126) { "New Preset" }
        // a preset that does not read as one, and a position this unit has not
        val bad = Hxb.Entry(2, "Quebrado", mapOf("tone" to mapOf("dsp0" to "not a path"), "meta" to mapOf("name" to "Quebrado")))
        val far = entry(200, preset("Longe", 0.5))
        val plan = HxbRestore.plan(backup(far, bad), { null }, names, models)
        assertEquals(listOf(2, 200), plan.map { it.slot })
        for (i in plan) { assertEquals(HxbRestore.Need.NOTHING, i.need); assertTrue(i.why.isNotEmpty()) }
        assertEquals(null, plan[1].file)
        // a stored document that does not decode is a position to write
        val one = HxbRestore.item(entry(1, preset("Limpo", 0.25)), { ByteArray(80) }, names, models)
        assertEquals(HxbRestore.Need.WRITE, one.need)
    }

    @Test fun `the name saved is the backup's, cut to the unit's sixteen, and the unit's when the backup gives none`() {
        assertEquals("Um nome bem comp", HxbRestore.name(entry(0, preset("Um nome bem comprido demais", 0.1)), "Velho"))
        assertEquals("Velho", HxbRestore.name(entry(0, preset("  ", 0.1)), " Velho "))
    }

    /** A unit that builds what it is asked, on top of nothing, and keeps a list of what was done to it. */
    private inner class Stand(val slots: MutableMap<Int, Preset>, val names: MutableList<String>, val spoil: (Preset) -> Preset = { it }, val left: List<Hlx.Left> = emptyList()) : HxbRestore.Target {
        val did = ArrayList<String>()
        private var buffer = HlxFixtures.empty()
        override fun stored(slot: Int) = slots[slot]?.encode()
        override fun build(file: Hlx.Preset): List<Hlx.Left> { did += "build"; buffer = spoil(Hlx.dress(HlxFixtures.made(Hlx.plan(file, models)), file, models).first); return left }
        override fun built() = buffer
        override fun save(slot: Int, name: String, document: ByteArray) { did += "save $slot"; if (keeps) slots[slot] = Preset.decode(document); names[slot] = name }
        /** false: a save is answered and nothing is there */
        var keeps = true
        override fun arrived(slot: Int, document: ByteArray) = slots[slot]?.encode()?.contentEquals(document) == true
    }
    private fun names(vararg given: Pair<Int, String>) = MutableList(126) { i -> given.toMap()[i] ?: "New Preset" }

    @Test fun `a whole restore builds and saves what differs, saves a name with the preset it has, and a second one does nothing`() {
        val backup = backup(entry(7, preset("Solo", 0.75)), entry(0, preset("Limpo", 0.25)), entry(3, preset("Base", 0.5, tempo = 140)), entry(5, preset("Novo nome", 0.4)))
        val unit = Stand(mutableMapOf(0 to stored(preset("Limpo", 0.25)), 3 to stored(preset("Base", 0.55)), 5 to stored(preset("x", 0.4))), names(0 to "Limpo", 3 to "Base", 5 to "Velho"),
            spoil = { it.withTempo(77f) })          // the unit answers with the tempo it runs at
        val told = ArrayList<Pair<Int, Int>>()
        val r = HxbRestore.run(backup, unit, unit.names.toList(), models) { done, of -> told += done to of }
        assertEquals(listOf("build", "save 3", "save 5", "build", "save 7"), unit.did)
        assertEquals(listOf(3, 1), listOf(r.written, r.same))
        assertTrue(r.skipped.isEmpty() && r.partly.isEmpty() && r.stopped == null && r.untouched.isEmpty())
        assertEquals("a name alone: the unit's own document again", stored(preset("x", 0.4)).encode().toList(), unit.slots[5]!!.encode().toList())
        assertEquals((0..4).map { it to 4 }, told)
        assertEquals("the backup's tempo, not the running one", 140f, unit.slots[3]!!.tempo)
        assertEquals(listOf("Limpo", "Base", "Novo nome", "Solo"), listOf(0, 3, 5, 7).map { unit.names[it] })
        unit.did.clear()
        val again = HxbRestore.run(backup, unit, unit.names.toList(), models) { _, _ -> }
        assertEquals(emptyList<String>(), unit.did)
        assertEquals(listOf(0, 4), listOf(again.written, again.same))
    }

    @Test fun `the first failure ends the restore, and says what was and what was not restored`() {
        val backup = backup(entry(1, preset("Um", 0.25)), entry(2, preset("Dois", 0.5)), entry(4, preset("Quatro", 0.6)), entry(8, preset("Oito", 0.7)))
        val before = stored(preset("Meu", 0.9))
        fun stand(spoil: (Preset) -> Preset = { it }, left: List<Hlx.Left> = emptyList()) = Stand(mutableMapOf(1 to stored(preset("Um", 0.25)), 2 to before, 4 to before, 8 to before), names(1 to "Um", 2 to "Meu", 4 to "Meu", 8 to "Meu"), spoil, left)
        fun run(unit: HxbRestore.Target) = HxbRestore.run(backup, unit, names(1 to "Um", 2 to "Meu", 4 to "Meu", 8 to "Meu"), models) { _, _ -> }
        fun check(r: HxbRestore.Report, at: Int, written: Int, after: List<Int>, why: String) {
            assertEquals(at, r.stopped!!.first.slot); assertTrue(r.stopped!!.second, why in r.stopped!!.second)
            assertEquals(listOf(written, 1), listOf(r.written, r.same)); assertEquals(after, r.untouched.map { it.slot })
        }
        // a block the unit did not make, a block and a value it refused: nothing is saved, and the next is not even built
        val lacking = stand(spoil = { it.withoutBlock(Preset.ROW_A[3]) })
        check(run(lacking), 2, 0, listOf(4, 8), "every block")
        val block = stand(left = listOf(Hlx.Left(Hlx.What.BLOCK_REFUSED, "Horizon Drive", "-3")))
        check(run(block), 2, 0, listOf(4, 8), "Horizon Drive")
        val value = stand(left = listOf(Hlx.Left(Hlx.What.VALUE, "Horizon Drive: Drive = 9.0", "-3")))
        check(run(value), 2, 0, listOf(4, 8), "Drive = 9.0")
        for (u in listOf(lacking, block, value)) { assertEquals(listOf("build"), u.did); assertEquals(before.encode().toList(), u.slots[2]!!.encode().toList()) }
        // the save's guard speaks up at the second one written: the first stays restored, the last is not touched
        val inner = stand()
        val guarded = object : HxbRestore.Target by inner { override fun save(slot: Int, name: String, document: ByteArray) { if (slot == 4) throw NotTakenException(1); inner.save(slot, name, document) } }
        check(run(guarded), 4, 1, listOf(8), "")
        assertEquals(listOf("build", "save 2", "build"), inner.did)
        assertEquals(before.encode().toList(), inner.slots[8]!!.encode().toList())
        // no answer while a stored preset is read
        val silent = stand()
        check(run(object : HxbRestore.Target by silent { override fun stored(slot: Int): ByteArray? = if (slot == 2) throw ProtocolException("no answer") else silent.stored(slot) }), 2, 0, listOf(4, 8), "no answer")
        assertEquals(emptyList<String>(), silent.did)
    }

    @Test fun `a save the unit answers and does not keep is told, not counted, and the next one is still tried`() {
        val unit = Stand(mutableMapOf(5 to stored(preset("x", 0.4))), names(5 to "Velho")).also { it.keeps = false }
        val backup = backup(entry(1, preset("Um", 0.25)), entry(2, preset("Dois", 0.5)), entry(5, preset("Novo", 0.4)))
        val r = HxbRestore.run(backup, unit, unit.names.toList(), models) { _, _ -> }
        assertEquals(listOf(1, 2), r.skipped.map { it.first.slot })
        assertTrue(r.skipped[0].second, "did not keep" in r.skipped[0].second)
        assertEquals("a name alone leaves the document it had", listOf(1, 0), listOf(r.written, r.same))
        assertEquals(null, r.stopped)
    }

    @Test fun `what was read too soon is settled by what the file says`() {
        val said = preset("Limpo", 0.25).replace("\"global\":", """"snapshot1": {"@name": "B", "@valid": true, "@ledcolor": 0, "@tempo": 92, "blocks": {"dsp0": {"block0": false}}},
            "snapshot2": {"@name": "C", "@valid": true, "@ledcolor": 0, "@tempo": 92, "blocks": {"dsp0": {"block0": true}}}, "global":""")
        val f = file(entry(0, said)); val at = Preset.ROW_A[f.blocks.single().position]
        // the unit's answers: a snapshot with the state of the one before, the last one not marked, the block as another snapshot has it
        val read = stored(said).withSnapshotValid(1, true).withSnapshotState(1, at, true).withSnapshotValid(2, false).withSnapshotState(2, at, false).withOn(at, false)
        val q = Hlx.settled(read, f, models)
        assertEquals(listOf(true, true, true), q.snapshots.take(3).map { it.valid })
        assertEquals(listOf(false, true), listOf(1, 2).map { q.snapshotStates(it)[at] })
        assertTrue(q.blocks.single().on)
        assertTrue("settled twice is settled once", q === Hlx.settled(q, f, models))
        assertTrue("one the unit has not marked is written again", "snapshot 3: never visited" in HxbRestore.differences(q.withSnapshotValid(2, false), f, models))
    }

    @Test fun `each snapshot's own value is the file's, not the one of the snapshot before`() {
        fun shot(n: Int, v: Double) = """"snapshot$n": {"@name": "S$n", "@valid": true, "@ledcolor": 0, "@tempo": 92, "blocks": {"dsp0": {"block0": true}}, "controllers": {"dsp0": {"block0": {"Drive": {"@fs_enabled": false, "@value": $v}}}}}, """
        val said = preset("Limpo", 0.25).replace("\"global\":", shot(1, 0.5) + shot(2, 0.9) + """"controller": {"dsp0": {"block0": {"Drive": {"@min": 0, "@max": 1, "@controller": 9}}}}, "global":""")
        val f = file(entry(0, said)); val right = stored(said); val i = right.controllers.single { !it.bypass }.index
        val late = right.withSnapshotValue(2, i, Mp.F32(0.5f))
        assertTrue("what moves a value" in HxbRestore.differences(late, f, models))
        assertEquals(listOf(0.5f, 0.9f), listOf(1, 2).map { (Hlx.settled(late, f, models).snapshotValue(it, i)!!.first as Mp.F32).value })
    }

    /**
     * A setlist of HX Edit's format against the unit's own presets, and the presets the app built from it on a unit: the owner's, outside the
     * repository. Runs when HLS_FILE, HLS_STORED and HLS_BUILT (folders of 000.hxp…) say where they are.
     */
    @Test fun `a real setlist built on a unit is the unit's own once settled`() {
        val hls = System.getenv("HLS_FILE"); org.junit.Assume.assumeTrue("no setlist at HLS_FILE", hls != null)
        val opened = Hls.open(java.io.File(hls!!).readText())!!
        val said = ArrayList<String>(); var n = 0
        for (e in opened.backup.presets) {
            fun of(dir: String) = java.io.File(System.getenv(dir), "%03d.hxp".format(e.slot)).takeIf { it.exists() }?.let { Preset.decode(it.readBytes()) }
            val own = of("HLS_STORED") ?: continue; val built = of("HLS_BUILT") ?: continue; val f = file(e); n++
            HxbRestore.differences(own, f, models).let { if (it.isNotEmpty()) said += "%03d own: $it".format(e.slot) }
            val q = Hlx.settled(built, f, models)
            HxbRestore.differences(q, f, models).let { if (it.isNotEmpty()) said += "%03d settled: $it".format(e.slot) }
            // one the owner never visited says nothing, and the unit marks the one it opens on
            val visited = own.snapshots.indices.filter { own.snapshots[it].valid }
            fun heard(p: Preset) = listOf(p.blocks.map { b -> listOf(b.cell, b.model, b.on, b.values.take(b.shown)) }, visited.map { p.snapshots[it].valid }, visited.map { s -> p.heardStates(s) to
                p.controllers.filter { !it.bypass }.map { c -> listOf(c.cell, c.part, c.param, c.source, c.min, c.max, p.snapshotValue(s, c.index)?.first.takeIf { c.source !in 1..2 }) }.toSet() }, listOf(p.routing(Preset.SPLIT), p.routing(Preset.MERGE)),
                p.switches.filter { it.place == 0 }.map { listOf(it.switch, it.kind, it.cell, it.param) }.toSet(), p.commands)
            heard(own).zip(heard(q)).forEachIndexed { k, (a, b) -> if (a != b) said += "%03d heard $k: %s | %s".format(e.slot, a, b) }
        }
        System.getenv("HLS_OUT")?.let { java.io.File(it).writeText("$n presets\n" + said.joinToString("\n")) }
        assertEquals("$n presets", emptyList<String>(), said)
    }

    @Test fun `of all a footswitch holds the file's first one names it, and another in its place is told`() {
        fun said(blockFirst: Boolean) = preset("Limpo", 0.25).replace("\"global\":", """"footswitch": {"dsp0": {"block0": {"@fs_index": 1, "@fs_label": "Horizon", "@fs_momentary": false, "@fs_enabled": true, "@fs_primary": $blockFirst}}},
            "controller": {"dsp0": {"block0": {"Drive": {"@min": 0.1, "@max": 0.9, "@controller": 3, "@fs_label": "Drive", "@fs_momentary": false, "@fs_enabled": false, "@fs_primary": ${!blockFirst}}}}}, "global":""")
        fun first(p: Preset) = p.switches.single { it.switch == 0 && it.place == 0 }.kind
        assertEquals("the block's on and off", 1, first(stored(said(true)))); assertEquals("the value it steps", 2, first(stored(said(false))))
        for (p in listOf(stored(said(true)), stored(said(false)))) assertEquals(listOf(0, 1), p.switches.map { it.place }.sorted())
        assertEquals(emptyList<String>(), HxbRestore.differences(stored(said(false)), file(entry(0, said(false))), models))
        assertEquals(listOf("what names a footswitch"), HxbRestore.differences(stored(said(true)), file(entry(0, said(false))), models))
    }

    @Test fun `with nothing in the second row the merge is the file's, not the one of the preset before`() {
        val said = preset("Limpo", 0.25)
        val f = file(entry(0, said)).let { it.copy(join = Hlx.Routing("HD2_AppDSPFlowJoin", mapOf("A Level" to 0.0, "A Pan" to 0.5, "B Level" to 0.0, "B Pan" to 0.5, "B Polarity" to false, "Level" to 3.0), 8)) }
        val before = stored(said).withRouting(Preset.MERGE, 151, listOf(Mp.F32(0f), Mp.F32(0.2f), Mp.F32(0f), Mp.F32(0.8f), Mp.Bool(false), Mp.F32(0f)))
        val q = Hlx.settled(before, f, models)
        assertEquals(listOf(Mp.F32(0f), Mp.F32(0.5f), Mp.F32(0f), Mp.F32(0.5f), Mp.Bool(false), Mp.F32(3f)), q.routing(Preset.MERGE)!!.values)
        assertEquals("the blocks are not touched", before.blocks, q.blocks)
    }

    @Test fun `a detail with no place in the unit is left out, and said with its position`() {
        val unit = Stand(mutableMapOf(), names(), left = listOf(Hlx.Left(Hlx.What.TRAILS, "x")))
        val r = HxbRestore.run(backup(entry(1, preset("Um", 0.25)), entry(2, preset("Dois", 0.5))), unit, names(), models) { _, _ -> }
        assertEquals(listOf(1, 2), r.partly.map { it.first.slot })
        assertEquals(null, r.stopped)
    }

    @Test fun `a backup with two presets for one position is not started`() {
        val unit = Stand(mutableMapOf(), names())
        val said = runCatching { HxbRestore.run(backup(entry(1, preset("Um", 0.25)), entry(1, preset("Dois", 0.5))), unit, names(), models) { _, _ -> } }.exceptionOrNull()
        assertTrue("$said", said is Hlx.Refused)
        assertEquals(emptyList<String>(), unit.did)
    }

    @Test fun `a preset with a block this unit cannot make is left alone, not saved without it`() {
        val unknown = entry(4, preset("Outro", 0.5).replace("HD2_DistHorizonDrive", "HD2_NotAModel"))
        val torn = entry(6, preset("Rasgado", 0.5).replace("\"@model\": \"HD2_DistHorizonDrive\", ", ""))
        val unit = Stand(mutableMapOf(4 to stored(preset("Meu", 0.9))), names(4 to "Meu"))
        val r = HxbRestore.run(backup(unknown, torn), unit, unit.names.toList(), models) { _, _ -> }
        assertEquals(emptyList<String>(), unit.did)
        assertEquals(listOf(4, 6), r.skipped.map { it.first.slot })
        assertTrue(r.skipped[0].second, "HD2_NotAModel" in r.skipped[0].second)
    }

    @Test fun `a snapshot never visited is no difference once the unit marks it visited, but its name is`() {
        val unvisited = preset("Limpo", 0.25).replace("\"global\":", "\"snapshot1\": {\"@name\": \"SNAPSHOT 2\", \"@valid\": false, \"@ledcolor\": 0, \"@tempo\": 92}, \"global\":")
        val unit = stored(unvisited)
        assertTrue(unit.snapshots[1].toString(), HxbRestore.same(unit, file(entry(0, unvisited)), models))
        assertFalse(HxbRestore.same(unit, file(entry(0, unvisited.replace("SNAPSHOT 2", "REFRAO"))), models))
    }

    /**
     * A real backup of HX Edit against the same unit's presets as the unit stores them: theirs, outside the repository. Runs
     * when HXB_FILE (the .hxb) and HXP_DIR (the unit's documents, "000 name.hxp"…) say where they are. Every preset stored is
     * the backup's, so a restore over that unit writes nothing; HXB_OUT, when given, takes what differed.
     */
    @Test fun `a real backup over the unit it was made from has nothing to write`() {
        val hxb = File(System.getenv("HXB_FILE") ?: "")
        val dir = File(System.getenv("HXP_DIR") ?: "")
        assumeTrue("no backup at HXB_FILE and HXP_DIR", System.getenv("HXB_FILE") != null && hxb.isFile && dir.isDirectory)
        val backup = Hxb.open(hxb.readBytes())
        val docs = dir.listFiles { f -> f.extension == "hxp" }!!.associate { it.name.take(3).toInt() to it }
        // a file's name is the preset's with what a file system may refuse as "_": the backup's own name when it is that one
        val given = backup.presets.associate { it.slot to it.name.trim() }
        val names = List(126) { i -> docs[i]?.name?.drop(4)?.removeSuffix(".hxp").orEmpty().let { f -> given[i]?.takeIf { it.replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim() == f } ?: f } }
        val plan = HxbRestore.plan(backup, { docs[it]?.readBytes() }, names, models)
        val out = StringBuilder("${plan.size} presets in the backup; ${plan.count { it.need == HxbRestore.Need.NOTHING }} the same, ${plan.count { it.need == HxbRestore.Need.RENAME }} by name only, ${plan.count { it.need == HxbRestore.Need.WRITE }} to write\n")
        for (i in plan) if (i.need != HxbRestore.Need.NOTHING || i.why.isNotEmpty())
            out.append("%03d %s %s %s\n".format(i.slot, i.need, i.why, docs[i.slot]?.let { d -> i.file?.let { f -> HxbRestore.differences(Preset.decode(d.readBytes()), f, models) } } ?: "no document"))
        System.getenv("HXB_OUT")?.let { File(it).writeText(out.toString()) }
        assertEquals(out.toString(), 0, plan.count { it.need != HxbRestore.Need.NOTHING && docs[it.slot] != null })
        assertTrue(out.toString(), plan.none { it.why.isNotEmpty() })
    }
}
