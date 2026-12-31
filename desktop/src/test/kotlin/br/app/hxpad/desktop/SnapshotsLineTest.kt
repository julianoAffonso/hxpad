package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.App
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Nine snapshots in a narrow window on a computer: each is there once, and a mouse reaches every one, by its wheel and by dragging. */
class SnapshotsLineTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val st get() = model.state.value
    private val wide = 420
    private val scene = Drawn(wide, 800, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { App(model, {}, {}, {}, {}) } } } }
    private var clock = 0L

    @After fun end() { scene.close(); model.lend() }

    private fun draw(times: Int = 60) = repeat(times) { clock += 16_000_000L; scene.render(clock) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue("$what: ${st.link} ${st.message}", System.currentTimeMillis() < end); draw(2); Thread.sleep(5) }; draw() }
    private fun nodes(): List<SemanticsNode> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) } }
    }
    private fun said(n: SemanticsNode) = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
    private fun places(text: String): List<Rect> = nodes().filter { text in said(it) }.map { it.boundsInRoot }.filter { it.width > 0f }
    private fun chip(n: Int) = places(app.getString(R.string.snapshot_n, n)).minByOrNull { abs(it.center.x - wide / 2f) } ?: throw AssertionError("no $n in ${nodes().flatMap { said(it) }}")
    private fun click(at: Offset) { for (what in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene.sendPointerEvent(what, at); draw(2) }; draw() }
    private fun whole(n: Int) = chip(n).let { assertTrue("snapshot $n at $it", it.left > 12f && it.right < wide - 12f) }
    /** the wheel, one way and then the other, until [n] can be clicked, as a hand does */
    private fun reach(n: Int) {
        for (way in listOf(-1f, 1f)) repeat(20) {
            if (places(app.getString(R.string.snapshot_n, n)).any { it.center.x in 20f..wide - 20f }) return
            scene.sendPointerEvent(PointerEventType.Scroll, line, scroll = Offset(0f, way), buttons = null); draw(10)
        }
        throw AssertionError("$n is never in sight")
    }
    private val line get() = (1..9).firstNotNullOf { places(app.getString(R.string.snapshot_n, it)).firstOrNull { p -> p.center.x in 20f..wide - 20f } }.center
    private fun picture(name: String) = System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene.render(clock).encodeToData()?.let { java.io.File(d, "$name.png").writeBytes(it.bytes) } }

    private fun nine() {
        model.connectTo { FakeUnit().also { it.hxtra(); it.moreSnapshots = true; it.nineSnapshots = true; it.buffer = FakeUnit.snapshotSample() } }
        until("connected") { st.link == Link.Connected && !st.busy && st.names.isNotEmpty() }
        for (first in listOf(4, 7)) {
            click(places("+ $first–${first + 2}").first().center); click(places(app.getString(R.string.snapshots_make_ok)).first().center)
            until("made $first") { st.snapshot == first - 1 && !st.busy }
        }
    }

    @Test fun `the one that plays is whole in sight, whichever is clicked`() {
        nine(); picture("line-7"); whole(7)
        for (n in listOf(9, 6, 4, 1, 3, 2, 5, 8)) { reach(n); click(chip(n).center); until("plays $n") { st.snapshot == n - 1 && !st.busy }; whole(n); picture("line-$n") }
    }

    @Test fun `the wheel and a drag of the mouse turn it, and it stays there`() {
        nine()
        fun turns(how: String, turn: () -> Unit) { val was = chip(7).center.x; turn(); draw(); val now = chip(7).center.x; assertTrue("$how: $was, $now", abs(now - was) > 20f); draw(); assertEquals(how, now, chip(7).center.x, 1f)
            model.recallSnapshot(5); until("6") { st.snapshot == 5 && !st.busy }; model.recallSnapshot(6); until("7") { st.snapshot == 6 && !st.busy }; whole(7) }
        val at = line
        turns("the trackpad, sideways") { scene.sendPointerEvent(PointerEventType.Scroll, at, scroll = Offset(5f, 0f), buttons = null) }
        turns("the wheel") { scene.sendPointerEvent(PointerEventType.Scroll, at, scroll = Offset(0f, -5f), buttons = null) }
        turns("a drag") {
            val held = PointerButtons(isPrimaryPressed = true)
            scene.sendPointerEvent(PointerEventType.Move, at); draw(2); scene.sendPointerEvent(PointerEventType.Press, at, buttons = held, button = PointerButton.Primary); draw(1)
            for (i in 1..8) { scene.sendPointerEvent(PointerEventType.Move, at - Offset(10f * i, 0f), buttons = held); draw(1) }
            scene.sendPointerEvent(PointerEventType.Release, at - Offset(80f, 0f), buttons = PointerButtons(), button = PointerButton.Primary)
        }
        assertEquals("a drag is no click", 6, st.snapshot)
    }
}
