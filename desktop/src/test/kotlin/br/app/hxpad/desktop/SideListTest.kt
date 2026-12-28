package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.App
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists of presets and of models stand over the editor's left edge, no wider than they need; a touch beside them closes them and does nothing else. */
class SideListTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val st get() = model.state.value
    private var scene: Drawn? = null
    private var clock = 0L

    @After fun end() { scene?.close(); model.lend() }

    private fun draw(times: Int = 30) = repeat(times) { clock += 16_000_000L; scene!!.render(clock) }
    private fun until(done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue("${st.link} ${st.message} ${texts().take(40)}", System.currentTimeMillis() < end); draw(1); Thread.sleep(10) } }
    /** the window's size as the screen is told of it: changed, it is a device turned */
    private val size = androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)
    private val window = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize get() = size.value }
    private fun open(width: Int, height: Int) {
        size.value = androidx.compose.ui.unit.IntSize(width, height)
        scene = Drawn(width, height, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app, androidx.compose.ui.platform.LocalWindowInfo provides window) { Surface { App(model, {}, {}, {}, {}) } } } }
        if (st.link != Link.Connected) model.connectDemo()
        until { st.link == Link.Connected && !st.busy && st.names.isNotEmpty() }; draw()
    }
    private fun nodes(): List<Pair<String, SemanticsNode>> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene!!.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) }.map { n -> (n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString { it.text }
            .ifEmpty { n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.joinToString() }) to n } }
    }
    private fun texts() = if (scene == null) emptyList() else nodes().map { it.first }.filter { it.isNotEmpty() }
    private fun tap(at: Offset) { for (what in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene!!.sendPointerEvent(what, at); draw(2) }; draw() }
    private fun tap(text: String) = tap(nodes().firstOrNull { it.first == text }?.second?.boundsInRoot?.center ?: throw AssertionError("no '$text' in ${texts()}"))
    private fun shows(id: Int) = texts().any { it.contains(app.getString(id)) }
    private fun save(name: String) = System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene!!.render(clock).encodeToData()?.let { java.io.File(d, "$name.png").writeBytes(it.bytes) } }

    @Test fun `the presets are a narrow list over the editor`() {
        open(1280, 800); val before = st.preset
        tap(st.name); assertTrue("${texts()}", shows(R.string.presets)); save("side-presets")
        val rows = nodes().filter { it.first in st.names }; assertTrue(rows.isNotEmpty())
        assertTrue("within its own width", rows.all { it.second.boundsInRoot.right <= 340f })
        // what is behind is not to be reached: a touch there closes the list, and that alone
        tap(Offset(1000f, 400f)); assertFalse(shows(R.string.presets)); assertEquals(before, st.preset); assertTrue("the editor again", st.name in texts())
        tap(st.name); tap(st.names[before + 1]); until { st.preset == before + 1 && !st.busy }; draw()
        assertFalse("a preset picked closes it", shows(R.string.presets))
    }
    @Test fun `the models are shelves and one column, and back closes them`() {
        open(1280, 800); val blocks = st.blocks
        tap("Deluxe Comp"); tap(app.getString(R.string.model)); assertTrue("${texts()}", shows(R.string.pick_model)); save("side-models")
        // each star is a model's line: one column of them, at the end of the list's own width
        val stars = nodes().filter { it.first == "\u2606" }.map { it.second.boundsInRoot }
        assertTrue("$stars", stars.size > 5 && stars.all { it.right <= 560f } && stars.map { it.left }.distinct().size == 1)
        assertTrue(br.app.hxpad.platform.Back.go()); draw(); assertFalse(shows(R.string.pick_model)); assertEquals(blocks, st.blocks)
    }
    @Test fun `on a phone standing the list takes the width, with no strip of the editor beside it`() {
        open(412, 860)
        fun at(text: String) = nodes().first { it.first == text }.second.boundsInRoot
        assertTrue("one bar under the other", at("SNAPSHOT 1").top >= at(st.name).bottom)
        tap(st.name); save("side-presets-phone"); assertTrue("${texts()}", shows(R.string.presets))
        tap(Offset(395f, 600f)); until { st.preset != 0 && !st.busy }; draw(); assertFalse("the last letters of a line are the line too", shows(R.string.presets))
    }

    /** Found on the owner's unit, 27/12/2026: from the preset the settings came at their page with no footswitch open. */
    @Test fun `from a footswitch of the preset to the same one in the global settings and back`() {
        open(1280, 1500)
        fun line(id: Int) = tap(app.getString(id))
        tap(app.getString(R.string.menu)); line(R.string.cmd_menu); assertTrue("${texts()}", shows(R.string.cmd_title))
        tap(nodes().first { it.first.startsWith("FS3") }.second.boundsInRoot.center); assertTrue("${texts()}", shows(R.string.fs_across_global))
        line(R.string.fs_across_global); until { !st.busy && shows(R.string.fs_across_preset) }
        assertTrue("FS3 itself is open: ${texts()}", "FS3" in texts() && shows(R.string.fs_panel_close))
        line(R.string.fs_across_preset); until { !st.busy && shows(R.string.fs_across_global) }
        assertTrue("${texts()}", shows(R.string.cmd_title) && "FS3" in texts())
        assertTrue(br.app.hxpad.platform.Back.go()); draw(); assertFalse(shows(R.string.cmd_title)); assertTrue("the editor again", st.name in texts())
    }

    @Test fun `with a list open, back closes it and not the values behind, also after the device was turned`() {
        open(1280, 800); tap("Deluxe Comp"); val picked = st.selected; assertTrue(picked != 0)
        tap(st.name); assertTrue(shows(R.string.presets))
        size.value = androidx.compose.ui.unit.IntSize(1280, 360); draw()
        assertTrue(br.app.hxpad.platform.Back.go()); draw(); assertFalse("the list goes first", shows(R.string.presets)); assertEquals(picked, st.selected)
        assertTrue(br.app.hxpad.platform.Back.go()); draw(); assertEquals("then the values", 0, st.selected)
    }
    @Test fun `with a list open, a keyboard goes through the list and not through what is behind it`() {
        open(1280, 800); tap(st.name); assertTrue(shows(R.string.presets))
        val places = (1..12).map { scene!!.key(androidx.compose.ui.input.key.Key.Tab); draw(3)
            nodes().map { it.second }.firstOrNull { it.config.getOrElse(SemanticsProperties.Focused) { false } }?.boundsInRoot }
        // the bar of the demonstration is over both, and its button is there for a keyboard too
        val under = places.filterNotNull().filter { it.top >= 48f }; assertTrue("$places", under.size > 5 && under.all { it.right <= 340f })
    }
}
