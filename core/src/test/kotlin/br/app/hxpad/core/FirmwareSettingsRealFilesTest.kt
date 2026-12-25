package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The Global Settings catalog of real firmware files against tools/settings.py's: the output value by value, and every
 * instruction the two run (registers and flags before each one, unicorn's against [Thumb]'s).
 *
 * Gated as FirmwareCatalogRealFilesTest: HXTRA_DIR, and HXF_STOCK or HXF_IMAGES (HX Stomp 3.80.0 and builds of it);
 * HXTRA_PYTHON optional.
 */
class FirmwareSettingsRealFilesTest {
    private val hxtra = System.getenv("HXTRA_DIR")?.let(::File)
    private val images: List<File> = (listOfNotNull(System.getenv("HXF_STOCK")) + System.getenv("HXF_IMAGES").orEmpty().split(File.pathSeparator))
        .filter { it.isNotEmpty() }.map(::File)
        .flatMap { f -> if (f.isDirectory) f.listFiles { x -> x.name.endsWith(".hxf") }!!.sorted() else listOf(f) }
    private val python get() = System.getenv("HXTRA_PYTHON") ?: File(hxtra, ".venv/bin/python").takeIf { it.canExecute() }?.path ?: "python3"
    private val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "tools/settings_trace.py") }.first { it.exists() }

    @Test fun theCatalogAndEveryStepAreSettingsPys() {
        assumeTrue("no firmware at HXTRA_DIR and HXF_STOCK or HXF_IMAGES", hxtra != null && images.isNotEmpty())
        for (image in images) {
            val out = File.createTempFile("settings", ".json")
            val trace = File.createTempFile("settings", ".trace")
            try {
                val p = ProcessBuilder(python, script.path, hxtra!!.path, image.path, out.path, trace.path).redirectErrorStream(true).start()
                val said = p.inputStream.readBytes().toString(Charsets.UTF_8)
                assertEquals("tools/settings_trace.py ${image.name}: $said", 0, p.waitFor())
                compare(image, Json.parse(out.readText()), trace.readBytes())
            } finally {
                out.delete()
                trace.delete()
            }
        }
    }

    private fun compare(image: File, theirs: Any?, trace: ByteArray) {
        val words = ByteBuffer.wrap(trace).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        var steps = 0
        val state = IntArray(17)
        val ours = FirmwareSettings.read(image.inputStream()) { cpu ->
            state[0] = cpu.r[15]
            cpu.r.copyInto(state, 1, 0, 15)
            state[16] = (if (cpu.n) 1 shl 31 else 0) or (if (cpu.z) 1 shl 30 else 0) or (if (cpu.c) 1 shl 29 else 0) or (if (cpu.v) 1 shl 28 else 0)
            if (words.remaining() < 17) throw AssertionError("${image.name}: step $steps, unicorn had stopped")
            for (i in 0 until 17) {
                val expected = words.get()
                if (expected != state[i]) throw AssertionError("${image.name}: step $steps, word $i of the state: unicorn %08x, here %08x (pc %08x)".format(expected, state[i], state[0]))
            }
            steps++
        }
        assertEquals("${image.name}: unicorn ran more", 0, words.remaining())
        assertEquals("${image.name}: left out", emptyList<Pair<Int, String>>(), ours.leftOut)
        assertEquals(image.name, theirs, Json.parse(ours.json))

        // and as the app will call it, unwatched
        val from = System.nanoTime()
        val plain = image.inputStream().use { FirmwareSettings.json(it) }
        val took = (System.nanoTime() - from) / 1_000_000
        assertEquals(ours.json, plain)
        println("${image.name}: ${(theirs as List<*>).size} settings, $steps instructions, $took ms: the same as settings.py's")
    }
}
