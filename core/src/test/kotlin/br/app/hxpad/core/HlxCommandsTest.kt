package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What no file of HX Edit at hand had: a value moved by a MIDI CC, and the Command Center's commands past an Instant
 * Bank/Program. The names are the ones HX Edit's own routines write (see `Hlx`); the file below was written for this test.
 */
class HlxCommandsTest {
    private val models = HlxFixtures.models

    private val text = """
    {"version": 6, "schema": "L6Preset", "data": {"device": 2162694, "device_version": 58720256, "meta": {"name": "CC e comandos"}, "tone": {
      "dsp0": {
        "block0": {"@model": "HD2_DistHorizonDrive", "@path": 0, "@position": 0, "@enabled": true, "@stereo": false, "@type": 0, "Drive": 0.3, "Bright": 0.5, "Level": 0.6},
        "block1": {"@model": "HD2_AmpBritPlexiBrt", "@path": 0, "@position": 2, "@enabled": true, "@type": 3, "@cab": "cab0", "Drive": 0.7},
        "cab0": {"@model": "HD2_Cab4x12Greenback25", "@enabled": true, "@mic": 6, "Level": -3},
        "inputA": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 1, "noiseGate": false, "threshold": -48, "decay": 0.5},
        "outputA": {"@model": "HelixStomp_AppDSPFlowOutputMain", "@output": 1, "pan": 0.5, "gain": 0}
      },
      "dsp1": {},
      "controller": {"dsp0": {
        "block0": {"Bright": {"@min": 0.1, "@max": 0.8, "@controller": 8, "@cc": 11, "@snapshot_disable": false},
                   "Level": {"@min": 0, "@max": 1, "@controller": 8, "@snapshot_disable": false}},
        "cab0": {"Level": {"@min": -60, "@max": 6, "@controller": 8, "@cc": 12, "@snapshot_disable": false}}}},
      "commandInst2": {"@command": 18, "@channel": 1, "@cc": 64, "@value": 127, "@waittime": 2},
      "commandFS1": {"@command": 2, "@channel": 3, "@cc": 20, "@initial": 0, "@toggle": 127, "@fs_momentary": true, "@current": 0},
      "commandFS3": {"@command": 0},
      "commandExpPedal1": {"@command": 3, "@channel": 1, "@cc": 7, "@min": 0, "@max": 127},
      "commandFS7": {"@command": 1, "@channel": 1, "@cc": 1, "@value": 1},
      "commandInst3": {"@command": 99},
      "snapshot0": {"@name": "A", "@custom_name": true, "@ledcolor": 0, "@tempo": 120, "@valid": true,
        "controllers": {"dsp0": {"block0": {"Bright": {"@fs_enabled": false, "@value": 0.2}}}},
        "commands": {"commandInst2": {"@fs_enabled": false, "@channel": 1, "@cc": 64, "@value": 127, "@waittime": 2},
                     "commandFS1": {"@fs_enabled": false, "@channel": 3, "@cc": 20, "@initial": 0, "@toggle": 127, "@fs_momentary": true, "@current": 0},
                     "commandExpPedal1": {"@fs_enabled": false, "@channel": 1, "@cc": 7, "@min": 0, "@max": 127}}},
      "snapshot1": {"@name": "B", "@custom_name": true, "@ledcolor": 0, "@tempo": 120, "@valid": true,
        "controllers": {"dsp0": {"block0": {"Bright": {"@fs_enabled": false, "@value": 0.7}}}},
        "commands": {"commandInst2": {"@fs_enabled": false, "@channel": 1, "@cc": 64, "@value": 0, "@waittime": 2},
                     "commandFS1": {"@fs_enabled": true, "@channel": 3, "@cc": 20, "@initial": 0, "@toggle": 100, "@fs_momentary": true, "@current": 1},
                     "commandExpPedal1": {"@fs_enabled": false, "@channel": 1, "@cc": 7, "@min": 0, "@max": 127}}},
      "snapshot2": {"@name": "SNAPSHOT 3", "@valid": false},
      "global": {"@model": "@global_params", "@current_snapshot": 0, "@tempo": 120, "@topology0": "A"}
    }}}
    """

    private val fs1 = Hlx.Command(6, 2, listOf(3, 20, 0, 127, 1, 0), listOf(listOf(3, 20, 0, 127, 1, 0), listOf(3, 20, 0, 100, 1, 1), null), listOf(false, true, false))
    private val exp1 = Hlx.Command(11, 3, listOf(1, 7, 0, 127), listOf(listOf(1, 7, 0, 127), listOf(1, 7, 0, 127), null), listOf(false, false, false))

    @Test fun `HX Edit's names for a command's values are in the order the unit keeps them, for every kind the unit offers`() {
        // the kinds the unit's own Command knob offers each slot (the app's Command Center), and how many values the firmware names for each
        val values = mapOf(1 to 3, 2 to 5, 3 to 4, 4 to 4, 5 to 4, 6 to 1, 12 to 5, 13 to 5, 14 to 1, 15 to 3, 16 to 3, 17 to 2, 18 to 4, 19 to 5, 20 to 2)
        for ((kind, named) in values) {
            val keys = Hlx.COMMAND_KEYS.getValue(kind)
            // HX Edit names every value the firmware does and, for three kinds, one the unit keeps beside them (a state, not a setting); never more than the unit's six
            assertTrue("kind $kind", keys.size in named..minOf(named + 1, 6) && keys.toSet().size == keys.size && keys.all { it.startsWith("@") })
        }
        assertEquals(13, Hlx.COMMAND_SLOTS.size)
        assertEquals(listOf("commandInst1", "commandInst6", "commandFS1", "commandFS5", "commandExpPedal1", "commandExpPedal2"), listOf(0, 5, 6, 10, 11, 12).map { Hlx.COMMAND_SLOTS[it] })
    }

    @Test fun `a value moved by a MIDI CC and the commands of every slot are read`() {
        val file = Hlx.read(text)
        val c = file.controllers.associateBy { it.part to it.knob }
        assertEquals(Hlx.Controller("block", 0, 0, 0, "Bright", 8, 0.1, 0.8, listOf(Hlx.Step(0.2, false), Hlx.Step(0.7, false), null), null, 11), c[0 to "Bright"])
        assertEquals(listOf(8, 0), c[0 to "Level"]!!.let { listOf(it.source, it.cc) })
        assertEquals(listOf(8, 12), c[1 to "Level"]!!.let { listOf(it.source, it.cc) })
        assertEquals(listOf(Hlx.Command(1, 18, listOf(1, 64, 127, 2), listOf(listOf(1, 64, 127, 2), listOf(1, 64, 0, 2), null)), fs1, exp1), file.commands.sortedBy { it.slot })
        // a slot the HX Stomp has not, and a kind of command with no names here; a slot with no command is nothing to carry
        assertEquals(setOf(Hlx.Left(Hlx.What.COMMAND, "FS7"), Hlx.Left(Hlx.What.COMMAND, "Inst3")), file.left.toSet())
    }

    @Test fun `a block turned on and off by a MIDI CC is said, not passed over`() {
        // HX Edit keeps such a CC with the block's footswitch; with or without a footswitch beside it, it is told
        val alone = Hlx.read(text.replace("\"controller\": {", "\"footswitch\": {\"dsp0\": {\"block0\": {\"@cc\": 21}}}, \"controller\": {"))
        assertTrue(alone.switches.isEmpty())
        assertTrue(Hlx.Left(Hlx.What.SWITCH, "HD2_DistHorizonDrive", "MIDI CC 21") in alone.left)
        val both = Hlx.read(text.replace("\"controller\": {", "\"footswitch\": {\"dsp0\": {\"block0\": {\"@cc\": 21, \"@fs_index\": 2, \"@fs_label\": \"Horizon Drive\"}}}, \"controller\": {"))
        assertEquals(listOf(2), both.switches.map { it.index })
        assertTrue(Hlx.Left(Hlx.What.SWITCH, "HD2_DistHorizonDrive", "MIDI CC 21") in both.left)
    }

    private fun made(file: Hlx.Preset) = Hlx.dress(HlxFixtures.made(Hlx.plan(file, models)), file, models)

    @Test fun `the written preset takes the Instant command, and leaves to the unit what only the unit makes`() {
        val file = Hlx.read(text)
        val (q, left) = made(file)
        assertEquals(Preset.Command(1, 18, listOf(1, 64, 127, 2, 0, 0)), q.commands[1])
        assertEquals(listOf(listOf(1, 64, 127, 2, 0, 0), listOf(1, 64, 0, 2, 0, 0)), (0..1).map { q.snapshotCommand(it, 1) })
        // nothing of the unit's own making is written: no MIDI CC, no footswitch's or pedal's command
        assertTrue(q.controllers.isEmpty())
        assertEquals(listOf(0, 0), listOf(q.commands[6].type, q.commands[11].type))
        // a CC with no number, and one on a cab's value, cannot be asked of the unit: said
        assertEquals(setOf(Hlx.Left(Hlx.What.CONTROLLER, "Horizon Drive: Level", "MIDI CC 0"), Hlx.Left(Hlx.What.CONTROLLER, "4x12 Greenback25: Level", "MIDI CC 12")), left.toSet())
        val bright = Hlx.knob(models, models.find("HD2_DistHorizonDriveMono")!!, "Bright")
        assertEquals(Hlx.Asked(listOf(Hlx.Midi(1, bright, 11)), listOf(fs1, exp1)), Hlx.asked(q, file, models))
    }

    @Test fun `what the unit made by command is given its ends and each snapshot's own, and what it did not make is said`() {
        val file = Hlx.read(text)
        val q = made(file).first
        val drive = q.blocks.single { it.column == 0 }
        val bright = Hlx.knob(models, drive.model, "Bright")
        // the unit's answer to the commands: the CC over the knob's whole range, the two commands with their values in every snapshot
        val unit = HlxFixtures.withMidiCc(q, 1, bright, 11, Mp.F32(0f), Mp.F32(1f), drive.values[bright]).withCommand(6, 2, fs1.values).withCommand(11, 3, exp1.values)
        val (r, left) = Hlx.finish(unit, file, models)
        assertEquals(emptyList<Hlx.Left>(), left)
        val p = Preset.decode(r.encode())
        val c = p.controllers.single()
        assertEquals(listOf<Any>(8, 11, 1, bright, Mp.F32(0.1f), Mp.F32(0.8f)), listOf(c.source, c.number, c.cell, c.param, c.min, c.max))
        assertEquals(listOf(Mp.F32(0.2f) to false, Mp.F32(0.7f) to false), (0..1).map { p.snapshotValue(it, c.index) })
        assertEquals(listOf(fs1.values, listOf(3, 20, 0, 100, 1, 1)), (0..1).map { p.snapshotCommand(it, 6) })
        assertEquals(listOf(false, true), (0..1).map { p.snapshotCommandLit(it, 6) })
        // done again, there is nothing left to write
        assertTrue(Hlx.finish(r, file, models).first === r)
        // a unit that made none of it
        assertEquals(setOf(Hlx.Left(Hlx.What.CONTROLLER, "Horizon Drive: Bright", "MIDI CC 11"), Hlx.Left(Hlx.What.COMMAND, "FS1"), Hlx.Left(Hlx.What.COMMAND, "ExpPedal1")),
            Hlx.finish(q, file, models).let { (same, said) -> assertTrue(same === q); said.toSet() })
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.at(vararg path: String): Any? = path.fold(this) { o, k -> (o as? Map<String, Any?>)?.get(k) }

    @Test fun `a unit's preset with a MIDI CC and commands in every kind of slot is written with HX Edit's names, and reads back`() {
        val file = Hlx.read(text)
        val q = made(file).first
        val drive = q.blocks.single { it.column == 0 }
        val bright = Hlx.knob(models, drive.model, "Bright")
        val unit = Hlx.finish(HlxFixtures.withMidiCc(q, 1, bright, 11, Mp.F32(0f), Mp.F32(1f), drive.values[bright]).withCommand(6, 2, fs1.values).withCommand(11, 3, exp1.values), file, models).first
        val written = Hlx.write(unit, "CC e comandos", models)
        val tone = Json.parse(written).at("data", "tone")
        assertEquals(mapOf<String, Any?>("@min" to 0.1f.toDouble(), "@max" to 0.8f.toDouble(), "@controller" to 8.0, "@snapshot_disable" to false, "@cc" to 11.0), tone.at("controller", "dsp0", "block0", "Bright"))
        assertEquals(mapOf<String, Any?>("@channel" to 3.0, "@cc" to 20.0, "@initial" to 0.0, "@toggle" to 127.0, "@fs_momentary" to 1.0, "@current" to 0.0, "@command" to 2.0), tone.at("commandFS1"))
        assertEquals(mapOf<String, Any?>("@channel" to 1.0, "@cc" to 7.0, "@min" to 0.0, "@max" to 127.0, "@command" to 3.0), tone.at("commandExpPedal1"))
        assertEquals(mapOf<String, Any?>("@channel" to 1.0, "@cc" to 64.0, "@value" to 127.0, "@waittime" to 2.0, "@command" to 18.0), tone.at("commandInst2"))
        assertEquals(listOf<Any?>(100.0, true, false), listOf(tone.at("snapshot1", "commands", "commandFS1", "@toggle"), tone.at("snapshot1", "commands", "commandFS1", "@fs_enabled"), tone.at("snapshot1", "commands", "commandInst2", "@fs_enabled")))
        assertEquals(setOf("commandInst2", "commandFS1", "commandExpPedal1"), (tone as Map<*, *>).keys.filter { (it as String).startsWith("command") }.toSet())
        val back = Hlx.read(written)
        assertEquals(emptyList<Hlx.Left>(), back.left)
        assertEquals(file.commands.sortedBy { it.slot }.map { it.copy(snapshots = it.snapshots.take(2), lit = it.lit.take(2)) }, back.commands.sortedBy { it.slot }.map { it.copy(snapshots = it.snapshots.take(2), lit = it.lit.take(2)) })
        val cc = back.controllers.single()
        assertEquals(listOf<Any>("Bright", 8, 11, 0.2, 0.7), listOf(cc.knob, cc.source, cc.cc, cc.snapshots[0]!!.value as Double, cc.snapshots[1]!!.value as Double).mapIndexed { i, v -> if (i >= 3) Math.round((v as Double) * 10) / 10.0 else v })
    }
}
