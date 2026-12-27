package br.app.hxpad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TapTempoTest {
    private fun after(vararg taps: Long): Float? { val t = TapTempo(); var r: Float? = null; for (x in taps) r = t.tap(x); return r }

    @Test fun `one tap says nothing and two make a tempo`() {
        assertNull(after(1000)); assertEquals(120f, after(1000, 1500))
    }
    @Test fun `a tap a little off is averaged`() = assertEquals(120f, after(0, 480, 1010, 1490, 2000)!!, 0.5f)
    @Test fun `after a pause the count starts again`() = assertEquals(100f, after(0, 500, 1000, 9000, 9600))
    @Test fun `another tempo is taken up at its second beat`() {
        val t = TapTempo(); for (x in listOf(0L, 500, 1000, 1500)) t.tap(x)
        assertEquals(60f, t.tap(2500)); assertEquals(60f, t.tap(3500))
    }
    @Test fun `it stays inside what the unit takes`() = assertEquals(240f, after(0, 100, 200))
    @Test fun `only the last beats count`() {
        val t = TapTempo(); var at = 0L; var r: Float? = null
        repeat(4) { r = t.tap(at); at += 500 }; repeat(6) { r = t.tap(at); at += 550 }
        assertEquals(109.1f, r!!, 1.2f)
    }
}
