package br.app.hxpad.desk

import br.app.hxpad.core.Mp
import br.app.hxpad.core.NotAppliedException
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session

/**
 * `waycheck`: over a preset with two blocks in one column, and over one with its rows in series, the whole writes that More
 * Blocks refuses and [Session.write] takes by a way round: every block out, an ordinary preset, back to parallel, one block of
 * the pair out; and the preset that was there put back. The edit buffer of slot 125 alone: nothing is saved.
 */
object WayCheck {
    private const val SLOT = 125
    private const val DRIVE = 553

    fun run(s: Session, last: Boolean = false): Int {
        val at = s.current()
        if (at.preset != SLOT || s.preset().blocks.isNotEmpty()) { println("only on preset $SLOT, empty: nothing done"); return 1 }
        var bad = 0
        val empty = s.preset()
        fun cells() = s.preset().blocks.map { it.cell }.sorted()
        fun say(what: String, ok: Boolean) { if (!ok) bad++; println("  ${if (ok) "ok   " else "WRONG"} $what: cells ${cells()}, rows ${s.preset().rows}, on ${s.current().preset}") }
        fun one(what: String, work: () -> Boolean) { val t = System.nanoTime(); try { say(what, work()) } catch (e: Exception) { bad++; println("  WRONG $what: ${e.javaClass.simpleName} ${e.message}") }; println("        ${(System.nanoTime() - t) / 1_000_000} ms") }
        val a = Preset.cell(0, 0); val b = Preset.cell(1, 0); val c = Preset.cell(1, 2)
        try {
            s.setModel(a, DRIVE); val plain = s.preset()
            for (rows in if (last) listOf(Preset.SERIAL) else listOf(Preset.PARALLEL, Preset.SERIAL)) {
                s.select(SLOT); s.setModel(a, DRIVE); s.setModel(b, DRIVE); s.setValue(b, 0, Mp.F32(0.33f))
                // HXtra's own code does not take the rows of a pair another way: that is not this check's matter
                if (rows != Preset.PARALLEL) try { s.write(s.preset().withRows(rows)) } catch (e: NotAppliedException) { println("  two in a column to series: refused by this build"); continue }
                val pair = s.preset()
                println("  over ${if (rows == Preset.PARALLEL) "two in a column" else "rows in series"}: ${cells()}, rows ${pair.rows}")
                fun back() { s.write(pair); val p = s.preset(); say("the preset that was there is back", p.rows == pair.rows && p.blocks.map { it.cell to it.values } == pair.blocks.map { it.cell to it.values }) }
                one("every block out") { s.write(pair.blocks.fold(s.preset()) { p, x -> p.withoutBlock(x.cell) }); cells().isEmpty() }; back()
                one("an ordinary preset over it") { s.write(plain, whole = true); s.preset().let { it.rows == plain.rows && it.blocks.map { x -> x.cell to x.values } == plain.blocks.map { x -> x.cell to x.values } } }; back()
                one("the upper one out") { s.write(s.preset().withoutBlock(a)); cells() == listOf(b) }; back()
            }
            // back to parallel, a value of the lower block with its own in each snapshot
            s.select(SLOT); s.setModel(a, DRIVE); s.setModel(c, DRIVE); s.assignController(c, 0, 9)
            val top = if (s.snapBanks() != null) 5 else 2
            for (n in 0..top) { if (top > 2) s.selectSnapshot(n) else s.recallSnapshot(n); s.setValue(c, 0, Mp.F32(0.1f + n / 10f)); Thread.sleep(250) }
            if (top > 2) s.selectSnapshot(0) else s.recallSnapshot(0)
            s.write(s.preset().withRows(Preset.SERIAL)); say("in series", s.preset().rows == Preset.SERIAL)
            one("back to parallel") { s.write(s.preset().withRows(Preset.PARALLEL)); s.preset().rows == Preset.PARALLEL && cells() == listOf(a, c) }
            val heard = (0..top).map { n -> if (top > 2) s.selectSnapshot(n) else s.recallSnapshot(n); (s.preset(asPlayed = true).blocks.first { it.cell == c }.values[0] as Mp.F32).value }
            say("each snapshot's value of the lower block $heard", heard.indices.all { Math.abs(heard[it] - (0.1f + it / 10f)) < 1e-3 })
        } catch (e: Exception) { bad++; println("  WRONG ${e.javaClass.simpleName}: ${e.message}") } finally { s.select(SLOT); println("  preset $SLOT as it was: ${s.preset().encode().contentEquals(empty.encode())}") }
        return bad
    }
}
