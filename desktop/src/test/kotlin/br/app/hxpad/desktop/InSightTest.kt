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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import br.app.hxpad.App
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.Shortcuts
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a person looks for is in sight or one key away: the lists' search and menus, the mouse's right button, the keyboard's keys, and in a phone's width what used to be cut off. */
class InSightTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val st get() = model.state.value
    private lateinit var scene: Drawn
    private var wide = 0
    private var tall = 0
    private var clock = 0L

    private fun open(w: Int, h: Int) {
        wide = w; tall = h
        scene = Drawn(w, h, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { App(model, {}, {}, {}, {}) } } } }
        model.connectDemo()
        until("connected") { st.link == Link.Connected && !st.busy && st.names.isNotEmpty() }
    }

    @After fun end() { scene.close(); model.lend() }

    private fun draw(times: Int = 40) = repeat(times) { clock += 16_000_000L; scene.render(clock) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue("$what: ${st.link} ${st.message}", System.currentTimeMillis() < end); draw(2); Thread.sleep(5) }; draw() }
    private fun nodes(): List<SemanticsNode> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) } }
    }
    private fun said(n: SemanticsNode) = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
    private fun places(text: String): List<Rect> = nodes().filter { text in said(it) }.map { it.boundsInRoot }.filter { it.width > 0f && it.height > 0f }
    private fun place(text: String) = places(text).firstOrNull() ?: throw AssertionError("no \"$text\" in ${nodes().flatMap { said(it) }}")
    private fun s(id: Int, vararg a: Any?) = app.getString(id, *a)
    private fun click(at: Offset, right: Boolean = false) {
        val held = if (right) PointerButtons(isSecondaryPressed = true) else PointerButtons(isPrimaryPressed = true)
        val button = if (right) PointerButton.Secondary else PointerButton.Primary
        scene.sendPointerEvent(PointerEventType.Move, at); draw(2)
        scene.sendPointerEvent(PointerEventType.Press, at, buttons = held, button = button); draw(2)
        scene.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = button); draw()
    }
    private fun click(text: String, right: Boolean = false) = click(place(text).center, right)
    private fun type(hint: Int, text: String) { scene.looked { nodes().first { n -> s(hint) in said(n) && n.config.contains(SemanticsActions.SetText) }.config[SemanticsActions.SetText].action!!(AnnotatedString(text)) }; draw() }
    private fun whole(text: String) = place(text).let { assertTrue("$text at $it of $wide x $tall", it.left >= 0f && it.right <= wide && it.top >= 0f && it.bottom <= tall) }
    private fun picture(name: String) = System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene.render(clock).encodeToData()?.let { java.io.File(d, "$name.png").writeBytes(it.bytes) } }
    private fun numbers() = nodes().flatMap { said(it) }.filter { it.matches(Regex("\\d{3}")) }

    private fun presets() { click(places(st.name).minBy { it.top }.center); assertTrue(places(s(R.string.preset_search)).isNotEmpty()) }

    @Test fun `a preset's menu is on its line, and under the mouse's right button`() {
        open(400, 800); presets(); picture("presets")
        val was = st.preset
        click(s(R.string.preset_more, 1)); whole(s(R.string.preset_rename)); whole(s(R.string.preset_erase)); picture("preset-menu")
        click(s(R.string.cancel)); assertTrue(places(s(R.string.preset_rename)).isEmpty())
        click(places("002").first().center, right = true); whole(s(R.string.preset_rename)); click(s(R.string.cancel))
        assertEquals("the right button opens nothing else", was, st.preset)
    }

    @Test fun `a preset is found by its name and by its number`() {
        open(400, 800); presets()
        val name = st.names[1]
        type(R.string.preset_search, name.uppercase()); assertTrue("001" in numbers()); assertTrue("only the ones with $name: ${numbers()}", numbers().drop(1).all { st.names[it.toInt()].contains(name, true) })
        type(R.string.preset_search, "112"); picture("preset-found"); assertTrue("112" in numbers()); assertFalse("001" in numbers())
        type(R.string.preset_search, "zzzz"); whole(s(R.string.preset_search_none, "zzzz"))
        click(s(R.string.settings_search_clear)); assertTrue(numbers().size > 5)
        type(R.string.preset_search, "112"); click(places("112").last().center); until("112 opens") { st.preset == 112 && !st.busy }
    }

    @Test fun `a model is found on whatever shelf it is, and picked`() {
        open(400, 800); block(); click(s(R.string.model)); picture("models")
        val m = model.catalog.browser.flatMap { it.second }.first { (id, m) -> id != st.blocks.first { it.cell == st.selected }.model && m.name.length > 8 && m.cost in 1..300 && model.catalog.browser.flatMap { it.second }.count { it.second.name == m.name } == 1 }
        type(R.string.model_search, m.second.name.lowercase()); picture("model-found")
        click(m.second.name); until("the model") { !st.busy && st.blocks.any { it.model == m.first } }
    }

    private fun block() { if (st.selected == 0) { model.select(st.blocks.first().cell); draw() } }

    @Test fun `on a phone the block's Remove, every settings page and every footswitch are in sight`() {
        open(360, 740); block(); picture("block"); whole(s(R.string.remove))
        click(places("FS1").firstOrNull()?.center ?: places(s(R.string.fs_none_short)).firstOrNull()?.center ?: throw AssertionError("no footswitch in ${nodes().flatMap { said(it) }}"))
        picture("switches"); for (n in 1..5) whole("FS$n")
        click(s(R.string.cancel)); click(s(R.string.menu)); click(s(R.string.settings)); until("the settings") { model.settingDefs.isNotEmpty() && !st.settingsLoading }
        picture("settings"); for (p in model.settingDefs.map { it.page }.distinct()) whole(model.labels(p))
    }

    @Test fun `the right button on a block opens all that is done with it, and on a value the number to type`() {
        open(1100, 760); picture("wide")
        val b = st.blocks.first(); val name = model.catalog[b.model]!!.name
        click(places(name).minBy { it.top }.center, right = true); picture("block-menu")
        assertEquals(b.cell, st.selected); whole(s(R.string.block_copy)); whole(s(R.string.remove)); whole(s(R.string.snapshot_apart))
        click(s(R.string.cancel)); assertTrue(places(s(R.string.snapshot_apart)).isEmpty()); assertEquals(b.cell, st.selected)
        val knob = model.catalog.knobs(b.model, b.kind, b.values, false).first { !it.hidden && it.labels.isEmpty() && it.max - it.min >= 1f }.name
        val at = places(knob).maxBy { it.top }; click(Offset(at.center.x, at.top - 40f), right = true); picture("typing"); whole(s(R.string.ok))
    }

    @Test fun `the keyboard's keys save, undo and do again, and do nothing under a window or a list`() {
        open(1100, 760); val b = st.blocks.first()
        assertTrue("known, and there is nothing to undo", Shortcuts.pressed('z', false)); draw(); assertEquals(b.on, st.blocks.first().on)
        model.setOn(b.cell, !b.on); until("off") { st.blocks.first().on != b.on && st.canUndo && !st.busy }
        Shortcuts.pressed('z', false); until("undone") { st.blocks.first().on == b.on && st.canRedo && !st.busy }
        Shortcuts.pressed('Z', true); until("done again") { st.blocks.first().on != b.on && !st.busy }
        presets(); assertFalse("the list is over it", Shortcuts.pressed('z', false)); click(places("‹  " + s(R.string.presets)).first().center)
        Shortcuts.pressed('s', false); draw(); whole(s(R.string.save_title)); assertFalse("a window is over it", Shortcuts.pressed('z', false))
        assertTrue(st.blocks.first().on != b.on)
    }

    @Test fun `in the smallest window the program allows the editor is whole`() { open(LEAST_WIDE, LEAST_TALL - 40); block(); picture("smallest"); whole(s(R.string.menu)); whole(s(R.string.remove)); whole(s(R.string.save)) }

    @Test fun `a drawing says its name under a resting mouse`() {
        open(1100, 760); val at = place(s(R.string.save)).center
        val before = places(s(R.string.save)).size
        scene.sendPointerEvent(PointerEventType.Move, at); draw(80); picture("named"); assertEquals(before + 1, places(s(R.string.save)).size)
    }

    @Test fun `with the unit's menu open the keyboard changes nothing under it`() {
        open(1100, 760)
        model.setOn(st.blocks.first().cell, !st.blocks.first().on); until("a step to undo") { st.canUndo }
        click(s(R.string.menu)); assertFalse(Shortcuts.pressed('z', false)); assertTrue(st.canUndo)
    }

    @Test fun `the title closes a screen, what stands beside it does not`() {
        open(1100, 760); click(s(R.string.menu)); click(s(R.string.settings)); until("read") { !st.settingsLoading }
        // the keys of a field go up to what holds it: nothing that holds this one may take a tap
        val field = nodes().first { n -> s(R.string.settings_search) in said(n) && n.config.contains(SemanticsActions.SetText) }
        val holders = generateSequence(field.parent) { it.parent }.filter { it.config.contains(SemanticsActions.OnClick) }.toList()
        assertTrue("${holders.map { said(it) }}", holders.isEmpty())
        click("‹  " + s(R.string.settings)); assertTrue(places(st.name).isNotEmpty())
    }

    @Test fun `both lines of the routing are in sight on a tablet lying down`() {
        open(961, 528); click(s(R.string.menu)); click(s(R.string.routing)); picture("routing-lying")
        // the jacks themselves, not only the names over them; 24 less than the window, for a bar of the system's
        val jacks = nodes().filter { n -> said(n).any { it.matches(Regex("(Main|Return|USB|Send) [LR56], .*")) } }
        assertEquals("${jacks.map { said(it) }}", 2 * 3 + 2 * 2 * 2, jacks.size)
        jacks.forEach { n -> n.boundsInRoot.let { r -> assertTrue("${said(n)} at $r", r.height >= 61f && r.right <= wide && r.bottom <= tall - 24f) } }
        assertEquals(2, places("Send").size)
    }

    @Test fun `a setting changed while they are read again stays as it was changed`() {
        open(1100, 760); model.loadSettings(); until("read") { !st.settingsLoading && st.settings.isNotEmpty() }
        val id = br.app.hxpad.core.Mp.Int(1); val last = st.settings.entries.last { it.value is br.app.hxpad.core.Mp.Int }
        val other = br.app.hxpad.core.Mp.Int(if ((last.value as br.app.hxpad.core.Mp.Int) == id) 0 else 1)
        model.loadSettings(); model.setSetting(last.key, other)
        until("read again") { !st.settingsLoading }; assertEquals(other, st.settings[last.key])
    }

    @Test fun `the mouse's right button opens a block's menu and never carries it away`() {
        open(1100, 760)
        val was = st.blocks.map { it.cell to it.model }; val from = place(st.blocks.first().let { model.catalog.named(it.model)!!.name }).center; val to = from + Offset(260f, 0f)
        val held = PointerButtons(isSecondaryPressed = true)
        scene.sendPointerEvent(PointerEventType.Move, from); draw(2)
        scene.sendPointerEvent(PointerEventType.Press, from, buttons = held, button = PointerButton.Secondary); draw(60)
        for (n in 1..10) { scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (n / 10f), buttons = held); draw(2) }
        scene.sendPointerEvent(PointerEventType.Release, to, buttons = PointerButtons(), button = PointerButton.Secondary); draw()
        assertEquals(was, st.blocks.map { it.cell to it.model })
    }
}
