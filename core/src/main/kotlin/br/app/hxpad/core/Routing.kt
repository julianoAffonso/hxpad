package br.app.hxpad.core

/*
 * Where each path comes in from and goes out to, read from the preset and written back to it. Only what can be said in those
 * words has a [Wiring]: anything else is custom and is left as it is. Every field here was taken by a unit. What is heard was
 * measured on the unit's own USB outputs on 27/12/2026 (HXtra 3.80), sound sent in by USB 5 or 6 alone or by both:
 *
 * - a side of an output, of the split Y's balances and of the mixer's pans: the other side was silent;
 * - a stereo path keeps its sound on the side it came in: in by the left and out by the right was silent, and a Gain (mono) in
 *   the path takes it across;
 * - on one path a Pan (stereo) at an end, a Gain (mono) after it: only that side comes in;
 * - a Send at the end with Dry Thru at -120 dB: the Main silent, that Send alone; the unit does not keep the Send as path A's
 *   own output (its select goes back to 1), so this is the way for A;
 * - path A by such a Send with path B by the Main: each where it was sent.
 *
 * Then eight routings as [route] itself makes them, on HXtra 3.80 and on Line 6's 3.80.0, the same on both: one Pan before a split
 * for both paths, through a Y and through a crossover; path A by the Send with B by one side of the Main, and the other way
 * round; one side into a mono Send; both paths crossed; a compressor that is mono by its name taking a path across. One side in
 * and both out through stereo blocks alone sounded on that side only: hence the Gain (mono) there too.
 *
 * On HXtra 1.3, 30/12/2026, USB 5 or 6 in, the edit buffer of an empty preset:
 *
 * - A/B at 0.5 keeps each side where it came in; its balance at 0.0 sends to A alone, at 1.0 to B alone;
 * - Dynamic at -15 dB: a weak signal (0.01) went to A alone, a strong one to both, B the louder;
 * - an amp as the mono block (A30 Fawn Brt): one side in, both out, and across (in by 6, out by the left).
 *
 * Not measured: these three on Line 6's firmware, a Return as a source, the Main and the Send at once.
 */

/** The pair of jacks path A comes in from, by the number the preset keeps ([Preset.INPUTS]). */
enum class JackIn(val source: Int) { MAIN(1), RETURN(4), USB(6) }

/** A side of a stereo output, by the pan that gives it: 0 is all left, 1 all right, 0.5 the middle (the units of the Pan knob). */
enum class Side(val pan: Float) { BOTH(0.5f), LEFT(0f), RIGHT(1f) }

/** What path B listens to: what A does, the right side of A's pair (A keeps the left), or a Return of its own. */
enum class FromB { SAME, RIGHT_SIDE, RETURN_1, RETURN_2, RETURN_BOTH;
    /** the Return block that gives it, by the catalog's name */
    val symbol: String? get() = when (this) { RETURN_1 -> "HD2_ReturnMono1"; RETURN_2 -> "HD2_ReturnMono2"; RETURN_BOTH -> "HD2_ReturnStereo1_2"; else -> null }
    /** the side of the Return jacks it is; null for what is no Return */
    val side: Side? get() = when (this) { RETURN_1 -> Side.LEFT; RETURN_2 -> Side.RIGHT; RETURN_BOTH -> Side.BOTH; else -> null }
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

/** The jacks a path goes out by. */
enum class JackOut { MAIN, SEND }
data class LineIn(val jack: JackIn, val side: Side = Side.BOTH)
data class LineOut(val jack: JackOut, val side: Side = Side.BOTH,
                   /** the Send jacks this path plays too, on its way to the Main: a Send at its end that lets it all through. Read and written only where [Models.mainAndSend] says so: trials on a unit disagree (27/12/2026) */
                   val also: Side? = null)
data class Line(val from: LineIn, val to: LineOut) {
    /** in by one side and out by the other: only a mono block takes the sound there */
    val crosses: Boolean get() = from.side != Side.BOTH && to.side != Side.BOTH && from.side != to.side
    /** in by one side and out by both: stereo blocks alone leave the other side silent */
    val spreads: Boolean get() = from.side != Side.BOTH && to.side == Side.BOTH
}

/**
 * How the split shares what comes in. [SIDES]: a Y, each path given the whole of the jacks or a side of them. The others give a
 * path a part of the sound, which no side tells: A/B, by frequency, by how hard one plays, and [OWN], a Y set in some other
 * way (a balance between the middle and a side or moved by something, the split off, a side taken with blocks of A before it).
 * They are read and left as they are while other things are chosen; a side for each path, or a Return of B's own, puts a Y there. No routing here puts one of the others.
 */
enum class Parting(val model: Int) { SIDES(257), AB(256), CROSSOVER(258), DYNAMIC(563), OWN(-1) }

/**
 * Where each path comes in and goes out, side by side of each pair of jacks. [b] is null while path B holds no block. Both listen
 * to the same pair of jacks, but for a Return of path B's own ([ownReturn]), which is a block at its start.
 */
data class Wiring(val a: Line, val b: Line? = null, val ownReturn: Boolean = false, val split: Parting = Parting.SIDES) {
    fun line(second: Boolean): Line? = if (second) b else a

    /** Another pair of jacks for one path. A's is B's too, unless B has a Return of its own; for B any but A's is a Return of its own. */
    fun inBy(second: Boolean, jack: JackIn): Wiring = when {
        !second -> copy(a = a.copy(from = a.from.copy(jack = jack)), b = if (ownReturn) b else b?.copy(from = b.from.copy(jack = jack)))
        b == null || jack == b.from.jack -> this
        else -> copy(b = b.copy(from = LineIn(jack)), ownReturn = jack == JackIn.RETURN && jack != a.from.jack, split = Parting.SIDES)
    }
    fun inSide(second: Boolean, side: Side): Wiring = (if (second) copy(b = b?.copy(from = b.from.copy(side = side))) else copy(a = a.copy(from = a.from.copy(side = side)))).copy(split = if (second && ownReturn) split else Parting.SIDES)
    /** Other jacks for one path, a side or both: what the window's rows of jacks do. A's pair is B's too while B has no Return of its own. */
    fun into(second: Boolean, from: LineIn): Wiring = when {
        second && b == null -> this
        second && from.jack == JackIn.RETURN && a.from.jack != JackIn.RETURN -> returnFor(from.side)
        second -> copy(b = b!!.copy(from = from), ownReturn = false, split = Parting.SIDES)
        ownReturn || b == null -> copy(a = a.copy(from = from))
        else -> copy(a = a.copy(from = from), b = b.copy(from = b.from.copy(jack = from.jack)), split = if (from.side == b.from.side) split else Parting.SIDES)
    }
    /** The same for all that is one signal, the split as it is. */
    fun intoBoth(from: LineIn): Wiring = copy(a = a.copy(from = from), b = if (ownReturn) b else b?.copy(from = from))

    /** Path A the left side of the jacks and B the right: one instrument in each. */
    val oneInEach: Wiring? get() = b?.let { copy(a = a.copy(from = a.from.copy(side = Side.LEFT)), b = it.copy(from = LineIn(a.from.jack, Side.RIGHT)), ownReturn = false, split = Parting.SIDES) }
    /** The same sound in both, by a Y: the side of the input stays when it is the same for both. */
    val sameInBoth: Wiring? get() = b?.let { val side = if (ownReturn || a.from.side == it.from.side) a.from.side else Side.BOTH
        copy(a = a.copy(from = a.from.copy(side = side)), b = it.copy(from = LineIn(a.from.jack, side)), ownReturn = false, split = Parting.SIDES) }
    /** Path B by a Return of its own, A the whole of its jacks if it had but a side of them for B's sake. With no path B, the Return makes it. */
    fun returnFor(side: Side): Wiring = copy(b = Line(LineIn(JackIn.RETURN, side), b?.to ?: a.to.takeIf { it.jack == JackOut.MAIN } ?: LineOut(JackOut.MAIN)),
        a = if (b != null && !ownReturn && a.from.side != b.from.side) a.copy(from = a.from.copy(side = Side.BOTH)) else a, ownReturn = true, split = if (ownReturn) split else Parting.SIDES)

    /** What the routes amount to: never kept anywhere, only read from them. */
    val shape: Shape get() {
        val b = b ?: return Shape.ONE
        val twoIn = ownReturn || a.from != b.from; val twoOut = a.to != b.to
        return if (twoIn) if (twoOut) Shape.APART else Shape.TWO_IN else if (twoOut) Shape.TWO_OUT else Shape.JOINED
    }
    /** These paths in that shape: the ends that fit it stay, the others get the plainest that do. Null for what takes a path B, or takes it away. */
    fun shaped(to: Shape): Wiring? {
        if (to == shape) return this
        if (b == null || to == Shape.ONE) return null
        val twoIn = shape == Shape.TWO_IN || shape == Shape.APART; val twoOut = shape == Shape.TWO_OUT || shape == Shape.APART
        val into = if (to == Shape.TWO_IN || to == Shape.APART) (if (twoIn) this else oneInEach) else if (twoIn) sameInBoth else this
        return if (to == Shape.TWO_OUT || to == Shape.APART) (if (twoOut) into else into?.going(ToB.MAIN_RIGHT)) else if (twoOut) into?.going(ToB.MIXER) else into
    }

    /** One side of the jacks for all that listens to them, the split as it is: a Pan at the very start does it. */
    fun inBoth(side: Side): Wiring = copy(a = a.copy(from = a.from.copy(side = side)), b = if (ownReturn) b else b?.copy(from = b.from.copy(side = side)))
    fun out(second: Boolean, to: LineOut): Wiring = if (second) copy(b = b?.copy(to = to)) else copy(a = a.copy(to = to))

    /** Path B's end chosen by the one-tap words of the split's and the mixer's panels, and A's with it; null with no path B. */
    fun going(to: ToB): Wiring? {
        val b = b ?: return null
        val apart = b.to.jack == JackOut.MAIN && a.to.jack == JackOut.MAIN && a.to.side != b.to.side
        // a side A has only because B has the other is not kept when B leaves it
        val side = if (apart || a.to.jack == JackOut.SEND) Side.BOTH else a.to.side
        val (toA, toB) = when (to) {
            ToB.MIXER -> LineOut(JackOut.MAIN, side) to LineOut(JackOut.MAIN, side)
            ToB.MAIN_LEFT -> LineOut(JackOut.MAIN, Side.RIGHT) to LineOut(JackOut.MAIN, Side.LEFT)
            ToB.MAIN_RIGHT -> LineOut(JackOut.MAIN, Side.LEFT) to LineOut(JackOut.MAIN, Side.RIGHT)
            else -> LineOut(JackOut.MAIN, side) to LineOut(JackOut.SEND, to.send!!)
        }
        return copy(a = a.copy(to = toA), b = b.copy(to = toB))
    }

    /** The same in the words of [Routes], or null where those have none. */
    val routes: Routes? get() {
        if (a.to.jack == JackOut.SEND || split != Parting.SIDES) return null
        val b = b ?: return if (a.from.side == Side.BOTH) Routes(a.from.jack, a.to.side) else null
        val from = when {
            ownReturn && a.from.side == Side.BOTH -> FromB.entries.first { it.side == b.from.side }
            ownReturn -> return null
            a.from.side == Side.BOTH && b.from.side == Side.BOTH -> FromB.SAME
            a.from.side == Side.LEFT && b.from.side == Side.RIGHT -> FromB.RIGHT_SIDE
            else -> return null
        }
        val to = when {
            b.to.jack == JackOut.SEND -> ToB.entries.first { it.send == b.to.side }
            a.to.side == b.to.side -> ToB.MIXER
            a.to.side == Side.RIGHT && b.to.side == Side.LEFT -> ToB.MAIN_LEFT
            a.to.side == Side.LEFT && b.to.side == Side.RIGHT -> ToB.MAIN_RIGHT
            else -> return null
        }
        return Routes(a.from.jack, a.to.side, from, to)
    }
}

/** These routes said path by path. */
val Routes.wiring: Wiring get() {
    val two = fromB == FromB.RIGHT_SIDE
    val a = Line(LineIn(fromA, if (two) Side.LEFT else Side.BOTH), LineOut(JackOut.MAIN, toA))
    if (fromB == null || toB == null) return Wiring(a)
    val own = fromB.side
    val out = toB.send?.let { LineOut(JackOut.SEND, it) }
        ?: LineOut(JackOut.MAIN, when (toB) { ToB.MAIN_LEFT -> Side.LEFT; ToB.MAIN_RIGHT -> Side.RIGHT; else -> toA })
    return Wiring(a, Line(if (own != null) LineIn(JackIn.RETURN, own) else LineIn(fromA, if (two) Side.RIGHT else Side.BOTH), out), own != null)
}

/** The five shapes two paths make: one line; one split and joined again; one in and two out; two in and one out; two apart from end to end. */
enum class Shape { ONE, JOINED, TWO_OUT, TWO_IN, APART }

/** Why a preset's routing is not one of these. */
enum class Custom { ROWS, OUTPUT, INPUT, PAN, ASSIGNED, SPLIT, MIXER, RETURN }

/** Why a choice cannot be made as the preset is. */
enum class Blocked {
    /** nothing on path B to route */
    NO_B,
    /** both paths listen to one pair of jacks: only a Return may be path B's own */
    SAME_INPUT,
    /** A has blocks past the mixer, which would take what is B's too */
    AFTER_MIXER,
    /** A has blocks before the split, which would take what is B's too */
    BEFORE_SPLIT,
    /** the other path goes out by the Send already: both there was not measured */
    SEND_TAKEN,
    /** a Return, a Send or a Pan the choice would take out is not as this app puts it: the chain is where it is changed or taken out */
    NOT_OURS,
    /** the Main and the Send at once: not measured yet, and not offered */
    NOT_MEASURED,
    /** another block has that Return jack */
    JACK_USED,
    /** another block has that Send jack */
    SEND_USED,
    /** A listens to the Return jacks */
    A_ON_RETURN,
    /** no free cell in the path, with its blocks moved up */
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

/** The places a unit has for impulse responses in one preset, whatever DSP is left (HX Stomp, HXtra 1.3 on 3.80, 28/12/2026). */
const val IR_PLACES = 2

/**
 * How many of [IR_PLACES] a model takes, by the catalog's name of it: an IR of 1024 one, one of 2048 or a dual one both, and
 * each of the newer cabs one, so that two in a block take both. A classic cab takes none. Tried in 33 combinations on a unit;
 * the one too many is answered with -306, its "no DSP", with DSP to spare.
 */
fun irPlaces(symbol: String?): Int = when {
    symbol == null -> 0
    symbol.startsWith("HD2_ImpulseResponse2048") || symbol.startsWith("HD2_ImpulseResponse1024Dual") -> 2
    symbol.startsWith("HD2_ImpulseResponse1024") || symbol.startsWith("HD2_CabMicIr_") -> 1
    else -> 0
}

/** Whether a block of `model`, with `second` for its cab, at `cell` would need more places for IRs than the other blocks leave. */
fun Preset.irClash(cell: Int, model: Int, second: Int, symbol: SymbolOf): Boolean {
    fun both(a: Int, b: Int) = irPlaces(symbol(a)) + (if (b >= 0) irPlaces(symbol(b)) else 0)
    val wanted = both(model, second)
    return wanted > 0 && wanted + blocks.filter { it.cell != cell }.sumOf { both(it.model, it.secondModel) } > IR_PLACES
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

/** The blocks this app puts to route by, by the catalogs' names: each measured on a unit (see the head of this file). */
private const val PAN = "HD2_VolPanPanStereo"
private const val GAIN_MONO = "HD2_VolPanGainMono"
/** What a mono block takes from a sound that is on one side alone, as it halves the sum of the two: 6 dB (heard on a unit, 27/12/2026: -28 dB with stereo blocks, -34 after a mono Gain at 0). The Gain put here gives it back, to the hundredth
 * (20 log 2 = 6.02): a value no knob is turned to, so a Gain that says it is known for this app's, and one a player set to 6 dB is not. */
private const val GAIN_BACK = 6.02f
private val SENDS = mapOf("HD2_SendStereo1_2" to Side.BOTH, "HD2_SendMono1" to Side.LEFT, "HD2_SendMono2" to Side.RIGHT)
/** A Send's own level, then what goes on down the path: at the bottom of its knob nothing does. */
private const val SEND_LEVEL = 0
private const val DRY_THRU = 1
private const val NO_DRY = -120f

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

/** On now and in every snapshot, with nothing assigned to it: what it does to the sound no footswitch, pedal or snapshot changes. */
private fun Preset.steady(b: Preset.Block) = b.on && b.secondModel < 0 && controllers.none { it.cell == b.cell } && switches.none { it.cell == b.cell && it.kind in 1..2 } &&
    snapshots.indices.none { it != snapshot && snapshots[it].valid && snapshotStates(it).getOrNull(b.cell) == false }

/** The Send block path A ends at: nothing goes on past it, and nothing comes in after it. Before the mixer, when B joins there. */
private fun Preset.sendOfA(symbol: SymbolOf): Preset.Block? {
    val row = blocks.filter { it.row == 0 }.sortedBy { it.cell }
    val at = row.indexOfLast { symbol(it.model) in SENDS && pan(it.values.getOrNull(DRY_THRU)) == NO_DRY && steady(it) }
    if (at < 0 || row.drop(at + 1).any { b -> jacks(symbol(b.model)).any { it.startsWith("R") } }) return null
    return row[at].takeIf { onB == null || ownSend || it.cell < routingPosition(Preset.MERGE) }
}

/** The Send at a path's end that lets everything through: the path plays that Send and goes on to the Main. */
private fun Preset.sendAlso(row: Int, symbol: SymbolOf): Preset.Block? = blocks.filter { it.row == row && (row == 1 || onB == null || ownSend || it.cell < routingPosition(Preset.MERGE)) }.maxByOrNull { it.cell }
    ?.takeIf { symbol(it.model) in SENDS && it.values == listOf(Mp.F32(0f), Mp.F32(0f)) && steady(it) }

/** The Pan block at one end that path A starts with: only that side comes in. Past the split, which would give it to B too. */
private fun Preset.panOfA(symbol: SymbolOf): Preset.Block? = blocks.filter { it.row == 0 }.minByOrNull { it.cell }?.takeIf {
    endPan(it, symbol) && (onB == null || it.cell >= routingPosition(Preset.SPLIT)) }

/** The same Pan before the split. */
private fun Preset.sharedPan(symbol: SymbolOf): Preset.Block? = blocks.filter { it.row == 0 }.minByOrNull { it.cell }?.takeIf {
    onB != null && it.cell < routingPosition(Preset.SPLIT) && endPan(it, symbol) }
/** The first block of path A when it is a fixed Pan at an end or in the middle: a side of the input is its value, whoever put it there. */
private fun Preset.firstPan(symbol: SymbolOf): Preset.Block? = blocks.filter { it.row == 0 }.minByOrNull { it.cell }?.takeIf { symbol(it.model) == PAN && side(it.values.firstOrNull()) != null && steady(it) }
private fun Preset.endPan(b: Preset.Block, symbol: SymbolOf) = symbol(b.model) == PAN && side(b.values.firstOrNull()).let { s -> s != null && s != Side.BOTH } && steady(b)

/** The Gain (mono) at [GAIN_BACK] a path starts with, after the Pan where there is one: what takes the sound across. */
private fun Preset.gainOf(row: Int, symbol: SymbolOf): Preset.Block? {
    val pan = if (row == 0) panOfA(symbol) else null
    val from = if (row == 0 && onB != null) routingPosition(Preset.SPLIT) else 0
    return blocks.filter { it.row == row && it.cell != pan?.cell && it.cell >= from }.minByOrNull { it.cell }?.takeIf { symbol(it.model) == GAIN_MONO && it.values == listOf(Mp.F32(GAIN_BACK)) && steady(it) }
}

private val MONO = Regex("HD2_.*Mono")
/** Whether a path has a block that is mono by its own name and always on; only a Gain (mono) was measured. An amp's name does not say. */
private fun Preset.hasMono(row: Int, symbol: SymbolOf) = blocks.any { b ->
    (b.row == row || b.row == 0 && b.cell < routingPosition(Preset.SPLIT)) && symbol(b.model).let { it != null && MONO.matches(it) && jacks(it).isEmpty() && !it.contains("Looper") } && steady(b) }

/** Both paths as they are, or null when the preset routes them another way: [custom] says which. */
fun Preset.wiring(symbol: SymbolOf, /** see [Models.mainAndSend] */ mainAndSend: Boolean = false): Wiring? {
    val w = read(symbol).first ?: return null
    if (!mainAndSend) return w
    fun Line.also(row: Int) = sendAlso(row, symbol)?.takeIf { to.jack == JackOut.MAIN }?.let { copy(to = to.copy(also = SENDS.getValue(symbol(it.model)!!))) } ?: this
    return w.copy(a = w.a.also(0), b = w.b?.also(1))
}
private fun Preset.wiring(m: Models) = wiring(m.symbol, m.mainAndSend)

/** The same in the words of [Routes]; null also where those say too little. */
fun Preset.routes(symbol: SymbolOf): Routes? = wiring(symbol)?.routes

fun Preset.custom(symbol: SymbolOf): Custom? = read(symbol).second

private fun Preset.read(symbol: SymbolOf): Pair<Wiring?, Custom?> {
    fun not(why: Custom) = null to why
    if (rows != Preset.PARALLEL) return not(Custom.ROWS)
    if (outputSelect != 1) return not(Custom.OUTPUT)
    // the unit shows 0 as it shows 1, Main L/R (see Preset.INPUTS)
    val from = JackIn.entries.firstOrNull { it.source == inputSource.coerceAtLeast(1) } ?: return not(Custom.INPUT)
    if (moved(9, PAN_OUT)) return not(Custom.ASSIGNED)
    val out = side(endValues(9).getOrNull(PAN_OUT)) ?: return not(Custom.PAN)
    val send = sendOfA(symbol)?.let { LineOut(JackOut.SEND, SENDS.getValue(symbol(it.model)!!)) }
    val pan = panOfA(symbol)?.let { side(it.values[0]) }
    if (onB == null) return Wiring(Line(LineIn(from, pan ?: Side.BOTH), send ?: LineOut(JackOut.MAIN, out))) to null

    // ---- where both go
    val toA: LineOut
    val toB: LineOut
    if (ownSend) {
        toA = send ?: LineOut(JackOut.MAIN, out)
        toB = LineOut(JackOut.SEND, side(sendValues.getOrNull(PAN_OUT)) ?: return not(Custom.PAN))
    } else {
        // an output of its own that is not the Send is one this app knows nothing of
        val elsewhere = grid[Preset.MERGE].map?.get(20)?.map?.get(16)?.map?.get(6)?.long ?: 0L
        if (elsewhere != 0L) return not(Custom.OUTPUT)
        if (moved(Preset.MERGE, A_PAN) || moved(Preset.MERGE, B_PAN)) return not(Custom.ASSIGNED)
        val mixer = routing(Preset.MERGE)?.values ?: return not(Custom.MIXER)
        val a = side(mixer.getOrNull(A_PAN)) ?: return not(Custom.PAN); val b = side(mixer.getOrNull(B_PAN)) ?: return not(Custom.PAN)
        if (a != Side.BOTH || b != Side.BOTH) {
            // both to one side is the output's pan to do
            if (out != Side.BOTH || a == b) return not(Custom.PAN)
            // a block of A past the mixer takes what both paths left there
            if (pastMixer) return not(Custom.MIXER)
        }
        toA = send ?: LineOut(JackOut.MAIN, if (a == Side.BOTH) out else a)
        toB = LineOut(JackOut.MAIN, if (b == Side.BOTH) out else b)
    }

    // ---- what both listen to
    val split = routing(Preset.SPLIT) ?: return not(Custom.SPLIT)
    val balances = listOf(BALANCE_A, BALANCE_B).map { side(split.values.getOrNull(it)) }
    val own = returnAt(symbol)
    val takesSide = balances[0] != Side.BOTH || own == null && balances[1] != Side.BOTH
    val kind = Parting.entries.firstOrNull { it.model == split.model } ?: return not(Custom.SPLIT)
    val parting = if (kind != Parting.SIDES) kind else if ((split.values.getOrNull(SPLIT_OFF) as? Mp.Bool)?.value == true || balances[0] == null || own == null && balances[1] == null ||
        moved(Preset.SPLIT, BALANCE_A) || moved(Preset.SPLIT, BALANCE_B) || takesSide && beforeSplit || pan != null && balances[0] != Side.BOTH) Parting.OWN else Parting.SIDES      // a block of A before the split has both sides in it
    // a Pan at an end before the split gives that side to both
    val all = sharedPan(symbol)?.let { side(it.values[0]) } ?: Side.BOTH
    fun of(balance: Side?) = if (parting != Parting.SIDES || balance == null || balance == Side.BOTH) all else balance
    val inA = LineIn(from, pan ?: of(balances[0]))
    if (own != null) {
        val (block, which) = own
        if (which == FromB.SAME) return not(Custom.RETURN)       // Return 3 and 4: an HX Stomp has no such jack
        if (pan(block.values.getOrNull(RETURN_MIX)) != ALL_OF_IT || !block.on) return not(Custom.RETURN)
        if (controllers.any { it.cell == block.cell && (it.bypass || it.param == RETURN_MIX) }) return not(Custom.ASSIGNED)
        if (snapshots.indices.any { snapshots[it].valid && snapshotStates(it).getOrNull(block.cell) == false }) return not(Custom.ASSIGNED)
        return Wiring(Line(inA, toA), Line(LineIn(JackIn.RETURN, which.side!!), toB), true, parting) to null
    }
    return Wiring(Line(inA, toA), Line(LineIn(from, of(balances[1])), toB), split = parting) to null
}

private val Preset.pastMixer get() = blocks.any { it.row == 0 && it.cell >= routingPosition(Preset.MERGE) }
/** Whether a side of the jacks can only be both lines' together: another kind of split, or blocks of A before it, which have both sides in them. */
fun Preset.sideForAll(w: Wiring) = w.b != null && (w.split != Parting.SIDES || beforeSplit)
private val Preset.beforeSplit get() = blocks.any { it.row == 0 && it.cell < routingPosition(Preset.SPLIT) }

/** What a path is heard as while it comes in by one side alone, where that is certain: an amp's name, say, does not tell. */
enum class Heard {
    /** by one side in and by the other out, with nothing mono in it: nothing */
    NOTHING,
    /** by both sides out, with nothing mono in it: only on the side it came in by */
    ONE_SIDE,
}

/** Every block a sound of this path goes through is a stereo one by its name: only then is it certain that it keeps to its side. */
private fun Preset.allStereo(row: Int, symbol: SymbolOf, but: Collection<Int> = emptySet()) = blocks.filter { it.cell !in but }.filter { it.row == row || it.row == 0 && it.cell < routingPosition(Preset.SPLIT) }.all { STEREO.matches(symbol(it.model).orEmpty()) }
private val STEREO = Regex("HD2_.*Stereo(1_2|3_4)?")

/** [Heard] for one path (B: [second]), or null when it is heard where it goes. */
fun Preset.heard(w: Wiring, second: Boolean, symbol: SymbolOf): Heard? {
    val l = w.line(second) ?: return null
    if (second && w.ownReturn || l.from.side == Side.BOTH || !allStereo(if (second) 1 else 0, symbol)) return null
    return if (l.crosses) Heard.NOTHING else if (l.to.side == Side.BOTH) Heard.ONE_SIDE else null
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
 *
 * One side of the input chosen while there was one line, a Pan at its start, is both lines' while the split can stand after it.
 */
fun Preset.withTwoLines(twoInstruments: Boolean, symbol: SymbolOf = { null }): Preset {
    val values = listOf(Mp.F32(if (twoInstruments) Side.LEFT.pan else Side.BOTH.pan), Mp.F32(if (twoInstruments) Side.RIGHT.pan else Side.BOTH.pan), Mp.Bool(false))
    val split = routing(Preset.SPLIT) ?: return this
    var p = if (split.model == SPLIT_Y && split.values == values) this else withSplit(SPLIT_Y, values)
    if (twoInstruments && p.blocks.any { it.row == 0 && it.cell < p.routingPosition(Preset.SPLIT) }) p = p.withRoutingPosition(Preset.SPLIT, FIRST)
    if (twoInstruments) p = p.splitPlaced()
    else blocks.filter { it.row == 0 }.minByOrNull { it.cell }?.takeIf { endPan(it, symbol) && p.routingPosition(Preset.SPLIT) <= it.cell && blocks.filter { b -> b.row == 1 }.minOfOrNull { b -> b.cell - 10 }.let { b -> b != null && b > it.cell } }
        ?.let { p = p.withRoutingPosition(Preset.SPLIT, it.cell + 1) }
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

// ---- a choice, and the blocks it takes

/**
 * What a choice has to know beyond the preset: the models by name, and what the unit has room for. [certain] is false while the
 * preset has snapshots its document does not tell of (HXtra's 4 to 9): no block is then taken out as this app's own.
 */
class Models(val symbol: SymbolOf, val id: (String) -> Int?, /** a model's values as the unit makes the block */ val start: (Int) -> List<Mp>?,
             /** in hundredths of a per cent of the DSP */ val cost: (String) -> Int = { 0 },
             val maxBlocks: Int = 8, val dsp: Int = 0, val dspLimit: Int = Int.MAX_VALUE, val certain: Boolean = true,
             /** the cells of the Pans and of the Gains (mono) this app put here since the preset came: a Pan at an end may as well be the player's, which is turned and never taken out, and so may a Gain on a path that goes out by both sides */ val ours: Set<Int> = emptySet(),
             /** the Main and the Send at once for one path ([LineOut.also]); off until it is measured */ val mainAndSend: Boolean = false)

/** What a block is put for: a path's output by the Send, one side of a single path's input, a path that crosses sides, a Return of B's own. */
enum class Why { SEND, SIDE, CROSS, RETURN }
data class Put(val cell: Int, val symbol: String, val why: Why, val values: Map<Int, Mp>,
               /** a Pan that was there already, turned to another side */ val turned: Boolean = false)

/** What a choice does to the blocks, in this order: some taken out, some moved to a free cell, some put. */
class Plan(val out: List<Int> = emptyList(), val moves: List<Pair<Int, Int>> = emptyList(), val put: List<Put> = emptyList(),
           /** what the split gives each path; null: it stays as it is */ internal val balances: Pair<Side, Side>? = null, /** the split and the mixer before these columns; null: where they are */ internal val between: Pair<Int, Int>? = null)

/** Of the Pans and Gains this app put ([Models.ours]), those that are there after a choice, by their cells now. */
fun Plan.ours(was: Set<Int>): Set<Int> = (was - out.toSet()).map { c -> moves.firstOrNull { it.first == c }?.second ?: c }.toSet() + put.filter { (it.why == Why.SIDE || it.why == Why.CROSS) && !it.turned }.map { it.cell }

/** The cells of the blocks that are there for the routing, as this app puts them, and what for: only those are taken out by a choice. */
fun Preset.routingBlocks(w: Wiring, models: Models): Map<Int, Why> = buildMap {
    sendOfA(models.symbol)?.takeIf { pan(it.values.getOrNull(SEND_LEVEL)) == 0f }?.let { put(it.cell, Why.SEND) }
    firstPan(models.symbol)?.takeIf { it.cell in models.ours }?.let { put(it.cell, Why.SIDE) }
    for (second in listOf(false, true)) if (w.crosses(second) || w.spreads(second)) gainOf(if (second) 1 else 0, models.symbol)?.takeIf { w.crosses(second) || it.cell in models.ours }?.let { put(it.cell, Why.CROSS) }
    if (w.ownReturn) onB?.takeIf { steady(it) && same(it.values, models.start(it.model)?.toMutableList()?.also { v -> if (v.size > RETURN_MIX) v[RETURN_MIX] = Mp.F32(ALL_OF_IT) }) }?.let { put(it.cell, Why.RETURN) }
}
private fun same(a: List<Mp>, b: List<Mp>?) = b != null && a.size == b.size && a.zip(b).all { (x, y) -> if (x is Mp.Int && y is Mp.Int) x.value == y.value else x == y }

private fun Wiring.crosses(second: Boolean) = !(second && ownReturn) && line(second)?.crosses == true
private fun Wiring.spreads(second: Boolean) = !(second && ownReturn) && line(second)?.spreads == true

private class No(val why: Blocked) : Exception() { override fun fillInStackTrace(): Throwable = this }

/** Why the choice that leads to `to` cannot be made; null when it can, or when the preset's routing is its own. */
fun Preset.blocked(to: Wiring, models: Models): Blocked? {
    val now = wiring(models) ?: return null
    return if (now == to) null else try { planned(now, to, models); null } catch (e: No) { e.why }
}

/** What the choice that leads to `to` does to the blocks; null when it cannot be made. */
fun Preset.plan(to: Wiring, models: Models): Plan? {
    val now = wiring(models) ?: return null
    return if (now == to) Plan() else try { planned(now, to, models) } catch (e: No) { null }
}

/** What a line that goes out by both sides may do without: with no place, block or DSP for its Gain it sounds on one side, which the screen says ([Heard.ONE_SIDE]). */
private val SPARED = setOf(Blocked.NO_ROOM, Blocked.FULL, Blocked.NO_DSP)
private val SPREADS = listOf(setOf(0, 1), setOf(0), setOf(1), emptySet())

/** The plan with a Gain for as many of the lines that spread as fit. */
private fun Preset.planned(now: Wiring, to: Wiring, models: Models, whole: Boolean = false): Plan {
    for (rows in SPREADS) try { return planned(now, to, models, whole, rows) } catch (e: No) { if (rows.isEmpty() || e.why !in SPARED) throw e }
    error("never")
}

private fun Preset.planned(now: Wiring, to: Wiring, models: Models, whole: Boolean, spread: Set<Int>): Plan {
    val symbol = models.symbol
    val b = to.b
    val makesB = now.b == null && b != null
    if (now.b != null && b == null || makesB && !to.ownReturn) throw No(Blocked.NO_B)
    if (b != null && b.from.jack != if (to.ownReturn) JackIn.RETURN else to.a.from.jack) throw No(Blocked.SAME_INPUT)
    val mine = routingBlocks(now, models)
    // B back from the Send comes to the mixer where that was, with A's blocks past it or not
    val merge = if (ownSend && b?.to?.jack == JackOut.MAIN) withOwnSend(false).routingPosition(Preset.MERGE) else routingPosition(Preset.MERGE)
    val past = blocks.any { it.row == 0 && it.cell >= merge }
    fun mine(why: Why): Int = mine.entries.firstOrNull { it.value == why && models.certain }?.key ?: throw No(Blocked.NOT_OURS)

    val out = ArrayList<Int>()
    /** a model in the place of another, in the cell of that one */
    val swap = HashMap<Int, Put>()
    fun left() = blocks.filter { it.cell !in out }
    fun free(name: String, but: Int?, used: Blocked) { if (left().any { o -> o.cell != but && jacks(symbol(o.model)).any { it in jacks(name) } }) throw No(used) }

    // ---- the Return of B's own
    val returns = if (to.ownReturn) FromB.entries.first { it.side == b!!.from.side }.symbol!! else null
    var putReturn = false
    if (now.ownReturn && !to.ownReturn) {
        val cell = mine(Why.RETURN)
        // what is left has to be a path B still
        if (blocks.count { it.row == 1 } == 1) throw No(Blocked.NOT_OURS)
        out += cell
    } else if (to.ownReturn) {
        if (to.a.from.jack == JackIn.RETURN && now != to && (!now.ownReturn || now.a.from.jack != JackIn.RETURN)) throw No(if (now.ownReturn) Blocked.JACK_USED else Blocked.A_ON_RETURN)
        if (now.ownReturn && now.b!!.from != b!!.from) {
            val cell = mine(Why.RETURN); free(returns!!, cell, Blocked.JACK_USED)
            swap[cell] = Put(cell, returns, Why.RETURN, mapOf(RETURN_MIX to Mp.F32(ALL_OF_IT)))
        } else if (!now.ownReturn) { free(returns!!, null, Blocked.JACK_USED); putReturn = true }
    }
    if (to.a.from.jack == JackIn.RETURN && now.a.from.jack != JackIn.RETURN && left().any { o -> jacks(symbol(o.model)).any { it.startsWith("R") } }) throw No(Blocked.JACK_USED)

    // ---- a side of the input: a Pan at the start for one path or for all that comes in, the split's balances for each of two
    var putPan = false; var before = false
    var balances: Pair<Side, Side>? = null
    val first = firstPan(symbol)
    if (to.split != now.split && to.split != Parting.SIDES) throw No(Blocked.NOT_OURS)      // only the split's own panel puts another kind there
    /** the first Pan turned to a side; one this app put goes when no side is asked of it, any other goes to the middle */
    fun turned(side: Side) { if (first != null) { if (side == Side.BOTH && first.cell in models.ours && models.certain) out += first.cell else if (side(first.values[0]) != side) swap[first.cell] = panFor(first.cell, side).copy(turned = true) } }
    val sides = to.a.from.side != now.a.from.side || b != null && !to.ownReturn && !makesB && !now.ownReturn && b.from.side != now.b!!.from.side
    if (b == null || makesB) { if (sides) { if (first != null) turned(to.a.from.side) else putPan = true } }
    // a side for each line where this app's Pan is all that stands before the split: the Pan goes, the split does it
    else if (sideForAll(to) && !(to.split == Parting.SIDES && !to.ownReturn && to.a.from.side != b.from.side && first != null && first.cell in models.ours && models.certain &&
            blocks.none { it.row == 0 && it.cell < routingPosition(Preset.SPLIT) && it.cell != first.cell })) {
        val side = to.a.from.side
        if (sides || to.ownReturn != now.ownReturn || to.split != now.split) {
            if (!to.ownReturn && b.from.side != side) throw No(Blocked.BEFORE_SPLIT)
            // a Pan of A's alone, past the split, is no help to both
            if (first == null || first.cell >= routingPosition(Preset.SPLIT) && !to.ownReturn) { turned(Side.BOTH); if (side != Side.BOTH) { putPan = true; before = true } }
            else turned(side)
        }
        if (to.split == Parting.SIDES && (to.split != now.split || to.ownReturn != now.ownReturn || !to.ownReturn && sides && now.a.from.side != Side.BOTH && !beforeSplit)) balances = Side.BOTH to Side.BOTH
    } else if (sides || to.ownReturn != now.ownReturn || to.split != now.split) {
        val pan = panOfA(symbol) ?: sharedPan(symbol)
        // the player's own Pan at the start of A says A's side; one of this app's gives way to the split
        val byPan = pan != null && (pan.cell !in models.ours || !models.certain)
        if (pan != null && to.a.from.side != now.a.from.side) { if (byPan) turned(to.a.from.side) else out += pan.cell }
        val kept = pan != null && to.a.from.side == now.a.from.side
        balances = (if (byPan || kept) Side.BOTH else to.a.from.side) to (if (to.ownReturn) Side.BOTH else b.from.side)
    }

    // ---- the Send at A's end, and one on the way to the Main at either's
    val lasts = arrayOfNulls<Put>(2)
    fun sendFor(side: Side, dry: Float) = Put(0, SENDS.entries.first { it.value == side }.key, Why.SEND, mapOf(DRY_THRU to Mp.F32(dry)))
    for (row in 0..1) {
        val had = now.line(row == 1)?.to?.also; val asked = to.line(row == 1)?.to?.also
        if (had == asked) continue
        if (!models.mainAndSend) throw No(Blocked.NOT_MEASURED)
        val cell = if (had != null) sendAlso(row, symbol)!!.cell else null
        if (asked == null) { out += cell!!; continue }
        if (b != null && row == 0 && past) throw No(Blocked.AFTER_MIXER)
        val put = sendFor(asked, 0f); free(put.symbol, cell, Blocked.SEND_USED)
        if (cell != null) swap[cell] = put.copy(cell = cell) else lasts[row] = put
    }
    val send = sendOfA(symbol)
    if (to.a.to != now.a.to && (to.a.to.jack == JackOut.SEND || now.a.to.jack == JackOut.SEND)) {
        if (to.a.to.jack == JackOut.SEND) {
            val name = SENDS.entries.first { it.value == to.a.to.side }.key
            if (b?.to?.jack == JackOut.SEND) throw No(Blocked.SEND_TAKEN)
            if (b != null && past) throw No(Blocked.AFTER_MIXER)
            if (send == null) lasts[0] = sendFor(to.a.to.side, NO_DRY) else mine(Why.SEND).let { swap[it] = sendFor(to.a.to.side, NO_DRY).copy(cell = it) }
            free(name, send?.cell, Blocked.SEND_USED)
        } else out += mine(Why.SEND)
    }
    if (b != null && !makesB && b.to != now.b!!.to && b.to.jack == JackOut.SEND && to.a.to.jack == JackOut.SEND) throw No(Blocked.SEND_TAKEN)
    if (b != null && b.to.jack == JackOut.MAIN && to.a.to != b.to && past) throw No(Blocked.AFTER_MIXER)

    // ---- a path that crosses sides, where nothing mono takes it there
    val gains = ArrayList<Int>()
    for (second in listOf(false, true)) {
        val row = if (second) 1 else 0
        val crosses = to.crosses(second)
        val spreads = to.spreads(second)
        if ((now.crosses(second) || now.spreads(second)) && !crosses && !spreads && models.certain) routingBlocks(now, models).filterValues { it == Why.CROSS }.keys.firstOrNull { (it > 10) == second }?.let { out += it }
        // a crossing that was there is the player's until the path is chosen anew
        if (!whole && to.line(second) == now.line(second)) continue
        if (crosses && !hasMono(row, symbol) || spreads && row in spread && allStereo(row, symbol, out + swap.keys)) gains += row
    }

    // ---- a cell for each of them, the paths' own blocks moved where they are in the way
    val parted = blocks.any { it.row == 1 }
    val cells = left().associateTo(HashMap()) { it.cell to it.cell }
    val put = ArrayList<Put>()
    var split = maxOf(routingPosition(Preset.SPLIT), FIRST)
    /** the blocks of a row that stand in the columns `of`, moved within `lo` to `hi`, as little as makes `room` free just before the first of them and `end` after the last; gives the first and the last column of theirs */
    fun shift(row: Int, lo: Int, hi: Int, of: IntRange, room: Int, end: Int): Pair<Int, Int> {
        val has = cells.entries.filter { it.key / 10 == row && it.key % 10 in of }.sortedBy { it.value }
        if (has.size + room + end > hi - lo + 1) throw No(Blocked.NO_ROOM)
        val at = has.map { it.value % 10 }.toMutableList()
        var min = lo + room
        for (i in at.indices) { at[i] = maxOf(at[i], min); min = at[i] + 1 }
        var max = hi - end
        for (i in at.indices.reversed()) { at[i] = minOf(at[i], max); max = at[i] - 1 }
        has.forEachIndexed { i, e -> cells[e.key] = row * 10 + at[i] }
        return (at.firstOrNull() ?: (lo + room)) to (at.lastOrNull() ?: (lo + room - 1))
    }
    if (before) {
        val was = split
        // one column more before the split, where all of them are taken, with both lines moved up
        if (left().count { it.row == 0 && it.cell < was } + 1 > was - 1) { split++; shift(0, split, merge - 1, was..merge - 1, 0, 0); shift(1, split, merge - 1, was..merge - 1, 0, 0) }
        put += panFor(shift(0, FIRST, split - 1, FIRST until was, 1, 0).first - 1, to.a.from.side)
    }
    for (row in 0..1) {
        val ahead = buildList {
            if (row == 0 && putPan && !before) add(panFor(0, to.a.from.side))
            if (row == 1 && putReturn) add(Put(0, returns!!, Why.RETURN, mapOf(RETURN_MIX to Mp.F32(ALL_OF_IT))))
            if (row in gains) add(Put(0, GAIN_MONO, Why.CROSS, mapOf(0 to Mp.F32(GAIN_BACK))))
        }
        val last = lasts[row]
        if (ahead.isEmpty() && last == null) continue
        // past the Pan this path starts with, if it stays; the columns of the blocks themselves are from before the split went up
        val pan = first?.takeIf { row == 0 && it.cell !in out && (!parted || it.cell >= routingPosition(Preset.SPLIT)) }
        val lo = maxOf(if (parted) split else FIRST, pan?.let { cells.getValue(it.cell) + 1 } ?: 0)
        val from = maxOf(if (parted) maxOf(routingPosition(Preset.SPLIT), FIRST) else FIRST, pan?.let { it.cell + 1 } ?: 0)
        val (a, z) = shift(row, lo, if (parted) merge - 1 else 8, from..(if (parted) merge - 1 else 8), ahead.size, if (last == null) 0 else 1)
        ahead.forEachIndexed { i, p -> put += p.copy(cell = row * 10 + a - ahead.size + i) }
        last?.let { put += it.copy(cell = row * 10 + z + 1) }
    }
    val moves = ArrayList<Pair<Int, Int>>()
    val waiting = cells.entries.filter { it.key != it.value }.map { it.key to it.value }.toMutableList()
    // each when its cell is free
    val taken = cells.keys.toMutableSet()
    while (waiting.isNotEmpty()) { val m = waiting.first { it.second !in taken }; waiting -= m; taken -= m.first; taken += m.second; moves += m }
    val turned = swap.values.map { it.copy(cell = cells.getValue(it.cell)) to it.cell }
    if (left().size + put.size > models.maxBlocks) throw No(Blocked.FULL)
    fun cost(cells: Collection<Int>) = blocks.filter { it.cell in cells }.sumOf { models.cost(symbol(it.model).orEmpty()) }
    // a Pan that is only turned costs nothing more
    val adds = put.sumOf { models.cost(it.symbol) } + turned.filter { it.first.why != Why.SIDE }.sumOf { models.cost(it.first.symbol) }
    if (adds > 0 && !Blocks.fits(models.dsp, adds, models.dspLimit, cost(out) + cost(turned.filter { it.first.why != Why.SIDE }.map { it.second }))) throw No(Blocked.NO_DSP)
    return Plan(out, moves, put + turned.map { it.first }, balances, if (parted && moves.isNotEmpty() || before) split to routingPosition(Preset.MERGE) else null)
}

private fun panFor(cell: Int, side: Side) = Put(cell, PAN, Why.SIDE, mapOf(0 to Mp.F32(side.pan)))

/** Only the fields of what is not as `to` says; the blocks it takes are there already. */
private fun Preset.written(now: Wiring, to: Wiring, plan: Plan): Preset {
    var p = this
    if (to.a.from.jack != now.a.from.jack) p = p.withInputSource(to.a.from.jack.source)
    val b = to.b ?: return if (to.a.to != now.a.to && to.a.to.jack == JackOut.MAIN) p.withOutPan(to.a.to.side) else p
    if (b.to.jack == JackOut.SEND) {
        if (b.to != now.b?.to) {
            p = p.withOwnSend(true)
            if (side(p.sendValues.getOrNull(PAN_OUT)) != b.to.side) p = p.withSendValues(p.sendValues.toMutableList().also { it[PAN_OUT] = Mp.F32(b.to.side.pan) })
        }
        // what the mixer's pan gave A alone is the output's to do now
        if (to.a.to.jack == JackOut.MAIN && side(p.endValues(9).getOrNull(PAN_OUT)) != to.a.to.side) p = p.withOutPan(to.a.to.side)
    } else if (b.to != now.b?.to || to.a.to != now.a.to) {
        p = p.withOwnSend(false)
        // A out by its Send leaves nothing for the mixer: what comes out of it is B's
        val a = if (to.a.to.jack == JackOut.SEND) b.to.side else to.a.to.side
        val one = a == b.to.side
        p = p.withPans(Mp.F32((if (one) Side.BOTH else a).pan), Mp.F32((if (one) Side.BOTH else b.to.side).pan)).withOutPan(if (one) a else Side.BOTH)
    }
    plan.balances?.let { (a, other) ->
        val split = p.routing(Preset.SPLIT) ?: return p
        // another split's values, and what moved them, are not a Y's
        if (to.split != now.split) p = p.withoutAssignments(Preset.SPLIT)
        p = p.withSplit(SPLIT_Y, listOf(Mp.F32(a.pan), Mp.F32(other.pan)) + if (to.split == now.split) split.values.drop(SPLIT_OFF) else listOf(Mp.Bool(false)))
        if (a != Side.BOTH || other != Side.BOTH) p = p.splitPlaced()
    }
    // a block moved in the lower row may have taken the split or the mixer along
    plan.between?.let { (split, merge) -> if (p.routingPosition(Preset.SPLIT) != split && !(split == FIRST && p.routingPosition(Preset.SPLIT) == 0)) p = p.withRoutingPosition(Preset.SPLIT, split)
        if (!p.ownSend && p.routingPosition(Preset.MERGE) != merge) p = p.withRoutingPosition(Preset.MERGE, merge) }
    return p
}

/** The edit buffer routed as `to` says cannot be: [why] tells it, and nothing was sent. */
class BlockedException(val why: Blocked) : ProtocolException("this preset cannot be routed that way: $why")

/**
 * The unit's edit buffer routed as `to` says, with the blocks that takes: put, moved and taken out here, the rest in one write.
 * Nothing is sent for a choice that cannot be made, and one the unit does not take to its end leaves the preset as it was.
 * What it did to the blocks is given back. `whole`: a line that is as asked already gets the mono block it lacks too.
 */
fun Session.route(to: Wiring, models: Models, whole: Boolean = false): Plan {
    val before = preset()
    val now = before.wiring(models) ?: throw ProtocolException("the preset's routing is its own")
    if (now == to && !whole) return Plan()
    val plan = try { before.planned(now, to, models, whole) } catch (e: No) { throw BlockedException(e.why) }
    var p = plan.out.fold(before) { q, cell -> q.withoutAssignments(cell).withoutBlock(cell) }
    val makesB = now.b == null && to.b != null
    fun done(q: Preset): Preset {
        val r = if (makesB) q.withOwnReturn(q.blocks.first { it.row == 1 }.cell, true) else q.written(now, to, plan)
        if (r.wiring(models) != to) throw ProtocolException("this preset cannot be routed that way: $now to $to gave ${r.wiring(models.symbol) ?: r.custom(models.symbol)}")
        return r
    }
    if (now == to && plan.put.isEmpty()) return Plan()
    if (plan.moves.isEmpty() && plan.put.isEmpty()) { write(done(p)); return plan }
    val fresh = HashSet<Int>()
    try {
        // first what goes: its place, its jack and its DSP may be what the next needs
        if (plan.out.isNotEmpty()) write(p)
        for ((from, cell) in plan.moves) move(from, cell)
        for (n in plan.put) {
            val was = preset()
            val model = models.id(n.symbol) ?: throw ProtocolException("no ${n.symbol} here")
            if (was.blocks.none { it.cell == n.cell && it.model == model }) { setModel(n.cell, model); fresh += n.cell }
        }
        p = preset()
        for (n in plan.put) {
            for ((i, v) in n.values) p = p.withValue(if (n.cell > 10) 1 else 0, (n.cell - 1) % 10, i, v)
            if (n.cell !in fresh) continue
            p = p.withoutAssignments(n.cell)      // a Pan comes with a pedal and a footswitch of its own
            // a cell keeps what another block there was in each snapshot
            for (s in p.snapshots.indices) if (p.snapshots[s].valid && p.snapshotStates(s).getOrNull(n.cell) == false) p = p.withSnapshotState(s, n.cell, true)
        }
        write(done(p))
    } catch (e: Exception) { runCatching { write(before) }; throw e }
    onInLater(fresh)
    return plan
}
