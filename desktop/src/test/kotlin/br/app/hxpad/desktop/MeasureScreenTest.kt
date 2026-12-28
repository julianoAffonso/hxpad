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
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.Measure
import br.app.hxpad.MeasureDialog
import br.app.hxpad.R
import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Reamp
import br.app.hxpad.core.Wav
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.testApp
import br.app.hxpad.quick
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The measurement's window: what the person is asked, the file chosen through it, start and stop. */
class MeasureScreenTest {
    private val app = testApp()
    private val model = HxViewModel(app).quick()
    private val unit by lazy { br.app.hxpad.Demo.unit(model.catalog, model.settingDefs) }
    private var scene: Drawn? = null
    private var clock = 0L

    @After fun end() { model.measure.stop(); scene?.close(); model.lend() }

    private fun draw(times: Int = 10) = repeat(times) { clock += 16_000_000L; scene!!.render(clock) }
    private fun until(done: () -> Boolean) { val end = System.currentTimeMillis() + 30_000; while (!done()) { assertTrue("${model.measure.status()} ${texts()}", System.currentTimeMillis() < end); draw(1); Thread.sleep(10) } }
    private fun nodes(): List<Pair<String, SemanticsNode>> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene!!.looked { owners -> owners.flatMap { all(it.unmergedRootSemanticsNode) }.map { n -> (n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString { it.text }
            .ifEmpty { n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.joinToString() }) to n } }
    }
    private fun texts() = if (scene == null) emptyList() else nodes().map { it.first }.filter { it.isNotEmpty() }
    private fun tap(at: Offset) { for (what in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene!!.sendPointerEvent(what, at); draw(2) }; draw() }
    private fun tap(text: String) = tap(nodes().firstOrNull { it.first == text }?.second?.boundsInRoot?.center ?: throw AssertionError("no '$text' in ${texts()}"))
    private fun says(id: Int) = app.getString(id) in texts()
    private fun save(name: String) = System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); scene!!.render(clock).encodeToData()?.let { java.io.File(d, "$name.png").writeBytes(it.bytes) } }

    @Test fun `asked, a file chosen, started and stopped, all on the screen`() {
        var played = 0
        model.measure.notHere = { null }      // the window is the same on Windows, where measuring is not offered
        // plays for a while, so the Stop button can be tapped
        model.measure.device = { object : Reamp { override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            played++
            val until = System.currentTimeMillis() + if (played > 1) 20_000 else 0
            while (System.currentTimeMillis() < until) { if (stopped()) throw Reamp.Failed(Reamp.Problem.STOPPED); Thread.sleep(10) }
            val out = dry.copyOf(); return Audio(listOf(out, out))
        } } }
        val wav = java.io.File(app.cacheDir, "reference.wav").apply {
            val x = DrySignal.make()
            writeBytes(Wav.file(ByteBuffer.allocate(4 * x.size).order(ByteOrder.LITTLE_ENDIAN).also { b -> x.forEach { b.putFloat(it) } }.array()))
        }
        scene = Drawn(900, 800, Density(1f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { MeasureDialog(model.measure, pick = { Uri.fromFile(wav) }) } } } }
        model.connectTo { unit.also { it.again() } }
        until { model.state.value.link == Link.Connected && model.state.value.blocks.isNotEmpty() }
        val input = unit.buffer.inputSource
        model.measure.propose("Claude", model.state.value.preset, false, emptyList(), 1)
        draw()
        assertTrue("${texts()}", says(R.string.measure_volume))
        save("measure-ask")
        // without a recording Start does nothing
        tap(app.getString(R.string.measure_start)); assertEquals("waiting_for_person", model.measure.status().getString("state"))
        tap(app.getString(R.string.measure_reference))
        until { "reference.wav" in texts() }
        tap(app.getString(R.string.measure_start))
        until { played > 1 }
        draw()
        save("measure-running")
        assertTrue("${texts()}", says(R.string.measure_wait))
        tap(app.getString(R.string.measure_stop))
        until { model.measure.status().getString("state") == "stopped" }
        draw()
        assertEquals(input, unit.buffer.inputSource)
        tap(app.getString(R.string.close))
        assertTrue("${texts()}", !says(R.string.measure_title))
    }
}
