package br.app.hxpad

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the install screen tells the app of an install that went to its end: once, however often the screen is opened after it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class InstallOnceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the names of an installed file are asked for once`() {
        val model = InstallModel(RuntimeEnvironment.getApplication())
        // an install at its end, which only a unit gives: put where the model keeps it
        @Suppress("UNCHECKED_CAST")
        val state = InstallModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(model) as MutableStateFlow<InstallState>
        val uri = Uri.parse("content://test/mine.hxf")
        val open = mutableStateOf(true)
        val told = ArrayList<Uri>()
        compose.setContent { if (open.value) InstallScreen(null, {}, {}, {}, model) { told += it } }
        compose.waitForIdle(); assertEquals(0, told.size)
        state.value = InstallState(file = uri to "mine.hxf", step = 4, end = InstallEnd.Installed)
        compose.waitForIdle(); assertEquals(listOf(uri), told)
        for (i in 0 until 2) { open.value = !open.value; compose.waitForIdle() }
        assertEquals("the screen opened again", listOf(uri), told)
    }
}
