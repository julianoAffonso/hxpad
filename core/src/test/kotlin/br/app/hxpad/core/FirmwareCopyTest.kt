package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

class FirmwareCopyTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir get() = File(folder.root, "install")
    private val file = InstallerFixtures.hxf()
    private fun left() = dir.list().orEmpty().toList()

    @Test fun `what is written is the file that was checked, whatever becomes of the user's`() {
        val sim = SimulatedUpdater()
        var opened = 0
        FirmwareCopy.use(dir, { opened++; ByteArrayInputStream(if (opened == 1) file else throw IOException("the card was taken out")) }, "x.hxf") { plan ->
            assertEquals("one copy, while it is needed", 1, left().size)
            assertTrue(Installer.write(sim, plan).restarted)
        }
        assertEquals("the user's file is read once", 1, opened)
        assertEquals(listOf(0) + (2 until 15), sim.begun)
        assertFalse(sim.bootloaderCopied)
        assertEquals(emptyList<String>(), left())
    }

    @Test fun `the copy goes however it ends`() {
        val bad = file.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        for (b in listOf(bad, file.copyOf(file.size / 2))) {
            val e = runCatching { FirmwareCopy.use(dir, { ByteArrayInputStream(b) }, "x") { fail("a damaged file got through") } }.exceptionOrNull()
            assertEquals(Installer.Kind.DAMAGED_FILE, (e as Installer.InstallException).kind)
            assertEquals(emptyList<String>(), left())
        }
        assertTrue(runCatching { FirmwareCopy.use(dir, { ByteArrayInputStream(file) }, "x") { throw OutOfMemoryError() } }.exceptionOrNull() is OutOfMemoryError)
        assertEquals(emptyList<String>(), left())
    }

    /** A stream with no end that says how much was taken of it. */
    private class Endless(val head: ByteArray) : InputStream() {
        var taken = 0L
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int { for (i in 0 until len) b[off + i] = if (taken + i < head.size) head[(taken + i).toInt()] else 0; taken += len; return len }
    }

    @Test fun `what is no firmware is not copied, and a firmware has an end`() {
        val film = Endless("a film".toByteArray())
        fun kind(s: InputStream, cancelled: () -> Boolean = { false }) = (runCatching { FirmwareCopy.use(dir, { s }, "x", cancelled) { fail() } }.exceptionOrNull() as Installer.InstallException).kind
        assertEquals(Installer.Kind.BAD_FILE, kind(film))
        assertTrue("${film.taken}", film.taken < 1 shl 20)
        assertEquals(Installer.Kind.BAD_FILE, kind(ByteArrayInputStream(ByteArray(3))))
        val firmware = file.copyOf(12)
        assertEquals(Installer.Kind.BAD_FILE, kind(Endless(firmware)))
        var looks = 0
        val stopped = Endless(firmware)
        assertEquals(Installer.Kind.CANCELLED, kind(stopped) { ++looks > 3 })
        assertTrue(stopped.taken < 1 shl 20)
        assertEquals(emptyList<String>(), left())
    }

    @Test fun `a file that cannot be read and a device with no room are told apart`() {
        fun why(dir: File, open: () -> InputStream) = runCatching { FirmwareCopy.use(dir, open, "x") { fail() } }.exceptionOrNull() as FirmwareCopy.Failed
        assertFalse(why(dir) { throw IOException("no such document") }.noRoom)
        assertFalse(why(dir) { throw SecurityException("no longer allowed") }.noRoom)
        val taken = folder.newFile("taken")
        assertTrue(why(taken) { ByteArrayInputStream(file) }.noRoom)
        assertEquals(emptyList<String>(), left())
    }

    @Test fun `what an app that was ended left is taken away, and not a copy in use`() {
        dir.mkdirs()
        File(dir, "firmware12.hxf").writeText("x"); File(dir, "notes.txt").writeText("mine")
        FirmwareCopy.use(dir, { ByteArrayInputStream(file) }, "x") { plan ->
            FirmwareCopy.sweep(dir)
            assertEquals(2, left().size); assertFalse("firmware12.hxf" in left())
            // another install asked for meanwhile does not take the first one's file
            FirmwareCopy.use(dir, { ByteArrayInputStream(file) }, "y") { }
            var bytes = ByteArray(0)
            Installer.chunks(plan, plan.images.first()) { bytes += it.data }
            assertArrayEquals(InstallerFixtures.images()[0].payload, bytes.copyOfRange(Installer.SECTOR, bytes.size))
        }
        assertEquals(listOf("notes.txt"), left())
    }
}
