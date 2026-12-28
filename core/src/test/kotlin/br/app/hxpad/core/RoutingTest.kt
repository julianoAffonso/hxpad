package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {
    /** the stock catalog's numbers of the blocks a test names */
    private val names = mapOf(232 to "HD2_ReturnMono1", 233 to "HD2_ReturnMono2", 236 to "HD2_ReturnStereo1_2", 141 to "HD2_FXLoopMono1",
        250 to "HD2_SendMono1", 251 to "HD2_SendMono2", 254 to "HD2_SendStereo1_2", 260 to "HD2_VolPanGainMono", 262 to "HD2_VolPanGainStereo", 263 to "HD2_VolPanPanStereo")
    /** their values as a unit makes them, by the stock catalog's defaults */
    private val made = mapOf(232 to listOf(0f, 0.5f), 233 to listOf(0f, 0.5f), 236 to listOf(0f, 0.5f), 250 to listOf(0f, 0f), 251 to listOf(0f, 0f), 254 to listOf(0f, 0f), 260 to listOf(0f), 262 to listOf(0f), 263 to listOf(0.5f))
        .mapValues { (_, v) -> v.map { Mp.F32(it) as Mp } }
    private fun models(maxBlocks: Int = 8, dsp: Int = 0, limit: Int = 10000, certain: Boolean = true, ours: Set<Int> = ((1..8) + (11..18)).toSet()) =
        Models({ names[it] }, { n -> names.entries.firstOrNull { it.value == n }?.key }, { made[it] }, { 100 }, maxBlocks, dsp, limit, certain, ours)
    private val symbol: SymbolOf = { names[it] }
    private val half = Mp.F32(0.5f)

    /** The sample with a Y split at the start and the mixer's pans in the middle: both paths join, on every output. */
    private fun plain(p: Preset = FakeUnit.sample()): Preset {
        val mixer = p.routing(Preset.MERGE)!!
        return p.withSplit(257, listOf(half, half, Mp.Bool(false)))
            .withRouting(Preset.MERGE, mixer.model, mixer.values.toMutableList().also { it[1] = half; it[3] = half })
            .withRoutingPosition(Preset.SPLIT, 1).withEndValues(9, listOf(half, p.endValues(9)[1])).withInputSource(1)
    }
    /** as a unit keeps them once written: it numbers the controllers without gaps and says the snapshot that plays; nothing else may differ */
    private fun same(a: Preset, b: Preset) = assertArrayEquals(taken(a), taken(b))
    private fun taken(p: Preset): ByteArray = FakeUnit().let { u -> u.buffer = p; Session(u, 3000, 1).write(p); u.buffer.encode() }

    /** the sample's models that are mono by their names: two compressors and a pitch */
    private val sampleMono = setOf(119, 476)
    private val sampleNames = mapOf(231 to "HD2_PreampVintagePre", 119 to "HD2_CompressorDeluxeCompMono", 455 to "HD2_MM4AnalogChorus", 492 to "HD2_ReverbGanymedeStereo", 476 to "HD2_CompressorKinkyCompMono", 573 to "L6SPB_PolyPitch")
    /** what the choice of an output leaves: every block and its values, the split, the mixer's levels, the output's, the assignments */
    private fun keeps(was: Preset, now: Preset) {
        assertEquals(was.blocks, now.blocks); assertEquals(was.routing(Preset.SPLIT), now.routing(Preset.SPLIT)); assertEquals(was.routingPosition(Preset.SPLIT), now.routingPosition(Preset.SPLIT))
        fun levels(p: Preset) = p.routing(Preset.MERGE)!!.values.filterIndexed { i, _ -> i != 1 && i != 3 }
        assertEquals(levels(was), levels(now)); assertEquals(was.endValues(9)[1], now.endValues(9)[1])
        assertEquals(was.controllers, now.controllers); assertEquals(was.switches, now.switches)
    }

    /** a player's own preset, the repository's sample: a Pan and a Send before a crossover at 120 Hz, the highs on the Main L, the lows on the Main R, B's level on a pedal */
    @Test fun `with a crossover the ends are read and chosen, and nothing else is touched`() {
        val p = FakeUnit.sample(); val name: SymbolOf = { sampleNames[it] ?: names[it] }
        val m = models(maxBlocks = p.blocks.size).let { Models(name, it.id, it.start, it.cost, it.maxBlocks) }      // no room for one more, and no Pan of this app's
        val w = Wiring(at(Side.RIGHT, Side.LEFT), at(Side.RIGHT, Side.RIGHT), split = Parting.CROSSOVER)
        assertEquals(w, p.wiring(name)); assertNull(p.routes(name)); assertNull(p.custom(name))
        assertEquals(emptyMap<Int, Why>(), p.routingBlocks(w, m)); assertNull(p.heard(w, false, name)); assertNull(p.heard(w, true, name))
        val unit = FakeUnit().also { it.buffer = p }
        assertEquals("the right alone comes in, by the player's Pan", emptySet<String>(), unit.heard(true, false, sampleMono) - setOf("Send R"))
        assertEquals(setOf("Main L", "Main R", "Send R"), unit.heard(false, true, sampleMono))
        val main = setOf("Main L", "Main R", "Send R")
        for ((to, ends) in listOf(ToB.MIXER to main, ToB.MAIN_LEFT to main, ToB.SEND_BOTH to main + "Send L", ToB.SEND_LEFT to main + "Send L", ToB.MAIN_RIGHT to main)) {
            val c = unit.buffer.wiring(name)!!.going(to)!!
            assertNull("$to", unit.buffer.blocked(c, m))
            assertTrue("no block for it", unit.buffer.plan(c, m)!!.put.isEmpty())
            unit.route(c, m); keeps(p, unit.buffer); assertEquals(c, unit.buffer.wiring(name)); assertEquals("$to", ends, unit.heard(true, true, sampleMono))
        }
        assertEquals(p.routing(Preset.MERGE), unit.buffer.routing(Preset.MERGE)); assertEquals(p.endValues(9), unit.buffer.endValues(9))
        // one side for one path alone has the blocks before the split in its way
        assertEquals(Blocked.BEFORE_SPLIT, p.blocked(w.inSide(true, Side.LEFT), m))
        // the other instrument: the player's own Pan is turned and stays, and the Send for the tuner is let be
        for ((side, pan) in listOf(Side.LEFT to 0f, Side.BOTH to 0.5f, Side.RIGHT to 1f)) {
            val c = unit.buffer.wiring(name)!!.inBoth(side); unit.route(c, m); assertEquals(c, unit.buffer.wiring(name))
            assertEquals(p.withValue(0, 0, 0, Mp.F32(pan)).blocks, unit.buffer.blocks); keeps(unit.buffer, p.withValue(0, 0, 0, Mp.F32(pan)))
            assertEquals(if (side == Side.RIGHT) emptySet<String>() else main, unit.heard(true, false, sampleMono))
        }
        keeps(p, unit.buffer); assertEquals(w, unit.buffer.wiring(name))
    }

    @Test fun `one side for both lines is a Pan before any split, put, turned and taken out again`() {
        for (at in listOf(listOf(1, 11) to 1, listOf(1, 2, 13) to 2, listOf(2, 3, 13) to 3, listOf(1, 2, 3, 4, 5, 6, 7, 15) to 3)) for (kind in listOf(Parting.CROSSOVER, Parting.AB, Parting.DYNAMIC)) {
            val u = stereo(*at.first.toIntArray()).also { it.maxBlocks = 16 }; val values = when (kind) { Parting.CROSSOVER -> listOf(Mp.F32(120f), Mp.Bool(false), Mp.Bool(false)); Parting.AB -> listOf(half, Mp.Bool(false)); else -> listOf(Mp.F32(-15f), half, half, Mp.Bool(false), Mp.Bool(false)) }
            u.buffer = u.buffer.withRoutingPosition(Preset.SPLIT, at.second).withSplit(kind.model, values)
            val was = u.buffer; val ahead = was.blocks.count { it.row == 0 && it.cell < at.second }
            for (side in listOf(Side.RIGHT, Side.LEFT, Side.BOTH)) {
                val c = u.buffer.wiring(symbol)!!.inBoth(side); u.route(c, models(16)); assertEquals(c, u.buffer.wiring(symbol))
                assertEquals(values, u.buffer.routing(Preset.SPLIT)!!.values); assertEquals(kind, c.split)
                val split = u.buffer.routingPosition(Preset.SPLIT)
                assertEquals("those before it stay before it", ahead + if (side == Side.BOTH) 0 else 1, u.buffer.blocks.count { it.row == 0 && it.cell < split })
                assertTrue(u.buffer.blocks.filter { it.row == 1 }.all { it.cell - 10 >= split })
                assertEquals(if (side == Side.RIGHT) emptySet<String>() else setOf("Main L"), u.heard(true, false) - "Main R"); assertEquals(if (side == Side.LEFT) emptySet<String>() else setOf("Main R"), u.heard(false, true) - "Main L")
            }
            assertEquals(was.blocks.size, u.buffer.blocks.size)
        }
        val full = stereo(*((1..8) + listOf(11)).toIntArray()).also { it.buffer = it.buffer.withSplit(258, listOf(Mp.F32(120f), Mp.Bool(false), Mp.Bool(false))) }.buffer
        assertEquals(Blocked.NO_ROOM, full.blocked(full.wiring(symbol)!!.inBoth(Side.LEFT), models(16)))
    }

    @Test fun `no choice puts another kind of split than the Y`() {
        val u = stereo(1, 12); val w = u.buffer.wiring(symbol)!!
        for (kind in Parting.entries - Parting.SIDES) assertEquals(Blocked.NOT_OURS, u.buffer.blocked(w.copy(split = kind), models()))
    }

    @Test fun `a Pan nobody here put is turned to the middle and stays, and is turned again`() {
        val u = stereo(2); Session(u, 3000, 1).setModel(1, 263); u.buffer = u.buffer.withoutAssignments(1).withValue(0, 0, 0, Mp.F32(1f))
        val m = models(maxBlocks = 2, ours = emptySet())      // no room for a Gain: the Pan is what is looked at
        assertEquals(Side.RIGHT, u.buffer.wiring(symbol)!!.a.from.side); assertTrue(u.buffer.routingBlocks(u.buffer.wiring(symbol)!!, m).isEmpty())
        for (side in listOf(Side.BOTH, Side.LEFT)) { u.route(u.buffer.wiring(symbol)!!.inSide(false, side), m); assertEquals(listOf(263 to Mp.F32(side.pan), 262 to Mp.F32(0f)), u.buffer.blocks.map { it.model to it.values[0] }) }
    }

    @Test fun `one instrument in each line and one side for both undo each other`() {
        val u = stereo(2); u.route(u.buffer.wiring(symbol)!!.inSide(false, Side.RIGHT)); Session(u, 3000, 1).setModel(12, 262); u.buffer = u.buffer.withTwoLines(false, symbol)
        // as the app does with the first block of path B: what the new line lacks comes too
        Session(u, 3000, 1).let { s -> s.route(s.preset().wiring(symbol)!!, models(), whole = true) }; assertEquals(listOf(263, 260, 262, 260, 262), u.buffer.blocks.sortedBy { it.cell }.map { it.model })
        // the Pan put for one side goes, and the split gives each line its own; both go out by both sides
        val main = setOf("Main L", "Main R")
        u.route(u.buffer.wiring(symbol)!!.oneInEach!!); assertEquals(listOf(260, 262, 260, 262), u.buffer.blocks.sortedBy { it.cell }.map { it.model })
        assertEquals(main, u.heard(true, false)); assertEquals(main, u.heard(false, true))
        u.route(u.buffer.wiring(symbol)!!.inBoth(Side.RIGHT)); assertEquals(emptySet<String>(), u.heard(true, false)); assertEquals(setOf("Main L", "Main R"), u.heard(false, true)); assertEquals("a Gain on each line, by the split alone", listOf(260, 262, 260, 262), u.buffer.blocks.sortedBy { it.cell }.map { it.model })
        u.route(u.buffer.wiring(symbol)!!.oneInEach!!); u.route(u.buffer.wiring(symbol)!!.sameInBoth!!); assertEquals(Wiring(at(Side.BOTH, Side.BOTH), at(Side.BOTH, Side.BOTH)), u.buffer.wiring(symbol))
        // the player's own Pan is not taken out for it
        val p = stereo(3, 14).also { Session(it, 3000, 1).setModel(1, 263) }.let { it.buffer.withoutAssignments(1).withValue(0, 0, 0, Mp.F32(1f)).withRoutingPosition(Preset.SPLIT, 2) }
        assertEquals(Blocked.BEFORE_SPLIT, p.blocked(p.wiring(symbol)!!.oneInEach!!, models(ours = emptySet())))
    }

    /**
     * Every shape by every input and every output of each path, asked of two plain lines at once: written, read back the same and
     * heard where it says, or refused for what the unit has not. What it has not is told here from the unit, not from the code:
     * path B has no input field, so it is A's jacks or a Return block; output A is the Main, and goes to the Send by a block.
     */
    @Test fun `every shape by every input and output is written and read back, or refused with its reason`() {
        val ins = JackIn.entries.flatMap { j -> Side.entries.map { LineIn(j, it) } }; val outs = JackOut.entries.flatMap { j -> Side.entries.map { LineOut(j, it) } }
        fun wanted(a: LineIn, b: LineIn, toA: LineOut, toB: LineOut): Blocked? = when {
            b.jack != a.jack && b.jack != JackIn.RETURN -> Blocked.SAME_INPUT
            toA.jack == JackOut.SEND && toB.jack == JackOut.SEND -> Blocked.SEND_TAKEN
            else -> null
        }
        fun shape(a: LineIn, b: LineIn, toA: LineOut, toB: LineOut) = if (a == b) if (toA == toB) Shape.JOINED else Shape.TWO_OUT else if (toA == toB) Shape.TWO_IN else Shape.APART
        val asked = ins.flatMap { a -> ins.flatMap { b -> outs.flatMap { x -> outs.map { y -> Wiring(Line(a, x), Line(b, y), b.jack == JackIn.RETURN && a.jack != JackIn.RETURN) } } } }
        assertEquals(9 * 9 * 6 * 6, asked.size)
        val plain = stereo(1, 12).buffer
        val got = asked.parallelStream().map { w ->
            val u = stereo().also { it.maxBlocks = 16; it.buffer = plain }; val b = w.b!!; val why = wanted(w.a.from, b.from, w.a.to, b.to)
            assertEquals("$w", shape(w.a.from, b.from, w.a.to, b.to), w.shape); assertEquals("$w", why, plain.blocked(w, models(16)))
            if (why == null) { u.route(w, models(16)); assertEquals(w, Preset.decode(u.buffer.encode()).wiring(symbol)); u.asChosen(w) }
            else { assertThrows(BlockedException::class.java) { u.route(w, models(16)) }; same(plain, u.buffer) }
            Triple(w.shape, why, 1)
        }.toList().groupingBy { it.first to it.second }.eachCount()
        // 45 ways in (27 by the same jacks, 9 of them one signal; 18 by a Return of B's own) by 27 ways out, 3 of them one end
        assertEquals(mapOf((Shape.JOINED to null) to 9 * 3, (Shape.TWO_OUT to null) to 9 * 24, (Shape.TWO_IN to null) to 36 * 3, (Shape.APART to null) to 36 * 24), got.filterKeys { it.second == null })
        for (x in outs) for (a in ins) { val w = Wiring(Line(a, x)); val u = stereo(1, 2); u.route(w); assertEquals(w, u.buffer.wiring(symbol)); assertEquals(Shape.ONE, w.shape); u.asChosen(w) }
    }

    @Test fun `a shape is come to from every other by its plainest ends, and what fits it stays`() {
        val shapes = Shape.entries - Shape.ONE
        for (from in shapes) for (to in shapes) {
            val u = stereo(1, 12); val start = u.buffer.wiring(symbol)!!.shaped(from)!!; assertEquals(from, start.shape); u.route(start)
            val w = start.shaped(to)!!; assertEquals(to, w.shape); u.route(w); assertEquals(w, u.buffer.wiring(symbol)); u.asChosen(w)
        }
        val u = stereo(1, 12); val own = u.buffer.wiring(symbol)!!.returnFor(Side.LEFT).out(true, LineOut(JackOut.SEND))
        assertEquals(Shape.APART, own.shape); assertEquals("the Return stays", own.b!!.from, own.shaped(Shape.TWO_IN)!!.b!!.from); assertEquals("the Send stays", own.b!!.to, own.shaped(Shape.TWO_OUT)!!.b!!.to)
        assertNull(own.shaped(Shape.ONE)); assertNull(Wiring(own.a).shaped(Shape.JOINED))
    }

    @Test fun `no shape and no input brings a Send in`() {
        fun FakeUnit.sends() = buffer.blocks.count { it.model in 250..255 }
        val start = stereo(1, 12).buffer; val w = start.wiring(symbol)!!
        val froms = listOf(w, w.going(ToB.MAIN_RIGHT)!!, w.going(ToB.SEND_BOTH)!!, w.oneInEach!!, w.returnFor(Side.LEFT), w.out(false, LineOut(JackOut.SEND)))
        for (from in froms) {
            val taps = Shape.entries.mapNotNull { from.shaped(it) } + listOf(false, true).flatMap { l -> JackIn.entries.flatMap { j -> Side.entries.map { from.into(l, LineIn(j, it)) } } } +
                JackIn.entries.flatMap { j -> Side.entries.map { from.intoBoth(LineIn(j, it)) } }
            for (to in taps) {
                val u = stereo().also { it.buffer = start }; u.route(from); val had = u.sends()
                if (u.buffer.blocked(to, models()) != null) continue
                u.route(to)
                // the one that is there for path A's own end goes when a shape gives A the Main
                assertEquals("$from to $to", if (to.a.to.jack == JackOut.SEND) had else 0, u.sends())
            }
        }
    }

    @Test fun `the Main and the Send at once is there and not offered`() {
        for (second in listOf(false, true)) for (side in Side.entries) {
            val u = stereo(1, 12); val now = u.buffer.wiring(symbol)!!; val w = now.out(second, LineOut(JackOut.MAIN, also = side))
            assertEquals(Blocked.NOT_MEASURED, u.buffer.blocked(w, models()))
            val on = models().let { Models(it.symbol, it.id, it.start, it.cost, it.maxBlocks, ours = it.ours, mainAndSend = true) }
            u.route(w, on); assertEquals(w, u.buffer.wiring(symbol, true)); assertEquals("read as before where it is off", now, u.buffer.wiring(symbol))
            assertEquals(Mp.F32(0f), u.buffer.blocks.first { it.model in 250..254 }.values[1])
            u.route(now, on); assertEquals(2, u.buffer.blocks.size)
        }
    }

    @Test fun `a side chosen on one line is both lines' when the second begins after the Pan`() {
        val u = stereo(2); u.route(u.buffer.wiring(symbol)!!.inSide(false, Side.RIGHT)); Session(u, 3000, 1).setModel(12, 262)
        val p = u.buffer.withTwoLines(false, symbol)
        assertEquals(Side.RIGHT to Side.RIGHT, p.wiring(symbol)!!.let { it.a.from.side to it.b!!.from.side })
    }

    @Test fun `every choice after a crossover with a block before it is heard where it says`() {
        val unit = stereo(1, 2, 13).also { it.buffer = it.buffer.withRoutingPosition(Preset.SPLIT, 2).withSplit(258, listOf(Mp.F32(120f), Mp.Bool(false), Mp.Bool(false))) }
        val seen = walk(unit, models(16), oneIn = 11) { _, w, u -> u.asChosen(w); assertEquals(3, u.buffer.blocks.count { it.model == 262 }) }
        // the crossover or the Y, by three jacks and a side for both lines; and a Return of B's own by three, a Y again, with A on the others
        assertEquals((2 * 3 * 3 + 2 * 3 * 3) * 27, seen.size)
    }

    @Test fun `any other kind of split keeps its values until what a path listens to is chosen`() {
        val kinds = listOf(Parting.AB to listOf(Mp.F32(0.3f), Mp.Bool(false)), Parting.CROSSOVER to listOf(Mp.F32(120f), Mp.Bool(true), Mp.Bool(false)),
            Parting.DYNAMIC to listOf(Mp.F32(-15f), Mp.F32(0.86f), Mp.F32(0.86f), Mp.Bool(false), Mp.Bool(false)), Parting.OWN to listOf(Mp.F32(0.3f), Mp.F32(1f), Mp.Bool(false)), Parting.OWN to listOf(half, half, Mp.Bool(true)))
        for ((kind, values) in kinds) {
            val u = stereo(1, 12); val model = if (kind == Parting.OWN) 257 else kind.model
            u.buffer = u.buffer.withSplit(model, values).withController(Preset.SPLIT, 0, 1, values[0], values[0], values[0], "Split")
            val w = u.buffer.wiring(symbol)!!; assertEquals(kind, w.split)
            for (l in listOf(false, true)) for (o in JackOut.entries) for (s in Side.entries) {
                val c = u.buffer.wiring(symbol)!!.out(l, LineOut(o, s)); if (u.buffer.blocked(c, models(16)) != null) continue
                u.route(c, models(16)); assertEquals(kind, u.buffer.wiring(symbol)!!.split); assertEquals(values, u.buffer.routing(Preset.SPLIT)!!.values); assertEquals(model, u.buffer.routing(Preset.SPLIT)!!.model)
                assertEquals(listOf(Preset.SPLIT), u.buffer.controllers.map { it.cell })
            }
            u.route(u.buffer.wiring(symbol)!!.inBy(false, JackIn.USB), models(16)); assertEquals("the jacks are A's and B's: the split is not in it", values, u.buffer.routing(Preset.SPLIT)!!.values)
            u.route(u.buffer.wiring(symbol)!!.inSide(true, Side.RIGHT), models(16))
            assertEquals(257 to listOf(half, Mp.F32(1f), Mp.Bool(false)), u.buffer.routing(Preset.SPLIT)!!.let { it.model to it.values }); assertTrue(u.buffer.controllers.isEmpty())
        }
    }

    @Test fun `one instrument on two lines, each on its side of the Main, takes no block`() {
        val u = stereo(1, 12); val c = u.buffer.wiring(symbol)!!.going(ToB.MAIN_RIGHT)!!
        assertEquals(Wiring(at(Side.BOTH, Side.LEFT), at(Side.BOTH, Side.RIGHT)), c)
        val was = u.buffer.blocks; u.route(c); assertEquals(was, u.buffer.blocks)
        assertEquals(setOf("Main L", "Main R"), u.heard(true, true))
    }

    @Test fun `opening and picking what is there changes no byte`() {
        for (p in listOf(FakeUnit.sample(), FakeUnit.snapshotSample(), FakeUnit.empty(), plain())) {
            val bytes = p.encode()
            val read = Preset.decode(bytes)
            read.wiring(symbol)?.let { w ->
                val unit = FakeUnit().also { it.buffer = read }
                Session(unit, 3000, 1).route(w, models())
                assertTrue(unit.commands().none { it == 0x15 || it == 0x28 || it == 0x2b }); assertArrayEquals(bytes, unit.buffer.encode())
            }
            read.custom(symbol)
            assertArrayEquals(bytes, read.encode())
        }
    }

    private fun at(into: Side, out: Side, jack: JackIn = JackIn.MAIN) = Line(LineIn(jack, into), LineOut(JackOut.MAIN, out))
    /** one path or two with stereo blocks alone, so that nothing in them takes the sound across: a unit's own test (hxtra, 27/12/2026) */
    private fun stereo(vararg cells: Int): FakeUnit = FakeUnit().also { u ->
        u.maxBlocks = 16      // what fits is the planner's to say here
        made.forEach { (id, v) -> u.models[id] = v }; names.forEach { (id, n) -> jacks(n).takeIf { it.isNotEmpty() }?.let { j -> u.jacks[id] = j } }
        u.buffer = empty()
        val s = Session(u, 3000, 1)
        for (c in cells) s.setModel(c, 262)
        if (cells.any { it > 10 }) s.write(s.preset().withTwoLines(false).withRoutingPosition(Preset.SPLIT, 1))
    }
    /** nothing in it, the split a Y and every pan in the middle */
    private fun empty() = FakeUnit.empty().let { p -> val m = p.routing(Preset.MERGE)!!
        p.withSplit(257, listOf(half, half, Mp.Bool(false))).withRouting(Preset.MERGE, m.model, m.values.toMutableList().also { it[1] = half; it[3] = half }).withEndValues(9, listOf(half, p.endValues(9)[1])).withInputSource(1) }
    private fun FakeUnit.route(to: Wiring, m: Models = models()) = Session(this, 3000, 1).route(to, m)

    /** what the unit gave on 27/12/2026 (HXtra 3.80), sound sent into the left, then the right, of the input */
    private fun FakeUnit.gives(ofLeft: Set<String>, ofRight: Set<String>) { assertEquals("the left played", ofLeft, heard(true, false)); assertEquals("the right played", ofRight, heard(false, true)) }

    @Test fun `the made-up unit hears what the unit gave`() {
        val none = emptySet<String>(); val main = setOf("Main L", "Main R")
        fun of(p: Preset) = FakeUnit().also { it.buffer = p }
        val one = stereo(1).buffer
        of(one).gives(setOf("Main L"), setOf("Main R"))
        val two = stereo(1, 13).buffer; val mixer = two.routing(Preset.MERGE)!!
        fun apart(a: Float, b: Float) = two.withSplit(257, listOf(Mp.F32(a), Mp.F32(b), Mp.Bool(false))).withRouting(Preset.MERGE, mixer.model, mixer.values.toMutableList().also { it[1] = Mp.F32(0f); it[3] = Mp.F32(1f) })
        of(apart(1f, 0f)).gives(none, none)
        of(apart(1f, 1f)).gives(none, setOf("Main R"))
        of(apart(0f, 1f)).gives(setOf("Main L"), setOf("Main R"))
        fun blocks(vararg b: Pair<Int, List<Float>>, second: Boolean = false) = stereo(*(b.indices.map { it + 1 } + if (second) listOf(13) else emptyList()).toIntArray()).also { u ->
            val s = Session(u, 3000, 1)
            b.forEachIndexed { i, (model, v) -> s.setModel(i + 1, model); u.buffer = v.foldIndexed(u.buffer.withoutAssignments(i + 1)) { k, p, x -> p.withValue(0, i, k, Mp.F32(x)) } }
        }
        blocks(263 to listOf(0f), 260 to listOf(0f)).gives(main, none)
        blocks(263 to listOf(1f), 260 to listOf(0f)).gives(none, main)
        blocks(263 to listOf(0f), 260 to listOf(0f)).also { u -> u.buffer = u.buffer.withEndValues(9, listOf(Mp.F32(1f), u.buffer.endValues(9)[1])) }.gives(setOf("Main R"), none)
        assertEquals(setOf("Send L", "Send R"), blocks(262 to listOf(0f), 254 to listOf(0f, -120f)).heard(true, true))
        assertEquals(setOf("Send L"), blocks(262 to listOf(0f), 250 to listOf(0f, -120f)).heard(true, true))
        assertEquals(setOf("Send R"), blocks(262 to listOf(0f), 251 to listOf(0f, -120f)).heard(true, true))
        assertEquals(main + "Send L", blocks(262 to listOf(0f), 250 to listOf(0f, -120f), second = true).heard(true, true))
    }

    /** every choice of the window from `w`, one at a time */
    private fun choices(w: Wiring): List<Wiring> = Side.entries.map { w.inBoth(it) } + listOfNotNull(w.sameInBoth, w.oneInEach) + (if (w.b == null) emptyList() else Side.entries.map { w.returnFor(it) }) + listOf(false, true).flatMap { l -> JackIn.entries.map { w.inBy(l, it) } + Side.entries.map { w.inSide(l, it) } +
        JackOut.entries.flatMap { j -> Side.entries.map { w.out(l, LineOut(j, it)) } } }.distinct() - w

    /** all the routings one can come to, each reached on a made-up unit by choices alone; `each` is given the unit before and after */
    private fun walk(from: FakeUnit, m: Models = models(), oneIn: Int = 1, each: (Preset, Wiring, FakeUnit) -> Unit): Map<Wiring, Preset> {
        val seen = java.util.concurrent.ConcurrentHashMap<Wiring, Preset>(); val ways = java.util.concurrent.atomic.AtomicInteger()
        var level = listOf(from.buffer); seen[from.buffer.wiring(symbol)!!] = from.buffer
        while (level.isNotEmpty()) {
            val next = java.util.concurrent.ConcurrentLinkedQueue<Preset>()
            level.parallelStream().forEach { p ->
                val unit = stereo().also { it.maxBlocks = 16 }
                for (c in choices(p.wiring(symbol)!!)) {
                    unit.buffer = p; unit.calls.clear()
                    if (p.blocked(c, m) != null) {
                        assertThrows("${p.wiring(symbol)} to $c", BlockedException::class.java) { unit.route(c, m) }
                        assertTrue("nothing is sent", unit.commands().none { it in listOf(0x15, 0x28, 0x2b) }); same(p, unit.buffer)
                        continue
                    }
                    // each routing is come to once; of the other ways to it, one in so many: all of them were walked on 27/12/2026, in two minutes
                    if (seen.containsKey(c) && ways.getAndIncrement() % oneIn != 0) continue
                    unit.route(c, m)
                    assertEquals("${p.wiring(symbol)} to $c", c, unit.buffer.wiring(symbol))
                    assertEquals(c, Preset.decode(unit.buffer.encode()).wiring(symbol))
                    each(p, c, unit)
                    if (seen.putIfAbsent(c, unit.buffer) == null) next += unit.buffer
                }
            }
            level = next.toList()
        }
        return seen
    }

    /** the sides of the input a path takes, and the ends it gives */
    private fun expected(w: Wiring, left: Boolean, right: Boolean): Set<String> = listOfNotNull(w.a to false, w.b?.let { it to w.ownReturn }).flatMap { (l, own) ->
        if (own) return@flatMap emptyList()
        val plays = when (l.from.side) { Side.BOTH -> left || right; Side.LEFT -> left; Side.RIGHT -> right }
        val jack = if (l.to.jack == JackOut.MAIN) "Main" else "Send"
        if (!plays) emptyList() else when (l.to.side) { Side.BOTH -> listOf("$jack L", "$jack R"); Side.LEFT -> listOf("$jack L"); Side.RIGHT -> listOf("$jack R") }
    }.toSet()
    /** with both sides played no end that was chosen is silent and no other sounds; with one, none but the chosen ones, and none at all that takes the other */
    private fun FakeUnit.asChosen(w: Wiring) {
        val both = heard(true, true)
        val full = expected(w, true, true)
        assertEquals("$w", full, both)
        // a path in by one side alone sounds everywhere it goes, not on that side only
        for ((l, own) in listOfNotNull(w.a to false, w.b?.let { it to w.ownReturn })) if (l.from.side != Side.BOTH && !own) {
            val alone = heard(l.from.side == Side.LEFT, l.from.side == Side.RIGHT); val ends = expected(Wiring(l), true, true)
            assertTrue("$w: $l gave $alone", alone.containsAll(ends))
        }
        assertTrue("$w left", expected(w, true, false).containsAll(heard(true, false))); assertTrue("$w right", expected(w, false, true).containsAll(heard(false, true)))
        for (l in listOf(false, true)) assertNull("$w", buffer.heard(w, l, symbol))
    }

    @Test fun `every choice on one path is heard where it says, and what was put goes again`() {
        val unit = stereo(1, 2)
        val seen = walk(unit) { _, w, u ->
            u.asChosen(w)
            assertEquals("the player's own blocks stay, in their order", listOf(262, 262), u.buffer.blocks.map { it.model }.filter { it == 262 })
            assertEquals("no pedal or footswitch comes with them", 0, u.buffer.controllers.size + u.buffer.switches.size)
            val mine = u.buffer.routingBlocks(w, models())
            assertEquals("$w", u.buffer.blocks.filter { it.model != 262 }.map { it.cell }.toSet(), mine.keys)
        }
        // three inputs by three sides, out by two pairs of jacks by three sides
        assertEquals(3 * 3 * 2 * 3, seen.size)
        for (jack in JackIn.entries) assertEquals(2, seen.getValue(Wiring(at(Side.BOTH, Side.BOTH, jack))).blocks.size)
    }

    @Test fun `every choice on two paths is heard where it says`() {
        val unit = stereo(1, 12)
        val seen = walk(unit, models(16), oneIn = 11) { _, w, u ->
            u.asChosen(w)
            assertEquals(2, u.buffer.blocks.count { it.model == 262 })
            assertEquals("$w", u.buffer.blocks.filter { it.model != 262 }.map { it.cell }.toSet(), u.buffer.routingBlocks(w, models()).keys)
        }
        // what B may listen to: A's jacks by a side, or the Return's from A on the others; and both ends but the Send for both
        val into = 3 * 3 * 3 + 2 * 3 * 3; val out = 3 * 3 + 3 * 3 + 3 * 3
        assertEquals(into * out, seen.size)
        assertTrue(seen.values.none { it.controllers.isNotEmpty() || it.switches.isNotEmpty() })
    }

    @Test fun `the first two places of a full start are made free, and its assignments go with the blocks`() {
        val unit = stereo(1, 2)
        unit.buffer = unit.buffer.withController(1, 0, 1, Mp.F32(-10f), Mp.F32(0f), Mp.F32(0f), "Gain").withBypass(2, 0, "Gain", 0 to 0)
        val was = unit.buffer
        val w = Wiring(Line(LineIn(JackIn.MAIN, Side.LEFT), LineOut(JackOut.MAIN, Side.RIGHT)))
        unit.route(was.wiring(symbol)!!.inSide(false, Side.LEFT)); unit.route(w)
        assertEquals(listOf(263, 260, 262, 262), unit.buffer.blocks.sortedBy { it.cell }.map { it.model })
        assertEquals(listOf(3), unit.buffer.controllers.map { it.cell }); assertEquals(4, unit.buffer.switches.single().cell)
    }

    @Test fun `a Return makes path B, beside whatever the one line had`() {
        for (into in Side.entries) for (out in Side.entries) for (back in Side.entries) {
            val u = stereo(1, 2)
            for (step in listOf<(Wiring) -> Wiring>({ it.inSide(false, into) }, { it.out(false, LineOut(JackOut.MAIN, out)) })) u.route(step(u.buffer.wiring(symbol)!!))
            val was = u.buffer; val now = was.wiring(symbol)!!
            val c = Wiring(now.a, Line(LineIn(JackIn.RETURN, back), LineOut(JackOut.MAIN, out)), true)
            u.route(c); assertEquals(c, u.buffer.wiring(symbol)); assertEquals(was.blocks, u.buffer.blocks.filter { it.row == 0 }); u.asChosen(c)
        }
    }

    @Test fun `a block the player changed or assigned is not taken out`() {
        val send = Wiring(Line(LineIn(JackIn.MAIN), LineOut(JackOut.SEND, Side.LEFT)))
        val main = Wiring(at(Side.BOTH, Side.BOTH))
        fun after(change: (Preset) -> Preset, m: Models = models()): Pair<Wiring?, Blocked?> { val u = stereo(1); u.route(send); u.buffer = change(u.buffer); return u.buffer.wiring(symbol) to u.buffer.blocked(main, m) }
        assertEquals(send to null, after({ it }))
        assertEquals("its level turned", send to Blocked.NOT_OURS, after({ it.withValue(0, 1, 0, Mp.F32(-3f)) }))
        assertEquals("snapshots nobody can see here", send to Blocked.NOT_OURS, after({ it }, models(certain = false)))
        // with a footswitch, off in a snapshot or with something going on down the path it is a Send like any other
        assertEquals(main, after({ it.withBypass(2, 0, "Send", 0 to 0) }).first)
        assertEquals(main, after({ it.withSnapshotValid(1, true).withSnapshotState(1, 2, false) }).first)
        assertEquals(main, after({ it.withValue(0, 1, 1, Mp.F32(-20f)) }).first)
        // a Gain (mono) that is there and takes no path across is the player's
        val u = stereo(2, 13); Session(u, 3000, 1).setModel(1, 260); val none = models(ours = emptySet())
        val left = u.buffer.wiring(symbol)!!.inSide(false, Side.LEFT); u.route(left, none); assertEquals(emptyMap<Int, Why>(), u.buffer.routingBlocks(left, none))
        u.route(u.buffer.wiring(symbol)!!.inSide(false, Side.BOTH), none)
        assertEquals(260, u.buffer.blocks.first().model)
    }

    /** measured on 27/12/2026 on HXtra 3.80 and Line 6's 3.80.0: the left in, both out, stereo blocks alone: the left only */
    @Test fun `one side in and both out gets a mono block, and does without where none fits`() {
        val left = Wiring(at(Side.LEFT, Side.BOTH)); val main = setOf("Main L", "Main R")
        val u = stereo(1, 2); val was = u.buffer; val m = models(ours = emptySet())
        val plan = Session(u, 3000, 1).route(left, m); assertEquals(listOf(263, 260, 262, 262), u.buffer.blocks.sortedBy { it.cell }.map { it.model }); assertEquals(main, u.heard(true, false)); assertEquals(emptySet<String>(), u.heard(false, true))
        // both are this app's, and go when they are not needed; nobody's word for it: the Pan is turned and the Gain stays
        val mine = models(ours = plan.ours(emptySet())); assertEquals(mapOf(1 to Why.SIDE, 2 to Why.CROSS), u.buffer.routingBlocks(left, mine))
        val put = u.buffer; u.route(Wiring(at(Side.BOTH, Side.BOTH)), mine); assertEquals(was.blocks.map { it.model }, u.buffer.blocks.map { it.model })
        u.buffer = put; u.route(Wiring(at(Side.LEFT, Side.LEFT)), mine); assertEquals(listOf(263, 262, 262), u.buffer.blocks.sortedBy { it.cell }.map { it.model })
        u.buffer = put; u.route(Wiring(at(Side.BOTH, Side.BOTH)), m); assertEquals(listOf(263, 260, 262, 262), u.buffer.blocks.sortedBy { it.cell }.map { it.model })
        // no block, no place, no DSP for the second: the Pan alone, and the side is told
        for ((cells, fits) in listOf(2 to models(3), 7 to models(16), 2 to models(dsp = 9850))) {
            val x = stereo(*(1..cells).toList().toIntArray()); x.route(left, fits)
            assertEquals(1, x.buffer.blocks.count { it.model == 263 }); assertEquals(0, x.buffer.blocks.count { it.model == 260 })
            assertEquals(Heard.ONE_SIDE, x.buffer.heard(left, false, symbol)); assertEquals(setOf("Main L"), x.heard(true, false))
        }
        // two lines, each by its side, and room for one of the two
        val two = stereo(1, 12); val each = two.buffer.wiring(symbol)!!.oneInEach!!; val start = two.buffer
        two.route(each, models(4)); assertEquals(2, two.buffer.blocks.count { it.model == 260 }); assertEquals(main, two.heard(true, false)); assertEquals(main, two.heard(false, true))
        two.buffer = start; two.route(each, models(3)); assertEquals(1, two.buffer.blocks.count { it.model == 260 }); assertEquals(listOf(null, Heard.ONE_SIDE), listOf(false, true).map { two.buffer.heard(each, it, symbol) })
        // a block that is mono by its name, or one whose name does not tell, is let be
        for (name in listOf("HD2_CompressorDeluxeCompMono", "HD2_AmpUSDeluxeNrm")) {
            val x = stereo(1, 2); val by = models().let { m -> Models({ if (it == 262) name else names[it] }, m.id, m.start, m.cost, m.maxBlocks, ours = m.ours) }
            x.route(left, by); assertEquals(0, x.buffer.blocks.count { it.model == 260 })
        }
        // asked for as it is, a line gets what it lacks only when that is what is asked
        val y = stereo(1, 2).also { it.route(left, models(3)) }
        y.route(left); assertEquals(3, y.buffer.blocks.size); Session(y, 3000, 1).route(left, models(), whole = true); assertEquals(main, y.heard(true, false))
        val bytes = y.buffer.encode(); y.calls.clear(); Session(y, 3000, 1).route(left, models(), whole = true); assertArrayEquals(bytes, y.buffer.encode()); assertTrue(y.commands().none { it == 0x15 })
    }

    /** The unit halves the sum of a sound on one side and a silent one: 20 log 2 = 6.02 dB down (heard: -28 dB without the Gain, -34 with it at 0, -28 with it at 6.02). */
    @Test fun `the mono Gain put here gives back what it takes, and a player's own is not known for it`() {
        val crossed = Wiring(at(Side.LEFT, Side.RIGHT)); val back = Wiring(at(Side.BOTH, Side.BOTH))
        for (to in listOf(crossed, Wiring(at(Side.LEFT, Side.BOTH)))) {
            val u = stereo(1); u.route(to)
            assertEquals(20 * Math.log10(2.0), (u.buffer.blocks.single { it.model == 260 }.values[0] as Mp.F32).value.toDouble(), 0.005)
        }
        // on a path that crosses, in a preset opened again: ours goes with the crossing, a Gain at 0 or at 6 dB stays
        for ((level, left) in listOf(null to 0, 0f to 1, 6f to 1)) {
            val u = stereo(1); u.route(crossed)
            if (level != null) { val cell = u.buffer.blocks.single { it.model == 260 }.cell; u.buffer = u.buffer.withValue(0, cell - 1, 0, Mp.F32(level)) }
            u.route(back, models(ours = emptySet())); assertEquals("a Gain at $level", left, u.buffer.blocks.count { it.model == 260 })
        }
    }

    @Test fun `room, blocks, DSP and jacks are looked at before anything is sent`() {
        val send = LineOut(JackOut.SEND, Side.LEFT)
        val full = stereo(*(1..8).toList().toIntArray()).buffer; val w = full.wiring(symbol)!!
        assertEquals(Blocked.NO_ROOM, full.blocked(w.out(false, send), models(16)))
        val seven = stereo(*(2..8).toList().toIntArray()).buffer
        assertEquals(Blocked.FULL, seven.blocked(w.out(false, send), models(7)))
        assertEquals(null, seven.blocked(w.out(false, send), models())); assertEquals(Plan::class, seven.plan(w.out(false, send), models())!!::class)
        assertEquals("its blocks go up to make room at the end", (2..8).map { it to it - 1 }, seven.plan(w.out(false, send), models())!!.moves)
        assertEquals(Blocked.NO_DSP, seven.blocked(w.out(false, send), models(dsp = 9901)))
        assertEquals(null, seven.blocked(w.out(false, send), models(dsp = 9900)))
        val sent = stereo(1, 2).also { Session(it, 3000, 1).setModel(1, 250) }.buffer
        assertEquals(Blocked.SEND_USED, sent.blocked(w.out(false, send), models())); assertEquals(null, sent.blocked(w.out(false, LineOut(JackOut.SEND, Side.RIGHT)), models()))
        val two = stereo(1, 12).buffer; val t = two.wiring(symbol)!!
        assertEquals(Blocked.SAME_INPUT, two.blocked(t.copy(b = at(Side.BOTH, Side.BOTH, JackIn.USB)), models()))
        assertEquals(Blocked.NO_B, two.blocked(Wiring(t.a), models()))
        val u = stereo(1, 12); u.route(t.out(false, send)); assertEquals(Blocked.SEND_TAKEN, u.buffer.blocked(t.out(false, send).out(true, send), models()))
    }

    @Test fun `a unit that does not take it to its end keeps the preset it had`() {
        val w = Wiring(Line(LineIn(JackIn.MAIN, Side.LEFT), LineOut(JackOut.MAIN, Side.BOTH)))
        for (fails in listOf<(FakeUnit) -> Unit>({ it.refuse[6 to 0x28] = 2L to -306L }, { u -> u.takes = { p -> p.blocks.none { it.model == 263 && it.values[0] == Mp.F32(0f) } } })) {
            val u = stereo(1, 2); val was = u.buffer; fails(u)
            assertThrows(Exception::class.java) { u.route(w) }
            assertEquals(was.blocks, u.buffer.blocks); same(was, u.buffer)
        }
    }

    @Test fun `only the fields of the choice are written`() {
        val p = plain(); val now = p.wiring(symbol)!!
        // the sample's first block is a Pan at the right end: that side of the input alone comes in
        assertEquals(Side.RIGHT, now.a.from.side)
        fun after(w: Wiring) = FakeUnit().also { it.buffer = p }.also { it.route(w) }.buffer
        same(p, after(now.inBy(false, JackIn.USB)).withInputSource(1))
        same(p, after(now.inSide(true, Side.RIGHT)).withSplit(257, listOf(half, half, Mp.Bool(false))))
        same(p, after(now.out(false, LineOut(JackOut.MAIN, Side.RIGHT)).out(true, LineOut(JackOut.MAIN, Side.RIGHT))).withEndValues(9, p.endValues(9)))
    }

    @Test fun `a split with no place yet is put at the start for a side of the input, and only for that`() {
        val p = plain().withRoutingPosition(Preset.SPLIT, 0); val now = p.wiring(symbol)!!
        assertEquals(1, FakeUnit().also { it.buffer = p }.also { it.route(now.inSide(true, Side.RIGHT)) }.buffer.routingPosition(Preset.SPLIT))
        assertEquals(1, p.withTwoLines(true).routingPosition(Preset.SPLIT)); assertEquals(0, p.withTwoLines(false).routingPosition(Preset.SPLIT))
    }

    @Test fun `the older words say the same routings`() {
        for (a in JackIn.entries) for (b in FromB.entries) for (to in ToB.entries) for (side in Side.entries) {
            val r = Routes(a, to.leftToA ?: side, b, to)
            // from the Return for both there is one word more in these than in those
            if (!(a == JackIn.RETURN && b.symbol != null)) assertEquals(r, r.wiring.routes)
        }
        for (b in listOf(FromB.SAME, FromB.RIGHT_SIDE)) for (from in ToB.entries) for (to in ToB.entries) for (side in Side.entries) {
            val r = Routes(JackIn.MAIN, from.leftToA ?: side, b, from)
            assertEquals("$r $to", r.goingTo(to), r.wiring.going(to)!!.routes)
        }
        assertEquals(Routes(JackIn.USB, Side.LEFT), Routes(JackIn.USB, Side.LEFT).wiring.routes)
    }

    @Test fun `what is not said in these words is custom`() {
        val p = plain(); val mixer = p.routing(Preset.MERGE)!!
        assertEquals(Custom.ROWS, p.withRows(Preset.SERIAL).custom(symbol))
        assertEquals(Custom.INPUT, p.withInputSource(5).custom(symbol))
        assertEquals(Custom.PAN, p.withEndValues(9, listOf(Mp.F32(0.3f), p.endValues(9)[1])).custom(symbol))
        assertEquals(Custom.PAN, p.withRouting(19, mixer.model, mixer.values.toMutableList().also { it[1] = Mp.F32(0.2f) }).custom(symbol))
        assertEquals(Custom.ASSIGNED, p.withController(9, 0, 9, Mp.F32(0f), Mp.F32(1f), half, "Pan").custom(symbol))
        assertEquals(Custom.ASSIGNED, p.withController(19, 3, 1, Mp.F32(0f), Mp.F32(1f), half, "B Pan").custom(symbol))
    }

    @Test fun `a block of A in the way of a side of its own is said`() {
        val p = plain(); val now = p.wiring(symbol)!!
        val first = p.blocks.filter { it.row == 0 }.minOf { it.cell }
        val late = p.withRoutingPosition(Preset.SPLIT, first + 1)
        assertEquals(Blocked.BEFORE_SPLIT, late.blocked(late.wiring(symbol)!!.inSide(true, Side.LEFT), models(16, ours = emptySet())))
        val early = p.withRoutingPosition(Preset.MERGE, p.blocks.filter { it.row == 1 }.maxOf { it.cell - 10 } + 1)
        assertTrue(early.blocks.any { it.row == 0 && it.cell >= early.routingPosition(Preset.MERGE) })
        assertEquals(Blocked.AFTER_MIXER, early.blocked(now.out(true, LineOut(JackOut.MAIN, Side.LEFT)), models(16)))
        assertEquals(Blocked.AFTER_MIXER, early.blocked(now.out(false, LineOut(JackOut.SEND)), models(16)))
        // both to one side is the output's own pan, which no block is in the way of
        assertEquals(null, early.blocked(Wiring(at(Side.BOTH, Side.LEFT), at(Side.BOTH, Side.LEFT)), models(16)))
    }

    @Test fun `a split given an input of its own is taken by no unit`() {
        val unit = FakeUnit().also { it.buffer = plain() }
        val s0 = unit.buffer.sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val cell = g.items[Preset.SPLIT].map!!
        val body = cell[20]!!.map!!
        val own = cell.with(20, body.with(14, body[14]!!.map!!.with(5, Mp.Int(4))).with(18, Mp.Bool(false)))
        val sent = Preset(unit.buffer.magic, unit.buffer.sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[Preset.SPLIT] = own }))))
        assertThrows(NotTakenException::class.java) { Session(unit, timeoutMs = 3000, settleMs = 1).write(sent) }
        assertEquals(emptyList<Preset.Block>(), unit.buffer.blocks)
    }

    @Test fun `a jack two blocks use`() {
        assertEquals(setOf("R1", "R2"), jacks("HD2_ReturnStereo1_2"))
        assertEquals(setOf("S2", "R2"), jacks("HD2_FXLoopMono2"))
        assertEquals(emptySet<String>(), jacks("HD2_DistHorizonDriveMono"))
        val p = plain()
        val cell = p.blocks.first().cell
        assertTrue(!p.jackClash(cell, 232, symbol))
    }

    /** a unit's screen routine shows input 0 as it shows 1, Main L/R (stock 3.80): see [Preset.INPUTS] */
    @Test fun `input 0 is the Main input too`() {
        val p = plain().withInputSource(0)
        assertEquals(JackIn.MAIN, p.wiring(symbol)?.a?.from?.jack)
    }
}
