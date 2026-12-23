package br.app.hxpad.desk

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Json
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Session
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The walk meant for a real unit (`desk check`), walked first on the fake one: a mistake of the walk's own (a value of the
 * wrong type, a place that is not there) shows here, not as a refusal from somebody's HX Stomp.
 */
class CheckTest {
    private val catalog = Json.parse(File(System.getProperty("hxpad.catalog")).readText()) as Map<*, *>
    private val unit = FakeUnit().apply {
        for ((id, m) in catalog) models[(id as String).toInt()] = ((m as Map<*, *>)["knobs"] as List<*>).map { k ->
            val knob = k as Map<*, *>; val d = (knob["default"] as? Double) ?: 0.0
            when (knob["type"]) { "bool" -> Mp.Bool(d != 0.0); "int" -> Mp.Int(d.toLong()); else -> Mp.F32(d.toFloat()) }
        }
        store(121, "Mine", FakeUnit.sample())
        store(5, "Other", FakeUnit.sample().withTempo(100f))
        current = 121; buffer = FakeUnit.sample(); bufferName = "Mine"
        globals[245] = Mp.Int(1)
        maxBlocks = 16
    }
    private fun session() = Session(unit, 3000, 20)
    private val all = listOf("read", "block", "footswitch", "controllers", "hold", "commands", "rows", "twins", "cab", "snapshots", "ends", "whole", "moreblocks", "buildinfo")

    @Test fun theWholeWalkPassesAndLeavesTheUnitAsItWas() {
        assertEquals(0, Check.walk(session(), 122, all, listOf(5, 121), catalog))
        assertEquals(121, unit.current)
        assertFalse(unit.modified)
        assertNull(unit.stored[122])
        assertArrayEquals(FakeUnit.sample().encode(), unit.stored[121])
        assertTrue("nothing saved", unit.saves.isEmpty())
        assertTrue("no Global Setting written", unit.globalWrites.isEmpty())
        assertTrue("nothing written by the librarian", unit.commands(FakeUnit.LIBRARIAN).all { it in setOf(0x00, 0x01, 0x04, 0x0d, 0x70) })
        assertEquals(emptyList<String>(), unit.violations.toList())
    }

    @Test fun aPresetThatIsNotEmptyIsLeftAlone() {
        unit.store(122, "Taken", FakeUnit.sample())
        assertEquals(2, Check.walk(session(), 122, all, emptyList(), catalog))
        assertTrue(unit.commands().none { it in setOf(0x14, 0x15, 0x28, 0x1e) })
    }

    @Test fun aRefusalEndsTheWalkThereAndSaysWhereToGoOn() {
        unit.refuse[FakeUnit.EDITOR to 0x3f] = 2L to -3L
        assertEquals(3, Check.walk(session(), 122, all, emptyList(), catalog))
        assertEquals("the refused command is not sent again", 1, unit.commands().count { it == 0x3f })
        assertTrue("and nothing of the parts after it", unit.commands().none { it == 0x31 })
    }

    @Test fun aPresetTheUnitKeepsTheOldOneForIsNoticedOnBothRowsAndTheWalkGoesOn() {
        unit.ignoreWrites = 2
        assertEquals("noticed is what the part asks for", 0, Check.walk(session(), 122, listOf("twins"), emptyList(), catalog))
        assertEquals("neither is sent again", 2, unit.commands().count { it == 0x15 })
        unit.again()
        unit.ignoreWrites = 1
        assertEquals("elsewhere the step after it fails", 1, Check.walk(session(), 122, listOf("footswitch"), emptyList(), catalog))
    }

    @Test fun aDroppedPresetIsNotedAndTheWalkGoesOn() {
        unit.dropWrites = 1
        assertEquals(0, Check.walk(session(), 122, listOf("footswitch"), emptyList(), catalog))
    }
}
