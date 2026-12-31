package br.app.hxpad.core

/**
 * Whether two preset documents are the same preset, in everything a player set: one answer for a restore, a move, a kept copy
 * and a save looked for in its slot. Every snapshot counts, the tempo, and the input's impedance and pad.
 */
object SamePreset {
    /**
     * Whether a stored document is the backup's in everything a player set. Byte for byte it rarely is: the unit rewrites a
     * footswitch's default label, the visited mark of snapshots, and adds the values of knobs its firmware gives a model; in
     * series it has the merge at the end. What the snapshot the preset opens on keeps for itself is the blocks' own, which are
     * compared; one never visited says nothing, and what a pedal moves stands where the pedal does.
     * Snapshots 4 to 6 count ([SecondBank]) where [six] says that the firmware has them, and 7 to 9 where [nine] does: any
     * other drops them on a save. How the rows run counts where [rows] says that the firmware knows it.
     */
    fun forAPlayer(stored: ByteArray, backup: ByteArray, six: Boolean = true, nine: Boolean = six, rows: Boolean = true): Boolean {
        if (stored.contentEquals(backup)) return true
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false
        val want = runCatching { Preset.decode(backup) }.getOrNull() ?: return false
        return alike(got, want) && (!six || SecondBank.same(want, got.secondBank, want.secondBank)) && (!nine || SecondBank.same(want, got.thirdBank, want.thirdBank)) &&
            ends(got) == ends(want) && routes(got, rows) == routes(want, rows) && follows(got) == follows(want) &&
            (0 until minOf(got.snapshots.size, want.snapshots.size)).all { n -> n == want.snapshot || !want.snapshots[n].valid || keeps(got, n) == keeps(want, n) }
    }
    /** The blocks with all that is assigned to them, the commands, the snapshots' looks and what they turn on. */
    private fun alike(got: Preset, want: Preset, states: Boolean = true): Boolean {
        fun same(a: Preset.Block, b: Preset.Block) = a.row == b.row && a.column == b.column && a.model == b.model && a.secondModel == b.secondModel &&
            a.on == b.on && a.values.take(b.values.size) == b.values && a.second.take(b.second.size) == b.second
        return got.blocks.size == want.blocks.size && got.blocks.zip(want.blocks).all { same(it.first, it.second) } &&
            switches(got) == switches(want) &&
            (got.hasMoreSnapshots && want.hasMoreSnapshots).let { assigned(got, it) == assigned(want, it) } && got.commands == want.commands &&
            got.snapshots.map { it.name to it.colour } == want.snapshots.map { it.name to it.colour } &&
            (!states || want.snapshots.indices.all { !want.snapshots[it].valid || got.snapshots.getOrNull(it)?.valid == true && got.heardStates(it) == want.heardStates(it) }) &&
            got.inputSource == want.inputSource && got.tempo == want.tempo &&
            listOf(Preset.SPLIT, Preset.MERGE).all { got.routing(it) == want.routing(it) }
    }
    /**
     * What is assigned. The number is the unit's bookkeeping, and a write closes a gap in them ([Preset.dense]); but snapshots 4 to 9 keep
     * their values by it, so where both presets have some ([byNumber]) the same value under another number is another's value.
     */
    private fun assigned(p: Preset, byNumber: Boolean) = p.controllers.map { if (byNumber) it else it.copy(index = 0) }.toSet()
    /** What each footswitch holds; of the order only the first counts, which names and colours it. */
    private fun switches(p: Preset) = p.switches.map { it.copy(label = "", place = minOf(it.place, 1)) }.toSet()
    private fun ends(p: Preset) = listOf(p.endValues(0), p.endValues(9), p.inputImpedance, p.inputPad)
    /** How the rows run and where the second one leaves the first and comes back, as a unit that knows of it holds them once loaded. */
    private fun routes(p: Preset, known: Boolean): List<Int> {
        val lower = p.blocks.any { it.row == 1 }
        val merge = p.routingPosition(Preset.MERGE)
        val rows = when { !known -> Preset.PARALLEL; p.rows == Preset.TAIL && (merge !in 5..8 || p.routing(Preset.SPLIT) == null) -> Preset.PARALLEL; else -> p.rows }
        return if (!lower) listOf(rows) else listOf(rows, p.routingPosition(Preset.SPLIT), if (rows == Preset.SERIAL) 9 else merge)
    }
    private fun follows(p: Preset) = (p.blocks.map { it.cell } + if (p.blocks.any { it.row == 1 }) listOf(Preset.SPLIT, Preset.MERGE) else emptyList()).map { p.snapshotFollows(it) }
    /** What a snapshot keeps of its own for the values something moves, and for the commands. */
    private fun keeps(p: Preset, snapshot: Int) = p.controllers.filter { !it.bypass && it.source != 1 && it.source != 2 }.map { Triple(it.cell, it.part, it.param) to p.snapshotValue(snapshot, it.index) }.toSet() to
        p.commands.filter { it.type != 0 }.map { p.snapshotCommand(snapshot, it.slot) }

    /** That, by what the firmware of this unit has. */
    fun on(s: Session, stored: ByteArray, backup: ByteArray) = forAPlayer(stored, backup, s.banks != null, s.banks?.nine == true, s.runsRows)
    /**
     * Whether what is stored is [wanted] as this unit makes it: the same for a player or, where a firmware rewrites on a load
     * something not known here, the same as the edit buffer it was saved from, with the blocks and all on them as wanted.
     */
    fun arrived(s: Session, slot: Int, wanted: ByteArray): Boolean {
        val stored = s.stored(slot) ?: return false
        if (on(s, stored, wanted)) return true
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false; val want = Preset.decode(wanted)
        return alike(got, want) && (s.banks == null || SecondBank.same(want, got.secondBank, want.secondBank)) && (s.banks?.nine != true || SecondBank.same(want, got.thirdBank, want.thirdBank)) &&
            s.banks?.other != true && forAPlayer(stored, s.preset().withTempo(got.tempo).encode(), six = false)
    }
    /** Whether a stored document is one of a move's, however another firmware may have rewritten the details since. */
    fun recognised(s: Session, stored: ByteArray, one: ByteArray): Boolean {
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false; val p = runCatching { Preset.decode(one) }.getOrNull() ?: return false
        return alike(got, p) && (s.banks == null || SecondBank.same(p, got.secondBank, p.secondBank)) && (s.banks?.nine != true || SecondBank.same(p, got.thirdBank, p.thirdBank))
    }
    /** Whether the document has snapshots that the firmware of this unit has not. */
    fun lacks(s: Session, p: Preset) = s.banks == null && p.secondBank != null || s.banks?.nine != true && p.thirdBank != null

    // ---- the edit buffer against a slot, around a save

    /** two tempos no player tells apart */
    private fun near(a: Float, b: Float) = Math.abs(a - b) <= 0.05f
    private fun moves(p: Preset) = p.controllers.filter { !it.bypass && it.source != 1 && it.source != 2 }
    /** what a snapshot has for the values it moves; [live]: as they are now, which is what the one that plays has whatever its table says */
    private fun moved(p: Preset, snapshot: Int, live: Boolean = false) = moves(p).associate { c -> Triple(c.cell, c.part, c.param) to
        if (live) (if (c.part == 1) p.blocks.firstOrNull { it.cell == c.cell }?.second else p.pathValues(c.cell))?.getOrNull(c.param) else p.snapshotValue(snapshot, c.index)?.first }
    private fun lit(p: Preset, snapshot: Int) = p.heardStates(snapshot).mapValues { (cell, on) -> p.blocks.firstOrNull { it.cell == cell }?.on ?: on }
    private fun sent(p: Preset, snapshot: Int) = p.commands.filter { it.type != 0 }.map { p.snapshotCommand(snapshot, it.slot) }

    /**
     * Whether a save of the edit buffer into [slot], which holds [was], takes nothing away that was there: then nothing need be
     * kept. In doubt it is false. The unit saves the tempo it runs at. The snapshots after the third are in no edit buffer: with
     * any, only the unit's own word that the preset it opened from there was not edited will do.
     */
    fun nothingLost(s: Session, slot: Int, was: Preset): Boolean {
        val now = s.preset()
        val more = s.banks?.more == true
        if (more || was.hasMoreSnapshots) {
            if (!more || !was.hasMoreSnapshots) return false
            val raw = s.currentRaw()
            if (raw[PRESET]?.long != slot.toLong() || (raw[EDITED] as? Mp.Bool)?.value != false) return false
        }
        val runs = (s.global(TEMPO) as? Mp.F32)?.value ?: now.tempo
        if (!near(runs, was.tempo) || now.snapshot != was.snapshot || s.differ(now, was) || !alike(now, was, states = false)) return false
        if (ends(now) != ends(was) || routes(now, true) != routes(was, true) || follows(now) != follows(was)) return false
        return was.snapshots.indices.all { n ->
            val a = now.snapshots.getOrNull(n) ?: return false; val b = was.snapshots[n]
            fun like(m: Int, live: Boolean) = now.heardStates(n) == (if (live) lit(was, m) else was.heardStates(m)) && moved(now, n) == moved(was, m, live)
            when {
                // the one that plays is the blocks' own, compared already; what it keeps is brought up to them as it is left
                b.valid -> a.valid && near(a.tempo, b.tempo) && sent(now, n) == sent(was, n) && (keeps(now, n) == keeps(was, n) && like(n, false) || n == was.snapshot && like(n, true))
                // one never visited had nothing; visited since, it plays on as the one before it, or it was given something
                a.valid -> sent(now, n).let { c -> was.snapshots.indices.any { sent(was, it) == c } } && (like(was.snapshot, true) || was.snapshots.indices.any { was.snapshots[it].valid && like(it, false) })
                else -> true
            }
        }
    }

    /**
     * Whether [stored] is what a save of the edit buffer [buffer] makes, [plays] being the snapshot that played: for a save the
     * unit did not say the end of. What a unit makes its own way tells nothing: the marks of snapshots visited, what the one that plays keeps
     * (it may be brought up to the blocks as it is saved; the blocks are compared), and each snapshot's own tempo. [tempo] is what the unit
     * runs at, null where that is no edit of this preset or cannot be told. Nor do the snapshots after the third, which are not in [buffer].
     */
    fun saved(buffer: Preset, stored: Preset, plays: Int, tempo: Float?): Boolean =
        buffer.inputImpedance == stored.inputImpedance && buffer.inputPad == stored.inputPad &&
            (tempo == null || near(tempo, stored.tempo) || stored.snapshots.getOrNull(plays)?.let { near(tempo, it.tempo) } == true) &&
            buffer.snapshots.indices.all { n -> n == plays || n == buffer.snapshot || !buffer.snapshots[n].valid ||
                buffer.heardStates(n) == stored.heardStates(n) && moved(buffer, n) == moved(stored, n) && sent(buffer, n) == sent(stored, n) }

    private const val PRESET = 0x6cL
    /** the current preset's key for "edited" */
    private const val EDITED = 117L
    private const val TEMPO = 16
}
