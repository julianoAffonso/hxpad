package br.app.hxpad.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeTest {
    @Test fun `somebody already playing when it begins is heard all the same, and a loud hiss is not taken for playing`() {
        fun first(level: Float, strums: Boolean): Double { val t = Take(2.0); val n = Audio.RATE / 100
            for (p in 0 until 500) { val x = FloatArray(n) { i -> val s = (p * n + i).toDouble() / Audio.RATE; (level * kotlin.math.sin(2 * Math.PI * 220 * s) * (if (strums) kotlin.math.exp(-(s % 0.25) * 2) else 1.0)).toFloat() }
                t.add(x, x); if (t.phase != Take.Phase.WAITING) return p / 100.0 }; return 99.0 }
        assertTrue("${first(0.5f, true)}", first(0.5f, true) < 1.0)
        assertEquals("-43 dBFS of hum", 99.0, first(0.01f, false), 0.0)
    }

    private val rate = Audio.RATE
    private fun hiss(seconds: Double, level: Float = 1e-4f, seed: Int = 1) = Random(seed).let { r -> FloatArray((seconds * rate).toInt()) { (r.nextFloat() * 2 - 1) * level } }
    private fun tone(seconds: Double, level: Float = 0.2f) = FloatArray((seconds * rate).toInt()) { (level * sin(2 * PI * 220 * it / rate)).toFloat() }
    private fun Take.feed(l: FloatArray, r: FloatArray = l): Take { var i = 0; while (i < l.size) { val n = minOf(480, l.size - i); if (!add(l.copyOfRange(i, i + n), r.copyOfRange(i, i + n))) break; i += n }; return this }

    @Test fun `it waits through the hiss, begins just before the first note and ends by itself`() {
        val take = Take(2.0)
        take.feed(hiss(3.0))
        assertEquals(Take.Phase.WAITING, take.phase); assertEquals(3.0, take.waited, 0.02); assertEquals(2.0, take.left, 0.0); assertTrue(take.alive)
        take.feed(tone(1.0))
        assertEquals(Take.Phase.PLAYING, take.phase); assertEquals(0.9, take.left, 0.02)
        take.feed(tone(5.0))
        assertEquals(Take.Phase.DONE, take.phase); assertEquals(0.0, take.left, 0.0)
        val x = take.audio().channels[0]
        assertEquals(2 * rate, x.size)
        // a tenth of a second of what came before, then the note
        assertTrue(x.take(rate / 10 - 480).all { abs(it) < 1e-3 }); assertTrue(x.drop(rate / 10).take(960).any { abs(it) > 0.1 })
        assertNull(take.fault())
        assertFalse(take.add(tone(0.01), tone(0.01)))
    }

    @Test fun `a noisy input is not taken for playing`() {
        val take = Take(1.0).feed(hiss(5.0, 0.01f))
        assertEquals(Take.Phase.WAITING, take.phase)
        assertEquals(Take.Phase.DONE, take.feed(tone(2.0)).phase)
    }

    @Test fun `exact zeros are told from a quiet input`() {
        val take = Take(1.0).feed(FloatArray(rate))
        assertFalse(take.alive); assertEquals(Take.NOTHING, take.level, 0.0)
        assertTrue(take.feed(hiss(0.1)).alive)
    }

    @Test fun `a guitar in one of the two inputs is taken from that one, not halved`() {
        for (left in listOf(true, false)) {
            val quiet = hiss(3.0); val note = hiss(0.5) + tone(2.5)
            val take = Take(1.0).feed(if (left) note else quiet, if (left) quiet else note)
            assertEquals(0.2, take.audio().channels[0].max().toDouble(), 0.005)
        }
    }

    @Test fun `what cannot be used is said`() {
        fun of(x: FloatArray) = Take(2.0).feed(hiss(0.5) + x).fault()
        assertEquals(Take.Fault.CLIPPED, of(tone(3.0, 1f)))
        assertEquals(Take.Fault.QUIET, of(tone(3.0, 0.003f)))
        assertEquals(Take.Fault.GAPS, of(tone(0.3) + hiss(3.0)))
        assertNull(of(tone(3.0)))
    }
}
