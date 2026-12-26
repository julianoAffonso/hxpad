package br.app.hxpad.desk

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session

/**
 * `controlcheck`: three values of a block moved by the snapshots, each snapshot of the first two banks with its own; the middle
 * assignment is taken away as the app does it, by a whole write, and as the unit does it, by its own command. What snapshots
 * 4 to 6 then give the values left is what the player hears. The edit buffer of slot 125 alone: nothing is saved.
 */
object ControlCheck {
    private const val SLOT = 125
    private const val DRIVE = 553
    private const val REST = 200L      // a value sent just before another snapshot is asked for may not be in the one left

    /** How many ways of taking it away left the snapshots with another's value. */
    fun run(s: Session, only: String = ""): Int {
        val at = s.current()
        if (at.preset != SLOT || s.preset().blocks.isNotEmpty()) { println("only on preset $SLOT, empty: nothing done"); return 1 }
        if (s.snapBanks() == null) { println("this firmware has no snapshots 4 to 6"); return 1 }
        var bad = 0
        fun value(i: Int) = (s.preset().blocks.first { it.cell == 1 }.values[i] as Mp.F32).value
        fun heard(snapshot: Int): List<Float> { s.selectSnapshot(snapshot); return s.preset(asPlayed = true).blocks.first { it.cell == 1 }.values.map { (it as? Mp.F32)?.value ?: -1f } }
        fun way(what: String, take: () -> Unit) {
            if (only !in what) return
            s.select(SLOT); s.setModel(1, DRIVE)
            for (i in 0..2) s.assignController(1, i, 9)
            // snapshot n+1 has its values at n/10 + (1, 3, 5)/100
            for (n in 0..5) { s.selectSnapshot(n); for (i in 0..2) s.setValue(1, i, Mp.F32(n / 10f + (1 + 2 * i) / 100f)); Thread.sleep(REST) }
            s.selectSnapshot(0)
            val set = (0..5).all { n -> heard(n).let { h -> (0..2).all { i -> Math.abs(h[i] - (n / 10f + (1 + 2 * i) / 100f)) < 1e-3 } } }
            s.selectSnapshot(0); println("  $what: the six snapshots set as meant before: $set")
            if (!set) { bad++; return }
            take()
            println("    controllers now ${s.preset().controllers.filter { !it.bypass }.map { it.index to it.param }}")
            for (n in 0..5) {
                val h = heard(n); val want0 = n / 10f + 0.01f; val want2 = n / 10f + 0.05f
                val right = Math.abs(h[0] - want0) < 1e-3 && Math.abs(h[2] - want2) < 1e-3
                if (!right) bad++
                println("    ${if (right) "ok   " else "WRONG"} snapshot ${n + 1}: $h, first and last meant ${want0}, ${want2}")
            }
        }
        try {
            way("by a whole write, as the app") { s.write(s.preset().withController(1, 1, 0, Mp.F32(0f), Mp.F32(1f), Mp.F32(value(1)), "")) }
            way("whole write, the later snapshots' values given back") {
                // what each snapshot of the other bank gives the values whose number the write changes, and after it the same again
                val old = s.preset(); val new = old.withController(1, 1, 0, Mp.F32(0f), Mp.F32(1f), Mp.F32(value(1)), "")
                val at = old.controllers.filter { !it.bypass }.associate { Triple(it.cell, it.part, it.param) to it.index }
                val moved = new.controllers.filter { !it.bypass && at[Triple(it.cell, it.part, it.param)].let { i -> i != null && i != it.index } }
                val t = System.nanoTime()
                val kept = (3..5).associateWith { n -> s.selectSnapshot(n); s.preset(asPlayed = true).let { p -> moved.map { c -> c to p.blocks.first { it.cell == c.cell }.values[c.param] } } }
                s.selectSnapshot(0); s.write(new)
                for ((n, l) in kept) { s.selectSnapshot(n); for ((c, v) in l) s.setValue(c.cell, c.param, v, c.part); Thread.sleep(REST) }
                s.selectSnapshot(0); println("    ${(System.nanoTime() - t) / 1_000_000} ms")
            }
            way("away, then EXP 1 to the middle one, then to the snapshots again") {
                val w = Mp.F32(value(1)); s.write(s.preset().withController(1, 1, 0, Mp.F32(0f), Mp.F32(1f), w, "")); s.write(s.preset().withController(1, 1, 1, Mp.F32(0f), Mp.F32(1f), w, ""))
                s.write(s.preset().withController(1, 1, 9, Mp.F32(0f), Mp.F32(1f), w, ""))
            }
            way("by the unit's own command") { s.assignController(1, 1, 0) }
        } catch (e: Exception) { bad++; println("  WRONG ${e.javaClass.simpleName}: ${e.message}") } finally { s.select(SLOT); println("  preset $SLOT empty again: ${s.preset().blocks.isEmpty()}") }
        return bad
    }
}
