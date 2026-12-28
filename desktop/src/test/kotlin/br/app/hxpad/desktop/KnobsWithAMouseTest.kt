package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.App
import br.app.hxpad.ErrorReports
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** On a computer the knobs start open, a locked one says that it is, and the lock stays as it was left (issue 31); the reports' switch in About (issue 33). */
class KnobsWithAMouseTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val st get() = model.state.value
    private var scene: Drawn? = null
    private var clock = 0L

    @After fun end() { scene?.close(); model.lend(); ErrorReports.turn(true, app.kept(ErrorReports.KEPT)) }

    private fun draw(times: Int = 30) = repeat(times) { clock += 16_000_000L; scene!!.render(clock) }
    private fun until(done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue("${st.link} ${st.message}", System.currentTimeMillis() < end); draw(2); Thread.sleep(5) } }
    private fun open() {
        scene?.close()
        scene = Drawn(1280, 800, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { App(model, {}, {}, {}, {}) } } } }
        if (st.link != Link.Connected) model.connectDemo()
        until { st.link == Link.Connected && !st.busy && st.names.isNotEmpty() }; draw()
    }
    private fun nodes(): List<SemanticsNode> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene!!.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) } }
    }
    private fun said(n: SemanticsNode) = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
    private fun node(text: String) = nodes().firstOrNull { text in said(it) } ?: throw AssertionError("no '$text' in ${nodes().flatMap { said(it) }}")
    private fun tap(text: String) { val at = node(text).boundsInRoot.center; for (what in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene!!.sendPointerEvent(what, at); draw(2) }; draw() }
    private fun block() { val c = st.blocks.maxBy { it.values.size }.cell; if (st.selected != c) model.select(c); draw() }
    /** A knob dragged up with the mouse's button down; what it says it is at before and after. */
    private fun dragUp(): Pair<Float, Float> {
        fun knob() = nodes().firstOrNull { n -> n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.isNotEmpty() && n.config.getOrElseNullable(SemanticsProperties.ProgressBarRangeInfo) { null }?.let { it.steps == 0 && it.current < it.range.endInclusive } == true }
            ?: throw AssertionError("no knob to turn: " + nodes().mapNotNull { n -> n.config.getOrElseNullable(SemanticsProperties.ProgressBarRangeInfo) { null }?.let { "${said(n)} $it" } })
        val k = knob(); val name = said(k).first(); val at = k.boundsInRoot.center
        val was = k.config[SemanticsProperties.ProgressBarRangeInfo].current
        val held = PointerButtons(isPrimaryPressed = true)
        scene!!.sendPointerEvent(PointerEventType.Move, at); draw(2)
        scene!!.sendPointerEvent(PointerEventType.Press, at, buttons = held, button = PointerButton.Primary); draw(1)
        for (i in 1..8) { scene!!.sendPointerEvent(PointerEventType.Move, at - Offset(0f, 10f * i), buttons = held); draw(1) }
        scene!!.sendPointerEvent(PointerEventType.Release, at - Offset(0f, 80f), buttons = PointerButtons(), button = PointerButton.Primary); draw(); until { !st.busy }; draw()
        return was to nodes().first { name in said(it) && it.config.contains(SemanticsProperties.ProgressBarRangeInfo) }.config[SemanticsProperties.ProgressBarRangeInfo].current
    }

    @Test fun `the knobs are open, a locked one says so, and the lock stays as it was left`() {
        open(); block()
        node(app.getString(R.string.lock_values))
        dragUp().let { (was, now) -> assertNotEquals("the mouse turned it", was, now) }
        assertNull(model.told.value)
        tap(app.getString(R.string.lock_values)); node(app.getString(R.string.unlock_values))
        dragUp().let { (was, now) -> assertEquals("locked, it stays", was, now) }
        assertEquals(app.getString(R.string.values_locked), model.told.value?.second)
        open(); block(); node(app.getString(R.string.unlock_values))
        tap(app.getString(R.string.unlock_values)); open(); draw(); node(app.getString(R.string.lock_values))
    }

    @Test fun `the reports are turned off and on in About`() {
        open(); tap(app.getString(R.string.menu)); tap(app.getString(R.string.about))
        assertTrue(ErrorReports.on.value)
        val end = System.currentTimeMillis() + 5000; val text = app.getString(R.string.reports_on)
        while (node(text).boundsInRoot.let { it.isEmpty || it.bottom > 780f } && System.currentTimeMillis() < end) { scene!!.sendPointerEvent(PointerEventType.Scroll, Offset(640f, 400f), scroll = Offset(0f, 3f), buttons = null); draw(5) }
        // the wheel's last turn is still being rolled, longer on a slow machine (GitHub's Windows, 28/12/2026): tapped only once it rests
        var at = 0; var last = node(text).boundsInRoot
        while (at < 5 && System.currentTimeMillis() < end + 10_000) { draw(5); Thread.sleep(40); val now = node(text).boundsInRoot; if (now == last) at++ else { at = 0; last = now } }
        System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene!!.render(clock).encodeToData()?.let { java.io.File(d, "about-reports.png").writeBytes(it.bytes) } }
        tap(text); assertFalse(ErrorReports.on.value); assertFalse(app.kept(ErrorReports.KEPT).getBoolean(ErrorReports.ON, true))
        tap(text); assertTrue(ErrorReports.on.value)
    }
}
