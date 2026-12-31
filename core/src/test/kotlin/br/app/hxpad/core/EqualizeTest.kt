package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The arithmetic of "Match volumes" (Equalize.kt). */
class EqualizeTest {
    private fun tone(level: Float) = FloatArray(Audio.RATE) { (level * sin(2 * PI * 440 * it / Audio.RATE)).toFloat() }
    private fun side(loudness: Double, peak: Double = -20.0) = Equalize.Side(loudness, peak)

    @Test fun `what is heard of each output is measured apart, and a silent one is silent`() {
        val h = Equalize.Heard.of(Audio(listOf(tone(0.5f), tone(0.25f))))
        assertEquals(6.02, h.left.loudness - h.right.loudness, 0.1)
        assertEquals(-6.02, h.left.peak, 0.1)
        assertTrue(h.both.loudness > h.left.loudness)
        val one = Equalize.Heard.of(Audio(listOf(tone(0.5f), FloatArray(Audio.RATE))))
        assertTrue(one.right.silent)
        // a leak 60 dB down is no output of the preset's
        assertTrue(Equalize.Heard.of(Audio(listOf(tone(0.5f), tone(0.0005f)))).right.silent)
        // what the signal played was below the real playing is counted back
        assertEquals(h.left.loudness + 4, Equalize.Heard.of(Audio(listOf(tone(0.5f), tone(0.25f))), 4.0).left.loudness, 1e-9)
    }

    @Test fun `the change brings a side to the goal`() {
        val c = Equalize.change(side(-24.0), -18.8, 0, 0f, -60f, 12f)
        assertEquals(5.2, c.db, 1e-9); assertNull(c.limit)
        assertEquals(-4.6, Equalize.change(side(-14.0), -18.6, 0, 3f, -60f, 12f).db, 1e-9)
        assertEquals(8.0, Equalize.change(side(-24.0), -19.0, 3, 0f, -60f, 12f).db, 1e-9)
        assertEquals(0.0, Equalize.change(side(Double.NaN), -19.0, 0, 0f, -60f, 12f).db, 0.0)
    }

    @Test fun `no rise takes the loudest sample past the ceiling`() {
        val c = Equalize.change(side(-24.0, peak = -4.0), -18.0, 0, 0f, -60f, 12f)
        assertEquals(3.0, c.db, 1e-9); assertEquals(Equalize.Limit.CLIP, c.limit); assertEquals(6.0, c.wanted, 1e-9)
        // already past it: not raised, and not turned down for that where it does not distort
        val near = Equalize.change(side(-24.0, peak = -0.5), -18.0, 0, 0f, -60f, 12f)
        assertEquals(0.0, near.db, 0.0); assertEquals(Equalize.Limit.CLIP, near.limit)
        // one that distorts comes down into the room there is, though the goal asked for none of it
        assertEquals(-4.0, Equalize.change(side(-10.0, peak = 3.0), -10.0, 0, 0f, -60f, 12f).db, 1e-9)
    }

    @Test fun `a value stays on its knob`() {
        val top = Equalize.change(side(-30.0, -40.0), -18.0, 0, 6f, -60f, 12f)
        assertEquals(6.0, top.db, 1e-9); assertEquals(Equalize.Limit.TOP, top.limit)
        val bottom = Equalize.change(side(-10.0), -30.0, 0, -50f, -60f, 12f)
        assertEquals(-10.0, bottom.db, 1e-9); assertEquals(Equalize.Limit.BOTTOM, bottom.limit)
    }

    @Test fun `the safe level leaves every line its headroom, a solo's boost too`() {
        fun heard(loud: Double, peak: Double) = Equalize.Heard(side(loud, peak), side(Double.NaN, -200.0), side(loud, peak))
        val goal = Equalize.safe(listOf(heard(-20.0, -10.0) to 0, heard(-20.0, -4.0) to 3))
        assertEquals(-25.0, goal.left, 1e-9)
        assertEquals(Equalize.SAFE_LOUDNESS, goal.right, 0.0)
        assertEquals(Equalize.SAFE_LOUDNESS, Equalize.safe(listOf(heard(-30.0, -25.0) to 0)).both, 0.0)
    }

    private val sample = FakeUnit.sample()
    private fun mixer(p: Preset, i: Int) = (p.routing(Preset.MERGE)!!.values[i] as Mp.F32).value
    private fun set(p: Preset, i: Int, v: Float) = p.withPathValue(Preset.MERGE, i, Mp.F32(v))

    @Test fun `two outputs are told apart only where the mixer sends each path to its own`() {
        assertTrue(sample.blocks.any { it.row == 1 })
        val hard = set(set(sample, 1, 0f), 3, 1f)
        val a = Equalize.apart(hard) { true }
        assertEquals(Equalize.Level(Preset.MERGE, 0), a.left); assertEquals(Equalize.Level(Preset.MERGE, 2), a.right)
        val crossed = Equalize.apart(set(set(sample, 1, 1f), 3, 0f)) { true }
        assertEquals(Equalize.Level(Preset.MERGE, 2), crossed.left); assertEquals(Equalize.Level(Preset.MERGE, 0), crossed.right)
        assertEquals(Equalize.Joined.MIXED, Equalize.apart(set(hard, 3, 0.7f)) { true }.why)
        assertEquals(Equalize.Joined.ONE_PATH, Equalize.apart(FakeUnit.empty()) { true }.why)
        val join = hard.routingPosition(Preset.MERGE)
        if (hard.blocks.any { it.row == 0 && it.cell >= join }) assertEquals(Equalize.Joined.AFTER, Equalize.apart(hard) { false }.why)
    }

    @Test fun `only a stereo EQ or a stereo gain or volume keeps the sides apart`() {
        for ((category, symbol) in listOf("eq" to "HD2_EQSimple3BandStereo", "eq" to "HD2_CaliQStereo", "volume" to "HD2_VolPanGainStereo", "volume" to "HD2_VolPanVolStereo"))
            assertTrue(symbol, Equalize.keepsSides(category, symbol))
        for ((category, symbol) in listOf("eq" to "HD2_EQSimple3BandMono", "eq" to "L6SPB_AcousGtrSimStereo", "delay" to "HD2_DelayAdriaticDelayStereo", "reverb" to "HD2_ReverbGanymedeStereo",
            "modulation" to "HD2_MM4AnalogChorus", "volume" to "HD2_VolPanStereoWidthStereo", "volume" to "HD2_VolPanPanStereo", "volume" to "HD2_VolPanGainMono", null to null, "new" to "HD2_SomethingStereo"))
            assertFalse("$symbol", Equalize.keepsSides(category, symbol))
    }

    @Test fun `a block after the mixer that is never on does not count, and one anything can turn on does`() {
        // cell 7 is a chorus, off, on a footswitch; cell 8 a reverb, on, with nothing on it
        val hard = set(set(sample, 1, 0f), 3, 1f)
        fun why(p: Preset) = Equalize.apart(p) { false }.why
        val after = hard.withRoutingPosition(Preset.MERGE, 8).withNewSnapshots()
        assertEquals(Equalize.Joined.AFTER, why(after))
        assertNull(why(after.withOn(8, false)))
        val later = after.withOn(8, false).withSnapshotVisited(1).withSnapshotState(1, 8, true)
        assertEquals("on in another snapshot", Equalize.Joined.AFTER, why(later))
        assertEquals("on a footswitch", Equalize.Joined.AFTER, why(after.withOn(8, false).withBypass(8, 0, "Verb", Preset.switchColour("reverb"))))
        val chorus = hard.withRoutingPosition(Preset.MERGE, 7).withNewSnapshots().withOn(8, false)
        assertEquals(Equalize.Joined.AFTER, why(chorus))
        assertNull(why(chorus.withBypass(7, -1, "", 0 to 0)))
    }

    @Test fun `one value stays one, and different ones are given to the snapshots`() {
        var p = sample.withSnapshotVisited(1).withSnapshotVisited(2)
        assertEquals(listOf(0, 1, 2), Equalize.lines(p))
        val level = Equalize.OUTPUT
        val same = Equalize.with(p, level, mapOf(0 to -3f, 1 to -3f, 2 to -3f), -120f, 20f)
        assertEquals(p.controllers.size, same.controllers.size)
        assertEquals(-3f, Equalize.level(same, level, 2))
        val solo = Equalize.with(p, level, mapOf(0 to -3f, 1 to -3f, 2 to 0f), -120f, 20f)
        assertEquals(Preset.SNAPSHOT_SOURCE, solo.controllers.single { it.cell == level.cell && it.param == level.index }.source)
        for ((n, v) in listOf(0 to -3f, 1 to -3f, 2 to 0f)) assertEquals("snapshot $n", v, Equalize.level(solo, level, n))
        assertNull(Equalize.held(solo, level))
        // read back from its bytes, as a unit would store it
        assertEquals(0f, Equalize.level(Preset.decode(solo.encode()), level, 2))
        // one the snapshots move already keeps them, whatever the values
        val again = Equalize.with(solo, level, mapOf(0 to -5f, 1 to -5f, 2 to -5f), -120f, 20f)
        assertEquals(-5f, Equalize.level(again, level, 2))
        assertEquals(solo.controllers.size, again.controllers.size)
    }

    @Test fun `a level a pedal or a footswitch holds is told`() {
        val v = sample.pathValues(9)[1]
        for (source in listOf(1, 4, Preset.MIDI_CC)) {
            if (source == Preset.MIDI_CC) continue
            val p = sample.withController(9, 1, source, Mp.F32(-20f), Mp.F32(0f), v, "Level")
            assertEquals(source, Equalize.held(p, Equalize.OUTPUT))
        }
        assertNull(Equalize.held(sample, Equalize.OUTPUT))
    }

    @Test fun `each instrument keeps its strength, the unread one has the others' average, and nothing passes the peak`() {
        val soft = tone(0.1f); val strong = tone(0.4f)
        val s = Equalize.signals(mapOf(1 to soft, 2 to strong, 3 to null), tone(0.05f))
        fun loud(x: FloatArray) = Profile.loudness(Audio(listOf(x)))
        assertEquals(loud(strong) - loud(soft), loud(s.of.getValue(2)) - loud(s.of.getValue(1)), 0.1)
        assertEquals((loud(s.of.getValue(1)) + loud(s.of.getValue(2))) / 2, loud(s.of.getValue(3)), 0.1)
        assertTrue(s.of.values.all { x -> x.all { abs(it) <= DrySignal.PEAK } })
        assertEquals(20 * kotlin.math.log10(0.4 / 0.25), s.louder, 0.05)
        assertEquals(0.0, Equalize.signals(mapOf(0 to null), DrySignal.make()).louder, 0.0)
        assertNotNull(s.of[3])
    }
}
