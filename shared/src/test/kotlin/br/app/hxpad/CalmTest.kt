package br.app.hxpad

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stop to readings that the unit asks for and that bring nothing new (see [Calm]). */
class CalmTest {
    private var now = 1_000L
    private val calm = Calm { now }

    @Test fun `readings that bring news are never held back`() {
        repeat(20) { calm.read(changed = true); assertFalse(calm.waits()) }
    }

    @Test fun `the same document twice running makes the next reading wait, longer each time, thirty seconds at most`() {
        calm.read(changed = false); assertFalse("once may be chance", calm.waits())
        calm.read(changed = false); assertTrue(calm.waits())
        now += Calm.FIRST_MS - 1; assertTrue(calm.waits()); now += 1; assertFalse(calm.waits())
        calm.read(changed = false); now += 2 * Calm.FIRST_MS - 1; assertTrue(calm.waits()); now += 1; assertFalse(calm.waits())
        repeat(30) { calm.read(changed = false) }
        now += Calm.MOST_MS - 1; assertTrue(calm.waits()); now += 1; assertFalse(calm.waits())
    }

    @Test fun `news, or something the user did, ends the wait`() {
        repeat(4) { calm.read(changed = false) }; assertTrue(calm.waits())
        calm.read(changed = true); assertFalse(calm.waits())
        repeat(4) { calm.read(changed = false) }; assertTrue(calm.waits())
        calm.asked(); assertFalse(calm.waits())
        calm.read(changed = false); assertFalse("and the count starts over", calm.waits())
    }

    @Test fun `what the unit said during a wait is owed a reading`() {
        calm.owed = true
        calm.read(changed = false); assertFalse(calm.owed)
    }
}
