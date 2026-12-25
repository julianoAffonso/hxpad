@file:OptIn(androidx.compose.runtime.InternalComposeTracingApi::class)

package br.app.hxpad

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import br.app.hxpad.core.Preset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What changes many times a second makes again only its own small part of the screen; and what a screen made again keeps. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class RecompositionTest {
    @get:Rule val compose = createComposeRule()
    private val model = HxViewModel(RuntimeEnvironment.getApplication())

    /** the functions of this app made or made again since the last look, by name, as the compiler marks them */
    private val made = java.util.concurrent.CopyOnWriteArrayList<String>()
    init {
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = true
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) { if (info.startsWith("br.app.hxpad.")) made += info.removePrefix("br.app.hxpad.").substringBefore(" (") }
            override fun traceEventEnd() {}
        })
    }
    @After fun end() { Composer.setTracer(null) }

    private fun preset(): UiState {
        val id = model.catalog.browser.first { it.first == "delay" }.second.first().first
        return UiState(link = Link.Connected, preset = 12, name = "Lead", names = List(126) { "Preset $it" }, volume = 0.5f, volumeControls = 1,
            blocks = listOf(Preset.Block(0, 0, id, -1, 0, true, emptyList(), 0)))
    }

    @Test fun `the meters and the measured load do not make the editor again`() {
        val st = preset()
        model.meter.levels.value = Meter.Levels(-20f, -20f); model.load.value = 10
        compose.setContent { MaterialTheme(darkColorScheme()) { Column { Editor(st, model, onPresets = {}, onBrowse = {}, onSettings = {}, onAbout = {}, onMeters = {}, onBackup = {}, onPickFile = {}, onTone = {}) } } }
        compose.waitForIdle()
        assertTrue("the marks are there", "Editor" in made)
        made.clear()
        for (i in 1..20) { model.meter.levels.value = Meter.Levels(-20f - i, -10f - i); model.load.value = 10 + i; compose.waitForIdle() }
        compose.onNodeWithText("30", substring = true).assertExists()
        assertEquals("only the load's own number", setOf("Measured"), made.toSet())
    }

    @Test fun `a block carried by the finger does not make the chain again at every step`() {
        val st = preset()
        val drops = mutableListOf<Pair<Int, Int>>()
        compose.setContent { MaterialTheme(darkColorScheme()) { ChainStrip(st, model.catalog, {}, { _, _ -> }, { from, to -> drops += from to to }, {}) { _, _ -> } } }
        compose.waitForIdle()
        val strip = StripLayout(360f, 1f, false)
        // a carried block asks for every frame (the strip rolls at the window's edges): the clock goes by hand
        compose.mainClock.autoAdvance = false
        fun step() = compose.mainClock.advanceTimeBy(100)
        made.clear()
        compose.onRoot().performTouchInput { down(Offset((strip.left(1) + strip.cellWidth / 2).dp.toPx(), 48.dp.toPx() + (strip.cellHeight / 2).dp.toPx())) }
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().performTouchInput { moveBy(Offset(20f, 0f)) }
        step()
        assertTrue("it was picked up", made.isNotEmpty())
        made.clear()
        repeat(10) { compose.onRoot().performTouchInput { moveBy(Offset(1f, 0f)) }; step() }
        assertEquals("over the same cell nothing is made again", emptyList<String>(), made.toList())
        // the finger was really carrying it, and what is counted does show: over the next cell the chain is made again
        compose.onRoot().performTouchInput { moveBy(Offset(strip.pitch.dp.toPx() - 30f, 0f)) }
        step()
        assertTrue("the next cell lights up", made.isNotEmpty())
        compose.onRoot().performTouchInput { up() }
        step()
        assertEquals(listOf(1 to 2), drops)
    }

    @Test fun `the screen that is open is open again when Android makes the activity anew`() {
        val tester = StateRestorationTester(compose)
        tester.setContent { MaterialTheme(darkColorScheme()) { App(model, {}, {}, {}, {}) } }
        val about = RuntimeEnvironment.getApplication().getString(R.string.about)
        compose.onNodeWithText(about).performClick()
        compose.waitForIdle()
        val retry = RuntimeEnvironment.getApplication().getString(R.string.retry)
        compose.onNodeWithText(retry).assertDoesNotExist()
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(retry).assertDoesNotExist()
    }
}
