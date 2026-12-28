package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset

/**
 * What holding a footswitch does, worked out, and what has to be written for it to do something else.
 *
 * On a customised firmware a held footswitch does what its "Hold Function" setting says (settings 210..214, one for the whole
 * unit): nothing, one of a few functions of the unit, or "act as another footswitch": FS4 or FS5 (the two of the EXP/FS jack)
 * or one of five more that exist only for this, FS6..FS10. Each of those has a function of its own for the whole unit (settings
 * 98, 99 and 218..222): a function of the unit, or "Stomp", which leaves it to each preset. In a preset, FS6..FS10 turn blocks
 * on and off (the firmware presses them through MIDI CC 20..24, so a block answers to one by a bypass assignment to that CC),
 * and FS4 and FS5 have a Command Center slot each.
 *
 * So "holding FS1 goes a preset down" may be one setting or two, and "holding FS1 turns the delay on" is two settings and an
 * assignment. This works the chain out both ways: [now] reads it, the plans say which of the same settings and assignments
 * the app already writes are needed, and what else they touch. Nothing here writes anything.
 */
internal class Holds(defs: List<Settings.Def>, private val st: UiState) {
    private val by = defs.associateBy { it.id }

    /** A setting's value as the text the unit shows for it; null while it is not known (not read yet, or a firmware without it). */
    fun text(id: Int): String? = by[id]?.let { d -> number(st.settings[id])?.let { v -> d.options.firstOrNull { it.first == v }?.second } }
    fun hold(n: Int) = text(holdId(n))
    fun function(k: Int) = functionId(k)?.let(::text)
    /**
     * The function that takes footswitch [k], one of FS3..FS5, in every preset; null when it is left to each preset, or not known.
     * The firmware fires a footswitch's blocks and its Command Center slot only with "Stomp k" (HXtra's docs/research/m4/command-center.md,
     * read in HX Stomp 3.80's code): with any other, what a preset gives it is kept and does nothing.
     */
    fun taken(k: Int): String? = if (k in 3..5) function(k)?.takeIf { it != stomp(k) } else null
    /** the unit has hold functions at all, and takes a change of them from the app */
    val known get() = (1..5).any { hold(it) != null }
    val writable get() = known && st.writesOwnSettings

    /** The footswitches that, held, act as footswitch [k]. */
    fun holders(k: Int) = (1..5).filter { hold(it) == "FS$k" }
    /** The cells of the blocks footswitch [k] turns on and off in this preset: by its CC for FS6..FS10, as a footswitch for FS1..FS5. */
    fun cells(k: Int): List<Int> = if (k >= 6) st.controllers.filter { it.bypass && it.source == 8 && it.number == cc(k) }.map { it.cell }
        else st.switches.filter { it.kind == 1 && it.switch == k - 1 }.map { it.cell }
    /** The cells whose values footswitch [k] steps in this preset: FS1..FS5 as themselves, FS6..FS10 by their CC. */
    fun values(k: Int): List<Int> = st.controllers.filter { !it.bypass && if (k >= 6) it.source == 8 && it.number == cc(k) else it.source == k + 2 }.map { it.cell }
    /** The footswitch (1..5) that, held, presses MIDI CC [number] in every preset that listens to it, or null. */
    fun heldBy(number: Int): Int? = (1..5).firstOrNull { n -> (now(n) as? Through)?.let { it.stomp && it.via >= 6 && cc(it.via) == number } == true }
    /** the name this preset gives footswitch [k] on the unit's screen, or "" */
    fun own(k: Int) = st.switches.filter { it.switch == k - 1 && it.custom.isNotBlank() }.minByOrNull { it.place }?.custom?.trim().orEmpty()
    fun command(k: Int): Preset.Command? = st.commands.getOrNull(k + 5)?.takeIf { k in 1..5 && it.type != 0 }

    sealed interface Now
    /** not known: the settings were not read, or this firmware has none */
    data object Unknown : Now
    data object Idle : Now
    /** a function of the unit, by the hold setting itself */
    data class Function(val text: String) : Now
    /** it acts as footswitch [via]: whose function for the whole unit is [function] ([stomp]: left to each preset), and which in this preset turns [cells] on and off and sends [command] */
    data class Through(val via: Int, val function: String?, val stomp: Boolean, val cells: List<Int>, val command: Preset.Command?, /** where it steps a value */ val values: List<Int> = emptyList()) : Now

    fun now(n: Int): Now {
        val h = hold(n) ?: return Unknown
        if (h == "Off") return Idle
        val via = h.removePrefix("FS").toIntOrNull()?.takeIf { h.startsWith("FS") && it in 4..10 } ?: return Function(h)
        val f = function(via)
        return Through(via, f, f == stomp(via), cells(via), command(via), values(via))
    }

    /** One setting to be written: [name] as the unit calls it, from [before] to [after] (the unit's texts). */
    data class Change(val id: Int, val value: Int, val name: String, val before: String?, val after: String)

    /**
     * What it takes for a hold of [n] to do what was asked. [via]: the footswitch it will act as, or null when the hold setting
     * does it alone. [changes]: the settings to write, every one of them for the whole unit. [shared]: the other footswitches
     * that, held, act as [via] too, and so will do the same. [stops]: the blocks of this preset [via] turns on and off now,
     * which it will no longer do. [other]: a footswitch to act as instead that touches nothing else, when there is one.
     */
    data class Plan(val n: Int, val via: Int?, val changes: List<Change>, val shared: List<Int> = emptyList(), val stops: List<Int> = emptyList(), val other: Int? = null)

    private fun change(id: Int, wanted: String): Change? {
        val d = by[id] ?: return null
        val v = d.options.firstOrNull { it.second == wanted }?.first ?: return null
        return if (text(id) == wanted) null else Change(id, v, d.name, text(id), wanted)
    }
    private fun offers(id: Int?, wanted: String) = id != null && by[id]?.options?.any { it.second == wanted } == true && st.settings[id] != null

    /** The functions of the unit a hold can be given, as the unit names them: the hold setting's own, then the ones only another footswitch has. */
    fun functions(n: Int): List<String> {
        val own = by[holdId(n)]?.options.orEmpty().map { it.second }.filter { it != "Off" && !it.startsWith("FS") || it == "FS Mode>" }
        val more = by[functionId(6)]?.options.orEmpty().map { it.second }.filter { !it.startsWith("Stomp") }
        return (own + more).distinct()
    }

    fun off(n: Int) = Plan(n, null, listOfNotNull(change(holdId(n), "Off")))

    /** A hold of [n] does the unit's function [f]; [use]: act as this footswitch for it, when the reader chose the other one. */
    fun function(n: Int, f: String, use: Int? = null): Plan? {
        if (use == null && offers(holdId(n), f)) return Plan(n, null, listOfNotNull(change(holdId(n), f)))
        return through(n, (6..10).filter { offers(functionId(it), f) && offers(holdId(n), "FS$it") }, use) { f }
    }

    /** A hold of [n] acts as a footswitch each preset gives a job: one of [among] (6..10 for a block, 4..5 for a command). */
    fun perPreset(n: Int, among: IntRange, use: Int? = null): Plan? =
        through(n, among.filter { offers(functionId(it), stomp(it)) && offers(holdId(n), "FS$it") }, use) { stomp(it) }

    private fun through(n: Int, among: List<Int>, use: Int?, wanted: (Int) -> String): Plan? {
        if (among.isEmpty()) return null
        fun ready(k: Int) = function(k) == wanted(k)
        fun others(k: Int) = holders(k) - n
        /** nothing else is touched by acting as this one: nobody else does, and it does nothing in this preset yet */
        fun free(k: Int) = others(k).isEmpty() && cells(k).isEmpty() && values(k).isEmpty() && command(k) == null
        val mine = hold(n)?.removePrefix("FS")?.toIntOrNull()?.takeIf { it in among }
        val k = use?.takeIf { it in among }
            ?: mine?.takeIf { ready(it) }
            ?: among.firstOrNull { ready(it) && free(it) }
            ?: mine
            ?: among.firstOrNull { free(it) }
            ?: among.first()
        val f = change(functionId(k)!!, wanted(k))
        val perPreset = wanted(k) == stomp(k)
        return Plan(n, k, listOfNotNull(change(holdId(n), "FS$k"), f),
            // the others do the same from now on: where the function changes under them, or where this one's job in a preset becomes theirs too
            shared = if (f != null || perPreset) others(k) else emptyList(),
            stops = if (f != null && !perPreset) (cells(k) + values(k)).distinct() else emptyList(),
            other = among.firstOrNull { it != k && free(it) && ready(it) } ?: among.firstOrNull { it != k && free(it) })
    }

    /** The value to write for a change, in the type the unit gave the setting; null when the unit has not told it. */
    fun value(c: Change): Mp? = st.settings[c.id]?.let { typed(it, c.value) }

    companion object {
        fun holdId(n: Int) = 209 + n
        fun functionId(k: Int): Int? = when (k) { 3 -> 97; 4 -> 98; 5 -> 99; in 6..10 -> 212 + k; else -> null }
        /** the function that leaves a footswitch to each preset, as the unit names it */
        fun stomp(k: Int) = "Stomp $k"
        /** the MIDI CC a customised firmware presses FS6..FS10 through */
        fun cc(k: Int) = 14 + k
        const val HOLD_TIME = 252
    }
}

/** A block of the preset, for a list of them: where it is, its model's name and its category. */
internal class BlockRef(val cell: Int, val name: String, val category: String)

/** A value of the preset a pedal, a footswitch or a MIDI CC moves: [source] as [Preset.Controller] has it, whose value it is ([cell], [place]), its [name], and its two ends as the screen writes them ("" for an on/off). */
internal class Moved(val source: Int, val number: Int, val cell: Int, val place: String, val name: String, val from: String, val to: String)

/** The preset's blocks, and with them the values something moves: what a list of what a footswitch or a pedal does is written from. */
internal class Refs(private val blocks: List<BlockRef> = emptyList(), val moved: List<Moved> = emptyList(),
                    /** the blocks an expression pedal turns on and off: the pedal, and the block's cell */ val toggled: List<Pair<Int, Int>> = emptyList()) : List<BlockRef> by blocks {
    /** what footswitch [k] steps: FS1..FS5 as themselves, FS6..FS10 by their CC */
    fun by(k: Int) = moved.filter { if (k >= 6) it.source == 8 && it.number == Holds.cc(k) else it.source == k + 2 }
    /** what expression pedal [k] sweeps */
    fun byPedal(k: Int) = moved.filter { it.source == k }
    /** the cells of the blocks expression pedal [k] turns on and off */
    fun toggledBy(k: Int) = toggled.filter { it.first == k }.map { it.second }
}

/** The knobs and the values of what is at a cell of [st]: a block, or the input, the output, the split or the mixer. */
internal fun valuesAt(st: UiState, catalog: Catalog, cell: Int): Pair<List<Catalog.Knob>, List<Mp>>? {
    fun of(model: Int, values: List<Mp>) = (catalog[model]?.knobs ?: emptyList()) to values
    return when (cell) {
        HxViewModel.endCell(HxViewModel.IN) -> of(INPUT_MODEL, st.input.take(3))
        HxViewModel.endCell(HxViewModel.OUT) -> of(OUTPUT_MODEL, st.output.take(2))
        Preset.SPLIT -> st.split?.let { of(it.model, it.values) }
        Preset.MERGE -> st.merge?.let { of(it.model, it.values) }
        else -> st.blocks.firstOrNull { it.cell == cell }?.let { catalog.knobs(it.model, it.kind, it.values) to it.values }
    }
}

/** Where a moved value is, in the reader's language: the input and the output have no model whose name to use. */
internal fun Moved.placeSaid(res: br.app.hxpad.platform.Resources): String = when (cell) {
    HxViewModel.endCell(HxViewModel.IN) -> res.getString(R.string.input); HxViewModel.endCell(HxViewModel.OUT) -> res.getString(R.string.output); else -> place
}

internal fun blockRefs(st: UiState, catalog: Catalog): Refs {
    val blocks = st.blocks.map { b -> catalog.named(b.model).let { BlockRef(b.cell, it?.name ?: "Block", it?.category.orEmpty()) } }
    return Refs(blocks, st.controllers.filter { !it.bypass && it.source in 1..8 }.map { c ->
        val block = st.blocks.firstOrNull { it.cell == c.cell }
        val knob = if (c.part == 1) block?.let { catalog[it.secondModel]?.knobs?.getOrNull(c.param) } else valuesAt(st, catalog, c.cell)?.first?.getOrNull(c.param)
        val lo = knob?.min ?: 0f
        val hi = knob?.max ?: 1f
        fun said(end: Mp) = when (end) { is Mp.F32 -> reading(knob, end.value, lo, hi).toString(); is Mp.Int -> knob?.label(end.value) ?: end.value.toString(); else -> "" }
        // a footswitch's own list names the value too, as the unit shows it: for one the catalog does not know
        val unit = st.switches.firstOrNull { it.kind == 2 && it.switch == c.source - 3 && it.cell == c.cell && it.param == c.param && it.part == c.part }?.label.orEmpty()
        Moved(c.source, c.number, c.cell, when (c.cell) { HxViewModel.endCell(HxViewModel.IN) -> "Input"; HxViewModel.endCell(HxViewModel.OUT) -> "Output"; Preset.SPLIT -> "Split"; Preset.MERGE -> "Mixer"; else -> blocks.firstOrNull { it.cell == c.cell }?.name.orEmpty() },
            knob?.name ?: unit.ifEmpty { "#${c.param + 1}" }, said(c.min), said(c.max))
    }, st.controllers.filter { it.bypass && it.source in 1..2 }.map { it.source to it.cell }.distinct())
}

/** Where what a footswitch panel changes goes: each is one of the writes the app already made, as `HxViewModel` has them. */
internal class FsActions(val setCommand: (slot: Int, type: Int, values: List<Int>) -> Unit, val setSetting: (id: Int, value: Mp) -> Unit, val setBypassCc: (cell: Int, cc: Int) -> Unit,
                         /** shows the block (or the split, the mixer…) at that cell in the editor, where what moves its values is chosen */ val show: ((cell: Int) -> Unit)? = null,
                         /** the same footswitch on the other screen: from the global settings to the preset's footswitches, and back */ val across: ((n: Int, held: Boolean) -> Unit)? = null)
