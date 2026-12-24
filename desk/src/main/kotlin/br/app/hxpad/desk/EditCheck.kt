package br.app.hxpad.desk

import br.app.hxpad.core.History
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Session

/**
 * What the app does to the edit buffer (undo and redo, every block out, commands, Snapshot Bypass, the ends copied from one
 * preset to another) against a unit, and how long a preset takes to be there after it was asked for. Nothing is saved: the
 * preset it was on is loaded again at the end.
 */
object EditCheck {
    private fun ms(work: () -> Unit): Long { val t = System.nanoTime(); work(); return (System.nanoTime() - t) / 1_000_000 }

    /** timing SLOT…: after a select, when the edit buffer is the one it settles as. [s] must not wait by itself (settleMs 0). */
    fun timing(s: Session, slots: List<Int>) {
        val home = s.current().preset
        try {
            for (n in slots) {
                val asked = System.nanoTime()
                fun since() = (System.nanoTime() - asked) / 1_000_000
                s.select(n)
                val answered = since()
                val seen = ArrayList<Triple<Long, Int, ByteArray>>()
                while (since() < answered + 2500) seen += Triple(since(), s.current().preset, s.preset().encode())
                val last = seen.last().third
                val first = seen.indexOfFirst { it.second == n && it.third.contentEquals(last) }
                val changed = (1 until seen.size).filter { !seen[it].third.contentEquals(seen[it - 1].third) }.map { seen[it].first }
                val stored = s.stored(n)?.let(Preset::decode)
                println("%03d: answered %d ms; right from reading %d at %d ms; changes at %s; %d readings, one takes %d ms; blocks as stored: %s".format(n, answered, first, seen[first].first, changed,
                    seen.size, (seen.last().first - seen.first().first) / maxOf(1, seen.size - 1), stored?.blocks?.map { it.cell to it.model } == s.preset().blocks.map { it.cell to it.model }))
            }
        } finally { s.select(home) }
    }

    /** answers FULL EMPTY: the same for the commands that change the edit buffer. */
    fun answers(s: Session, full: Int, empty: Int) {
        val home = s.current().preset
        fun one(what: String, work: () -> Unit) {
            val asked = System.nanoTime(); fun since() = (System.nanoTime() - asked) / 1_000_000
            work()
            val answered = since()
            val seen = ArrayList<Pair<Long, String>>()
            // the document and what the unit says beside it: the edited mark, the DSP it counts, the snapshot
            while (since() < answered + 1800) seen += since() to s.preset().encode().contentHashCode().toString() + s.currentRaw().let { r -> listOf(117L, 83L, 92L).map { r[it] } }
            val first = seen.indexOfFirst { it.second == seen.last().second }
            println("%-28s answered %5d ms; as it stays from %5d ms (reading %d of %d); changes at %s".format(what, answered, seen[first].first, first, seen.size,
                (1 until seen.size).filter { seen[it].second != seen[it - 1].second }.map { seen[it].first }))
        }
        try {
            s.select(full)
            val p = s.preset(); val b = p.blocks.first { it.kind != 7 && it.row == 0 && it.secondModel < 0 }
            val free = Preset.ROW_A.first { c -> p.blocks.none { it.cell == c } }
            one("snapshot 2") { s.recallSnapshot(1) }; one("snapshot 1") { s.recallSnapshot(0) }
            one("move") { s.move(b.cell, free) }; one("move back") { s.move(free, b.cell) }
            one("whole preset, a block out") { s.write(s.preset().withoutBlock(b.cell)) }; one("whole preset, back") { s.write(p) }
            one("copy snapshot") { s.copySnapshot() }
            s.select(empty)
            one("model into a free cell") { s.setModel(1, b.model) }
            one("another model over it") { s.setModel(1, p.blocks.first { it.model != b.model && it.kind != 7 && it.secondModel < 0 }.model) }
            one("command") { s.setCommand(1, 18, listOf(1, 20, 127, 0)) }; one("command away") { s.setCommand(1, 0, emptyList()) }
        } finally { s.select(home) }
    }

    private var failed = 0
    private fun say(what: String, ok: Boolean, more: String = "") { if (!ok) failed++; println((if (ok) "ok    " else "FAILED ") + what + (if (more.isEmpty()) "" else "  ($more)")) }

    /** edits FULL EMPTY: on a preset with two paths and on one that may be changed; in the edit buffer alone. */
    fun edits(s: Session, full: Int, empty: Int): Int {
        val home = s.current().preset
        val before = listOf(full, empty).map { s.stored(it)!! }
        fun step(what: String, work: () -> Unit) = try { work() } catch (e: ProtocolException) { say(what, false, e.message.orEmpty()) }
        try {
            s.select(full)
            val start = s.preset()
            val h = History().also { it.on(full, start.snapshot, start) }
            fun like(a: Preset, b: Preset) = History().let { it.on(0, 0, a); it.see(0, b, false); !it.canUndo }
            fun see() { val p = s.preset(); h.see(p.snapshot, p, false) }
            step("undo and redo") {
                val b = start.blocks.first { x -> x.values.any { it is Mp.F32 } && x.kind != 7 }
                val i = b.values.indexOfFirst { it is Mp.F32 }
                val was = (b.values[i] as Mp.F32).value
                s.setOn(b.cell, !b.on); see()
                val one = s.preset()
                s.write(s.preset().withoutBlock(b.cell)); see()
                val two = s.preset()
                say("two edits are two steps", !like(start, one) && !like(one, two) && two.blocks.size == start.blocks.size - 1, "block ${b.cell}, value $i $was")
                h.undo()!!.let { s.write(it.preset); h.undone(it, s.preset()) }; say("undo brings the block back", like(one, s.preset()))
                h.undo()!!.let { s.write(it.preset); h.undone(it, s.preset()) }; say("a second undo is the preset as it was loaded", like(start, s.preset()))
                h.redo()!!.let { s.write(it.preset); h.redone(it, s.preset()) }; say("redo does the first again", like(one, s.preset()))
                s.write(start); see()
            }
            step("clear all blocks") {
                s.write(s.preset().let { p -> p.blocks.fold(p) { q, b -> q.withoutBlock(b.cell).withSnapshotFollows(b.cell, true) } })
                say("every block out", s.preset().blocks.isEmpty(), "${start.blocks.size} there were")
                s.write(start); say("and one write brings them back", like(start, s.preset()))
            }
            step("snapshot bypass") {
                val b = s.preset().blocks.first { it.kind != 7 }
                s.write(s.preset().withSnapshotFollowing(b.cell, false))
                val p = s.preset()
                say("the unit keeps the flag", !p.snapshotFollows(b.cell))
                val on = p.blocks.first { it.cell == b.cell }.on
                s.setOn(b.cell, !on)
                val kept = p.snapshots.indices.map { i -> s.recallSnapshot(i); s.preset().blocks.first { it.cell == b.cell }.on }
                say("a block left out keeps its on or off through every snapshot", kept.all { it == !on }, "$kept")
                s.select(full)
                val held = s.preset()
                say("and the flag is gone with the edit buffer", held.snapshotFollows(b.cell))
            }
            step("commands") {
                val p0 = s.preset().commands
                s.setCommand(1, 18, listOf(1, 20, 127, 0))
                val c = s.preset().commands.first { it.slot == 1 }
                s.setCommand(2, c.type, c.values)
                val d = s.preset().commands.first { it.slot == 2 }
                say("a command pasted into another slot", c.type == 18 && d.type == c.type && d.values == c.values, "$c -> $d")
                for (x in p0.filter { it.slot in 1..2 }) s.setCommand(x.slot, x.type, x.values)
                say("and taken away again", s.preset().commands.filter { it.type != 0 } == p0.filter { it.type != 0 })
            }
            step("the ends") {
                s.select(full)
                val from = s.preset()
                s.select(empty)
                val gain = 1L.let { start.blocks.first { it.kind != 7 && it.secondModel < 0 }.model }
                s.setModel(1, gain); s.setModel(11, gain)
                val here = s.preset()
                val split = from.routing(Preset.SPLIT)!!; val merge = from.routing(Preset.MERGE)!!
                val source = if (from.inputSource != here.inputSource) from.inputSource else (here.inputSource % 7) + 1
                val input = from.endValues(0).map { if (it is Mp.Bool) Mp.Bool(!it.value) else it }
                val output = from.endValues(9).toMutableList().also { it[1] = Mp.F32(-7f) }
                s.write(here.withInputSource(source).withEndValues(0, input).withEndValues(9, output).withSplit(split.model, split.values))
                val now = here.routing(Preset.MERGE)!!.values
                val level = merge.values.toMutableList().also { l -> val i = l.indexOfFirst { it is Mp.F32 }; l[i] = Mp.F32(-9f) }
                level.forEachIndexed { i, v -> if (now[i] != v) s.setValue(Preset.MERGE, i, v) }
                val p = s.preset()
                say("the input's source and values", p.inputSource == source && p.endValues(0) == input, "$source $input")
                say("the output's values", p.endValues(9) == output, "$output")
                say("the split's kind and values", p.routing(Preset.SPLIT) == split, "$split")
                say("the mixer's values", p.routing(Preset.MERGE)!!.values == level, "$level")
                say("the split and the mixer where they were", listOf(Preset.SPLIT, Preset.MERGE).all { p.routingPosition(it) == here.routingPosition(it) })
            }
        } finally { s.select(home) }
        say("nothing was saved", listOf(full, empty).map { s.stored(it)!! }.zip(before).all { (a, b) -> a.contentEquals(b) })
        println(if (failed == 0) "all of it" else "$failed failed")
        return failed
    }
}
