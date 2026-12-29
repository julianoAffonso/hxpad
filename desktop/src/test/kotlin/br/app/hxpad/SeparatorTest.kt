package br.app.hxpad

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import br.app.hxpad.core.Audio
import br.app.hxpad.core.Instrument
import br.app.hxpad.core.Separate
import br.app.hxpad.core.Wav
import br.app.hxpad.desktop.Drawn
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The model that takes an instrument out of a song: fetched when the person says so, checked, used, removed. Meta's server is never called here. */
class SeparatorTest {
    private val app = testApp()
    private val vm = HxViewModel(app).quick()
    private val folder = File(app.noBackupFilesDir, "separator-test")
    private val model = ByteArray(300_000) { (it * 7).toByte() }
    @Volatile private var gives = model
    @Volatile private var status = 200
    /** so many answers of [falling] are cut after 100000 bytes; [ranges]: it goes on from where it is asked to; [reset]: the line breaks with an error, else it only ends */
    @Volatile private var falls = 0
    @Volatile private var ranges = true
    @Volatile private var reset = false
    private val asked = java.util.concurrent.CopyOnWriteArrayList<Int>()
    /** the answer stops half way until this opens */
    @Volatile private var half: CountDownLatch? = null
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/model") { x ->
            x.sendResponseHeaders(status, gives.size.toLong())
            runCatching { x.responseBody.use { o -> o.write(gives, 0, gives.size / 2); o.flush(); half?.await(20, TimeUnit.SECONDS); o.write(gives, gives.size / 2, gives.size - gives.size / 2) } }
            x.close()
        }
        executor = java.util.concurrent.Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        start()
    }
    /** A server whose line falls, by the socket itself: how it ends must not depend on the system the test runs on. */
    private val falling = java.net.ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { door ->
        kotlin.concurrent.thread(isDaemon = true) { runCatching { while (true) door.accept().use { c ->
            val lines = c.getInputStream().bufferedReader(Charsets.ISO_8859_1).let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }
            val from = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter("bytes=")?.removeSuffix("-")?.trim()?.toInt()
            asked += from ?: 0
            val at = if (ranges) from ?: 0 else 0; val cut = falls > 0; if (cut) falls--
            val head = (if (at > 0) "HTTP/1.1 206 Partial\r\nContent-Range: bytes $at-${gives.size - 1}/${gives.size}\r\n" else "HTTP/1.1 200 OK\r\n") + "Content-Length: ${gives.size - at}\r\nConnection: close\r\n\r\n"
            runCatching { c.getOutputStream().run { write(head.toByteArray()); write(gives, at, if (cut) 100_000 else gives.size - at); flush() } }
            if (cut && reset) { Thread.sleep(100); c.setSoLinger(true, 0) } else runCatching { c.shutdownOutput(); while (c.getInputStream().read() >= 0) Unit }
        } } }
    }
    private var memory: Long? = 16_000_000_000
    private var opened = 0; private var closed = 0
    private var breaks = false; private var hangs = false; private var dead = false
    private val ended = CountDownLatch(1)
    /** gives back what it is given: the instrument is all there is */
    private val engine = object : Separator.Engine {
        override fun graph() = "graph".byteInputStream()
        override fun open(graph: File): Separator.Opened {
            assertEquals("graph", graph.readText()); opened++
            return object : Separator.Opened {
                override fun run(spectrum: FloatArray, wave: FloatArray, source: Int): Pair<FloatArray, FloatArray> { if (breaks) throw IllegalStateException("no memory"); if (hangs) { ended.await(20, TimeUnit.SECONDS); throw IllegalStateException("stopped") }; return FloatArray(spectrum.size) to wave }
                override fun stop() { ended.countDown() }
                override fun close() { closed++ }
            }
        }
        override fun memory() = memory
        override fun check() { if (dead) throw UnsatisfiedLinkError("made up") }
    }
    private val sha = MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it) }
    private fun made(size: Long = model.size.toLong(), port: Int = server.address.port) = Separator(folder, engine, "http://127.0.0.1:$port/model", size, sha).apply { pauses = listOf(1, 1, 1) }
    private var scene: Drawn? = null
    private var clock = 0L

    @After fun end() { half?.countDown(); scene?.close(); vm.lend(); server.stop(0); falling.close() }

    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); scene?.let { clock += 16_000_000L; it.render(clock) }; Thread.sleep(5) } }
    private fun files() = folder.list().orEmpty().sorted()
    private fun Separator.settled() { until("settled") { state.value.phase != Separator.Phase.FETCHING } }
    private fun song(seconds: Double = 9.0) = Audio(listOf(FloatArray((seconds * Audio.RATE).toInt()) { (0.3 * sin(2 * PI * 330 * it / Audio.RATE)).toFloat() }))

    @Test fun `nothing is fetched until it is asked for, and then it stays`() {
        val s = made()
        assertEquals(Separator.State(), s.state.value); assertEquals(emptyList<String>(), files())
        s.enable(); s.settled()
        assertTrue(s.ready); assertEquals(listOf(Separator.MODEL), files())
        assertTrue("found by the next run of the program", made().ready)
    }

    @Test fun `what is not whole or not the file expected is not kept`() {
        val s = made()
        gives = model.clone().also { it[5]++ }; s.enable(); s.settled(); assertEquals(R.string.separate_wrong, s.state.value.said); assertEquals(emptyList<String>(), files())
        gives = model.copyOf(1000); s.enable(); s.settled(); assertEquals(R.string.separate_wrong, s.state.value.said); assertEquals(emptyList<String>(), files())
        gives = model + ByteArray(170_001); s.enable(); s.settled(); assertEquals(R.string.separate_wrong, s.state.value.said)
        gives = model; status = 503; s.enable(); s.settled(); assertEquals(R.string.separate_failed, s.state.value.said); assertEquals(emptyList<String>(), files())
        status = 200; s.enable(); s.settled(); assertTrue("and it can be tried again", s.ready)
    }

    @Test fun `where the line falls it goes on from there, or from the start, and gives up after some tries`() {
        for (broken in listOf(false, true)) {
            reset = broken; ranges = true; asked.clear()
            fun made() = made(port = falling.localPort)
            falls = 2; made().let { s -> s.enable(); s.settled(); assertTrue("fell twice, broken $broken: ${s.state.value}", s.ready); assertEquals(3, asked.size); if (!broken) assertEquals(listOf(0, 100_000, 200_000), asked.toList()); s.remove(); until("deleted") { files() == listOf("off") } }
            falls = 1; ranges = false; made().let { s -> s.enable(); s.settled(); assertTrue("from the start, broken $broken", s.ready); s.remove(); until("deleted") { files() == listOf("off") } }
            falls = 9; made().let { s -> s.enable(); s.settled(); assertEquals(R.string.separate_failed, s.state.value.said); assertEquals(5, falls); assertEquals(listOf("off"), files()) }
            falls = 9; made().let { s -> s.pauses = listOf(60_000); s.enable(); until("waiting") { falls == 8 }; s.cancel(); s.settled(); assertEquals(Separator.State(), s.state.value) }
        }
    }

    @Test fun `it is cancelled half way, and a computer with little memory is told before anything is fetched`() {
        half = CountDownLatch(1)
        val s = made(); s.enable(); until("half way") { s.state.value.done in 40..60 }
        s.cancel(); half!!.countDown(); s.settled()
        assertEquals(Separator.State(), s.state.value); assertEquals(emptyList<String>(), files())
        memory = 4_000_000_000; s.enable()
        assertEquals(Separator.State(said = R.string.separate_memory), s.state.value)
    }

    @Test fun `it takes the instrument out, gives the memory back, and is removed`() {
        val s = made(); s.enable(); s.settled()
        val song = song()
        val out = s.alone(song, Instrument.ELECTRIC_GUITAR, 60_000)!!
        assertEquals(song.seconds, out.seconds, 0.01); assertEquals(0.3, out.mono().copyOfRange(48_000, 96_000).max().toDouble(), 0.03)
        assertNull("no time", s.alone(song, Instrument.BASS, 0))
        breaks = true; assertNull(s.alone(song, Instrument.BASS, 60_000))
        breaks = false; hangs = true
        val t = System.nanoTime(); assertNull(s.alone(song, Instrument.BASS, 300)); assertTrue("a stretch under way is ended too", System.nanoTime() - t < 5_000_000_000)
        assertEquals(4, opened); assertEquals(4, closed)
        s.remove(); assertFalse(s.ready); until("deleted") { files() == listOf("off") }
    }

    @Test fun `one damaged after it was fetched is not run, and one turned off does not come back`() {
        val s = made(); s.enable(); s.settled()
        val file = File(folder, Separator.MODEL); file.writeBytes(ByteArray(model.size))
        assertNull(s.alone(song(), Instrument.BASS, 60_000)); assertEquals(0, opened)
        assertEquals(Separator.State(said = R.string.separate_wrong), s.state.value); assertFalse(file.exists())
        s.enable(); s.settled(); assertTrue(s.ready)
        s.remove(); until("deleted") { !file.exists() }; file.writeBytes(model)      // as if the program had ended before it could
        assertFalse(made().ready); assertFalse(file.exists())
    }

    @Test fun `where what runs it does not load nothing is fetched`() {
        dead = true; val s = made(); s.enable(); s.settled()
        assertEquals(Separator.State(said = R.string.separate_engine), s.state.value); assertEquals(emptyList<String>(), files())
    }

    private fun wav(audio: Audio) = File(app.cacheDir, "song.wav").canonicalFile.apply {
        val x = audio.mono(); writeBytes(Wav.file(ByteBuffer.allocate(x.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> x.forEach(b::putFloat) }.array())) }

    @Test fun `a song read for an assistant is taken apart where that is on, and where it is off the assistant is told of it`() {
        lateinit var assistant: Assistant
        assistant = Assistant(app.kept("separator-assistant"), { by, id -> AssistantTools(vm, { assistant }, by, 5000, who = id) }, listOf(0))
        try {
            fun read() = AssistantTools(vm, { assistant }, "test", 5000).call("read_reference", JSONObject().put("path", wav(song()).path).put("instrument", "acoustic_guitar").put("others_play", true))
            val s = made(); vm.separator = s
            read().let { assertTrue("Tone Builder" in it.getString("could_be_better")); assertFalse(it.has("taken_out_of_the_song")) }
            s.enable(); s.settled()
            read().let { assertFalse(it.has("could_be_better")); assertTrue("acoustic guitar alone" in it.getString("taken_out_of_the_song")); assertFalse("others_play" in it.getString("remember")); assertEquals("low", it.getString("confidence")) }
            breaks = true
            read().let { assertTrue("this time" in it.getString("could_be_better")); assertFalse("read all the same", it.has("taken_out_of_the_song")) }
            vm.separator = null
            assertFalse("nothing is offered where there is none", read().has("could_be_better"))
        } finally { assistant.close() }
    }

    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
    private fun texts() = scene!!.looked { o -> o.flatMap { all(it.unmergedRootSemanticsNode) }.flatMap { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } } }
    private fun said(id: Int, vararg a: Any) = app.getString(id, *a) in texts()
    private fun press(id: Int) = scene!!.looked { o -> o.flatMap { all(it.rootSemanticsNode) }.first { n -> SemanticsActions.OnClick in n.config && all(n).any { c -> c.config.getOrNull(SemanticsProperties.Text)?.any { it.text == app.getString(id) } == true } }
        .config[SemanticsActions.OnClick].action!!.invoke() }
    private fun save(name: String) = System.getProperty("pictures.dir")?.let { d -> repeat(60) { clock += 16_000_000L; scene!!.render(clock) }; File(d).mkdirs(); File(d, "$name.png").writeBytes(scene!!.render(clock).encodeToData()!!.bytes) }

    @Test fun `the window tells the limits, downloads, removes, and deletes a recording only at the second click`() {
        val assistant = Assistant(app.kept("separator-assistant"), { _, _ -> throw AssertionError() }, listOf(0))
        val s = made(); half = CountDownLatch(1)
        vm.recorder.kept.keep(song(2.0), Instrument.ACOUSTIC_GUITAR, "Takamine", "Blackbird, first verse")
        try {
            scene = Drawn(800, 1500, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { AssistantDialog(assistant, null, s, vm.recorder) {} } } } }
            until("offered") { said(R.string.separate_without) && said(R.string.separate_terms) && texts().any { "#1 · Takamine · Blackbird, first verse" in it } }; save("builder-off")
            press(R.string.separate_enable); until("fetching") { said(R.string.separate_fetching, 50) }; half!!.countDown()
            until("ready") { said(R.string.separate_ready) }; save("builder-on"); assertFalse(said(R.string.separate_terms))
            press(R.string.separate_remove); until("off again") { said(R.string.separate_without) }
            press(R.string.own_delete); until("asked") { said(R.string.own_delete_sure) }; assertEquals(1, vm.recorder.kept.list().size)
            press(R.string.own_delete_sure); until("gone") { !said(R.string.own_kept) }; assertEquals(0, vm.recorder.kept.list().size)
        } finally { assistant.close() }
    }

    /** The real model, where the file is at hand: -PseparatorModel=<the .th>. */
    @Test fun `the graph the program carries runs with Meta's own file`() {
        val th = System.getProperty("separator.model")?.let(::File); assumeTrue(th?.isFile == true)
        assertEquals(Separator.SIZE, th!!.length())
        th.copyTo(File(app.noBackupFilesDir, "separator/${Separator.MODEL}"))
        val s = separatorOf(app)!!; assertTrue(s.ready); assertFalse(s.small)
        val t = System.nanoTime(); assertNotNull(s.alone(song(20.0), Instrument.BASS, 60_000)); println("RESULT separated 20 s in ${(System.nanoTime() - t) / 1_000_000} ms")
    }
}
