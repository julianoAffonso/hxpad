package br.app.hxpad

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A block waits to be pasted and a free cell is tapped: the question's choices are about that cell. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-mdpi", application = Application::class)
class PasteTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = RuntimeEnvironment.getApplication()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\")"); Thread.sleep(10) }
    }

    @Test fun `another block is browsed for the free cell that was tapped`() {
        unit.models[FakeUnit.PAN] = listOf(Mp.F32(0.5f))
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
        vm.selectPreset(20); until("the empty preset") { st.preset == 20 && st.blocks.isEmpty() && !st.busy }
        vm.setModel(1, FakeUnit.PAN); until("a block") { st.blocks.any { it.cell == 1 } && !st.busy }
        vm.copyBlock(1); until("copied") { vm.clip.value != null }
        var browsed: Int? = null
        compose.setContent { val s by vm.state.collectAsState(); Editor(s, vm, {}, { browsed = it }, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) }
        compose.onAllNodesWithText("+").onFirst().performClick()
        compose.onNodeWithText(app.getString(R.string.block_paste_other)).performClick()
        compose.waitForIdle()
        assertEquals("the cell beside the block", 2, browsed)
        assertNull("the copy is let go", vm.clip.value)
        vm.setModel(browsed!!, FakeUnit.PAN); until("the other block there") { st.blocks.any { it.cell == 2 } }
        assertEquals("", st.message)
    }
}
