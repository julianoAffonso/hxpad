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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one window an assistant puts before the person: who asks to come in, its code, and that the questions after it are in the conversation. */
class AssistantAskTest {
    private val app = testApp()
    private val model = HxViewModel(app).quick()
    private val assistant = Assistant(app.kept("assistant-ask"), { _, _ -> throw AssertionError() }, listOf(0)).also { it.set(true) }
    private val scene = Drawn(900, 900, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { AssistantAsks(assistant, model) } } } }
    private var clock = 0L

    @After fun end() { assistant.close(); scene.close(); model.lend() }

    private fun texts(): List<String> {
        repeat(20) { clock += 16_000_000L; scene.render(clock) }
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) }.flatMap { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } } }
    }

    @Test fun `who asks, the code and how it asks from then on are all there to read`() {
        val ask = Ask.Pair("Claude", "4711")
        assistant.offer(ask)
        val said = texts()
        for (line in listOf(app.getString(R.string.assistant_pair, "Claude"), "4711", app.getString(R.string.assistant_pair_check), app.getString(R.string.assistant_pair_asks),
            app.getString(R.string.assistant_let_in), app.getString(R.string.assistant_deny))) assertTrue("$line in $said", line in said)
        assistant.answer(ask, false)
        assertFalse("answered, it is gone", "4711" in texts())
    }

    @Test fun `what waits for an answer in the conversation covers nothing of the app`() {
        val job = assistant.begin("test", "save", "x") { j -> assistant.ask(j, Ask.Folder("/Users/me/IRs"), 20_000); throw br.app.hxpad.Refused("no") }
        while (job.question == null) Thread.sleep(5)
        assertEquals(emptyList<String>(), texts())
        assistant.set(false); job.done.await()
    }
}
