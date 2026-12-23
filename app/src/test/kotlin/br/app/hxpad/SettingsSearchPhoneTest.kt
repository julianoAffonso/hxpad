@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import br.app.hxpad.core.Mp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The search of the Global Settings on a phone standing: a key on the title's line opens the field over the title, what is
 * found is drawn as on a tablet, and the way out (the field's own "‹", or a tap on a page) brings the page back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class SettingsSearchPhoneTest {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()) }

    private fun state() = UiState(link = Link.Connected, writesOwnSettings = true,
        settings = model.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options[d.options.size / 2].first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(((d.min ?: 0f) + (d.max ?: 1f)) / 2); else -> Mp.Int((d.min ?: 0f).toLong()) } })

    private fun open() = compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { SettingsScreen(state(), model, {}) } } } }
    private fun on(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun search(name: String, hint: String, title: String, query: String, found: String, gone: String, close: String) {
        open()
        compose.onRoot().captureRoboImage("$dir/$name-closed.png")
        assertTrue("the title is there, and no field yet", on("‹  $title") && compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription(hint).performClick()
        compose.waitForIdle()
        // the field has taken the title's place, ready to be typed in
        assertTrue("the title gave its place", !on("‹  $title"))
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onRoot().captureRoboImage("$dir/$name-open.png")
        compose.onNode(hasSetTextAction()).performTextInput(query)
        compose.waitForIdle()
        assertTrue("$found is found", on(found))
        assertTrue("$gone is not", !on(gone))
        compose.onRoot().captureRoboImage("$dir/$name.png")
        // out of the search: the title and the page are back
        compose.onNodeWithContentDescription(close).performClick()
        compose.waitForIdle()
        assertTrue("the title is back", on("‹  $title"))
        assertTrue("and the field is gone", compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test fun english() = search("settings-search-phone-standing", "Search settings", "Global Settings", "midi", "MIDI Thru", "Bypass Type", "Close the search")
    @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi")
    @Test fun portuguese() = search("settings-search-phone-standing-pt", "Buscar configuração", "Configurações globais", "nivel", "Nível de entrada", "Tipo de bypass", "Fechar a busca")

    /** Nothing found says so; a tap on a page ends the search and opens that page. */
    @Test fun aPageEndsTheSearch() {
        open()
        compose.onNodeWithContentDescription("Search settings").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("zzzz")
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("zzzz", substring = true)).fetchSemanticsNodes().size >= 2)      // the field and the line that says nothing has it
        compose.onRoot().captureRoboImage("$dir/settings-search-phone-standing-none.png")
        // the second page of the line, whichever it is: in sight at this width
        val second = model.settingDefs.map { it.page }.distinct()[1]
        compose.onNodeWithContentDescription(second).performClick()
        compose.waitForIdle()
        assertTrue("the title is back", on("‹  Global Settings"))
        assertTrue("with that page's first setting", on(model.settingDefs.first { it.page == second }.name) || compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(model.settingDefs.first { it.page == second }.name)).fetchSemanticsNodes().isNotEmpty())
    }
}
