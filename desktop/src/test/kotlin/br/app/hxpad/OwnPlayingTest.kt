package br.app.hxpad

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.core.Audio
import br.app.hxpad.core.Reamp
import br.app.hxpad.desktop.Drawn
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The person's own playing, from the assistant's request to what is kept, with a made-up input. */
class OwnPlayingTest {
    private val app = testApp()
    private val model = HxViewModel(app).quick()
    private val recorder get() = model.recorder
    private var shown = 0
    private val assistant = Assistant(app.kept("own-assistant").also { it.edit().clear().commit() }, { _, _ -> throw AssertionError() }, listOf(0), attention = { shown++ }).also { it.set(true) }
    private val tools = AssistantOwn(model, { assistant }, "one").tools.associateBy { it.name }
    private var scene: Drawn? = null
    private var clock = 0L
    /** what the input gives next; an empty one: it is unplugged */
    private val input = LinkedBlockingQueue<FloatArray>()

    @After fun end() { assistant.close(); recorder.close(); scene?.close(); model.lend() }

    private val random = Random(3)
    private fun hiss(seconds: Double) = FloatArray((seconds * Audio.RATE).toInt()) { (random.nextFloat() * 2 - 1) * 1e-4f }
    private fun tone(seconds: Double, level: Float = 0.2f) = FloatArray((seconds * Audio.RATE).toInt()) { (level * sin(2 * PI * 220 * it / Audio.RATE)).toFloat() }

    private fun ready() {
        recorder.notHere = { null }
        recorder.device = { object : Reamp {
            override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio = error("nothing is played")
            override fun listen(heard: (FloatArray, FloatArray) -> Boolean) {
                while (true) {
                    val x = input.poll(20, TimeUnit.SECONDS) ?: error("the test gave no more")
                    if (x.isEmpty()) throw Reamp.Failed(Reamp.Problem.LOST)
                    for (i in 0 until x.size / 480) { val p = x.copyOfRange(i * 480, (i + 1) * 480); if (!heard(p, p)) return }
                }
            }
        } }
    }
    private fun call(name: String, vararg a: Pair<String, Any>): JSONObject = tools.getValue(name).let { t -> val o = JSONObject().also { a.forEach { (k, v) -> it.put(k, v) } }; t.takes.check(o); t.run(o) }
    private fun record(instrument: String = "acoustic_guitar", part: String = "Blackbird, first verse", again: Boolean = false) = call("record_own_playing", "instrument" to instrument, "model" to "Takamine", "part" to part, "again" to again)
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!done()) { if (System.currentTimeMillis() > end) throw AssertionError("never: $what, ${recorder.status()} ${if (scene == null) "" else texts()}"); if (scene != null) { clock += 16_000_000L; scene!!.render(clock) }; Thread.sleep(5) } }
    private fun texts(): List<String> { fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene!!.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) }.map { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString { it.text } }.filter { it.isNotEmpty() } } }
    private fun save(name: String) { if (System.getProperty("pictures.dir") != null) repeat(60) { clock += 16_000_000L; scene!!.render(clock) }; System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene!!.render(clock).encodeToData()?.let { java.io.File(d, "$name.png").writeBytes(it.bytes) } } }
    private fun refused(work: () -> Unit) = (runCatching(work).exceptionOrNull() as Refused).message!!

    @Test fun `it is recorded from the first note, shown meanwhile, kept, and found again`() {
        ready()
        scene = Drawn(900, 800, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { OwnPlayingDialog(recorder) } } } }
        assertEquals(0, call("list_own_playing").getJSONArray("kept").length())
        assertEquals("waiting", record().getString("state"))
        input.add(hiss(2.0))
        until("asks to play") { app.getString(R.string.own_acoustic) in texts() && app.getString(R.string.own_part, "Blackbird, first verse") in texts() }
        assertEquals("the app comes in front", 1, shown); save("own-waiting")
        input.add(tone(6.0))
        until("playing") { recorder.status().optInt("seconds_left") == 6 && app.getString(R.string.own_left, 6) in texts() }
        assertTrue(app.getString(R.string.own_level_ok) in texts()); save("own-playing")
        input.add(tone(8.0))
        until("done") { recorder.status().getString("state") == "done" }
        until("closed by itself") { texts().isEmpty() }
        assertEquals("#1", recorder.status().getJSONObject("recorded").getString("own_take"))
        val one = call("list_own_playing").getJSONArray("kept").getJSONObject(0)
        assertEquals(listOf("acoustic_guitar", "Takamine", "Blackbird, first verse"), listOf("instrument", "model", "played").map(one::getString))
        // another program run finds it, and its sound is what was played
        val again = OwnPlaying(java.io.File(app.noBackupFilesDir, "own-playing"))
        // the hiss before the note is not worth its place, and is left out when it is read
        assertEquals(12.0, again.sound(again.list().single().id)!!.seconds, 0.11)
        assertEquals(0.2, again.sound(1)!!.mono().max().toDouble(), 0.01)
    }

    @Test fun `with one kept already the person is asked first, and a new one replaces none`() {
        ready()
        input.add(hiss(1.0) + tone(13.0)); record(); until("done") { !recorder.running }
        val why = refused { record(part = "another song") }
        assertTrue(why, "same instrument" in why && "Blackbird" in why)
        assertFalse(recorder.running)
        input.clear(); input.add(hiss(1.0) + tone(13.0)); record("bass", again = true); until("the second") { recorder.kept.list().size == 2 }
        assertEquals(listOf(2, 1), recorder.kept.list().map { it.id })
    }

    @Test fun `what went wrong is told, and nothing of it is kept`() {
        ready()
        for ((sound, said) in listOf(hiss(1.0) + tone(13.0, 1f) to R.string.own_clipped, hiss(1.0) + tone(0.3) + hiss(13.0) to R.string.own_gaps, hiss(91.0) to R.string.own_nothing,
            FloatArray(91 * Audio.RATE) to R.string.own_dead, FloatArray(0) to R.string.measure_lost)) {
            input.clear(); input.add(sound); record(); until("failed") { !recorder.running }
            assertEquals(Recorder.Phase.FAILED, recorder.state.value.phase); assertEquals(app.getString(said), app.getString(recorder.state.value.said))
            assertTrue("go on without it" in recorder.status().getString("message"))
        }
        input.clear(); record(); recorder.cancel(); input.add(hiss(1.0)); until("cancelled") { recorder.state.value.phase == Recorder.Phase.CANCELLED }
        assertEquals(0, recorder.kept.list().size)
    }

    @Test fun `it ends with the assistant, and a cancel of the person's is talked about before the next`() {
        ready()
        for (sound in listOf(hiss(1.0), hiss(1.0) + tone(3.0))) for (end in listOf({ assistant.forget() }, { assistant.set(false) })) {
            input.clear(); input.add(sound); record(); until("heard") { input.isEmpty() }
            end(); assertFalse(recorder.running); assertEquals("cancelled", recorder.status().getString("state"))
            assistant.set(false); assertTrue("turned the AI assistant off" in refused { record() })
            assistant.set(true); input.add(tone(13.0))        // what comes late is of nobody
        }
        input.clear(); input.add(hiss(1.0)); record(); recorder.halt()
        assertTrue("cancelled the last" in refused { record() })
        input.add(hiss(0.1)); Thread.sleep(50); input.clear(); input.add(hiss(1.0) + tone(13.0)); record(); until("done") { !recorder.running }
        assertEquals("only the last was kept", 1, recorder.kept.list().size)
    }

    @Test fun `whatever fails the window is let go of, and no half of a recording stays`() {
        ready(); val made = recorder.device
        recorder.device = { throw OutOfMemoryError("made up") }; record(); until("failed") { !recorder.running }; assertEquals(R.string.own_failed, recorder.state.value.said)
        recorder.device = made
        val folder = java.io.File(app.noBackupFilesDir, "own-playing"); java.io.File(folder, "1.json").mkdirs(); java.io.File(folder, "1.json/x").writeText("in the way of the note"); java.io.File(folder, "2.json").mkdirs(); java.io.File(folder, "2.json/x").writeText("")
        input.add(hiss(1.0) + tone(13.0)); record(); until("over") { !recorder.running }
        assertEquals(Recorder.Phase.DONE, recorder.state.value.phase); assertEquals(3, recorder.kept.list().single().id)
        recorder.kept.remove(3); input.add(hiss(1.0) + tone(13.0)); record(); until("over") { !recorder.running }
        assertEquals("a number is not given twice", 4, recorder.kept.list().single().id)
    }

    @Test fun `where it cannot be done the assistant is told to go on without it`() {
        recorder.notHere = { R.string.measure_no_windows }
        assertTrue("Build the tone" in refused { record() })
    }
}
