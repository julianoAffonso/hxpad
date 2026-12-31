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

    private fun line(id: Int, said: String) = s(id, said) + " ▾"
    private fun follows(said: String) = line(R.string.eq_follow_line, said)
    private fun outputs(id: Int) = line(R.string.eq_outputs_line, s(id))
    /** the list of one of the two lines of the third step, opened by a tap, and one of it taken */
    private fun take(line: String, what: String) { tap(line); tap(what) }

    /** step 1 whole: both instruments with what is known of them and their buttons; step 3 whole: its two lines */
    private fun inSightAll() {
        heading(R.string.eq_step_instruments); heading(R.string.eq_step_presets)
        // a low phone leaves the third step's title to the list
        if (tall / 2 > 700) heading(R.string.eq_step_volume)
        eq.instruments.forEach { inSight(it.name) }
        assertTrue("$name: ${places(s(R.string.eq_play)) + places(s(R.string.eq_play_again))}", (places(s(R.string.eq_play)) + places(s(R.string.eq_play_again)))
            .count { it.bottom <= tall && it.height >= 24 } >= eq.instruments.size)
        inSight(s(R.string.eq_add))
        inSight(outputs(R.string.eq_together))
        assertTrue("$name: ${texts()}", texts().any { it.startsWith(s(R.string.eq_follow_line, "")) })
        texts().filter { it.startsWith(s(R.string.eq_follow_line, "")) }.forEach { inSight(it) }
    }

    /** ⋮ → Match volumes; on a low phone it is further down the menu */
    private fun screen() {
        tap(s(R.string.menu))
        var turns = 0
        while (places(s(R.string.eq_title)).isEmpty() && turns++ < 10) {
            scene.sendPointerEvent(PointerEventType.Scroll, places(s(R.string.settings)).firstOrNull()?.center ?: Offset(wide - 100f, tall / 2f), scroll = Offset(0f, 5f), buttons = null); draw()
        }
        tap(s(R.string.eq_title))
        until("shown") { eq.instruments.size == 2 }
    }

    private fun walk(called: String, w: Int, h: Int) {
        open(called, w, h)
        screen()
        inSightAll()
        inSight(follows(s(R.string.eq_first_marked))); inSight(s(R.string.eq_unread))
        inSight(s(R.string.eq_measure, 0))
        model.equalizer.read(eq.instruments[0].id)
        until("read") { eq.reading == null && eq.instruments[0].strength != null }
        for (slot in listOf(0, 1, 3, 5)) model.equalizer.mark(slot, true)
        until("snapshots") { eq.snapshots[3] != null }
        inSightAll()
        inSight(follows("000 " + st.names[0])); inSight(s(R.string.eq_measure, 4))
        save("1-passos")
        // the two lists: the four outputs, and the safe level among the presets to follow
        tap(outputs(R.string.eq_together))
        listOf(R.string.eq_together, R.string.eq_left_only, R.string.eq_right_only, R.string.eq_apart).forEach { inSight(s(it)) }
        save("1b-saidas")
        tap(s(R.string.eq_together))
        tap(follows("000 " + st.names[0])); inSight(s(R.string.eq_safe)); save("1c-seguir")
        tap(s(R.string.eq_safe))
        assertTrue(eq.choice.safe)
        inSight(follows(s(R.string.eq_safe)))
        take(follows(s(R.string.eq_safe)), "000  " + st.names[0])
        assertTrue(!eq.choice.safe && eq.choice.reference == 0)
        tap(s(R.string.eq_measure, 4))
        until("measured") { eq.phase == Equalizer.Phase.RESULTS }
        inSight(s(R.string.eq_write, eq.results.plans.size))
        inSight(s(R.string.eq_listen)); inSight(s(R.string.cancel))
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

    /** the lists are what rolls: under [title], until [text] is in sight whole */
    private fun rolledTo(text: String, title: String) {
        var turns = 0
        while (places(text).none { it.height > 20 } && turns++ < 30) {
            scene.sendPointerEvent(PointerEventType.Scroll, places(title).first().bottomCenter + Offset(0f, 60f), scroll = Offset(0f, 1f), buttons = null); draw()
        }
    }

    /** one side asked for: what cannot be is said on its line, in the list and in the result */
    private fun left(called: String, w: Int, h: Int) {
        open(called, w, h)
        screen()
        for (slot in listOf(1, 4)) model.equalizer.mark(slot, true)
        take(outputs(R.string.eq_together), s(R.string.eq_left_only))
        assertTrue(eq.choice.outputs == Equalizer.Outputs.LEFT)
        until("told") { eq.ways[4] != null }
        inSight(outputs(R.string.eq_left_only))
        // the list is what rolls: a low phone shows the line further down
        rolledTo(s(R.string.eq_stays_joined), s(R.string.eq_step_presets).uppercase())
        inSight(s(R.string.eq_stays_joined))
        inSight(s(R.string.eq_measure_one))
        save("5-so-a-L-passos")
        // followed, and not marked: it lends its volume and is left as it is
        model.equalizer.reference(0); draw()
        tap(s(R.string.eq_measure_one))
        until("measured") { eq.phase == Equalizer.Phase.RESULTS }
        rolledTo(s(R.string.eq_stays_joined), s(R.string.eq_changes).uppercase())
        inSight(s(R.string.eq_stays_joined))
        save("6-so-a-L-resultado")
    }

    @Test fun leftTabletLying() = left("tablet-deitado", 961, 528)
    @Test fun leftTabletStanding() = left("tablet-em-pe", 800, 1232)
    @Test fun leftSmallPhone() = left("celular-pequeno", 360, 640)
    @Test fun leftPhone() = left("celular", 390, 844)
    @Test fun leftDesktop() = left("computador", 1100, 760)

    @Test fun tabletLying() = walk("tablet-deitado", 961, 528)
    @Test fun tabletStanding() = walk("tablet-em-pe", 800, 1232)
    @Test fun smallPhone() = walk("celular-pequeno", 360, 640)
    @Test fun phone() = walk("celular", 390, 844)
    @Test fun desktop() = walk("computador", 1100, 760)
}
