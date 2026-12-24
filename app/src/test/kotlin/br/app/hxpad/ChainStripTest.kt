package br.app.hxpad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the chain of a phone standing puts its cells, what is under a point of it and how far it rolls. */
class ChainStripTest {
    private val phones = listOf(320f, 360f, 393f, 411f, 480f, 599f)
    private val fonts = listOf(0.85f, 1f, 1.3f, 2f)
    private fun every(check: (StripLayout) -> Unit) { for (w in phones) for (f in fonts) check(StripLayout(w, f, true)) }

    @Test fun `a cell takes a finger`() = every { assertTrue(it.cellWidth >= 48 && it.cellHeight >= 48) }

    @Test fun `rolled to the start, the window ends part of the way into a cell`() = every { s ->
        val cut = (1..8).single { s.viewport > s.left(it) - s.gap && s.viewport <= s.left(it) + s.pitch - s.gap }
        assertTrue("${s.viewport}: cell $cut shows whole or not at all", s.viewport > s.left(cut) && s.viewport < s.left(cut) + s.cellWidth)
    }

    @Test fun `larger text takes larger cells, up to a quarter more`() {
        assertTrue(StripLayout(360f, 1.3f, true).cellWidth > StripLayout(360f, 1f, true).cellWidth)
        assertEquals(StripLayout(360f, 1.25f, true).cellWidth, StripLayout(360f, 2f, true).cellWidth, 0f)
    }

    @Test fun `the middle of every cell is that cell, and between cells there is none`() = every { s ->
        for (row in 0..1) for (position in 1..8) assertEquals(row * 10 + position, s.cellAt(s.left(position) + s.cellWidth / 2, s.middle(row)))
        assertEquals(0, s.cellAt(s.gapBefore(3), s.middle(0)))
        assertEquals(0, s.cellAt(s.left(3) + 1, s.cellHeight + s.between / 2))
    }

    @Test fun `with path B folded there is only the first row`() {
        val s = StripLayout(360f, 1f, false)
        assertEquals(s.cellHeight, s.height, 0f)
        assertEquals(0, s.cellAt(s.left(1) + 1, s.cellHeight + s.between + 1))
    }

    @Test fun `the merge is never on the split's node`() = every { s ->
        for (split in 1..8) for (merge in split..9) assertTrue(s.mergeX(split, merge) - s.splitX(split) >= 47.9f)
        assertEquals(s.gapBefore(7), s.mergeX(3, 7), 0f)
    }

    @Test fun `what is in sight stays put and what is not comes to the middle, within the ends`() = every { s ->
        assertEquals(0f, s.reveal(s.left(1), s.left(1) + s.cellWidth, 0f), 0f)
        val past = (1..8).first { s.left(it) + s.cellWidth > s.viewport }
        val to = s.reveal(s.left(past), s.left(past) + s.cellWidth, 0f)
        assertEquals((s.left(past) + s.cellWidth / 2 - s.viewport / 2).coerceIn(0f, s.maxScroll), to, 0.5f)
        assertEquals(s.maxScroll, s.reveal(s.outLeft, s.width, 0f), 0.01f)
        assertEquals(0f, s.reveal(0f, s.left(1), s.maxScroll), 0f)
    }

    @Test fun `the overview holds the whole chain and a touch on it rolls there`() = every { s ->
        val wide = s.viewport - 16
        assertEquals(0f, s.toOverview(0f, wide), 0f)
        assertEquals(wide, s.toOverview(s.width, wide), 0.01f)
        var last = -1f
        for (x in 0..s.width.toInt() step 7) s.toOverview(x.toFloat(), wide).also { assertTrue(it >= last); last = it }
        assertEquals(0f, s.scrollFor(0f, wide), 0f)
        assertEquals(s.maxScroll, s.scrollFor(wide, wide), 0.01f)
        val place = s.toOverview(s.left(5) + s.cellWidth / 2, wide)
        assertEquals(s.left(5) + s.cellWidth / 2, s.scrollFor(place, wide) + s.viewport / 2, 0.5f)
    }
}
