package br.app.hxpad.core

/*
 * Where each path comes in from and goes out to, read from the preset and written back to it. Only what can be said in those
 * words has a [Routes]: anything else is custom and is left as it is. Every field here was taken by a unit; the choices that
 * go by a pan (a side of an output, a side of a pair of jacks) were measured on the unit's own USB outputs on 27/12/2026 (HXtra
 * 3.80): the other side was silent. An instrument in the left of the pair alone reaches path B's right only through a mono block.
 */

/** The pair of jacks path A comes in from, by the number the preset keeps ([Preset.INPUTS]). */
enum class JackIn(val source: Int) { MAIN(1), RETURN(4), USB(6) }

/** A side of a stereo output, by the pan that gives it: 0 is all left, 1 all right, 0.5 the middle (the units of the Pan knob). */
enum class Side(val pan: Float) { BOTH(0.5f), LEFT(0f), RIGHT(1f) }

/** What path B listens to: what A does, the right side of A's pair (A keeps the left), or a Return of its own. */
enum class FromB { SAME, RIGHT_SIDE, RETURN_1, RETURN_2, RETURN_BOTH;
    /** the Return block that gives it, by the catalog's name */
    val symbol: String? get() = when (this) { RETURN_1 -> "HD2_ReturnMono1"; RETURN_2 -> "HD2_ReturnMono2"; RETURN_BOTH -> "HD2_ReturnStereo1_2"; else -> null }
}

/** Where path B goes: back into A at the mixer, to one side of the Main outputs apart from A, or out by the Send jacks. */
enum class ToB { MIXER, MAIN_LEFT, MAIN_RIGHT, SEND_BOTH, SEND_LEFT, SEND_RIGHT;
    val send: Side? get() = when (this) { SEND_BOTH -> Side.BOTH; SEND_LEFT -> Side.LEFT; SEND_RIGHT -> Side.RIGHT; else -> null }
    /** the side of the Main outputs that is path A's while B has the other one */
    val leftToA: Side? get() = when (this) { MAIN_LEFT -> Side.RIGHT; MAIN_RIGHT -> Side.LEFT; else -> null }
}

/** Both paths. [fromB] and [toB] are null while path B holds no block. With [toB] at the mixer, [toA] is where both go out. */
data class Routes(val fromA: JackIn, val toA: Side, val fromB: FromB? = null, val toB: ToB? = null) {
    /** These routes with B going elsewhere: A takes the side B leaves it, or has both again when B stops taking one. */
    fun goingTo(to: ToB): Routes = copy(toB = to, toA = to.leftToA ?: if (toB?.leftToA != null) Side.BOTH else toA)
}

/** Why a preset's routing is not one of these. */
enum class Custom { ROWS, OUTPUT, INPUT, PAN, ASSIGNED, SPLIT, MIXER, RETURN }

/** Why a choice cannot be made as the preset is. */
enum class Blocked {
    /** nothing on path B to route */
    NO_B,
    /** B holds one side of the Main outputs, so A has the other */
    SIDE_TAKEN,
    /** A has blocks past the mixer, which would take B's side too */
    AFTER_MIXER,
    /** A has blocks before the split, which would take B's side too */
    BEFORE_SPLIT,
    /** B starts with a Return block: the chain is where it is changed or taken out */
    HAS_RETURN,
    /** another block has that Return jack */
    JACK_USED,
    /** A listens to the Return jacks */
    A_ON_RETURN,
    /** no free cell before path B's first block */
    NO_ROOM,
    /** the preset holds as many blocks as it takes */
    FULL,
    /** by the unit's count there is no DSP left for the block to add ([Blocks.fits]) */
    NO_DSP,
}

/** The catalog's name of a model; what tells a Return from any other block. */
typealias SymbolOf = (Int) -> String?

private val JACKS = Regex("HD2_(Send|Return|FXLoop)(Mono|Stereo)(\\d)(?:_(\\d))?")

/**
 * The Send and Return jacks a model uses, by the catalog's name of it: "S1" the Send L, "R2" the Return R. An FX Loop has
 * both kinds. A unit refused a second Return on a jack another block had with -306, its "no DSP" (27/12/2026).
 */
fun jacks(symbol: String?): Set<String> {
    val m = JACKS.matchEntire(symbol ?: return emptySet()) ?: return emptySet()
    val (what, _, first, second) = m.destructured
    val numbers = listOf(first, second).filter { it.isNotEmpty() }
    val kinds = when (what) { "Send" -> listOf("S"); "Return" -> listOf("R"); else -> listOf("S", "R") }
    return kinds.flatMap { k -> numbers.map { k + it } }.toSet()
}

/** Whether a block of `model` at `cell` would use a jack that a block at another cell has. */
fun Preset.jackClash(cell: Int, model: Int, symbol: SymbolOf): Boolean {
    val wanted = jacks(symbol(model))
    return blocks.any { b -> b.cell != cell && jacks(symbol(b.model)).any { it in wanted } }
}

/** Split Y's place in the catalogs (`HD2_AppDSPFlowSplitY`): its values are Balance A, Balance B and its own off switch. */
private const val SPLIT_Y = 257
/** Where the knobs stand in the lists of values, by the catalogs' own order. */
private const val PAN_OUT = 0
private const val BALANCE_A = 0
private const val BALANCE_B = 1
private const val SPLIT_OFF = 2
private const val A_PAN = 1
private const val B_PAN = 3
private const val RETURN_MIX = 1
/** A Return at Mix 100% gives its jack in the place of what came down the path. */
private const val ALL_OF_IT = 1f

private fun pan(v: Mp?) = (v as? Mp.F32)?.value
private fun side(v: Mp?) = Side.entries.firstOrNull { it.pan == pan(v) }

private fun Preset.moved(cell: Int, param: Int) = controllers.any { !it.bypass && it.cell == cell && it.part == 0 && it.param == param }
private val Preset.onB get() = blocks.filter { it.row == 1 }.minByOrNull { it.cell }
/** The Return block path B starts with, and what it gives; [FromB.SAME] for one whose jacks an HX Stomp has not. */
private fun Preset.returnAt(symbol: SymbolOf): Pair<Preset.Block, FromB>? {
    val b = onB ?: return null
    val name = symbol(b.model)?.takeIf { it.startsWith("HD2_Return") } ?: return null
    return b to (FromB.entries.firstOrNull { it.symbol == name } ?: FromB.SAME)
}

/** Both paths as they are, or null when the preset routes them another way: [custom] says which. */
fun Preset.routes(symbol: SymbolOf): Routes? = read(symbol).first

fun Preset.custom(symbol: SymbolOf): Custom? = read(symbol).second

private fun Preset.read(symbol: SymbolOf): Pair<Routes?, Custom?> {
    fun not(why: Custom) = null to why
    if (rows != Preset.PARALLEL) return not(Custom.ROWS)
    if (outputSelect != 1) return not(Custom.OUTPUT)
    // the unit shows 0 as it shows 1, Main L/R (see Preset.INPUTS)
    val from = JackIn.entries.firstOrNull { it.source == inputSource.coerceAtLeast(1) } ?: return not(Custom.INPUT)
    if (moved(9, PAN_OUT)) return not(Custom.ASSIGNED)
    val out = side(endValues(9).getOrNull(PAN_OUT)) ?: return not(Custom.PAN)
    if (onB == null) return Routes(from, out) to null

    // ---- where B goes
    val to: ToB
    if (ownSend) {
        val s = side(sendValues.getOrNull(PAN_OUT)) ?: return not(Custom.PAN)
        to = ToB.entries.first { it.send == s }
    } else {
        // an output of its own that is not the Send is one this app knows nothing of
        val elsewhere = grid[Preset.MERGE].map?.get(20)?.map?.get(16)?.map?.get(6)?.long ?: 0L
        if (elsewhere != 0L) return not(Custom.OUTPUT)
        if (moved(Preset.MERGE, A_PAN) || moved(Preset.MERGE, B_PAN)) return not(Custom.ASSIGNED)
        val mixer = routing(Preset.MERGE)?.values ?: return not(Custom.MIXER)
        val a = pan(mixer.getOrNull(A_PAN)); val b = pan(mixer.getOrNull(B_PAN))
        to = when {
            a == Side.BOTH.pan && b == Side.BOTH.pan -> ToB.MIXER
            a == Side.RIGHT.pan && b == Side.LEFT.pan -> ToB.MAIN_LEFT
            a == Side.LEFT.pan && b == Side.RIGHT.pan -> ToB.MAIN_RIGHT
            else -> return not(Custom.PAN)
        }
        if (to != ToB.MIXER) {
            if (out != Side.BOTH) return not(Custom.PAN)
            // a block of A past the mixer takes what both paths left there
            if (blocks.any { it.row == 0 && it.cell >= routingPosition(Preset.MERGE) }) return not(Custom.MIXER)
        }
    }
    val toA = to.leftToA ?: out

    // ---- what B listens to
    val split = routing(Preset.SPLIT) ?: return not(Custom.SPLIT)
    // another kind of split gives B a part of the signal, or a band of it: none of these words
    if (split.model != SPLIT_Y || (split.values.getOrNull(SPLIT_OFF) as? Mp.Bool)?.value == true) return not(Custom.SPLIT)
    if (moved(Preset.SPLIT, BALANCE_A) || moved(Preset.SPLIT, BALANCE_B)) return not(Custom.ASSIGNED)
    val balanceA = pan(split.values.getOrNull(BALANCE_A)); val balanceB = pan(split.values.getOrNull(BALANCE_B))
    val own = returnAt(symbol)
    if (own != null) {
        val (block, which) = own
        if (which == FromB.SAME) return not(Custom.RETURN)       // Return 3 and 4: an HX Stomp has no such jack
        if (pan(block.values.getOrNull(RETURN_MIX)) != ALL_OF_IT || !block.on) return not(Custom.RETURN)
        if (controllers.any { it.cell == block.cell && (it.bypass || it.param == RETURN_MIX) }) return not(Custom.ASSIGNED)
        if (snapshots.indices.any { snapshots[it].valid && snapshotStates(it).getOrNull(block.cell) == false }) return not(Custom.ASSIGNED)
        if (balanceA != Side.BOTH.pan) return not(Custom.SPLIT)
        return Routes(from, toA, which, to) to null
    }
    val fromB = when {
        balanceA == Side.BOTH.pan && balanceB == Side.BOTH.pan -> FromB.SAME
        balanceA == Side.LEFT.pan && balanceB == Side.RIGHT.pan -> {
            // a block of A before the split would have both instruments in it
            if (blocks.any { it.row == 0 && it.cell < routingPosition(Preset.SPLIT) }) return not(Custom.SPLIT)
            FromB.RIGHT_SIDE
        }
        else -> return not(Custom.SPLIT)
    }
    return Routes(from, toA, fromB, to) to null
}

/** Where a Return of path B's own would go: the free cell of the second row just before its first block; null when there is none. */
fun Preset.returnCell(): Int? {
    val first = onB ?: return Preset.cell(1, 0)
    val column = first.cell - Preset.cell(1, 0) - 1
    // no block of the second row stands left of the split
    return if (column < 0 || column < routingPosition(Preset.SPLIT) - 1) null else Preset.cell(1, column)
}

/**
 * This preset once a Return block has been put at `cell`, the first of path B: all of it the Return (Mix 100%) and A with
 * the whole of its own input. When the block is what made path B ([madeB]) the split is a Y and the mixer's pans are in the
 * middle, as the catalogs' defaults have them.
 */
fun Preset.withOwnReturn(cell: Int, madeB: Boolean): Preset {
    val half = Mp.F32(Side.BOTH.pan)
    var p = withValue(1, cell - Preset.cell(1, 0), RETURN_MIX, Mp.F32(ALL_OF_IT))
    val split = p.routing(Preset.SPLIT)
    if (madeB) {
        if (split?.model != SPLIT_Y || split.values != listOf(half, half, Mp.Bool(false))) p = p.withSplit(SPLIT_Y, listOf(half, half, Mp.Bool(false)))
        p = p.withPans(half, half)
    } else if (split != null && split.model == SPLIT_Y) p = p.withSplit(SPLIT_Y, split.values.toMutableList().also { it[BALANCE_A] = half })
    return p
}

/**
 * This preset with its split a Y for two lines: both take the whole input, or with `twoInstruments` A the left side of it
 * and B the right, the split then before A's first block. It says nothing of how they go out. It is written together with the
 * first block of path B: nothing is known of a unit taking a split's flags over an empty second row ([Preset.withRowClosed]).
 */
fun Preset.withTwoLines(twoInstruments: Boolean): Preset {
    val values = listOf(Mp.F32(if (twoInstruments) Side.LEFT.pan else Side.BOTH.pan), Mp.F32(if (twoInstruments) Side.RIGHT.pan else Side.BOTH.pan), Mp.Bool(false))
    val split = routing(Preset.SPLIT) ?: return this
    var p = if (split.model == SPLIT_Y && split.values == values) this else withSplit(SPLIT_Y, values)
    if (twoInstruments && p.blocks.any { it.row == 0 && it.cell < p.routingPosition(Preset.SPLIT) }) p = p.withRoutingPosition(Preset.SPLIT, FIRST)
    if (twoInstruments) p = p.splitPlaced()
    return p
}

/** The split's first place, before the first cell of the row. */
private const val FIRST = 1
/**
 * This preset with its split at the start when it has no place yet (0). Line 6's 3.80.0 says 0 of a path B made block by block,
 * and with the first whole write puts the split itself just before B's first block, past A's (measured, 27/12/2026).
 */
private fun Preset.splitPlaced() = if (routingPosition(Preset.SPLIT) == 0) withRoutingPosition(Preset.SPLIT, FIRST) else this

private fun Preset.withPans(a: Mp, b: Mp): Preset {
    val mixer = routing(Preset.MERGE) ?: return this
    if (mixer.values.getOrNull(A_PAN) == a && mixer.values.getOrNull(B_PAN) == b) return this
    return withRouting(Preset.MERGE, mixer.model, mixer.values.toMutableList().also { it[A_PAN] = a; it[B_PAN] = b })
}

private fun Preset.withOutPan(side: Side): Preset =
    if (side(endValues(9).getOrNull(PAN_OUT)) == side) this else withEndValues(9, endValues(9).toMutableList().also { it[PAN_OUT] = Mp.F32(side.pan) })

/** Only the fields of what is not as `r` says; a Return of B's own is not put here (see [withOwnReturn]). */
private fun Preset.written(now: Routes, r: Routes): Preset {
    var p = this
    if (r.fromA != now.fromA) p = p.withInputSource(r.fromA.source)
    val to = r.toB
    if (to != null && to != now.toB) {
        val send = to.send
        if (send != null) {
            p = p.withOwnSend(true)
            if (side(p.sendValues.getOrNull(PAN_OUT)) != send) p = p.withSendValues(p.sendValues.toMutableList().also { it[PAN_OUT] = Mp.F32(send.pan) })
        } else {
            p = p.withOwnSend(false)
            val a = to.leftToA ?: Side.BOTH
            val b = when (to) { ToB.MAIN_LEFT -> Side.LEFT; ToB.MAIN_RIGHT -> Side.RIGHT; else -> Side.BOTH }
            p = p.withPans(Mp.F32(a.pan), Mp.F32(b.pan))
        }
    }
    if (r.toA != now.toA && to?.leftToA == null) p = p.withOutPan(r.toA)
    // B leaving a side of the Main for another place: A's side was the mixer's doing, and the output stays in the middle
    if (to != null && to.leftToA != null && to != now.toB) p = p.withOutPan(Side.BOTH)
    if (r.fromB != now.fromB && (r.fromB == FromB.SAME || r.fromB == FromB.RIGHT_SIDE)) {
        val split = p.routing(Preset.SPLIT) ?: return p
        val two = r.fromB == FromB.RIGHT_SIDE
        p = p.withSplit(split.model, split.values.toMutableList().also {
            it[BALANCE_A] = Mp.F32(if (two) Side.LEFT.pan else Side.BOTH.pan); it[BALANCE_B] = Mp.F32(if (two) Side.RIGHT.pan else Side.BOTH.pan) })
        if (two) p = p.splitPlaced()
    }
    return p
}

/**
 * This preset routed as `r` says, the same one when it already is. What cannot be said of it ([blocked]), and a custom
 * preset, is refused: nothing is written that would not read back as asked.
 */
fun Preset.withRoutes(r: Routes, symbol: SymbolOf): Preset {
    val now = routes(symbol) ?: throw ProtocolException("the preset's routing is its own")
    if (now == r) return this
    if ((now.toB == null) != (r.toB == null)) throw ProtocolException("path B is not as it was")
    val out = written(now, r)
    if (out.routes(symbol) != r) throw ProtocolException("this preset cannot be routed that way")
    return out
}

/**
 * Why the choice that leads to `r` cannot be made; null when it can. `maxBlocks` is how many blocks the preset takes, and
 * matters for a Return of B's own, which is a block to add.
 */
fun Preset.blocked(r: Routes, symbol: SymbolOf, maxBlocks: Int = 8): Blocked? {
    val now = routes(symbol) ?: return null
    if (now == r) return null
    if (now.toB?.leftToA != null && r.toB == now.toB && r.toA != now.toA) return Blocked.SIDE_TAKEN
    val wanted = r.fromB?.symbol
    if (r.fromA == JackIn.RETURN && r.fromA != now.fromA && blocks.any { b -> jacks(symbol(b.model)).any { it.startsWith("R") } }) return Blocked.JACK_USED
    if (r.fromB != now.fromB && now.fromB?.symbol != null) return Blocked.HAS_RETURN
    if (r.fromB != now.fromB && wanted != null) {
        if (now.fromA == JackIn.RETURN) return Blocked.A_ON_RETURN
        if (blocks.any { b -> jacks(symbol(b.model)).any { it in jacks(wanted) } }) return Blocked.JACK_USED
        if (blocks.size >= maxBlocks) return Blocked.FULL
        return if (returnCell() == null) Blocked.NO_ROOM else null
    }
    if (now.toB == null) return if (r.toB != null || r.fromB != null) Blocked.NO_B else null
    if (written(now, r).routes(symbol) == r) return null
    return if (r.toB?.leftToA != null && r.toB != now.toB) Blocked.AFTER_MIXER else Blocked.BEFORE_SPLIT
}
