@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PHONE = "w360dp-h740dp-xhdpi"
private const val PHONE_SMALL = "w360dp-h640dp-xhdpi"
private const val PHONE_LYING = "w760dp-h360dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-mdpi"

/**
 * The knob, a block's panel and the editor drawn with no device and no unit, at a phone standing, a phone lying down and a
 * tablet: `./gradlew :app:testDebugUnitTest` writes them as pictures (see app/build.gradle.kts for where). The editor's are
 * of a preset made up here from the catalog's own models. With them, what a picture cannot show: that a knob turns under a
 * finger and tells the accessibility services what it is.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TABLET, application = android.app.Application::class)
class Pictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent(content)
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }

    @Test fun knob() = shoot("knob") { PreviewKnobs() }

    @Config(qualifiers = PHONE) @Test fun panelPhone() = shoot("panel-phone-standing") { PreviewPanel() }
    @Config(qualifiers = PHONE) @Test fun panelPhoneLocked() = shoot("panel-phone-standing-locked") { PreviewPanel(locked = true) }
    @Config(qualifiers = PHONE_LYING) @Test fun panelPhoneLying() = shoot("panel-phone-lying") { PreviewPanel() }
    @Test fun panelTablet() = shoot("panel-tablet") { PreviewPanel() }

    /** A preset of the catalog's own models: [first] on the first row, [second] on the second, the block at [selected] open. */
    private fun editor(name: String, first: List<String>, second: List<String> = emptyList(), selected: Int = 0, max: Int = 8) {
        val model = HxViewModel(RuntimeEnvironment.getApplication())
        val ids = model.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        fun block(row: Int, column: Int, what: String): Preset.Block {
            val id = ids.getValue(what)
            val values = model.catalog[id]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
            return Preset.Block(row, column, id, -1, 0, column != 2, values, values.size)
        }
        val st = UiState(link = Link.Connected, preset = 12, name = "Sweet Child Lead", modified = true, dsp = 6140, load = 58, volume = 0.75f, volumeControls = 1,
            names = List(126) { "Preset $it" }, maxBlocks = max, selected = selected,
            blocks = first.mapIndexed { i, n -> block(0, i, n) } + second.mapIndexed { i, n -> block(1, i + 2, n) },
            snapshots = listOf("Clean", "Crunch", "Lead", "Ambient").map { Preset.Snapshot(it, true) }, snapshot = 2,
            split = if (second.isEmpty()) null else Preset.Routing(257, emptyList()), merge = if (second.isEmpty()) null else Preset.Routing(151, emptyList()), splitAt = 3, mergeAt = 7)
        shoot(name) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { Editor(st, model, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}) } }
            }
        }
    }

    private val chain = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate")
    private val full = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate", "Simple Pitch", "Parametric")
    private val under = listOf("Minotaur", "Glitz", "Ducked Delay", "Hall")

    @Config(qualifiers = PHONE) @Test fun editorPhone() = editor("editor-phone-standing", chain, selected = 3)
    @Config(qualifiers = PHONE) @Test fun editorPhoneSixteen() = editor("editor-phone-standing-two-rows", full, under, selected = 13, max = 16)
    @Config(qualifiers = PHONE) @Test fun editorPhoneChain() = editor("editor-phone-standing-chain", chain)
    @Config(qualifiers = PHONE_SMALL) @Test fun editorPhoneSmall() = editor("editor-phone-small-standing", chain, selected = 3)
    @Config(qualifiers = PHONE_LYING) @Test fun editorPhoneLying() = editor("editor-phone-lying", chain, selected = 3)
    @Config(qualifiers = PHONE_LYING) @Test fun editorPhoneLyingChain() = editor("editor-phone-lying-chain", full, under, max = 16)
    @Test fun editorTablet() = editor("editor-tablet", chain, selected = 3)
    @Test fun editorTabletSixteen() = editor("editor-tablet-two-rows", full, under, selected = 5, max = 16)

    /** A drag up turns a knob up and a drag down turns it down; a locked one stays; it is a seek bar to the accessibility services. */
    @Test fun knobTurnsAndTells() {
        var values = PREVIEW_VALUES
        compose.setContent { PreviewPanelOf({ values }, { values = it }) }
        val drive = compose.onNodeWithContentDescription("Drive")
        val range = drive.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertEquals(ProgressBarRangeInfo(0.62f, 0f..1f, 0), range)
        assertEquals("6.2", drive.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        drive.performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, -12f), 16) }; up() }
        compose.waitForIdle()
        val up = (values[0] as Mp.F32).value
        assertTrue("a drag up turned it up: $up", up > 0.62f)
        drive.performTouchInput { down(center); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(0f, 12f), 16) }; up() }
        compose.waitForIdle()
        assertTrue("a drag down turned it down", (values[0] as Mp.F32).value < up)
        // what TalkBack's volume keys and Switch Access do
        drive.performSemanticsAction(SemanticsActions.SetProgress) { it(0.9f) }
        compose.waitForIdle()
        assertEquals(0.9f, (values[0] as Mp.F32).value, 0.0001f)
        // a whole number stops on whole numbers
        val voice = compose.onNodeWithContentDescription("Voice")
        voice.performSemanticsAction(SemanticsActions.SetProgress) { it(3.4f) }
        compose.waitForIdle()
        assertEquals(Mp.Int(3), values[10])
    }
}

@Composable
private fun PreviewPanelOf(values: () -> List<Mp>, onValues: (List<Mp>) -> Unit) {
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(values()) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Knobs("Cali 400 Ch1", true, now, PREVIEW_KNOBS, {}, { i, v -> now = now.toMutableList().also { it[i] = v }; onValues(now) }, tint = colour("amp")) {}
        }
    }
}
