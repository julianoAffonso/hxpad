package br.app.hxpad.desk

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session

/**
 * `latercheck`: what each snapshot keeps for a block, the ones from 4 on too, through what the app does to a preset: a block moved
 * and an assignment taken away, each undone, and with More Blocks a block taken out of a preset that has no cell free on the first
 * row. The edit buffer of slot 125 alone, which is empty: nothing is saved, and selecting it again throws all away.
 */
object LaterCheck {
    private const val SLOT = 125
    private const val DRIVE = 553       // Alpaca Rouge, mono

    /** How many steps were not as they should be. */
    fun run(s: Session): Int {
        if (s.current().preset != SLOT || s.preset().blocks.isNotEmpty()) { println("only on preset $SLOT, empty: nothing done"); return 1 }
        if (s.snapBanks() == null) { println("this firmware has no snapshots after the third"); return 1 }
        var bad = 0
        val empty = s.preset()
        fun say(what: String, ok: Boolean, more: String = "") { if (!ok) bad++; println("  ${if (ok) "ok   " else "WRONG"} $what${if (more.isEmpty()) "" else "  ($more)"}") }
        fun want(n: Int, i: Int) = 0.05f + n / 10f + i / 50f
        /** [cell] has two values with their own in each of the six snapshots, and is off in the 5th */
        fun kept(cell: Int) {
            for (i in 0..1) s.assignController(cell, i, 9)
            for (n in 0..5) { s.selectSnapshot(n); for (i in 0..1) s.setValue(cell, i, Mp.F32(want(n, i))); if (n == 4) s.setOn(cell, false); Thread.sleep(250) }
            s.selectSnapshot(0)
        }
        fun heard(cell: Int) = (0..5).map { n -> s.selectSnapshot(n); s.preset(asPlayed = true).blocks.first { it.cell == cell }.let { b -> (0..1).map { (b.values[it] as Mp.F32).value } to b.on } }.also { s.selectSnapshot(0) }
        fun right(h: List<Pair<List<Float>, Boolean>>) = h.withIndex().all { (n, x) -> x.second == (n != 4) && (0..1).all { Math.abs(x.first[it] - want(n, it)) < 1e-3 } }
        fun check(what: String, cell: Int) { val lost = s.laterLost(); val h = heard(cell); say(what, right(h) && !lost, if (right(h) && !lost) "" else "$h, said lost: $lost") }
        fun one(what: String, work: () -> Unit) { try { work() } catch (e: Exception) { say(what, false, "${e.javaClass.simpleName}: ${e.message}") } }
        try {
            s.setModel(1, DRIVE); s.setModel(2, DRIVE); kept(1); s.laterLost()
            check("as it was made", 1)
            one("a block moved and put back") {
                val was = s.preset(); s.move(1, 5); val then = s.preset()
                check("moved", 5)
                s.write(was, back = true); check("and undone", 1)
                s.write(then, back = true); check("and done again", 5)
                s.write(was, back = true); check("and undone again", 1)
            }
            one("an assignment taken away and put back") {
                val was = s.preset(); s.write(was.without(was.controllers.first { it.cell == 1 && it.param == 0 }))
                val h = heard(1); say("the other keeps its own", h.withIndex().all { (n, x) -> Math.abs(x.first[1] - want(n, 1)) < 1e-3 } && !s.laterLost(), "${h.map { it.first[1] }}")
                s.write(was, back = true); check("and undone", 1)
            }
            one("the last block of the second row") {
                for (low in listOf(13, 11)) {
                    s.select(SLOT); s.setModel(1, DRIVE); s.setModel(low, DRIVE); val was = s.preset()
                    s.write(was.withoutBlock(low)); say("$low out of [1, $low]", s.preset().blocks.map { it.cell } == listOf(1), "${s.preset().blocks.map { it.cell }}")
                    s.write(was, back = true); say("undone", s.preset().blocks.map { it.cell } == listOf(1, low))
                }
            }
            if (s.runsRows) one("no room above") {
                s.select(SLOT); for (c in 1..8) s.setModel(c, DRIVE); s.setModel(11, DRIVE); s.setModel(13, DRIVE); kept(11); s.laterLost()
                val was = s.preset(); say("ten blocks, two under others", was.blocks.size == 10, "${was.blocks.map { it.cell }}")
                check("as it was made", 11)
                for (out in listOf(13, 4)) {
                    s.write(was.withoutBlock(out)); say("block $out out", s.preset().blocks.map { it.cell } == was.blocks.map { it.cell } - out, "${s.preset().blocks.map { it.cell }}")
                    check("and the one below", 11)
                    s.write(was, back = true); say("undone", s.preset().blocks.map { it.cell } == was.blocks.map { it.cell }); check("and the one below", 11)
                }
                s.write(was.withoutBlock(13)); s.write(s.preset().withoutBlock(11)); say("both out", s.preset().blocks.size == 8)
                s.write(was, back = true); check("both back", 11)
            }
        } catch (e: Exception) { say("the check itself", false, "${e.javaClass.simpleName}: ${e.message}") } finally {
            s.select(SLOT); say("preset $SLOT as it was", s.preset().encode().contentEquals(empty.encode()))
        }
        println(if (bad == 0) "all as it should be" else "$bad not as it should be")
        return bad
    }
}
