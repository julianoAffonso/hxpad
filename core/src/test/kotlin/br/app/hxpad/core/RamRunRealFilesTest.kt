package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real firmware files through this code and through the HXtra project's own tools, compared byte for byte: the plan
 * (every region's address, length and SHA-256, every check of the internal memory) and every USB transfer of the three stages.
 * HXtra's tools run against stand-ins (tools/ramrun_trace.py); no USB device is touched by either side.
 *
 * Firmware is Line 6's and its owner's and stays outside the repository. The test runs when these say where things are, and
 * is skipped otherwise:
 *   HXTRA_DIR      a checkout of the HXtra project (its tools, its loader and hook in tools/ramboot)
 *   HXF_STOCK      the stock .hxf
 *   HXF_IMAGES     a folder of .hxf files to try, or files separated by the path separator
 *   HXF_INSTALLED  (optional) an .hxf installed over the stock one: every image is then also planned against it
 *   HXTRA_PYTHON   (optional) the Python that has HXtra's requirements; HXTRA_DIR/.venv/bin/python or python3 otherwise
 *   RAMRUN_OUT     (optional) a file that takes the account of what was compared
 */
class RamRunRealFilesTest {
    private val hxtra = System.getenv("HXTRA_DIR")?.let(::File)
    private val stock = System.getenv("HXF_STOCK")?.let(::File)
    private val installed = System.getenv("HXF_INSTALLED")?.takeIf { it.isNotEmpty() }?.let(::File)
    private val images: List<File> = System.getenv("HXF_IMAGES").orEmpty().split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File)
        .flatMap { f -> if (f.isDirectory) f.listFiles { x -> x.name.endsWith(".hxf") }!!.sorted() else listOf(f) }
    private val python get() = System.getenv("HXTRA_PYTHON") ?: File(hxtra, ".venv/bin/python").takeIf { it.canExecute() }?.path ?: "python3"
    private val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "tools/ramrun_trace.py") }.first { it.exists() }

    private fun hxtraSays(vararg args: String): Any? {
        val p = ProcessBuilder(listOf(python, script.path, hxtra!!.path) + args).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals("tools/ramrun_trace.py ${args.joinToString(" ")}", 0, p.waitFor())
        return Json.parse(out)
    }

    @Suppress("UNCHECKED_CAST")
    private fun rows(v: Any?) = (v as List<Any?>).map { row -> (row as List<Any?>).joinToString(" ") { if (it is Double) it.toLong().toString() else it.toString() } }

    @Test fun updateModeIsAskedAsHxtraAsksIt() {
        assumeTrue(hxtra != null)
        val unit = RamFixtures.Stomp()
        RamRun.enterUpdateMode(unit) { unit.clock }
        assertEquals(hxtraSays("update-mode"), unit.sent)
    }

    @Test fun theLoaderIsSentAsHxtraSendsIt() {
        assumeTrue(hxtra != null && runCatching { ProcessBuilder("node", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val file = File(hxtra, "tools/ramboot/firmware-ramboot.dfu")
        assertTrue(RamRun.isLoaderImage(file.readBytes()))
        val dfu = RamFixtures.Dfu()
        RamRun.dfuDownload(dfu, file.readBytes(), sleep = {})
        assertEquals(rows(hxtraSays("dfu", file.path)), dfu.trace)
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun plansAndTransfersAreHxtrasByteForByte() {
        assumeTrue(hxtra != null && stock != null && images.isNotEmpty())
        val stockFile = stock!!
        val hook = File(hxtra, "tools/ramboot/ramboot-hook.bin").readBytes()
        val said = StringBuilder()
        var plans = 0; var refusals = 0; var regions = 0; var bytes = 0L; var checks = 0; var transfers = 0
        for (base in listOf<File?>(null) + listOfNotNull(installed)) for (image in images) {
            val case = "${image.name} over ${base?.name ?: "stock"}"
            val theirs = hxtraSays("plan", image.path, stockFile.path, base?.path ?: "-") as Map<String, Any?>
            val ours = runCatching { RamImage.plan({ image.inputStream() }, { stockFile.inputStream() }, base?.let { b -> { b.inputStream() } }, hook) }
            if (theirs["ok"] == false) {
                assertTrue("$case: HXtra refuses (${theirs["error"]}), this plans", ours.exceptionOrNull() is RamRunException)
                refusals++
                said.append("$case: both refuse. HXtra: ${theirs["error"]} | here: ${ours.exceptionOrNull()!!.message}\n")
                continue
            }
            val p = ours.getOrElse { throw AssertionError("$case: HXtra plans, this refuses: ${it.message}", it) }
            assertEquals("$case: regions", rows(theirs["regions"]), p.regions.map { "${it.addr} ${it.label} ${it.bytes.size} ${RamFixtures.sha(it.bytes)}" })
            assertEquals("$case: checks", rows(theirs["checks"]), p.checks.map { "${it.first} ${it.count} ${it.crc} ${it.entry}" })
            val s = theirs["summary"] as Map<String, Any?>
            assertEquals("$case: summary", listOf(s["entry"], s["overlay_sectors"], s["runs"], s["table"], s["end"]).map { (it as Double).toLong() } to s["unit"],
                listOf(p.entry, p.overlaySectors.toLong(), p.runs.toLong(), p.table.toLong(), p.end.toLong()) to p.unit)
            assertEquals("$case: segments", rows(s["segments"]), p.segments.map { "${it.first} ${it.second}" })
            assertEquals("$case: changed entries", rows(s["changed"]), p.changed.map { "${it.entry} ${it.before} ${it.after} ${it.sectors}" })
            assertEquals("$case: pool", (s["pool"] as List<Double>).map { it.toLong() }, listOf(p.poolSlots.toLong(), p.poolData.toLong(), p.poolSectors.toLong()))
            val loader = RamFixtures.Loader(p.checks)
            RamRun.loaderRun(loader, p)
            assertEquals("$case: the transfers to the RAM loader", rows(theirs["loader"]), loader.trace)
            plans++; regions += p.regions.size; bytes += p.bytes; checks += p.checks.size; transfers += loader.trace.size
            said.append("$case: ${p.regions.size} regions, ${p.bytes} bytes, ${p.overlaySectors} overlay sectors in ${p.runs} runs, ${p.checks.size} checks, ${loader.trace.size} transfers: the same\n")
        }
        said.append("$plans plans the same ($regions regions, $bytes bytes, $checks checks, $transfers transfers to the RAM loader), $refusals refused by both\n")
        println(said.lines().last { it.isNotEmpty() })
        System.getenv("RAMRUN_OUT")?.let { File(it).writeText(said.toString()) }
    }
}
