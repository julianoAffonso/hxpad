package br.app.hxpad.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import br.app.hxpad.BridgeFinder
import br.app.hxpad.Browser
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.NetConnect
import br.app.hxpad.UiState
import br.app.hxpad.Waiting
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitSource
import br.app.hxpad.bridge.gui.Serving
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.core.BridgeWire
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

    private fun ImageComposeScene.settle() { val from = System.nanoTime(); repeat(40) { render(System.nanoTime() - from); Thread.sleep(16) } }

    private fun ImageComposeScene.save(name: String) {
        settle()
        File(System.getProperty("pictures.dir"), "help/$language").apply { mkdirs() }.resolve("pc_$name.png").writeBytes(render(System.nanoTime()).encodeToData()!!.bytes)
    }

    /** the mouse, at a place given in dp */
    private fun ImageComposeScene.click(x: Float, y: Float) {
        val at = Offset(x * 2, y * 2)
        sendPointerEvent(PointerEventType.Move, at); sendPointerEvent(PointerEventType.Press, at); sendPointerEvent(PointerEventType.Release, at)
        settle()
    }

    /** the window as it first opens */
    private fun window(content: @Composable () -> Unit) = ImageComposeScene(1180 * 2, 780 * 2, Density(2f)) {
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

    /** what the remote control would be saying, without it serving anything */
    @Suppress("UNCHECKED_CAST")
    private fun <T> say(field: String, value: T) {
        (RemoteControl::class.java.getDeclaredField(field).apply { isAccessible = true }.get(remote) as MutableStateFlow<T>).value = value
    }

    @Test fun pictures() {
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

        // the list of blocks over the window: columns side by side
        val starred = model.catalog.browser.flatMap { it.second }.filter { it.second.name in setOf("Scream 808", "Deluxe Comp", "Plate", "Transistor Tape", "Chorus", "Glitz", "Hall", "Minotaur") }.map { it.second.symbol }.toSet()
        window { Browser(model.catalog, model.labels, 6140, br.app.hxpad.core.Firmware.LIMIT, null, {}, {}, favourites = starred) }.let { it.save("models"); it.close() }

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

        // path B out by the Send
        show(editor.copy(blocks = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus").mapIndexed { i, n -> block(0, i, n) } + listOf("Minotaur", "Glitz").mapIndexed { i, n -> block(1, i + 2, n) },
            split = Preset.Routing(257, emptyList()), merge = Preset.Routing(151, emptyList()), splitAt = 2, mergeAt = 6, ownSend = true, selected = 0, end = HxViewModel.MERGE))
        program().let { it.save("own_send"); it.close() }

        // "Connect over the network", with one other computer found: the look for real ones is one that finds nothing here
        BridgeFinder::class.java.getDeclaredField("os").apply { isAccessible = true }.set(model.bridgeFinder, Os.LINUX)
        window { Waiting(UiState(link = Link.NoUnit), {}, {}, {}, onRemote = {}, onDemo = {}); NetConnect(model) {} }.let { scene ->
            scene.settle()
            model.bridgeFinder.found.value = listOf(BridgeFinder.Found("HXpad bridge (studio)", "192.168.0.10", BridgeWire.PORT, "made-up"))
            scene.save("network")
            scene.close()
        }
        folder.deleteRecursively()
    }

    private companion object { const val MENU_X = 1150f; const val MENU_Y = 30f }
}
