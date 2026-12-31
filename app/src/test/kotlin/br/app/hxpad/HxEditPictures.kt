@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The menus and windows of what HX Edit has and the app gained, at a phone and a tablet, standing and lying. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class HxEditPictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()) }

    private fun preset(selected: Int = 0): UiState {
        val ids = model.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        val blocks = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus").mapIndexed { i, what ->
            val id = ids.getValue(what)
            val values = model.catalog[id]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
            Preset.Block(0, i, id, -1, 0, true, values, values.size)
        }
        return UiState(link = Link.Connected, preset = 12, name = "Sweet Child Lead", modified = true, canUndo = true, dsp = 6140, volume = 0.75f, volumeControls = 1,
            names = List(126) { if (it == 12) "Sweet Child Lead" else "Preset $it" }, selected = selected, blocks = blocks,
            snapshots = listOf("Clean", "Crunch", "Lead").map { Preset.Snapshot(it, true) }, snapshot = 2, irs = listOf(Session.Ir(0, "Mesa 4x12 SM57"), Session.Ir(1, "Greenback 421")),
            commands = List(13) { Preset.Command(it, 0, emptyList()) })
    }

    @Composable private fun Themed(content: @Composable () -> Unit) = MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) { content() } } }
    @Composable private fun EditorOf(st: UiState) = Editor(st, model, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})

    private val size: String get() {
        val m = RuntimeEnvironment.getApplication().resources.displayMetrics
        val w = m.widthPixels / m.density; val h = m.heightPixels / m.density
        return (if (minOf(w, h) >= 600) "tablet" else "phone") + if (w < h) "-standing" else "-lying"
    }

    private fun shoot(name: String) { compose.waitForIdle(); captureScreenRoboImage("$dir/$name-$size.png") }

    private fun snapshotBypass() {
        compose.setContent { Themed { EditorOf(preset(selected = 3)) } }
        compose.onNodeWithContentDescription("More for this block").performClick()
        compose.onNodeWithText("Snapshots do not turn this block on or off").performScrollTo()
        shoot("snapshot-bypass")
    }
    @Test fun snapshotBypassPhone() = snapshotBypass()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun snapshotBypassPhoneLying() = snapshotBypass()
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun snapshotBypassTablet() = snapshotBypass()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun snapshotBypassTabletStanding() = snapshotBypass()

    private fun commands(start: Int, then: () -> Unit) {
        val st = preset().let { st -> st.copy(commands = List(13) { i -> when (i) { 0 -> Preset.Command(0, 19, listOf(2, 0, 1, 7, 0, 0)); 6 -> Preset.Command(6, 1, listOf(1, 20, 127, 0, 0, 0)); else -> Preset.Command(i, 0, List(6) { 0 }) } },
            commandClip = listOf(Preset.Command(0, 19, listOf(2, 0, 1, 7, 0, 0)))) }
        compose.setContent { Themed { CommandCenter(st, model.labels, model.settingDefs, blockRefs(st, model.catalog), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }), {}, start) } }
        then()
    }
    private fun commandMenu() = commands(-1) {
        compose.onNodeWithContentDescription("Menu").performClick()
        shoot("commands-menu")
        compose.onNodeWithText("Remove all commands…").performClick()
        shoot("commands-clear")
    }
    private fun commandSlot() = commands(1) { shoot("commands-slot") }
    @Test fun commandMenuPhone() = commandMenu()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun commandMenuPhoneLying() = commandMenu()
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun commandMenuTablet() = commandMenu()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun commandMenuTabletStanding() = commandMenu()
    @Test fun commandSlotPhone() = commandSlot()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun commandSlotPhoneLying() = commandSlot()
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun commandSlotTablet() = commandSlot()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun commandSlotTabletStanding() = commandSlot()

    private fun setlist() {
        compose.setContent { Themed { RestoreAllDialog(126, false, {}, {}, list = true) } }
        shoot("setlist-restore-all")
    }
    private fun refused() {
        val said = RuntimeEnvironment.getApplication().getString(R.string.setlist_not_same, 2, "003 Sweet Child Lead\n• 041 WWWWWWWWWWWWWWWW")
        compose.setContent { Themed { NoticeDialog(said, {}) } }
        shoot("setlist-refused")
    }
    @Test fun setlistPhone() = setlist()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun setlistPhoneLying() = setlist()
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun setlistTablet() = setlist()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun setlistTabletStanding() = setlist()
    @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") @Test fun refusedPhonePt() = refused()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun refusedPhoneLying() = refused()

    /** The long press on an IR of the list: the window that renames it, and where the export and the copy are. */
    private fun irActions() {
        val st = preset(selected = 1).let { st ->
            val values = model.catalog[149]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
            st.copy(blocks = listOf(Preset.Block(0, 0, 149, -1, 0, true, values, values.size)))
        }
        compose.setContent { Themed { EditorOf(st) } }
        compose.onNode(hasText("Mesa 4x12 SM57", substring = true)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Greenback 421").performTouchInput { longClick() }
        shoot("ir-actions")
        compose.onNodeWithText("Copy or move to another slot…").performScrollTo().performClick()
        shoot("ir-place")
    }
    @Test fun irPhone() = irActions()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun irPhoneLying() = irActions()
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun irTablet() = irActions()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun irTabletStanding() = irActions()

    private fun clearBlocks() {
        compose.setContent { Themed { EditorOf(preset()) } }
        compose.onNodeWithContentDescription("Menu").performClick()
        shoot("menu")
        compose.onNodeWithText("Remove all blocks…").performScrollTo().performClick()
        shoot("clear-blocks")
    }
    @Test fun clearBlocksPhone() = clearBlocks()
    @Config(qualifiers = "w640dp-h360dp-xhdpi") @Test fun clearBlocksPhoneLying() = clearBlocks()
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun clearBlocksTablet() = clearBlocks()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun clearBlocksTabletStanding() = clearBlocks()
}
