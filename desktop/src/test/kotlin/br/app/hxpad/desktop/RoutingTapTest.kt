package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.R
import br.app.hxpad.RoutingDialog
import br.app.hxpad.core.JackIn
import br.app.hxpad.core.JackOut
import br.app.hxpad.core.LineIn
import br.app.hxpad.core.LineOut
import br.app.hxpad.core.Parting
import br.app.hxpad.core.Shape
import br.app.hxpad.core.Side
import br.app.hxpad.core.Wiring
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Routing window by the pointer: each tap lands where the jack, the name or the button is drawn, and the demo's unit does what it says. */
class RoutingTapTest {
    private val app = testApp()
    private val model = HxViewModel(app)
    private val w: Wiring? get() = model.state.value.route?.wiring
    private var scene: Drawn? = null
    private var clock = 0L

    @After fun end() { scene?.close(); model.lend() }

    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000
        while (!done()) { assertTrue("$what: $w, ${model.state.value.message}, ${words()}", System.currentTimeMillis() < end); draw(1); Thread.sleep(10) } }
    private fun draw(times: Int = 30) = repeat(times) { clock += 16_000_000L; scene?.render(clock) }
    private fun text(id: Int, vararg of: Any) = app.getString(id, *of)

    private class Seen(val said: String, val state: String?, val at: Rect)
    private fun seen(): List<Seen> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        return scene!!.looked { owners -> owners.flatMap { all(it.rootSemanticsNode) }.map { n ->
            Seen(n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.joinToString().ifEmpty { n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString { it.text } },
                if (SemanticsProperties.StateDescription in n.config) n.config[SemanticsProperties.StateDescription] else null, n.boundsInRoot) } }
    }
    private fun words() = scene?.let { seen().map { s -> s.said }.filter { it.isNotEmpty() } }
    private fun find(said: String) = seen().firstOrNull { it.said == said } ?: throw AssertionError("no '$said' in ${words()}")
    /** the pointer pressed and let go in the middle of it */
    private fun tap(said: String) {
        draw(); val at = find(said).at.center
        for (what in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene!!.sendPointerEvent(what, at); draw(2) }
        scene!!.sendPointerEvent(PointerEventType.Move, Offset.Zero); draw()
    }

    private fun open(width: Int, height: Int) {
        if (model.state.value.link != Link.Connected) { model.connectDemo(); until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy } }
        model.readRoutes(); until("read") { w != null && !model.state.value.busy }
        scene?.close()
        scene = Drawn(width, height, Density(1f)) { MaterialTheme(darkColorScheme()) { Surface {
            val st by model.state.collectAsState(); RoutingDialog(st, model::setWiring, {}, model.catalog, onShape = model::setShape, onLines = model::setLines) } } }
        draw()
    }
    private fun jack(name: String, of: Int, line: String) = "$name, " + text(of, line)
    private fun name(pair: String, of: Int, line: String) = text(R.string.route_jack_both, pair, text(of, line))
    private fun line(letter: String) = text(R.string.route_line, letter)
    private val both get() = text(R.string.route_line_both)
    /** the tab a phone has where a wide window shows both */
    private fun look(outs: Boolean) = tap(text(if (outs) R.string.route_out else R.string.route_in))
    private fun shows(want: Wiring) { until("$want") { w == want && !model.state.value.busy }; draw() }

    private val sizes = listOf(1280 to 800, 412 to 860, 800 to 360)

    @Test fun `a jack is turned off and on, the last one stays, and the name takes both`() { for ((x, y) in sizes) {
        open(x, y); val start = w!!; assertEquals(Side.RIGHT, start.a.from.side); assertEquals(Parting.CROSSOVER, start.split)
        val l = jack("Main L", R.string.route_in_of, both); val r = jack("Main R", R.string.route_in_of, both)
        assertEquals(text(R.string.route_jack_on), find(r).state); assertEquals(text(R.string.route_jack_off), find(l).state)
        tap(r); assertTrue("${words()}", text(R.string.route_last_jack) in words()!!); assertEquals(start, w)
        tap(l); shows(start.intoBoth(LineIn(JackIn.MAIN))); assertEquals(text(R.string.route_jack_on), find(l).state)
        tap(r); shows(start.intoBoth(LineIn(JackIn.MAIN, Side.LEFT)))
        tap(name("Main L/R", R.string.route_in_of, both)); shows(start.intoBoth(LineIn(JackIn.MAIN)))
        tap(l); shows(start)
        // the ends of line B: another pair by one jack, then by its name
        look(true); val sendL = jack("Send L", R.string.route_out_of, line("B"))
        tap(sendL); shows(start.out(true, LineOut(JackOut.SEND, Side.LEFT)))
        tap(name("Send L/R", R.string.route_out_of, line("B"))); shows(start.out(true, LineOut(JackOut.SEND)))
        tap(jack("Main R", R.string.route_out_of, line("B"))); shows(start)
    } }

    @Test fun `a dimmed jack says why and changes nothing`() { for ((x, y) in sizes) {
        open(x, y); val start = w!!
        look(true); tap(jack("Send L", R.string.route_out_of, line("B"))); val sent = start.out(true, LineOut(JackOut.SEND, Side.LEFT)); shows(sent)
        val a = jack("Send R", R.string.route_out_of, line("A")); assertEquals(text(R.string.route_jack_not), find(a).state)
        tap(a); assertTrue("${words()}", text(R.string.route_send_taken) in words()!!); assertEquals(sent, w)
        tap(name("Send L/R", R.string.route_out_of, line("A"))); assertTrue("${words()}", text(R.string.route_send_taken) in words()!!); assertEquals(sent, w)
        tap(jack("Main R", R.string.route_out_of, line("B"))); shows(start); assertTrue("the reason goes with what it was said of", text(R.string.route_send_taken) !in words()!!)
    } }

    /** a crossover gives way to a Y only when the player says so */
    @Test fun `a change of split is asked first, and no leaves it all as it was`() { for ((x, y) in sizes) {
        open(x, y)
        // nothing before the split, or a side for each line would be refused for it
        if (w!!.split != Parting.CROSSOVER) model.undo().also { until("the crossover back") { w?.split == Parting.CROSSOVER && !model.state.value.busy } }
        for (cell in listOf(1, 2)) if (model.state.value.blocks.any { it.cell == cell }) { model.remove(cell); until("gone") { model.state.value.let { s -> !s.busy && s.blocks.none { it.cell == cell } } } }
        draw(); val start = w!!; assertEquals(Parting.CROSSOVER, start.split); val apart = text(R.string.shape_apart); val asks = text(R.string.route_y_title)
        tap(apart); assertTrue("${words()}", asks in words()!!); assertEquals(start, w)
        tap(text(R.string.cancel)); assertTrue(asks !in words()!!); assertEquals(start, w); assertEquals(258, model.state.value.split?.model)
        tap(apart); tap(text(R.string.route_y_do)); until("a Y") { w?.shape == Shape.APART && !model.state.value.busy }
        assertEquals(Parting.SIDES, w!!.split); assertEquals(257, model.state.value.split?.model)
    } }

    @Test fun `every jack and every name has room for a finger`() { for ((x, y) in sizes + listOf(360 to 740, 320 to 740)) for (outs in listOf(false, true)) {
        open(x, y); look(outs)
        val of = if (outs) R.string.route_out_of else R.string.route_in_of; val lines = if (outs) listOf(line("A"), line("B")) else listOf(both)
        val names = if (outs) listOf("Main", "Send") else listOf("Main", "Return")
        for (l in lines) for (n in names) {
            val all = listOf(find(name("$n L/R", of, l)), find(jack("$n L", of, l)), find(jack("$n R", of, l)))
            for (s in all) assertTrue("${s.said} at $x by $y: ${s.at}", s.at.width >= 48f && s.at.height >= 48f)
        }
    } }

    /** The three pairs of a line stood two and one, with nothing beside the last, and line B was out of sight. */
    @Test fun `a phone standing has a line's inputs side by side and both lines in sight`() {
        for ((x, y) in listOf(360 to 740, 320 to 740)) {
            open(x, y)
            // nothing before the split, which would take both sides
            for (cell in listOf(1, 2)) if (model.state.value.blocks.any { it.cell == cell }) { model.remove(cell); until("gone") { model.state.value.let { s -> !s.busy && s.blocks.none { it.cell == cell } } } }
            if (w!!.shape != Shape.TWO_IN) { model.setWiring(w!!.shaped(Shape.TWO_IN)!!); until("two in") { w?.shape == Shape.TWO_IN && !model.state.value.busy }; draw() }
            System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); java.io.File(d, "routing-standing-$x.png").writeBytes(scene!!.render(clock).encodeToData()!!.bytes) }
            val lines = listOf("A", "B").map { l -> listOf("Main L", "Main R", "Return L", "Return R", "USB 5", "USB 6").map { find(jack(it, R.string.route_in_of, line(l))).at } }
            for (l in lines) { assertEquals("$x: $l", 1, l.map { it.top }.distinct().size); assertTrue("$x: $l", l.zipWithNext().all { (a, b) -> a.right <= b.left } && l.first().left < 24f && l.last().right > x - 24f) }
            assertTrue("line B's are not cut", lines[1].all { it.height >= 48f && it.bottom <= y })
        }
    }

    /** With the split's long name the ends of the drawing were cut on phones of 360 dp and less. */
    @Test fun `the drawing shows both ends on the narrowest phones, with a crossover or a dynamic split`() { for (x in listOf(412, 360, 320)) {
        for (shape in listOf(Shape.TWO_OUT, Shape.JOINED)) {
        open(x, 780); assertEquals(Parting.CROSSOVER, w!!.split); if (w!!.shape != shape) { model.setShape(shape); until("$shape") { w?.shape == shape && !model.state.value.busy }; draw() }
        val parts = scene!!.looked { owners -> fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
            owners.flatMap { all(it.unmergedRootSemanticsNode) }.filter { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == "Crossover" || it.text == "Mixer" || it.text.startsWith("Main") } }
                .map { n -> n.config[SemanticsProperties.Text].first().text to (n.positionInRoot.x to n.positionInRoot.x + n.size.width) } }
        System.getProperty("pictures.dir")?.let { d -> java.io.File(d).mkdirs(); java.io.File(d, "routing-$x-$shape.png").writeBytes(scene!!.render(clock).encodeToData()!!.bytes) }
        val last = parts.first { it.first == (if (shape == Shape.JOINED) "Mixer" else "Crossover") }.second
        assertTrue("$x $shape: $parts", parts.any { it.first == "Crossover" } && parts.any { it.first.startsWith("Main") && it.second.first >= last.second } && parts.all { it.second.first >= 16f && it.second.second <= x - 16f })
        }
    } }
}
