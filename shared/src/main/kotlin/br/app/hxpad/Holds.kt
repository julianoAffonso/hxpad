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
    /** the unit has hold functions at all, and takes a change of them from the app */
    val known get() = (1..5).any { hold(it) != null }
    val writable get() = known && st.writesOwnSettings

    /** The footswitches that, held, act as footswitch [k]. */
    fun holders(k: Int) = (1..5).filter { hold(it) == "FS$k" }
    /** The cells of the blocks footswitch [k] turns on and off in this preset: by its CC for FS6..FS10, as a footswitch for FS1..FS5. */
    fun cells(k: Int): List<Int> = if (k >= 6) st.controllers.filter { it.bypass && it.source == 8 && it.number == cc(k) }.map { it.cell }
        else st.switches.filter { it.kind == 1 && it.switch == k - 1 }.map { it.cell }
    /** The cells whose values footswitch [k], one of FS6..FS10, steps in this preset, by its CC. */
    fun values(k: Int): List<Int> = if (k < 6) emptyList() else st.controllers.filter { !it.bypass && it.source == 8 && it.number == cc(k) }.map { it.cell }
    /** The footswitch (1..5) that, held, presses MIDI CC [number] in every preset that listens to it, or null. */
    fun heldBy(number: Int): Int? = (1..5).firstOrNull { n -> (now(n) as? Through)?.let { it.stomp && it.via >= 6 && cc(it.via) == number } == true }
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

internal fun blockRefs(st: UiState, catalog: Catalog) = st.blocks.map { b -> catalog.named(b.model).let { BlockRef(b.cell, it?.name ?: "Block", it?.category.orEmpty()) } }

/** Where what a footswitch panel changes goes: each is one of the writes the app already made, as `HxViewModel` has them. */
internal class FsActions(val setCommand: (slot: Int, type: Int, values: List<Int>) -> Unit, val setSetting: (id: Int, value: Mp) -> Unit, val setBypassCc: (cell: Int, cc: Int) -> Unit)
