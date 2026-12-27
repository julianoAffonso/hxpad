package br.app.hxpad.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.Rectangle

/** The window comes back where it was: its size, its screen, and whether it filled it. */
class PlaceTest {
    private val main = Rectangle(0, 0, 1920, 1080); private val left = Rectangle(-1600, 0, 1600, 900)
    private fun state(x: Int, y: Int, w: Int, h: Int, fills: WindowPlacement = WindowPlacement.Floating) = WindowState(fills, position = WindowPosition(x.dp, y.dp), size = DpSize(w.dp, h.dp))

    @Test fun `what is kept is read back, and nonsense is not`() {
        val p = Place(-1500, 40, 1000, 700, WindowPlacement.Maximized)
        assertEquals(p, Place.parse("$p")); assertNull(Place.parse(null)); assertNull(Place.parse("1,2,3")); assertNull(Place.parse("1,2,0,5,Floating"))
    }
    @Test fun `on the second screen while it is there, else as at first`() {
        val p = Place(-1500, 40, 1000, 700)
        assertEquals(p, p.on(listOf(main, left))); assertNull(p.on(listOf(main)))
    }
    @Test fun `a screen now smaller takes the window whole`() = assertEquals(Place(0, 0, 1280, 720), Place(100, 200, 1800, 1000).on(listOf(Rectangle(0, 0, 1280, 720))))
    @Test fun `one that fills a screen keeps the size it goes back to, and that screen`() {
        val before = Place(100, 100, 1000, 700)
        assertEquals(before.copy(fills = WindowPlacement.Maximized), Place.of(state(0, 0, 1920, 1080, WindowPlacement.Maximized), before, listOf(main, left)))
        assertEquals(Place(-1300, 100, 1000, 700, WindowPlacement.Fullscreen), Place.of(state(-1600, 0, 1600, 900, WindowPlacement.Fullscreen), before, listOf(main, left)))
    }
    @Test fun `kept, and there again the next time`() {
        val kept = testApp().kept("window"); kept.edit().putString("place", "-1500,40,1000,700,Floating").apply()
        assertEquals(WindowPosition(-1500.dp, 40.dp), Place.state(kept, listOf(main, left), usable = null).position)
        assertEquals(DpSize(1180.dp, 780.dp), Place.state(kept, listOf(main), usable = null).size)
    }
}
