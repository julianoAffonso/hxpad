package br.app.hxpad

import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The blocks of issue #7, as a build of HXtra that does not say what it has sends them, against the catalogs the app ships:
 * upstream `next` with Distortion Mix, the Metronome, Hold Sustain, and a fork's Noise Gate, which has Input Sidechain and
 * then one knob more (Adapt, a float 0..1) after the gate's own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OtherBuildTest {
    private val app = RuntimeEnvironment.getApplication()
    private val stock = Catalog.load(app, Catalog.STOCK)
    private val custom = Catalog.load(app, Catalog.CUSTOM)
    private val catalog = stock.on(Firmware(Firmware.Kind.HXTRA_UNTOLD), custom)
    private fun id(symbol: String) = catalog.id(symbol)!!
    private fun values(of: Catalog, id: Int) = of[id]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }

    @Test fun `the fork's Noise Gate keeps its four names and the fifth value is numbered`() {
        val gate = id("HD2_GateNoiseGateMono")
        val sent = values(custom, gate) + Mp.F32(0.3f)
        val knobs = catalog.knobs(gate, 1, sent)
        assertEquals(listOf("Threshold", "Decay", "Level", "InputSidechain", ""), knobs.map { it.id })
        assertTrue(knobs.last().unknown)
    }

    @Test fun `a mono distortion with Distortion Mix has every name`() {
        val drive = id("HD2_DistCompulsiveDriveMono")
        val knobs = catalog.knobs(drive, 1, values(custom, drive))
        assertEquals(listOf("Frequency", "Mode", "Mix"), knobs.takeLast(3).map { it.id })
        assertTrue(knobs.none { it.unknown })
        // and the same model on a build without it: Line 6's own names, nothing more
        assertEquals(stock[drive]!!.knobs.map { it.id }, catalog.knobs(drive, 1, values(stock, drive)).map { it.id })
    }

    @Test fun `the Metronome and Hold Sustain have their names`() {
        assertEquals("Metronome", catalog.named(181)?.name)
        assertEquals("Hold Sustain", catalog.named(382)?.name)
        assertTrue(catalog.knobs(382, 1, values(custom, 382)).none { it.unknown })
        assertTrue(catalog.knobs(181, 1, values(custom, 181)).none { it.unknown })
    }
}
