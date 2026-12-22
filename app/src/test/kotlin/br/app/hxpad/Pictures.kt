@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import com.github.takahirom.roborazzi.captureRoboImage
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

private const val PHONE = "w360dp-h740dp-xhdpi"
private const val PHONE_SMALL = "w360dp-h640dp-xhdpi"
private const val PHONE_LYING = "w640dp-h360dp-xhdpi"
private const val PHONE_LONG_LYING = "w760dp-h360dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-mdpi"
private const val TABLET_STANDING = "w800dp-h1280dp-mdpi"

/**
 * Every screen drawn with no device and no unit, at a phone standing, a phone lying down and a tablet (lying down and
 * standing): `./gradlew :app:testDebugUnitTest` writes them as pictures (see app/build.gradle.kts for where). The editor's
 * are of a preset made up here from the catalog's own models. With them, what a picture cannot show: that a knob turns
 * under a finger and tells the accessibility services what it is, and that an action the line has no room for is in the menu.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TABLET, application = android.app.Application::class)
class Pictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent(content)
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }

    /** A whole screen, as the app's own theme draws it. */
    private fun screen(name: String, content: @Composable () -> Unit) = shoot(name) { Themed(content) }

    /** A window over the screen (a dialog): the picture is of the whole display, the window on what is under it. */
    private fun window(name: String, content: @Composable () -> Unit) {
        compose.setContent { Themed(content) }
        compose.waitForIdle()
        captureScreenRoboImage("$dir/$name.png")
    }

    @Test fun knob() = shoot("knob") { PreviewKnobs() }

    @Config(qualifiers = PHONE) @Test fun panelPhone() = shoot("panel-phone-standing") { PreviewPanel() }
    @Config(qualifiers = PHONE) @Test fun panelPhoneLocked() = shoot("panel-phone-standing-locked") { PreviewPanel(locked = true) }
    @Config(qualifiers = PHONE_LYING) @Test fun panelPhoneLying() = shoot("panel-phone-lying") { PreviewPanel() }
    @Config(qualifiers = TABLET_STANDING) @Test fun panelTabletStanding() = shoot("panel-tablet-standing") { PreviewPanel() }
    @Test fun panelTablet() = shoot("panel-tablet") { PreviewPanel() }

    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()) }

    /** A preset of the catalog's own models: [first] on the first row, [second] on the second, the block at [selected] open. */
    private fun preset(first: List<String>, second: List<String> = emptyList(), selected: Int = 0, max: Int = 8, moving: Int = 0, from: Int = 2, split: Int = 3, merge: Int = 7): UiState {
        val ids = model.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        fun block(row: Int, column: Int, what: String): Preset.Block {
            val id = ids.getValue(what)
            val values = model.catalog[id]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
            return Preset.Block(row, column, id, -1, 0, column != 2, values, values.size)
        }
        return UiState(link = Link.Connected, preset = 12, name = "Sweet Child Lead", modified = true, dsp = 6140, load = 58, volume = 0.75f, volumeControls = 1,
            names = List(126) { if (it == 12) "Sweet Child Lead" else if (it % 5 == 0) "WWWWWWWWWWWWWWWW" else "Preset $it" }, maxBlocks = max, selected = selected, moving = moving,
            blocks = first.mapIndexed { i, n -> block(0, i, n) } + second.mapIndexed { i, n -> block(1, i + from, n) },
            snapshots = listOf("Clean", "Crunch", "Lead", "Ambient").map { Preset.Snapshot(it, true) }, snapshot = 2,
            split = if (second.isEmpty()) null else Preset.Routing(257, emptyList()), merge = if (second.isEmpty()) null else Preset.Routing(151, emptyList()),
            splitAt = if (second.isEmpty()) 0 else split, mergeAt = if (second.isEmpty()) 9 else merge,
            switches = listOf(Preset.Switch(0, 0, 1, 1, "Scream 808", "", false), Preset.Switch(1, 1, 1, 3, "Cali 400 Ch1", "Lead amp", false), Preset.Switch(1, 1, 1, 4, "Chorus", "", false)),
            commands = List(13) { Preset.Command(it, when (it) { 0 -> 18; 1 -> 19; 6 -> 1; 7 -> 2; 8 -> 4; 11 -> 3; else -> 0 }, when (it) { 0 -> listOf(1, 64, 127, 0); 1 -> listOf(0, 1, 2, 12, 0); 6 -> listOf(1, 20, 127); 7 -> listOf(16, 80, 0, 127, 1); 8 -> listOf(0, 1, 0, 99); 11 -> listOf(0, 11, 0, 127); else -> emptyList() }) },
            settings = model.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options[d.options.size / 2].first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(((d.min ?: 0f) + (d.max ?: 1f)) / 2); else -> Mp.Int((d.min ?: 0f).toLong()) } })
    }

    @Composable
    private fun EditorOf(st: UiState) = Editor(st, model, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    private fun editor(name: String, st: UiState) = screen(name) { EditorOf(st) }

    private val chain = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate")
    private val full = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate", "Simple Pitch", "Parametric")
    private val under = listOf("Minotaur", "Glitz", "Ducked Delay", "Hall")
    private val eight = listOf("Minotaur", "Glitz", "Ducked Delay", "Hall", "Teemah!", "Ganymede", "Optical Trem", "Simple Delay")

    // the chain: one path, two paths with the split and the merge in the middle, and every position taken
    @Config(qualifiers = PHONE) @Test fun editorPhone() = editor("editor-phone-standing", preset(chain, selected = 3))
    @Config(qualifiers = PHONE) @Test fun editorPhoneChain() = editor("editor-phone-standing-chain", preset(chain))
    @Config(qualifiers = PHONE) @Test fun editorPhoneTwo() = editor("editor-phone-standing-two-paths", preset(full, under, selected = 13, max = 16))
    @Config(qualifiers = PHONE) @Test fun editorPhoneSixteen() = editor("editor-phone-standing-sixteen", preset(full, eight, max = 16, from = 0, split = 1, merge = 9))
    @Config(qualifiers = PHONE) @Test fun editorPhoneOneBand() = editor("editor-phone-standing-split-in-first-line", preset(chain, under.take(2), max = 16, from = 1, split = 2, merge = 4))
    @Config(qualifiers = PHONE) @Test fun editorPhoneMoving() = editor("editor-phone-standing-moving", preset(chain, moving = 3))
    @Config(qualifiers = PHONE_SMALL) @Test fun editorPhoneSmall() = editor("editor-phone-small-standing", preset(chain, selected = 3))
    @Config(qualifiers = PHONE_LYING) @Test fun editorPhoneLying() = editor("editor-phone-lying", preset(chain, selected = 3))
    @Config(qualifiers = PHONE_LYING) @Test fun editorPhoneLyingChain() = editor("editor-phone-lying-chain", preset(chain))
    @Config(qualifiers = PHONE_LYING) @Test fun editorPhoneLyingTwo() = editor("editor-phone-lying-two-paths", preset(full, under, max = 16))
    @Config(qualifiers = PHONE_LYING) @Test fun editorPhoneLyingSixteen() = editor("editor-phone-lying-sixteen", preset(full, eight, max = 16, from = 0, split = 1, merge = 9))
    @Config(qualifiers = PHONE_LONG_LYING) @Test fun editorPhoneLongLying() = editor("editor-phone-long-lying", preset(chain, selected = 3))
    @Config(qualifiers = PHONE_LONG_LYING) @Test fun editorPhoneLongLyingTwo() = editor("editor-phone-long-lying-two-paths", preset(full, under, max = 16))
    @Test fun editorTablet() = editor("editor-tablet", preset(chain, selected = 3))
    @Test fun editorTabletTwo() = editor("editor-tablet-two-rows", preset(full, under, selected = 5, max = 16))
    @Test fun editorTabletSixteen() = editor("editor-tablet-sixteen", preset(full, eight, max = 16, from = 0, split = 1, merge = 9))
    @Config(qualifiers = TABLET_STANDING) @Test fun editorTabletStanding() = editor("editor-tablet-standing", preset(chain, selected = 3))
    @Config(qualifiers = TABLET_STANDING) @Test fun editorTabletStandingTwo() = editor("editor-tablet-standing-two-paths", preset(full, under, selected = 5, max = 16))
    @Config(qualifiers = TABLET_STANDING) @Test fun editorTabletStandingSixteen() = editor("editor-tablet-standing-sixteen", preset(full, eight, max = 16, from = 0, split = 1, merge = 9))

    /** On a phone standing the arrow before a block's name gives its values the chain's place. */
    @Config(qualifiers = PHONE_SMALL) @Test fun editorPhoneValuesAlone() {
        compose.setContent { Themed { EditorOf(preset(chain, selected = 3)) } }
        compose.onNodeWithContentDescription("Give the values the whole screen").performClick()
        compose.onRoot().captureRoboImage("$dir/editor-phone-small-standing-values-alone.png")
    }

    /** A path B that holds nothing is one line on a phone; a tap opens it, and every one of its positions is there to tap. */
    @Config(qualifiers = PHONE) @Test fun pathBOpens() {
        compose.setContent { Themed { EditorOf(preset(chain)) } }
        compose.onNodeWithText("+ Path B").performClick()
        compose.onNodeWithText("Hide path B").assertIsDisplayed()
        compose.onRoot().captureRoboImage("$dir/editor-phone-standing-path-b-open.png")
    }

    /** What a block's line has no room for is in its "⋯" menu, with the copy and the defaults: nothing is out of reach. */
    private fun blockMenu(name: String) {
        compose.setContent { Themed { EditorOf(preset(chain, selected = 3)) } }
        compose.onNodeWithContentDescription("More for this block").performClick()
        compose.waitForIdle()
        for (action in listOf("FS2", "Model", "Move", "Remove", "Copy this block")) assertTrue("$action is on the line or in the menu", compose.onAllNodesWithText(action).fetchSemanticsNodes().isNotEmpty())
        captureScreenRoboImage("$dir/$name.png")
    }
    @Config(qualifiers = PHONE) @Test fun blockMenuPhone() = blockMenu("block-menu-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun blockMenuPhoneLying() = blockMenu("block-menu-phone-lying")
    @Test fun blockMenuTablet() = blockMenu("block-menu-tablet")

    private fun paste(name: String) = window(name) { EditorOf(preset(chain, selected = 3)); PasteDialog("Transistor Tape", "Cali 400 Ch1", false, {}, {}) }
    @Config(qualifiers = PHONE) @Test fun pastePhone() = paste("paste-over-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun pastePhoneLying() = paste("paste-over-phone-lying")
    @Test fun pasteTablet() = paste("paste-over-tablet")

    private fun pasteHere(name: String, full: Boolean) = window(name) { EditorOf(preset(chain)); ClipBanner("Transistor Tape") {}; PasteDialog("Transistor Tape", null, full, {}, {}) }
    @Config(qualifiers = PHONE) @Test fun pasteHerePhone() = pasteHere("paste-here-phone-standing", false)
    @Config(qualifiers = PHONE_LYING) @Test fun pasteHerePhoneLying() = pasteHere("paste-here-phone-lying", false)
    @Test fun pasteHereTablet() = pasteHere("paste-here-tablet", false)
    @Config(qualifiers = PHONE) @Test fun pasteFullPhone() = pasteHere("paste-full-phone-standing", true)
    @Config(qualifiers = PHONE_LYING) @Test fun pasteFullPhoneLying() = pasteHere("paste-full-phone-lying", true)
    @Test fun pasteFullTablet() = pasteHere("paste-full-tablet", true)

    private fun switches(name: String) = window(name) {
        val st = preset(chain, selected = 3).copy(writesOwnSettings = true)
        EditorOf(st); SwitchDialog(st, model.settingDefs, model.labels, 3, { _, _ -> }, {}, {}, {}, {})
    }
    @Config(qualifiers = PHONE) @Test fun switchesPhone() = switches("footswitch-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun switchesPhoneLying() = switches("footswitch-phone-lying")
    @Test fun switchesTablet() = switches("footswitch-tablet")

    /** The Global Settings as a unit with a customised firmware gives them, the Global EQ set to something to draw. */
    private fun withSettings(): UiState = preset(chain).let { st ->
        st.copy(writesOwnSettings = true, settings = st.settings + mapOf(153 to Mp.F32(-6f), 15 to Mp.F32(120f), 203 to Mp.Bool(true), 199 to Mp.F32(80f), 192 to Mp.F32(3f), 190 to Mp.F32(120f), 191 to Mp.F32(0.7f),
            195 to Mp.F32(-4.5f), 193 to Mp.F32(800f), 194 to Mp.F32(1.4f), 198 to Mp.F32(2.5f), 196 to Mp.F32(6000f), 197 to Mp.F32(0.7f), 200 to Mp.F32(12000f)))
    }
    private fun slug(page: String) = page.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** Every page of the Global Settings at the window the test is given, one picture a page: settings-<page>-<size>.png. */
    private fun settingsPages(size: String) {
        var page by androidx.compose.runtime.mutableStateOf("")
        val st = withSettings()
        compose.setContent { Themed { androidx.compose.runtime.key(page) { SettingsScreen(st, model, {}, page) } } }
        val pages = model.settingDefs.map { it.page }.distinct()
        assertEquals(9, pages.size)
        for (p in pages) {
            page = p
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$dir/settings-${slug(p)}-$size.png")
        }
    }
    @Test fun settingsTablet() = settingsPages("tablet")
    @Config(qualifiers = TABLET_STANDING) @Test fun settingsTabletStanding() = settingsPages("tablet-standing")
    @Config(qualifiers = PHONE) @Test fun settingsPhone() = settingsPages("phone-standing")
    @Config(qualifiers = PHONE_SMALL) @Test fun settingsPhoneSmall() = settingsPages("phone-small-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun settingsPhoneLying() = settingsPages("phone-lying")
    // in Brazilian Portuguese: the pages', the settings' and the values' names run longer
    @Config(qualifiers = "pt-rBR-$TABLET") @Test fun settingsTabletPt() = settingsPages("tablet-pt")
    @Config(qualifiers = "pt-rBR-$TABLET_STANDING") @Test fun settingsTabletStandingPt() = settingsPages("tablet-standing-pt")
    @Config(qualifiers = "pt-rBR-$PHONE") @Test fun settingsPhonePt() = settingsPages("phone-standing-pt")
    @Config(qualifiers = "pt-rBR-$PHONE_LYING") @Test fun settingsPhoneLyingPt() = settingsPages("phone-lying-pt")

    /** A setting looked for by its name: the ones that have it, of every page, and nothing else. */
    private fun settingsSearch(name: String, hint: String, query: String, found: String, gone: String) {
        compose.setContent { Themed { SettingsScreen(withSettings(), model, {}) } }
        compose.onNodeWithContentDescription(hint).performTextInput(query)
        compose.waitForIdle()
        assertTrue("$found is found", compose.onAllNodesWithText(found).fetchSemanticsNodes().isNotEmpty())
        assertTrue("$gone is not", compose.onAllNodesWithText(gone).fetchSemanticsNodes().isEmpty())
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }
    @Test fun settingsSearchTablet() = settingsSearch("settings-search-tablet", "Search settings", "midi", "MIDI Thru", "Bypass Type")
    @Config(qualifiers = TABLET_STANDING) @Test fun settingsSearchTabletStanding() = settingsSearch("settings-search-tablet-standing", "Search settings", "snap", "Snapshot Edits", "MIDI Thru")
    @Config(qualifiers = PHONE_LYING) @Test fun settingsSearchPhoneLying() = settingsSearch("settings-search-phone-lying", "Search settings", "level", "Input Level", "MIDI Thru")
    @Config(qualifiers = "pt-rBR-$TABLET") @Test fun settingsSearchTabletPt() = settingsSearch("settings-search-tablet-pt", "Buscar configuração", "nivel", "Nível de entrada", "MIDI Thru")

    /** A setting's controls are what the accessibility services are told: a knob with its unit and its range, a choice by its name. */
    @Test fun settingsTell() {
        compose.setContent { Themed { SettingsScreen(withSettings(), model, {}, "Ins/Outs") } }
        val trim = compose.onNodeWithContentDescription("USB In 1/2 Trim").fetchSemanticsNode().config
        assertEquals("-6.0 dB", trim.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(ProgressBarRangeInfo(-6f, -60f..18f, 0), trim.getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        compose.onNodeWithContentDescription("Input Level").assertExists()
        compose.onNodeWithContentDescription("Phones Monitor").assertExists()
    }

    /** A choice of many opens as a list with every value in it. */
    @Config(qualifiers = PHONE) @Test fun settingsListOpens() {
        compose.setContent { Themed { SettingsScreen(withSettings(), model, {}, "MIDI/Tempo") } }
        compose.onNodeWithContentDescription("MIDI Base Channel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Omni").assertExists()
        captureScreenRoboImage("$dir/settings-list-phone-standing.png")
    }

    private fun commands(name: String) = screen(name) {
        CommandCenter(preset(chain), model.labels, { _, _, _ -> }, {}, holds = mapOf(1 to "FS6", 2 to "FS4", 3 to "FS8"), virtuals = mapOf(6 to "Preset Down", 8 to "Preset Up"))
    }
    @Config(qualifiers = PHONE) @Test fun commandsPhone() = commands("command-center-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun commandsPhoneLying() = commands("command-center-phone-lying")
    @Test fun commandsTablet() = commands("command-center-tablet")

    /** A command's window, opened by a tap on its line. */
    private fun command(name: String) {
        compose.setContent { Themed { CommandCenter(preset(chain), model.labels, { _, _, _ -> }, {}) } }
        compose.onAllNodesWithText("MIDI CC")[0].performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$dir/$name.png")
    }
    @Config(qualifiers = PHONE) @Test fun commandPhone() = command("command-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun commandPhoneLying() = command("command-phone-lying")
    @Test fun commandTablet() = command("command-tablet")

    private fun browser(name: String) = screen(name) {
        val amp = model.catalog.browser.flatMap { it.second }.first { it.second.name == "Cali 400 Ch1" }
        val starred = model.catalog.browser.flatMap { it.second }.filter { it.second.name in setOf("Scream 808", "Plate", "Transistor Tape") }.map { it.second.symbol }.toSet()
        Browser(model.catalog, model.labels, 6140, amp.first, {}, {}, favourites = starred + amp.second.symbol)
    }
    @Config(qualifiers = PHONE) @Test fun browserPhone() = browser("models-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun browserPhoneLying() = browser("models-phone-lying")
    @Test fun browserTablet() = browser("models-tablet")

    private fun presets(name: String) = screen(name) { PresetList(preset(chain).copy(copied = 10), {}, {}) }
    @Config(qualifiers = PHONE) @Test fun presetsPhone() = presets("presets-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun presetsPhoneLying() = presets("presets-phone-lying")
    @Test fun presetsTablet() = presets("presets-tablet")

    private fun presetMenu(name: String) {
        compose.setContent { Themed { PresetList(preset(chain).copy(copied = 10), {}, {}) } }
        compose.onNodeWithText("Sweet Child Lead").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Export for HX Edit (.hlx)").assertExists()
        captureScreenRoboImage("$dir/$name.png")
    }
    @Config(qualifiers = PHONE) @Test fun presetMenuPhone() = presetMenu("preset-menu-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun presetMenuPhoneLying() = presetMenu("preset-menu-phone-lying")
    @Test fun presetMenuTablet() = presetMenu("preset-menu-tablet")

    /** The longest name the unit takes, of its widest letter: written whole at a phone's width, smaller rather than cut. */
    @Config(qualifiers = PHONE_SMALL) @Test fun wideName() = editor("editor-phone-small-standing-widest-name", preset(chain).copy(name = "WWWWWWWWWWWWWWWW"))

    /** A drag up turns a knob up and a drag down turns it down; a locked one stays; it is a seek bar to the accessibility services. */
    @Test fun knobTurnsAndTells() {
        var values = PREVIEW_VALUES
        compose.setContent { PreviewPanelOf({ values }, { values = it }) }
        val drive = compose.onNodeWithContentDescription("Drive")
        val range = drive.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertEquals(ProgressBarRangeInfo(0.62f, 0f..1f, 0), range)
        assertEquals("6.2", drive.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        drive.performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, -12f), 16) }; up() }
        compose.waitForIdle()
        val up = (values[0] as Mp.F32).value
        assertTrue("a drag up turned it up: $up", up > 0.62f)
        drive.performTouchInput { down(center); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(0f, 12f), 16) }; up() }
        compose.waitForIdle()
        assertTrue("a drag down turned it down", (values[0] as Mp.F32).value < up)
        // what TalkBack's volume keys and Switch Access do
        drive.performSemanticsAction(SemanticsActions.SetProgress) { it(0.9f) }
        compose.waitForIdle()
        assertEquals(0.9f, (values[0] as Mp.F32).value, 0.0001f)
        // a whole number stops on whole numbers
        val voice = compose.onNodeWithContentDescription("Voice")
        voice.performSemanticsAction(SemanticsActions.SetProgress) { it(3.4f) }
        compose.waitForIdle()
        assertEquals(Mp.Int(3), values[10])
    }
}

@Composable
private fun Themed(content: @Composable () -> Unit) = MaterialTheme(colorScheme = darkColorScheme()) {
    Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { content() } }
}

@Composable
private fun PreviewPanelOf(values: () -> List<Mp>, onValues: (List<Mp>) -> Unit) {
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(values()) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Knobs("Cali 400 Ch1", true, now, PREVIEW_KNOBS, {}, { i, v -> now = now.toMutableList().also { it[i] = v }; onValues(now) }, tint = colour("amp"))
        }
    }
}
