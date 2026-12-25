package br.app.hxpad

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.app.hxpad.core.Preset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The split and the mixer dragged along the chain: they take no cell, and stop at path B's own blocks. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-mdpi", application = android.app.Application::class)
class JunctionTest {
    @get:Rule val compose = createComposeRule()
    private fun block(cell: Int) = Preset.Block(cell / 10, cell % 10 - 1, 1, -1, 1, true, emptyList(), 0)
    // every column of the first row taken, path B between columns 3 and 4: preset 121's shape, and fuller
    private val st = UiState(preset = 1, blocks = ((1..8).toList() + listOf(13, 14)).map(::block), splitAt = 3, mergeAt = 9)
    private val placed = mutableListOf<Pair<Int, Int>>()
    private var opened = 0

    private fun show(st: UiState) = compose.setContent {
        Box(Modifier.size(800.dp, 200.dp)) {
            Junctions(st, Color.Gray, (st.splitAt * 80).dp, (st.mergeAt * 80).dp, 100.dp, touch = 44.dp, node = 28.dp, letter = 11.sp, gap = { (it * 80).dp },
                onPlace = { end, at -> placed += end to at }, onEnd = { opened = it })
        }
    }
    private fun drag(what: String, by: Float) = compose.onNodeWithContentDescription(what).performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(by / 10, 0f)) }; up() }

    @Test fun `between two blocks is a place like any other`() {
        show(st)
        drag("Split", -100f); assertEquals(listOf(HxViewModel.SPLIT to 2), placed)
        drag("Mixer", -190f); assertEquals(HxViewModel.MERGE to 7, placed.last())
        assertEquals("a drag is not a tap", 0, opened)
    }

    @Test fun `they push path B's blocks as far as there is room, and stop at the ends`() {
        show(st)
        drag("Split", 460f); assertEquals("two blocks between it and the merge at 9", HxViewModel.SPLIT to 7, placed.last())
        drag("Split", -700f); assertEquals(HxViewModel.SPLIT to 1, placed.last())
        drag("Mixer", -700f); assertEquals(HxViewModel.MERGE to 3, placed.last())
    }

    private fun all(r: Routed) = Triple(r.split, r.merge, r.moves)
    @Test fun `what is in the way gives way, each to a free cell, and what is outside the path stays`() {
        assertEquals(Triple(4, 9, listOf(14 to 15, 13 to 14)), all(routed(st, HxViewModel.SPLIT, 4)))
        assertEquals(Triple(1, 9, emptyList<Any>()), all(routed(st, HxViewModel.SPLIT, 1)))
        assertEquals("the split gives way too", Triple(1, 3, listOf(13 to 11, 14 to 12)), all(routed(st, HxViewModel.MERGE, 3)))
        assertEquals("and the merge", Triple(5, 7, listOf(14 to 16, 13 to 15)), all(routed(st.copy(mergeAt = 5), HxViewModel.SPLIT, 5)))
        val apart = st.copy(blocks = listOf(12, 15, 18).map(::block), splitAt = 2, mergeAt = 7)      // 18 is a tail after the merge
        assertEquals("only what is met moves", Triple(4, 7, listOf(12 to 14)), all(routed(apart, HxViewModel.SPLIT, 4)))
        assertEquals(1..6, junctionRange(apart, HxViewModel.SPLIT)); assertEquals(3..9, junctionRange(apart, HxViewModel.MERGE))
    }

    @Test fun `a tap still opens, and a short slip moves nothing`() {
        show(st)
        compose.onNodeWithContentDescription("Mixer").performClick(); assertEquals(HxViewModel.MERGE, opened)
        drag("Mixer", -30f); assertEquals(emptyList<Any>(), placed)
    }

    @Test fun `Move lights the gaps it may go to, and a tap takes it there`() {
        show(st.copy(moving = Preset.MERGE))
        compose.onNodeWithContentDescription("Mixer → 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Mixer → 7").performClick()
        assertEquals(listOf(HxViewModel.MERGE to 7), placed)
        compose.onNodeWithContentDescription("Mixer").performClick()
        assertEquals("on itself: no move", HxViewModel.MERGE to 9, placed.last()); assertEquals(0, opened)
    }
}
