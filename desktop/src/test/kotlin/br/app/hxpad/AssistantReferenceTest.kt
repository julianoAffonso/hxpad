package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A recording the person names in their conversation, read for the assistant (AssistantReference.kt), and then already chosen for
 * measuring. The computer's alone, as the assistant is. Every folder is one the test made: the person's own are never looked into.
 */
@RunWith(SystemRunner::class)
class AssistantReferenceTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val unit: FakeUnit by lazy { Demo.unit(vm.catalog, vm.settingDefs) }
    private val home = java.nio.file.Files.createTempDirectory("reference-home").toFile().canonicalFile
    private val outside = java.nio.file.Files.createTempDirectory("reference-outside").toFile().canonicalFile
    private val assistant: Assistant by lazy {
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { made }, by, 5000, who = id) }, listOf(0))
        made.home = home
        made.set(true)
        made
    }

    init { app.kept("assistant").edit().clear().commit() }

    @After fun end() {
        vm.measure.close()
        assistant.close(); vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
        home.deleteRecursively(); outside.deleteRecursively()
    }

    private fun json(vararg pairs: Pair<String, Any>) = JSONObject().also { o -> pairs.forEach { o.put(it.first, it.second) } }
    private fun ok(tool: String, vararg args: Pair<String, Any>): JSONObject = AssistantTools(vm, { assistant }, "test", 5000).call(tool, json(*args))
    private fun refused(tool: String, vararg args: Pair<String, Any>): String =
        try { fail("$tool was not refused: ${ok(tool, *args)}"); "" } catch (e: Refused) { e.message.orEmpty() }

    /** notes picked twice a second */
    private fun picked(seconds: Double) = FloatArray((seconds * Audio.RATE).toInt()) { i ->
        val t = i.toDouble() / Audio.RATE; val since = t % 0.5
        (0.4 * exp(-since * 9) * sin(2 * PI * 350 * t)).toFloat()
    }

    private fun sound(path: String, x: FloatArray = picked(10.0), root: File = home, type: AudioFileFormat.Type = AudioFileFormat.Type.WAVE): File {
        val f = File(root, path).apply { parentFile.mkdirs() }
        val big = type != AudioFileFormat.Type.WAVE
        val bytes = ByteBuffer.allocate(x.size * 2).order(if (big) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN).also { b -> x.forEach { b.putShort((it * 32767).toInt().toShort()) } }.array()
        AudioSystem.write(AudioInputStream(ByteArrayInputStream(bytes), AudioFormat(Audio.RATE.toFloat(), 16, 1, true, big), x.size.toLong()), type, f)
        return f
    }
    private fun file(path: String, text: String) = File(home, path).apply { parentFile.mkdirs(); writeText(text) }

    @Test fun `the tools are told by the app, and the guide asks for the file in the conversation`() {
        val tools = ok("tools").getJSONArray("tools").let { l -> (0 until l.length()).map(l::getJSONObject) }.associateBy { it.getString("name") }
        for (name in listOf("read_reference", "tone_guide")) assertTrue(tools.getValue(name).getJSONObject("annotations").getBoolean("readOnlyHint"))
        assertEquals("path", tools.getValue("read_reference").getJSONObject("inputSchema").getJSONArray("required").getString(0))
        val guide = ok("tone_guide").getString("guide")
        assertTrue("their own IRs, then TONE3000, then what to look for", Regex("First what they have: list_irs.*TONE3000: suggest.*NAM capture.*to buy.*never buy for them.*stock cab").containsMatchIn(guide.replace(Regex("\\s+"), " ")))
        assertTrue("the instrument, the pickup and the wish first", Regex("before any edit.*what they play.*acoustic guitar or bass, and its make and model.*what they want.*where it will be heard.*what they tell goes before what you look up.*yourself").containsMatchIn(guide.replace(Regex("\\s+"), " ")))
        assertTrue("read_reference" in guide && "in this conversation" in guide && "never that it matches" in guide)
    }

    @Test fun `a recording given by its path is read, with no unit and nothing asked on the screen`() {
        val f = sound("Music/riff.wav")
        for (path in listOf(f.path, "~/Music/riff.wav")) {
            val out = ok("read_reference", "path" to path)
            assertEquals("~/Music/riff.wav", out.getString("file"))
            assertEquals(10.0, out.getJSONObject("read").getDouble("seconds"), 0.1)
            val strongest = out.getJSONArray("balance").let { l -> (0 until l.length()).map(l::getJSONObject).first { it.getDouble("db_under_strongest") == 0.0 } }
            assertEquals("low_mids", strongest.getString("range"))
            assertEquals("mono file", out.getString("stereo"))
            assertEquals(120.0, out.getJSONObject("tempo").getDouble("bpm"), 2.5)
            assertFalse(out.getJSONObject("peaks").getString("reads").startsWith("pressed"))
            assertNull(assistant.state.value.asks); assertNull(assistant.running)
        }
        assertEquals("nothing is made beside it", listOf("riff.wav"), f.parentFile.list()!!.toList())
    }

    @Test fun `in a mix only the instrument's own range is told, and nothing that is of everyone playing`() {
        sound("Music/riff.wav")
        fun ranges(o: JSONObject) = o.getJSONArray("balance").let { l -> (0 until l.length()).map { l.getJSONObject(it).getString("range") } }
        assertEquals(5, ranges(ok("read_reference", "path" to "riff.wav")).size)
        val alone = ok("read_reference", "path" to "riff.wav", "instrument" to "electric_guitar")
        assertTrue(alone.has("peaks") && ranges(alone).size == 5)
        val mix = ok("read_reference", "path" to "riff.wav", "instrument" to "electric_guitar", "others_play" to true)
        for (key in listOf("peaks", "stereo", "echo", "tail", "top_end_reaches_hz")) assertFalse(key, mix.has(key))
        assertEquals("low", mix.getString("confidence")); assertTrue(mix.has("tempo") && "alone" in mix.getString("remember"))
        assertTrue("which instrument" in refused("read_reference", "path" to "riff.wav", "others_play" to true))
        assertTrue("is one of" in refused("read_reference", "path" to "riff.wav", "instrument" to "drums"))
    }

    @Test fun `an AIFF is read, and only the stretch asked`() {
        sound("Desktop/take.aiff", picked(50.0), type = AudioFileFormat.Type.AIFF)
        val out = ok("read_reference", "path" to "take.aiff", "start_seconds" to 4, "end_seconds" to 12)
        assertEquals(4.0, out.getJSONObject("read").getDouble("from_seconds"), 0.01)
        assertEquals(8.0, out.getJSONObject("read").getDouble("seconds"), 0.01)
        assertTrue(out.getJSONObject("read").getBoolean("file_goes_on_after"))
        assertEquals("what is measured with is what was read", 8.0, assistant.recording("test")!!.most!!, 0.0)
        ok("read_reference", "path" to "take.aiff"); assertEquals(30.0, assistant.recording("test")!!.most!!, 0.0)
        val long = ok("read_reference", "path" to "take.aiff", "end_seconds" to 45)
        assertEquals(30.0, long.getJSONObject("read").getDouble("seconds"), 0.01)
        assertTrue("Only 30 seconds" in long.getString("note"))
        assertTrue("ends before 1:00" in refused("read_reference", "path" to "take.aiff", "start_seconds" to 60))
        assertTrue("at least 3" in refused("read_reference", "path" to "take.aiff", "start_seconds" to 9, "end_seconds" to 10))
        assertTrue("goes from 0" in refused("read_reference", "path" to "take.aiff", "start_seconds" to -1))
    }

    @Test fun `a name alone is looked for in the usual folders, two deep, and several are asked about`() {
        sound("Downloads/My Riff.wav")
        for (name in listOf("my riff.wav", "My Riff")) assertEquals("~/Downloads/My Riff.wav", ok("read_reference", "path" to name).getString("file"))
        sound("Documents/band/My Riff.wav")
        val said = refused("read_reference", "path" to "My Riff")
        assertTrue(said, "~/Documents/band/My Riff.wav" in said && "~/Downloads/My Riff.wav" in said)
        // deeper, hidden, elsewhere under home: not found, and not told of
        sound("Music/a/b/deep.wav"); sound("Music/.hidden/deep.wav"); sound("Pictures/deep.wav")
        assertTrue("No audio file of that name" in refused("read_reference", "path" to "deep.wav"))
        file("Downloads/secret.txt", "hunter2")
        assertTrue("No audio file of that name" in refused("read_reference", "path" to "secret"))
    }

    @Test fun `what is not audio is refused in words, with nothing of what it holds`() {
        val none = refused("read_reference", "path" to "${home.path}/nothing.txt")
        file("Downloads/secret.txt", "hunter2"); file("Downloads/secret.wav", "password: hunter2, and more text"); file("Downloads/key", "hunter2")
        for (p in listOf("~/Downloads/secret.txt", "~/Downloads/secret.wav", "~/Downloads/key", "secret.wav", "secret.txt")) {
            val said = refused("read_reference", "path" to p)
            assertFalse(said, "hunter2" in said || "password" in said)
        }
        assertEquals("there or not, a file that is no audio by its name is answered alike", none, refused("read_reference", "path" to "~/Downloads/secret.txt"))
        assertEquals(none, refused("read_reference", "path" to "~/Downloads/secret.wav"))
        for (name in listOf("song.ogg", "song.wma", "song.opus")) {
            file("Downloads/$name", "ID3")
            for (p in listOf("~/Downloads/$name", name)) assertTrue("convert the file to WAV" in refused("read_reference", "path" to p))
        }
        assertTrue("convert the file to WAV" in refused("read_reference", "path" to "song"))
        File(home, "Downloads/folder.wav").mkdirs()
        assertTrue("not audio" in refused("read_reference", "path" to "~/Downloads/folder.wav"))
        assertTrue("nothing there" in refused("read_reference", "path" to "~/Downloads/gone.wav"))
        assertTrue("whole path" in refused("read_reference", "path" to "Downloads/riff.wav"))
        assertTrue("network" in refused("read_reference", "path" to "//server/share/riff.wav"))
        sound("Downloads/quiet.wav", FloatArray(Audio.RATE * 5))
        assertTrue("silence" in refused("read_reference", "path" to "quiet.wav"))
        sound("Downloads/blip.wav", picked(1.0))
        assertTrue("less than 3" in refused("read_reference", "path" to "blip.wav"))
        assertTrue("\"path\" is missing" in refused("read_reference"))
        assertTrue("There is no" in refused("read_reference", "path" to "blip.wav", "other" to 1))
        assertNull(assistant.recording("test"))
    }

    @Test fun `what macOS opens is read, and elsewhere asked for as WAV`() {
        val wav = sound("Downloads/riff.wav")
        file("Downloads/fake.mp3", "password: hunter2")
        if ("mac" !in System.getProperty("os.name").lowercase()) {
            assertTrue("convert the file to WAV" in refused("read_reference", "path" to "fake.mp3"))
            return
        }
        for ((name, kind) in mapOf("song.m4a" to listOf("m4af", "aac"), "take.flac" to listOf("flac", "flac"))) {
            val made = ProcessBuilder("/usr/bin/afconvert", "-f", kind[0], "-d", kind[1], wav.path, "${home.path}/Downloads/$name").start().waitFor()
            assertEquals(0, made)
            val out = ok("read_reference", "path" to name)
            assertEquals("~/Downloads/$name", out.getString("file"))
            assertEquals(10.0, out.getJSONObject("read").getDouble("seconds"), 0.2)
        }
        assertFalse("hunter2" in refused("read_reference", "path" to "fake.mp3"))
        val left = File(System.getProperty("java.io.tmpdir")).list().orEmpty().filter { it.startsWith("hxpad-reference") }
        assertEquals("nothing is left behind", emptyList<String>(), left)
    }

    @Test fun `a link that leads out of its folder is refused, and none is followed in a search`() {
        val real = sound("private.wav", root = outside)
        val link = File(home, "Downloads/linked.wav").apply { parentFile.mkdirs() }
        java.nio.file.Files.createSymbolicLink(link.toPath(), real.toPath())
        java.nio.file.Files.createSymbolicLink(File(home, "Music").toPath(), outside.toPath())
        assertTrue("link" in refused("read_reference", "path" to link.path))
        assertTrue("No audio file" in refused("read_reference", "path" to "linked.wav"))
        assertTrue("No audio file" in refused("read_reference", "path" to "private.wav"))
        // one that stays where it is, is the file
        sound("Desktop/a.wav")
        java.nio.file.Files.createSymbolicLink(File(home, "Desktop/b.wav").toPath(), File(home, "Desktop/a.wav").toPath())
        assertEquals("~/Desktop/a.wav", ok("read_reference", "path" to "~/Desktop/b.wav").getString("file"))
    }

    // ---- then measured

    /** what the made-up unit played, how often; [held]: it plays until it is stopped */
    @Volatile private var played = 0
    @Volatile private var held = false

    private fun measurable() {
        vm.measure.notHere = { null }
        vm.measure.settleMs = 10
        // sends back what it was given, a little lower: no sound is made anywhere
        vm.measure.device = { object : Reamp { override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            played++
            while (held && !stopped()) Thread.sleep(5)
            if (stopped()) throw Reamp.Failed(Reamp.Problem.STOPPED)
            return Audio(listOf(FloatArray(dry.size + (tailSeconds * Audio.RATE).toInt()) { if (it < dry.size) dry[it] * 0.5f else 1e-6f }))
        } } }
        connect()
    }

    private fun connect() {
        vm.connectTo { unit.also { it.again() } }
        until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!done()) { assertTrue("$what: ${vm.measure.status()}", System.currentTimeMillis() < end); Thread.sleep(10) }
    }

    private fun measure(who: String = "test"): JSONObject =
        AssistantTools(vm, { assistant }, "test", 5000, who = who).call("measure_start", json("mode" to "check", "preset" to st.preset))
    private val phase get() = vm.measure.state.value.phase
    private fun finished() = until("done") { phase == Measure.Phase.DONE }

    /** the first one, of a recording read */
    private fun first() {
        sound("Downloads/riff.wav")
        measurable()
        ok("read_reference", "path" to "riff.wav")
        measure(); finished()
    }

    @Test fun `a measurement starts at once with the recording read last, shows itself, and puts everything back`() {
        sound("Downloads/riff.wav")
        measurable()
        ok("read_reference", "path" to "riff.wav")
        val input = st.inputSource
        val saves = unit.saves.size
        val values = st.blocks.map { it.model to it.values }
        held = true
        val out = measure()
        assertTrue(out.getString("note"), "sound is coming out" in out.getString("note"))
        assertTrue("the window shows it, with Stop", !vm.measure.state.value.seen && phase == Measure.Phase.RUNNING)
        assertNull("nobody is asked on the screen", assistant.state.value.asks)
        held = false; finished()
        assertEquals("riff.wav", vm.measure.state.value.reference)
        assertEquals("the input is put back", input, st.inputSource)
        assertEquals("nothing saved", saves, unit.saves.size)
        assertEquals("nothing left changed", values, st.blocks.map { it.model to it.values })
    }

    @Test fun `what one program had read is not another's to measure with`() {
        first()
        val plays = played
        val said = try { measure("other"); "" } catch (e: Refused) { e.message.orEmpty() }
        assertTrue(said, "read_reference" in said); assertEquals(plays, played)
    }

    @Test fun `with no recording as it was, nothing sounds and the assistant is told to ask for the path`() {
        first()
        val f = File(home, "Downloads/riff.wav")
        f.appendBytes(ByteArray(2))
        val plays = played
        for (gone in listOf(false, true)) {
            if (gone) f.delete()
            val said = refused("measure_start", "mode" to "check", "preset" to st.preset)
            assertTrue(said, "read_reference" in said && "path" in said)
            assertEquals(Measure.Phase.DONE, phase); assertEquals(plays, played)
        }
        sound("Music/other.wav")
        ok("read_reference", "path" to "other.wav")
        measure(); finished()
        assertEquals("other.wav", vm.measure.state.value.reference)
    }

    @Test fun `removing all, or turning the assistant off, stops what plays and forgets the recording`() {
        first()
        for (take in listOf<() -> Unit>({ assistant.forget() }, { assistant.set(false); assistant.set(true) })) {
            ok("read_reference", "path" to "riff.wav")
            val input = st.inputSource
            val plays = played
            held = true
            measure()
            until("playing") { played > plays && phase == Measure.Phase.RUNNING }
            take()
            until("stopped") { phase == Measure.Phase.STOPPED }
            held = false
            assertEquals(input, st.inputSource)
            assertNull(assistant.recording("test"))
            assertTrue("read_reference" in refused("measure_start", "mode" to "check", "preset" to st.preset))
        }
    }

    @Test fun `the Stop button stops it, and the next is refused once, to be talked about`() {
        first()
        held = true
        measure()
        until("playing") { phase == Measure.Phase.RUNNING }
        vm.measure.halt()
        until("stopped") { phase == Measure.Phase.STOPPED }
        held = false
        assertTrue("pressed Stop" in refused("measure_start", "mode" to "check", "preset" to st.preset))
        measure(); finished()
    }
}
