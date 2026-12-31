package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import br.app.hxpad.Assistant
import br.app.hxpad.AssistantDialog
import br.app.hxpad.AssistantState
import br.app.hxpad.OwnPlayingDialog
import br.app.hxpad.Recorder
import br.app.hxpad.Separator
import br.app.hxpad.core.Audio
import br.app.hxpad.core.Instrument
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.BridgeFinder
import br.app.hxpad.Browser
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.NetConnect
import br.app.hxpad.RemoteControl
import br.app.hxpad.UiState
import br.app.hxpad.Waiting
import br.app.hxpad.Words
import br.app.hxpad.core.Shape
import br.app.hxpad.core.Side
import br.app.hxpad.core.ToB
import br.app.hxpad.core.Wiring
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitSource
import br.app.hxpad.bridge.gui.Serving
import br.app.hxpad.bridge.gui.Mark
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.RoutingDialog
import br.app.hxpad.R
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import br.app.hxpad.Demo
import br.app.hxpad.core.PairingCode
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.Random

/**
 * The computer's own pictures of the help (tools/help_pages.py, the figures marked "pc"), as help/<language>/pc_<screen>.png;
 * tools/screenshots.sh runs it once in each language. The unit is made up, and so are the pairing code, the addresses and the
 * device's name: nothing here serves on the network, looks for anything on it, or reads what the user's own program keeps.
 */
class HelpScreens {
    private val before = Locale.getDefault()
    private val language = if (Resources.portuguese) "pt-BR" else "en"
    // the lists' names follow the computer's own language, as the texts do when no test asks for one
    init { Locale.setDefault(Locale.forLanguageTag(if (language == "en") "en-US" else language)) }
    private val app = testApp()
    private val model = HxViewModel(app)
    private val words = Words()
    private val folder = kotlin.io.path.createTempDirectory("remote").toFile()
    private val remote = RemoteControl(app.kept("pictures"), { false }, {}, {},
        BridgeOptions(port = 0, bind = "127.0.0.1", announce = false, config = folder, source = UnitSource.FAKE, updates = false), presence = { true })

    @After fun back() = Locale.setDefault(before)

    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }

    /** a scene's clock only goes forward: started again at each step, an animation would be asked for a moment before its start */
    private val began = System.nanoTime()
    private fun now() = System.nanoTime() - began

    private fun Drawn.settle() { repeat(40) { render(now()); Thread.sleep(16) } }

    private fun Drawn.save(name: String) {
        settle()
        File(System.getProperty("pictures.dir"), "help/$language").apply { mkdirs() }.resolve("pc_$name.png").writeBytes(render(now()).encodeToData()!!.bytes)
    }

    /** the mouse, at a place given in dp */
    private fun Drawn.click(x: Float, y: Float) {
        val at = Offset(x * 2, y * 2)
        sendPointerEvent(PointerEventType.Move, at); sendPointerEvent(PointerEventType.Press, at); sendPointerEvent(PointerEventType.Release, at)
        settle()
    }

    /** what a click on the words given does, with no mouse over them to leave them lit */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun Drawn.press(words: String) {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        fun says(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.any { words in it.text } == true
        looked { owners -> owners.flatMap { all(it.rootSemanticsNode) }.first { n -> SemanticsActions.OnClick in n.config && all(n).any(::says) }
            .config[SemanticsActions.OnClick].action!!.invoke() }
        settle()
    }

    /** the window as it first opens */
    private fun window(content: @Composable () -> Unit) = Drawn(1180 * 2, 780 * 2, Density(2f)) {
        MaterialTheme(colorScheme = darkColorScheme()) { Surface { content() } }
    }

    private fun program(open: Boolean = false) = window { Content(app, model, remote, words, open, {}) }

    @Suppress("UNCHECKED_CAST")
    private fun show(state: UiState) { (HxViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(model) as MutableStateFlow<UiState>).value = state }

    /** a block as a unit sends it, at its model's defaults */
    private fun block(row: Int, column: Int, name: String): Preset.Block {
        val (id, m) = model.catalog.browser.flatMap { it.second }.first { it.second.name == name }
        val kind = when (m.category) { "delay", "reverb" -> 8; else -> 1 }
        val all = m.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        val kept = br.app.hxpad.core.Firmware.values(m.category, m.knobs.map { it.id }, kind)
        return Preset.Block(row, column, id, -1, kind, true, all.take(kept) + List(maxOf(0, kept - all.size)) { Mp.Bool(true) }, m.knobs.size)
    }

    /** the assistant's window with Tone Builder's section, and the one that records; nothing is downloaded, listened to or recorded */
    @Suppress("UNCHECKED_CAST")
    private fun toneBuilder() {
        fun <T> put(of: Any, value: T) { (of.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(of) as MutableStateFlow<T>).value = value }
        val pt = language != "en"
        val assistant = Assistant(app.kept("pictures-assistant"), { _, _ -> error("nobody calls") }, listOf(0))
        val separator = Separator(File(folder, "separator"), object : Separator.Engine {
            override fun graph() = error("not run"); override fun open(graph: File) = error("not run"); override fun memory(): Long? = null })
        put(assistant, AssistantState(on = true)); put(separator, Separator.State(Separator.Phase.READY))
        model.recorder.kept.keep(Audio(listOf(FloatArray(Audio.RATE))), Instrument.ACOUSTIC_GUITAR, if (pt) "Violão de aço" else "Steel-string", if (pt) "primeiro verso" else "first verse")
        fun dialog(name: String, height: Int, content: @Composable () -> Unit) =
            Drawn(620 * 2, height * 2, Density(2f)) { MaterialTheme(darkColorScheme()) { CompositionLocalProvider(LocalContext provides app) { Surface { content() } } } }.let { it.save(name); it.close() }
        dialog("tone_builder", 830) { AssistantDialog(assistant, null, separator, model.recorder) {} }
        put(model.recorder, Recorder.State(Recorder.Phase.PLAYING, Instrument.ACOUSTIC_GUITAR, level = 0.7f, left = 7))
        dialog("own_playing", 340) { OwnPlayingDialog(model.recorder) }
        put(model.recorder, Recorder.State()); assistant.close()
    }

    /** what the remote control would be saying, without it serving anything */
    @Suppress("UNCHECKED_CAST")
    private fun <T> say(field: String, value: T) {
        (RemoteControl::class.java.getDeclaredField(field).apply { isAccessible = true }.get(remote) as MutableStateFlow<T>).value = value
    }

    /**
     * The presets of the Routing window's pictures, each made by the app itself on the made-up unit (core's FakeUnit): the blocks
     * put in one by one, the paths chosen as the window chooses them, so that what is drawn is what a unit would be told.
     * Cells 1 to 8 are path A, 11 to 18 path B; [split] is the cell the split stands before.
     */
    private class Scene(val preset: String, val split: Int, val blocks: Map<Int, String>, val said: (Wiring) -> Wiring)
    private val scenes = mapOf(
        "empty" to Scene("New Preset", 0, emptyMap()) { it },
        "one_line" to Scene("Rock Lead", 0, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 4 to "Plate")) { it },
        "two" to Scene("Guitar + Bass", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 4 to "Plate",
            11 to "Deluxe Comp", 12 to "Ampeg SVT Nrm", 13 to "8x10 SVT AV")) { it.shaped(Shape.APART)!! },
        "amps" to Scene("Two Amps", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 4 to "Plate",
            11 to "Essex A30", 12 to "2x12 Blue Bell", 13 to "Transistor Tape")) { it.shaped(Shape.TWO_OUT)!! },
        // path B's first cell is free here, and has the Return block of its own
        "joined" to Scene("Two Amps", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 12 to "Essex A30", 13 to "2x12 Blue Bell")) { it.returnFor(Side.LEFT) },
        "send" to Scene("Amp + Pedals", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 11 to "Transistor Tape", 12 to "Plate")) { it.going(ToB.SEND_BOTH)!! },
    )

    private fun routed(name: String, m: HxViewModel): UiState {
        val scene = scenes.getValue(name)
        val unit = Demo.unit(m.catalog, m.settingDefs)
        val half = Mp.F32(0.5f)
        // a preset with no block, its split a Y and the mixer's two pans in the middle
        val sample = FakeUnit.sample()
        val empty = sample.blocks.fold(sample) { p, b -> p.withoutAssignments(b.cell).withoutBlock(b.cell) }
        val mixer = empty.routing(Preset.MERGE)!!
        // the mixer flat: nothing of the sample's levels, polarity or footswitch on it
        val flat = mixer.values.mapIndexed { i, v -> when { i == 1 || i == 3 -> half; v is Mp.Bool -> Mp.Bool(false); else -> Mp.F32(0f) } }
        unit.store(12, scene.preset, empty.withoutAssignments(Preset.MERGE).withSplit(257, listOf(half, half, Mp.Bool(false)))
            .withRouting(Preset.MERGE, mixer.model, flat)
            .withEndValues(9, listOf(half, empty.endValues(9)[1])).withInputSource(1))
        fun until(what: String, done: () -> Boolean) {
            val end = System.currentTimeMillis() + 20_000
            while (!done()) { assertTrue("$name: $what (${m.state.value.message})", System.currentTimeMillis() < end); Thread.sleep(20) }
        }
        m.connectTo { unit }
        until("connected") { m.state.value.link == Link.Connected && !m.state.value.busy }
        m.selectPreset(12)
        until("the preset") { m.state.value.let { it.preset == 12 && !it.busy } }
        val ids = m.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        for ((cell, block) in scene.blocks) {
            m.setModel(cell, ids.getValue(block))
            until("$block on $cell") { m.state.value.let { st -> !st.busy && st.blocks.any { it.cell == cell } } }
        }
        if (scene.split > 0) {
            unit.buffer = unit.buffer.withRoutingPosition(Preset.SPLIT, scene.split)
            m.readRoutes()
            until("the split") { m.state.value.let { !it.busy && it.splitAt == scene.split } }
        }
        m.readRoutes()
        until("read") { m.state.value.route?.wiring != null }
        val to = scene.said(m.state.value.route!!.wiring!!)
        m.setWiring(to)
        until("routed") { m.state.value.let { !it.busy && it.route?.wiring == to } }
        // past the first cell of path A, so that a block's knobs are under the window
        if (2 in scene.blocks) m.select(2)
        until("selected") { !m.state.value.busy }
        return m.state.value.copy(names = List(126) { if (it == 12) scene.preset else "New Preset" }, modified = true,
            canUndo = true, snapshots = (if (scene.blocks.isEmpty()) listOf("Snapshot 1", "Snapshot 2", "Snapshot 3") else listOf("Clean", "Crunch", "Lead")).map { Preset.Snapshot(it, true) },
            snapshot = if (scene.blocks.isEmpty()) 0 else 2, message = "", notice = "")
    }

    /** the Routing window over the editor, as the IN opens it */
    private fun routingPictures() {
        for (name in listOf("one_line", "two", "amps", "send")) {
            val m = HxViewModel(app)
            val state = routed(name, m)
            (HxViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(m) as MutableStateFlow<UiState>).value = state
            window { Content(app, m, remote, words, false, {}); RoutingDialog(state, {}, {}, m.catalog) }.let {
                it.save("routing_$name"); it.close()
            }
            m.takeBack()
        }
    }

    /** the icon of the Mac's menu bar as the system paints it on a dark bar, in the order of the help's icons: waiting, connected, no unit, problem */
    private fun barPicture() {
        val scale = 6
        val icons = Mark.entries.map { BarPicture.image(it, scale.toDouble(), true) }
        val gap = 16 * scale
        val w = gap + icons.size * (BarPicture.MAC_WIDTH * scale + gap); val h = BarPicture.MAC_HEIGHT * scale + gap
        val sheet = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.color = java.awt.Color(0x262626); g.fillRect(0, 0, w, h)
        icons.forEachIndexed { i, icon ->
            for (y in 0 until icon.height) for (x in 0 until icon.width) icon.setRGB(x, y, icon.getRGB(x, y) or 0xFFFFFF)
            g.drawImage(icon, gap + i * (BarPicture.MAC_WIDTH * scale + gap), gap / 2, null)
        }
        g.dispose()
        javax.imageio.ImageIO.write(sheet, "png", File(System.getProperty("pictures.dir"), "help/$language").apply { mkdirs() }.resolve("pc_bar.png"))
    }

    @Test fun pictures() {
        barPicture()
        // a session with the made-up unit, and no bar that says it is a demonstration
        model.connectTo { Demo.unit(model.catalog, model.settingDefs).also { it.again() } }
        until("connected") { model.state.value.link == Link.Connected && !model.state.value.busy }
        // a preset of the pictures' own over what that unit holds, as HelpPictures.kt's: the same names and the same chain
        val songs = listOf("Clean Start", "Funk Rhythm", "Blues Edge", "Sunday Morning", "Indie Jangle", "Slap Echo", "Big Ballad", "Drop D Riff", "Country Snap", "Shoegaze Wall",
            "Acoustic Sim", "Rock Rhythm", "Rock Lead", "Ambient Swell", "Octave Fuzz", "Bass DI")
        val editor = model.state.value.let { st -> st.copy(preset = 12, name = "Rock Lead", names = List(st.names.size) { songs.getOrElse(it) { "New Preset" } },
            modified = true, canUndo = true, dsp = 6140, volume = 0.75f, volumeControls = 1, selected = 3, snapshot = 2,
            snapshots = listOf("Clean", "Crunch", "Lead").map { Preset.Snapshot(it, true) },
            blocks = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate").mapIndexed { i, n -> block(0, i, n) },
            split = null, merge = null, splitAt = 0, mergeAt = 9, ownSend = false, end = 0, switches = emptyList(), controllers = emptyList(), apart = emptySet()) }
        show(editor)
        program().let { scene ->
            scene.save("editor")
            scene.click(MENU_X, MENU_Y)
            scene.save("menu")
            scene.close()
        }

        // the list of blocks over the editor it is opened from
        val starred = model.catalog.browser.flatMap { it.second }.filter { it.second.name in setOf("Scream 808", "Deluxe Comp", "Plate", "Transistor Tape", "Chorus", "Glitz", "Hall", "Minotaur") }.map { it.second.symbol }.toSet()
        window { androidx.compose.runtime.CompositionLocalProvider(br.app.hxpad.platform.LocalContext provides app) { br.app.hxpad.SideList(br.app.hxpad.MODELS_WIDE, {}, { Browser(model.catalog, model.labels, 6140, br.app.hxpad.core.Firmware.LIMIT, null, {}, {}, favourites = starred) }) {
            br.app.hxpad.Editor(editor, model, onPresets = {}, onBrowse = {}, onSettings = {}, onAbout = {}, onMeters = {}, onBackup = {}, onPickFile = {}, onTone = {}) } } }.let { it.save("models"); it.close() }

        // the remote control: on, with a code that is the same each run and nobody's, and an address of a home network's kind
        val code = PairingCode.random(object : java.security.SecureRandom() {
            private val r = Random(7)
            override fun nextInt(bound: Int) = r.nextInt(bound)
        }).text
        // its own thread ends first: it would serve for real once told it is on
        remote.close()
        val serving = Serving("192.168.0.10", BridgeWire.PORT, true, code, "hxpad://bridge?a=192.168.0.10&c=$code")
        val view = ViewState(serving = serving, unit = UnitPresence.PRESENT)
        say("_view", view); say("_on", true)
        program(open = true).let { it.save("remote"); it.close() }
        say("_view", view.copy(device = "Tablet")); say("_away", true)
        program().let { it.save("away"); it.close() }
        say("_away", false); say("_on", false)

        toneBuilder()

        // path B out by the Send, the mixer chosen
        HxViewModel(app).let { m ->
            val state = routed("send", m).copy(end = HxViewModel.MERGE, selected = 0)
            (HxViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(m) as MutableStateFlow<UiState>).value = state
            window { Content(app, m, remote, words, false, {}) }.let { it.save("own_send"); it.close() }
            m.takeBack()
        }

        // "Connect over the network", with one other computer found: the look for real ones is one that finds nothing here
        BridgeFinder::class.java.getDeclaredField("os").apply { isAccessible = true }.set(model.bridgeFinder, Os.LINUX)
        window { Waiting(UiState(link = Link.NoUnit), {}, {}, {}, onRemote = {}, onDemo = {}); androidx.compose.runtime.CompositionLocalProvider(LocalContext provides app) { NetConnect(model) {} } }.let { scene ->
            scene.settle()
            model.bridgeFinder.found.value = listOf(BridgeFinder.Found("HXpad (studio)", "192.168.0.10", BridgeWire.PORT, "made-up"))
            scene.save("network")
            scene.close()
        }
        routingPictures()
        folder.deleteRecursively()
    }

    private companion object { const val MENU_X = 1150f; const val MENU_Y = 30f }
}
