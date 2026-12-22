@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import br.app.hxpad.core.Mp
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A knob that is a choice shows the names of its values, as the firmware has them and the catalog carries them: in the
 * catalog the app ships, on the knob, on the two keys of a choice of two, and in the list a choice is picked from.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class ChoiceNamesTest {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val catalog by lazy { Catalog.load(RuntimeEnvironment.getApplication()) }
    private fun model(symbol: String) = catalog[catalog.id(symbol)!!]!!

    @Test fun theCatalogNamesAChoicesValues() {
        val fuzz = model("HD2_DistWringerFuzzMono").knobs.first { it.id == "FuzzType" }
        assertEquals(mapOf(0 to "Fuzz 1", 1 to "Fuzz 2"), fuzz.labels)
        assertEquals("Fuzz Type", fuzz.name)
        // an on/off whose states are two names, and one that is just off and on
        val speed = model("HD2_MM4RotaryDrum").knobs.first { it.id == "Speed" }
        assertEquals(mapOf(0 to "Slow", 1 to "Fast"), speed.labels)
        assertTrue(speed.named)
        assertFalse(Catalog.Knob("Gate", "bool", 0f, 1f, "", labels = mapOf(0 to "Off", 1 to "On")).named)
        // a number has no names
        assertTrue(model("HD2_DistWringerFuzzMono").knobs.first { it.type == "float" }.labels.isEmpty())
    }

    /** Every knob the firmware calls a list of whole numbers has a name for each value it can take. */
    @Test fun everyListHasEveryValueNamed() {
        var lists = 0
        for ((_, models) in catalog.browser) for ((_, m) in models) for (k in m.knobs) {
            if (k.type != "int" || !k.display.equals("list", true)) continue
            lists++
            for (v in k.min.toLong()..k.max.toLong()) assertTrue("${m.name} ${k.name} $v", !k.label(v).isNullOrEmpty())
        }
        assertTrue("there are lists: $lists", lists > 400)
    }

    @Test fun aLongNameIsBrokenInTwoInTheRing() {
        assertEquals("Sine" to 0.25f, ringText("Sine"))
        assertEquals("Saw Up" to 0.18f, ringText("Saw Up"))
        assertEquals("Melodic\nMinor", ringText("Melodic Minor").first)
        assertEquals("47 Cond\nFET", ringText("47 Cond FET").first)
        assertEquals("Distortion", ringText("Distortion").first)
        assertTrue(ringText("Distortion").second < 0.18f)
    }

    @Test fun aChoiceShowsItsNameAndIsPickedFromItsList() {
        var values by mutableStateOf(PREVIEW_VALUES)
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Knobs("Cali 400 Ch1", true, values, PREVIEW_KNOBS, {}, { i, v -> values = values.toMutableList().also { it[i] = v } }, tint = colour("amp")) }
            }
        }
        val voice = compose.onNodeWithContentDescription("Voice")
        assertEquals("Melodic Minor", voice.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        // a choice of two: both names in sight, a tap takes the other
        compose.onNodeWithText("Fuzz 2").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Mp.Int(1), values[12])
        compose.onNodeWithText("Fuzz 1").performClick()
        compose.waitForIdle()
        assertEquals(Mp.Int(0), values[12])
        compose.onRoot().captureRoboImage("$dir/choice-names-phone-standing.png")
        // held, a choice opens the list of its names
        voice.performScrollTo().performTouchInput { longClick() }
        compose.waitForIdle()
        for (name in listOf("Sine", "Triangle", "Melodic Minor", "Saw Up", "Distortion")) assertTrue(name, compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty())
        captureScreenRoboImage("$dir/choice-list-phone-standing.png")
        compose.onNodeWithText("Saw Up").performClick()
        compose.waitForIdle()
        assertEquals(Mp.Int(3), values[10])
    }
}
