package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlxTest {
    /**
     * A preset written for this test as HX Edit lays its files out (no one's preset): a mono drive with a knob HX Edit spells
     * its own way, an amp with a cab of the older kind, a mono delay carrying its stereo one's knobs, and on the second row a
     * reverb that only comes stereo and a delay whose name ends in a version.
     */
    private val text = """
    {"version": 6, "schema": "L6Preset", "meta": {"original": 0, "pbn": 0, "premium": 0},
     "data": {"device": 2162694, "device_version": 58720256, "meta": {"name": "Teste do hlx de nome longo", "build_sha": "v3.80"}, "tone": {
      "dsp0": {
        "block0": {"@model": "HD2_DistHorizonDrive", "@path": 0, "@position": 0, "@enabled": false, "@no_snapshot_bypass": false, "@stereo": false, "@type": 0,
                   "Drive": 0.3, "Attack": 2, "Bright": 0.5, "Gate": 1, "Gate_Range": true, "Level": 0.6},
        "block1": {"@model": "HD2_AmpBritPlexiBrt", "@path": 0, "@position": 2, "@enabled": true, "@no_snapshot_bypass": false, "@type": 3, "@bypassvolume": 1, "@cab": "cab0",
                   "Drive": 0.7, "Bass": 0.4, "Master": 1},
        "block2": {"@model": "HD2_DelayTransistorTape", "@path": 0, "@position": 3, "@enabled": true, "@no_snapshot_bypass": false, "@stereo": false, "@type": 7, "@trails": true,
                   "Time": 0.25, "Feedback": 0.5, "WowFlutter": 0.36, "Scale": 1, "Spread": 0.29, "Mix": 0.4, "Level": 0, "Headroom": 0, "SyncSelect1": 6, "TempoSync1": true},
        "block3": {"@model": "HD2_ReverbPlate", "@path": 1, "@position": 1, "@enabled": true, "@no_snapshot_bypass": false, "@type": 7, "@trails": false,
                   "Decay": 0.5, "Predelay": 0.015, "LowCut": 90, "HighCut": 5600, "Mix": 0.33, "Level": 0},
        "block4": {"@model": "HD2_DelayVintageDigitalV2", "@path": 1, "@position": 2, "@enabled": true, "@no_snapshot_bypass": false, "@stereo": true, "@type": 7, "@trails": false,
                   "Time": 0.5, "Scale": 0.75, "BitDepth": 4},
        "cab0": {"@model": "HD2_Cab4x12Greenback25", "@enabled": true, "@mic": 6, "Distance": 2, "LowCut": 80, "HighCut": 8000, "EarlyReflections": 0, "Level": -3},
        "split": {"@model": "HD2_AppDSPFlowSplitXOver", "@position": 1, "@enabled": true, "@no_snapshot_bypass": false, "Frequency": 500, "Reverse": false, "bypass": false},
        "join": {"@model": "HD2_AppDSPFlowJoin", "@position": 5, "@enabled": true, "@no_snapshot_bypass": false, "A Level": 0, "A Pan": 0.5, "B Level": -3, "B Pan": 0.5, "B Polarity": true, "Level": 0},
        "inputA": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 1, "noiseGate": true, "threshold": -50, "decay": 0.25},
        "inputB": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 0, "noiseGate": false, "threshold": -48, "decay": 0.5},
        "outputA": {"@model": "HelixStomp_AppDSPFlowOutputMain", "@output": 1, "pan": 0.5, "gain": -3},
        "outputB": {"@model": "HelixStomp_AppDSPFlowOutputSend", "@output": 0, "pan": 0.5, "gain": 0, "Type": true}
      },
      "dsp1": {},
      "footswitch": {"dsp0": {
        "block0": {"@fs_index": 2, "@fs_label": "Horizon Drive", "@fs_customlabel": "Boost", "@fs_enabled": false, "@fs_momentary": true, "@fs_ledcolor": 525824, "@fs_primary": true},
        "block3": {"@fs_index": 3, "@fs_label": "Plate", "@fs_enabled": true, "@fs_momentary": false, "@fs_ledcolor": 16723200, "@fs_primary": true}}},
      "controller": {"dsp0": {
        "block1": {"Drive": {"@min": 0.2, "@max": 0.9, "@controller": 9, "@snapshot_disable": false}},
        "cab0": {"Level": {"@min": -60, "@max": 6, "@controller": 2, "@snapshot_disable": false}},
        "block2": {"TempoSync1": {"@min": false, "@max": true, "@controller": 6, "@snapshot_disable": false,
                   "@fs_label": "Tempo Sync", "@fs_customlabel": "Sync", "@fs_customcolor": 5, "@fs_enabled": true, "@fs_momentary": false, "@fs_ledcolor": 7077838, "@fs_primary": true}},
        "join": {"B Level": {"@min": -60, "@max": 0, "@controller": 1, "@snapshot_disable": false}}}},
      "commandInst1": {"@command": 19, "@channel": 2, "@bank0": 0, "@bank32": 1, "@program": 7, "@waittime": 0},
      "commandFS9": {"@command": 1}, "commandExpSwitch": {"@command": 0},
      "snapshot0": {"@name": "LIMPO", "@custom_name": true, "@ledcolor": 6, "@tempo": 98.5, "@valid": true, "@pedalstate": 0,
        "blocks": {"dsp0": {"block0": false, "block1": true, "block2": false, "block3": true, "block4": true, "split": true}},
        "controllers": {"dsp0": {"block1": {"Drive": {"@fs_enabled": false, "@value": 0.3}}, "cab0": {"Level": {"@fs_enabled": false, "@value": -3}},
                                 "block2": {"TempoSync1": {"@fs_enabled": true, "@value": true}}, "join": {"B Level": {"@fs_enabled": false, "@value": -3}}}},
        "commands": {"commandInst1": {"@fs_enabled": false, "@channel": 2, "@bank0": 0, "@bank32": 1, "@program": 7, "@waittime": 0}}},
      "snapshot1": {"@name": "SOLO", "@custom_name": true, "@ledcolor": 0, "@tempo": 120, "@valid": true, "@pedalstate": 0,
        "blocks": {"dsp0": {"block0": true, "block1": true, "block2": true, "block3": true, "block4": true, "split": true}},
        "controllers": {"dsp0": {"block1": {"Drive": {"@fs_enabled": false, "@value": 0.9}}, "cab0": {"Level": {"@fs_enabled": false, "@value": -3}},
                                 "block2": {"TempoSync1": {"@fs_enabled": false, "@value": false}}, "join": {"B Level": {"@fs_enabled": false, "@value": -3}}}},
        "commands": {"commandInst1": {"@fs_enabled": false, "@channel": 2, "@bank0": 0, "@bank32": 1, "@program": 9, "@waittime": 0}}},
      "snapshot2": {"@name": "SNAPSHOT 3", "@custom_name": false, "@ledcolor": 0, "@tempo": 98.5, "@valid": false, "@pedalstate": 0},
      "snapshot3": {"@name": "SNAPSHOT 4", "@valid": false},
      "global": {"@model": "@global_params", "@current_snapshot": 1, "@tempo": 98.5, "@topology0": "SABJ", "@guitarinputZ": 2, "@guitarpad": 1, "@pedalstate": 2}
    }}}
    """

    private val models = HlxFixtures.models

    @Test fun `blocks come with where they sit, whether they are on, and their values by name`() {
        val p = Hlx.read(text)
        assertEquals("Teste do hlx de ", p.name)
        assertEquals(listOf(0 to 0, 0 to 2, 0 to 3, 1 to 1, 1 to 2), p.blocks.map { it.path to it.position })
        assertEquals(listOf("HD2_DistHorizonDrive", "HD2_AmpBritPlexiBrt", "HD2_DelayTransistorTape", "HD2_ReverbPlate", "HD2_DelayVintageDigitalV2"), p.blocks.map { it.model })
        assertEquals(listOf(false, true, true, true, true), p.blocks.map { it.on })
        assertEquals(listOf(false, null, false, null, true), p.blocks.map { it.stereo })
        assertEquals(mapOf("Drive" to 0.3, "Attack" to 2.0, "Bright" to 0.5, "Gate" to 1.0, "Gate_Range" to true, "Level" to 0.6), p.blocks[0].values)
        assertEquals(listOf(null, null, true, false, false), p.blocks.map { it.trails })
    }

    @Test fun `an amp's cab comes with it, an older cab's microphone beside its values`() {
        val cab = Hlx.read(text).blocks[1].cab!!
        assertEquals("HD2_Cab4x12Greenback25", cab.model)
        assertEquals(mapOf("Distance" to 2.0, "LowCut" to 80.0, "HighCut" to 8000.0, "EarlyReflections" to 0.0, "Level" to -3.0), cab.values)
        assertEquals(6, cab.mic)
        assertEquals(0 to 2, cab.path to cab.position)
    }

    @Test fun `the split, the merge, the footswitches, the snapshots, the tempo and the input are read`() {
        val p = Hlx.read(text)
        assertEquals("HD2_AppDSPFlowSplitXOver", p.split!!.model)
        assertEquals(500.0, p.split!!.values["Frequency"])
        assertEquals(1 to 5, p.split!!.position to p.join!!.position)
        assertEquals(true, p.join!!.values["B Polarity"])
        // the name its owner gave a footswitch is a text of its own, beside the name of what it holds
        assertEquals(setOf(Hlx.Switch(0, 0, 2, true, "Horizon Drive", "Boost", 0, true), Hlx.Switch(1, 1, 3, false, "Plate", "", 0, true)), p.switches.toSet())
        assertEquals(listOf("LIMPO", "SOLO", "SNAPSHOT 3"), p.snapshots.map { it.name })
        assertEquals(6, p.snapshots[0].colour)
        assertEquals(mapOf((0 to 0) to false, (0 to 2) to true, (0 to 3) to false, (1 to 1) to true, (1 to 2) to true), p.snapshots[0].states)
        assertEquals(listOf(98.5, 120.0, 98.5), p.snapshots.map { it.tempo })
        assertEquals(1, p.current)
        assertEquals(98.5, p.tempo)
        assertEquals(2 to true, p.impedance to p.pad)
        assertEquals(mapOf("noiseGate" to true, "threshold" to -50.0, "decay" to 0.25), p.input!!.values)
        assertEquals(-3.0, p.output!!.values["gain"])
    }

    @Test fun `what moves a value is read with what each snapshot keeps for it`() {
        val c = Hlx.read(text).controllers.associateBy { it.knob }
        assertEquals(Hlx.Controller("block", 0, 2, 0, "Drive", 9, 0.2, 0.9, listOf(Hlx.Step(0.3, false), Hlx.Step(0.9, false), null), null), c["Drive"])
        // a cab's value is found by the block that names the cab
        assertEquals(Hlx.Controller("block", 0, 2, 1, "Level", 2, -60.0, 6.0, listOf(Hlx.Step(-3.0, false), Hlx.Step(-3.0, false), null), null), c["Level"])
        assertEquals(Hlx.Controller("block", 0, 3, 0, "TempoSync1", 6, false, true, listOf(Hlx.Step(true, true), Hlx.Step(false, false), null),
            Hlx.Look("Tempo Sync", "Sync", 5, false, true, true)), c["TempoSync1"])
        assertEquals("join", c["B Level"]!!.where)
    }

    @Test fun `an Instant Bank and Program command is read, and what is not carried over is said`() {
        val p = Hlx.read(text)
        assertEquals(listOf(Hlx.Command(0, 19, listOf(2, 0, 1, 7, 0), listOf(listOf(2, 0, 1, 7, 0), listOf(2, 0, 1, 9, 0), null))), p.commands)
        assertEquals(listOf(Hlx.Left(Hlx.What.COMMAND, "FS9")), p.left)
        val more = Hlx.read(text.replace("\"@input\": 1", "\"@input\": 3").replace("\"@type\": 0,", "\"@type\": 0, \"@no_snapshot_bypass\": true,")
            .replace("\"dsp1\": {}", "\"dsp1\": {\"block0\": {\"@model\": \"HD2_DistMinotaur\"}}").replace("\"snapshot3\": {\"@name\": \"SNAPSHOT 4\", \"@valid\": false}", "\"snapshot3\": {\"@valid\": true}"))
        assertEquals(setOf(Hlx.What.COMMAND, Hlx.What.INPUT_SOURCE, Hlx.What.SECOND_DSP, Hlx.What.MORE_SNAPSHOTS), more.left.map { it.what }.toSet())
    }

    @Test fun `Snapshot Bypass goes into a file and comes back to the unit's preset`() {
        val unit = FakeUnit.sample()
        val cell = unit.blocks.first().cell
        val file = Hlx.read(Hlx.write(unit.withSnapshotFollows(cell, false), "Apart", models))
        val first = unit.blocks.first()
        assertEquals(listOf(false), file.blocks.filter { !it.follows }.map { it.follows })
        assertEquals(first.row to first.column, file.blocks.single { !it.follows }.let { it.path to it.position })
        val (given, _) = Hlx.dress(unit, file, models)
        assertEquals(false, given.snapshotFollows(cell))
        assertEquals(true, Hlx.dress(given, Hlx.read(Hlx.write(unit, "All", models)), models).first.snapshotFollows(cell))
    }

    @Test fun `what is not a preset file is refused`() {
        for (bad in listOf("", "l6-helix", "{}", """{"data": {}}""", "[1, 2]"))
            assertTrue(bad, runCatching { Hlx.read(bad) }.exceptionOrNull() is Hlx.Refused)
    }

    private fun symbol(name: String, stereo: Boolean?) = Hlx.model(models, name, stereo)?.let { models.symbol(it) }

    @Test fun `a file's model is the unit's Mono or Stereo one where the file says which, and the one there is where it does not`() {
        // a model that comes both ways: "@stereo" says which
        assertEquals("HD2_DistHorizonDriveMono", symbol("HD2_DistHorizonDrive", false))
        assertEquals("HD2_DistHorizonDriveStereo", symbol("HD2_DistHorizonDrive", true))
        // the word goes before a version
        assertEquals("HD2_DelayVintageDigitalMonoV2", symbol("HD2_DelayVintageDigitalV2", false))
        assertEquals("HD2_DelayVintageDigitalStereoV2", symbol("HD2_DelayVintageDigitalV2", true))
        // a model that comes one way has no "@stereo": the unit's own may carry the word all the same
        assertEquals("HD2_ReverbPlateStereo", symbol("HD2_ReverbPlate", null))
        assertEquals("HD2_DelayMultitap6Stereo", symbol("HD2_DelayMultitap6", null))
        assertEquals("HD2_ImpulseResponse2048Mono", symbol("HD2_ImpulseResponse2048", null))
        // or be the name itself, even one that ends in Stereo or holds Mono
        assertEquals("HD2_AmpBritPlexiBrt", symbol("HD2_AmpBritPlexiBrt", null))
        assertEquals("HD2_DL4TubeEchoStereo", symbol("HD2_DL4TubeEchoStereo", null))
        assertEquals("HD2_FXLoopMono1", symbol("HD2_FXLoopMono1", null))
        // said stereo, and the unit has it only one way
        assertEquals("HD2_ReverbPlateStereo", symbol("HD2_ReverbPlate", false))
        assertNull(symbol("HD2_NoSuchModel", true))
    }

    @Test fun `a unit's model goes into a file under HX Edit's name for it`() {
        assertEquals("HD2_DistHorizonDrive" to false, Hlx.family("HD2_DistHorizonDriveMono"))
        assertEquals("HD2_DelayVintageDigitalV2" to true, Hlx.family("HD2_DelayVintageDigitalStereoV2"))
        assertEquals("HD2_VolPanStereoImager" to true, Hlx.family("HD2_VolPanStereoImagerStereo"))
        assertEquals("HD2_AmpBritPlexiBrt" to null, Hlx.family("HD2_AmpBritPlexiBrt"))
        assertEquals("HD2_SendMono1" to null, Hlx.family("HD2_SendMono1"))
        assertEquals("HD2_DL4TubeEchoStereo" to null, Hlx.family("HD2_DL4TubeEchoStereo"))
        // every model of the catalog comes back from the name and the word it is written under
        for (id in HlxFixtures.ids) { val (name, stereo) = Hlx.family(models.symbol(id)!!); assertEquals(models.symbol(id), id, Hlx.model(models, name, stereo)) }
    }

    @Test fun `a file's knob is the unit's by its name, by HX Edit's own spelling, or not a knob of a mono model at all`() {
        val drive = models.find("HD2_DistHorizonDriveMono")!!
        assertEquals(models.knobs(drive).indexOf("Gate Range"), Hlx.knob(models, drive, "Gate_Range"))
        assertEquals(0, Hlx.knob(models, drive, "Drive"))
        assertEquals(0, Hlx.knob(models, models.find("HD2_RetroReelStereo")!!, "WowFluttr"))
        assertEquals(-1, Hlx.knob(models, drive, "NoSuchKnob"))
        val tape = models.find("HD2_DelayTransistorTapeMono")!!
        assertEquals(-1, Hlx.knob(models, tape, "Spread"))
        assertTrue(Hlx.stereoOnly(models, tape, "Spread") && Hlx.stereoOnly(models, tape, "Scale"))
        assertFalse(Hlx.stereoOnly(models, tape, "NoSuchKnob"))
        assertFalse(Hlx.stereoOnly(models, models.find("HD2_DelayTransistorTapeStereo")!!, "Spread"))
    }

    @Test fun `the file's blocks become this unit's models and knobs, and only a knob no model has is left`() {
        val plan = Hlx.plan(Hlx.read(text), models)
        assertEquals(listOf("HD2_DistHorizonDriveMono", "HD2_AmpBritPlexiBrt", "HD2_DelayTransistorTapeMono", "HD2_ReverbPlateStereo", "HD2_DelayVintageDigitalStereoV2"), plan.blocks.map { models.symbol(it.model) })
        assertEquals(listOf(1, 3, 4, 12, 13), plan.blocks.map { it.cell })
        assertEquals(listOf(-1, models.find("HD2_Cab4x12Greenback25"), -1, -1, -1), plan.blocks.map { it.cab })
        assertEquals(Hlx.Value(0, 4, "Gate Range", true), plan.blocks[0].values.single { it.knob == "Gate Range" })
        assertEquals(setOf("Distance", "LowCut", "HighCut", "EarlyReflections", "Level"), plan.blocks[1].values.filter { it.part == 1 }.map { it.knob }.toSet())
        // the mono delay's Scale and Spread are its stereo one's knobs: passed over, and nothing to tell
        assertEquals(8, plan.blocks[2].values.size)
        assertEquals(emptyList<Hlx.Left>(), plan.left)
        val odd = Hlx.plan(Hlx.read(text.replace("\"Bright\": 0.5", "\"Brite\": 0.5").replace("HD2_ReverbPlate", "HD2_ReverbOfTomorrow")), models)
        assertEquals(listOf(Hlx.Left(Hlx.What.KNOB, "Horizon Drive", "Brite"), Hlx.Left(Hlx.What.BLOCK, "HD2_ReverbOfTomorrow")), odd.left)
        assertEquals(4, odd.blocks.size)
    }

    /** The unit's preset once it has made the file's blocks and been given their values: what the app hands to `dress`. */
    private fun made(file: Hlx.Preset) = HlxFixtures.made(Hlx.plan(file, models))

    @Test fun `the made preset is given the rest of what the file says`() {
        val file = Hlx.read(text)
        val (q, left) = Hlx.dress(made(file), file, models)
        assertEquals(emptyList<Hlx.Left>(), left)
        val blocks = q.blocks.associateBy { it.cell }
        // the trails, past the delay's knobs; the older cab's microphone, past the cab's
        assertEquals(Mp.Bool(true), blocks[4]!!.values.last())
        assertEquals(Mp.Bool(false), blocks[12]!!.values.last())
        assertEquals(6L, blocks[3]!!.second.last().long)
        // the split and the merge sit one further than the file counts
        assertEquals(2 to 6, q.routingPosition(Preset.SPLIT) to q.routingPosition(Preset.MERGE))
        assertEquals(98.5f, q.tempo)
        assertEquals(listOf(98.5f, 120f, 98.5f), q.snapshots.take(3).map { it.tempo })
        assertEquals(2 to true, q.inputImpedance to q.inputPad)
        assertEquals(listOf(Mp.Bool(true), Mp.F32(-50f), Mp.F32(0.25f)), q.endValues(0))
        assertEquals(listOf(Mp.F32(0.5f), Mp.F32(-3f)), q.endValues(9))
        assertEquals(6, q.snapshots[0].colour)
        // the footswitches: the two blocks', and the one that steps a value
        val fs = q.switches.associateBy { it.switch }
        assertEquals(listOf(1, 1, "Horizon Drive", "Boost", true, false), fs[1]!!.let { listOf(it.kind, it.cell, it.label, it.custom, it.momentary, it.lit) })
        assertEquals(listOf(1, 12, "Plate", "", false, true), fs[2]!!.let { listOf(it.kind, it.cell, it.label, it.custom, it.momentary, it.lit) })
        assertEquals(listOf(2, 4, "Tempo Sync", "Sync", 5, 7, true), fs[3]!!.let { listOf(it.kind, it.cell, it.label, it.custom, it.colour, it.param, it.lit) })
        // the controllers, each value of the type its knob holds, and what each snapshot keeps
        val c = q.controllers.associateBy { Triple(it.cell, it.part, it.param) }
        assertEquals(setOf(Triple(3, 0, 0), Triple(3, 1, 4), Triple(4, 0, 7), Triple(Preset.MERGE, 0, 2)), c.keys)
        assertEquals(listOf<Any>(9, Mp.F32(0.2f), Mp.F32(0.9f)), c[Triple(3, 0, 0)]!!.let { listOf(it.source, it.min, it.max) })
        assertEquals(listOf<Any>(2, Mp.F32(-60f), Mp.F32(6f)), c[Triple(3, 1, 4)]!!.let { listOf(it.source, it.min, it.max) })
        assertEquals(listOf<Any>(6, Mp.Bool(false), Mp.Bool(true)), c[Triple(4, 0, 7)]!!.let { listOf(it.source, it.min, it.max) })
        assertEquals(listOf(Mp.F32(0.3f) to false, Mp.F32(0.9f) to false), (0..1).map { q.snapshotValue(it, c[Triple(3, 0, 0)]!!.index) })
        assertEquals(listOf(Mp.Bool(true) to true, Mp.Bool(false) to false), (0..1).map { q.snapshotValue(it, c[Triple(4, 0, 7)]!!.index) })
        assertEquals(4L, q.sections[10]!!.map!![8]!!.long)
        // the command the preset sends as it loads, and each snapshot's own
        assertEquals(Preset.Command(0, 19, listOf(2, 0, 1, 7, 0, 0)), q.commands[0])
        assertEquals(listOf(listOf(2, 0, 1, 7, 0, 0), listOf(2, 0, 1, 9, 0, 0)), (0..1).map { q.snapshotCommand(it, 0) })
        assertEquals(1L, q.sections[10]!!.map!![7]!!.long)
    }

    @Test fun `what the preset has no place for is said, and the rest still comes`() {
        val file = Hlx.read(text.replace("\"TempoSync1\": {\"@min\"", "\"NoSuchKnob\": {\"@min\"").replace("\"@controller\": 2", "\"@controller\": 8")
            .replace("\"@fs_index\": 3", "\"@fs_index\": 9"))
        val (q, left) = Hlx.dress(made(file), file, models)
        assertEquals(setOf(Hlx.Left(Hlx.What.CONTROLLER, "Transistor Tape: NoSuchKnob"), Hlx.Left(Hlx.What.CONTROLLER, "4x12 Greenback25: Level", "MIDI CC 0"), Hlx.Left(Hlx.What.SWITCH, "Plate", "FS9")), left.toSet())
        assertEquals(2, q.controllers.size)
        // a block the unit did not make takes its footswitch and its controllers with it, and was already said
        val fewer = Hlx.dress(HlxFixtures.made(Hlx.plan(file, models).let { it.copy(blocks = it.blocks.drop(1)) }), Hlx.read(text), models)
        assertEquals(emptyList<Hlx.Left>(), fewer.second)
        assertEquals(setOf(2, 3), fewer.first.switches.map { it.switch }.toSet())
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.at(vararg path: String): Any? = path.fold(this) { o, k -> (o as? Map<String, Any?>)?.get(k) }

    @Test fun `a unit's preset is written as HX Edit lays its files out`() {
        val file = Hlx.read(text)
        val written = Hlx.write(Hlx.dress(made(file), file, models).first, "Teste", models)
        val dsp = Json.parse(written).at("data", "tone", "dsp0")
        // HX Edit's name for each model, "@stereo" only for one that comes both ways
        assertEquals(listOf("HD2_DistHorizonDrive", "HD2_AmpBritPlexiBrt", "HD2_DelayTransistorTape", "HD2_ReverbPlate", "HD2_DelayVintageDigitalV2"), (0..4).map { dsp.at("block$it", "@model") })
        assertEquals(listOf(false, null, false, null, true), (0..4).map { dsp.at("block$it", "@stereo") })
        assertEquals(listOf(0.0, 3.0, 7.0, 7.0, 7.0), (0..4).map { dsp.at("block$it", "@type") })
        assertEquals(listOf(null, null, true, false, false), (0..4).map { dsp.at("block$it", "@trails") })
        assertEquals(1.0, dsp.at("block1", "@bypassvolume"))
        assertEquals(true, dsp.at("block0", "Gate_Range"))
        // a mono model's file carries its stereo one's knobs at what they start with, and no knob HX Edit does not know
        assertEquals(setOf("@model", "@path", "@position", "@enabled", "@no_snapshot_bypass", "@stereo", "@type", "@trails",
            "Time", "Feedback", "WowFlutter", "Scale", "Spread", "Mix", "Level", "Headroom", "SyncSelect1", "TempoSync1"), (dsp.at("block2") as Map<*, *>).keys)
        assertEquals("cab0", dsp.at("block1", "@cab"))
        assertEquals(6.0, dsp.at("cab0", "@mic"))
        assertEquals(setOf("@model", "@enabled", "@mic", "Distance", "LowCut", "HighCut", "EarlyReflections", "Level"), (dsp.at("cab0") as Map<*, *>).keys)
        assertEquals(true, dsp.at("outputB", "Type"))
        assertEquals(listOf(1.0, 5.0), listOf("split", "join").map { dsp.at(it, "@position") })
        // a whole number goes without a point, as HX Edit writes it
        assertTrue(written, "\"@tempo\":98.5" in written && "\"threshold\":-50," in written && "\"@topology1\":0" in written)
        // and it reads back as the file it was made from
        val back = Hlx.read(written)
        fun bare(b: Hlx.Block): Hlx.Block = b.copy(values = b.values.keys.associateWith { 0 }, cab = b.cab?.let { bare(it) })
        assertEquals(file.blocks.map { bare(it).copy(values = emptyMap()) }, back.blocks.map { bare(it).copy(values = emptyMap()) })
        assertEquals(file.blocks[2].values.keys, back.blocks[2].values.keys)
        assertEquals(file.switches.toSet(), back.switches.toSet())
        assertEquals(file.controllers.map { it.copy(min = 0, max = 0, snapshots = emptyList()) }.toSet(), back.controllers.map { it.copy(min = 0, max = 0, snapshots = emptyList()) }.toSet())
        // (the third snapshot, which the file above left bare, holds the value as it stood)
        assertEquals(file.controllers.single { it.knob == "TempoSync1" }.let { it.copy(snapshots = it.snapshots.take(2)) }, back.controllers.single { it.knob == "TempoSync1" }.let { it.copy(snapshots = it.snapshots.take(2)) })
        assertEquals(file.commands.map { it.copy(snapshots = it.snapshots.take(2)) }, back.commands.map { it.copy(snapshots = it.snapshots.take(2)) })
        // (a snapshot gets its name and its blocks from the app, which recalls each one on the unit)
        assertEquals(file.snapshots.map { it.colour to it.tempo }, back.snapshots.map { it.colour to it.tempo })
        assertEquals(listOf(file.tempo, file.impedance, file.pad, file.split!!.position, file.join!!.position, file.input!!.values, file.output!!.values["gain"]),
            listOf(back.tempo, back.impedance, back.pad, back.split!!.position, back.join!!.position, back.input!!.values, back.output!!.values["gain"]))
        assertEquals(emptyList<Hlx.Left>(), back.left)
    }

    @Test fun `a knob the stored preset is too old to hold is written at what it starts with`() {
        val id = models.find("HD2_ReverbPlateStereo")!!
        val all = HlxFixtures.values(id)
        val old = HlxFixtures.withBlock(HlxFixtures.empty(), 1, id, kind = 8, values = all.take(4) + Mp.Bool(true), shown = 4)
        val o = Json.parse(Hlx.write(old, "Old", models)).at("data", "tone", "dsp0", "block0") as Map<*, *>
        assertEquals(listOf(0.33f.toDouble(), 0.0, true), listOf(o["Mix"], o["Level"], o["@trails"]))
    }

    @Test fun `a looper is read from the cell of its own kind, and written`() {
        val id = models.find("HD2_LooperOneSwitchMono")!!
        val p = HlxFixtures.withLooper(HlxFixtures.empty(), 6, id, listOf(Mp.F32(0f), Mp.F32(-3f), Mp.F32(20f), Mp.F32(20000f)))
        val b = p.blocks.single()
        assertEquals(listOf(id, -1, 0, 5, 4), listOf(b.model, b.secondModel, b.row, b.column, b.values.size))
        val o = Json.parse(Hlx.write(p, "Loop", models)).at("data", "tone", "dsp0", "block0") as Map<*, *>
        assertEquals(listOf("HD2_LooperOneSwitch", false, 6.0, -3.0), listOf(o["@model"], o["@stereo"], o["@type"], o["Overdub"]))
        // none of the unit's own values of a looper, which HX Edit's file never has
        assertEquals(setOf("Playback", "Overdub", "lowCut", "highCut"), o.keys.filter { !(it as String).startsWith("@") }.toSet())
    }

    @Test fun `a unit's preset written as a file and given back to the same blocks is the preset it was`() {
        val p = Preset.decode(javaClass.getResourceAsStream("/ltd12.hxp")!!.readBytes())
        val file = Hlx.read(Hlx.write(p, "LTD 12", models))
        assertEquals("LTD 12", file.name)
        assertEquals(emptyList<Hlx.Left>(), file.left)
        val plan = Hlx.plan(file, models)
        assertEquals(emptyList<Hlx.Left>(), plan.left)
        for (b in p.blocks) {
            val got = plan.blocks.single { it.block.path == b.row && it.block.position == b.column }
            assertEquals(b.model to b.secondModel, got.model to got.cab)
            assertEquals(b.on, got.block.on)
            for (v in got.values.filter { it.part == 0 && it.index < b.shown }) when (val u = b.values[v.index]) {
                is Mp.Bool -> assertEquals(v.knob, u.value, v.value)
                is Mp.F32 -> assertEquals(v.knob, u.value.toDouble(), v.value as Double, 1e-6)
                is Mp.Int -> assertEquals(v.knob, u.value.toDouble(), v.value)
                else -> {}
            }
        }
        assertEquals("HD2_AppDSPFlowSplitXOver", file.split!!.model)
        assertEquals(120.0, file.split!!.values["Frequency"])
        assertEquals(-8.0407, file.join!!.values["B Level"] as Double, 1e-3)
        for ((i, snap) in file.snapshots.withIndex()) for (b in p.blocks)
            assertEquals(p.snapshotStates(i)[b.cell], snap.states[b.row to b.column])
        // stripped of all but its blocks and dressed from the file, it is itself again
        val (q, left) = Hlx.dress(HlxFixtures.bare(p), file, models)
        assertEquals(emptyList<Hlx.Left>(), left)
        assertEquals(p.blocks, q.blocks)
        assertEquals(HlxFixtures.looks(p), HlxFixtures.looks(q))
        assertEquals(HlxFixtures.moves(p), HlxFixtures.moves(q))
        assertEquals(p.snapshots, q.snapshots)
        assertEquals(listOf(p.tempo, p.inputImpedance, p.inputPad, p.endValues(0), p.endValues(9), p.routingPosition(Preset.SPLIT), p.routingPosition(Preset.MERGE)),
            listOf(q.tempo, q.inputImpedance, q.inputPad, q.endValues(0), q.endValues(9), q.routingPosition(Preset.SPLIT), q.routingPosition(Preset.MERGE)))
    }

    /** HX Edit's own names for it: "SAB" (a split and no join) and the second output's number, 6 (HXtra's block-limit.md) */
    @Test fun `path B's own output by the Send goes to a file and comes back`() {
        val p = made(Hlx.read(text)).let { p -> if (p.blocks.any { it.row == 1 }) p else return org.junit.Assert.fail("the file has no path B") }
        val two = Hlx.write(p.withOwnSend(true), "Two", models)
        assertTrue(two, "\"@topology0\":\"SAB\"" in two && "\"@output\":6" in two)
        assertTrue(Hlx.read(two).ownSend)
        assertTrue(Hlx.dress(p, Hlx.read(two), models).first.ownSend)
        assertTrue(!Hlx.dress(p.withOwnSend(true), Hlx.read(Hlx.write(p, "One", models)), models).first.ownSend)
    }

    @Test fun `path B's own output keeps its side and its level through a file`() {
        val p = made(Hlx.read(text)).withOwnSend(true)
        val set = p.withSendValues(listOf(Mp.F32(0f), Mp.F32(-3f), p.sendValues[2]))
        val file = Hlx.read(Hlx.write(set, "Two", models))
        assertEquals(set.sendValues, Hlx.dress(p, file, models).first.sendValues)
        assertTrue(ignored(p, set, p))
    }
}
