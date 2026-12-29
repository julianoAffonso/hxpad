package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import br.app.hxpad.Assistant
import br.app.hxpad.HxViewModel
import br.app.hxpad.R
import br.app.hxpad.ToneCode
import br.app.hxpad.ToneOpen
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import br.app.hxpad.quick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The TONE3000 code the person can copy and its page they can open. */
class AssistantSettingsAskTest {
    private val app = testApp()
    private val model = HxViewModel(app).quick()
    private val assistant = Assistant(app.kept("assistant-settings-ask"), { _, _ -> throw AssertionError() }, listOf(0)).also { it.set(true) }
    private var scene: Drawn? = null
    private var clock = 0L

    @After fun end() { assistant.close(); scene?.close(); model.lend() }

    private fun draw(what: @Composable () -> Unit) { scene = Drawn(900, 900, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { what() } } } }; frames() }
    private fun frames() = repeat(20) { clock += 16_000_000L; scene!!.render(clock) }
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
    private fun nodes(): List<SemanticsNode> = scene!!.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) } }
    private fun said(n: SemanticsNode) = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
    private fun texts() = nodes().flatMap(::said)

    @Suppress("DEPRECATION")
    @Test fun `the code is copied and its page opened, by buttons`() {
        var copied = ""; val opened = mutableListOf<String>()
        val clip = object : androidx.compose.ui.platform.ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) { copied = annotatedString.text }
            override fun getText(): AnnotatedString? = null
            override fun getClip(): ClipEntry? = null
        }
        draw { CompositionLocalProvider(androidx.compose.ui.platform.LocalClipboardManager provides clip, LocalUriHandler provides object : UriHandler { override fun openUri(uri: String) { opened += uri } }) {
            androidx.compose.foundation.layout.Column { ToneOpen("https://evil.example/activate"); ToneCode("ABCD-1234") } } }
        fun press(text: String) { val at = nodes().first { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && (said(n) + n.children.flatMap(::said)).contains(text) }; scene!!.looked { at.config[SemanticsActions.OnClick].action!!() }; frames() }
        press(app.getString(R.string.tone_open_page)); press(app.getString(R.string.tone_copy_code))
        assertEquals("ABCD-1234", copied)
        assertEquals("a page that is not TONE3000's is not opened", listOf("https://www.tone3000.com/activate"), opened)
        assertTrue(app.getString(R.string.copied, "ABCD-1234") in texts())
    }
}
