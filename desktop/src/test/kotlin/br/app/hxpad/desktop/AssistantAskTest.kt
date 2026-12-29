package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.Ask
import br.app.hxpad.Assistant
import br.app.hxpad.AssistantAsks
import br.app.hxpad.HxViewModel
import br.app.hxpad.R
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import br.app.hxpad.quick
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The windows in which the person says where a tone goes: what they are told of what would be lost, in the app's own language. */
class AssistantAskTest {
    private val app = testApp()
    private val model = HxViewModel(app).quick()
    private val assistant = Assistant(app.kept("assistant-ask"), { _, _ -> throw AssertionError() }, listOf(0)).also { it.set(true) }
    private val scene = Drawn(900, 900, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { AssistantAsks(assistant, model) } } } }
    private var clock = 0L

    @After fun end() { assistant.close(); scene.close(); model.lend() }

    private fun shown(ask: Ask): List<String> {
        val asked = thread { assistant.ask(ask, 20_000) }
        while (assistant.state.value.asks !== ask) Thread.sleep(5)
        repeat(20) { clock += 16_000_000L; scene.render(clock) }
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        val texts = scene.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) }.flatMap { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } } }
        assistant.answer(ask, false); asked.join()
        return texts
    }

    @Test fun `a stored preset's commands are told where it is said what is lost`() {
        val places = List(3) { Ask.Choice(it, "P$it", false) }
        val told = app.getString(R.string.assistant_commands, 2)
        val own = shown(Ask.Save("Claude", 1, "Midi", "New", places, 1, emptyList(), 2, ownAgain = true))
        assertTrue("$own", told in own); assertTrue("and that it is asked again", app.getString(R.string.assistant_asks_again) in own)
        val second = shown(Ask.Replace("Claude", false, 2, "Midi", emptyList(), "New", "/x", 2))
        assertTrue("$second", told in second)
        val none = shown(Ask.Replace("Claude", false, 2, "Midi", listOf("A1 Amp"), "New", "/x"))
        assertFalse("$none", none.any { "Command Center" in it })
    }

    @Test fun `a name cut short is told in the app's language`() {
        val said = shown(Ask.Save("Claude", 1, "Old", "Erupcao do Van H", List(3) { Ask.Choice(it, "", true) }, 2, null, asked = "Erupção do Van Halen"))
        assertTrue("$said", app.getString(R.string.assistant_name_cut, 16, "Erupção do Van Halen", "Erupcao do Van H") in said)
    }
}
