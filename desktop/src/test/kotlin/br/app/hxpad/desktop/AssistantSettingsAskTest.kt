package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.Ask
import br.app.hxpad.Assistant
import br.app.hxpad.AssistantAsks
import br.app.hxpad.Holds
import br.app.hxpad.HxViewModel
import br.app.hxpad.R
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import br.app.hxpad.quick
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the person reads before a setting of the whole unit is changed. */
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

    private fun shown(ask: Ask): List<String> {
        val asked = thread { assistant.ask(ask, 20_000) }
        while (assistant.state.value.asks !== ask) Thread.sleep(5)
        draw { AssistantAsks(assistant, model) }
        return texts().also { assistant.answer(ask, false); asked.join() }
    }

    @Test fun `a hold tells who asks, that it is for all presets, before and after, and who else it reaches`() {
        val l = model.labels
        val t = shown(Ask.Settings("Claude", listOf(Holds.Change(210, 4, "FS1 Hold Function", "Off", "FS6"), Holds.Change(218, 2, "FS6 Function", "Stomp 6", "Bank Up")),
            Ask.Hold(1, "Off", "Bank Up", 6, false, listOf(2), emptyList()), listOf(6)))
        for (line in listOf(app.getString(R.string.assistant_settings, "Claude"), app.getString(R.string.assistant_hold, "FS1", l("Off"), l("Bank Up")),
            app.getString(R.string.hold_shared, "FS2", "FS6"), app.getString(R.string.assistant_settings_others, "FS6"), app.getString(R.string.assistant_deny), app.getString(R.string.hold_apply)))
            assertTrue("$line in $t", line in t)
        assertTrue("$t", t.any { l("FS6 Function") in it && l("Bank Up") in it })
    }

    @Test fun `a folder is told whole, and a file is picked by the person's own press`() {
        val t = shown(Ask.Folder("Claude", "/Users/me/IRs"))
        for (line in listOf(app.getString(R.string.assistant_folder, "Claude"), "/Users/me/IRs", app.getString(R.string.assistant_let_in))) assertTrue("$line in $t", line in t)
        val p = shown(Ask.Pick("Claude", false))
        for (line in listOf(app.getString(R.string.assistant_pick_ir, "Claude"), app.getString(R.string.assistant_pick_go), app.getString(R.string.assistant_deny))) assertTrue("$line in $p", line in p)
    }
}
