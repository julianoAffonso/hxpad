package br.app.hxpad

import android.Manifest
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The first opening's word about the microphone: said once, with its reason, and Android asked only by who goes on. */
@RunWith(RobolectricTestRunner::class)
class MicrophoneTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var opening by mutableIntStateOf(0)
    private var asked = 0
    private fun open() = compose.setContent { key(opening) { FirstMicrophone { asked++ } } }
    private fun again() { opening++; compose.waitForIdle() }
    private fun node(id: Int) = compose.onNodeWithText(app.getString(id))

    @Test fun `Android is asked after the reason was read, and it is not said twice`() {
        open(); node(R.string.mic_text).assertExists(); assertEquals("not before", 0, asked)
        node(R.string.mic_go).performClick(); assertEquals(1, asked)
        again(); node(R.string.mic_title).assertDoesNotExist(); assertEquals(1, asked)
    }

    @Test fun `not now is an answer`() {
        open(); node(R.string.mic_later).performClick(); assertEquals(0, asked)
        again(); node(R.string.mic_title).assertDoesNotExist()
    }

    @Test fun `with the microphone allowed there is nothing to say`() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        open(); node(R.string.mic_title).assertDoesNotExist()
    }
}
