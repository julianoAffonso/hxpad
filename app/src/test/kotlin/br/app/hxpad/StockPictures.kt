@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import br.app.hxpad.core.BuildInfo
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
 * The app on a unit with Line 6's own firmware, which is what it takes a unit for until the unit proves otherwise: the screens
 * drawn with nothing a customised firmware adds (stock-*.png beside the others), and that what such a firmware adds is not
 * offered: its models, its knobs, its settings, its footswitches. And how the catalogs follow what a unit says it has.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TABLET, application = android.app.Application::class)
class StockPictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"

    /** As the app starts: no unit has said anything, so the catalogs are Line 6's. */
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()) }
    private val stock = Firmware(Firmware.Kind.STOCK, version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE)
    private fun told(vararg features: String, nam: Int = 0) = Firmware.of(BuildInfo(1, features.toList(), nam, emptyMap()), true).copy(version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE)

    private fun id(m: HxViewModel, name: String) = m.catalog.browser.flatMap { it.second }.first { it.second.name == name }.first
    private fun block(m: HxViewModel, column: Int, name: String) = id(m, name).let { Preset.Block(0, column, it, -1, kindOf(m.catalog[it]!!), true, valuesOf(m.catalog[it]!!), m.catalog[it]!!.knobs.size) }

    private fun preset(selected: Int = 0, m: HxViewModel = model): UiState {
        val names = listOf("Noise Gate", "Scream 808", "Cali 400 Ch1", "FX Loop 1", "Transistor Tape", "Plate")
        return UiState(link = Link.Connected, runs = m.state.value.runs, preset = 12, name = "Sweet Child Lead", dsp = 6140, volume = 0.75f, volumeControls = 1,
            names = List(126) { "Preset $it" }, selected = selected, blocks = names.mapIndexed { i, n -> block(m, i, n) },
            snapshots = listOf("Clean", "Crunch", "Lead").map { Preset.Snapshot(it, true) },
            commands = List(13) { Preset.Command(it, 0, emptyList()) },
            settings = m.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options[d.options.size / 2].first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(((d.min ?: 0f) + (d.max ?: 1f)) / 2); else -> Mp.Int(0) } })
    }

    @Composable private fun EditorOf(st: UiState, m: HxViewModel = model) = Editor(st, m, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})
    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent { Themed(content) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }
    private fun absent(vararg texts: String) = texts.forEach { assertTrue("\"$it\" is not on the screen", compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isEmpty()) }

    @Test fun theCatalogsAreLine6sUntilAUnitSaysOtherwise() {
        assertEquals(Firmware.Kind.STOCK, model.state.value.runs.kind)
        assertEquals("HD2_DistXenomorphFuzzMono", model.catalog[555]!!.symbol)
        assertTrue("no capture player on the shelves", model.catalog.browser.none { it.first == "nam" })
        assertEquals(listOf("Send", "Return", "Mix"), model.catalog[141]!!.knobs.map { it.name })
        assertEquals(listOf("Threshold", "Decay", "Level"), model.catalog[123]!!.knobs.map { it.name })
        val defs = model.settingDefs
        assertTrue("none of a customised firmware's own settings", defs.none { it.readonly || Settings.feature(it.id) != null })
        assertEquals(listOf("Ins/Outs", "Preferences", "MIDI/Tempo", "Footswitches", "EXP Pedals", "Displays", "Global EQ").sorted(), defs.map { it.page }.distinct().sorted())
        assertTrue("Line 6's own Volume Controls", defs.any { it.id == 156 })
    }

    @Test fun theCatalogsFollowWhatAUnitSaysItHas() {
        val m = HxViewModel(RuntimeEnvironment.getApplication())
        m.use(told(Firmware.FX_GATE, Firmware.MORE_BLOCKS, nam = 2))
        assertEquals("HD2_DistNAMLite", m.catalog[555]!!.symbol)
        assertTrue(m.catalog.browser.any { it.first == "nam" })
        assertEquals(6, m.catalog[141]!!.knobs.size)
        assertEquals("no Input Sidechain: the build did not name it", 3, m.catalog[123]!!.knobs.size)
        assertEquals("Line 6's cost: the build does not count by the measured ones", model.catalog[0]!!.cost, m.catalog[0]!!.cost)
        assertTrue(m.settingDefs.any { it.id == 245 })
        assertTrue("the held footswitches' settings are another feature's", m.settingDefs.none { it.id in 210..222 })
        assertTrue("Line 6's Volume Controls where the build has not its own", m.settingDefs.any { it.id == 156 } && m.settingDefs.none { it.id == 244 })
        // a build from before it could tell: as the app always took it, the whole of the customised catalog
        m.use(HXTRA)
        assertEquals(4, m.catalog[123]!!.knobs.size)
        assertTrue(m.settingDefs.any { it.id == 244 } && m.settingDefs.none { it.id == 156 })
        assertEquals(18, m.settingDefs.count { it.readonly })
        m.use(stock)
        assertEquals(model.settingDefs, m.settingDefs)
    }

    /** A block is named by the catalog its values agree with, whatever the firmware was taken for, and by none when they agree with neither. */
    @Test fun aKnobIsNamedOnlyWhenTheUnitsValuesAreItsModels() {
        val loop = 141
        val line6 = listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(0.5f), Mp.Bool(true))                                   // Send, Return, Mix and the trails
        val gated = listOf(Mp.F32(0f), Mp.F32(0f), Mp.F32(0.5f), Mp.Bool(false), Mp.F32(-48f), Mp.F32(0.1f), Mp.Bool(true))
        assertEquals(listOf("Send", "Return", "Mix"), model.catalog.knobs(loop, 9, line6).map { it.name })
        // a customised build that answered nothing (an old one): its loop comes with the gate's values, and they are named
        assertEquals(6, model.catalog.knobs(loop, 9, gated).size)
        assertTrue(model.catalog.knobs(loop, 9, line6.drop(1)).isEmpty())
        assertTrue("a value of another type at a knob's place", model.catalog.knobs(loop, 9, listOf(Mp.F32(0f), Mp.Bool(true), Mp.F32(0.5f), Mp.Bool(true))).isEmpty())
        val custom = HxViewModel(RuntimeEnvironment.getApplication()).also { it.use(HXTRA) }
        assertEquals(6, custom.catalog.knobs(loop, 9, gated).size)
        // a build taken for the full one that has no gate on its loops: Line 6's three, not three of six on the wrong values
        assertEquals(listOf("Send", "Return", "Mix"), custom.catalog.knobs(loop, 9, line6).map { it.name })
        assertTrue(custom.catalog.knobs(9999, 1, line6).isEmpty())
    }

    @Test fun editorTablet() {
        shoot("stock-editor-tablet") { EditorOf(preset(selected = 4)) }
        compose.onNodeWithText("Mix").assertExists()
        absent("Threshold", "Input Sidechain", "measured")
    }

    @Config(qualifiers = PHONE) @Test fun editorPhone() = shoot("stock-editor-phone-standing") { EditorOf(preset(selected = 1)) }

    /** The Noise Gate has Line 6's three knobs: no Input Sidechain. */
    @Config(qualifiers = PHONE) @Test fun panelOfAModelACustomisedFirmwareAddsKnobsTo() {
        shoot("stock-panel-noise-gate-phone-standing") { EditorOf(preset(selected = 1)) }
        compose.onNodeWithText("Decay").assertExists()
        absent("Input Sidechain")
    }

    /** The same preset on a unit whose build named the gates: the knobs are there. */
    @Test fun theSameBlockOnABuildThatHasTheKnobs() {
        val m = HxViewModel(RuntimeEnvironment.getApplication()).also { it.use(told(Firmware.FX_GATE, Firmware.GATE_SIDECHAIN)) }
        shoot("hxtra-told-panel-fx-loop-tablet") { EditorOf(preset(selected = 4, m = m), m) }
        compose.onNodeWithText("Gate").assertExists()
    }

    private fun browser(name: String) {
        shoot(name) { Browser(model.catalog, model.labels, 6140, br.app.hxpad.core.Firmware.LIMIT, null, {}, {}) }
        absent("NAM")
    }
    @Test fun browserTablet() = browser("stock-models-tablet")
    @Config(qualifiers = PHONE) @Test fun browserPhone() = browser("stock-models-phone-standing")

    private fun settings(size: String) {
        var page by androidx.compose.runtime.mutableStateOf("")
        val st = preset()
        compose.setContent { Themed { androidx.compose.runtime.key(page) { SettingsScreen(st, model, {}, page) } } }
        val pages = model.settingDefs.map { it.page }.distinct()
        assertEquals(7, pages.size)
        for (p in pages) {
            page = p
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$dir/stock-settings-${p.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')}-$size.png")
            absent("More Blocks", "DSP Usage", "Hold Function", "Hold Time", "I/O Meters")
        }
    }
    @Test fun settingsTablet() = settings("tablet")
    @Config(qualifiers = PHONE) @Test fun settingsPhone() = settings("phone-standing")

    /** A footswitch has its press alone: no "Held" half that would only say the firmware lacks it. */
    @Test fun aFootswitchHasNoHoldHalf() {
        val st = preset()
        compose.setContent { Themed { FootswitchDialog(1, st, model.settingDefs, model.labels, blockRefs(st, model.catalog), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }), startHeld = true) {} } }
        compose.waitForIdle()
        captureScreenRoboImage("$dir/stock-footswitch-tablet.png")
        absent("Held", "customised firmware")
    }

    /** The VOLUME knob's window offers the two things Line 6's firmware lets it control. */
    @Test fun theVolumeKnobHasNoOff() {
        compose.setContent { Themed { EditorOf(preset()) } }
        compose.onNodeWithText("VOL").performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$dir/stock-volume-tablet.png")
        absent("Nothing (outputs at unity)")
    }

    /** The meters of a unit that does not tell its levels say how they would be heard before Android asks for the microphone. */
    @Test fun theMetersSayHowTheyHear() {
        compose.setContent { Themed { EditorOf(preset()) } }
        compose.onAllNodesWithText("IN")[0].performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$dir/stock-meters-ask-tablet.png")
        compose.onNodeWithText("Show the levels").assertExists()
    }

    @Test fun about() {
        shoot("stock-about-tablet") { About(runs = stock, onClose = {}) }
        compose.onNodeWithText("The HX Stomp runs Line 6's firmware 3.80.0.").assertExists()
        absent("customised firmware with")
    }
    @Config(qualifiers = PHONE) @Test fun aboutPhone() = shoot("stock-about-phone-standing") { About(runs = stock, onClose = {}) }

    @Test fun aboutOnAFirmwareTheAppDoesNotKnow() {
        shoot("unknown-firmware-about-tablet") { About(runs = stock.copy(version = 0x03820000), onClose = {}) }
        compose.onNodeWithText("3.82.0", substring = true).assertExists()
    }

    /** On another version nothing is written from the catalogs: the model is not sent, and the screen says why. */
    @Test fun anUnknownFirmwareIsNotWrittenFromTheCatalogs() {
        val m = HxViewModel(RuntimeEnvironment.getApplication())
        m.use(stock.copy(version = 0x03820000))
        assertFalse(m.state.value.runs.known)
        m.setModel(1, 553)
        assertTrue(m.state.value.notice.contains("3.82.0"))
        assertEquals("nothing was marked as selected for a write", 0, m.state.value.selected)
        m.clearNotice()
        m.setSetting(15, Mp.F32(120f))
        assertTrue(m.state.value.notice.contains("3.82.0"))
        assertNull(m.state.value.settings[15])
    }
}
