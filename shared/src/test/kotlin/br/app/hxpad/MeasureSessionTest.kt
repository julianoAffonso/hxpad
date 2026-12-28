package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** A measurement from the assistant's request to the undo, with a made-up unit and a made-up sound that goes by its knobs. */
@RunWith(SystemRunner::class)
class MeasureSessionTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 300 }
    private val st get() = vm.state.value
    private val measure get() = vm.measure
    private val unit: FakeUnit by lazy { Demo.unit(vm.catalog, vm.settingDefs) }
    private val tools by lazy { AssistantTools(vm, { door }, "Claude") }

    private val door by lazy { Assistant(app.kept("assistant"), { error("no door here") }, listOf(0)) }

    /** the block and the knob searched */
    private var cell = 0
    private var knob = 0
    private var heard = 0
    private var onHear: (Int) -> Unit = {}

    /** What the unit would play: nothing unless its input is USB 5/6, and darker or brighter as the knob stands. */
    private inner class Sound : Reamp {
        override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            onHear(++heard)
            if (stopped()) throw Reamp.Failed(Reamp.Problem.STOPPED)
            val out = FloatArray(dry.size + (tailSeconds * Audio.RATE).toInt())
            if (unit.buffer.inputSource == 6) shade(dry, position()).copyInto(out)
            return Audio(listOf(out, out))
        }
    }

    private fun position(): Float {
        val k = vm.catalog.knobs(st.blocks.first { it.cell == cell }.model, st.blocks.first { it.cell == cell }.kind, st.blocks.first { it.cell == cell }.values)[knob]
        val v = (unit.buffer.blocks.first { it.cell == cell }.values[knob] as Mp.F32).value
        return ((v - k.min) / (k.max - k.min))
    }

    /** a one-pole low-pass mixed against the dry: a tilt that goes with [tone] in 0..1 */
    private fun shade(x: FloatArray, tone: Float): FloatArray {
        var low = 0f
        return FloatArray(x.size) { low += 0.08f * (x[it] - low); low * (1 - tone) * 2 + (x[it] - low) * tone * 2 }
    }

    private fun wav(x: FloatArray): ByteArray {
        val b = ByteBuffer.allocate(44 + x.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + x.size * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(3).putShort(1).putInt(48000).putInt(192000).putShort(4).putShort(32)
            .put("data".toByteArray()).putInt(x.size * 4)
        x.forEach { b.putFloat(it) }
        return b.array()
    }

    private val reference get() = wav(shade(DrySignal.make(), 0.8f))

    @After fun end() {
        measure.stop()
        until("over") { !measure.running }
        vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, ms: Long = 60_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${measure.status()})"); Thread.sleep(10) }
    }

    private fun connect() {
        measure.device = { Sound() }
        measure.notHere = { null }      // the app on Android does not measure; the session is the same
        measure.settleMs = 0
        vm.connectTo { unit.also { it.again() } }
        until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }
        // the first knob of the preset that is a number of its own, with room both ways
        val found = st.blocks.filter { it.on }.firstNotNullOf { b ->
            val knobs = vm.catalog.knobs(b.model, b.kind, b.values)
            b.values.indices.firstOrNull { i -> knobs.getOrNull(i)?.let { !it.hidden && !it.unknown && it.labels.isEmpty() && it.display == "percent" } == true && b.values[i] is Mp.F32 }?.let { b to it }
        }
        cell = found.first.cell; knob = found.second
        vm.setValue(cell, knob, Mp.F32(0.5f))
        until("set") { (unit.buffer.blocks.first { it.cell == cell }.values[knob] as Mp.F32).value == 0.5f }
        Thread.sleep(600)
    }

    private fun place() = if (cell in 1..8) "A$cell" else "B${cell - 10}"
    private fun knobs() = JSONArray().put(JSONObject().put("block", place()).put("name", "#${knob + 1}").put("min", 0).put("max", 100))
    private fun call(tool: String, args: JSONObject = JSONObject()) = tools.call(tool, args)
    private fun refusal(tool: String, args: JSONObject = JSONObject()) = runCatching { call(tool, args) }.exceptionOrNull().let { (it as Refused).message!! }
    private fun start(mode: String = "refine", tries: Int = 20) =
        call("measure_start", JSONObject().put("mode", mode).put("preset", st.preset).put("max_tries", tries).also { if (mode == "refine") it.put("knobs", knobs()) })

    private fun go(mode: String = "refine", tries: Int = 20) {
        assertEquals("waiting_for_person", start(mode, tries).getString("state"))
        assertEquals("nothing sounds before the person says", 0, heard)
        measure.choose("solo.wav", reference)
        measure.start()
        until("over") { measure.status().getString("state") !in listOf("measuring", "waiting_for_person") }
    }

    private fun value() = (unit.buffer.blocks.first { it.cell == cell }.values[knob] as Mp.F32).value

    @Test fun `refining brings the knob closer, puts the input back, saves nothing and is one undo step`() {
        connect()
        val input = unit.buffer.inputSource
        val saved = unit.stored.map { it?.toList() }
        go()
        val s = measure.status()
        assertEquals(s.toString(), "done", s.getString("state"))
        val r = s.getJSONObject("result")
        assertTrue(r.toString(), r.getBoolean("improved"))
        assertTrue("${value()}", value() > 0.65f)
        assertEquals(input, unit.buffer.inputSource)
        assertEquals("nothing is saved", saved, unit.stored.map { it?.toList() })
        until("a step to undo") { st.canUndo }
        assertTrue(r.getJSONObject("difference_score").getDouble("after") < r.getJSONObject("difference_score").getDouble("before"))
        // one undo takes every try back at once
        vm.undo()
        until("undone") { value() == 0.5f }
        assertEquals("the input was never a step of its own", input, unit.buffer.inputSource)
        // and the step before it is the edit made before the measurement, not a try
        Thread.sleep(500)
        assertTrue(st.canUndo)
        vm.undo()
        until("the edit of before is taken back") { value() != 0.5f }
        assertEquals(input, unit.buffer.inputSource)
        Thread.sleep(500)
        assertFalse("nothing else was a step", st.canUndo)
    }

    @Test fun `a check turns nothing and leaves no step`() {
        connect()
        vm.undo(); until("undone") { !st.canUndo }
        val before = value()
        val input = unit.buffer.inputSource
        go("check")
        assertEquals("done", measure.status().getString("state"))
        assertEquals(before, value())
        assertEquals(input, unit.buffer.inputSource)
        Thread.sleep(800)
        assertFalse(st.canUndo)
    }

    private fun endsAsItBegan(state: String = "failed") {
        assertEquals(measure.status().toString(), state, measure.status().getString("state"))
        assertNotEquals("the input is put back", 6, unit.buffer.inputSource)
    }

    @Test fun `stop puts everything back`() {
        connect()
        onHear = { if (it == 6) measure.stop() }
        go()
        endsAsItBegan("stopped")
        assertEquals(0.5f, value())
    }

    @Test fun `a sound that fails in the middle puts everything back`() {
        connect()
        onHear = { if (it == 6) throw Reamp.Failed(Reamp.Problem.LOST) }
        go()
        endsAsItBegan()
        assertEquals(0.5f, value())
    }

    @Test fun `a fault of the program's own puts everything back`() {
        connect()
        onHear = { if (it == 5) throw IllegalStateException("made up") }
        go()
        endsAsItBegan()
        assertEquals(0.5f, value())
    }

    @Test fun `a cable pulled in the middle owes the input, and puts it back when the unit is there again`() {
        connect()
        val input = unit.buffer.inputSource
        onHear = { if (it == 5) { unit.pulled = true; until("lost") { st.link != Link.Connected } } }
        go()
        assertEquals("failed", measure.status().getString("state"))
        assertEquals("the unit kept its edit buffer", 6, unit.buffer.inputSource)
        unit.pulled = false
        vm.connectTo { unit.also { it.again() } }
        until("back") { st.link == Link.Connected }
        until("the input put back") { unit.buffer.inputSource == input }
        until("and the knob") { value() == 0.5f }
    }

    @Test fun `another preset chosen in the middle ends it and nothing is written over that one`() {
        connect()
        val other = if (st.preset == 1) 2 else 1
        onHear = { if (it == 5) { vm.selectPreset(other); until("there") { st.preset == other && st.target < 0 } } }
        go()
        assertEquals("failed", measure.status().getString("state"))
        assertEquals(other, st.preset)
        assertNotEquals(6, unit.buffer.inputSource)
        assertFalse(st.modified)
    }

    @Test fun `while it runs the assistant changes nothing else`() {
        connect()
        var said = ""
        onHear = { if (it == 3) said = refusal("undo", JSONObject().put("preset", st.preset)) }
        go(tries = 8)
        assertTrue(said, "measuring" in said)
    }

    @Test fun `no sound back is said, and the input is put back`() {
        connect()
        measure.device = { object : Reamp { override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean) = Audio(listOf(FloatArray(dry.size + 100))) } }
        go()
        endsAsItBegan()
        assertTrue(measure.status().getString("message"), "came back" in measure.status().getString("message"))
    }

    @Test fun `a knob that is not there, a choice, and too many are refused before anyone is asked`() {
        connect()
        val preset = st.preset
        fun ask(knobs: JSONArray) = refusal("measure_start", JSONObject().put("mode", "refine").put("preset", preset).put("knobs", knobs))
        assertTrue("no knob" in ask(JSONArray().put(JSONObject().put("block", place()).put("name", "Nothing"))))
        assertTrue("1 to 6" in ask(JSONArray((1..7).map { JSONObject().put("block", place()).put("name", "#$it") })))
        assertEquals("idle", measure.status().getString("state"))
    }

    @Test fun `the demonstration says it has no sound`() {
        vm.connectDemo()
        until("in the demonstration") { st.demo && st.link == Link.Connected && st.blocks.isNotEmpty() }
        val said = refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset))
        assertTrue(said, "no HX Stomp" in said)
    }
}
