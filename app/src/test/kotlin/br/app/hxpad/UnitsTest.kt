package br.app.hxpad

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.math.abs

/** Each kind of value as the unit's screen says it, read from the catalog the app ships. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class UnitsTest {
    private fun k(display: String, min: Float, max: Float, name: String = "X", id: String = name) = Catalog.Knob(name, "float", min, max, display, id = id)
    private fun said(k: Catalog.Knob, v: Float) = Units.read(k, v).toString()

    @Test fun `a value is read in its own unit`() {
        assertEquals("5.5", said(k("knob", 0f, 1f), 0.55f))
        assertEquals("30 %", said(k("percent", 0f, 1f), 0.3f))
        assertEquals("-60.0 dB", said(k("db", -60f, 6f), -60f))
        assertEquals("+3.5 dB", said(k("db", -60f, 6f), 3.5f))
        assertEquals("0.0 dB", said(k("db", -60f, 6f), -0.01f))
        assertEquals("400 ms", said(k("time", 0f, 2f), 0.4f))
        assertEquals("1.250 s", said(k("time", 0f, 2f), 1.25f))
        assertEquals("0.1 ms", said(k("time", 0f, 0.2f), 0.0001f))
        assertEquals("4.0 s", said(k("rt60", 0.1f, 45.1f), 4f))
        assertEquals("∞", said(k("rt60", 0.1f, 45.1f), 45.1f))
        assertEquals("10 :1", said(k("ratio", 1f, 40f), 10f))
        assertEquals("4.00 in", said(k("inches", 1f, 12f), 4f))
        assertEquals("45 °", said(k("micAngle", 0f, 45f), 45f))
        assertEquals("+0.4", said(k("", -50f, 50f, "Cents"), 0.4f))
    }

    @Test fun `a frequency goes from hertz to kilohertz and a cut at its end is off`() {
        val low = k("hz", 19.9f, 500f, "Low Cut"); val high = k("hz", 500f, 20100f, "High Cut")
        assertEquals(listOf("Off", "80 Hz"), listOf(said(low, 19.9f), said(low, 80f)))
        assertEquals(listOf("500 Hz", "8.0 kHz", "20.0 kHz", "Off"), listOf(500f, 8000f, 20000f, 20100f).map { said(high, it) })
        assertEquals("0.5 Hz", said(k("hz", 0.1f, 8f, "Rate"), 0.5f))
        // a frequency that is not a cut is never off
        assertEquals("20 Hz", said(k("hz", 20f, 500f, "Low Freq"), 20f))
    }

    @Test fun `a value that rests in the middle says its side`() {
        val pan = k("pan", 0f, 1f)
        assertEquals(listOf("100 Left", "Center", "50 Right"), listOf(0f, 0.5f, 0.75f).map { said(pan, it) })
        assertEquals("40 Dark", said(k("blend", 0f, 1f, "Tilt"), 0.3f))
        assertEquals(0.25f, Units.fromTyped(pan, -50f), 1e-6f)
    }

    @Test fun `what is typed is the unit that is read, inside the range`() {
        assertEquals(0.4f, Units.fromTyped(k("time", 0f, 2f), 400f), 1e-6f)
        assertEquals(2f, Units.fromTyped(k("time", 0f, 2f), 99999f), 0f)
        assertEquals(0.35f, Units.fromTyped(k("percent", 0f, 1f), 35f), 1e-6f)
        assertEquals("400", Units.toTyped(k("time", 0f, 2f), 0.4f))
    }

    /** Typing back what a knob starts from leaves it where it was, for every continuous value of both catalogs. */
    @Test fun `every value of the catalogs reads as something and types back to itself`() {
        var n = 0
        for (file in listOf(Catalog.STOCK, Catalog.CUSTOM)) {
            val root = JSONObject(RuntimeEnvironment.getApplication().assets.open(file).bufferedReader().use { it.readText() })
            val catalog = Catalog.load(RuntimeEnvironment.getApplication(), file)
            for (id in root.keys()) for (k in catalog[id.toInt()]!!.knobs.filter { it.type == "float" && it.max > it.min }) {
                n++
                for (v in listOf(k.min, k.default.coerceIn(k.min, k.max), k.max)) {
                    val read = Units.read(k, v)
                    assertTrue("$id ${k.name}: $read", read.text.isNotBlank() && read.text.length <= 8 && read.unit.length <= 6)
                    val back = Units.fromTyped(k, Units.toTyped(k, v).toFloat())
                    assertTrue("$id ${k.name}: $v typed ${Units.toTyped(k, v)} is $back", abs(back - v) <= (k.max - k.min) * 0.006f)
                }
            }
        }
        assertTrue("$n", n > 5000)
    }

    /** A value with no range known moves from where it is, by a part of itself. */
    @Test fun aValueOfNoKnownRangeIsSteppedFromWhereItIs() {
        assertEquals("300", Units.plain(300f)); assertEquals("0.025", Units.plain(0.025f)); assertEquals("0", Units.plain(0f))
        assertEquals("-12.5", Units.plain(-12.5f)); assertEquals("1235", Units.plain(1234.6f))
        assertEquals(315f, Units.nudged(300f, true)); assertEquals(285f, Units.nudged(300f, false))
        assertEquals(0.525f, Units.nudged(0.5f, true)); assertEquals(0.01f, Units.nudged(0f, true)); assertEquals(-0.01f, Units.nudged(0f, false))
        assertEquals(-57f, Units.nudged(-60f, true))
    }
}
