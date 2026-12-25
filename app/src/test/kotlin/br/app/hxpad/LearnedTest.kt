package br.app.hxpad

import android.app.Application
import br.app.hxpad.core.CatalogException
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The names read from the user's own firmware file ([Learned]): what is kept, what a wrong file leaves as it was, and how a
 * unit's catalog is made of it. The reading of a real file is asked of one only where HXF_STOCK or HXF_IMAGES names it (as
 * core's FirmwareCatalogRealFilesTest); the rest needs none.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LearnedTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val learned = Learned(app)

    @Test fun `a file that is no firmware is refused and nothing is kept`() {
        assertNull(learned.what)
        val refused = runCatching { learned.learn("notes.txt") { ByteArrayInputStream("not a firmware".toByteArray()) } }.exceptionOrNull()
        assertTrue("$refused", refused is CatalogException)
        assertNull(learned.what); assertNull(learned.catalog()); assertNull(learned.settings())
    }

    @Test fun `a learned catalog is the unit's whole, with the shipped ones behind it`() {
        val knob = """{"id":"Gain","name":"Gain","type":"float","min":0,"max":10,"default":5,"display":""}"""
        val own = """{"id":"Bite","name":"Bite","type":"float","min":20,"max":1000,"default":300,"display":""}"""
        val file = Catalog.parse("""{"7":{"symbol":"HD2_DistX","name":"X Drive","category":"distortion","cost":100,"knobs":[$knob,$own]},
            "383":{"symbol":"HD2_PitchBassistMono","name":"Bassist","category":"pitch","cost":900,"knobs":[]}}""")
        val shipped = Catalog.parse("""{"7":{"symbol":"HD2_DistX","name":"X Drive","category":"distortion","cost":50,"knobs":[$knob]},
            "8":{"symbol":"HD2_DistY","name":"Y Drive","category":"distortion","cost":50,"knobs":[$knob]}}""")
        // a build that does not say what it has: the file's models as they are
        val untold = file.learnedFor(Firmware(Firmware.Kind.HXTRA_UNTOLD), listOf(shipped))
        assertEquals(listOf("Gain", "Bite"), untold.knobs(7, 1, listOf(Mp.F32(1f), Mp.F32(300f))).map { it.name })
        assertEquals(1000f, untold.knobs(7, 1, listOf(Mp.F32(1f), Mp.F32(300f)))[1].max, 0f)
        assertNotNull(untold[383])
        // the unit's block with the shipped catalog's count: the file was another build's, and the shipped names hold
        assertEquals(listOf("Gain"), untold.knobs(7, 1, listOf(Mp.F32(1f))).map { it.name })
        assertEquals("a model only the shipped catalog has is still named", "Y Drive", untold.named(8)?.name)
        // a build that lists its features and has no Bassist is not offered the file's
        val told = file.learnedFor(Firmware(Firmware.Kind.HXTRA, setOf(Firmware.FX_GATE)), listOf(shipped))
        assertNull(told[383]); assertNotNull(told[7])
        assertNotNull(file.learnedFor(Firmware(Firmware.Kind.HXTRA, setOf(Firmware.BASSIST)), listOf(shipped))[383])
    }

    @Test fun `a real firmware file is read, kept, used and forgotten`() {
        val image = (listOfNotNull(System.getenv("HXF_STOCK")) + System.getenv("HXF_IMAGES").orEmpty().split(File.pathSeparator)).filter { it.isNotEmpty() }.map(::File).firstOrNull { it.isFile }
        assumeTrue("no firmware at HXF_STOCK or HXF_IMAGES", image != null)
        val what = learned.learn(image!!.name) { image.inputStream() }
        assertEquals(image.name, what.file); assertTrue("${what.models} models", what.models > 800); assertTrue("${what.settings} settings", what.settings >= 37)
        assertEquals(what, Learned(app).what)
        assertEquals(what.models, learned.catalog()!!.size)
        assertTrue(learned.settings()!!.size > what.settings)       // with the Global EQ
        assertFalse(learned.catalog()!!.browser.isEmpty())
        learned.forget()
        assertNull(learned.what); assertNull(learned.catalog())
    }
}
