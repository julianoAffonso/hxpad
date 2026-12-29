package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A footswitch that calls a snapshot the firmware does not have can restart the unit (wisemandenny/hxtra#104): it is never sent. */
class SnapshotCommandTest {
    private val plain = HlxFixtures.empty()
    private fun with(press: Int, release: Int = 0) = plain.withCommand(7, 15, listOf(0, press, release))

    @Test fun `the first three snapshots, next and previous are taken`() {
        for (v in 0..5) { assertEquals(emptyList<Int>(), with(v, v).commandsPastSnapshots); Firmware(Firmware.Kind.HXTRA_UNTOLD).require(with(v, v)) }
        // other kinds have larger numbers of their own
        assertEquals(emptyList<Int>(), plain.withCommand(7, 1, listOf(1, 20, 127)).commandsPastSnapshots)
    }

    @Test fun `a preset with one past them is stopped, by its press, its release or what one snapshot keeps`() {
        for (v in 6..8) for (p in listOf(with(v), with(0, v), with(3).withSnapshotCommand(1, 7, listOf(0, v, 0)))) {
            assertEquals(listOf(7), p.commandsPastSnapshots)
            assertThrows(SnapshotCommandException::class.java) { Firmware(Firmware.Kind.HXTRA_UNTOLD).require(p) }
        }
    }

    @Test fun `an hlx of a larger Helix leaves it out and says so`() {
        fun file(press: Int) = """{"schema":"L6Preset","version":6,"data":{"device":2162694,"meta":{"name":"A"},"tone":{"dsp0":{},"dsp1":{},
            "commandFS2":{"@command":15,"@behavior":0,"@press":$press,"@relhold":0}}}}"""
        assertEquals(listOf(5), Hlx.read(file(5)).commands.map { it.values[1] })
        val eight = Hlx.read(file(10))
        assertTrue(eight.commands.isEmpty())
        assertTrue(Hlx.Left(Hlx.What.COMMAND, "FS2") in eight.left)
    }
}
