package br.app.hxpad.desk

import br.app.hxpad.core.NotAppliedException
import br.app.hxpad.core.Preset
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session

/**
 * `rowscheck`: HXtra's More Blocks runs the two rows in parallel, in series and with a tail, written as the app writes it, on a
 * real unit. The edit buffer of slot 125 alone, which is empty: nothing is saved, and selecting it again throws all away.
 */
object RowsCheck {
    private const val SLOT = 125
    private const val DRIVE = 553       // Alpaca Rouge, mono

    /** How many steps were not as they should be. */
    fun run(s: Session): Int {
        val at = s.current()
        if (at.preset != SLOT) { println("only on preset $SLOT: the unit is on ${at.preset}"); return 1 }
        if (s.preset().blocks.isNotEmpty()) { println("preset $SLOT is not empty: nothing done"); return 1 }
        if (s.global(245) == null) { println("this firmware has no More Blocks"); return 1 }
        var bad = 0
        fun ok(what: String, good: Boolean, more: String = "") { if (!good) bad++; println("  ${if (good) "ok   " else "WRONG"} $what${if (more.isEmpty()) "" else "  ($more)"}") }
        fun told(p: Preset) = "rows ${p.rows}, split ${p.routingPosition(Preset.SPLIT)}, mixer ${p.routingPosition(Preset.MERGE)}, blocks ${p.blocks.map { it.cell }}"
        fun turn(what: String, rows: Int) {
            val was = s.preset()
            val r = runCatching { s.write(was.runningRows(rows)) }.exceptionOrNull()
            val now = s.preset()
            ok(what, r == null && now.rows == rows && now.blocks == was.blocks, told(now) + (r?.let { "; ${it.javaClass.simpleName}" } ?: ""))
        }
        try {
            s.setModel(1, DRIVE); s.setModel(2, DRIVE)
            turn("two blocks above, none below: in series", Preset.SERIAL)
            turn("and back in parallel", Preset.PARALLEL)
            s.setModel(11, DRIVE)
            turn("a block below another: in series", Preset.SERIAL)
            turn("and back in parallel", Preset.PARALLEL)
            s.write(s.preset().withRoutingPosition(Preset.MERGE, 5))
            turn("the mixer after column 4: in series after it", Preset.TAIL)
            turn("and back in parallel", Preset.PARALLEL)

            s.select(SLOT)
            s.setModel(1, DRIVE); s.setModel(13, DRIVE)
            turn("one block a column, one of them below: in series", Preset.SERIAL)
            val was = s.preset()
            val r = runCatching { s.write(was.runningRows(Preset.PARALLEL)) }.exceptionOrNull()
            val now = s.preset()
            if (r == null) ok("back in parallel: this build takes it", now.rows == Preset.PARALLEL && now.blocks == was.blocks, told(now))
            else ok("back in parallel: refused, noticed, and the preset as it was", (r is RefusedException || r is NotAppliedException) && now.rows == was.rows && now.blocks == was.blocks, "${r.javaClass.simpleName}; ${told(now)}")
        } catch (e: Exception) { ok("the check itself", false, "${e.javaClass.simpleName}: ${e.message}") } finally {
            s.select(SLOT)
            ok("preset $SLOT is empty again", s.preset().blocks.isEmpty())
        }
        println(if (bad == 0) "all as it should be" else "$bad not as it should be")
        return bad
    }
}
