package br.app.hxpad.bridge

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files

/** The Bridge's own update: when there is one, and which copies may replace themselves. The script's own test is package/test-install.sh. */
class UpdatesTest {
    @Volatile private var body = ""
    @Volatile private var answer = 200
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { x -> val b = body.toByteArray(); x.sendResponseHeaders(answer, if (b.isEmpty()) -1 else b.size.toLong()); x.responseBody.use { it.write(b) } }
        start()
    }
    private val home = Files.createTempDirectory("updates").toFile()
    @After fun end() { server.stop(0); home.deleteRecursively() }

    private fun updates(running: String = "0.1.343", os: Os = Os.LINUX, program: String? = null, url: String = "http://127.0.0.1:${server.address.port}") =
        Updates(running, os, { when (it) { "user.home" -> home.path; "jpackage.app-path" -> program; else -> null } }, { if (it == "HXPAD_BRIDGE_URL") url else null })

    @Test fun onlyANewerPublishedVersionIsOne() {
        body = """{"versionCode": 350, "versionName": "0.1.350", "notes": []}"""
        assertEquals("0.1.350", updates().newer())
        assertNull(updates("0.1.350").newer())
        assertNull(updates("0.1.400").newer())
        assertNull("a build of one's own", updates("development").newer())
        body = "<html>no such page</html>"; assertNull(updates().newer())
        body = ""; answer = 404; assertNull(updates().newer())
        assertNull("no internet", updates(url = "http://127.0.0.1:1").newer())
    }

    @Test fun onlyTheCopyTheScriptPutThereReplacesItself() {
        val linux = File(home, ".local/share/hxpad-bridge/bin/hxpad-bridge")
        val mac = File(home, "Applications/HXpad Bridge.app/Contents/MacOS/HXpad Bridge")
        assertTrue(updates(program = linux.path).able)
        assertTrue(updates(os = Os.MAC, program = mac.path).able)
        assertFalse("the .deb", updates(program = "/opt/hxpad-bridge/bin/hxpad-bridge").able)
        assertFalse("unzipped elsewhere", updates(os = Os.MAC, program = "/Applications/HXpad Bridge.app/Contents/MacOS/HXpad Bridge").able)
        assertFalse(updates(os = Os.WINDOWS, program = "C:\\x\\hxpad-bridge.exe").able)
        assertFalse("not a package", updates().able)
        assertFalse(updates().replace(emptyList()) {})
    }

    @Test fun theScriptThatGoesInTheProgramIsTheSitesOwn() =
        assertEquals(File("../docs/bridge.sh").readText(), Updates::class.java.getResource("/bridge.sh")!!.readText())

    @Test fun theOptionsOfTheUpdate() {
        assertFalse(BridgeCommand.parse(listOf("--no-update-check")).options!!.updates)
        assertEquals(42L, BridgeCommand.parse(listOf("--after", "42")).options!!.after)
        assertNull(BridgeCommand.parse(listOf("--after", "x")).options)
    }

    @Test fun theNewOneInheritsNothingOfThisLauncher() {
        org.junit.Assume.assumeTrue("the marks are Linux's", File.separatorChar == '/')
        val env = mutableMapOf("_JPACKAGE_LAUNCHER" to "x", "PATH" to "/bin", "LD_LIBRARY_PATH" to "/h/hxpad-bridge/lib/app:/usr/mine")
        updates().clean(env, File("/h/hxpad-bridge/bin/hxpad-bridge"))
        assertEquals(mapOf("PATH" to "/bin", "LD_LIBRARY_PATH" to "/usr/mine"), env)
        env["LD_LIBRARY_PATH"] = "/h/hxpad-bridge/lib"; updates().clean(env, File("/h/hxpad-bridge/bin/hxpad-bridge"))
        assertEquals(mapOf("PATH" to "/bin"), env)
        val again = br.app.hxpad.bridge.gui.Autostart.again(listOf("--new-code", "--in-bar", "--config", "stage", "--port", "1"))
        assertEquals(listOf("--config", File("stage").absolutePath, "--port", "1"), again)
    }
}
