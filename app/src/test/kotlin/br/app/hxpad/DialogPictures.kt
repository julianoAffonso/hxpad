@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val STANDING = "w360dp-h740dp-xhdpi"
private const val LYING = "w640dp-h360dp-xhdpi"

/**
 * Every window of the app that asks for something typed, at a phone standing and lying down, each opened the way a finger
 * opens it and drawn once it has come to rest (a plain `waitForIdle`). A text field in a window of the platform's default
 * width was measured at two widths in every pass and never came to rest at these sizes; the app's windows have a width
 * of their own now ([AppDialog]), and these are the proof that each settles. A test that hangs here is that loop come back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = STANDING, application = android.app.Application::class)
class DialogPictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()) }

    /** A preset of the catalog's own models, the block at [selected] open; [ir] puts an IR block first. */
    private fun preset(selected: Int = 3, ir: Boolean = false): UiState {
        val ids = model.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        val names = (if (ir) listOf("IR") else emptyList()) + listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus")
        val blocks = names.mapIndexed { i, what ->
            val id = if (what == "IR") 149 else ids.getValue(what)
            val values = model.catalog[id]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
            Preset.Block(0, i, id, -1, 0, true, values, values.size)
        }
        model.load.value = 58
        return UiState(link = Link.Connected, preset = 12, name = "Sweet Child Lead", modified = true, dsp = 6140, volume = 0.75f, volumeControls = 1,
            names = List(126) { if (it == 12) "Sweet Child Lead" else "Preset $it" }, selected = selected, blocks = blocks,
            snapshots = listOf("Clean", "Crunch", "Lead").map { Preset.Snapshot(it, true) }, snapshot = 2, irs = listOf(Session.Ir(0, "Mesa 4x12 SM57"), Session.Ir(1, "Greenback 421")),
            commands = List(13) { Preset.Command(it, 0, emptyList()) }, writesOwnSettings = true,
            settings = model.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options[0].first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(((d.min ?: 0f) + (d.max ?: 1f)) / 2); else -> Mp.Int((d.min ?: 0f).toLong()) } })
    }

    @Composable private fun Themed(content: @Composable () -> Unit) = MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { content() } } }
    @Composable private fun EditorOf(st: UiState) = Editor(st, model, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})

    private val field = hasSetTextAction() and hasAnyAncestor(isDialog())

    /** The window is open with its field, at rest, no wider than the display: then its picture. */
    private fun shoot(name: String, fields: Int = 1) {
        compose.waitForIdle()
        val nodes = compose.onAllNodes(field).fetchSemanticsNodes()
        assertEquals("the fields of $name", fields, nodes.size)
        val display = RuntimeEnvironment.getApplication().resources.displayMetrics
        for (n in nodes) assertTrue("$name: the field is inside the display", n.boundsInWindow.left >= 0f && n.boundsInWindow.right <= display.widthPixels)
        val size = if (display.widthPixels < display.heightPixels) "phone-standing" else "phone-lying"
        captureScreenRoboImage("$dir/dialog-$name-$size.png")
        assertTrue(File("$dir/dialog-$name-$size.png").length() > 0)
    }

    private fun typedValue() {
        compose.setContent { PreviewPanel() }
        compose.onNodeWithContentDescription("Drive").performTouchInput { longClick() }
        shoot("typed-value")
    }
    @Test fun typedValueStanding() = typedValue()
    @Config(qualifiers = LYING) @Test fun typedValueLying() = typedValue()

    private fun presetName() {
        compose.setContent { Themed { EditorOf(preset(selected = 0)) } }
        compose.onNodeWithText("Sweet Child Lead").performTouchInput { longClick() }
        shoot("preset-name")
    }
    @Test fun presetNameStanding() = presetName()
    @Config(qualifiers = LYING) @Test fun presetNameLying() = presetName()

    private fun save() {
        compose.setContent { Themed { EditorOf(preset(selected = 0)) } }
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Save as…").performClick()
        shoot("save", fields = 2)
    }
    @Test fun saveStanding() = save()
    @Config(qualifiers = LYING) @Test fun saveLying() = save()

    private fun presetOfTheList() {
        compose.setContent { Themed { PresetList(preset(), {}, {}) } }
        compose.onNodeWithText("Sweet Child Lead").performTouchInput { longClick() }
        compose.onNodeWithText("Rename").performClick()
        shoot("preset-of-the-list")
    }
    @Test fun presetOfTheListStanding() = presetOfTheList()
    @Config(qualifiers = LYING) @Test fun presetOfTheListLying() = presetOfTheList()

    /** Values of several kinds side by side: milliseconds, a percentage, a pan, decibels, hertz. */
    private fun units(name: String) {
        fun knobs(symbol: String) = model.catalog[model.catalog.id(symbol)!!]!!.knobs
        val all = (knobs("HD2_DelaySimpleDelayStereo") + knobs("HD2_EQParametricStereo")).filter { it.type == "float" }.distinctBy { it.name }.take(16)
        compose.setContent { Themed { Knobs("Units", true, all.map { Mp.F32(it.default) }, all, {}, { _, _ -> }) } }
        compose.waitForIdle(); captureScreenRoboImage("$dir/units-$name.png")
    }
    @Test fun unitsStanding() = units("phone-standing")
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun unitsTablet() = units("tablet")

    @Test fun tempo() {
        compose.setContent { Themed { TempoDialog(120f, false, {}, {}) } }
        compose.waitForIdle(); captureScreenRoboImage("$dir/tempo-phone-standing.png")
    }

    /** A preset picked up and put down: what the window says, and that both answers reach the caller. */
    @Test fun movingAPreset() {
        val asked = ArrayList<Pair<Int, Boolean>>()
        compose.setContent { Themed { PresetList(preset().copy(carried = 12), {}, {}, onMove = { to, swap -> asked += to to swap }) } }
        compose.onNodeWithText("Preset 14").performClick(); compose.waitForIdle()
        captureScreenRoboImage("$dir/move-preset-phone-standing.png")
        compose.onNodeWithText("Swap places").performClick()
        compose.onNodeWithText("Preset 10").performClick(); compose.onNodeWithText("Move here").performClick()
        assertEquals(listOf(14 to true, 10 to false), asked)
    }

    private fun snapshotName() {
        compose.setContent { Themed { EditorOf(preset(selected = 0)) } }
        compose.onNodeWithText("Lead").performScrollTo().performClick()
        compose.onNodeWithText("Rename").performClick()
        shoot("snapshot-name")
    }
    @Test fun snapshotNameStanding() = snapshotName()
    @Config(qualifiers = LYING) @Test fun snapshotNameLying() = snapshotName()

    /** An IR's name, asked over the list of IRs: a window with a field over another window. */
    private fun irName() {
        compose.setContent { Themed { EditorOf(preset(selected = 1, ir = true)) } }
        compose.onNode(androidx.compose.ui.test.hasText("Mesa 4x12 SM57", substring = true)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Greenback 421").performTouchInput { longClick() }
        shoot("ir-name")
    }
    @Test fun irNameStanding() = irName()
    @Config(qualifiers = LYING) @Test fun irNameLying() = irName()

    private val tones = listOf(
        Tone3000.Tone("1", "Mesa Oversized V30 SM57", "Ana Prado", "t3k", emptyList(), "ir", "cab", downloads = 18234),
        Tone3000.Tone("2", "Greenback 4x12, ribbon and room", "northroom", "cc-by", emptyList(), "ir", "cab", downloads = 942),
        Tone3000.Tone("3", "Jazz 2x12 clean", "Leo", "cco", emptyList(), "ir", "cab", downloads = 3120))
    private fun picker(name: String, st: UiState, tab: Int = 1, online: Boolean = true, fields: Int = 0, kind: String = "ir") {
        compose.setContent { Themed { TonePicker(st, model, kind, 1, {}, {}, {}, {}, tones = true, online = online, first = tab) } }
        shoot("tones-$name", fields)
    }
    @Test fun tonesUnit() = picker("unit", preset(ir = true), tab = 0)
    @Test fun tonesList() = picker("list", preset(ir = true).copy(toneSigned = true, toneMine = tones, toneFound = "v30"), fields = 1)
    @Config(qualifiers = LYING) @Test fun tonesListLying() = picker("list", preset(ir = true).copy(toneSigned = true, toneMine = tones, toneFound = "v30"), fields = 1)
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun tonesCaptures() = picker("captures-pt", preset(ir = true).copy(toneSigned = true, toneMine = tones.map { it.copy(gear = "amp") }, toneFound = "v30"), fields = 1, kind = "nam")
    @Test fun tonesModels() = picker("models", preset(ir = true).copy(toneSigned = true, toneMine = tones,
        tone = tones[0].copy(models = listOf(Tone3000.Model("a", "SM57 centre", "", ""), Tone3000.Model("b", "SM57 edge", "", "")))))
    @Test fun tonesWelcome() = picker("welcome", preset(ir = true))
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun tonesCode() = picker("code-pt", preset(ir = true).copy(toneCode = "ABCD-1234"))
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun tonesOffline() = picker("offline-pt", preset(ir = true).copy(toneSigned = true), online = false)
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun learnCc() {
        compose.setContent { Themed { EditorOf(preset()) } }
        compose.onNodeWithText("Drive").performScrollTo().performClick()
        compose.onNodeWithText("MIDI CC").performScrollTo().performClick()
        compose.onNodeWithText("Aprender").performScrollTo().performClick()
        shoot("learn-cc-pt")
    }

    /** What moves a value, with the MIDI CC's number to type. */
    private fun controllerCc() {
        compose.setContent { Themed { EditorOf(preset()) } }
        compose.onNodeWithText("Drive").performScrollTo().performClick()
        compose.onNodeWithText("MIDI CC").performScrollTo().performClick()
        shoot("controller-cc")
    }
    @Test fun controllerCcStanding() = controllerCc()
    @Config(qualifiers = LYING) @Test fun controllerCcLying() = controllerCc()

    private fun settingsValue() {
        compose.setContent { Themed { SettingsScreen(preset(), model, {}, "Ins/Outs") } }
        compose.onNodeWithContentDescription("USB In 1/2 Trim").performScrollTo().performTouchInput { longClick() }
        shoot("settings-value")
    }
    @Test fun settingsValueStanding() = settingsValue()
    @Config(qualifiers = LYING) @Test fun settingsValueLying() = settingsValue()

    /** The bridge's address and its code. */
    private fun netConnect() {
        model.bridges.remember(Bridges.Bridge("HXpad bridge (studio)", "192.168.0.10", BridgeWire.PORT, "0123A-BCDEF-GHJKM-NPQRS-TVWXY"))
        compose.setContent { Themed { NetConnect(model) {} } }
        shoot("net-connect", fields = 2)
    }
    @Test fun netConnectStanding() = netConnect()
    @Config(qualifiers = LYING) @Test fun netConnectLying() = netConnect()

    /**
     * A footswitch's window, with its command's editor: it has no field to type in (a command's values are knobs now), and is
     * here because it was the first window found not to settle at a phone's width.
     */
    private fun command() {
        val st = preset().let { it.copy(commands = it.commands.map { c -> if (c.slot == 7) c.copy(type = 2, values = listOf(16, 80, 0, 127, 1)) else c }) }
        // a command is the preset's: the global settings' window of the same footswitch offers none
        val global = androidx.compose.runtime.mutableStateOf(true)
        compose.setContent { Themed { FootswitchDialog(2, st, model.settingDefs, model.labels, blockRefs(st, model.catalog), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }), global = global.value) {} } }
        compose.onNodeWithContentDescription("CC Toggle").assertDoesNotExist()
        global.value = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("CC Toggle").assertExists()
        shoot("command", fields = 0)
    }
    @Test fun commandStanding() = command()
    @Config(qualifiers = LYING) @Test fun commandLying() = command()

    /** HX Edit's backup going back whole: the question says its Global Settings do not, and where it stopped is said with what was and was not restored. */
    private fun restoreHxb(lang: String) {
        compose.setContent { Themed { RestoreAllDialog(125, whole = false, {}, {}) } }
        for (l in Said.of(RuntimeEnvironment.getApplication().getString(R.string.restore_hxb_how, 125)).lines) compose.onNodeWithText(l.text).assertExists()
        shoot("restore-hxb$lang", fields = 0)
    }
    @Test fun restoreHxbStanding() = restoreHxb("")
    @Config(qualifiers = LYING) @Test fun restoreHxbLying() = restoreHxb("")
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun restoreHxbPortuguese() = restoreHxb("-pt")

    private fun restoreStopped(lang: String) {
        val app = RuntimeEnvironment.getApplication()
        val said = app.getString(R.string.restore_hxb_stopped, "012 Sweet Child Lead", "the unit refused Scream 808", 9, 3, 113) +
            "\n\n" + app.getString(R.string.restore_refused) + "\n• 004 Two amps: this unit cannot make: blocks on a second DSP"
        compose.setContent { Themed { NoticeDialog(said) {} } }
        compose.onNodeWithText("OK").assertExists()
        shoot("restore-stopped$lang", fields = 0)
    }
    @Test fun restoreStoppedStanding() = restoreStopped("")
    @Config(qualifiers = LYING) @Test fun restoreStoppedLying() = restoreStopped("")
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun restoreStoppedPortuguese() = restoreStopped("-pt")

    private fun microphone(lang: String) { compose.setContent { Themed { FirstMicrophone {} } }; shoot("microphone$lang", fields = 0) }
    @Test fun microphoneStanding() = microphone("")
    @Config(qualifiers = LYING) @Test fun microphoneLying() = microphone("")
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun microphonePortuguese() = microphone("-pt")

    /** No window of the app is made with the platform's default width: each goes through [AppDialog], which gives it its own. */
    @Test fun everyWindowIsTheAppsOwn() {
        val sources = listOf("src", "../shared/src").flatMap { File("$it/main/kotlin/br/app/hxpad").listFiles { f -> f.extension == "kt" }!!.toList() }
        assertTrue(sources.size > 30)
        val strays = sources.filter { it.name != "Layout.kt" }.flatMap { f -> f.readLines().mapIndexedNotNull { i, line -> if (Regex("""(?<![A-Za-z])AlertDialog\(""").containsMatchIn(line)) "${f.name}:${i + 1}" else null } }
        assertEquals("windows made past AppDialog", emptyList<String>(), strays)
    }
}
