package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HlxTest {
    /** A preset written for this test in HX Edit's format: an amp with its cab, a delay on the second row, a footswitch, three snapshots. */
    private val text = """
    {"version": 6, "schema": "L6Preset", "data": {"device": 2162694, "meta": {"name": "Teste do hlx de nome longo"}, "tone": {
      "dsp0": {
        "block0": {"@model": "HD2_DistMinotaur", "@path": 0, "@position": 0, "@enabled": false, "@stereo": false, "@type": 0, "Gain": 0.3, "Tone": 0.5, "Level": 0.6},
        "block1": {"@model": "HD2_AmpBritPlexiBrt", "@path": 0, "@position": 2, "@enabled": true, "@type": 3, "@cab": "cab0", "Drive": 0.7, "Bass": 0.4},
        "block2": {"@model": "HD2_DelaySimpleDelay", "@path": 1, "@position": 1, "@enabled": true, "@stereo": true, "@trails": true, "Time": 0.25, "TempoSync1": true, "SyncSelect1": 6},
        "cab0": {"@model": "HD2_CabMicIr_4x12Greenback25", "@enabled": true, "@mic": 2, "LowCut": 80.0},
        "split": {"@model": "HD2_AppDSPFlowSplitXOver", "@position": 0, "@enabled": true, "Frequency": 500.0, "Reverse": false, "bypass": false},
        "join": {"@model": "HD2_AppDSPFlowJoin", "@position": 8, "A Level": 0.0, "B Level": -3.0, "B Polarity": true},
        "inputA": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 1, "noiseGate": false}
      },
      "dsp1": {},
      "footswitch": {"dsp0": {"block0": {"@fs_index": 2, "@fs_label": "Minotaur", "@fs_enabled": false, "@fs_momentary": true, "@fs_ledcolor": 525824}}},
      "controller": {"dsp0": {"block1": {"Drive": {"@min": 0.2, "@max": 0.9, "@controller": 2}}}},
      "snapshot0": {"@name": "LIMPO", "@ledcolor": 6, "@valid": true, "blocks": {"dsp0": {"block0": false, "block1": true, "block2": false}}},
      "snapshot1": {"@name": "SOLO", "@ledcolor": 0, "@valid": true, "blocks": {"dsp0": {"block0": true, "block1": true, "block2": true}}, "controllers": {"dsp0": {"block1": {"Drive": {"@value": 0.9}}}}},
      "snapshot2": {"@name": "SNAPSHOT 3", "@ledcolor": 0, "@valid": false},
      "snapshot3": {"@name": "SNAPSHOT 4", "@valid": false},
      "global": {"@current_snapshot": 1, "@tempo": 120}
    }}}
    """

    @Test fun `blocks come with where they sit, whether they are on, and their values by name`() {
        val p = Hlx.read(text)
        assertEquals("Teste do hlx de ", p.name)
        assertEquals(listOf(0 to 0, 0 to 2, 1 to 1), p.blocks.map { it.path to it.position })
        assertEquals(listOf("HD2_DistMinotaur", "HD2_AmpBritPlexiBrt", "HD2_DelaySimpleDelay"), p.blocks.map { it.model })
        assertEquals(listOf(false, true, true), p.blocks.map { it.on })
        assertEquals(mapOf("Gain" to 0.3, "Tone" to 0.5, "Level" to 0.6), p.blocks[0].values)
        assertEquals(true, p.blocks[2].stereo)
        assertEquals(mapOf("Time" to 0.25, "TempoSync1" to true, "SyncSelect1" to 6.0), p.blocks[2].values)
    }

    @Test fun `an amp's cab comes with it, its microphone as a value`() {
        val cab = Hlx.read(text).blocks[1].cab!!
        assertEquals("HD2_CabMicIr_4x12Greenback25", cab.model)
        assertEquals(mapOf("LowCut" to 80.0, "Mic" to 2.0), cab.values)
        assertEquals(0 to 2, cab.path to cab.position)
    }

    @Test fun `the split, the merge, the footswitches and the snapshots are read`() {
        val p = Hlx.read(text)
        assertEquals("HD2_AppDSPFlowSplitXOver", p.split!!.model)
        assertEquals(500.0, p.split!!.values["Frequency"])
        assertEquals(true, p.join!!.values["B Polarity"])
        assertEquals(listOf(Hlx.Switch(0, 0, 2, true, "Minotaur", false, 0)), p.switches)
        assertEquals(listOf("LIMPO", "SOLO", "SNAPSHOT 3"), p.snapshots.map { it.name })
        assertEquals(6, p.snapshots[0].colour)
        assertEquals(mapOf((0 to 0) to false, (0 to 2) to true, (1 to 1) to false), p.snapshots[0].states)
        assertEquals(1, p.current)
    }

    @Test fun `what is not carried over is said`() {
        val left = Hlx.read(text).left
        assertTrue(left.any { "1 controller" in it })
        assertTrue(left.any { "each snapshot keeps" in it })
        assertEquals(2, left.size)
    }

    @Test fun `what is not a preset file is refused`() {
        for (bad in listOf("", "l6-helix", "{}", """{"data": {}}""", "[1, 2]"))
            assertTrue(bad, runCatching { Hlx.read(bad) }.exceptionOrNull() is Hlx.Refused)
    }
}
