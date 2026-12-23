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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Command Center's drawing with a command in every one of the preset's thirteen places, the busiest it gets: at rest,
 * with a place open, and with a finger on a place.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-mdpi", application = android.app.Application::class)
class CommandCenterBusyTest {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()).also { it.use(HXTRA) } }

    private fun pick(id: Int, text: String) = id to Mp.Int(model.settingDefs.first { it.id == id }.options.first { it.second == text }.first.toLong())

    /** Every place with a command, of every kind its slot may hold; MIDI over USB on; the footswitches as a customised firmware has them. */
    private fun busy(): UiState {
        val values = mapOf(0 to (18 to listOf(1, 64, 127, 0)), 1 to (19 to listOf(0, 1, 2, 12, 0)), 2 to (20 to listOf(1, 0)), 3 to (13 to listOf(1, 0, 0, 5, 0)), 4 to (17 to listOf(1, 0)), 5 to (18 to listOf(2, 7, 100, 0)),
            6 to (1 to listOf(1, 20, 127)), 7 to (2 to listOf(16, 80, 0, 127, 1)), 8 to (4 to listOf(0, 1, 0, 99)), 9 to (14 to listOf(5)), 10 to (5 to listOf(1, 60, 100, 1)), 11 to (3 to listOf(0, 11, 0, 127)), 12 to (3 to listOf(2, 7, 0, 100)))
        val settings = model.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options[d.options.size / 2].first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(((d.min ?: 0f) + (d.max ?: 1f)) / 2); else -> Mp.Int((d.min ?: 0f).toLong()) } }
        return UiState(link = Link.Connected, runs = HXTRA, preset = 12, name = "Sweet Child Lead", writesOwnSettings = true,
            settings = settings + mapOf(pick(210, "PresetDn"), pick(211, "FS6"), pick(212, "FS4"), pick(213, "Off"), pick(214, "FS7"), pick(218, "Stomp 6"), pick(219, "Bank Up"), pick(220, "Stomp 8"),
                pick(221, "Stomp 9"), pick(222, "Stomp 10"), pick(97, "TAP/Tunr"), pick(98, "Stomp 4"), pick(99, "Stomp 5"), pick(95, "FS4"), pick(96, "EXP 2"), pick(252, "0.7 s"), 11 to Mp.Bool(true)),
            commands = List(13) { Preset.Command(it, values.getValue(it).first, values.getValue(it).second) })
    }

    @Composable private fun Shown(start: Int = -1) = MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { CommandCenter(busy(), model.labels, model.settingDefs, emptyList(), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }), {}, start) } }
    }

    private fun shots(size: String) {
        var start by androidx.compose.runtime.mutableStateOf(-1)
        compose.setContent { androidx.compose.runtime.key(start) { Shown(start) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$dir/command-center-busy-$size.png")
        // a finger down on a place, not yet lifted
        val place = compose.onNodeWithContentDescription("Instant 3", substring = true)
        place.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$dir/command-center-busy-$size-finger.png")
        place.performTouchInput { cancel() }
        // a place open: a lightning slot that goes out by MIDI, then a footswitch the unit obeys itself
        for ((slot, name) in listOf(1 to "instant", 9 to "footswitch")) {
            start = slot
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$dir/command-center-busy-$size-open-$name.png")
        }
    }
    /** The jacks in use are ringed at rest; the place in focus lights its own jacks in its command's colour, over those. */
    @Test fun theJacksOfThePlaceInFocusAreLit() {
        val grey = Color.Gray
        val commands = busy().commands
        assertEquals(mapOf(Jack.MIDI_OUT to grey, Jack.USB to grey, Jack.EXP to grey), jackLights(commands, false, -1, grey))
        // an MMC from a lightning slot: out by MIDI, and by USB too only where the unit sends its MIDI there
        assertEquals(mapOf(Jack.MIDI_OUT to Commands.colour(20), Jack.USB to grey, Jack.EXP to grey), jackLights(commands, false, 2, grey))
        assertEquals(mapOf(Jack.MIDI_OUT to Commands.colour(20), Jack.USB to Commands.colour(20), Jack.EXP to grey), jackLights(commands, true, 2, grey))
        // a keystroke leaves by USB; what the unit obeys itself lights no jack of its own
        assertEquals(Commands.colour(13), jackLights(commands, false, 3, grey)[Jack.USB])
        assertEquals(jackLights(commands, false, -1, grey), jackLights(commands, false, 9, grey))
        // a preset with no command lights nothing, whatever is in focus
        assertEquals(emptyMap<Jack, Color>(), jackLights(List(13) { Preset.Command(it, 0, emptyList()) }, true, 4, grey))
        assertEquals(listOf(Jack.MIDI_OUT), jacksOf(1, null))
    }

    @Test fun tablet() = shots("tablet")
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun tabletStanding() = shots("tablet-standing")
}
