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
import br.app.hxpad.Equalizer
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Match volumes" at the sizes it is used at, gone through by taps in the demonstration: its steps and its button are in sight. */
class EqualizeScreenTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val st get() = model.state.value
    private val eq get() = model.equalizer.state.value
    private lateinit var scene: Drawn
    private var wide = 0
    private var tall = 0
    private var clock = 0L
    private var name = ""

    private fun open(called: String, w: Int, h: Int) {
        name = called; wide = w * 2; tall = h * 2
        scene = Drawn(wide, tall, Density(2f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { App(model, {}, {}, {}, {}) } } } }
        model.equalizer.settleMs = 0
        model.connectDemo()
        until("connected") { st.link == Link.Connected && !st.busy && st.names.isNotEmpty() }
    }

    @After fun end() { model.equalizer.stop(); scene.close(); model.lend() }

    private fun draw(times: Int = 30) = repeat(times) { clock += 16_000_000L; scene.render(clock) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 60_000; while (!done()) { assertTrue("$what: $eq", System.currentTimeMillis() < end); draw(2); Thread.sleep(5) }; draw() }
    private fun nodes(): List<SemanticsNode> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) } }
    }
    private fun said(n: SemanticsNode) = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
    private fun texts() = nodes().flatMap { said(it) }
    private fun places(text: String) = nodes().filter { text in said(it) }.map { it.boundsInRoot }.filter { it.width > 0f && it.height > 0f }
    private fun s(id: Int, vararg a: Any?) = app.getString(id, *a)
    private fun tap(text: String) {
        val at = places(text).lastOrNull()?.center ?: throw AssertionError("no \"$text\" in ${texts()}")
        scene.sendPointerEvent(PointerEventType.Move, at)
        scene.sendPointerEvent(PointerEventType.Press, at, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary); draw(2)
        scene.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Primary); draw()
    }
    /** all of it on the screen, not cut by the window's edge */
    private fun inSight(text: String) {
        val r = places(text).firstOrNull() ?: throw AssertionError("$name: \"$text\" is not in sight: ${texts()}")
        assertTrue("$name: \"$text\" is cut: $r in $wide x $tall", r.left >= 0 && r.top >= 0 && r.right <= wide + 1 && r.bottom <= tall + 1 && r.height > 20)
    }
    private fun heading(id: Int) = inSight(s(id).uppercase())
    private fun save(what: String) { val d = java.io.File(System.getProperty("pictures.dir")).apply { mkdirs() }; draw(); java.io.File(d, "igualar-$name-$what.png").writeBytes(scene.render(clock).encodeToData()!!.bytes) }

    private fun walk(called: String, w: Int, h: Int) {
        open(called, w, h)
        tap(s(R.string.menu)); tap(s(R.string.eq_title))
        until("shown") { eq.instruments.size == 2 }
        fun steps() { heading(R.string.eq_step_instruments); heading(R.string.eq_step_presets); heading(R.string.eq_step_volume) }
        steps()
        inSight(s(R.string.eq_measure, 0))
        model.equalizer.read(eq.instruments[0].id)
        until("read") { eq.reading == null && eq.instruments[0].strength != null }
        for (slot in listOf(0, 1, 3)) model.equalizer.mark(slot, true)
        until("snapshots") { eq.snapshots[3] != null }
        steps()
        inSight(s(R.string.eq_measure, 3))
        val choices = listOf(R.string.eq_together, R.string.eq_left_only, R.string.eq_right_only, R.string.eq_apart)
        // the third step is whole in sight on a tablet lying down and on a computer, in its tallest choice too
        fun whole(last: Int) { if (wide / 2 >= 600) choices.forEach { inSight(s(it)) }; if (wide / 2 >= 800) inSight(s(last)) }
        assertTrue(eq.choice.outputs == Equalizer.Outputs.TOGETHER)
        whole(R.string.eq_together_about)
        save("1-passos")
        if (places(s(R.string.eq_apart)).isNotEmpty()) {
            tap(s(R.string.eq_apart)); whole(R.string.eq_solo_right); save("1b-separadas")
            tap(s(R.string.eq_together))
        }
        tap(s(R.string.eq_measure, 3))
        until("measured") { eq.phase == Equalizer.Phase.RESULTS }
        inSight(s(R.string.eq_write, eq.results.plans.size))
        inSight(s(R.string.eq_listen)); inSight(s(R.string.cancel)); inSight(s(R.string.eq_demo))
        save("2-resultado")
        tap(s(R.string.eq_listen))
        until("heard") { eq.heard >= 0 }
        inSight(s(R.string.eq_back)); save("3-ouvindo")
        tap(s(R.string.eq_back))
        until("back") { eq.phase == Equalizer.Phase.RESULTS }
        tap(s(R.string.eq_write, eq.results.plans.size))
        until("written") { eq.phase == Equalizer.Phase.WRITTEN }
        inSight(s(R.string.eq_done)); inSight(s(R.string.eq_check))
        save("4-gravado")
    }

    /** the third step, and what comes of the left output alone */
    private fun left(called: String, w: Int, h: Int) {
        open(called, w, h)
        tap(s(R.string.menu)); tap(s(R.string.eq_title))
        until("shown") { eq.instruments.size == 2 }
        // one that can be done and one that cannot, both near enough the top to be seen with their lines
        for (slot in listOf(1, 4)) model.equalizer.mark(slot, true)
        // on a phone the third step rolls: the choice may be out of sight
        if (places(s(R.string.eq_left_only)).isNotEmpty()) tap(s(R.string.eq_left_only)) else { model.equalizer.outputs(Equalizer.Outputs.LEFT); draw() }
        assertTrue(eq.choice.outputs == Equalizer.Outputs.LEFT)
        until("told") { eq.ways[4] != null }
        inSight(s(R.string.eq_measure_one))
        save("5-so-a-L-passo3")
        // followed, and not marked: it lends its volume and is left as it is
        model.equalizer.reference(0); draw()
        tap(s(R.string.eq_measure_one))
        until("measured") { eq.phase == Equalizer.Phase.RESULTS }
        save("6-so-a-L-resultado")
    }

    @Test fun leftTabletLying() = left("tablet-deitado", 961, 528)
    @Test fun leftTabletStanding() = left("tablet-em-pe", 800, 1232)
    @Test fun leftPhone() = left("celular", 360, 740)
    @Test fun leftDesktop() = left("computador", 1100, 760)

    @Test fun tabletLying() = walk("tablet-deitado", 961, 528)
    @Test fun tabletStanding() = walk("tablet-em-pe", 800, 1232)
    @Test fun phone() = walk("celular", 360, 740)
    @Test fun desktop() = walk("computador", 1100, 760)
}
