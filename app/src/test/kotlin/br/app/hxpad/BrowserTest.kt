package br.app.hxpad

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The catalogue says the limit the unit refuses at, on every firmware [FirmwaresTest] knows (issue 18: it said 95% on all). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w1280dp-h800dp-mdpi", application = android.app.Application::class)
class BrowserTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the header counts against the firmware's own limit`() {
        val app = RuntimeEnvironment.getApplication()
        val catalog = Catalog.load(app, Catalog.CUSTOM)
        val on = mutableIntStateOf(0)
        compose.setContent { val labels = remember { Labels.load(app) }; val at by on; MaterialTheme { Browser(catalog, labels, 8800, FirmwaresTest.On.entries[at].limit, null, {}, {}) } }
        // written out, not worked out: Line 6's and HXtra's own refuse above 90%, the builds with the real costs above 95%
        for ((i, says) in listOf("90%", "90%", "95%", "95%", "95%").withIndex()) {
            on.intValue = i; compose.waitForIdle()
            compose.onNodeWithText("counted 88% of $says").assertIsDisplayed()
        }
    }
}
