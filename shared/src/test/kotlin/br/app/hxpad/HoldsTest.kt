package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.writes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a hold does, read from the unit's settings and the preset, and what it takes to give it something else to do. */
class HoldsTest {
    private val hold = listOf(0 to "Off", 1 to "Tuner", 2 to "FS4", 3 to "FS5", 4 to "FS6", 5 to "FS7", 6 to "FS8", 7 to "FS9", 8 to "FS10", 10 to "PresetUp", 11 to "PresetDn")
    private fun function(k: Int) = listOf(0 to "Tuner", 1 to "Stomp $k", 2 to "Bank Up", 4 to "PresetUp", 10 to "AllBypas")
    private val defs = (1..5).map { Settings.Def(209 + it, "Footswitches", "FS$it Hold Function", "enum", 0f, 15f, hold, true) } +
        (4..10).map { Settings.Def(Holds.functionId(it)!!, "Footswitches", "FS$it Function", "enum", 0f, 12f, function(it), it >= 6) }

    /** The settings by the unit's texts: "FS1 hold" to "FS6", "FS6" to "Stomp 6"…; what is not named is Off, or Stomp. */
    private fun state(vararg set: Pair<String, String>, cc: Map<Int, Int> = emptyMap(), commands: Map<Int, Int> = emptyMap(), writes: Boolean = true): UiState {
        val by = set.toMap()
        val settings = defs.associate { d ->
            val n = d.name.removePrefix("FS").takeWhile { it.isDigit() }.toInt()
            val text = (if (d.id >= 210 && d.id <= 214) by["FS$n hold"] else by["FS$n"]) ?: if (d.id in 210..214) "Off" else "Stomp $n"
            d.id to Mp.Int(d.options.first { it.second == text }.first.toLong()) as Mp
        }
        return UiState(writesOwnSettings = writes, settings = settings,
            controllers = cc.map { (cell, number) -> Preset.Controller(8, 0, cell, 0, Mp.Bool(false), Mp.Bool(true), bypass = true, number = number) },
            commands = List(13) { Preset.Command(it, commands[it] ?: 0, emptyList()) })
    }
    private fun ids(p: Holds.Plan?) = p!!.changes.map { it.id to it.after }

    @Test fun readsWhatAHoldDoes() {
        val h = Holds(defs, state("FS1 hold" to "PresetDn", "FS2 hold" to "FS6", "FS3 hold" to "FS4", "FS5 hold" to "FS7", "FS7" to "Bank Up", cc = mapOf(4 to 20), commands = mapOf(9 to 14)))
        assertEquals(Holds.Function("PresetDn"), h.now(1))
        assertEquals(Holds.Through(6, "Stomp 6", true, listOf(4), null), h.now(2))
        assertEquals(14, (h.now(3) as Holds.Through).command?.type)
        assertEquals(Holds.Idle, h.now(4))
        assertEquals(Holds.Through(7, "Bank Up", false, emptyList(), null), h.now(5))
        assertEquals(listOf(2), h.holders(6))
    }

    @Test fun aFunctionTheHoldHasItselfIsOneSetting() {
        val h = Holds(defs, state("FS1 hold" to "FS6"))
        val p = h.function(1, "PresetUp")
        assertNull(p!!.via)
        assertEquals(listOf(210 to "PresetUp"), ids(p))
    }

    @Test fun aFunctionOnlyAnotherFootswitchHasGoesThroughOne() {
        // FS7 has it already and nobody holds it: only the hold is pointed at it
        assertEquals(listOf(210 to "FS7"), ids(Holds(defs, state("FS7" to "Bank Up")).function(1, "Bank Up")))
        // none has it: the one this footswitch acts as already is given it
        val p = Holds(defs, state("FS1 hold" to "FS9")).function(1, "Bank Up")
        assertEquals(9, p!!.via)
        assertEquals(listOf(221 to "Bank Up"), ids(p))
        assertTrue(p.shared.isEmpty() && p.stops.isEmpty())
    }

    @Test fun aSharedOrBusyOneIsSaidAndAnotherOffered() {
        val h = Holds(defs, state("FS1 hold" to "FS6", "FS2 hold" to "FS6", "FS5 hold" to "FS7", cc = mapOf(4 to 20)))
        val p = h.function(1, "AllBypas")!!
        assertEquals(6, p.via)
        assertEquals(listOf(2), p.shared)
        assertEquals(listOf(4), p.stops)
        assertEquals(8, p.other)
        val other = h.function(1, "AllBypas", p.other)!!
        assertEquals(listOf(210 to "FS8", 220 to "AllBypas"), ids(other))
        assertTrue(other.shared.isEmpty() && other.stops.isEmpty())
    }

    @Test fun aBlockOrACommandNeedsAFootswitchLeftToThePreset() {
        // FS6 is free and left to the preset: the hold is pointed at it, and that is all
        assertEquals(listOf(211 to "FS6"), ids(Holds(defs, state()).perPreset(2, 6..10)))
        // already there: nothing for the whole unit is written
        assertTrue(Holds(defs, state("FS2 hold" to "FS6")).perPreset(2, 6..10)!!.changes.isEmpty())
        // the one it acts as does a function of the unit: that one is left alone, and a free one left to the preset is used
        assertEquals(listOf(211 to "FS7"), ids(Holds(defs, state("FS2 hold" to "FS6", "FS6" to "Bank Up")).perPreset(2, 6..10)))
        // a command: by FS4 or FS5, the only ones with a slot
        val p = Holds(defs, state("FS4" to "AllBypas")).perPreset(3, 4..5)!!
        assertEquals(5, p.via)
        assertEquals(listOf(212 to "FS5"), ids(p))
    }

    @Test fun aStockUnitHasNoHoldsToChange() {
        val st = state().let { it.copy(settings = it.settings - (210..222).toSet()) }
        val h = Holds(defs, st)
        assertEquals(Holds.Unknown, h.now(1))
        assertTrue(!h.known && !h.writable)
        assertNull(h.perPreset(1, 6..10))
        assertTrue(!Holds(defs, state(writes = false)).writable)
    }

    /** "a command is fired by a footswitch only when that footswitch's function is Stomp N" (HXtra's m4/command-center.md) */
    @Test fun `a function of the unit takes FS3 to FS5 from the presets, and Stomp leaves them`() {
        val h = Holds(defs, state("FS4" to "Bank Up", "FS6" to "Bank Up"))
        assertEquals("Bank Up", h.taken(4)); for (k in listOf(1, 2, 3, 5, 6)) assertEquals(null, h.taken(k))
        assertEquals("not read yet", null, Holds(defs, UiState()).taken(4))
    }
}
