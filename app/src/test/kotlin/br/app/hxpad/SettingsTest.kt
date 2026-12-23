package br.app.hxpad

import br.app.hxpad.core.Mp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What a Global Setting's control hands the unit: the value in the type the unit gave, and a catalog that lets it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SettingsTest {
    /** Line 6's settings and a customised firmware's: each catalog must hold by itself. */
    private val both = listOf(Settings.STOCK, Settings.CUSTOM).map { Settings.load(RuntimeEnvironment.getApplication(), it) }

    @Test fun aChoiceGoesBackInTheTypeAndWidthTheUnitGave() {
        assertEquals(Mp.Bool(true), typed(Mp.Bool(false), 1))
        assertEquals(Mp.Bool(false), typed(Mp.Bool(true), 0))
        assertEquals(Mp.Int(3, 0xcc), typed(Mp.Int(1, 0xcc), 3))
        assertEquals(Mp.Int(0), typed(Mp.Int(5), 0))
    }

    @Test fun aValueIsReadAsTheNumberItsTextsAreListedBy() {
        assertEquals(1, number(Mp.Bool(true)))
        assertEquals(0, number(Mp.Bool(false)))
        assertEquals(7, number(Mp.Int(7, 0xcd)))
        assertNull(number(Mp.F32(1f)))
        assertNull(number(null))
    }

    @Test fun theCatalogIsThereAndEverySettingHasOneLine() {
        assertTrue("both settings catalogs are in the app, the customised one with more", both[0].size > 30 && both[1].size > both[0].size)
        for (defs in both) assertEquals("a setting listed twice would be written twice", defs.size, defs.map { it.id }.toSet().size)
        for (defs in both) assertTrue(defs.all { it.page.isNotEmpty() && it.name.isNotEmpty() })
    }

    /** `typed` takes a bool or a whole number: a setting picked from a list of texts must never be one the unit holds as a float. */
    @Test fun aSettingPickedFromTextsIsNeverAFloat() = both.forEach { defs ->
        val picked = defs.filter { it.options.isNotEmpty() }
        assertTrue(picked.isNotEmpty())
        assertEquals(emptyList<String>(), picked.filter { it.type !in setOf("bool", "enum", "int") }.map { "${it.id} ${it.name}: ${it.type}" })
        // and a setting of two states or of several has its texts: without them it would be a knob with nothing to turn to
        assertEquals(emptyList<String>(), defs.filter { it.type in setOf("bool", "enum") && it.options.isEmpty() }.map { "${it.id} ${it.name}" })
    }

    @Test fun aNumberWithNoTextsIsAKnob() = both.forEach { defs ->
        val bpm = defs.first { it.id == 15 }
        assertTrue(isKnob(bpm, Mp.F32(120f)))
        val picked = defs.first { it.options.isNotEmpty() }
        assertTrue(!isKnob(picked, Mp.Int(0)))
    }

    /** The VOLUME knob's level and the running tempo are not menu settings: a page must not offer them as one. */
    @Test fun whatTheUnitKeepsOutsideItsMenuIsOnNoPage() = both.forEach { defs ->
        assertTrue(defs.none { it.id == 157 || it.id == 16 })
    }
}
