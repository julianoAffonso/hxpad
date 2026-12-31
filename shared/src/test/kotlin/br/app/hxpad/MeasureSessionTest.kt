package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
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

    private val door by lazy { Assistant(app.kept("assistant"), { _, _ -> error("no door here") }, listOf(0)).also { it.set(true) } }
    /** The recording the person named, as read_reference leaves it. */
    private fun named(bytes: ByteArray, name: String = "solo.wav", only: br.app.hxpad.core.Wanted? = null): java.io.File = java.io.File(app.cacheDir, name).canonicalFile.also { f ->
        f.writeBytes(bytes); door.remember("Claude", Recording(f.toPath(), null, null, Recording.stampOf(f.toPath())!!, only)) }

    /** the block and the knob searched */
    private var cell = 0
    private var knob = 0
    private var heard = 0
    private var onHear: (Int) -> Unit = {}
    /** how bright it sounds for where the knob stands, 0..1, and what the made-up preset does to it after that */
    private var shape: (Float) -> Float = { it }
    private var then: (FloatArray) -> FloatArray = { it }

    /** What the unit would play: nothing unless its input is USB 5/6, and darker or brighter as the knob stands. */
    private inner class Sound : Reamp {
        override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            onHear(++heard)
            return unit.sound({ then(shade(it, shape(position()))) }).reamp(dry, tailSeconds, stopped)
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

    /** One block alone in the preset, of that category, with that knob at that value: the one searched. */
    private fun alone(category: String, name: String, at: Float, which: (Catalog.Model) -> Boolean = { true }) {
        val model = (1..4000).first { id -> vm.catalog[id]?.let { m -> m.category == category && which(m) && m.knobs.any { it.name == name } } == true }
        vm.clearBlocks(); until("empty") { st.blocks.isEmpty() }
        vm.setModel(1, model); until("the block") { st.blocks.any { it.cell == 1 && it.model == model } }
        cell = 1; knob = vm.catalog[model]!!.knobs.indexOfFirst { it.name == name }
        vm.setValue(cell, knob, Mp.F32(at)); until("set") { value() == at }
        Thread.sleep(600)
    }

    private fun place() = if (cell in 1..8) "A$cell" else "B${cell - 10}"
    private fun knobs() = JSONArray().put(JSONObject().put("block", place()).put("name", "#${knob + 1}").put("min", 0).put("max", if (st.blocks.first { it.cell == cell }.let { vm.catalog[it.model]?.category } == "amp") 10 else 100))
    private fun call(tool: String, args: JSONObject = JSONObject()) = tools.call(tool, args)
    private fun refusal(tool: String, args: JSONObject = JSONObject()) = runCatching { call(tool, args) }.exceptionOrNull().let { (it as Refused).message!! }
    /** The person's own playing, without which no knob is turned: here the same notes as the reference's. */
    private fun playing() = java.io.File(app.cacheDir, "playing.wav").canonicalFile.also { if (!it.exists()) it.writeBytes(wav(DrySignal.make())) }
    private fun start(mode: String = "refine", tries: Int = 20, own: java.io.File? = if (mode == "refine") playing() else null) =
        call("measure_start", JSONObject().also { if (own != null) it.put("own_take", own.path) }.put("mode", mode).put("preset", st.preset).put("max_tries", tries).also { if (mode == "refine") it.put("knobs", knobs()) })

    private fun go(mode: String = "refine", tries: Int = 20, own: ByteArray? = null) {
        val dry = own?.let { b -> java.io.File(app.cacheDir, "dry.wav").canonicalFile.also { it.writeBytes(b) } } ?: if (mode == "refine") playing() else null
        named(reference)
        assertTrue("sound is coming out" in start(mode, tries, dry).getString("note"))
        until("over") { !measure.running }
    }

    @Test fun `a recording read for an instrument is compared in its range, and it is said`() {
        connect()
        fun of(it: br.app.hxpad.core.Instrument, mix: Boolean) = br.app.hxpad.core.Wanted(it, mix)
        fun check(only: br.app.hxpad.core.Wanted?): JSONObject {
            named(reference, only = only); start("check"); until("over") { !measure.running }
            return measure.status().getJSONObject("result")
        }
        val guitar = br.app.hxpad.core.Instrument.ELECTRIC_GUITAR
        val whole = check(null); val alone = check(of(guitar, false)); val mix = check(of(guitar, true))
        assertFalse(whole.has("compared_for"))
        assertTrue("145 to 5600 Hz" in alone.getString("compared_for")); assertFalse("others" in alone.getString("compared_for")); assertTrue("others" in mix.getString("compared_for"))
        assertEquals("low", mix.getString("confidence"))
        assertTrue(whole.toString(), "the lows" in whole.getJSONArray("still_differs").toString())
        for (o in listOf(alone, mix)) assertNotEquals(whole.getJSONObject("difference_score").getDouble("before"), o.getJSONObject("difference_score").getDouble("before"), 0.0)
        // a bass among others is heard and told, but its knobs are not led by it
        named(reference, only = of(br.app.hxpad.core.Instrument.BASS, true))
        val said = refusal("measure_start", JSONObject().put("mode", "refine").put("preset", st.preset).put("knobs", knobs()))
        assertTrue(said, "bass plays alone" in said)
    }

    @Test fun `without the person's playing no knob is turned, and the tone is built all the same`() {
        connect(); named(reference)
        val said = refusal("measure_start", JSONObject().put("mode", "refine").put("preset", st.preset).put("knobs", knobs()))
        assertTrue(said, "record_own_playing" in said && "Without it, set the knobs yourself" in said)
        assertEquals(0, heard)
        // one kept is named by its number, and one that is not there is told
        val one = vm.recorder.kept.keep(Audio(listOf(DrySignal.make())), br.app.hxpad.core.Instrument.ACOUSTIC_GUITAR, "Takamine", "the song")
        assertTrue("no recording" in refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset).put("own_take", "#${one.id + 1}")))
        call("measure_start", JSONObject().put("mode", "check").put("preset", st.preset).put("own_take", "#${one.id}")); until("over") { !measure.running }
        assertEquals("the dry recording given as the person's own", measure.status().getJSONObject("result").getString("dry_signal"))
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

    @Test fun `a unit that another device holds is not measured with the sound of one plugged in here`() {
        connect(); named(reference)
        measure.away = { true }
        val said = refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset))
        assertTrue(said, "plugged into another device" in said)
        assertEquals("nothing played", 0, heard)
        measure.away = { false }
        assertEquals(null, measure.barred())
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
        until("nothing is owed") { !noted.exists() }
    }

    private val noted get() = java.io.File(app.noBackupFilesDir, "measure-owed.json")

    /** A measurement run through, the unit and the note as they were in its middle kept: what an app killed there leaves. */
    private fun killed(mode: String = "refine", at: Int = 6): Pair<Preset, String> {
        var left: Pair<Preset, String>? = null
        onHear = { if (it == at) left = unit.buffer to noted.readText() }
        go(mode)
        assertFalse("a measurement that ended leaves no note", noted.exists())
        return left!!
    }

    /** The app opened again on a unit whose edit buffer is [buffer], with [note] on its disk. */
    private fun openedAgain(buffer: Preset, note: String, done: (HxViewModel) -> Unit) {
        vm.lend()
        unit.buffer = buffer
        noted.writeText(note)
        val again = HxViewModel(app).quick()
        try {
            again.connectTo { unit.also { it.again() } }
            until("connected again") { again.state.value.link == Link.Connected }
            done(again)
        } finally { again.lend() }
    }

    private fun knobOf(p: Preset) = (p.blocks.first { it.cell == cell }.values[knob] as Mp.F32).value

    @Test fun `an app killed in the middle puts the input and the knob back at its next start, saving nothing`() {
        connect()
        val input = unit.buffer.inputSource
        val (buffer, note) = killed()
        assertEquals(6, buffer.inputSource)
        assertNotEquals("the try had turned the knob", 0.5f, knobOf(buffer))
        val stored = unit.stored.map { it?.toList() }
        openedAgain(buffer, note) {
            until("put back") { unit.buffer.inputSource == input && knobOf(unit.buffer) == 0.5f && !noted.exists() }
            assertEquals("no stored preset is written", stored, unit.stored.map { it?.toList() })
        }
    }

    @Test fun `killed while only checking, the input is put back too`() {
        connect()
        val input = unit.buffer.inputSource
        val (buffer, note) = killed("check", at = 1)
        openedAgain(buffer, note) { until("put back") { unit.buffer.inputSource == input && !noted.exists() } }
    }

    @Test fun `what the person turned after the app was killed is left as they have it`() {
        connect()
        val input = unit.buffer.inputSource
        val (buffer, note) = killed()
        val block = buffer.blocks.first { it.cell == cell }
        openedAgain(buffer.withValue(block.row, block.column, knob, Mp.F32(0.91f)), note) {
            until("the input") { unit.buffer.inputSource == input && !noted.exists() }
            assertEquals(0.91f, knobOf(unit.buffer))
        }
    }

    @Test fun `a note of another preset changes nothing and is dropped`() {
        connect()
        val (buffer, note) = killed()
        openedAgain(buffer, JSONObject(note).put("name", "Another one").toString()) {
            until("dropped") { !noted.exists() }
            Thread.sleep(500)
            assertEquals(6, unit.buffer.inputSource)
        }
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
        val said = measure.status().getString("message")
        assertTrue(said, "came back" in said)
        // every sample zero: the system may not let the program listen, and the person is told where to allow it
        assertTrue(said, "Microphone" in said)
        assertEquals(R.string.measure_muted, measure.state.value.said)
    }

    @Test fun `a knob that is not there, a choice, and too many are refused before anything sounds`() {
        connect(); named(reference)
        val preset = st.preset
        fun ask(knobs: JSONArray) = refusal("measure_start", JSONObject().put("mode", "refine").put("preset", preset).put("knobs", knobs))
        assertTrue("no knob" in ask(JSONArray().put(JSONObject().put("block", place()).put("name", "Nothing"))))
        assertTrue("1 to 6" in ask(JSONArray((1..7).map { JSONObject().put("block", place()).put("name", "#$it") })))
        assertEquals("idle", measure.status().getString("state"))
    }

    @Test fun `a knob that only makes it louder is refused before anything sounds`() {
        connect(); named(reference)
        fun ask(block: String, name: String) = refusal("measure_start", JSONObject().put("mode", "refine").put("preset", st.preset).put("knobs", JSONArray().put(JSONObject().put("block", block).put("name", name))))
        assertTrue("louder" in ask("output", "Level"))
        val amp = st.blocks.firstNotNullOf { b -> vm.catalog.knobs(b.model, b.kind, b.values).firstOrNull { it.name == "Ch Vol" || it.name == "Level" }?.let { b.takeIf { b.on }?.to(it.name) } }
        assertTrue("louder" in ask(if (amp.first.cell in 1..8) "A${amp.first.cell}" else "B${amp.first.cell - 10}", amp.second))
        assertEquals("idle", measure.status().getString("state"))
    }

    @Test fun `a knob in dB is never tried more than 6 dB above where it is`() {
        connect()
        alone("eq", "Low Gain", 0f) { it.name == "Parametric" }
        // -12 to 12: the recording is as with the knob near its top
        shape = { it }
        var most = 0f
        onHear = { most = maxOf(most, value()) }
        named(wav(shade(DrySignal.make(), 0.95f)))
        call("measure_start", JSONObject().put("mode", "refine").put("preset", st.preset).put("max_tries", 20).put("own_take", playing().path)
            .put("knobs", JSONArray().put(JSONObject().put("block", place()).put("name", "Low Gain").put("min", -12).put("max", 12))))
        until("over") { !measure.running }
        assertEquals(measure.status().toString(), "done", measure.status().getString("state"))
        assertTrue("$most dB", most in 3f..6.01f)
    }

    @Test fun `a tone knob at its end is not turned in and called closer when it measured further`() {
        connect()
        alone("amp", "Treble", 1f)
        // the recording is as with the knob at its end, and each step in is a little further from it
        shape = { 0.8f - (1 - it) * 0.12f }
        go()
        val s = measure.status()
        assertEquals(s.toString(), "done", s.getString("state"))
        val score = s.getJSONObject("result").getJSONObject("difference_score")
        assertFalse(s.toString(), s.getJSONObject("result").getBoolean("improved"))
        assertTrue(s.toString(), score.getDouble("after") <= score.getDouble("before"))
        assertFalse(measure.state.value.changed)
        assertEquals(1f, value())
    }

    @Test fun `the session lost while the input is being put back owes it too`() {
        connect()
        val input = unit.buffer.inputSource
        // the unit goes between the reading of the preset and the writing of it back
        onHear = { if (it == 2) { unit.after = { _, command -> if (command == 0x16) unit.pulled = true }; throw Reamp.Failed(Reamp.Problem.LOST) } }
        go("check")
        assertEquals("failed", measure.status().getString("state"))
        assertTrue("it went in the middle", unit.pulled)
        assertEquals(6, unit.buffer.inputSource)
        assertEquals(R.string.measure_owed, measure.state.value.left)
        unit.after = null; unit.pulled = false
        until("the session over") { st.link != Link.Connected }
        vm.connectTo { unit.also { it.again() } }
        until("the input put back") { unit.buffer.inputSource == input }
        until("and said") { measure.state.value.left == 0 }
    }

    @Test fun `lost again while what is owed is put back, it is still owed, and nothing is measured meanwhile`() {
        connect()
        val input = unit.buffer.inputSource
        onHear = { if (it == 2) { unit.pulled = true; throw Reamp.Failed(Reamp.Problem.LOST) } }
        go("check")
        until("the session over") { st.link != Link.Connected }
        // back, and gone once more at the first thing written
        unit.after = { _, command -> if (command == 0x16 && st.link == Link.Connected) unit.pulled = true }
        unit.pulled = false; vm.connectTo { unit.also { it.again() } }
        until("back") { st.link == Link.Connected }
        until("gone again") { unit.pulled && st.link != Link.Connected }
        assertEquals("not put back yet", 6, unit.buffer.inputSource)
        unit.after = null; unit.pulled = false
        onHear = {}
        vm.connectTo { unit.also { it.again() } }
        until("back for good") { st.link == Link.Connected && st.blocks.isNotEmpty() }
        if (unit.buffer.inputSource != input) assertTrue("putting back" in measure.barred().orEmpty() || unit.buffer.inputSource == input)
        until("the input put back") { unit.buffer.inputSource == input }
        until("and another may be made") { measure.barred() == null }
    }

    @Test fun `a move is counted by the knob's whole travel, whatever range it was allowed`() {
        assertEquals(0.2, Measure.moved(5.0, 7.0, 0.0 to 10.0, false), 1e-9)
        assertEquals(-0.3, Measure.moved(5.0, 2.0, 0.0 to 10.0, false), 1e-9)
        // a frequency by octaves: one of ten
        assertEquals(0.1, Measure.moved(1000.0, 2000.0, 20.0 to 20480.0, true), 1e-9)
        assertEquals(0.0, Measure.moved(1.0, 2.0, 3.0 to 3.0, false), 0.0)
    }

    @Test fun `another snapshot in the middle says that a tried value may have stayed in the last one`() {
        connect()
        vm.setController(cell, knob, Preset.SNAPSHOT_SOURCE, Mp.F32(0f), Mp.F32(1f))
        until("by snapshots") { st.controllers.any { it.cell == cell && it.param == knob && it.source == Preset.SNAPSHOT_SOURCE } }
        Thread.sleep(600)
        val other = if (st.snapshot == 1) 0 else 1
        onHear = { if (it == 4) { vm.recallSnapshot(other); until("there") { st.snapshot == other } } }
        go()
        endsAsItBegan()
        assertEquals(R.string.measure_left_snapshot, measure.state.value.left)
    }

    @Test fun `a file made badly, too short or silent is refused in words, and nothing sounds`() {
        connect()
        for (file in listOf(reference.copyOf(24), wav(DrySignal.make().copyOf(2000)), wav(DrySignal.make().copyOf(47_000)), wav(FloatArray(48_000)))) {
            named(file)
            refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset))
            // the person's own take is looked at as well
            named(reference)
            val dry = java.io.File(app.cacheDir, "dry.wav").canonicalFile.also { it.writeBytes(file) }
            refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset).put("own_take", dry.path))
        }
        assertEquals("idle", measure.status().getString("state")); assertEquals(0, heard)
    }

    @Test fun `stopped by the person, the next is refused until it was talked about, and then starts`() {
        connect()
        onHear = { if (it == 3) measure.halt() }
        go()
        endsAsItBegan("stopped")
        val sounded = heard
        assertTrue("pressed Stop" in refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset)))
        assertEquals(sounded, heard)
        go("check")
        assertEquals("done", measure.status().getString("state"))
    }

    @Test fun `with no recording, or the assistant turned off, nothing sounds`() {
        connect()
        assertTrue("read_reference" in refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset)))
        named(reference); door.set(false)
        refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset))
        assertEquals("idle", measure.status().getString("state")); assertEquals(0, heard)
    }

    @Test fun `a start that clips the second time is said, not searched from`() {
        connect()
        then = { x -> if (heard == 3) x.copyOf().also { it[100] = 1f } else x }
        go()
        endsAsItBegan()
        assertEquals(R.string.measure_clipped, measure.state.value.said)
        assertEquals(3, heard)
    }

    @Test fun `a take that begins with hiss is tried by its loudest part, and its length is told`() {
        connect()
        val random = kotlin.random.Random(5)
        // a gate: what is quiet does not come through, but for the unit's own noise
        then = { x -> var level = 0f; FloatArray(x.size) { level = maxOf(kotlin.math.abs(x[it]), level * 0.9995f); (if (level > 0.003f) x[it] else 0f) + (random.nextFloat() - 0.5f) * 1e-5f } }
        go("check", own = wav(FloatArray(2 * 48_000) { (random.nextFloat() - 0.5f) * 0.006f } + DrySignal.make()))
        assertEquals(measure.status().toString(), "done", measure.status().getString("state"))
        assertEquals(10, measure.state.value.trySeconds)       // 8 s of it, 1,5 of tail and the unit's own half
    }

    @Test fun `stopped by the assistant is not said to be stopped on the screen`() {
        connect()
        onHear = { if (it == 3) measure.stop() }
        go()
        assertEquals("Stopped. Everything was put back.", measure.status().getString("message"))
    }

    @Test fun `the demonstration says it has no sound`() {
        vm.connectDemo()
        until("in the demonstration") { st.demo && st.link == Link.Connected && st.blocks.isNotEmpty() }
        val said = refusal("measure_start", JSONObject().put("mode", "check").put("preset", st.preset))
        assertTrue(said, "no HX Stomp" in said)
    }
}
