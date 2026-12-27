package br.app.hxpad

import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.reads
import br.app.hxpad.platform.testApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** The app's own copy of the file an install by the cable works from (core's FirmwareCopy has the rest of its tests). */
@RunWith(SystemRunner::class)
class InstallCopyTest {
    private val app: Application = testApp()
    private val dir = File(app.noBackupFilesDir, "install")
    private var lent = 0

    private fun ended(source: () -> InputStream): InstallState {
        val uri = Uri.parse("content://test/mine.hxf")
        app.reads(uri, source)
        val model = InstallModel(app)
        model.pick(uri); model.start(true, { lent++ }, {})
        val until = System.currentTimeMillis() + 10_000
        while (model.state.value.busy && System.currentTimeMillis() < until) Thread.sleep(10)
        return model.state.value
    }
    private val outside = "FORM".toByteArray() + ByteArray(4) + "L6FF".toByteArray()

    private fun nothingTouched(st: InstallState) {
        assertEquals(InstallEnd.Failed, st.end); assertTrue(st.untouched); assertFalse(st.wrote)
        assertEquals("the unit was left alone", 0, lent)
        assertEquals("no copy is left", emptyList<String>(), dir.list().orEmpty().toList())
    }

    @Test fun `a file that is not a firmware leaves no copy`() {
        for (b in listOf("a song".toByteArray(), outside, outside + ByteArray(200_000))) nothingTouched(ended { ByteArrayInputStream(b) })
    }

    @Test fun `with no room for the copy nothing is sent, and the reason is said`() {
        dir.parentFile!!.mkdirs(); dir.writeText("a file where the folder would be: nothing can be written there")
        val st = ended { ByteArrayInputStream(outside + ByteArray(200_000)) }
        assertEquals(app.getString(R.string.install_no_room), st.error)
        assertTrue(st.untouched); assertEquals(0, lent)
    }

    @Test fun `a file that stops being readable is said to be the file, not the cable`() {
        val st = ended { object : InputStream() {
            var at = 0
            override fun read(): Int = if (at < outside.size) outside[at++].toInt() and 0xFF else throw IOException("gone")
        } }
        assertEquals(app.getString(R.string.why_file), st.error)
        nothingTouched(st)
    }

    @Test fun `a copy left by an app that was ended is taken away`() {
        dir.mkdirs(); File(dir, "firmware123.hxf").writeText("x")
        InstallModel(app)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }
}
