package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import br.app.hxpad.CommandCenter
import br.app.hxpad.FsActions
import br.app.hxpad.HxViewModel
import br.app.hxpad.Moved
import br.app.hxpad.R
import br.app.hxpad.Refs
import br.app.hxpad.cellNames
import br.app.hxpad.placeSaid
import br.app.hxpad.Link
import br.app.hxpad.UiState
import br.app.hxpad.blockRefs
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a preset gives its footswitches is all shown, as in a preset of the owner's played live: FS1 moves the mixer's B Level
 * between two ends under a name of its own, FS2 turns a block on and off, FS3 moves a block's value. The shape of the nodes and
 * of the controllers is the one that preset has in its file (27/12/2026): two of the three were shown as doing nothing.
 */
class GivenTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private var scene: Drawn? = null
    private var clock = 0L
    @After fun end() { scene?.close(); model.lend() }

    private fun state(): UiState {
        model.connectDemo(); val end = System.currentTimeMillis() + 20_000
        while (model.state.value.let { it.link != Link.Connected || it.busy }) { assertTrue(System.currentTimeMillis() < end); Thread.sleep(10) }
        val st = model.state.value; val block = st.blocks.first { model.catalog[it.model]?.name == "Deluxe Comp" }; val chorus = st.blocks.first { model.catalog[it.model]?.name == "Analog Chorus" }
        val level = model.catalog[block.model]!!.knobs.indexOfFirst { it.name == "Level" }
        return st.copy(preset = 121, names = List(126) { if (it == 121) "LTD 12" else "New Preset" }, settings = st.settings + (97 to Mp.Int(1)),
            switches = listOf(Preset.Switch(0, 0, 2, Preset.MERGE, "B Level", "Baixo", false, 5, param = 2), Preset.Switch(1, 0, 1, chorus.cell, "Analog Chorus", "Chorus", false),
                Preset.Switch(2, 0, 2, block.cell, "Level", "Boost", false, 2, param = level)),
            controllers = listOf(Preset.Controller(3, 0, Preset.MERGE, 2, Mp.F32(-60f), Mp.F32(-10f)), Preset.Controller(5, 1, block.cell, level, Mp.F32(0f), Mp.F32(4f)), Preset.Controller(1, 2, block.cell, level, Mp.F32(0f), Mp.F32(4f))))
    }
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
    private fun said() = scene!!.looked { owners -> owners.flatMap { all(it.rootSemanticsNode) }.mapNotNull { n -> (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text })?.takeIf { it.isNotEmpty() } } }
    private fun open(name: String, w: Int, h: Int, start: Int = -1, list: Boolean = false, change: (UiState) -> UiState = { it }) {
        val st = change(state()); scene?.close()
        scene = Drawn(w, h, Density(1f)) { MaterialTheme(darkColorScheme()) { Surface { CommandCenter(st, model.labels, model.settingDefs, blockRefs(st, model.catalog), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }, show = {}), {}, start, startList = list) } } }
        repeat(30) { clock += 16_000_000L; scene!!.render(clock) }
        System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); java.io.File(d, "cc-$name.png").writeBytes(scene!!.render(clock).encodeToData()!!.bytes) }
    }

    @Test fun `every footswitch of the preset says what it does`() {
        for ((name, size) in listOf("tablet" to (1280 to 800), "phone" to (412 to 860))) {
            open(name, size.first, size.second); val all = said()
            assertTrue("$all", all.any { it.startsWith("FS1") && "Baixo: B Level" in it })
            assertTrue("$all", all.any { it.startsWith("FS2") && "Chorus: Analog Chorus" in it })
            assertTrue("$all", all.any { it.startsWith("FS3") && "Boost: Level" in it })
        }
        open("list", 1280, 800, list = true); assertTrue("${said()}", said().any { "Baixo: B Level" in it } && said().any { it == "EXP 1, Level" }); assertTrue("the feet first", said().indexOfFirst { it.startsWith("FS1") } < said().indexOfFirst { it.startsWith("\u26a1") })
    }
    @Test fun `opened, a footswitch and a pedal say the value they move and its two ends`() {
        open("fs1", 1280, 800, start = 6); assertTrue("${said()}", said().any { "B Level  ·  Mixer" in it && "-60" in it && "-10" in it })
        open("exp1", 1280, 800, start = 11); assertTrue("${said()}", said().any { "Level  ·  Deluxe Comp" in it })
        assertEquals(3, blockRefs(state(), model.catalog).moved.size)
    }

    @Test fun `a block a pedal turns on and off is shown at the pedal`() {
        val toggles = { st: UiState -> val c = st.blocks.first { model.catalog[it.model]?.name == "Analog Chorus" }.cell
            st.copy(controllers = st.controllers.filter { it.source != 1 } + Preset.Controller(2, 3, c, 0, Mp.Bool(false), Mp.Bool(true), bypass = true)) }
        open("pedal", 1280, 800, list = true, change = toggles); assertTrue("${said()}", said().any { it == "EXP 2, Analog Chorus" })
        open("pedal-open", 1280, 800, start = 12, change = toggles); assertTrue("${said()}", said().any { "Analog Chorus" in it && app.getString(R.string.fs_does_block) in it })
    }
    @Test fun `what a pedal moves in the input is named in the reader's language`() {
        assertEquals(app.getString(R.string.input), Moved(1, 0, HxViewModel.endCell(HxViewModel.IN), "of no language", "Level", "0", "1").placeSaid(br.app.hxpad.platform.Resources))
        assertEquals(app.getString(R.string.output), Moved(1, 0, HxViewModel.endCell(HxViewModel.OUT), "of no language", "Level", "0", "1").placeSaid(br.app.hxpad.platform.Resources))
        val blocks = Refs(moved = listOf(Moved(10, 0, Preset.MERGE, "Mixer", "B Level", "0", "1")))
        assertEquals("Mixer, #3", cellNames(br.app.hxpad.platform.Resources, listOf(Preset.MERGE, 3), blocks))
    }
    /** FS3 on TAP: the command the preset gives it is kept and never sent (seen on a unit), so nothing on the drawing says that it is. */
    @Test fun `a footswitch the unit keeps for itself does not show the command it does not send`() {
        val note = { on: Boolean -> { st: UiState -> st.copy(switches = emptyList(), controllers = emptyList(), settings = st.settings + (97 to Mp.Int((if (on) stomp3() else 0).toLong())),
            commands = st.commands.map { if (it.slot == 8) Preset.Command(8, 2, listOf(1, 20, 127)) else Preset.Command(it.slot, 0, emptyList()) }) } }
        val sends = "MIDI"
        open("fs3-stomp", 1280, 800, list = true, change = note(true)); assertTrue("${said()}", said().any { it.startsWith("FS3") && sends in it })
        open("fs3-tap", 1280, 800, list = true, change = note(false)); assertFalse("${said()}", said().any { it.startsWith("FS3") && sends in it })
        open("fs3-tap-drawn", 1280, 800, change = note(false))
    }
    private fun stomp3() = model.settingDefs.first { it.id == 97 }.options.first { it.second == "Stomp 3" }.first
}
