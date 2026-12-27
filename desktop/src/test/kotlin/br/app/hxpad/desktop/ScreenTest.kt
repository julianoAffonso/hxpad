package br.app.hxpad.desktop

import br.app.hxpad.Away
import br.app.hxpad.RemoteControl
import br.app.hxpad.Words
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The app's screens on a computer, with the made-up unit: nothing here looks at the USB (hxpad.nousb) or at the user's own files (hxpad.home). */
class ScreenTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val remote = remoteOf(app, model)
    private val open = androidx.compose.runtime.mutableStateOf(false)

    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }

    private fun Drawn.settle(name: String? = null) {
        val from = System.nanoTime()
        repeat(40) { render(System.nanoTime() - from); Thread.sleep(16) }
        if (name != null) File(System.getProperty("pictures.dir")).apply { mkdirs() }.resolve("$name.png").writeBytes(render(System.nanoTime() - from).encodeToData()!!.bytes)
    }

    /** the mouse, at a place given in dp */
    private fun Drawn.click(x: Float, y: Float) {
        val at = Offset(x * 2, y * 2)
        sendPointerEvent(PointerEventType.Move, at); sendPointerEvent(PointerEventType.Press, at); sendPointerEvent(PointerEventType.Release, at)
        settle()
    }

    @Test fun `the editor opens on the unit, changes preset and turns a block off`() {
        until("no unit at first") { model.state.value.link == Link.NoUnit }
        val scene = Drawn(1180 * 2, 780 * 2, Density(2f)) { Content(app, model, remote, Words(), open.value, { open.value = it }) }
        scene.settle("waiting")
        open.value = true; scene.settle("remote-off"); open.value = false; scene.settle()
        model.connectDemo()
        until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        scene.settle("editor")
        val was = model.state.value
        val block = was.blocks.first()
        model.setOn(block.cell, !block.on)
        until("the block took it") { model.state.value.let { st -> !st.busy && st.blocks.first { it.cell == block.cell }.on != block.on } }
        scene.click(127f, 200f)
        until("a click on the first block shows its knobs") { model.state.value.selected == block.cell }
        scene.settle("knobs")
        model.changePreset(1)
        until("edits are asked about") { model.state.value.pendingPreset == 1 }
        scene.settle("asked")
        model.answerPending(save = false)
        until("the other preset is there") { model.state.value.let { it.preset == 1 && it.target < 0 } }
        scene.settle("another")
        scene.close()
        assertEquals(Link.Connected, model.state.value.link)
    }

    @Test fun `over the whole screen the knobs have more room than the chain`() {
        val scene = Drawn(1920, 1000, Density(1f)) { Content(app, model, remote, Words(), false, {}) }
        model.connectDemo()
        until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        model.select(model.state.value.blocks.first().cell); scene.settle("editor-whole-screen")
        scene.close()
    }

    /** the list of blocks over a whole screen and on a tablet lying down: columns side by side, and path B out by the Send */
    @Test fun `the list of blocks fills the width, and path B goes to the Send`() {
        for ((name, size) in listOf("computer" to (1920 to 1000), "tablet" to (1280 to 760), "phone" to (412 to 800))) {
            val scene = Drawn(size.first, size.second, Density(1f)) { androidx.compose.material3.MaterialTheme(androidx.compose.material3.darkColorScheme()) { androidx.compose.material3.Surface {
                br.app.hxpad.Browser(model.catalog, model.labels, 3000, 10000, model.catalog.id("HD2_CabMicIr_4x12CaliV30"), {}, {}) } } }
            scene.settle("browser-$name"); scene.close()
        }
        model.connectDemo(); until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        if (model.state.value.blocks.none { it.row == 1 }) { model.startMove(model.state.value.blocks.last().cell); model.moveTo(14); until("on B") { model.state.value.blocks.any { it.row == 1 } } }
        model.setOwnSend(true); until("out by the Send") { model.state.value.ownSend }
        model.selectEnd(br.app.hxpad.HxViewModel.MERGE)
        for ((name, size) in listOf("computer" to (1920 to 1000), "tablet" to (1280 to 760), "phone" to (412 to 800))) {
            val scene = Drawn(size.first, size.second, Density(1f)) { Content(app, model, remote, Words(), false, {}) }
            scene.settle("own-send-$name"); scene.close()
        }
    }

    /** two sizes of one line are told apart by their places; where the firmware has one size, no number is shown */
    @Test fun `one line says how many places it has only where there are two sizes`() {
        model.connectDemo(); until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        model.readRoutes(); until("read") { model.state.value.route != null }
        fun said(on: br.app.hxpad.UiState): Set<String> {
            // the sizes are one line's: nothing on the second
            val state = on.copy(blocks = on.blocks.filter { it.row == 0 })
            val scene = Drawn(1280, 760, Density(1f)) { androidx.compose.material3.MaterialTheme { br.app.hxpad.RoutingDialog(state, {}, {}, model.catalog) } }
            scene.settle()
            fun all(n: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
            return scene.looked { owners -> owners.flatMap { all(it.rootSemanticsNode) }.flatMap { n -> n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } }.toSet() }
                .also { scene.close() }
        }
        fun text(id: Int) = app.getString(id)
        val sizes = setOf(text(br.app.hxpad.R.string.lines_one_8), text(br.app.hxpad.R.string.lines_long)); val one = text(br.app.hxpad.R.string.shape_one)
        val stock = said(model.state.value.copy(runs = br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.STOCK)))
        assertTrue("$stock", one in stock && stock.none { it in sizes })
        val more = said(model.state.value.copy(runs = br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.HXTRA, setOf(br.app.hxpad.core.Firmware.MORE_BLOCKS))))
        assertTrue("$more", one in more && more.containsAll(sizes))
    }

    /** where both paths come in and go out: a custom preset left as it is, then one said in the window's words */
    @Test fun `the routing window says where each path comes from and goes to`() {
        model.connectDemo(); until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        val sizes = listOf("computer" to (1920 to 1000), "tablet" to (1280 to 760), "phone" to (412 to 860), "lying" to (800 to 360))
        fun said(scene: Drawn): String { fun all(n: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
            return scene.looked { owners -> owners.flatMap { all(it.rootSemanticsNode) }.flatMap { n -> n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } }.joinToString("|") } }
        fun pictures(what: String, look: (String) -> Unit = {}) { for ((name, size) in sizes) {
            val scene = Drawn(size.first, size.second, Density(1f)) { androidx.compose.material3.MaterialTheme(androidx.compose.material3.darkColorScheme()) { androidx.compose.material3.Surface {
                br.app.hxpad.RoutingDialog(model.state.value, {}, {}, model.catalog) } } }
            scene.settle("$what-$name"); look(said(scene)); scene.close()
        } }
        val route = { model.state.value.route }
        fun pick(to: br.app.hxpad.core.Wiring) { model.setWiring(to); until("$to") { route()?.wiring == to && !model.state.value.busy } }
        model.readRoutes(); until("read") { route()?.wiring != null }
        // the sample: one side of the Main, a crossover, a line on each side of the Main
        assertEquals(br.app.hxpad.core.Parting.CROSSOVER, route()!!.wiring!!.split)
        pictures("routing-crossover") { assertTrue(it, "Main R" in it && "120 Hz" in it) }
        model.setSplitModel(257); until("a Y") { model.state.value.split?.model == 257 && route()?.wiring?.split == br.app.hxpad.core.Parting.SIDES }
        pictures("routing-one-in")
        for (cell in listOf(1, 2, 7, 8)) { model.remove(cell); until("gone") { model.state.value.let { st -> !st.busy && st.blocks.none { it.cell == cell } } } }
        model.setShape(br.app.hxpad.core.Shape.APART); until("apart") { route()?.wiring?.shape == br.app.hxpad.core.Shape.APART && !model.state.value.busy }
        pick(route()!!.wiring!!.returnFor(br.app.hxpad.core.Side.LEFT).out(true, br.app.hxpad.core.LineOut(br.app.hxpad.core.JackOut.SEND)))
        pictures("routing-apart")
        pick(route()!!.wiring!!.shaped(br.app.hxpad.core.Shape.JOINED)!!); pictures("routing-joined")
        val names = model.state.value.blocks.map { model.catalog.named(it.model)!!.name }
        for (cell in model.state.value.blocks.map { it.cell }) { model.remove(cell); until("gone") { model.state.value.let { st -> !st.busy && st.blocks.none { it.cell == cell } } } }
        model.readRoutes(); until("one line") { route()?.wiring?.let { it.b == null } == true }
        // an empty line is its two ends and the wire: no block's name on it
        pictures("routing-empty") { t -> assertTrue(t, names.none { it in t }) }
        model.setShape(br.app.hxpad.core.Shape.TWO_OUT); pictures("routing-waiting") { t -> assertTrue(t, names.none { it in t }) }
    }

    /** the choice in the mixer's panel, and each path's own end in the chain */
    @Test fun `each path goes to its own side, chosen at the mixer`() {
        model.connectDemo(); until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        model.setSplitModel(257); until("a Y") { model.state.value.split?.model == 257 }
        for (i in listOf(1, 3)) model.setEndValue(br.app.hxpad.HxViewModel.MERGE, i, br.app.hxpad.core.Mp.F32(0.5f))
        model.setWiring(model.state.value.route!!.wiring!!.going(br.app.hxpad.core.ToB.MIXER)!!); until("said") { model.state.value.route?.wiring?.shape.let { it == br.app.hxpad.core.Shape.JOINED } }
        val sizes = listOf("computer" to (1920 to 1000), "tablet" to (1280 to 760), "phone" to (412 to 860))
        fun pictures(what: String) { model.selectEnd(br.app.hxpad.HxViewModel.MERGE); until("the mixer") { model.state.value.end == br.app.hxpad.HxViewModel.MERGE }
            for ((name, size) in sizes) {
                val scene = Drawn(size.first, size.second, Density(1f)) { Content(app, model, remote, Words(), false, {}) }
                scene.settle("$what-$name"); scene.close()
            }
            model.selectEnd(br.app.hxpad.HxViewModel.MERGE) }
        pictures("paths-together")
        model.setWiring(model.state.value.route!!.wiring!!.going(br.app.hxpad.core.ToB.MAIN_RIGHT)!!)
        until("apart") { model.state.value.route?.wiring?.shape == br.app.hxpad.core.Shape.TWO_OUT && !model.state.value.busy }
        pictures("paths-apart")
    }

    /** made up from end to end: another folder, this computer's own address, a unit that is none */
    @Test fun `the remote control shows its code, and who has the unit`() {
        val folder = kotlin.io.path.createTempDirectory("remote").toFile()
        val served = RemoteControl(app.kept("pictures"), { false }, {}, {}, br.app.hxpad.bridge.BridgeOptions(port = 0, bind = "127.0.0.1", announce = false, config = folder, source = br.app.hxpad.bridge.UnitSource.FAKE, updates = false))
        try {
            val scene = Drawn(1180 * 2, 780 * 2, Density(2f)) { Content(app, model, served, Words(), open.value, { open.value = it }) }
            served.set(true); until("it serves") { served.view.value.serving != null }
            open.value = true; scene.settle("remote-on"); open.value = false
            val s = served.view.value.serving!!
            val tablet = br.app.hxpad.core.NetLink("127.0.0.1", s.port, br.app.hxpad.core.PairingCode.parse(s.code)!!, "Galaxy Tab")
            until("told") { served.view.value.device != null }
            scene.settle("remote-away")
            tablet.close(); scene.close()
        } finally { served.close(); folder.deleteRecursively() }
    }

    @Test fun `staying by the clock is said, and the unit is taken back, in a narrow window`() {
        for (pt in listOf(false, true)) {
            val words = Words(pt); val name = if (pt) "pt" else "en"
            val told = Drawn(480 * 2, 400 * 2, Density(2f)) { Content(app, model, remote, words, false, {}, onToldStays = {}) }
            told.settle("told-stays-$name"); told.close()
            val away = Drawn(480 * 2, 400 * 2, Density(2f)) {
                androidx.compose.material3.MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) { androidx.compose.material3.Surface { androidx.compose.runtime.CompositionLocalProvider(br.app.hxpad.platform.LocalContext provides app) { Away(remote, words) } } }
            }
            away.settle("in-use-$name"); away.close()
        }
    }

}
