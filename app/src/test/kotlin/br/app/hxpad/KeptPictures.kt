package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The kept copies' screen at the sizes it is used at: all of its buttons in sight, and the window that puts one back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pt-rBR-w961dp-h528dp-land-xhdpi", application = android.app.Application::class)
class KeptPictures {
    @get:Rule val compose = createComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private fun say(id: Int) = app.getString(id)

    private fun screen(size: String) {
        val model = HxViewModel(app)
        Demo.copies(model.kept)
        model.kept.beginGroup()
        for (n in 0..2) model.kept.write(Kept.PRESET, n, "Antes $n", "hxp", byteArrayOf(n.toByte()))
        model.kept.group = null
        val st = UiState(link = Link.Connected, preset = 0, names = List(126) { if (it == 12) "Rock Lead" else "New Preset" })
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { KeptScreen(st, model) {} } } } }
        // the screen reads the folder off the main thread
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Clean Verb").fetchSemanticsNodes().isNotEmpty() }
        for (text in listOf(say(R.string.kept_delete_all), say(R.string.kept_group), "Clean Verb", "Cab 4x12")) compose.onNodeWithText(text).assertIsDisplayed()
        // every copy's row says that it can be put back: the three loose ones here
        compose.onAllNodesWithText(say(R.string.kept_put_back)).assertCountEquals(3)
        captureScreenRoboImage("$dir/kept-$size.png")
        compose.onNodeWithText("Clean Verb").performClick()
        compose.waitForIdle()
        compose.onNode(hasText(say(R.string.kept_put_back)) and hasAnyAncestor(isDialog())).assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText(say(R.string.cancel)).assertIsDisplayed()
        captureScreenRoboImage("$dir/kept-back-$size.png")
    }

    @Test fun tabletLying() = screen("tablet-lying")
    @Config(qualifiers = "pt-rBR-w528dp-h961dp-port-xhdpi") @Test fun tabletStanding() = screen("tablet-standing")
    @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") @Test fun phone() = screen("phone")
    @Config(qualifiers = "pt-rBR-w640dp-h360dp-land-xhdpi") @Test fun phoneLying() = screen("phone-lying")
}
