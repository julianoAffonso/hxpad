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
    class Step(val preset: Preset, val onUnit: Boolean, val snapshot: Int = 0,
               /** the preset whose snapshots 4 to 9 [preset] says, when its assignments or blocks were edited since: those go by its own numbers and cells, so it is written first and [preset] over it, as an edit */
               val base: Preset? = null,
               /** [preset] is one that came in the place of another and was not saved: what its slot has says nothing of it */
               internal val guest: Guest? = null,
               /** what the app keeps of its own beside [preset]: see [History.mark] */ internal val mark: Any? = null)
    /** The document that came, or null for one built here, which has no snapshots after the third. */
    class Guest(val doc: Preset?)

    private val back = ArrayDeque<Step>()
    private val forward = ArrayDeque<Step>()
    /** the edit buffer as it was last read, and which preset and snapshot that was */
    private var now: Preset? = null
    private var number = -1
    private var snapshot = 0

    /** what the app knows of the edit buffer that no document says (which blocks it put there itself): it goes back and forward with the steps */
    var mark: Any? = null
        private set

    val canUndo get() = back.isNotEmpty()
    val canRedo get() = forward.isNotEmpty()

    fun clear() { back.clear(); forward.clear(); now = null; number = -1; with = Banks(); coming = false; mark = null }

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
    fun rebase(snapshot: Int, held: Preset) { this.snapshot = snapshot; now = held }

    /** the snapshots 4 to 9 this preset came with, as far as is known, and whether another preset is on its way into its place */
    private class Banks(val second: ByteArray? = null, val third: ByteArray? = null, val base: Preset? = null, val guest: Guest? = null)
    private var with = Banks()
    private var coming = false

    /**
     * Another preset is about to come in the place of this one, and with it other snapshots 4 to 9 ([SecondBank]) or none:
     * the step on either side of that says which they are ([came]), since a write that does not keeps those of the other
     * side. No other step does: what was changed in them since, a name or a colour, is not the step's to take back.
     */
    fun secondBank(second: ByteArray?, third: ByteArray? = null, base: Preset? = null) { with = Banks(second, third, base, with.guest); coming = true }
    /** It came with these. */
    fun came(second: ByteArray?, third: ByteArray? = null, doc: Preset? = null) { with = Banks(second, third, guest = Guest(doc)); coming = false }
    /** the preset in the edit buffer, when it came in the place of the slot's and is not saved */
    val guest get() = with.guest
    /** The edit buffer was saved: its slot has it now. */
    fun saved() { with = Banks(with.second, with.third, with.base) }
    /** It did not come. */
    fun sameSecondBank() { coming = false }

    /**
     * The edit buffer as it is now. A difference a player would tell is a step; [onUnit] says nothing was asked for here since
     * the last reading. Then another snapshot is one recalled with the foot, and a value that a pedal, a switch or a MIDI CC
     * moves is played, not edited: neither is a step.
     */
    fun see(snapshot: Int, held: Preset, onUnit: Boolean, mark: Any? = null) {
        val before = now ?: return
        // another preset is a step even when only its snapshots 4 to 9 are others
        if (coming || !crosses(snapshot) && !(onUnit && snapshot != this.snapshot) && !same(before, held, onUnit)) {
            back.addLast(Step(if (coming) before.withMoreBanks(with.second, with.third) else before, onUnit, snapshot, with.base.takeIf { coming }, with.guest.takeIf { coming }, this.mark))
            coming = false
            while (back.size > limit) back.removeFirst()
            forward.clear()
        }
        this.mark = mark
        rebase(snapshot, held)
    }

    /** whether a step, to undo or to redo, came of something asked for here and not of the unit alone */
    val askedHere get() = back.any { !it.onUnit } || forward.any { !it.onUnit }

    fun undo(): Step? = back.lastOrNull()
    fun redo(): Step? = forward.lastOrNull()

    /** [step], from [undo], was written and the unit now holds [held]. Not called when the write failed: the step stays. */
    fun undone(step: Step, held: Preset) { forward.addLast(across(step) ?: return); back.removeLast(); mark = step.mark; rebase(held.snapshot, held) }
    fun redone(step: Step, held: Preset) { back.addLast(across(step) ?: return); forward.removeLast(); mark = step.mark; rebase(held.snapshot, held) }
    /**
     * The unit does not take the step that [undo] (or [redo]) gives: the one behind it is next, whole as they all are. The last
     * one stays, to be tried again. True when there is another.
     */
    fun pass(back: Boolean): Boolean = (if (back) this.back else forward).let { l -> (l.size > 1).also { if (it) l.removeLast() } }

    /** The preset there was before [step] was written, for the way back; it says its snapshots 4 to 9 when the step did. */
    private fun across(step: Step): Step? {
        val p = now ?: return null
        if (!step.preset.saysSecondBank) return Step(p, step.onUnit, step.snapshot, mark = mark)
        return Step(p.withMoreBanks(with.second, with.third), step.onUnit, step.snapshot, with.base, with.guest, mark).also { with = Banks(step.preset.secondBank, step.preset.thirdBank, step.base, step.guest) }
    }

    private fun same(a: Preset, b: Preset, playing: Boolean): Boolean {
        val moved = if (!playing) emptySet() else (a.controllers + b.controllers).filter { !it.bypass }.map { Triple(it.cell, it.part, it.param) }.toSet()
        fun blocks(p: Preset) = p.blocks.map { x -> x.copy(
            values = x.values.mapIndexed { i, v -> if (Triple(x.cell, 0, i) in moved) Mp.Nil else v },
            second = x.second.mapIndexed { i, v -> if (Triple(x.cell, 1, i) in moved) Mp.Nil else v }, shown = 0) }
        if (a.rows != b.rows || a.ownSend != b.ownSend || a.ownSend && a.sendValues != b.sendValues) return false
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
