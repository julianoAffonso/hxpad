package br.app.hxpad

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chain's size in windows of every size: it fills a tablet as it always did, and does not take over a computer's whole screen. */
class ChainSizeTest {
    private fun at(w: Int, h: Int) = chainCells((w - 16).dp, WindowClass(w.dp, h.dp))
    private fun height(cell: Dp) = cell / 1.15f * 2 + 54.dp

    @Test fun `on tablets the cells fill the width`() {
        for ((w, h) in listOf(1280 to 800, 1180 to 780, 960 to 600, 700 to 900)) {
            val (cell, gap) = at(w, h)
            assertEquals("$w x $h", (w - 16).toFloat(), (cell * 8 + gap * 9 + 80.dp).value, 0.1f)
            assertEquals(if (w >= 840) 26.dp else 14.dp, gap)
        }
    }

    @Test fun `over a computer's whole screen the chain leaves the height to the knobs`() {
        for ((w, h) in listOf(1920 to 1000, 2560 to 1360, 3440 to 1360, 1920 to 600)) {
            val (cell, gap) = at(w, h)
            assertTrue("$w x $h: ${height(cell)}", height(cell) <= maxOf(h * 0.3f, 263f).dp)
            assertTrue("$w x $h: cell $cell, gap $gap", cell >= 120.dp && gap in 26.dp..48.dp)
            assertTrue((cell * 8 + gap * 9 + 80.dp) <= (w - 15).dp)
        }
    }

    @Test fun `it never jumps while the window is pulled wider`() {
        var last = at(840, 1000).first
        for (w in 841..3000) { val cell = at(w, 1000).first; assertTrue("$w", cell >= last && cell - last < 1.dp); last = cell }
    }
}
