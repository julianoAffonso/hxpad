package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import br.app.hxpad.Assistant
import br.app.hxpad.AssistantDialog
import br.app.hxpad.ClaudeSetup
import br.app.hxpad.R
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The short ways in of the assistant's window: "Install in Claude" and the command for Claude Code. Claude is never opened here. */
class AssistantConnectTest {
    private val app = testApp()
    private val assistant = Assistant(app.kept("assistant-connect"), { _, _ -> throw AssertionError() }, listOf(0))
    private var scene: Drawn? = null
    private var clock = 0L
    private var copied = ""
    private val opened = ArrayList<File>()
    private val pages = ArrayList<String>()
    private var takes = true

    @After fun end() { assistant.close(); scene?.close() }

    private fun extension() = File(Context.home, "came.mcpb").apply { writeText("the extension") }
    private fun install(file: File?) = ClaudeInstall(app, file, { opened += it; takes }, { pages += it })

    @Suppress("DEPRECATION")
    private fun show(claude: ClaudeSetup, scale: Float = 1f) {
        val clipboard = object : ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) { copied = annotatedString.text }
            override fun getText() = AnnotatedString(copied)
        }
        scene = Drawn((700 * scale).toInt(), (900 * scale).toInt(), Density(scale)) {
            MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app, LocalClipboardManager provides clipboard) { Surface { AssistantDialog(assistant, claude) {} } } }
        }
        settle()
    }

    private fun settle() { repeat(30) { clock += 16_000_000L; scene!!.render(clock); Thread.sleep(5) } }
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
    private fun texts() = scene!!.looked { o -> o.flatMap { all(it.unmergedRootSemanticsNode) }.flatMap { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } } }
    private fun said(id: Int) = app.getString(id) in texts()
    private fun press(id: Int) {
        val words = app.getString(id)
        scene!!.looked { o -> o.flatMap { all(it.rootSemanticsNode) }.first { n -> SemanticsActions.OnClick in n.config && all(n).any { c -> c.config.getOrNull(SemanticsProperties.Text)?.any { it.text == words } == true } }
            .config[SemanticsActions.OnClick].action!!.invoke() }
        settle()
    }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); settle() } }

    @Test fun `one click turns the permission on and hands Claude a copy from HXpad's own folder`() {
        val came = extension()
        show(install(came))
        assertFalse(assistant.state.value.on)
        assertFalse(said(R.string.assistant_next))
        press(R.string.assistant_install)
        until("the next step") { said(R.string.assistant_next) }
        assertTrue(assistant.state.value.on)
        val copy = opened.single()
        assertEquals(File(Context.home, "claude/hxpad.mcpb"), copy)
        assertEquals("the extension", copy.readText())
        assertTrue("no program is let in by this: the code is still asked for", assistant.state.value.programs.isEmpty())
        assertFalse(said(R.string.assistant_get_claude))
    }

    @Test fun `with nothing to take the file, it says so and offers Claude's page`() {
        takes = false
        show(install(extension()))
        press(R.string.assistant_install)
        until("told") { said(R.string.assistant_no_claude) }
        assertFalse(said(R.string.assistant_next))
        press(R.string.assistant_get_claude)
        assertEquals(listOf("https://claude.com/download"), pages)
    }

    @Test fun `a build without the extension has no button to install, and still the command`() {
        show(install(File(Context.home, "none.mcpb")))
        assertFalse(said(R.string.assistant_install))
        press(R.string.assistant_code_copy)
        assertEquals("claude mcp add --scope user hxpad -- npx -y hxpad-mcp", copied)
        assertTrue(said(R.string.assistant_code_next))
        assertTrue(opened.isEmpty())
        assertFalse("copying a command turns nothing on", assistant.state.value.on)
    }

    /** the window as a person sees it, in the language of -PpicturesLanguage */
    @Test fun picture() {
        show(install(extension()), scale = 2f)
        press(R.string.assistant_install)
        until("the next step") { said(R.string.assistant_next) }
        val language = if (Resources.portuguese) "pt-BR" else "en"
        File(System.getProperty("pictures.dir"), "connect").apply { mkdirs() }.resolve("assistant_connect_$language.png")
            .writeBytes(scene!!.render(clock + 1_000_000_000L).encodeToData()!!.bytes)
    }
}
