package br.app.hxpad.desktop

import android.app.Application
import androidx.compose.ui.ImageComposeScene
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
    private val app = Application()
    private val model = HxViewModel(app)

    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }

    private fun ImageComposeScene.settle(name: String? = null) {
        val from = System.nanoTime()
        repeat(40) { render(System.nanoTime() - from); Thread.sleep(16) }
        if (name != null) File(System.getProperty("pictures.dir")).apply { mkdirs() }.resolve("$name.png").writeBytes(render(System.nanoTime() - from).encodeToData()!!.bytes)
    }

    /** the mouse, at a place given in dp */
    private fun ImageComposeScene.click(x: Float, y: Float) {
        val at = Offset(x * 2, y * 2)
        sendPointerEvent(PointerEventType.Move, at); sendPointerEvent(PointerEventType.Press, at); sendPointerEvent(PointerEventType.Release, at)
        settle()
    }

    @Test fun `the editor opens on the unit, changes preset and turns a block off`() {
        until("no unit at first") { model.state.value.link == Link.NoUnit }
        val scene = ImageComposeScene(1180 * 2, 780 * 2, Density(2f)) { Content(app, model) }
        scene.settle("waiting")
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
}
