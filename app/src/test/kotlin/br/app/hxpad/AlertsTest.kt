@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.app.hxpad.core.BuildInfo
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The app's messages: how a text is taken apart, that none comes out crooked in any language, and what each looks like. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pt-rBR-w1280dp-h800dp-mdpi", application = android.app.Application::class)
class AlertsTest {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val app get() = RuntimeEnvironment.getApplication()

    private fun shoot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { content() } } }
        compose.waitForIdle()
        captureScreenRoboImage(File(dir, "$name.png"))
    }

    @Test fun `a message is taken apart by its marks`() {
        val s = Said.of("! Not done\n\nBecause.\n\nOff:\n• one\n• two\n\n→ Do this.")
        assertEquals(Tone.PROBLEM, s.tone)
        assertEquals("Not done", s.title)
        assertEquals(listOf(Said.Kind.TEXT to "Because.", Said.Kind.HEAD to "Off:", Said.Kind.ITEM to "one", Said.Kind.ITEM to "two", Said.Kind.TODO to "Do this."), s.lines.map { it.kind to it.text })
        assertEquals(listOf(true, true, false, false, true), s.lines.map { it.first })
    }

    @Test fun `a bare reason has no title and opens with a capital`() {
        val s = Said.of("it did not answer in time")
        assertEquals("", s.title)
        assertEquals("It did not answer in time", s.lines.single().text)
    }

    @Test fun `a message inside another keeps its title as a heading`() {
        val s = Said.of(app.getString(R.string.file_failed, app.getString(R.string.not_applied)))
        assertEquals("Não deu certo", s.title)
        assertEquals(Said.Kind.HEAD to "O HX Stomp não aceitou esta mudança", s.lines.first().let { it.kind to it.text })
        assertTrue(s.lines.none { it.text.startsWith("!") || it.text.startsWith("→") })
    }

    @Test fun `every marked text has a title of one line, in both languages`() {
        val dirs = listOf("values", "values-pt-rBR").map { File("src/main/res/$it/strings.xml") }
        for (f in dirs) for (m in Regex("<string name=\"([a-z_0-9]+)\">([!✓] .*?)</string>").findAll(f.readText())) {
            val title = m.groupValues[2].substringBefore("\\n\\n")
            assertTrue("${f.parentFile.name} ${m.groupValues[1]}: $title", title.length <= 60 && !title.endsWith(".") && "\\n" !in title)
        }
    }

    @Test fun `the card closes by its cross`() {
        var closed = false
        shoot("alert-card-tablet") { MessageOver(app.getString(R.string.not_applied)) { closed = true } }
        compose.onNodeWithText("O que fazer").assertExists()
        compose.onNodeWithContentDescription("Fechar este aviso").performClick()
        assertTrue(closed)
    }

    @Test @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") fun `the card on a phone`() = shoot("alert-card-phone") { MessageOver(app.getString(R.string.not_applied)) {} }
    @Test @Config(qualifiers = "pt-rBR-w640dp-h360dp-xhdpi") fun `the card on a phone lying down`() = shoot("alert-card-phone-lying") { MessageOver(app.getString(R.string.not_applied)) {} }
    @Test fun `a bare reason on a card`() = shoot("alert-card-bare") { MessageOver(app.getString(R.string.why_silent)) {} }
    @Test fun `a restore that ended well`() = shoot("notice-done") { NoticeDialog(app.getString(R.string.restore_done, 12, 114, 3, 160, 2, 5)) {} }
    @Test @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") fun `an unknown firmware on a phone`() = shoot("notice-firmware-phone") { NoticeDialog(app.getString(R.string.firmware_unknown, "3.82.0", "P33")) {} }
    @Test fun `asked before a restore`() = shoot("restore-all") { RestoreAllDialog(126, true, {}, {}) }
    @Config(qualifiers = "en-w360dp-h740dp") @Test fun `good news in a line or two pass, the rest waits to be read`() {
        for (s in listOf(R.string.import_done, R.string.setlist_done, R.string.default_saved, R.string.undone_unit, R.string.backup_done, R.string.export_done, R.string.ir_exported, R.string.irs_imported))
            assertTrue(app.resources.getResourceEntryName(s), Said.of(app.getString(s, 3)).passing != null)
        assertEquals("Preset loaded from the file. Save it to keep it on the HX Stomp.", Said.of(app.getString(R.string.import_done)).passing)
        for (s in listOf(R.string.preset_changed, R.string.not_connected, R.string.backup_done_but)) assertEquals(app.resources.getResourceEntryName(s), null, Said.of(app.getString(s, 3)).passing)
        assertEquals("a restore's account", null, Said.of(app.getString(R.string.restore_done, 1, 2, 3, 4, 5, 6)).passing)
        assertEquals("some did not come", null, Said.of(app.getString(R.string.irs_imported, 3) + "\n\n• x.wav").passing)
        assertEquals(null, Said.of("").passing)
    }

    @Test fun `about`() = shoot("about-tablet") { About(firmware = BuildInfo(1, listOf("dsp_meter", "edit_keep", "fx_gate", "gate_sidechain", "io_meter", "long_press", "more_blocks", "real_names"), 2, emptyMap()), onClose = {}, bridge = "192.168.0.10") }
}
