package br.app.hxpad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Global EQ's drawing is made of its values: a band is as high as its gain where its frequency is, a cut 3 dB down at its corner. */
class EqCurveTest {
    @Test fun aBellIsItsGainAtItsFrequency() {
        assertEquals(6f, EqCurve.bell(1000f, EqCurve.Band(1000f, 6f, 0.7f)), 0.001f)
        assertEquals(-12f, EqCurve.bell(250f, EqCurve.Band(250f, -12f, 4f)), 0.001f)
    }

    @Test fun aBellDoesNothingFarAway() {
        assertEquals(0f, EqCurve.bell(20f, EqCurve.Band(8000f, 12f, 2f)), 0.05f)
        assertEquals(0f, EqCurve.bell(500f, EqCurve.Band(500f, 0f, 1f)), 0f)
    }

    @Test fun aNarrowerBellReachesLessFar() {
        val wide = EqCurve.bell(2000f, EqCurve.Band(1000f, 9f, 0.5f))
        val narrow = EqCurve.bell(2000f, EqCurve.Band(1000f, 9f, 5f))
        assertTrue("$narrow < $wide", narrow < wide)
    }

    @Test fun aCutIsThreeDecibelsDownAtItsCorner() {
        assertEquals(-3.01f, EqCurve.lowCut(80f, 80f), 0.01f)
        assertEquals(-3.01f, EqCurve.highCut(8000f, 8000f), 0.01f)
        assertEquals(-12.3f, EqCurve.lowCut(40f, 80f), 0.1f)
        assertEquals(0f, EqCurve.highCut(100f, 8000f), 0.01f)
    }

    @Test fun theWholeIsTheSumOfItsParts() {
        val bands = listOf(EqCurve.Band(100f, 3f, 1f), EqCurve.Band(1000f, -4f, 2f), EqCurve.Band(5000f, 2f, 1f))
        val whole = EqCurve.db(1000f, 40f, bands, 12000f)
        assertEquals(EqCurve.lowCut(1000f, 40f) + bands.map { EqCurve.bell(1000f, it) }.sum() + EqCurve.highCut(1000f, 12000f), whole, 0.0001f)
    }
}
