@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import br.app.hxpad.core.Preset
import com.github.takahirom.roborazzi.captureRoboImage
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
private const val NARROW = "w320dp-h640dp-xhdpi"
private const val TABLET_STANDING = "w600dp-h960dp-hdpi"

/** The chain on a phone standing, in the shapes a preset takes: one path, two that part and join in different places, none, full. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = android.app.Application::class)
class ChainPictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val model by lazy { HxViewModel(RuntimeEnvironment.getApplication()).also { it.use(HXTRA) } }

    private val row = listOf("Scream 808", "Deluxe Comp", "Cali 400 Ch1", "Chorus", "Transistor Tape", "Plate", "Simple Pitch", "Parametric")
    private val other = listOf("Minotaur", "Glitz", "Ducked Delay", "Hall", "Teemah!", "Ganymede", "Optical Trem", "Simple Delay")

    /** [a] and [b]: the positions of each row that hold a block, 1 to 8. */
    private fun preset(a: List<Int>, b: List<Int> = emptyList(), split: Int = 3, merge: Int = 7, selected: Int = 0, max: Int = 16, moving: Int = 0): UiState {
        val ids = model.catalog.browser.flatMap { it.second }.associate { it.second.name to it.first }
        fun block(line: Int, at: Int, what: String): Preset.Block {
            val id = ids.getValue(what)
            return Preset.Block(line, at - 1, id, -1, kindOf(model.catalog[id]!!), at != 3, valuesOf(model.catalog[id]!!), model.catalog[id]!!.knobs.size)
        }
        model.load.value = 58
        return UiState(link = Link.Connected, runs = HXTRA, preset = 12, name = "Sweet Child Lead", modified = true, dsp = 6140, volume = 0.75f, volumeControls = 1,
            names = List(126) { "Preset $it" }, maxBlocks = max, selected = selected, moving = moving,
            blocks = a.map { block(0, it, row[it - 1]) } + b.map { block(1, it, other[it - 1]) },
            snapshots = listOf("Clean", "Crunch", "Lead", "Ambient").map { Preset.Snapshot(it, true) }, snapshot = 2,
            split = if (b.isEmpty()) null else Preset.Routing(257, emptyList()), merge = if (b.isEmpty()) null else Preset.Routing(151, emptyList()),
            splitAt = if (b.isEmpty()) 0 else split, mergeAt = if (b.isEmpty()) 9 else merge,
            switches = listOf(Preset.Switch(0, 0, 1, 1, "Scream 808", "", false), Preset.Switch(1, 1, 1, 3, "Cali 400 Ch1", "", false), Preset.Switch(1, 1, 1, 4, "Chorus", "", false)))
    }

    @Composable private fun EditorOf(st: UiState) = Editor(st, model, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    private fun shoot(name: String, st: UiState) {
        compose.setContent { Themed { EditorOf(st) } }
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }

    private val one = preset((1..6).toList(), selected = 4)
    private val parted = preset((1..6).toList(), listOf(2, 3), split = 2, merge = 5, selected = 4)
    private val empty = preset(emptyList())
    private val full = preset((1..8).toList(), (1..8).toList(), split = 1, merge = 9, selected = 4)

    @Test fun oneRow() = shoot("chain-one-row", one)
    @Test fun twoRows() = shoot("chain-two-rows", parted)
    @Test fun emptyPreset() = shoot("chain-empty", empty)
    @Test fun sixteen() = shoot("chain-full", full)
    @Config(qualifiers = NARROW) @Test fun narrowTwoRows() = shoot("chain-narrow-two-rows", parted)
    @Config(qualifiers = NARROW) @Test fun narrowFull() = shoot("chain-narrow-full", full)
    @Config(qualifiers = PHONE, fontScale = 1.6f) @Test fun bigFont() = shoot("chain-big-font", parted)
    @Config(qualifiers = NARROW, fontScale = 2f) @Test fun narrowBigFont() = shoot("chain-narrow-big-font", full)
    @Test fun moving() = shoot("chain-moving", parted.copy(moving = 2))

    @Config(qualifiers = TABLET_STANDING) @Test fun tabletStandingNodes() = shoot("chain-tablet-standing-nodes", parted.copy(selected = 0))
    @Config(qualifiers = TABLET_STANDING) @Test fun tabletStandingBlock() = shoot("chain-tablet-standing-block", parted)
    @Config(qualifiers = TABLET_STANDING) @Test fun tabletStandingClose() = shoot("chain-tablet-standing-close", preset(listOf(1, 2), listOf(3), split = 3, merge = 3))
    @Test fun phoneNodes() = shoot("chain-phone-nodes", parted.copy(selected = 0))
    @Test fun phoneOnePathNodes() = shoot("chain-phone-one-path-nodes", one.copy(selected = 0))
    @Config(qualifiers = NARROW, fontScale = 1.6f) @Test fun narrowNodes() = shoot("chain-narrow-nodes", parted.copy(selected = 0))

    /** Every end has its Copy, and what is copied is offered to the next preset under its chain. */
    private fun ends(name: String) {
        val split = Preset.Routing(257, listOf(br.app.hxpad.core.Mp.F32(0.5f), br.app.hxpad.core.Mp.F32(0.5f), br.app.hxpad.core.Mp.Bool(false)))
        val st = androidx.compose.runtime.mutableStateOf(parted.copy(selected = 0, inputSource = 3, output = listOf(br.app.hxpad.core.Mp.F32(0.5f), br.app.hxpad.core.Mp.F32(0f)), split = split))
        compose.setContent { Themed { EditorOf(st.value) }; androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) { Passing(model.told.collectAsState().value) } }
        for (e in listOf(HxViewModel.IN, HxViewModel.OUT, HxViewModel.MERGE, HxViewModel.SPLIT)) {
            st.value = st.value.copy(end = e); compose.waitForIdle()
            val hidden = compose.onAllNodesWithText("Copy").fetchSemanticsNodes().isEmpty()
            if (hidden) compose.onNodeWithContentDescription("More for this block").performClick()
            compose.onNodeWithText("Copy").assertIsDisplayed()
            if (hidden) compose.onNodeWithText("Cancel").performClick()
        }
        // said low on the screen for a moment, and gone
        compose.mainClock.autoAdvance = false
        if (compose.onAllNodesWithText("Copy").fetchSemanticsNodes().isEmpty()) { compose.onNodeWithContentDescription("More for this block").performClick(); compose.mainClock.advanceTimeBy(500) }
        compose.onNodeWithText("Copy").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Split copied. Open the other preset to paste.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("$dir/$name-copied.png")
        compose.mainClock.advanceTimeBy(4000)
        compose.onAllNodesWithText("Split copied. Open the other preset to paste.").assertCountEquals(0)
        compose.mainClock.autoAdvance = true
        model.copyEnd(HxViewModel.IN)      // the model's own state: an empty preset's
        st.value = st.value.copy(end = 0); compose.waitForIdle()
        compose.onNodeWithText("Paste Input").assertIsDisplayed()
        compose.onRoot().captureRoboImage("$dir/$name-paste.png")
    }

    /** A command that takes its time dims what it is about to change; the arrows and undo stay. */
    @Config(qualifiers = TABLET_STANDING) @Test fun workingOnTheTablet() {
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { EditorOf(parted.copy(busy = true)) } }
        compose.mainClock.advanceTimeBy(100)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Working…")).assertCountEquals(0)
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithContentDescription("Working…").assertIsDisplayed()
        compose.onRoot().captureRoboImage("$dir/working-tablet-standing.png")
    }
    @Config(qualifiers = TABLET_STANDING) @Test fun endsOnTheTablet() = ends("ends-tablet-standing")
    @Test fun endsOnThePhone() = ends("ends-phone")

    /** While another preset is on its way the one left is covered: no block of it can be read or touched, and the arrows can. */
    private fun opening(name: String) {
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { EditorOf(parted.copy(target = 13, selected = 0)) } }
        compose.mainClock.advanceTimeBy(100)
        compose.onAllNodesWithText("Opening 013 Preset 13…").assertCountEquals(0)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Opening 013 Preset 13…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next preset").assertIsDisplayed().assertHasClickAction()
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }
    @Config(qualifiers = TABLET_STANDING) @Test fun openingOnTheTablet() = opening("opening-tablet-standing")
    @Test fun openingOnThePhone() = opening("opening-phone")

    /** Each cell says where it is, the far end is reached by rolling to it, and the split opens from its node. */
    @Test fun everyPlaceIsSaidAndReached() {
        compose.setContent { Themed { EditorOf(parted) } }
        compose.onNodeWithContentDescription("Scream 808, path A, position 1").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("Cali 400 Ch1, off, path A, position 3").assertHasClickAction()
        compose.onNodeWithContentDescription("Empty, path B, position 8").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNode(hasText("OUT") and hasAnyAncestor(hasScrollAction())).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Split").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("Path B parts before position 2", substring = true).assertIsDisplayed()
    }

    /** The block that is open is in sight however far along the chain it is. */
    @Test fun theOpenBlockIsInSight() {
        compose.setContent { Themed { EditorOf(full.copy(selected = 18)) } }
        compose.onNodeWithContentDescription("Simple Delay, path B, position 8").assertIsDisplayed()
    }

    /** Held and carried past the right of the window, a block rolls the strip along and is put down on a cell that was out of it. */
    @Test fun aBlockIsCarriedPastTheWindow() {
        val drops = mutableListOf<Pair<Int, Int>>()
        compose.setContent { Themed { ChainStrip(preset(listOf(1)), model.catalog, {}, { _, _ -> }, { from, to -> drops += from to to }, {}) { _, _ -> } } }
        val block = compose.onNodeWithContentDescription("Scream 808, path A, position 1")
        compose.mainClock.autoAdvance = false
        block.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1000)
        block.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(270 * density, 0f)) }
        compose.mainClock.advanceTimeBy(3000)
        // rolled to the end, the finger comes back from the edge onto a cell
        block.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(-130 * density, 0f)) }
        compose.mainClock.advanceTimeBy(500)
        block.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, drops.size)
        assertTrue("put down far along: ${drops.single()}", drops.single().first == 1 && drops.single().second >= 6)
    }
}
