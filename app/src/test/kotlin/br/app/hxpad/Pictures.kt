@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performScrollTo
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

    /** The whole menu is in sight on it too, its three groups side by side. */
    @Config(qualifiers = "w961dp-h528dp-tvdpi") @Test fun theWholeMenuIsInSightOnATabletLyingDown() {
        window("menu-tablet-lying-bars") { EditorOf(preset(listOf("Scream 808"))) }
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.menu)).performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$dir/menu-tablet-lying-bars.png")
        for (id in listOf(R.string.clear_blocks, R.string.backup, R.string.kept_title, R.string.about)) compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(id)).assertIsDisplayed()
    }

    @Test fun theTwoIrLengthsAreNamedApartInTheModelList() {
        val model = HxViewModel(RuntimeEnvironment.getApplication())
        compose.setContent { androidx.compose.material3.MaterialTheme { Browser(model.catalog, model.labels, 0, br.app.hxpad.core.Firmware.LIMIT, null, {}, {}) } }
        compose.onNodeWithText("IR").performClick()
        for (name in listOf("IR 1024  ·  Mono", "IR 2048  ·  Mono", "IR 1024  ·  Stereo")) compose.onNodeWithText(name, substring = true).assertExists()
    }

    /** A ten inch tablet lying down, less Android's two bars: the second line of knobs was half under the lower one. */
    @Config(qualifiers = "w961dp-h528dp-tvdpi") @Test fun everyKnobIsInSightOnATabletLyingDown() = knobsInSight("panel-tablet-lying-bars")

    /** And under the demonstration's strip, which takes a line of its own (seen on a Chuwi, 30/12/2026). */
    @Config(qualifiers = "w961dp-h528dp-tvdpi") @Test fun everyKnobIsInSightUnderTheDemonstrationsStrip() = knobsInSight("panel-tablet-lying-demo", demo = true)

    private fun knobsInSight(name: String, demo: Boolean = false) {
        val st = preset(listOf("Scream 808", "Poly Pitch"), listOf("Cali 400 Ch1"), selected = 2)
        var names = emptyList<String>()
        screen(name) {
            androidx.compose.foundation.layout.Column { if (demo) DemoBar {}; EditorOf(st) }
            val open = st.blocks.first { it.cell == 2 }
            val knobs = model.catalog[open.model]!!.knobs
            names = knobs.indices.filter { !knobs[it].hidden }.map { valueName(knobs, it, open.values[it]) }
        }
        val foot = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("two lines of them", names.size > 9)
        // nothing is left to roll to: what can roll fades at its foot, and the last line is dimmed
        for (list in compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true).fetchSemanticsNodes()) {
            val range = list.config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange]
            assertEquals("the knobs do not roll", range.value(), range.maxValue(), 0.5f)
        }
        // and the mark under a switch's name, which says that a footswitch can turn it
        for (mark in compose.onAllNodes(androidx.compose.ui.test.hasText("FS –"), useUnmergedTree = true).fetchSemanticsNodes())
            assertEquals("a mark is whole", mark.size.height.toFloat(), mark.boundsInRoot.height, 1f)
        for ((said, times) in names.groupingBy { it }.eachCount()) {
            val found = compose.onAllNodes(androidx.compose.ui.test.hasText(said), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals("$said is drawn", times, found.size)
            for (name in found) {
                assertEquals("$said is whole", name.size.height.toFloat(), name.boundsInRoot.height, 1f)
                assertTrue("$said ends at ${name.boundsInRoot.bottom}, the screen at $foot", name.boundsInRoot.bottom <= foot)
            }
        }
    }

    /** These are the screens of a unit with a customised firmware, every feature in; StockPictures.kt has Line 6's. */
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()).also { it.use(HXTRA) } }

    /** A preset of the catalog's own models: [first] on the first row, [second] on the second, the block at [selected] open. */
    private fun preset(first: List<String>, second: List<String> = emptyList(), selected: Int = 0, max: Int = 8, moving: Int = 0, from: Int = 2, split: Int = 3, merge: Int = 7): UiState {
        val ids = model.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        fun block(row: Int, column: Int, what: String): Preset.Block {
            val id = ids.getValue(what)
            return Preset.Block(row, column, id, -1, kindOf(model.catalog[id]!!), column != 2, valuesOf(model.catalog[id]!!), model.catalog[id]!!.knobs.size)
        }
        model.load.value = 58
        return UiState(link = Link.Connected, runs = HXTRA, preset = 12, name = "Sweet Child Lead", modified = true, canUndo = true, dsp = 6140, volume = 0.75f, volumeControls = 1,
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
    private fun EditorOf(st: UiState) = Editor(st, model, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})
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

    /** A chain with HXtra's Bassist in it, its values open: the unit's build lists it, and its On has no knob. */
    private fun bassist(name: String) {
        val runs = br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.HXTRA, setOf(br.app.hxpad.core.Firmware.BASSIST), version = br.app.hxpad.core.Firmware.KNOWN_VERSION, device = br.app.hxpad.core.Firmware.KNOWN_DEVICE)
        val told = HxViewModel(RuntimeEnvironment.getApplication()).also { it.use(runs); it.load.value = 58 }
        val m = told.catalog[383]!!
        val st = preset(listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Plate"))
        val block = Preset.Block(0, 4, 383, -1, 24, true, valuesOf(m), 5)
        screen(name) { Editor(st.copy(runs = runs, blocks = st.blocks + block, selected = 5), told, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) }
        compose.onNodeWithContentDescription("Voice").assertIsDisplayed()
        compose.onNodeWithContentDescription("On").assertDoesNotExist()
    }

    @Config(qualifiers = PHONE) @Test fun editorPhoneBassist() = bassist("editor-phone-standing-bassist")
    @Test fun editorTabletBassist() = bassist("editor-tablet-bassist")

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
        for (action in listOf("FS2", "Model", "Move", "Remove", "Copy")) assertTrue("$action is on the line or in the menu", compose.onAllNodesWithText(action).fetchSemanticsNodes().isNotEmpty())
        captureScreenRoboImage("$dir/$name.png")
    }
    @Config(qualifiers = PHONE) @Test fun blockMenuPhone() = blockMenu("block-menu-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun blockMenuPhoneLying() = blockMenu("block-menu-phone-lying")
    @Test fun blockMenuTablet() = blockMenu("block-menu-tablet")

    private fun paste(name: String) = window(name) { EditorOf(preset(chain, selected = 3)); PasteDialog("Transistor Tape", "Cali 400 Ch1", false, {}, {}) }
    @Config(qualifiers = PHONE) @Test fun pastePhone() = paste("paste-over-phone-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun pastePhoneLying() = paste("paste-over-phone-lying")
    @Test fun pasteTablet() = paste("paste-over-tablet")

    private fun pasteHere(name: String, full: Boolean) = window(name) { EditorOf(preset(chain)); PasteDialog("Transistor Tape", null, full, {}, {}) }
    @Config(qualifiers = PHONE) @Test fun pasteHerePhone() = pasteHere("paste-here-phone-standing", false)
    @Config(qualifiers = PHONE_LYING) @Test fun pasteHerePhoneLying() = pasteHere("paste-here-phone-lying", false)
    @Test fun pasteHereTablet() = pasteHere("paste-here-tablet", false)
    @Config(qualifiers = PHONE) @Test fun pasteFullPhone() = pasteHere("paste-full-phone-standing", true)
    @Config(qualifiers = PHONE_LYING) @Test fun pasteFullPhoneLying() = pasteHere("paste-full-phone-lying", true)
    @Test fun pasteFullTablet() = pasteHere("paste-full-tablet", true)

    private fun switches(name: String) = window(name) {
        val st = withCommands().copy(selected = 3)
        EditorOf(st); SwitchDialog(st, model.settingDefs, model.labels, 4, "Teemah!", blockRefs(st, model.catalog), { _, _, _ -> }, {}, { _, _ -> }, {}, {}, {})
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

    private fun pick(id: Int, text: String) = id to Mp.Int(model.settingDefs.first { it.id == id }.options.first { it.second == text }.first.toLong())

    /**
     * A preset with commands of several kinds on a unit with a customised firmware: Instants, the three footswitches pressed,
     * a pedal, and holds of every sort (FS1 a function of the unit, FS2 a block of this preset through FS6, FS3 a command
     * through FS4), with MIDI over USB on.
     */
    private fun withCommands(): UiState = preset(chain).let { st ->
        st.copy(writesOwnSettings = true,
            settings = st.settings + mapOf(pick(210, "PresetDn"), pick(211, "FS6"), pick(212, "FS4"), pick(213, "Off"), pick(214, "FS7"), pick(218, "Stomp 6"), pick(219, "Bank Up"), pick(220, "Stomp 8"),
                pick(221, "Stomp 9"), pick(222, "Stomp 10"), pick(97, "TAP/Tunr"), pick(98, "Stomp 4"), pick(99, "Stomp 5"), pick(95, "FS4"), pick(96, "EXP 2"), pick(252, "0.7 s"), 11 to Mp.Bool(true)),
            controllers = st.controllers + Preset.Controller(8, 0, 4, 0, Mp.Bool(false), Mp.Bool(true), bypass = true, number = 20),
            commands = st.commands.map { when (it.slot) { 2 -> it.copy(type = 17, values = listOf(1, 0)); 9 -> it.copy(type = 14, values = listOf(5)); 12 -> it.copy(type = 3, values = listOf(2, 7, 0, 100)); else -> it } })
    }
    /** The same unit with a preset that has no command, no footswitch and no hold in use. */
    private fun withoutCommands(): UiState = withCommands().let { st ->
        st.copy(commands = List(13) { Preset.Command(it, 0, emptyList()) }, controllers = emptyList(), switches = emptyList(), settings = st.settings + (210..214).map { pick(it, "Off") })
    }
    /** A stock unit: no hold functions, no footswitches beyond FS5. */
    private fun stock(): UiState = preset(chain).let { st -> st.copy(settings = st.settings - ((210..222) + 252).toSet()) }
    /** FS1 and FS2, held, both act as FS6, which turns the Chorus on and off in this preset. */
    private fun shared(): UiState = withCommands().let { st -> st.copy(settings = st.settings + pick(210, "FS6")) }

    private val nowhere = FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> })
    @Composable
    private fun CommandsOf(st: UiState, start: Int = -1, held: Boolean = false, list: Boolean = false, actions: FsActions = nowhere) =
        CommandCenter(st, model.labels, model.settingDefs, blockRefs(st, model.catalog), actions, {}, start, held, list)

    /**
     * The Command Center at the window the test is given, a picture each: the drawing with commands and with none, the list,
     * a command open for four kinds (an Instant's MIDI CC, a footswitch's CC Toggle, a pedal's MIDI CC, an Instant's Bank/Prog),
     * and a footswitch at its hold for each thing a hold does, and on a stock unit.
     */
    private fun commandCenter(size: String) {
        var shot by androidx.compose.runtime.mutableStateOf(0)
        val st = withCommands()
        val shots: List<Pair<String, @Composable () -> Unit>> = listOf(
            "command-center" to { CommandsOf(st) },
            "command-center-empty" to { CommandsOf(withoutCommands()) },
            "command-center-list" to { CommandsOf(st, list = true) },
            "command-center-stock" to { CommandsOf(stock()) },
            "command-editor-midi-cc" to { CommandsOf(st, start = 0) },
            "command-editor-bank-prog" to { CommandsOf(st, start = 1) },
            "command-editor-cc-toggle" to { CommandsOf(st, start = 7) },
            "command-editor-pedal" to { CommandsOf(st, start = 11) },
            "footswitch-hold-function" to { CommandsOf(st, start = 6, held = true) },
            "footswitch-hold-block" to { CommandsOf(st, start = 7, held = true) },
            "footswitch-hold-command" to { CommandsOf(st, start = 8, held = true) },
            "footswitch-hold-stock" to { CommandsOf(stock(), start = 6, held = true) },
        )
        compose.setContent { Themed { androidx.compose.runtime.key(shot) { shots[shot].second() } } }
        for (i in shots.indices) {
            shot = i
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$dir/${shots[i].first}-$size.png")
        }
    }
    @Test fun commandsTablet() = commandCenter("tablet")
    @Config(qualifiers = TABLET_STANDING) @Test fun commandsTabletStanding() = commandCenter("tablet-standing")
    @Config(qualifiers = PHONE) @Test fun commandsPhone() = commandCenter("phone-standing")
    @Config(qualifiers = PHONE_SMALL) @Test fun commandsPhoneSmall() = commandCenter("phone-small-standing")
    @Config(qualifiers = PHONE_LYING) @Test fun commandsPhoneLying() = commandCenter("phone-lying")
    @Config(qualifiers = "pt-rBR-$TABLET") @Test fun commandsTabletPt() = commandCenter("tablet-pt")
    @Config(qualifiers = "pt-rBR-$PHONE") @Test fun commandsPhonePt() = commandCenter("phone-standing-pt")

    /** FS1 at its hold as the global settings open it. */
    @Composable
    private fun HoldOf(st: UiState, actions: FsActions = nowhere) = FootswitchDialog(1, st, model.settingDefs, model.labels, blockRefs(st, model.catalog), actions, startHeld = true, global = true) {}

    /**
     * A hold given a function none of the footswitches behind a hold has yet, where the one this footswitch acts as is shared:
     * the app asks first, says who else the change reaches, and offers a footswitch that reaches nobody.
     */
    private fun holdAsks(name: String, choice: String, function: String, other: String) {
        compose.setContent { Themed { HoldOf(shared()) } }
        compose.onNodeWithText(choice).performScrollTo().performClick()
        compose.onNodeWithText(function).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(other).assertExists()
        captureScreenRoboImage("$dir/$name.png")
    }
    @Test fun holdAsksTablet() = holdAsks("footswitch-hold-asks-tablet", "Do a function of the HX Stomp", "All bypass", "Use FS8 instead")
    @Config(qualifiers = PHONE) @Test fun holdAsksPhone() = holdAsks("footswitch-hold-asks-phone-standing", "Do a function of the HX Stomp", "All bypass", "Use FS8 instead")
    @Config(qualifiers = "pt-rBR-$TABLET") @Test fun holdAsksTabletPt() = holdAsks("footswitch-hold-asks-tablet-pt", "Usar uma função do HX Stomp", "Bypass geral", "Usar FS8")
    @Config(qualifiers = "pt-rBR-$PHONE") @Test fun holdAsksPhonePt() = holdAsks("footswitch-hold-asks-phone-standing-pt", "Usar uma função do HX Stomp", "Bypass geral", "Usar FS8")

    /** What a hold's choice writes is settings the Footswitches page already wrote, and only once the question is answered. */
    @Test fun holdWritesWhatTheSettingsPageWrote() {
        val settings = mutableListOf<Pair<Int, Mp>>()
        val others = mutableListOf<String>()
        val actions = FsActions({ slot, _, _ -> others += "command $slot" }, { id, v -> settings += id to v }, { cell, cc -> others += "cc $cell $cc" })
        compose.setContent { Themed { HoldOf(withCommands(), actions) } }
        // FS1's hold is Preset down; Snapshot up is another function the hold setting has itself: one setting
        compose.onNodeWithText("Snapshot up").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue("nothing is written before the answer", settings.isEmpty())
        compose.onNodeWithText("Change").performClick()
        compose.waitForIdle()
        assertEquals(listOf(pick(210, "SnpshtUp")), settings)
        // Bank up is a function only another footswitch has: FS1 is made to act as a free one, which is given the function
        settings.clear()
        compose.onNodeWithText("Bank up").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Change").performClick()
        compose.waitForIdle()
        assertEquals(listOf(pick(210, "FS8"), pick(220, "Bank Up")), settings)
        assertTrue("and nothing else: $others", others.isEmpty())
    }

    /** A footswitch of the Footswitches page opens whole, by a tap on it. */
    private fun footswitchOpens(name: String, said: String) {
        compose.setContent { Themed { SettingsScreen(withCommands(), model, {}, "Footswitches") } }
        compose.onNode(hasContentDescription(said, substring = true)).performScrollTo().performClick()
        compose.waitForIdle()
        captureScreenRoboImage("$dir/$name.png")
    }
    @Test fun footswitchOpensTablet() = footswitchOpens("footswitch-panel-tablet", "FS2. Pressed")
    @Config(qualifiers = PHONE) @Test fun footswitchOpensPhone() = footswitchOpens("footswitch-panel-phone-standing", "FS2. Pressed")
    @Config(qualifiers = "pt-rBR-$TABLET") @Test fun footswitchOpensTabletPt() = footswitchOpens("footswitch-panel-tablet-pt", "FS2. Ao pisar")
    @Config(qualifiers = "pt-rBR-$PHONE") @Test fun footswitchOpensPhonePt() = footswitchOpens("footswitch-panel-phone-standing-pt", "FS2. Ao pisar")

    /** Every place that fires a command is a named thing to act on, on the drawing and in the list alike. */
    @Test fun commandSourcesAreNamed() {
        compose.setContent { Themed { CommandsOf(withCommands()) } }
        for (said in listOf("Instant 1: CC 64 = 127 · ch 1", "Instant 4: nothing", "EXP 1: CC 11: 0–127 · ch Base")) compose.onNodeWithContentDescription(said).assertHasClickAction()
        compose.onNode(hasContentDescription("FS1. Pressed: CC 20 = 127 · ch 1 + Scream 808. Held: Preset down", substring = true)).assertHasClickAction()
        compose.onNodeWithText("List").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("FS2 · Held").assertExists()
    }

    private fun browser(name: String) = screen(name) {
        val amp = model.catalog.browser.flatMap { it.second }.first { it.second.name == "Cali 400 Ch1" }
        val starred = model.catalog.browser.flatMap { it.second }.filter { it.second.name in setOf("Scream 808", "Plate", "Transistor Tape") }.map { it.second.symbol }.toSet()
        Browser(model.catalog, model.labels, 6140, br.app.hxpad.core.Firmware.LIMIT, amp.first, {}, {}, favourites = starred + amp.second.symbol)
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

    /** A locked value touched says so and stays; a finger that scrolls the list, or a name's own tap, does not hear it (issue 31). */
    @Test fun aLockedKnobSaysSo() = lockedSays(scrolls = false)
    @Test fun aLockedKnobSaysSoInAListThatScrolls() = lockedSays(scrolls = true)
    private fun lockedSays(scrolls: Boolean) {
        var said = 0; var turned = 0; var named = 0
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Box(if (scrolls) Modifier.requiredSize(360.dp, 200.dp) else Modifier) { Knobs("Cali 400 Ch1", true, PREVIEW_VALUES, PREVIEW_KNOBS, {}, { _, _ -> turned++ }, locked = true, onLocked = { said++ }, onControl = { named++ }, tint = colour("amp")) }
        } } }
        val drive = compose.onNodeWithContentDescription("Drive")
        fun drag(x: Float, y: Float) { drive.performTouchInput { down(center); repeat(6) { moveBy(androidx.compose.ui.geometry.Offset(x, y), 16) }; up() }; compose.waitForIdle() }
        drag(12f, 0f); assertEquals("dragged sideways", 1, said)
        drive.performTouchInput { down(center); up() }; compose.waitForIdle(); assertEquals("tapped", 2, said)
        compose.onNodeWithText("Drive").performTouchInput { down(center); up() }; compose.waitForIdle(); assertEquals("the name's own tap", 2 to 1, said to named)
        drag(0f, -12f); assertEquals("dragged up", if (scrolls) 2 else 3, said)
        assertEquals(0, turned)
    }
}

/** A unit with a customised firmware of the version the catalogs were read from, from before it told what it has: every feature. */
internal val HXTRA = br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.HXTRA_UNTOLD, version = br.app.hxpad.core.Firmware.KNOWN_VERSION, device = br.app.hxpad.core.Firmware.KNOWN_DEVICE)

/** The kind of block a unit makes of a model, as far as the count of its values goes: a delay, a reverb and an FX Loop keep their trails. */
internal fun kindOf(m: Catalog.Model) = when (m.category) { "delay", "reverb" -> 8; "fxloop" -> 9; else -> 1 }

/** A model's values as a unit sends them, at their defaults: as many as it keeps for the model (core's Firmware.values). */
internal fun valuesOf(m: Catalog.Model): List<Mp> {
    val all = m.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
    val n = br.app.hxpad.core.Firmware.values(m.category, m.knobs.map { it.id }, kindOf(m))
    return all.take(n) + List(maxOf(0, n - all.size)) { Mp.Bool(true) }
}

@Composable
internal fun Themed(content: @Composable () -> Unit) = MaterialTheme(colorScheme = darkColorScheme()) {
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
