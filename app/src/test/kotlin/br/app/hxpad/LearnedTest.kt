package br.app.hxpad

import android.app.Application
import br.app.hxpad.Learned.What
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
        assertNull("a build that does not say what it has is older than HXtra's own blocks", untold[383])
        // the unit's block with the shipped catalog's count: the file was another build's, and the shipped names hold
        assertEquals(listOf("Gain"), untold.knobs(7, 1, listOf(Mp.F32(1f))).map { it.name })
        assertEquals("a model only the shipped catalog has is still named", "Y Drive", untold.named(8)?.name)
        // a build that lists its features and has no Bassist is not offered the file's
        val told = file.learnedFor(Firmware(Firmware.Kind.HXTRA, setOf(Firmware.FX_GATE)), listOf(shipped))
        assertNull(told[383]); assertNotNull(told[7])
        assertNotNull(file.learnedFor(Firmware(Firmware.Kind.HXTRA, setOf(Firmware.BASSIST)), listOf(shipped))[383])
    }

    private val dir = File(app.filesDir, "learned")
    private fun asset(name: String) = app.assets.open(name).bufferedReader().use { it.readText() }
    private fun what(file: String) = What(file, 823, 37, 0, 5L)
    private fun fresh(file: String, settings: String? = asset(Settings.STOCK)) =
        Learned.Fresh(Learned.Kept(what(file), Catalog.parse(asset(Catalog.STOCK)), settings?.let(Settings::learned)), asset(Catalog.STOCK), settings)
    /** The three files of 0.1.261, as it wrote them. */
    private fun old(file: String, settings: Boolean = true) {
        dir.mkdirs()
        File(dir, "catalog.json").writeText(asset(Catalog.STOCK))
        if (settings) File(dir, "settings.json").writeText(asset(Settings.STOCK))
        File(dir, "what.json").writeText("""{"file":"$file","models":823,"settings":${if (settings) 37 else 0},"leftOut":0,"at":5}""")
    }

    @Test fun `what 0_1_261 kept is still in use after an update, and the next file takes its place`() {
        old("old.hxf")
        val l = Learned(app)
        assertEquals(what("old.hxf"), l.what); assertEquals(823, l.catalog()!!.size); assertEquals(37 + Settings.learned("[]").size, l.settings()!!.size)
        assertNull("it did not say what the build has", l.what!!.features)
        l.keep(fresh("new.hxf"))
        assertEquals(listOf("names.zip"), dir.list()!!.toList())
        assertEquals(what("new.hxf"), Learned(app).what); assertEquals(823, Learned(app).catalog()!!.size)
        l.forget()
        assertNull(l.what); assertNull(Learned(app).what)
        old("old.hxf", settings = false)
        assertEquals("old.hxf", Learned(app).what?.file); assertNull(Learned(app).settings())
    }

    @Test fun `wherever a write stops, the names kept are the old ones whole or the new ones whole`() {
        val l = Learned(app)
        l.keep(fresh("first.hxf"))
        // stopped before the new file was whole
        val part = File(dir, "names.zip.part").apply { writeText("half of a fi") }
        assertEquals("first.hxf", Learned(app).what?.file); assertNotNull(Learned(app).settings())
        // no room, or no way to write: it fails and the old one goes on, here and after a restart
        part.delete(); part.mkdirs(); File(part, "x").writeText("in the way")
        assertTrue(runCatching { l.keep(fresh("second.hxf", settings = null)) }.exceptionOrNull() is java.io.IOException)
        assertEquals("first.hxf", l.what?.file); assertEquals("first.hxf", Learned(app).what?.file); assertNotNull(Learned(app).settings())
        part.deleteRecursively()
        l.keep(fresh("second.hxf", settings = null))
        assertEquals("second.hxf", Learned(app).what?.file); assertNull("no settings of the file before", Learned(app).settings())
        // stopped after the new one was in place, before the three old ones were gone
        old("old.hxf")
        assertEquals("second.hxf", Learned(app).what?.file)
        // a file damaged since is no file, all of it
        File(dir, "names.zip").writeText("PK"); old.forEach { it.delete() }
        assertNull(Learned(app).what); assertNull(Learned(app).catalog())
    }
    private val old get() = listOf("catalog.json", "settings.json", "what.json").map { File(dir, it) }

    @Test fun `what the file's build says it has is kept with it`() {
        val told = what("told.hxf").copy(product = br.app.hxpad.core.RamImage.HX_STOMP, features = setOf("real_costs", "build_info"), namSlots = 2)
        Learned(app).keep(Learned.Fresh(Learned.Kept(told, Catalog.parse(asset(Catalog.STOCK)), null), asset(Catalog.STOCK), null))
        assertEquals(told, Learned(app).what)
    }

    @Test fun `what is kept is read from the device once`() {
        old("old.hxf")
        val l = Learned(app)
        val first = l.catalog()!!
        dir.deleteRecursively()
        assertTrue(first === l.catalog())
    }

    @Test fun `a real firmware file is read, kept, used and forgotten`() {
        val image = (listOfNotNull(System.getenv("HXF_STOCK")) + System.getenv("HXF_IMAGES").orEmpty().split(File.pathSeparator)).filter { it.isNotEmpty() }.map(::File).firstOrNull { it.isFile }
        assumeTrue("no firmware at HXF_STOCK or HXF_IMAGES", image != null)
        val what = learned.learn(image!!.name) { image.inputStream() }
        assertEquals(image.name, what.file); assertTrue("${what.models} models", what.models > 800); assertTrue("${what.settings} settings", what.settings >= 37)
        assertEquals(what, Learned(app).what); assertEquals(br.app.hxpad.core.RamImage.HX_STOMP, what.product)
        assertEquals(what.models, learned.catalog()!!.size)
        assertTrue(learned.settings()!!.size > what.settings)       // with the Global EQ
        assertFalse(learned.catalog()!!.browser.isEmpty())
        learned.forget()
        assertNull(learned.what); assertNull(learned.catalog())
    }
}
