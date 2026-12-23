package br.app.hxpad

import android.content.res.Configuration
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * The unit's texts follow the language the reader changes to while the app is alive: the view model, which outlives the
 * screen, is told by the application, and what is on the screen is written again.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1280dp-h800dp-mdpi", application = android.app.Application::class)
class LabelsLanguageTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun configuration(tag: String) = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }

    @Test fun aViewModelMadeInEnglishAnswersInPortugueseOnceTheLanguageChanges() {
        val model = HxViewModel(app)
        assertEquals("en", model.labels.language)
        assertEquals("Snapshot up", model.labels("SnpshtUp"))
        // what the system does on a change of language, before it makes the screens again
        app.onConfigurationChanged(configuration("pt-BR"))
        assertEquals("pt", model.labels.language)
        assertEquals("Snapshot acima", model.labels("SnpshtUp"))
        // a language the file has no section for is answered in the base
        app.onConfigurationChanged(configuration("de-DE"))
        assertEquals("Snapshot up", model.labels("SnpshtUp"))
        // and back
        app.onConfigurationChanged(configuration("pt-PT"))
        assertEquals("Snapshot acima", model.labels("SnpshtUp"))
    }

    @Test fun aTextOnTheScreenIsWrittenAgainInTheNewLanguage() {
        val labels = Labels.load(app)
        compose.setContent { Text(labels("SnpshtUp")) }
        compose.onNodeWithText("Snapshot up").assertExists()
        labels.use(configuration("pt-BR"))
        compose.waitForIdle()
        compose.onNodeWithText("Snapshot acima").assertExists()
    }

    @Test fun aTextWithNoEntryStaysAsTheUnitHasIt() {
        val labels = Labels.load(app)
        labels.use(configuration("pt-BR"))
        assertEquals("Scream 808", labels("Scream 808"))
    }

    @Config(qualifiers = "pt-rBR-w1280dp-h800dp-mdpi")
    @Test fun aViewModelMadeInPortugueseStartsInPortuguese() = assertEquals("Snapshot acima", HxViewModel(app).labels("SnpshtUp"))
}
