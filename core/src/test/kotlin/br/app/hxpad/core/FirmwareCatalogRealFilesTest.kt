package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The catalog of real firmware files, value by value against what tools/catalog.py makes of the same files.
 *
 * Firmware stays outside the repository. The test runs when these say where things are (as RamRunRealFilesTest's), and is
 * skipped otherwise:
 *   HXTRA_DIR      a checkout of the HXtra project (catalog.py reads the image with its tools)
 *   HXF_STOCK      the stock .hxf
 *   HXF_IMAGES     (optional) more .hxf files, or folders of them, separated by the path separator
 *   HXTRA_PYTHON   (optional) the Python that has HXtra's requirements; HXTRA_DIR/.venv/bin/python or python3 otherwise
 */
class FirmwareCatalogRealFilesTest {
    private val hxtra = System.getenv("HXTRA_DIR")?.let(::File)
    private val images: List<File> = (listOfNotNull(System.getenv("HXF_STOCK")) + System.getenv("HXF_IMAGES").orEmpty().split(File.pathSeparator))
        .filter { it.isNotEmpty() }.map(::File)
        .flatMap { f -> if (f.isDirectory) f.listFiles { x -> x.name.endsWith(".hxf") }!!.sorted() else listOf(f) }
    private val python get() = System.getenv("HXTRA_PYTHON") ?: File(hxtra, ".venv/bin/python").takeIf { it.canExecute() }?.path ?: "python3"
    private val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "tools/catalog.py") }.first { it.exists() }

    private fun pythonSays(image: File): Any? {
        val out = File.createTempFile("catalog", ".json")
        try {
            val p = ProcessBuilder(python, script.path, hxtra!!.path, image.path, out.path).redirectErrorStream(true).start()
            val said = p.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals("tools/catalog.py ${image.name}: $said", 0, p.waitFor())
            return Json.parse(out.readText())
        } finally {
            out.delete()
        }
    }

    /** Where two parsed JSON values differ; numbers as the 32-bit floats they are, to the bit. */
    private fun differences(a: Any?, b: Any?, at: String, out: MutableList<String>) {
        when {
            a is Map<*, *> && b is Map<*, *> -> for (k in a.keys + b.keys)
                if (k !in a || k !in b) out += "$at/$k only in ${if (k in a) "Python's" else "Kotlin's"}" else differences(a[k], b[k], "$at/$k", out)
            a is List<*> && b is List<*> && a.size == b.size -> a.indices.forEach { differences(a[it], b[it], "$at/$it", out) }
            a is Double && b is Double -> if (a.toFloat().toBits() != b.toFloat().toBits()) out += "$at: $a / $b"
            a != b -> out += "$at: $a / $b"
        }
    }

    @Test fun theCatalogIsTheOneCatalogPyMakes() {
        assumeTrue("no firmware at HXTRA_DIR and HXF_STOCK or HXF_IMAGES", hxtra != null && images.isNotEmpty())
        for (image in images) {
            val from = System.nanoTime()
            val text = image.inputStream().use { FirmwareCatalog.json(it) }
            val took = (System.nanoTime() - from) / 1_000_000
            val ours = Json.parse(text) as Map<*, *>
            val differ = ArrayList<String>()
            differences(pythonSays(image), ours, "", differ)
            assertEquals("${image.name}: ${differ.size} differences, the first of them", emptyList<String>(), differ.take(20))
            println("${image.name}: ${ours.size} models, ${text.length} characters in $took ms: the same as catalog.py's")
        }
    }
}
