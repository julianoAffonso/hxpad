@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.JackIn
import br.app.hxpad.core.LineIn
import br.app.hxpad.core.Shape
import br.app.hxpad.core.Side
import br.app.hxpad.core.ToB
import br.app.hxpad.core.Wiring
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PHONE = "w360dp-h740dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-mdpi"

/**
 * The pictures of the help (tools/help_pages.py): the same screens on a tablet and on a phone, in Portuguese and in English,
 * as help/<language>/<device>_<screen>.png. The unit in them is made up, with Line 6's firmware unless the screen is one only a
 * customised firmware has: no preset, IR or address of anybody's is in the help.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TABLET, application = android.app.Application::class)
class HelpPictures {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val stock by lazy { HxViewModel(app) }
    private val custom by lazy { HxViewModel(app).also { it.use(HXTRA) } }
    /** HXtra with its Bassist block, which only a build that lists it is offered. */
    private val bassist by lazy { HxViewModel(app).also { it.use(HXTRA.copy(kind = Firmware.Kind.HXTRA, features = setOf(Firmware.BASSIST))) } }

    private val songs = listOf("Clean Start", "Funk Rhythm", "Blues Edge", "Sunday Morning", "Indie Jangle", "Slap Echo", "Big Ballad", "Drop D Riff", "Country Snap", "Shoegaze Wall",
        "Acoustic Sim", "Rock Rhythm", "Rock Lead", "Ambient Swell", "Octave Fuzz", "Bass DI")

    private fun preset(m: HxViewModel, first: List<String>, second: List<String> = emptyList(), selected: Int = 0, max: Int = 8): UiState {
        val ids = m.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first } + ("IR" to 149)
        fun block(row: Int, column: Int, what: String): Preset.Block {
            val id = ids.getValue(what); val model = m.catalog[id]!!
            return Preset.Block(row, column, id, -1, kindOf(model), column != 3 || row == 1, valuesOf(model), model.knobs.size)
        }
        fun pick(id: Int, vararg text: String) = m.settingDefs.firstOrNull { it.id == id }?.options?.firstOrNull { it.second in text }?.let { mapOf(id to Mp.Int(it.first.toLong())) }.orEmpty()
        val settings = m.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options.first().first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(((d.min ?: 0f) + (d.max ?: 1f)) / 2); else -> Mp.Int((d.min ?: 0f).toLong()) } }
        return UiState(link = Link.Connected, runs = m.state.value.runs, preset = 12, name = "Rock Lead", modified = true, canUndo = true, dsp = 6140, volume = 0.75f, volumeControls = 1, tempo = 120f,
            names = List(126) { songs.getOrElse(it) { "New Preset" } }, maxBlocks = max, selected = selected,
            blocks = first.mapIndexed { i, n -> block(0, i, n) } + second.mapIndexed { i, n -> block(1, i + 2, n) },
            snapshots = listOf("Clean", "Crunch", "Lead").map { Preset.Snapshot(it, true) }, snapshot = 2, irs = listOf(Session.Ir(0, "4x12 SM57"), Session.Ir(1, "2x12 Ribbon"), Session.Ir(2, "1x12 Open Back")),
            split = if (second.isEmpty()) null else Preset.Routing(257, emptyList()), merge = if (second.isEmpty()) null else Preset.Routing(151, emptyList()),
            splitAt = if (second.isEmpty()) 0 else 2, mergeAt = if (second.isEmpty()) 9 else 6,
            switches = listOf(Preset.Switch(0, 0, 1, 1, "Scream 808", "", false), Preset.Switch(1, 1, 1, 4, "Chorus", "", false)),
            commands = List(13) { Preset.Command(it, when (it) { 0 -> 18; 7 -> 2; 11 -> 3; else -> 0 }, when (it) { 0 -> listOf(1, 64, 127, 0); 7 -> listOf(16, 80, 0, 127, 1); 11 -> listOf(0, 11, 0, 127); else -> emptyList() }) },
            // the Global EQ with something to draw
            settings = settings + mapOf(153 to Mp.F32(0f), 203 to Mp.Bool(true), 199 to Mp.F32(80f), 192 to Mp.F32(3f), 190 to Mp.F32(120f), 191 to Mp.F32(0.7f),
                195 to Mp.F32(-4.5f), 193 to Mp.F32(800f), 194 to Mp.F32(1.4f), 198 to Mp.F32(2.5f), 196 to Mp.F32(6000f), 197 to Mp.F32(0.7f), 200 to Mp.F32(12000f)).filterKeys { it in settings } +
                (if (m === custom) pick(210, "PresetDn") + pick(211, "FS6") + pick(212, "FS4") + pick(252, "0.7 s") else emptyMap()),
            writesOwnSettings = m === custom)
    }
    private val chain = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate")
    @Composable private fun EditorOf(st: UiState, m: HxViewModel = stock) = Editor(st, m, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})
    @Composable private fun CommandsOf(st: UiState, m: HxViewModel, start: Int = -1, held: Boolean = false) =
        CommandCenter(st, m.labels, m.settingDefs, blockRefs(st, m.catalog), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }), {}, start, held, false)
    @Composable private fun InstallOf(st: InstallState) = Column {
        ScreenTitle(stringResource(R.string.install_title), {})
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { InstallBody(st, {}, {}, {}, {}, true, "192.168.0.10") }
    }

    /**
     * The presets of the Routing window's pictures, each made by the app itself on the made-up unit (core's FakeUnit): the blocks
     * put in one by one, the paths chosen as the window chooses them, so that what is drawn is what a unit would be told.
     * Cells 1 to 8 are path A, 11 to 18 path B; [split] is the cell the split stands before.
     */
    private class Scene(val preset: String, val split: Int, val blocks: Map<Int, String>, val said: (Wiring) -> Wiring)
    private val scenes = mapOf(
        "empty" to Scene("New Preset", 0, emptyMap()) { it },
        // the instrument in the R alone: the Pan block that takes is put by the app
        "side" to Scene("Rock Lead", 0, mapOf(2 to "Scream 808", 3 to "US Deluxe Nrm", 4 to "1x12 US Deluxe", 5 to "Plate")) { it.into(false, LineIn(JackIn.MAIN, Side.RIGHT)) },
        "one_line" to Scene("Rock Lead", 0, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 4 to "Plate")) { it },
        "two" to Scene("Guitar + Bass", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 4 to "Plate",
            11 to "Deluxe Comp", 12 to "Ampeg SVT Nrm", 13 to "8x10 SVT AV")) { it.shaped(Shape.APART)!! },
        "amps" to Scene("Two Amps", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 4 to "Plate",
            11 to "Essex A30", 12 to "2x12 Blue Bell", 13 to "Transistor Tape")) { it.shaped(Shape.TWO_OUT)!! },
        // path B's first cell is free here, and has the Return block of its own
        "joined" to Scene("Two Amps", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 12 to "Essex A30", 13 to "2x12 Blue Bell")) { it.returnFor(Side.LEFT) },
        "send" to Scene("Amp + Pedals", 1, mapOf(1 to "Scream 808", 2 to "US Deluxe Nrm", 3 to "1x12 US Deluxe", 11 to "Transistor Tape", 12 to "Plate")) { it.going(ToB.SEND_BOTH)!! },
    )

    private val routedStates = HashMap<String, Pair<HxViewModel, UiState>>()
    private fun routed(name: String) = routedStates.getOrPut(name) {
        val scene = scenes.getValue(name)
        val m = HxViewModel(app).quick()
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
        val state = m.state.value.copy(names = List(126) { if (it == 12) scene.preset else songs.getOrElse(it) { "New Preset" } }, modified = true,
            canUndo = true, snapshots = (if (scene.blocks.isEmpty()) listOf("Snapshot 1", "Snapshot 2", "Snapshot 3") else listOf("Clean", "Crunch", "Lead")).map { Preset.Snapshot(it, true) },
            snapshot = if (scene.blocks.isEmpty()) 0 else 2, message = "", notice = "")
        m.takeBack()
        m to state
    }
    /** the demonstration with its presets marked and one of its two instruments read, before anything is measured */
    private val matching by lazy {
        val m = HxViewModel(app).quick()
        fun until(what: String, done: () -> Boolean) {
            val end = System.currentTimeMillis() + 20_000
            while (!done()) { assertTrue("equalize: $what", System.currentTimeMillis() < end); Thread.sleep(20) }
        }
        m.connectDemo()
        until("connected") { m.state.value.let { it.link == Link.Connected && !it.busy && it.names.isNotEmpty() } }
        val eq = m.equalizer
        eq.settleMs = 0
        eq.open()
        eq.read(eq.state.value.instruments[0].id)
        until("read") { eq.state.value.let { it.reading == null && it.instruments[0].strength != null } }
        for (slot in listOf(0, 1, 3)) eq.mark(slot, true)
        eq.outputs(Equalizer.Outputs.EACH)
        m
    }
    /** the Routing window over the editor, as the IN opens it; [act] is what is tapped in it before the picture */
    private fun routingShot(name: String, scene: String, act: () -> Unit = {}) = Shot(name, act) {
        val (m, st) = routed(scene)
        EditorOf(st, m)
        RoutingDialog(st, {}, {}, m.catalog)
    }
    /** the outputs in sight: a tab on a phone, where a wide screen has both side by side */
    private fun outputs() { compose.onAllNodes(hasText(say(R.string.route_out)))[0].performClick(); compose.waitForIdle() }
    /** a panel of the editor under one of those presets: the input, the split or the mixer chosen */
    private fun panel(name: String, scene: String, end: Int) = Shot(name) { val (m, st) = routed(scene); EditorOf(st.copy(end = end, selected = 0), m) }

    private class Shot(val name: String, val act: () -> Unit = {}, val content: @Composable () -> Unit)
    private fun say(id: Int) = app.getString(id)
    private fun said(id: Int) = compose.onNodeWithContentDescription(say(id))
    private fun text(id: Int) = compose.onNodeWithText(say(id))

    private fun shots(): List<Shot> {
        val edit = preset(stock, chain, selected = 3)
        custom.load.value = 58
        val hxf = Uri.EMPTY to "HX_Stomp_v3.80.0.hxf"
        // made before anything is drawn (a drawing made again would delete them under the reader), with fixed dates, so the
        // picture changes only when the screen does
        Demo.copies(stock.kept)
        stock.keptCopies().forEachIndexed { n, c -> c.file.setLastModified(1_767_100_000_000L - n * 86_400_000L) }
        stock.bridges.remember(Bridges.Bridge("HXpad (studio)", "192.168.0.10", BridgeWire.PORT, "0123A-BCDEF-GHJKM-NPQRS-TVWXY"))
        val starred = stock.catalog.browser.flatMap { it.second }.filter { it.second.name in setOf("Scream 808", "Plate", "Transistor Tape") }.map { it.second.symbol }.toSet()
        // two paths, with one of the chain's ends chosen
        fun ends(end: Int) = preset(stock, listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus"), listOf("Minotaur", "Glitz")).copy(end = end)
        val cabs = preset(stock, chain, selected = 3).let { st ->
            val (one, two) = listOf("HD2_CabMicIr_4x12CaliV30", "HD2_CabMicIr_4x12Greenback25").map { stock.catalog.paired(stock.catalog.id(it)!!) }
            st.copy(blocks = st.blocks.map { b -> if (b.cell != 3) b else b.copy(model = one, secondModel = two, kind = kindOf(stock.catalog[one]!!),
                values = valuesOf(stock.catalog[one]!!), shown = stock.catalog[one]!!.knobs.size, second = valuesOf(stock.catalog[two]!!)) })
        }
        return listOf(
            Shot("connect") { Waiting(UiState(link = Link.NoUnit), {}, {}, {}, onDemo = {}) },
            Shot("network") { NetConnect(stock) {} },
            Shot("editor") { EditorOf(edit) },
            Shot("two_paths") { EditorOf(preset(stock, listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus"), listOf("Minotaur", "Glitz"), selected = 3)) },
            Shot("models") { SideList(MODELS_WIDE, {}, { Browser(stock.catalog, stock.labels, 6140, br.app.hxpad.core.Firmware.LIMIT, null, {}, {}, favourites = starred) }) { EditorOf(edit) } },
            Shot("block_menu", { said(R.string.block_more).performClick() }) { EditorOf(edit) },
            Shot("control", { compose.onNodeWithText("Drive").performScrollTo().performClick(); compose.onNodeWithText("EXP 1").performScrollTo().performClick() }) { EditorOf(edit) },
            Shot("midi_learn", { compose.onNodeWithText("Drive").performScrollTo().performClick(); compose.onNodeWithText("MIDI CC").performScrollTo().performClick(); text(R.string.learn).performScrollTo().performClick() }) { EditorOf(edit) },
            Shot("split_modes", { text(R.string.split_mode).performClick() }) { EditorOf(ends(HxViewModel.SPLIT)) },
            panel("path_b", "joined", HxViewModel.MERGE),
            panel("own_send", "send", HxViewModel.MERGE),
            Shot("two_cabs") { EditorOf(cabs) },
            panel("routing_in", "empty", HxViewModel.IN),
            routingShot("routing_one_line", "one_line"),
            routingShot("routing_two", "two"),
            routingShot("routing_amps", "amps") { outputs() },
            routingShot("routing_send", "send") { outputs() },
            routingShot("routing_side", "side"),
            routingShot("routing_return", "joined"),
            Shot("footswitch") { val st = edit.copy(selected = 1); EditorOf(st); SwitchDialog(st, stock.settingDefs, stock.labels, 1, st.blocks.first { it.cell == 1 }.let { stock.catalog[it.model]?.name }.orEmpty(), blockRefs(st, stock.catalog), { _, _, _ -> }, {}, { _, _ -> }, {}, {}, {}) },
            Shot("snapshot", { compose.onNodeWithText("Lead").performClick() }) { EditorOf(preset(stock, chain)) },
            Shot("irs", { compose.onNode(hasText("4x12 SM57", substring = true)).performScrollTo().performClick() }) { EditorOf(preset(stock, listOf("IR") + chain.take(3), selected = 1)) },
            Shot("tones") {
                EditorOf(preset(stock, listOf("IR") + chain.take(3), selected = 1))
                TonePicker(preset(stock, listOf("IR"), selected = 1).copy(toneSigned = true, toneMine = listOf(
                    Tone3000.Tone("1", "4x12 V30, SM57", "Ana", "t3k", emptyList(), "ir", "cab", downloads = 1824),
                    Tone3000.Tone("2", "2x12 ribbon and room", "Leo", "cc-by", emptyList(), "ir", "cab", downloads = 942),
                    Tone3000.Tone("3", "1x12 open back", "Bia", "cco", emptyList(), "ir", "cab", downloads = 312))), stock, "ir", 1, {}, {}, {}, {}, tones = true, online = true, first = 1)
            },
            Shot("tempo") { EditorOf(preset(stock, chain)); TempoDialog(120f, false, {}, {}) },
            Shot("presets") { SideList(PRESETS_WIDE, {}, { PresetList(preset(stock, chain), {}, {}) }) { EditorOf(preset(stock, chain)) } },
            Shot("preset_menu", { compose.onNodeWithText("Rock Lead").performTouchInput { longClick() } }) { SideList(PRESETS_WIDE, {}, { PresetList(preset(stock, chain), {}, {}) }) { EditorOf(preset(stock, chain)) } },
            Shot("preset_move", { compose.onNodeWithText("Ambient Swell").performClick() }) { SideList(PRESETS_WIDE, {}, { PresetList(preset(stock, chain).copy(carried = 12, modified = false), {}, {}) }) { EditorOf(preset(stock, chain)) } },
            Shot("save_as", { said(R.string.menu).performClick(); text(R.string.save_as).performClick() }) { EditorOf(preset(stock, chain)) },
            Shot("claude_off") { EditorOf(preset(stock, chain)); ClaudeWindow(RelayState(), false, false, {}, {}, {}, {}, {}, {}) },
            Shot("claude") { EditorOf(preset(stock, chain)); ClaudeWindow(RelayState(on = true, connected = true, code = "7K3QF-9XMT2", codeUntil = System.currentTimeMillis() + 300_000), false, false, {}, {}, {}, {}, {}, {}) },
            Shot("claude_ask") { EditorOf(preset(stock, chain)); ClaudeAskDialog(RelayAsk("", "4821")) {} },
            Shot("menu", { said(R.string.menu).performClick() }) { EditorOf(preset(stock, chain)) },
            Shot("kept", {
                // the screen reads the folder off the main thread: the picture waits for the copies to be on it
                compose.waitUntil(20_000) { compose.onAllNodes(hasText("Clean Verb")).fetchSemanticsNodes().isNotEmpty() }
            }) { KeptScreen(preset(stock, chain), stock) {} },
            Shot("equalize", {
                // the lines say what each stored preset is as it is read: the picture waits for all of them
                val eq = matching.equalizer
                (0..5).forEach(eq::look)
                val end = System.currentTimeMillis() + 20_000
                while (!eq.state.value.ways.keys.containsAll((0..5).toSet())) { assertTrue("the presets are read", System.currentTimeMillis() < end); Thread.sleep(20) }
                compose.waitForIdle()
            }) { EqualizeScreen(matching.state.value.copy(demo = false), matching) {} },
            Shot("restore") { RestoreAllDialog(126, whole = true, {}, {}) },
            Shot("commands") { CommandsOf(preset(stock, chain), stock) },
            Shot("command") { CommandsOf(preset(stock, chain).let { it.copy(commandClip = listOf(it.commands[0])) }, stock, start = 0) },
            Shot("commands_menu", { said(R.string.menu).performClick() }) { CommandsOf(preset(stock, chain).let { it.copy(commandClip = it.commands) }, stock) },
            Shot("clear_blocks", { said(R.string.menu).performClick(); text(R.string.clear_blocks).performScrollTo().performClick() }) { EditorOf(preset(stock, chain)) },
            Shot("setlist_restore") { RestoreAllDialog(126, whole = false, {}, {}, list = true) },
            Shot("ir_actions", { compose.onNode(hasText("4x12 SM57", substring = true)).performScrollTo().performClick(); compose.waitForIdle(); compose.onNodeWithText("2x12 Ribbon").performTouchInput { longClick() } }) { EditorOf(preset(stock, listOf("IR") + chain.take(3), selected = 1)) },
            Shot("settings") { SettingsScreen(edit, stock, {}, "Ins/Outs") },
            Shot("settings_eq") { SettingsScreen(edit, stock, {}, "Global EQ") },
            Shot("about") { About(runs = Firmware(Firmware.Kind.STOCK, version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE), onClose = {}) },
            Shot("install") { InstallOf(InstallState(file = hxf)) },
            Shot("installing") { InstallOf(InstallState(file = hxf, busy = true, writing = true, step = 3, progress = 0.4f)) },
            Shot("hold") { val st = preset(custom, chain); FootswitchDialog(1, st, custom.settingDefs, custom.labels, blockRefs(st, custom.catalog), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }, {}, { _, _ -> }), startHeld = true, global = true) {} },
            Shot("more_blocks") { EditorOf(preset(custom, chain + listOf("Simple Pitch", "Parametric"), listOf("Minotaur", "Glitz", "Ducked Delay", "Hall"), selected = 3, max = 16), custom) },
            Shot("bassist") { EditorOf(preset(bassist, listOf("Bassist") + chain.take(3) + "Plate", selected = 1), bassist) },
        )
    }

    private fun draw(language: String, device: String) {
        val dir = (System.getProperty("pictures.dir") ?: "build/outputs/pictures") + "/help/$language"
        var now by mutableIntStateOf(0)
        val all = shots()
        compose.setContent { Themed { key(now) { all[now].content() } } }
        for (i in all.indices) {
            now = i
            compose.waitForIdle()
            try { all[i].act() } catch (e: Throwable) { throw AssertionError("${all[i].name}, $device, $language: ${e.message}", e) }
            compose.waitForIdle()
            captureScreenRoboImage("$dir/${device}_${all[i].name}.png")
        }
    }
    @Test fun tablet() = draw("en", "tablet")
    @Config(qualifiers = PHONE) @Test fun phone() = draw("en", "phone")
    @Config(qualifiers = "pt-rBR-$TABLET") @Test fun tabletPt() = draw("pt-BR", "tablet")
    @Config(qualifiers = "pt-rBR-$PHONE") @Test fun phonePt() = draw("pt-BR", "phone")
}
