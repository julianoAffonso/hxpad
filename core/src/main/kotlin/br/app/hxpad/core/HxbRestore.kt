package br.app.hxpad.core

/**
 * A whole backup of HX Edit (.hxb) back into a unit: what of it needs no unit. Which positions are to be written, in what
 * order and under which name, and whether a preset the unit stores already is the backup's.
 *
 * A preset of such a backup is not the unit's document but what a preset file of HX Edit holds, so it cannot be compared
 * byte for byte, nor written as it is: the app has the unit build it in the edit buffer ([Hlx.plan], [Hlx.dress],
 * [Hlx.asked]) and then puts the document the unit made into its position by [Session.restore], as it does a preset of its
 * own backup. Only a position that differs is built at all: building one is many commands.
 */
object HxbRestore {
    /** What a position of the backup asks of the unit. */
    enum class Need {
        /** the unit holds no preset there, or another one: build the backup's and save it */
        WRITE,
        /** the same preset under another name: the unit's own document again, saved under the backup's name */
        RENAME,
        /** already the backup's */
        NOTHING,
    }

    /** A position of the backup with what it needs: [file] is the preset as read, null when it would not read ([why] says). */
    class Item(val slot: Int, val name: String, val need: Need, val file: Hlx.Preset?, val why: String = "")

    /** The name a position is saved under: the backup's, cut to what the unit keeps; the one it has when the backup gives none. */
    fun name(entry: Hxb.Entry, stored: String) = entry.name.trim().take(16).ifEmpty { stored.trim() }

    /**
     * Every position of the backup that holds a preset, in the order of their positions, each with what it needs. [stored]
     * gives the document the unit keeps at a position (null: none), [names] the unit's names. A preset that does not read
     * (a damaged entry), or that holds a block this unit cannot make, is listed with nothing to do and the reason: it is told,
     * and the position left as it is, since a preset with a block missing is not the backup's and what is there would be lost.
     * A position the backup has empty is not in the backup's list at all ([Hxb.open]), so nothing is ever written over it.
     */
    fun plan(backup: Hxb.Opened, stored: (Int) -> ByteArray?, names: List<String>, models: Hlx.Models): List<Item> =
        backup.presets.sortedBy { it.slot }.map { e -> item(e, stored, names, models) }

    /** One position's need, as [plan] says it: read as late as the position's turn, so a long restore compares against what the unit holds then. */
    fun item(e: Hxb.Entry, stored: (Int) -> ByteArray?, names: List<String>, models: Hlx.Models): Item {
        val has = names.getOrNull(e.slot).orEmpty()
        val name = name(e, has)
        if (e.slot !in names.indices) return Item(e.slot, name, Need.NOTHING, null, "the unit has no position ${e.slot}")
        val file = try { whole(e.data); Hlx.of(e.data) } catch (x: Exception) { return Item(e.slot, name, Need.NOTHING, null, x.message ?: x.toString()) }
        val missing = (file.left + Hlx.plan(file, models).left).filter { it.what in BLOCKS }
        if (missing.isNotEmpty()) return Item(e.slot, name, Need.NOTHING, null, missing.map { l -> if (l.what == Hlx.What.SECOND_DSP) "blocks on a second DSP" else l.a }.distinct().joinToString(", ", "this unit cannot make: "))
        val now = stored(e.slot)?.let { runCatching { Preset.decode(it) }.getOrNull() }
        return Item(e.slot, name, when {
            now == null || !same(now, file, models) -> Need.WRITE
            name != has.trim() -> Need.RENAME
            else -> Need.NOTHING
        }, file)
    }

    /** what of a file is a whole block gone, not a detail of one */
    private val BLOCKS = setOf(Hlx.What.SECOND_DSP, Hlx.What.BLOCK, Hlx.What.CAB, Hlx.What.PLACE)

    /** Refuses an entry whose blocks do not all read: [Hlx.of] passes over what it does not know, and here what is left would be saved over a preset. */
    private fun whole(data: Map<String, Any?>) {
        val dsp = (data["tone"] as? Map<*, *>)?.get("dsp0") as? Map<*, *> ?: throw Hlx.Refused("the backup's preset is damaged: it has no path")
        for ((k, v) in dsp) if ((k as String).startsWith("block") && (v as? Map<*, *>)?.get("@model") !is String) throw Hlx.Refused("the backup's preset is damaged: $k")
    }

    /** What a restore asks of a unit: the app's [Session], or a test's stand-in. */
    interface Target {
        /** the document stored at a position, null for none */
        fun stored(slot: Int): ByteArray?
        /** has the unit build the preset in the edit buffer, from [stripped]; returns what of it could not be given */
        fun build(file: Hlx.Preset): List<Hlx.Left>
        /** the edit buffer, read back */
        fun built(): Preset
        /** [Session.restore]: the only way anything is saved here, a name alone included */
        fun save(slot: Int, name: String, document: ByteArray)
        /** whether the position, read back, holds that document: a save the unit answered well is not yet a preset kept */
        fun arrived(slot: Int, document: ByteArray): Boolean
    }

    /**
     * How it went. [written] counts the presets saved, [same] the ones the unit already had; [partly] are the ones saved
     * without some detail the unit has no place for; [skipped] the ones nothing was asked of the unit for (the backup's entry
     * does not read, or the unit has no such block) and the ones it said it saved and does not hold when read back, and why. [stopped] is the position the restore ended at, when something
     * failed there, and [untouched] the positions after it, left as they were.
     */
    class Report(val written: Int, val same: Int, val partly: List<Pair<Item, List<Hlx.Left>>>, val skipped: List<Pair<Item, String>>,
                 val stopped: Pair<Item, String>? = null, val untouched: List<Hxb.Entry> = emptyList())

    /** what the unit itself said no to while a preset was built, as against a detail known beforehand to have no place in it */
    private fun refusal(l: Hlx.Left) = l.what == Hlx.What.BLOCK_REFUSED || (l.what == Hlx.What.VALUE && l.b.isNotEmpty())

    /**
     * The backup's presets into the unit, position by position: only one that differs is built, and what was built is read back
     * and saved only when it holds every block of the backup's. The first thing that fails ends it: a unit that refused, or did
     * not answer, or did not make what it was asked, is not asked to have the next position written over.
     */
    fun run(backup: Hxb.Opened, unit: Target, names: List<String>, models: Hlx.Models, why: (Exception) -> String = { it.message ?: it.toString() }, progress: (done: Int, of: Int) -> Unit): Report {
        var written = 0; var same = 0
        val partly = ArrayList<Pair<Item, List<Hlx.Left>>>(); val skipped = ArrayList<Pair<Item, String>>()
        val entries = backup.presets.sortedBy { it.slot }
        // two setlists would be written one over the other
        if (entries.distinctBy { it.slot }.size != entries.size) throw Hlx.Refused("the backup has more than one preset for the same position")
        for ((i, e) in entries.withIndex()) {
            progress(i, entries.size)
            var item = Item(e.slot, name(e, names.getOrNull(e.slot).orEmpty()), Need.NOTHING, null)
            try {
                var kept: ByteArray? = null
                item = item(e, { slot -> unit.stored(slot).also { kept = it } }, names, models)
                val file = item.file
                when {
                    file == null -> skipped += item to item.why
                    item.need == Need.NOTHING -> same++
                    item.need == Need.RENAME -> { unit.save(e.slot, item.name, kept!!); if (unit.arrived(e.slot, kept!!)) written++ else skipped += item to why(notKept()) }
                    else -> {
                        val left = unit.build(file)
                        val no = left.filter(::refusal)
                        if (no.isNotEmpty()) throw ProtocolException("the unit refused " + no.joinToString(", ") { it.a })
                        var made = unit.built()
                        val wanted = Hlx.plan(file, models).blocks.map { Triple(it.cell, it.model, it.cab) }.toSet()
                        if (made.blocks.map { Triple(it.cell, it.model, it.secondModel) }.toSet() != wanted) throw ProtocolException("the unit did not make every block")
                        // the edit buffer may answer with the tempo the unit runs at, and the save goes by the document's
                        file.tempo?.let { t -> made = made.withTempo(t.toFloat(), file.snapshots.map { (it.tempo ?: t).toFloat() }.take(made.snapshots.size)) }
                        val document = Hlx.settled(made, file, models).encode()
                        unit.save(e.slot, item.name, document)
                        if (!unit.arrived(e.slot, document)) { skipped += item to why(notKept()); continue }
                        written++
                        if (left.isNotEmpty()) partly += item to left
                    }
                }
            } catch (x: Exception) { return Report(written, same, partly, skipped, item to (why(x)), entries.drop(i + 1)) }
        }
        progress(entries.size, entries.size)
        return Report(written, same, partly, skipped)
    }


    /** What is said of a preset that was saved and is not there. */
    fun notKept() = ProtocolException("the unit did not keep what was saved", ProtocolException.Limit.NOT_KEPT)

    /** A value the unit keeps against the one a file has: a file's number is a hair off the unit's (0.1 as 0.10000002). */
    private fun near(v: Mp?, g: Any?): Boolean = when (v) {
        is Mp.Bool -> g == v.value || g == (if (v.value) 1.0 else 0.0)
        is Mp.F32 -> g is Double && Math.abs(g - v.value.toDouble()) <= 1e-4 * maxOf(1.0, Math.abs(g))
        is Mp.Int -> g == v.value.toDouble() || g == (v.value != 0L)
        else -> false
    }
    private fun rounded(l: List<Mp>) = l.map { if (it is Mp.F32) "%.4f".format(java.util.Locale.ROOT, it.value) else it.toString() }

    /** A preset with no value moved by a pedal, a footswitch or a snapshot, and no block on a footswitch; itself when it has none. */
    fun unassigned(p: Preset): Preset {
        var q = p
        for (c in p.controllers.filter { !it.bypass }) q = q.withController(c.cell, c.param, 0, c.min, c.max, c.min, "", c.part)
        for (f in p.switches.filter { it.kind == 1 }) q = q.withBypass(f.cell, -1, "", 0 to 0)
        return q
    }

    /**
     * A unit's preset with all that [Hlx.dress] and [Hlx.asked] give taken away, its blocks left as the unit would have just
     * made them: no controller, no footswitch on a block, no command, the tempo, the input and the ends at what a new preset
     * has. What the edit buffer is made before a preset of a backup is built in it, so nothing of the preset before stays;
     * and what a stored preset is dressed from again, to see whether it comes out the same ([same]).
     */
    fun stripped(p: Preset, models: Hlx.Models): Preset {
        var q = unassigned(p)
        for (c in p.commands.filter { it.type != 0 }) q = q.withCommand(c.slot, 0, emptyList())
        for (b in p.blocks) {
            val hidden = b.values.getOrNull(b.shown).takeIf { b.shown == b.values.size - 1 }
            if (hidden is Mp.Bool) q = q.withValue(b.row, b.column, b.shown, Mp.Bool(false)) else if (hidden is Mp.Int) q = q.withValue(b.row, b.column, b.shown, Mp.Int(0, hidden.format))
            val last = b.second.lastOrNull()
            if (b.secondModel >= 0 && last is Mp.Int && b.second.size > models.knobs(b.secondModel).size) q = q.withValue(b.row, b.column, b.second.size - 1, Mp.Int(0, last.format), 1)
        }
        for (i in q.snapshots.indices) q = q.withSnapshotColour(i, 0)
        q = q.withTempo(120f, q.snapshots.map { 97f }).withInput(0, false)
        q = q.withEndValues(0, listOf(Mp.Bool(false), Mp.F32(-48f), Mp.F32(0.5f))).withEndValues(9, listOf(Mp.F32(0.5f), Mp.F32(0f)))
        if (p.blocks.any { it.row == 1 }) q = q.withRoutingPosition(Preset.SPLIT, 1).withRoutingPosition(Preset.MERGE, 9)
        // HX Edit's files know the rows in parallel alone
        return if (q.rows == Preset.PARALLEL) q else q.withRows(Preset.PARALLEL)
    }

    /** The name an empty position has on the unit. */
    const val NEW = "New Preset"

    /**
     * An empty preset made out of any: no block, nothing assigned, no command, the snapshots new, the input the unit's usual one,
     * the split a Y and it and the mixer at their models' starting values. What a position is erased with, and what the edit
     * buffer is made before a preset file is built in it: what the file is silent about is then not the former preset's.
     */
    fun blank(p: Preset, models: Hlx.Models): Preset {
        var q = p
        // an on/off by MIDI CC too: left there, it would be the next block's in that cell
        while (true) q = q.without(q.controllers.firstOrNull { it.bypass } ?: break)
        for (c in p.blocks.map { it.cell } + listOf(Preset.SPLIT, Preset.MERGE)) if (!q.snapshotFollows(c)) q = q.withSnapshotFollows(c, true)
        q = stripped(q, models).withoutCommandSwitches()
        for (b in p.blocks) q = q.withoutBlock(b.cell)
        for ((at, id) in listOf(Preset.SPLIT to 257, Preset.MERGE to 151)) {
            val now = q.routing(at) ?: continue
            val values = models.knobs(id).indices.map { k -> when (val d = models.default(id, k)) { is Boolean -> Mp.Bool(d); is Double -> Mp.F32(d.toFloat()); else -> null } }
            if (values.isEmpty() || values.any { it == null }) continue
            // a value past the knobs is one a customised firmware keeps of its own: left as it is
            q = q.withRouting(at, id, values.filterNotNull() + if (now.model == id) now.values.drop(values.size) else emptyList())
        }
        // the tempo stays as [stripped] leaves it: a preset built from here is then the [same] on a second look
        return q.withRowClosed().withInputSource(1).withNewSnapshots()
    }

    // the label is what the unit writes by itself on any load; the name its owner gave is `custom`
    private fun looks(p: Preset) = p.switches.map { it.copy(place = 0, label = "") }.sortedBy { it.toString() }
    private fun firsts(p: Preset) = p.switches.filter { it.place == 0 }.map { listOf(it.switch, it.kind, it.cell, it.param, it.part) }.toSet()
    /** a whole number, however wide it is written: the unit gives an IR's last slot, 128, a width of its own */
    private fun plain(v: Mp) = if (v is Mp.Int) Mp.Int(v.value) else v
    private fun moves(p: Preset, midi: Boolean) = p.controllers.filter { (it.source == Preset.MIDI_CC) == midi }
        .map { c -> c.copy(index = 0, min = plain(c.min), max = plain(c.max)) to
            (if (midi) emptyList() else (0 until p.snapshots.size).map { p.snapshotValue(it, c.index)?.let { (v, lit) -> plain(v) to lit } }) }.sortedBy { it.first.toString() }

    /**
     * Whether a preset the unit stores is the file's in everything the file says: the blocks in their places with their models,
     * their on and off and every value; the split and the merge; the snapshots, their names, colours and what each turns on;
     * and, by dressing the stored preset's bare blocks again with the file and finding the stored preset, the footswitches,
     * the controllers with each snapshot's values, the commands, the tempo, the input and the output. In doubt (something
     * that does not read, a thing this cannot compare) the answer is no, and the preset is written again: a preset written
     * once too often is the same preset, one passed over is not restored.
     */
    fun same(unit: Preset, file: Hlx.Preset, models: Hlx.Models): Boolean = try { differences(unit, file, models).isEmpty() } catch (e: Exception) { false }

    /** What [same] found different, in a few words each: for a test, and for telling why a preset that was just built is not the file's. */
    fun differences(unit: Preset, file: Hlx.Preset, models: Hlx.Models): List<String> {
        val out = ArrayList<String>()
        val plan = Hlx.plan(file, models)
        if (plan.blocks.map { it.cell }.toSet() != unit.blocks.map { it.cell }.toSet()) return listOf("the blocks' places")
        for (b in unit.blocks) {
            val got = plan.blocks.single { it.cell == b.cell }
            val name = models.name(b.model)
            if (got.model != b.model) out += "$name: the model"
            if (got.cab != b.secondModel) out += "$name: the cab"
            if (got.block.on != b.on) out += "$name: on or off"
            for (v in got.values) {
                val stored = if (v.part == 0) b.values.take(b.shown) else b.second.take(models.knobs(b.secondModel).size)
                // a knob a stored preset is too old to hold has no value to differ
                if (v.index < stored.size && !near(stored[v.index], v.value)) out += "$name: ${v.knob}"
            }
        }
        for ((r, c) in listOf(file.split to Preset.SPLIT, file.join to Preset.MERGE)) {
            val u = unit.routing(c)
            if (r == null || u == null) { if (unit.blocks.any { it.row == 1 } && (r == null) != (u == null)) out += "the split or the merge"; continue }
            if (models.find(r.model) != u.model) out += "the split's or the merge's kind"
            else for ((k, v) in r.values) { val i = Hlx.knob(models, u.model, k); if (i < 0 || !near(u.values.getOrNull(i), v)) out += "${r.model}: $k" }
        }
        if (file.current != unit.snapshot) out += "the snapshot it opens on"
        file.snapshots.forEachIndexed { i, s ->
            val u = unit.snapshots.getOrNull(i)
            if (u == null) { if (s.valid) out += "snapshot ${i + 1}"; return@forEachIndexed }
            if (s.name.take(10) != u.name || s.colour != u.colour) out += "snapshot ${i + 1}: its name or colour"
            // one never visited says nothing of its blocks, and the unit marks it visited on any load: no difference to a player
            if (!s.valid) return@forEachIndexed
            // the other way there is one: it would start as what plays when it is chosen, not as the file says
            if (!u.valid) out += "snapshot ${i + 1}: never visited"
            val states = unit.snapshotStates(i)
            for ((place, on) in s.states) {
                val cell = (if (place.first == 0) Preset.ROW_A else Preset.ROW_B).getOrNull(place.second)
                if (cell == null || states.getOrNull(cell) != on) out += "snapshot ${i + 1}: a block on or off"
            }
        }
        // the rest: the stored preset's own blocks, bare, given what the file says, must be the stored preset again
        val (given, _) = Hlx.dress(stripped(unit, models), file, models)
        // what the unit makes itself when asked: a footswitch's or a pedal's command (a value's MIDI CC is looked at apart)
        val asked = Hlx.asked(given, file, models)
        val dressed = asked.commands.fold(given) { p, c -> p.withCommand(c.slot, c.type, c.values) }
        fun check(what: String, a: Any?, b: Any?) { if (a != b) out += what }
        check("a block's value kept past its knobs", unit.blocks, dressed.blocks)
        check("where the split and the merge sit", listOf(Preset.SPLIT, Preset.MERGE).map { unit.routingPosition(it) }, listOf(Preset.SPLIT, Preset.MERGE).map { dressed.routingPosition(it) })
        check("how the rows run", unit.rows, dressed.rows)
        check("the tempo", unit.tempo, dressed.tempo)
        check("the snapshots", unit.snapshots, dressed.snapshots)
        check("the input", listOf(rounded(unit.endValues(0)), unit.inputImpedance, unit.inputPad, unit.inputSource), listOf(rounded(dressed.endValues(0)), dressed.inputImpedance, dressed.inputPad, dressed.inputSource))
        check("the output", rounded(unit.endValues(9)), rounded(dressed.endValues(9)))
        check("the footswitches", looks(unit), looks(dressed))
        // what names a footswitch, where the file says which: only the first of all it holds does
        check("what names a footswitch", firsts(unit), firsts(Hlx.settled(unit, file, models)))
        check("what moves a value", moves(unit, false), moves(dressed, false))
        check("Snapshot Bypass", unit.blocks.map { unit.snapshotFollows(it.cell) }, unit.blocks.map { dressed.snapshotFollows(it.cell) })
        check("the commands", unit.commands, dressed.commands)
        check("a command's values in a snapshot", unit.snapshots.indices.map { s -> (0..5).map { unit.snapshotCommand(s, it) } }, dressed.snapshots.indices.map { s -> (0..5).map { dressed.snapshotCommand(s, it) } })
        // a value moved by a MIDI CC: the same values by the same numbers
        check("a value's MIDI CC", moves(unit, true).map { Triple(it.first.cell, it.first.param, it.first.number) }.toSet(), asked.controllers.map { Triple(it.cell, it.index, it.cc) }.toSet())
        return out
    }
}
