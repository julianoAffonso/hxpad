package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.FootswitchDialog
import br.app.hxpad.FsActions
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.Settings
import br.app.hxpad.blockRefs
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The window of a footswitch says what is for every preset and what is one preset's own, which it names: the global settings open it too. */
class FootswitchScopeTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val st get() = model.state.value
    private var scene: Drawn? = null
    private var clock = 0L
    private val defs by lazy { Settings.load(app, Settings.CUSTOM) }

    @After fun end() { scene?.close(); model.lend() }

    private fun until(done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue("${st.link} ${st.settings.size} ${st.message}", System.currentTimeMillis() < end); Thread.sleep(10) } }

    private fun draw(times: Int) = repeat(times) { clock += 16_000_000L; scene?.render(clock) }
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
    private fun open(global: Boolean, held: Boolean) {
        if (st.link != Link.Connected) {
            model.connectDemo(); until { st.link == Link.Connected && !st.busy }
            model.loadSettings(); until { st.settings.isNotEmpty() && !st.settingsLoading && !st.busy }
        }
        scene?.close()
        scene = Drawn(800, 1400, Density(1f)) { MaterialTheme(darkColorScheme()) { Surface {
            // the demo's unit is one without the held footswitches: here it is one with them, each hold off (HXtra's settings 210..214)
            val read by model.state.collectAsState()
            val now = read.copy(runs = Firmware(Firmware.Kind.HXTRA_UNTOLD, version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE), writesOwnSettings = true,
                settings = read.settings + defs.filter { it.id in 210..214 }.associate { d -> d.id to Mp.Int(d.options.first { it.second == "Off" }.first.toLong()) })
            FootswitchDialog(3, now, defs, model.labels, blockRefs(now, model.catalog), FsActions(model::setCommand, model::setSetting, model::setBypassCc), startHeld = held, global = global) {} } } }
        draw(30)
        System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene!!.render(clock).encodeToData()?.let { p -> java.io.File(d, "footswitch-${if (held) "hold" else "press"}-${if (global) "settings" else "preset"}.png").writeBytes(p.bytes) } }
    }
    /** each text and how far down it is */
    private fun seen(): List<Pair<String, Float>> {
        return scene!!.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) }.map { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString { it.text } to n.boundsInRoot.top } }
    }
    private fun down(text: String) = seen().firstOrNull { it.first.equals(text, ignoreCase = true) }?.second ?: throw AssertionError("no '$text' in ${seen().map { it.first }.filter { it.isNotEmpty() }}")
    private val every get() = app.getString(R.string.fs_p_function)
    private val here get() = app.getString(R.string.fs_in_preset, "%03d · %s".format(st.preset, st.names[st.preset].trim()))

    @Test fun `a press tells the two apart, the preset by its name, and the global settings start by what is global`() {
        open(global = true, held = false); assertTrue(st.names[st.preset].isNotBlank())
        assertTrue(down(every) < down(here)); assertTrue("what is the preset's own is to be saved", down(app.getString(R.string.fs_save_note)) > down(here))
        open(global = false, held = false); assertTrue(down(here) < down(every))
    }

    @Test fun `a hold names the preset at the block and at the command`() {
        open(global = true, held = true)
        assertEquals("${seen()}", 2, seen().count { it.first.equals(here, ignoreCase = true) })
        assertTrue(down(app.getString(R.string.hold_scope_all)) < down(here))
    }

    @Test fun `a function of the unit takes the footswitch from the presets, which is said, and one tap gives it back`() {
        open(global = false, held = false)
        val said = app.getString(R.string.fs_taken, "FS3", model.labels("TAP/Tunr"), model.labels("Stomp 3"))
        assertEquals("Tap/Tuner, as the demo has it", 0L, (st.settings[97] as Mp.Int).value); assertTrue(down(said) > down(here))
        val at = scene!!.looked { owners -> owners.flatMap { o -> all(o.unmergedRootSemanticsNode) }.first { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == app.getString(R.string.fs_give, model.labels("Stomp 3")) } }.boundsInRoot.center }
        for (what in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene!!.sendPointerEvent(what, at); draw(2) }
        until { (st.settings[97] as? Mp.Int)?.value == 1L && !st.busy }; draw(30)      // "Stomp 3" of settings.json
        assertTrue(seen().none { it.first == said })
    }
}
