package br.app.hxpad

import br.app.hxpad.bridge.Os
import br.app.hxpad.platform.testApp
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** The program's own update, with packages whose program is a shell script that says a version and leaves a mark when it is opened. */
class UpdateTest {
    private val home = Files.createTempDirectory("hxpad update").toFile()
    private val served = HashMap<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { x -> val b = served[x.requestURI.path.drop(1)]; if (b == null) x.sendResponseHeaders(404, -1) else { x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; x.close() }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val name = "hxpad-desktop-linux-x64.tar.gz"
    private val opened = File(home, "opened")
    private val place = File(home, "apps/hxpad")
    private val stage = File(home, "apps/.hxpad-update")

    // its programs are shell scripts; Windows' own way is tried in the bridge's FolderUpdateTest
    @org.junit.Before fun unix() { org.junit.Assume.assumeFalse(Os.current() == Os.WINDOWS) }

    @After fun end() { server.stop(0); home.deleteRecursively() }

    private fun program(root: File, version: String) = File(root, "bin/HXpad").apply {
        parentFile.mkdirs()
        writeText("#!/bin/sh\nif [ \"\$1\" = --version ]; then echo $version; else echo $version > '${opened.path}'; fi\n"); setExecutable(true)
    }
    private fun publish(version: String, sum: String? = null) {
        val made = File(home, "made/hxpad-$version").apply { deleteRecursively() }
        program(File(made, "hxpad"), version)
        val tar = File(home, name)
        assertEquals(0, ProcessBuilder("tar", "-C", made.parent, "-czf", tar.path, made.name).start().waitFor())
        served[name] = tar.readBytes()
        served["SHA256SUMS.txt"] = "${"0".repeat(64)}  other.tar.gz\n${sum ?: MessageDigest.getInstance("SHA-256").digest(served[name]!!).joinToString("") { "%02x".format(it) }}  $name\n".toByteArray()
        served["desktop-version.json"] = """{"versionCode": ${version.substringAfterLast('.')}, "versionName": "$version", "notes": []}""".toByteArray()
    }
    private fun updater(running: String? = "0.1.400", launcher: File? = program(place, "0.1.400"), os: Os = Os.LINUX) = AppUpdater(testApp(), running, launcher, os, "x64", base).also { it.retryDelaysMs = longArrayOf() }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 15000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }

    @Test fun `a new version is downloaded, checked, put in the program's place once it has ended, and opened`() {
        publish("0.1.401")
        val u = updater(); val seen = ArrayList<Int>()
        assertEquals(401L, u.published()!!.versionCode)
        val new = u.download { seen += it }
        assertEquals(100, seen.last())
        val running = ProcessBuilder("sleep", "30").start()
        val swap = u.swap(new, running.pid())
        Thread.sleep(700)
        assertTrue("nothing moves while the program runs", "0.1.400" in File(place, "bin/HXpad").readText() && swap.isAlive && !opened.exists())
        running.destroy(); running.waitFor()
        assertEquals(0, swap.waitFor())
        until("opened") { opened.isFile && opened.readText().trim() == "0.1.401" }
        assertFalse("nothing is left beside it", stage.exists())
    }

    @Test fun `each system is offered its own version, and the one of all where it has none`() {
        fun tells(name: String, code: Int) { served[name] = """{"versionCode": $code, "versionName": "0.1.$code", "notes": []}""".toByteArray() }
        tells("desktop-version.json", 401)
        assertEquals("a system with no file of its own yet", 401L, updater().published()!!.versionCode)
        tells("desktop-version-linux-x64.json", 402); tells("desktop-version-mac-x64.json", 403)
        assertEquals(402L, updater().published()!!.versionCode)
        assertEquals("another's is not looked at", 403L, updater(os = Os.MAC).published()!!.versionCode)
        served["desktop-version-linux-x64.json"] = "not a version".toByteArray()
        assertNull("a file that does not read is no word of a version", updater().published())
    }

    @Test fun `where the new one cannot take the place, the old one goes back and is opened`() {
        publish("0.1.401"); val u = updater(); u.download {}
        val done = ProcessBuilder("true").start().also { it.waitFor() }
        assertEquals(1, u.swap(File(stage, "not there"), done.pid()).waitFor())
        until("opened") { opened.isFile && opened.readText().trim() == "0.1.400" }
    }

    @Test fun `a download that is not the published one, or no newer, changes nothing`() {
        publish("0.1.401", sum = "1".repeat(64))
        assertTrue(assertThrows(IOException::class.java) { updater().download {} }.message!!.contains("SHA-256"))
        publish("0.1.400")
        assertTrue(assertThrows(IOException::class.java) { updater().download {} }.message!!.contains("not a newer one"))
        served.remove(name)
        assertThrows(IOException::class.java) { updater().download {} }
        assertFalse(stage.exists()); assertTrue("0.1.400" in File(place, "bin/HXpad").readText())
    }

    @Test fun `over work on the unit the program stays, and Install can be asked for again`() {
        publish("0.1.401"); val u = updater(); val new = u.download {}
        val told = java.util.concurrent.CopyOnWriteArrayList<String>()
        u.leave = { told += "asked"; false }
        u.install(testApp(), new, free = { told += "free" }, going = { told += "going" }, stopped = { told += "stopped" }, ended = { told += "ended $it" })
        until("told") { "stopped" in told }
        assertEquals(listOf("going", "asked", "free", "stopped"), told.toList())
        Thread.sleep(500); assertTrue(new.isDirectory); assertTrue("0.1.400" in File(place, "bin/HXpad").readText())
    }

    @Test fun `only a package looks for a version, and one that cannot be replaced has its page opened`() {
        assertNull("a build that is no package", AppUpdater(testApp(), null, null).published())
        assertNull(AppUpdater(testApp(), null, null).publishedBridge())
        assertEquals(AppUpdater.PAGE, updater(os = Os.WINDOWS).page)
        assertNull(updater().page)
        // the .deb's is the system's package manager's to replace, also when root runs it
        File(place, AppUpdater.DEB).apply { parentFile.mkdirs() }.writeText("")
        assertEquals(AppUpdater.PAGE, updater().page)
        File(place, AppUpdater.DEB).delete()
        val locked = File(home, "locked").apply { mkdirs() }; val l = program(File(locked, "hxpad"), "0.1.400"); locked.setWritable(false)
        try { assertEquals(AppUpdater.PAGE, updater(launcher = l).page) } finally { locked.setWritable(true) }
        val mac = File(home, "a/HXpad.app/Contents/MacOS/HXpad").apply { parentFile.mkdirs(); writeText("") }
        assertNull("a Mac's program is its .app", updater(launcher = mac, os = Os.MAC).page)
        assertEquals("outside one it is not known", AppUpdater.PAGE, updater(launcher = File(home, "a/b/c/HXpad").apply { parentFile.mkdirs(); writeText("") }, os = Os.MAC).page)
    }
}
