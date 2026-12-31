package br.app.hxpad.bridge

import br.app.hxpad.bridge.windows.FolderUpdate
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The update of a program's folder, as Windows needs it: plain files, so it is tried on any system. */
class FolderUpdateTest {
    private val home = Files.createTempDirectory("hx atualização").toFile()
    private val served = HashMap<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { x -> val b = served[x.requestURI.path.drop(1)]; if (b == null) x.sendResponseHeaders(404, -1) else { x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; x.close() }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val asset = "hxpad-bridge-windows-x64.zip"
    private val dest = File(home, "apps/hxpad-bridge")

    @After fun end() { server.stop(0); home.deleteRecursively() }

    private fun program(folder: File, version: String) {
        for ((name, text) in listOf("p.exe" to version, "app/a.jar" to "jar $version", "runtime/r" to "r")) File(folder, name).apply { parentFile.mkdirs(); writeText(text) }
    }

    private fun publish(version: String, sum: String? = null, extra: String? = null) {
        val bytes = java.io.ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            for ((name, text) in listOfNotNull("top/README.txt" to "r", "top/hxpad-bridge/p.exe" to version, "top/hxpad-bridge/app/a.jar" to "jar $version", "top/hxpad-bridge/runtime/r" to "r", extra?.let { it to "x" })) {
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry()
            }
        }
        served[asset] = bytes.toByteArray()
        served["SHA256SUMS.txt"] = "${sum ?: MessageDigest.getInstance("SHA-256").digest(served[asset]!!).joinToString("") { "%02x".format(it) }}  $asset\n".toByteArray()
    }

    private fun prepare() = FolderUpdate.prepare(dest, "p.exe", "p.exe", base, asset, 400, says = { "HXpad Bridge " + it.readText() })

    @Test fun onlyAPackageIsReplaced() {
        program(dest, "0.1.400")
        assertEquals(dest, FolderUpdate.folder(File(dest, "p.exe")))
        assertNull(FolderUpdate.folder(File(home, "p.exe")))
        assertNull(FolderUpdate.folder(null))
    }

    @Test fun aNewVersionIsFetchedCheckedAndPutInTheOldOnesPlace() {
        program(dest, "0.1.400"); publish("0.1.401")
        val new = prepare()
        assertEquals("0.1.400", File(dest, "p.exe").readText())
        assertTrue(FolderUpdate.swap(dest, new))
        assertEquals("0.1.401", File(dest, "p.exe").readText())
        assertEquals("jar 0.1.401", File(dest, "app/a.jar").readText())
        FolderUpdate.clean(dest)
        assertFalse(FolderUpdate.stage(dest).exists())
    }

    @Test fun whatDoesNotCheckOutChangesNothing() {
        program(dest, "0.1.400")
        for ((why, how) in listOf<Pair<String, () -> Unit>>(
            "SHA-256" to { publish("0.1.401", sum = "0".repeat(64)) },
            "not a newer" to { publish("0.1.400") },
            "outside" to { publish("0.1.401", extra = "../../out.txt") },
            "no published sum" to { publish("0.1.401"); served["SHA256SUMS.txt"] = ByteArray(0) },
        )) {
            how()
            val e = assertThrows(why, IOException::class.java) { prepare() }
            assertTrue("$why: ${e.message}", why in e.message!!)
            assertFalse(FolderUpdate.stage(dest).exists())
            assertEquals("0.1.400", File(dest, "p.exe").readText())
        }
        assertFalse(File(home, "apps/out.txt").exists())
        publish("0.1.401")
        File(dest, "my song.hlx").writeText("mine")
        assertTrue("more than the program" in assertThrows(IOException::class.java) { prepare() }.message!!)
        assertEquals("mine", File(dest, "my song.hlx").readText())
    }

    @Test fun aCopyThatFailsPutsTheOldOneBack() {
        program(dest, "0.1.400"); publish("0.1.401")
        val new = prepare()
        assertFalse(FolderUpdate.swap(dest, new) { _, to -> to.mkdirs(); File(to, "half").writeText("h"); throw IOException("disk full") })
        assertEquals("0.1.400", File(dest, "p.exe").readText())
        assertFalse(File(dest, "half").exists())
    }

    /** The power may go at any moment of the copy: what is in the program's place then is what is found. */
    @Test fun inTheMiddleOfTheCopyTheOldProgramIsWholeInItsPlace() {
        program(dest, "0.1.400"); publish("0.1.401")
        val new = prepare()
        var looked = 0
        assertTrue(FolderUpdate.swap(dest, new) { from, to ->
            for (f in from.walkTopDown().filter { it.isFile }) {
                assertEquals("0.1.400", File(dest, "p.exe").takeIf { it.exists() }?.readText())
                assertEquals("jar 0.1.400", File(dest, "app/a.jar").takeIf { it.exists() }?.readText())
                assertTrue(File(dest, "runtime/r").exists())
                f.copyTo(File(to, f.relativeTo(from).path)); looked++
            }
        })
        assertEquals(3, looked)
        assertEquals("0.1.401", File(dest, "p.exe").readText())
        // the copy that runs this stays where it runs: Windows moves no running file
        assertEquals("0.1.401", File(new, "p.exe").readText())
    }

    @Test fun aNewProgramThatDoesNotGoIntoPlaceLeavesTheOldOne() {
        program(dest, "0.1.400"); publish("0.1.401")
        assertFalse(FolderUpdate.swap(dest, prepare(), moveMs = 0) { _, _ -> })
        assertEquals("0.1.400", File(dest, "p.exe").readText())
        assertFalse(File(FolderUpdate.stage(dest), "old").exists())
    }

    @Test fun theOldProgramIsKeptWhileTheOneInItsPlaceIsNotWhole() {
        program(dest, "0.1.400"); publish("0.1.401")
        val new = prepare()
        val old = File(FolderUpdate.stage(dest), "old")
        assertTrue(dest.renameTo(old))
        val later = System.currentTimeMillis() + 7_200_000
        // cut in the middle: a file that is not there, then one that is shorter
        File(new, "p.exe").copyTo(File(dest, "p.exe")); File(new, "app/a.jar").copyTo(File(dest, "app/a.jar"))
        for (now in listOf(System.currentTimeMillis(), later)) { FolderUpdate.clean(dest, now); assertEquals("0.1.400", File(old, "p.exe").takeIf { it.exists() }?.readText()) }
        File(dest, "runtime/r").apply { parentFile.mkdirs(); writeText("") }
        for (now in listOf(System.currentTimeMillis(), later)) { FolderUpdate.clean(dest, now); assertTrue(old.exists()) }
        File(dest, "runtime/r").writeText("r")
        FolderUpdate.clean(dest)
        assertFalse(FolderUpdate.stage(dest).exists())
    }

    @Test fun theHelperWaitsSwapsAndStartsTheProgramAgain() {
        program(dest, "0.1.400"); publish("0.1.401")
        val new = prepare()
        val gone = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-version").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        var started: List<String>? = null
        val args = listOf(FolderUpdate.SWAP, "${gone.pid()}", new.path, dest.path, "p.exe", "--port", "5000")
        assertEquals(0, FolderUpdate.helper(args) { command, at -> started = command; assertEquals(dest.parentFile, at) })
        assertNotNull(started)
        assertEquals(listOf(File(dest, "p.exe").path, "--port", "5000"), started)
        assertEquals("0.1.401", File(dest, "p.exe").readText())
    }

    @Test fun theHelperMovesNothingItWasNotMadeFor() {
        program(dest, "0.1.400"); program(File(home, "elsewhere"), "0.1.999")
        assertEquals(2, FolderUpdate.helper(listOf(FolderUpdate.SWAP, "1", File(home, "elsewhere").path, dest.path, "p.exe")) { _, _ -> error("started") })
        assertEquals("0.1.400", File(dest, "p.exe").readText())
    }
}
