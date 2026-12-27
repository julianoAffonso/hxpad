package br.app.hxpad.desktop

import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SingleTest {
    @get:Rule val folder = TemporaryFolder()
    private val made = ArrayList<Single>()
    private fun single() = Single(folder.root).also { made += it }
    private val heard = LinkedBlockingQueue<String>()
    private fun next() = heard.poll(2, TimeUnit.SECONDS)
    private fun Single.hear() = listen { heard += it ?: "(show)" }

    @After fun end() = made.forEach { it.release() }

    @Test fun `the first runs, and hears the ones after it`() {
        val first = single()
        assertTrue(first.claim(Single.SHOW))
        first.hear()
        assertFalse(single().claim(Single.SHOW))
        assertEquals("(show)", next())
        assertFalse(single().claim("hxpad://tone3000?code=a%20b&state=c"))
        assertEquals("hxpad://tone3000?code=a%20b&state=c", next())
    }

    @Test fun `a link the program was started with, and what came before it listened, wait for it`() {
        val first = single()
        assertTrue(first.claim("hxpad://one"))
        assertFalse(single().claim("hxpad://two"))
        first.hear()
        assertEquals("hxpad://one", next())
        assertEquals("hxpad://two", next())
    }

    @Test fun `only the secret and only what is accepted`() {
        val first = single()
        assertTrue(first.claim(Single.SHOW))
        first.hear()
        val (port, secret) = File(folder.root, "single.at").readLines()
        fun say(text: String) = Socket(InetAddress.getLoopbackAddress(), port.toInt()).use {
            it.getOutputStream().write(text.toByteArray()); it.shutdownOutput(); it.getInputStream().readBytes().decodeToString()
        }
        for (bad in listOf("wrong\nshow\n", "$secret\nquit\n", "$secret\nfile:///etc/passwd\n", "$secret\nhxpad:${"x".repeat(9000)}\n", "$secret\n"))
            assertEquals("", runCatching { say(bad) }.getOrDefault(""))
        assertNull(heard.poll(200, TimeUnit.MILLISECONDS))
        assertEquals("ok\n", say("$secret\nshow\n"))
        assertEquals("(show)", next())
    }

    @Test fun `the files are the user's alone`() {
        assertTrue(single().claim(Single.SHOW))
        val at = File(folder.root, "single.at").toPath()
        if (at.fileSystem.supportedFileAttributeViews().contains("posix"))
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(at)))
    }

    @Test fun `one that no longer answers keeps a second from running, until it is gone`() {
        val first = single()
        assertTrue(first.claim(Single.SHOW))
        first.close()
        assertFalse(single().claim(Single.SHOW, patience = 200))
        kotlin.concurrent.thread { Thread.sleep(300); first.release() }
        assertTrue(single().claim(Single.SHOW, patience = 5000))
    }

    @Test fun `what a launch says`() {
        assertEquals("show", Single.message(arrayOf()))
        assertEquals("show", Single.message(arrayOf("--something", "show")))
        assertEquals("hxpad://bridge", Single.message(arrayOf("--x", "hxpad://bridge")))
        assertFalse(Single.accepted("hxpad://a\nshow"))
    }
}
