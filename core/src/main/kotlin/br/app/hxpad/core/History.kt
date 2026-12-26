package br.app.hxpad.core

/**
 * The steps of one preset's edit buffer, for undo and redo: whole documents, as the unit itself gave them, so that going back
 * is one write of the whole preset ([Session.write]). The last [limit] steps are kept. Nothing here talks to a unit: the app
 * says what it read, and writes what [undo] and [redo] give.
 */
class History(private val limit: Int = 50) {
    /**
     * [preset]: the document to write; [onUnit]: the change it takes back (or brings again) was made on the unit, not here;
     * [snapshot]: 0..8, the one that played as the change was made. 4 to 6 are HXtra's second bank, 7 to 9 its third: such a step is that
     * snapshot's preset as it was heard, and goes back into it, not over the first bank's.
     */
    class Step(val preset: Preset, val onUnit: Boolean, val snapshot: Int = 0)

    private val back = ArrayDeque<Step>()
    private val forward = ArrayDeque<Step>()
    /** the edit buffer as it was last read, and which preset and snapshot that was */
    private var now: Preset? = null
    private var number = -1
    private var snapshot = 0

    val canUndo get() = back.isNotEmpty()
    val canRedo get() = forward.isNotEmpty()

    fun clear() { back.clear(); forward.clear(); now = null; number = -1 }

    /** The unit is on a preset: another one than before starts over. The same one saved to another slot is told by [moved]. */
    fun on(preset: Int, snapshot: Int, held: Preset) {
        if (preset == number && now != null) return
        clear()
        number = preset; this.snapshot = snapshot; now = held
    }

    /** The same preset under another number, after a save into another slot: its steps stay. */
    fun moved(preset: Int) { if (now != null) number = preset }

    /** the snapshot the last reading was of */
    val at get() = snapshot
    /**
     * Whether [to] is a snapshot whose preset is not to be compared with the last reading: of the snapshots after the third each
     * is known only as it is heard, so a difference between one and another is the snapshots' own and no edit.
     */
    fun crosses(to: Int) = to != snapshot && (to >= 3 || snapshot >= 3)

    /** The edit buffer as it is now that is no edit: a snapshot recalled. */
    fun rebase(snapshot: Int, held: Preset) { this.snapshot = snapshot; now = now.lends(held) }

    /**
     * Another preset came, or is about to come, in the place of this one, and with it other snapshots 4 to 9 ([SecondBank]) or
     * none: a step on either side of that says which they are, since a write that does not keeps those of the other side.
     */
    fun secondBank(second: ByteArray?, third: ByteArray? = null) { now = now?.withMoreBanks(second, third) }
    /** They are what they were after all. */
    fun sameSecondBank() { now = now?.withoutOwnKeys() }
    private fun Preset?.lends(held: Preset) = if (this?.saysSecondBank == true && !held.saysSecondBank) held.withMoreBanks(secondBank, thirdBank) else held

    /**
     * The edit buffer as it is now. A difference a player would tell is a step; [onUnit] says nothing was asked for here since
     * the last reading. Then another snapshot is one recalled with the foot, and a value that a pedal, a switch or a MIDI CC
     * moves is played, not edited: neither is a step.
     */
    fun see(snapshot: Int, held: Preset, onUnit: Boolean) {
        val before = now ?: return
        if (!crosses(snapshot) && !(onUnit && snapshot != this.snapshot) && !same(before, held, onUnit)) {
            back.addLast(Step(before, onUnit, snapshot))
            while (back.size > limit) back.removeFirst()
            forward.clear()
            now = null              // what is edited since may be of snapshots 4 to 6 too
        }
        rebase(snapshot, held)
    }

    fun undo(): Step? = back.lastOrNull()
    fun redo(): Step? = forward.lastOrNull()

    /** [step], from [undo], was written and the unit now holds [held]. Not called when the write failed: the step stays. */
    fun undone(step: Step, held: Preset) { forward.addLast(Step(now ?: return, step.onUnit, step.snapshot)); back.removeLast(); now = step.preset; rebase(held.snapshot, held) }
    fun redone(step: Step, held: Preset) { back.addLast(Step(now ?: return, step.onUnit, step.snapshot)); forward.removeLast(); now = step.preset; rebase(held.snapshot, held) }

    private fun same(a: Preset, b: Preset, playing: Boolean): Boolean {
        val moved = if (!playing) emptySet() else (a.controllers + b.controllers).filter { !it.bypass }.map { Triple(it.cell, it.part, it.param) }.toSet()
        fun blocks(p: Preset) = p.blocks.map { x -> x.copy(
            values = x.values.mapIndexed { i, v -> if (Triple(x.cell, 0, i) in moved) Mp.Nil else v },
            second = x.second.mapIndexed { i, v -> if (Triple(x.cell, 1, i) in moved) Mp.Nil else v }, shown = 0) }
        if (a.rows != b.rows) return false
        fun routing(p: Preset) = if (a.blocks.none { it.row == 1 } && b.blocks.none { it.row == 1 }) emptyList()
            else listOf(Preset.SPLIT, Preset.MERGE).map { c -> Triple(p.routing(c)?.model, p.routing(c)?.values, p.routingPosition(c)) }
        fun switches(p: Preset) = p.switches.map { listOf(it.switch, it.kind, it.cell, it.param, it.part, it.custom, it.momentary, it.colour) }.toSet()
        fun controllers(p: Preset) = p.controllers.map { it.copy(index = 0) }.toSet()
        return blocks(a) == blocks(b) && routing(a) == routing(b) && a.inputSource == b.inputSource && a.endValues(0) == b.endValues(0) &&
            a.endValues(9) == b.endValues(9) && a.inputImpedance == b.inputImpedance && a.inputPad == b.inputPad && switches(a) == switches(b) &&
            controllers(a) == controllers(b) && a.commands.filter { it.type != 0 } == b.commands.filter { it.type != 0 } &&
            a.snapshots.map { it.name to it.colour } == b.snapshots.map { it.name to it.colour } &&
            (Preset.ROW_A + Preset.ROW_B + Preset.SPLIT + Preset.MERGE).all { a.snapshotFollows(it) == b.snapshotFollows(it) }
    }
}
