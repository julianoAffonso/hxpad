package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A unit that is not one: a [Link] that speaks enough of the HX Stomp's protocol for a [Session], and what sits on a session,
 * to be run end to end in a test. It keeps the three streams (editor, librarian, notify) with their sequence numbers and
 * windows, the services' select handshake, an edit buffer, the stored presets with their names, the Global Settings, the
 * User IRs, and answers each command the app sends as this file's author understands the unit to answer it.
 *
 * It is a model of the unit made from the same reading the app was made from: a test that passes here says the app sends
 * what it means to send, in the order it means to, and copes with the answers a unit has been seen to give (a refusal with
 * its status and error, a whole preset accepted and dropped, a command the firmware does not have). It does not say the unit
 * does what this file does. What only a unit can tell is in docs/COVERAGE.md.
 *
 * Where it is knowingly simpler than a unit: a block made by `setModel` is a copy of a block of the sample preset with the
 * model's number and the values given in [models]; a snapshot keeps each
 * block's on and off and nothing else; no notification is sent unless a test sends one ([tell]).
 * Where it guesses: a loaded preset's tempo becomes the unit's running tempo (Global Setting 16), as with Tempo Select on
 * "Preset"; a save writes the running tempo, which is what a unit was seen to do.
 */
class FakeUnit(slots: Int = 126) : Link {
    override val mtu = 512

    /** One command as it arrived: the service (6 editor, 2 librarian), its number and its parameters. */
    class Call(val service: Int, val command: Int, val params: Mp) {
        override fun toString() = "%s 0x%02x".format(if (service == LIBRARIAN) "librarian" else "editor", command)
    }

    /** Every command received, in order. */
    val calls = CopyOnWriteArrayList<Call>()
    fun commands(service: Int = EDITOR) = calls.filter { it.service == service }.map { it.command }

    /** What a unit must never be sent or left in, noticed here: a test ends by finding this empty. */
    val violations = CopyOnWriteArrayList<String>()

    // ---- the unit's state

    val names = MutableList(slots) { "New Preset" }
    val stored = arrayOfNulls<ByteArray>(slots)
    var current = 0
    var buffer: Preset = empty()
    var bufferName = "New Preset"
    var modified = false
    var snapshot = 0
    /**
     * HXtra's More Snapshots: the unit answers command 0x65. [secondBank]: the loaded preset has snapshots 4..6; [liveBank]:
     * the bank that plays, in which [snapshot] counts. While the second plays, a read of the edit buffer is answered as
     * that firmware does: with the first bank's document, after a recall there and back that is heard ([flips] counts
     * them) and that the unit tells of on its notify stream: each value and each on and off the snapshot that plays has
     * its own way, first as the first bank has it, then as it plays. A block turned on or off and a value moved while the
     * second bank plays are that snapshot's own ([secondOn], [secondValues]), the value only when the snapshots move it:
     * [snapshotSample] has one. Another snapshot is told the same way: what differs is said. A whole write (0x15) leaves the first
     * bank playing, with the second kept; one whose document has a key of the firmware's own ([SecondBank]) brings the
     * second bank it says, or none. A slot keeps it under key 0x64, which a read of the edit buffer never has.
     *
     * [nineSnapshots]: a build with a third bank too, 7..9 ([thirdBank]), kept under key 0x66, which answers with nine names and
     * with whether that bank is there: at key 4, or at 5 on one that gives the colours. By its sources (HXtra's pull request
     * 252). A build without it drops the key on a save.
     */
    var moreSnapshots = false
    var nineSnapshots = false
    var secondBank = false
    var thirdBank = false
    var liveBank = 0
    private val last get() = if (nineSnapshots) 8 else 5
    private fun made(n: Int) = when (n / 3) { 1 -> secondBank; 2 -> thirdBank; else -> true }
    /** which of the snapshots after the first three plays: 0 is the fourth, as in what follows */
    private val beyond get() = (liveBank - 1) * 3 + snapshot
    val secondNames = MutableList(6) { "" }
    /** a build whose banks command gives and takes the LED colours of them all */
    var bankColours = false
    val secondColours = MutableList(6) { 0 }
    /** how many colours it gives, when not one for each name; one it does not give it does not take */
    var coloursGiven: Int? = null
    /** (snapshot 0..2 of the second bank, 3..5 of the third, cell) to on */
    val secondOn = HashMap<Pair<Int, Int>, Boolean>()
    /** (snapshot as in [secondOn], cell, index) to the value */
    val secondValues = HashMap<Triple<Int, Int, Int>, Mp>()
    private var firstSnapshot = 0
    /** what was changed in the playing snapshot of the second bank since it began to play or was saved: Snapshot Edits on Discard (Global Setting 73 at 1) drops it when the unit leaves the snapshot, a read's and a write's recall of the first bank included */
    private val fresh = HashSet<Any>()
    private val before = HashMap<Any, Any?>()
    private fun changed(key: Any, was: Any?) { if (fresh.add(key)) before[key] = was }
    /**
     * After a read of the edit buffer with a later bank playing, until a snapshot is asked for again, a block turned on or off is
     * heard and told but not kept: it is as it was once the snapshot is left, or read again. A value is kept (seen on a unit, 26/12/2026).
     */
    private var readSince = false
    private val unkept = HashMap<Pair<Int, Int>, Boolean?>()
    private fun leaves() {
        for ((k, was) in unkept) if (was == null) secondOn.remove(k) else secondOn[k] = was
        unkept.clear()
        if ((globals[73] as? Mp.Int)?.value == 1L) for (key in fresh) {
            @Suppress("UNCHECKED_CAST")
            if (key is Pair<*, *>) { val k = key as Pair<Int, Int>; (before[key] as Boolean?)?.let { secondOn[k] = it } ?: secondOn.remove(k) }
            else { val k = key as Triple<Int, Int, Int>; (before[key] as Mp?)?.let { secondValues[k] = it } ?: secondValues.remove(k) }
        }
        fresh.clear(); before.clear()
    }
    /** a build that marks a preset saved while the second bank played, and opens it there; an older one opens every preset in the first */
    var opensWhereSaved = true
    /** a build that keeps the second bank through every whole write, whatever the document says of it: none is known to, the app only makes sure */
    var clingsToSecondBank = false

    /**
     * The second bank as a stored preset has it (key 0x64, see [SecondBank]): the on and off of each block, the values the
     * snapshots move, the names and the colours are where the firmware has them. How it packs a value in its entry is not
     * known here: this file's own way stands for it.
     */
    private fun packed(p: Preset, on: Map<Pair<Int, Int>, Boolean>, values: Map<Triple<Int, Int, Int>, Mp>, names: List<String>, colours: List<Int>, live: Int, third: Boolean = false): ByteArray {
        val d = ByteArray(SecondBank.SIZE)
        (if (third) "HX9C" else "HX6B").forEachIndexed { i, c -> d[i] = c.code.toByte() }
        d[4] = 1; d[5] = live.toByte()
        for (r in 0 until 3) {
            val at = 8 + r * SecondBank.RECORD; val n = if (third) r + 3 else r
            for (b in p.blocks) d[at + b.cell] = if (on[n to b.cell] ?: b.on) 1 else 0
            for (i in 0 until 64) d[at + SecondBank.VALUES + 7 * i] = 0x40
            val table = moved(p).mapNotNull { c -> (values[Triple(n, c.cell, c.param)] ?: held(p, c.cell, c.param))?.let { c.index to it } } +
                vacant.filterKeys { it.first == n }.map { it.key.second to it.value }
            table.forEachIndexed { i, (number, v) ->
                val e = at + SecondBank.VALUES + 7 * i
                d[e] = number.toByte()
                val (kind, bits) = when (v) { is Mp.F32 -> 1 to v.value.toRawBits(); is Mp.Int -> 2 to v.value.toInt(); is Mp.Bool -> 3 to (if (v.value) 1 else 0); else -> 0 to 0 }
                d[e + 1] = kind.toByte()
                ByteBuffer.wrap(d).putInt(e + 2, bits)
            }
            d[at + SecondBank.USED] = if (on.keys.any { it.first == n } || values.keys.any { it.first == n }) 1 else 0
            if (names[n].isNotEmpty()) d[at + SecondBank.NAMED] = 1
            names[n].take(10).ifEmpty { "SNAPSHOT ${n + 4}" }.forEachIndexed { i, c -> d[at + SecondBank.NAME + i] = c.code.toByte() }
            d[at + SecondBank.COLOUR] = colours[n].toByte()
        }
        return d
    }
    /** what a snapshot gives back: a pedal's values stand where the pedal does */
    private fun Preset.Controller.recalled() = source != 1 && source != 2 && !bypass && part == 0
    private fun moved(p: Preset) = p.controllers.filter { it.recalled() }
    private fun held(p: Preset, cell: Int, index: Int) = p.pathValues(cell).getOrNull(index)

    /**
     * The snapshots after the third keep each controller's value by its number, and a write does not touch them: after [was] a
     * controller has there what the one with its number had, or the last that had it: a number left free, or gone to a pedal, keeps
     * its values ([vacant]), and the next to take it has them (both seen on a unit, 26/12/2026). One with a number none had
     * starts as in the document.
     */
    private fun renumber(was: Preset) {
        if (!secondBank && !thirdBank) return
        val by = moved(was).associateBy { it.index }; val old = HashMap(secondValues); val now = moved(buffer)
        for (n in 0 until 6) if (made(n + 3)) {
            val table = vacant.filterKeys { it.first == n }.mapKeys { it.key.second }.toMutableMap()
            for (o in by.values) (old[Triple(n, o.cell, o.param)] ?: held(was, o.cell, o.param))?.let { table[o.index] = it }
            for (c in now) { if (by[c.index]?.let { it.cell == c.cell && it.param == c.param } != true) table[c.index]?.let { secondValues[Triple(n, c.cell, c.param)] = it } ?: secondValues.remove(Triple(n, c.cell, c.param)) }
            vacant.keys.removeAll { it.first == n }
            for ((i, v) in table) if (now.none { it.index == i }) vacant[n to i] = v
        }
        val left = now.map { it.cell to it.param }.toSet()
        secondValues.keys.removeAll { it.second to it.third !in left }
    }
    /** (snapshot as in [secondOn], a controller's number that no value the snapshots move has now) to what is still there */
    private val vacant = HashMap<Pair<Int, Int>, Mp>()

    /** The preset now in [buffer] gets the snapshots after the third of a document, or none. */
    private fun install(from: Preset?) {
        secondOn.clear(); secondValues.clear(); vacant.clear(); fresh.clear(); before.clear()
        val b = from?.secondBank; val c = if (nineSnapshots) from?.thirdBank else null
        secondBank = b != null; thirdBank = c != null
        for (n in 0 until 6) {
            val d = if (n < 3) b else c
            val at = 8 + n % 3 * SecondBank.RECORD
            secondNames[n] = if (d == null || d[at + SecondBank.NAMED].toInt() == 0) "" else String(d, at + SecondBank.NAME, 11, Charsets.ISO_8859_1).substringBefore('\u0000')
            secondColours[n] = d?.get(at + SecondBank.COLOUR)?.toInt() ?: 0
            if (d == null) continue
            for (b in buffer.blocks) (d[at + b.cell].toInt() != 0).let { if (it != b.on) secondOn[n to b.cell] = it }
            for (e in (0 until 64).map { at + SecondBank.VALUES + 7 * it }) {
                val number = d[e].toInt(); if (number !in 0..63) continue
                val bits = ByteBuffer.wrap(d).getInt(e + 2)
                val v = when (d[e + 1].toInt()) { 1 -> Mp.F32(Float.fromBits(bits)); 2 -> Mp.Int(bits.toLong()); 3 -> Mp.Bool(bits != 0); else -> continue }
                val c = moved(buffer).firstOrNull { it.index == number }
                if (c == null) vacant[n to number] = v else if (v != held(buffer, c.cell, c.param)) secondValues[Triple(n, c.cell, c.param)] = v
            }
        }
        val saved = (b ?: c)?.get(5)?.toInt() ?: 0            // both heads have the same
        if (opensWhereSaved && (saved == 1 && secondBank || saved == 2 && thirdBank)) { firstSnapshot = snapshot; liveBank = saved }
    }

    /** A document with snapshots 4 to 6 of its own, as such a unit stores one; the keys are as in [secondOn] and [secondValues]. */
    fun six(p: Preset, on: Map<Pair<Int, Int>, Boolean> = emptyMap(), values: Map<Triple<Int, Int, Int>, Mp> = emptyMap(), names: List<String> = listOf("", "", ""),
            colours: List<Int> = listOf(0, 0, 0), live: Int = 0): Preset = p.withSecondBank(packed(p, on, values, names, colours, live))
    /** The same with 7 to 9, the snapshots 3..5 of the maps and of the lists of six; [second]: with 4 to 6 too. */
    fun nine(p: Preset, on: Map<Pair<Int, Int>, Boolean> = emptyMap(), values: Map<Triple<Int, Int, Int>, Mp> = emptyMap(), names: List<String> = List(6) { "" },
             colours: List<Int> = List(6) { 0 }, live: Int = 0, second: Boolean = true): Preset =
        p.withMoreBanks(if (second) packed(p, on, values, names, colours, live) else null, packed(p, on, values, names, colours, live, third = true))

    private fun said(code: Int, inner: Mp) = tell(Mp.map(0x69L to Mp.Int(code.toLong()), 0x6aL to Mp.map(0x52L to Mp.Int(0), 0x44L to Mp.Int(5), 0x79L to Mp.Int(0x11), 0x6aL to inner)))
    private fun saidOn(cell: Int, on: Boolean) = said(0x31, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x3bL to Mp.Bool(on)))
    private fun saidValue(cell: Int, index: Int, value: Mp) =
        said(0x1e, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x1dL to Mp.Bool(true), 0x1aL to Mp.Int(0), 0x1cL to Mp.Int(index.toLong()), 0x77L to value))
    /** Snapshot 1..6, or 1..9, by its number less one, as HXtra's command and its MIDI CC 69 choose it; the unit says what differs. */
    private fun choose(n: Int) {
        if (n / 3 == 1) secondBank = true                 // asked for 4..6 of a preset without them, the unit makes them
        if (n / 3 == 2) thirdBank = true
        if (liveBank != 0) leaves()
        val was = apart(); val left = liveBank; val old = buffer
        // the edit buffer is the first bank's: with a later one asked for, that bank's snapshot of the same place is recalled in it, 5 as 2 (measured on a unit from every one of 4 to 9, 27/12/2026)
        if (left != 0) snapshot = firstSnapshot
        recall(n % 3); firstSnapshot = snapshot
        buffer = buffer.withSnapshotNow(snapshot)      // and the document says so itself
        liveBank = n / 3
        readSince = false
        if (left != 0 || liveBank != 0) sayWay(was, old = old)
    }
    /** A snapshot chosen on the unit itself, by a footswitch or MIDI: the editor is told as the firmware tells it. */
    @Synchronized fun chosen(n: Int) { choose(n); modified = true; tell(Mp.map(0x69L to Mp.Int(0x2e), 0x6aL to Mp.map(0x5cL to Mp.Int((n / 3).toLong())))) }

    /** A knob of a block turned on the unit itself, in the snapshot that plays; the unit says so, as it says every value that changes. */
    @Synchronized fun turned(cell: Int, index: Int, value: Mp) { editor(0x1e, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x1aL to Mp.Int(0), 0x1cL to Mp.Int(index.toLong()), 0x77L to value)); saidValue(cell, index, value) }

    /**
     * A footswitch of the unit pressed: each block on it goes on or off, each value on it to its other end. The unit says what
     * changed and calls the preset edited, also once a second press has put everything back (seen on a unit, 30/12/2026).
     */
    @Synchronized fun stomped(switch: Int) {
        for (n in buffer.switches.filter { it.switch == switch }) when (n.kind) {
            1 -> { val on = !buffer.blocks.first { it.cell == n.cell }.on; editor(0x29, Mp.map(0x62L to Mp.Int(n.cell.toLong()), 0x3bL to Mp.Bool(on))); saidOn(n.cell, on) }
            2 -> buffer.controllers.first { !it.bypass && it.source == 3 + switch && it.cell == n.cell && it.param == n.param && it.part == n.part }
                .let { c -> turned(n.cell, n.param, if (buffer.pathValues(n.cell)[n.param] == c.max) c.min else c.max) }
        }
        modified = true
        tell()
    }

    /** What plays apart from the first bank's document: nothing in the first bank, the playing snapshot's own in the second. */
    private fun apart(): Pair<Map<Int, Boolean>, Map<Pair<Int, Int>, Mp>> =
        if (liveBank == 0) emptyMap<Int, Boolean>() to emptyMap()
        else secondOn.filterKeys { it.first == beyond }.mapKeys { it.key.second } to secondValues.filterKeys { it.first == beyond }.mapKeys { it.key.second to it.key.third }
    /** The unit goes from playing `was` to what plays now, and says what differs; [there]: and back again. */
    private fun sayWay(was: Pair<Map<Int, Boolean>, Map<Pair<Int, Int>, Mp>>, now: Pair<Map<Int, Boolean>, Map<Pair<Int, Int>, Mp>> = apart(), old: Preset = buffer) {
        for (cell in was.first.keys + now.first.keys + buffer.blocks.map { it.cell }) {
            val b = buffer.blocks.firstOrNull { it.cell == cell } ?: continue
            val before = was.first[cell] ?: old.blocks.firstOrNull { it.cell == cell }?.on ?: b.on; val after = now.first[cell] ?: b.on
            if (before != after) saidOn(cell, after)
        }
        for (key in was.second.keys + now.second.keys + moved(buffer).map { it.cell to it.param }) {
            val held = held(buffer, key.first, key.second) ?: continue
            val before = was.second[key] ?: held(old, key.first, key.second) ?: held; val after = now.second[key] ?: held
            if (before != after) saidValue(key.first, key.second, after)
        }
    }
    var flips = 0
    /** the DSP count the unit gives for the edit buffer, hundredths of a per cent */
    var dsp = 1800
    /** when given, the DSP count is this of the edit buffer in place of [dsp]: a demonstration counts its blocks */
    var cost: ((Preset) -> Int)? = null
    /** with [cost]: a model that takes the count over this is refused, as a unit does, and the preset stays as it was */
    var dspLimit = Firmware.LIMIT
    /** how many of a preset's two places for IRs a model takes; one too many is refused with the same "no DSP" (a unit, 28/12/2026) */
    var irTakes: ((Int) -> Int)? = null
    val globals = TreeMap<Int, Mp>().apply { put(TEMPO, Mp.F32(120f)) }
    /** Global Settings in the order they were written, with what was written */
    val globalWrites = CopyOnWriteArrayList<Pair<Int, Mp>>()
    /** every save: the slot, the name, and the document that went into it */
    val saves = CopyOnWriteArrayList<Triple<Int, String, ByteArray>>()
    val irs = TreeMap<Int, Pair<String, ByteArray>>()

    /** The models `setModel` knows, each with the values a new block of it starts with; any other is refused. */
    val models = HashMap<Int, List<Mp>>()
    /** how many blocks a preset takes before `setModel` in a free cell is refused */
    var maxBlocks = 8

    // ---- how it misbehaves, when a test asks

    /** the next this-many whole-preset writes (0x15) are answered "accepted" and dropped: the edit buffer is left empty */
    var dropWrites = 0
    /** the next this-many whole-preset writes are answered "accepted" and the edit buffer stays as it was */
    var ignoreWrites = 0
    /** More Blocks: a whole preset is answered as accepted and not taken while the buffer has a block on the second row and two in one column, or its rows in series */
    var guardsColumns = false
    /** More Blocks since 23/12/2026: such a preset is taken when it has two blocks in one column itself, or its rows in series or with a tail */
    var guardsRows = false
    /** a firmware that knows nothing of how the rows run (Line 6's): whatever it takes comes out with them in parallel */
    var dropsRows = false
    /** The edit buffer made ready for a test, by the unit's own commands. */
    @Synchronized fun edited(change: Editing.() -> Unit) = Editing().change()
    inner class Editing { fun setModel(cell: Int, model: Int) = this@FakeUnit.setModel(cell, model, -1) }
    /** More Blocks empties the edit buffer for a preset that says the split is on with nothing on the second row, but for one with the first row full (seen on a unit, 26/12/2026) */
    private fun openRow(sent: Preset) = (guardsColumns || guardsRows) && sent.withRowClosed() !== sent && sent.blocks.size < 8
    private fun guarded(sent: Preset) = buffer.keepsOthersOut &&
        (guardsColumns || guardsRows && sent.rows == Preset.PARALLEL && sent.blocks.groupBy { it.column }.none { it.value.size > 1 })
    /**
     * A document as a firmware with More Blocks holds it once loaded: in series the merge goes to the end; a tail is one only
     * with the split and the merge there and the merge after column 4 to 7, else the rows are in parallel.
     */
    private fun Preset.loaded(): Preset = when {
        dropsRows -> withRows(Preset.PARALLEL)
        !guardsColumns && !guardsRows -> this
        rows == Preset.SERIAL && routingPosition(Preset.MERGE) != 9 -> withRoutingPosition(Preset.MERGE, 9)
        rows == Preset.TAIL && (routingPosition(Preset.MERGE) !in 5..8 || routing(Preset.SPLIT) == null) -> withRows(Preset.PARALLEL)
        else -> this
    }
    /** a split written with no place (0) over a second row with blocks goes just before the first of them (Line 6's 3.80.0 on a unit, 27/12/2026) */
    private fun Preset.placed(): Preset = blocks.filter { it.row == 1 }.minOfOrNull { it.column }.let { first ->
        if (first == null || routing(Preset.SPLIT) == null || routingPosition(Preset.SPLIT) != 0) this else withRoutingPosition(Preset.SPLIT, first + 1)
    }
    private val Preset.joinOn get() = (grid[Preset.MERGE].map?.get(20)?.map?.get(18) as? Mp.Bool)?.value == true
    /**
     * A preset written with blocks on the second row comes back with key 21's bit 0 set (stock 3.80.0, wisemandenny/hxtra#534; [placed]
     * puts its split on). One written with the join on and nothing there is refused, -304.
     */
    private fun Preset.secondRowMarked(): Preset {
        if (guardsColumns || guardsRows || blocks.none { it.row == 1 }) return this
        val s0 = sections[0]!!.map!!
        return Preset(magic, sections.with(0, s0.with(21, Mp.Int((s0[21]?.long ?: 0L) or 1L))))
    }
    /** the Send and Return jacks of each model ([br.app.hxpad.core.jacks]); a second block on one of them is refused, -306 (27/12/2026) */
    val jacks = HashMap<Int, Set<String>>()
    /** a unit keeps no other output for path A than the Main: a select of 6, the Send, came back 1 (HXtra 3.80, 27/12/2026) */
    private fun Preset.mainOut(): Preset = if (outputSelect == 1) this else {
        val s0 = sections[0]!!.map!!; val g = s0[22] as Mp.Arr; val e = g.items[9].map!!
        Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[9] = e.with(20, e[20]!!.map!!.with(6, Mp.Int(1))) }))))
    }

    /**
     * The unit's USB audio as a measurement uses it (Reamp): what is played into 5/6 comes back on 1/2, as [through] makes it,
     * only while the edit buffer's input block takes USB 5/6; with another input only silence does. It makes up no preset's
     * sound: that is what a test gives it.
     */
    fun sound(through: (FloatArray) -> FloatArray = { it }) = object : Reamp {
        override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            if (stopped()) throw Reamp.Failed(Reamp.Problem.STOPPED)
            val out = FloatArray(dry.size + (tailSeconds * Audio.RATE).toInt())
            if (buffer.inputSource == 6) through(dry).copyInto(out)
            return Audio(listOf(out, out))
        }
    }

    /**
     * The unit's USB audio with a sound that goes by what the edit buffer holds, so that "Match volumes" can be run whole: the
     * output block's level and pan, the mixer's two levels, pans and level over two paths, and a loudness of each path's own
     * made of its blocks (the first value of each one that is on, as if it were its volume). Linear up to full scale, where it
     * clips. As with [sound], only an input on USB 5/6 hears what is played. [listen] gives [playing] as the person's own
     * instrument would come in on the dry input. It is no model of how a preset sounds.
     */
    fun levelled(playing: () -> FloatArray = { DrySignal.make() }) = object : Reamp {
        override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            if (stopped()) throw Reamp.Failed(Reamp.Problem.STOPPED)
            val n = dry.size + (tailSeconds * Audio.RATE).toInt()
            val (left, right) = gains()
            fun side(g: Float) = FloatArray(n) { if (it < dry.size) (dry[it] * g).coerceIn(-1f, 1f) else 0f }
            return Audio(listOf(side(left), side(right)))
        }
        override fun listen(heard: (FloatArray, FloatArray) -> Boolean) {
            val x = playing()
            val quiet = FloatArray(480)
            repeat(100) { if (!heard(quiet, quiet)) return }
            var at = 0
            // round and round, for as long as it is listened to
            while (heard(FloatArray(480) { x[(at + it) % x.size] }, FloatArray(480) { x[(at + it) % x.size] })) { at += 480; if (at > 60 * Audio.RATE) return }
        }
    }

    /** What [levelled] multiplies the left and the right output by. */
    @Synchronized fun gains(): Pair<Float, Float> {
        val p = buffer
        if (p.inputSource != 6) return 0f to 0f
        fun amount(db: Float) = Math.pow(10.0, db / 20.0).toFloat()
        fun value(v: Mp?) = (v as? Mp.F32)?.value
        fun colour(blocks: List<Preset.Block>) = amount(blocks.filter { it.on }.sumOf { b -> value(b.values.firstOrNull())?.takeIf { it in 0f..1f }?.let { (it - 0.5) * 6.0 } ?: 0.0 }.toFloat())
        /** how much of a side each output gets at that pan */
        fun panned(x: Float, pan: Float) = x * minOf(1f, 2 * (1 - pan)) to x * minOf(1f, 2 * pan)
        val (a, b) = p.blocks.partition { it.row == 0 }
        var (l, r) = if (b.isEmpty()) colour(a).let { it to it } else {
            val join = p.routingPosition(Preset.MERGE)
            val mixer = p.routing(Preset.MERGE)!!.values
            val level = amount(value(mixer.getOrNull(5)) ?: 0f)
            val upper = panned(colour(a.filter { it.cell < join }) * amount(value(mixer[0])!!) * level, value(mixer[1])!!)
            val lower = panned(colour(b) * amount(value(mixer[2])!!) * level, value(mixer[3])!!)
            val after = colour(a.filter { it.cell >= join })
            (upper.first + lower.first) * after to (upper.second + lower.second) * after
        }
        val out = p.endValues(9)
        val level = amount(value(out.getOrNull(1)) ?: 0f)
        val pan = value(out.getOrNull(0)) ?: 0.5f
        l *= level * minOf(1f, 2 * (1 - pan)); r *= level * minOf(1f, 2 * pan)
        return l to r
    }

    /**
     * Where a sound sent into one side of the input, or both, comes out of the edit buffer: "Main L", "Main R", "Send L" and
     * "Send R", as measured on a unit's own USB outputs (27/12/2026, HXtra 3.80; docs/COVERAGE.md, Routing). It knows the
     * sides alone, no level: a Pan at an end, a mono block, the Sends of the first two jacks, the split Y, the mixer's
     * pans, path B's own output and the output's pan. Any other block is a stereo one that lets both sides through, but for
     * a Return, where nobody plays.
     */
    fun heard(left: Boolean, right: Boolean, /** the models that take a side across */ mono: Set<Int> = setOf(GAIN_MONO)): Set<String> {
        val out = HashSet<String>()
        fun Pair<Boolean, Boolean>.by(pan: Mp?) = (pan as Mp.F32).value.let { v -> (first && v < 1f) to (second && v > 0f) }
        fun Pair<Boolean, Boolean>.to(where: String) { if (first) out += "$where L"; if (second) out += "$where R" }
        fun through(from: Pair<Boolean, Boolean>, blocks: List<Preset.Block>) = blocks.filter { it.on }.sortedBy { it.cell }.fold(from) { x, b -> when (b.model) {
            PAN -> x.by(b.values[0])
            in mono -> (x.first || x.second).let { it to it }
            SEND_1, SEND_2, SEND_12 -> {
                val any = x.first || x.second
                if (if (b.model == SEND_12) x.first else any && b.model == SEND_1) out += "Send L"
                if (if (b.model == SEND_12) x.second else any && b.model == SEND_2) out += "Send R"
                if (b.values[1] == Mp.F32(-120f)) false to false else x
            }
            in RETURNS -> false to false
            else -> x
        } }
        val p = buffer
        val (a, b) = p.blocks.partition { it.row == 0 }
        if (b.isEmpty()) { through(left to right, a).by(p.endValues(9)[0]).to("Main"); return out }
        // an A/B, a crossover or a dynamic split gives each path a part of both sides
        val split = p.routing(Preset.SPLIT)!!.let { if (it.model == 257) it.values else listOf(Mp.F32(0.5f), Mp.F32(0.5f)) }; val mixer = p.routing(Preset.MERGE)!!.values
        val at = p.routingPosition(Preset.SPLIT); val merge = p.routingPosition(Preset.MERGE)
        val both = through(left to right, a.filter { it.cell < at })
        val upper = through(both.by(split[0]), a.filter { it.cell >= at && (p.ownSend || it.cell < merge) })
        val lower = through(both.by(split[1]), b)
        if (p.ownSend) { upper.by(p.endValues(9)[0]).to("Main"); lower.by(p.sendValues[0]).to("Send"); return out }
        val x = upper.by(mixer[1]); val y = lower.by(mixer[3])
        through((x.first || y.first) to (x.second || y.second), a.filter { it.cell >= merge }).by(p.endValues(9)[0]).to("Main")
        return out
    }

    /** the split given an input of its own (key 14 of its cell): a unit empties its edit buffer for it (27/12/2026) */
    private fun ownInput(sent: Preset) = (sent.grid[Preset.SPLIT].map?.get(20)?.map?.get(14)?.map?.get(5)?.long ?: 0L) != 0L
    /**
     * whether the firmware's loader takes a preset; one it does not take leaves the edit buffer empty, from a slot or from a
     * write, with no word of it. Line 6's firmware does so to a block with more values than its model has.
     */
    var takes: (Preset) -> Boolean = { true }

    /**
     * Plays a customised firmware (HXtra as the owner's build is: the editor extras and its own settings, no build info), or,
     * as it starts, Line 6's own, which refuses all of them.
     */
    fun hxtra(moreBlocks: Boolean = false): FakeUnit {
        extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(5), 2L to Mp.Int(40), 5L to Mp.Int(0))
        for (id in listOf(210, 229, 244, 253)) globals[id] = Mp.Int(0)
        globals[245] = Mp.Int(if (moreBlocks) 1 else 0)
        if (moreBlocks) { maxBlocks = 16; guardsRows = true }
        return this
    }
    /** a command answered with this status and error instead of being done; (service, command) */
    val refuse = HashMap<Pair<Int, Int>, Pair<Long, Long>>()
    /** the Global Settings it tells and refuses to have written */
    val keeps = HashSet<Int>()
    /** the slots whose stored preset it refuses to give */
    val unreadable = HashSet<Int>()
    /** a save (0x47) is answered "pending" (status 1) and nothing more, as a unit that reports its end on the notify stream */
    var savePending = false
    /** with [savePending]: the save's last answer comes on the same stream this long after the acknowledgement; null: never */
    var saveEndsAfterMs: Long? = null
    /** with [savePending]: the save is not done; its last answer, if one comes, is this status and error */
    var saveFails: Pair<Long, Long>? = null
    /** the librarian answers the deletion of an IR as done and keeps it */
    var keepsIrs = false
    /** the next preset rename is only acknowledged, and not done */
    var renamePending = false
    /** (service, command) to how many times more it is only acknowledged (status 1), neither done nor ever ended: a question whose answer does not come */
    val unended = HashMap<Pair<Int, Int>, Int>()
    /** with no IR in it, it answers the list with nothing instead of an empty list: which of the two a unit does is not known */
    var noListOfNone = false
    /** what the customised firmware's commands answer; null: a firmware without them, which refuses */
    var extras: Mp? = null
    var buildInfo: Mp? = null
    /** something done on the unit right after it answered a command (service, command): between two questions of the app's */
    @Volatile var after: ((Int, Int) -> Unit)? = null
    /** milliseconds a command takes before its answer */
    val slow = HashMap<Pair<Int, Int>, Long>()

    // ---- the transport

    private val out = LinkedBlockingQueue<ByteArray>()
    @Volatile var closed = false
        private set

    private inner class Port(val unit: Int, val peer: Int) {
        var txSeq = 0
        var consumed = 0L
        var rx = ByteArray(0)
        var service = -1
        var lastHeard = System.nanoTime()
        var longestSilence = 0L

        fun send(flags: Int, data: ByteArray = ByteArray(0)) {
            val syn = flags and Wire.SYN != 0
            val word = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(mtu shl 16).array()
            val body = (if (syn) word else ByteArray(0)) + Wire.streamHeader(flags, txSeq, Wire.RX_BUFFER + consumed) + data
            out += Wire.pad4(Wire.transportHeader(if (syn) 2 else 1, body.size, unit, peer) + body)
            txSeq = (txSeq + 1) and 0xFF
        }

        fun message(service: Int, body: ByteArray) {
            val all = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putShort(1).putShort(service.toShort()).putInt(body.size).array() + body
            var at = 0
            while (at < all.size) { val n = minOf(480, all.size - at); send(Wire.DATA, all.copyOfRange(at, at + n)); at += n }
        }
    }

    private val ports = HashMap<Int, Port>()

    /** The longest any open stream went without hearing from the app, in milliseconds: a unit drops one silent for 4 s. */
    val longestSilenceMs: Long @Synchronized get() = (ports.values.maxOfOrNull { it.longestSilence } ?: 0L) / 1_000_000

    /** How many streams are open now. */
    val openStreams: Int @Synchronized get() = ports.size

    /** as seen on a unit (2026-12-26): the first reading after a recall still has the blocks' on and off of the snapshot before, and not the mark that it was visited */
    @Volatile var lateRecalls = false
    private var late: Preset? = null

    /** how many saves more are kept: one past them is answered as any other and is not there, as in a run from RAM whose room for writes is full */
    @Volatile var savesKept = Int.MAX_VALUE

    /** as the unit does, a stream that says nothing for so long (4000 on the unit) is dropped, and what comes on it later has no answer; 0: never */
    @Volatile var dropsSilentMs = 0L

    /** the cable pulled, or the unit switched off, before the system has said so */
    @Volatile var pulled = false

    @Volatile private var owed = 0
    /** how many control requests came ([wake]) */
    @Volatile var wakes = 0
        private set

    /**
     * The unit's USB stops: nothing comes from it and a write does not end (it times out as a real link's, at 5 s) until the
     * [until]th control request arrives. As measured on an HX Stomp; that it keeps its streams was seen there too.
     */
    fun stall(until: Int = 1) { owed = until }

    @Synchronized override fun wake(): Boolean {
        wakes++
        if (owed > 0) owed--
        return owed == 0
    }

    override fun write(data: ByteArray) {
        val end = System.nanoTime() + 5_000_000_000
        while (owed > 0 && !pulled && !closed) {
            if (System.nanoTime() > end) throw ProtocolException("bulk OUT failed (-7, 0 of ${data.size})", ProtocolException.Limit.SILENT)
            Thread.sleep(5)
        }
        taken(data)
    }

    @Synchronized private fun taken(data: ByteArray) {
        if (pulled) throw ProtocolException("bulk OUT failed (-1 of ${data.size})", ProtocolException.Limit.GONE)
        if (closed) throw ProtocolException("the unit is gone")
        for (m in Wire.parse(data)) {
            val flags = m.flags ?: continue
            if (flags and Wire.SYN != 0) {
                ports[m.dst] = Port(m.dst, m.src).also { it.send(Wire.SYN) }
                continue
            }
            val p = ports[m.dst] ?: continue
            val now = System.nanoTime()
            if (dropsSilentMs > 0 && (now - p.lastHeard) / 1_000_000 >= dropsSilentMs) { ports.remove(m.dst); continue }
            p.longestSilence = maxOf(p.longestSilence, now - p.lastHeard)
            p.lastHeard = now
            if (flags and Wire.FIN != 0) {
                if (p.service == LIBRARIAN && irTransfer) violations += "the librarian's stream was closed inside an IR transfer: the unit stays on \"transferring data\""
                ports.remove(m.dst); continue
            }
            if (flags and Wire.DATA != 0 && m.data.isNotEmpty()) {
                p.rx += m.data
                p.consumed += m.data.size
                p.send(Wire.WINDOW)
                while (p.rx.size >= 8) {
                    val length = ByteBuffer.wrap(p.rx).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
                    if (p.rx.size < 8 + length) break
                    val body = p.rx.copyOfRange(8, 8 + length)
                    p.rx = p.rx.copyOfRange(8 + length, p.rx.size)
                    if (p.service < 0) { p.service = body[0].toInt(); p.message(p.service, body) } else request(p, body)
                }
            }
        }
    }

    override fun read(timeoutMs: Int): ByteArray {
        if (owed > 0) {
            if (pulled) throw ProtocolException("the unit stopped answering on USB", ProtocolException.Limit.GONE)
            Thread.sleep(timeoutMs.toLong())
            return ByteArray(0)
        }
        return out.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) ?: ByteArray(0)
    }

    override fun close() { closed = true }

    /** A link to this unit that closes without the unit going away, as a cable pulled and put back: for a second session. */
    fun again() { closed = false; synchronized(this) { ports.clear() }; out.clear() }

    /** The unit's own footswitch takes it to another preset, as it is stored: what was edited and not saved is gone. */
    @Synchronized fun foot(slot: Int) { load(slot); tell() }

    /** Something the unit says on its notify stream, as when a knob is turned on the unit itself. */
    @Synchronized fun tell(what: Mp = Mp.map(0x64L to Mp.Int(0))) {
        ports.values.firstOrNull { it.service == NOTIFY }?.message(NOTIFY, Mp.encode(what))
    }

    private class Refusal(val status: Long, val error: Long) : Exception()

    private fun no(error: Long = -3, status: Long = 2): Nothing = throw Refusal(status, error)
    /** A whole preset sent just as it is, past what [Session] does to it first: the unit's refusal, or null. */
    @Synchronized fun written(p: Preset): Long? = try { editor(0x15, Mp.map(BLOB to Mp.Str(p.encode(), 0xda))); null } catch (e: Refusal) { e.error }

    private fun request(p: Port, body: ByteArray) {
        val req = Mp.decode(body).map ?: return
        val seq = req[Channel.SEQ] ?: Mp.Int(0)
        val command = req[Channel.CMD]?.long?.toInt() ?: -1
        val params = req[Channel.PARAMS] ?: Mp.Nil
        calls += Call(p.service, command, params)
        // a slow command answers from another thread, so the app's own thread is free to keep its streams alive meanwhile
        val wait = slow[p.service to command]
        if (wait == null) answer(p, seq, command, params)
        else kotlin.concurrent.thread(isDaemon = true) { Thread.sleep(wait); synchronized(this) { answer(p, seq, command, params) } }
    }

    private fun answer(p: Port, seq: Mp, command: Int, params: Mp) {
        val answer = try {
            refuse[p.service to command]?.let { no(it.second, it.first) }
            val owed = unended[p.service to command] ?: 0
            if (owed > 0) { unended[p.service to command] = owed - 1; null }
            else if (p.service == EDITOR && command == 0x47 && savePending) { if (saveFails == null) editor(command, params); null }
            else if (p.service == LIBRARIAN && command == 0x06 && renamePending) null
            else Mp.map(Channel.SEQ to seq, Channel.STATUS to Mp.Int(0), Channel.RESULT to (if (p.service == LIBRARIAN) librarian(command, params) else editor(command, params)))
        } catch (r: Refusal) {
            Mp.map(Channel.SEQ to seq, Channel.STATUS to Mp.Int(r.status), Channel.RESULT to Mp.map(Channel.ERROR to Mp.Int(r.error)))
        } catch (e: ProtocolException) {
            Mp.map(Channel.SEQ to seq, Channel.STATUS to Mp.Int(2), Channel.RESULT to Mp.map(Channel.ERROR to Mp.Int(-3)))
        }
        p.message(p.service, Mp.encode(answer ?: Mp.map(Channel.SEQ to seq, Channel.STATUS to Mp.Int(1))))
        after?.invoke(p.service, command)
        val late = saveEndsAfterMs
        val failed = saveFails
        if (answer == null && command == 0x47 && late != null) kotlin.concurrent.thread(isDaemon = true) {
            Thread.sleep(late)
            synchronized(this) { p.message(p.service, Mp.encode(if (failed == null) Mp.map(Channel.SEQ to seq, Channel.STATUS to Mp.Int(0), Channel.RESULT to Mp.Nil)
                else Mp.map(Channel.SEQ to seq, Channel.STATUS to Mp.Int(failed.first), Channel.RESULT to Mp.map(Channel.ERROR to Mp.Int(failed.second))))) }
        }
    }

    // ---- the editor service

    private fun name(v: Mp?) = (v as? Mp.Str)?.text?.substringBefore('\u0000') ?: ""
    private fun text(s: String) = Mp.Str((s + "\u0000").toByteArray(Charsets.ISO_8859_1), 0xd9)
    private fun doc(b: ByteArray) = Mp.Str(b, if (b.size <= 0xffff) 0xda else 0xdb)
    private fun int(m: Mp, key: Long) = m.map?.get(key)?.long?.toInt() ?: no()

    private fun editor(command: Int, params: Mp): Mp { return when (command) {
        0x14 -> { load(int(params, PRESET)); Mp.Nil }
        0x15 -> {
            val blob = (params.map?.get(BLOB) as? Mp.Str)?.bytes ?: no()
            if (params.map?.get(BLOB).let { it is Mp.Str && it.format != 0xda && it.format != 0xdb }) no()
            late = null
            val sent = try { Preset.decode(blob) } catch (e: ProtocolException) { no() }
            if (ignoreWrites > 0 || guarded(sent)) { if (ignoreWrites > 0) ignoreWrites--; ignored = sent.blocks != buffer.blocks; return Mp.Nil }
            ignored = false
            if (!guardsColumns && !guardsRows && sent.blocks.none { it.row == 1 } && sent.joinOn) no(-304)
            val was = buffer
            if (dropWrites > 0 || !takes(sent) || openRow(sent) || ownInput(sent)) { if (dropWrites > 0) dropWrites--; buffer = empty(); dropped = sent.blocks.isNotEmpty() } else { buffer = kept(taking(sent)).withoutOwnKeys().mainOut().loaded().secondRowMarked().placed(); dropped = false }
            if (liveBank != 0) { leaves(); liveBank = 0; snapshot = firstSnapshot }       // the unit takes it keeping the second bank, and plays the first
            if (moreSnapshots && sent.saysSecondBank && !clingsToSecondBank) { snapshot = buffer.snapshot; install(sent) }       // or takes the one the document says, or that it has none
            else renumber(was)
            modified = true
            Mp.Nil
        }
        0x16 -> late?.let { late = null; doc(it.encode()) } ?: run { if (moreSnapshots && liveBank != 0) { flips++; tell(); val heard = apart(); leaves(); val played = apart(); val first = emptyMap<Int, Boolean>() to emptyMap<Pair<Int, Int>, Mp>(); sayWay(heard, first); sayWay(first, played); readSince = true }; doc(buffer.encode()) }
        0x17 -> Mp.map(SETLIST to Mp.Int(0), PRESET to Mp.Int(current.toLong()), NAME to text(bufferName), 117L to Mp.Bool(modified),
            83L to Mp.Arr(listOf(Mp.Int((cost?.invoke(buffer) ?: dsp).toLong()))), 92L to Mp.Int(snapshot.toLong()))
        0x18 -> Mp.map(0x77L to (globals[int(params, 0x76)] ?: no()))
        0x19 -> {
            val id = int(params, 0x76)
            val value = params.map?.get(0x77) ?: no()
            val held = globals[id] ?: no()
            if (held::class != value::class || id in keeps) no()
            globals[id] = value
            globalWrites += id to value
            Mp.Nil
        }
        0x1e -> {
            val cell = int(params, 0x62); val index = int(params, 0x1c); val part = int(params, 0x1a)
            val value = params.map?.get(0x77) ?: no()
            // a value the snapshots move is the playing snapshot's own; any other is the preset's, whatever plays
            if (moreSnapshots && liveBank != 0 && part == 0 && moved(buffer).any { it.cell == cell && it.param == index }) {
                val held = held(buffer, cell, index) ?: no()
                if (held::class != value::class) no()
                changed(Triple(beyond, cell, index), secondValues[Triple(beyond, cell, index)])
                secondValues[Triple(beyond, cell, index)] = value
                saidValue(cell, index, value)
                modified = true
                return Mp.Nil
            }
            when (cell) {
                0, 9 -> buffer = buffer.withEndValues(cell, buffer.endValues(cell).toMutableList().also {
                    if (index !in it.indices || it[index]::class != value::class) no()
                    it[index] = value })
                Preset.SPLIT, Preset.MERGE -> {
                    if (buffer.routing(cell)?.values?.getOrNull(index)?.let { it::class == value::class } != true) no()
                    val key = if (cell == Preset.SPLIT) 15L else 17L
                    val e = buffer.grid[cell].map!!; val body = e[20]!!.map!!; val part = body[key]!!.map!!; val held = part[7]!!.map!!; val list = held[4] as Mp.Arr
                    grid { it[cell] = e.with(20, body.with(key, part.with(7, held.with(4, list.copy(items = list.items.toMutableList().also { l -> l[index] = value }))))) }
                }
                else -> buffer = buffer.withValue(if (cell < 10) 0 else 1, if (cell < 10) cell - 1 else cell - 11, index, value, part)
            }
            modified = true
            Mp.Nil
        }
        0x25 -> { val was = buffer; assign(int(params, 0x62), int(params, 0x1c), int(params, 0x4a), int(params, 0x47)); renumber(was); Mp.Nil }
        0x28 -> {
            val what = params.map?.get(0x64)?.map ?: no()
            val wanted = jacks[what[25]?.long?.toInt()].orEmpty()
            if (buffer.blocks.any { b -> b.cell != int(params, 0x62) && jacks[b.model].orEmpty().any { it in wanted } }) no(-306)
            setModel(int(params, 0x62), what[25]?.long?.toInt() ?: no(), if ((what[23] as? Mp.Bool)?.value == true) what[26]?.long?.toInt() ?: -1 else -1)
            modified = true
            Mp.Nil
        }
        0x29 -> {
            val on = (params.map?.get(0x3b) as? Mp.Bool) ?: no()
            if (moreSnapshots && liveBank != 0) {
                val cell = int(params, 0x62)
                if (buffer.blocks.none { it.cell == cell }) no()
                if (readSince) { if (beyond to cell !in unkept) unkept[beyond to cell] = secondOn[beyond to cell] }
                else changed(beyond to cell, secondOn[beyond to cell])
                secondOn[beyond to cell] = on.value
                saidOn(cell, on.value)
                modified = true
                return Mp.Nil
            }
            body(int(params, 0x62)) { it.with(10, on) }
            modified = true
            Mp.Nil
        }
        0x2b -> {
            val from = int(params, 0x4b); val to = int(params, 0x4c)
            if (!taken(from) || taken(to) || to !in Preset.ROW_A + Preset.ROW_B) no()
            val g = buffer.grid
            val a = g[from].map!!; val b = g[to].map!!
            grid { it[to] = b.with(19, a[19]!!).with(20, a[20]!!); it[from] = a.with(19, b[19]!!).with(20, b[20] ?: Mp.Nil) }
            follow(from, to)
            // a block gone down outside the split and the merge takes them along, and going back leaves them there (seen on a unit)
            val column = to - 10
            if (to in Preset.ROW_B && buffer.routing(Preset.SPLIT) != null) {
                if (buffer.routingPosition(Preset.SPLIT) > column) buffer = buffer.withRoutingPosition(Preset.SPLIT, column)
                if (buffer.routingPosition(Preset.MERGE) <= column) buffer = buffer.withRoutingPosition(Preset.MERGE, column + 1)
            }
            modified = true
            Mp.Nil
        }
        // the split or the merge before a column (3.80, 0x28e17dd0: field 0x62, 1 to 9), never past a block of the lower row
        0x2e, 0x2f -> {
            val at = int(params, 0x62); val low = buffer.blocks.filter { it.row == 1 }.map { it.cell - 10 }
            val split = command == 0x2e
            if (at !in 1..9 || low.isEmpty() || if (split) at > low.min() else at <= low.max()) no()
            buffer = buffer.withRoutingPosition(if (split) Preset.SPLIT else Preset.MERGE, at)
            modified = true
            Mp.Nil
        }
        0x31 -> {
            val row = params.map?.get(0x4e)?.list?.map { it.long?.toInt() ?: no() } ?: no()
            val type = int(params, 0x4d)
            if (row.size != 7 || row[0] != type) no()
            val slot = int(params, 0x18)
            buffer = buffer.withCommand(slot, type, row.drop(1))
            if (slot in 6..10) commandNode(slot - 6, type != 0)
            Mp.Nil
        }
        0x36 -> extras ?: no(-45)
        0x3f -> { val was = buffer; bypassCc(int(params, 0x62), int(params, 0x4a), int(params, 0x47)); renumber(was); Mp.Nil }
        0x47 -> {
            val slot = int(params, PRESET)
            val name = name(params.map?.get(NAME))
            // the unit saves the tempo it is running at, not the one of the document it was given
            val saved = (globals[TEMPO] as? Mp.F32)?.let { buffer.withTempo(it.value) } ?: buffer
            if (ignored) violations += "the preset the unit had kept in place of the one written was saved over slot $slot"
            if (dropped) violations += "a preset the unit had dropped was saved, empty, over slot $slot"
            if (savesKept <= 0) { modified = false; return Mp.Nil }
            savesKept--
            stored[slot] = (if (!moreSnapshots || !secondBank && !thirdBank) saved
                else (if (liveBank != 0) saved.withSnapshotNow(snapshot) else saved).let { p -> val live = if (opensWhereSaved) liveBank else 0
                    p.withMoreBanks(if (secondBank) packed(saved, secondOn, secondValues, secondNames, secondColours, live) else null,
                        if (thirdBank) packed(saved, secondOn, secondValues, secondNames, secondColours, live, third = true) else null) }).encode()
            names[slot] = name
            fresh.clear(); before.clear()
            saves += Triple(slot, name, stored[slot]!!)
            current = slot; bufferName = name; modified = false
            Mp.Nil
        }
        0x50 -> buildInfo ?: no(-45)
        // the unit counts a snapshot recalled as an edit, Line 6's firmware too (hxpad issue 7, 27/12/2026)
        0x58 -> { if (!recallable()) no(); recall(int(params, 0x5c)); modified = true; Mp.Nil }
        0x65 -> {
            if (!moreSnapshots) no(-45)
            params.map?.get(0x5c)?.long?.toInt()?.let { n ->
                if (n !in 0..last) no()
                val colour = if (bankColours && n < (coloursGiven ?: 9)) params.map?.get(0x5d)?.long?.toInt() else null
                if (colour != null) {
                    if (!made(n)) no()
                    if (n < 3) buffer = buffer.withSnapshotColour(n, colour) else secondColours[n - 3] = colour
                    modified = true
                } else if (params.map?.get(NAME) == null) { choose(n); modified = true }
                params.map?.get(NAME)?.let { sent -> val named = name(sent); if (!made(n)) no(); if (n < 3) snap(n) { it.with(4, text(named)) } else secondNames[n - 3] = named }
            }
            Mp.map(0L to Mp.Bool(secondBank), 1L to Mp.Int(liveBank.toLong()), 2L to Mp.Int((liveBank * 3 + snapshot).toLong()),
                3L to Mp.Arr(buffer.snapshots.take(3).map { text(if (it.named) it.name else "") } + secondNames.take(last - 2).mapIndexed { i, it -> text(if (made(i + 3)) it else "") }),
                *(if (bankColours) arrayOf(4L to Mp.Arr((buffer.snapshots.take(3).map { Mp.Int(it.colour.toLong()) } + secondColours.take(last - 2).mapIndexed { i, it -> Mp.Int((if (made(i + 3)) it else 0).toLong()) }).take(coloursGiven ?: 9))) else emptyArray()),
                *(if (nineSnapshots) arrayOf((if (bankColours) 5L else 4L) to Mp.Bool(thirdBank)) else emptyArray()))
        }
        0x59 -> { snap(int(params, 0x5c)) { it.with(4, text(name(params.map?.get(NAME)))) }; modified = true; Mp.Nil }
        0x5a -> if (liveBank != 0) { copiedBeyond = beyond; Mp.Nil } else { keepStates(); copiedBeyond = null; copied = snapRecord(snapshot); Mp.Nil }
        0x5b -> {
            copiedBeyond?.let { from ->
                if (liveBank == 0) no()
                val was = apart(); val to = beyond
                secondOn.keys.removeAll { it.first == to }; secondValues.keys.removeAll { it.first == to }
                secondOn += secondOn.filterKeys { it.first == from }.mapKeys { to to it.key.second }
                secondValues += secondValues.filterKeys { it.first == from }.mapKeys { Triple(to, it.key.second, it.key.third) }
                secondNames[to] = secondNames[from]; secondColours[to] = secondColours[from]
                sayWay(was); modified = true
                return Mp.Nil
            }
            val c = copied ?: no()
            keepStates()
            snap(snapshot) { r -> listOf(1L, 2L, 3L, 4L).fold(r) { acc, k -> c[k]?.let { acc.with(k, it) } ?: acc } }
            applyStates(snapshot)
            modified = true
            Mp.Nil
        }
        else -> no(-45)
    } }

    private var copied: Mp.Map? = null
    /** the copied snapshot is one after the third: which, as in [secondOn] */
    private var copiedBeyond: Int? = null
    /** the edit buffer is what a dropped write left: a save now is the drop gone unnoticed */
    private var dropped = false
    /** the edit buffer is the one before an ignored write: a save now is that gone unnoticed */
    private var ignored = false

    /** values a customised firmware puts after a model's own as it loads a preset saved without them; [endsTail] after the output's */
    var tails: Map<Int, List<Mp>> = emptyMap()
    var endsTail: List<Mp> = emptyList()
    private fun Preset.tailed(): Preset {
        if (tails.isEmpty() && endsTail.isEmpty()) return this
        val s0 = sections[0]!!.map!!; val g = s0[22] as Mp.Arr
        fun more(m: Mp.Map, l: List<Mp>) = values(m, (m[4] as Mp.Arr).items + l)
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.mapIndexed { c, e -> val m = e.map!!; val b = m[20]?.map
            val tail = blocks.firstOrNull { it.cell == c }?.let { tails[it.model] }
            if (tail != null) m.with(20, b!!.with(11, more(b[11]!!.map!!, tail))) else if (c == 9 && endsTail.isNotEmpty()) m.with(20, b!!.with(7, more(b[7]!!.map!!, endsTail))) else e }))))
    }
    private fun load(slot: Int) {
        if (slot !in stored.indices) no()
        current = slot
        bufferName = names[slot]
        val held = stored[slot]?.let(Preset::decode)
        buffer = held?.takeIf(takes)?.withoutOwnKeys()?.loaded()?.tailed() ?: empty()
        snapshot = buffer.snapshot
        liveBank = 0
        install(if (moreSnapshots) held?.takeIf(takes) else null)       // Line 6's firmware loads the preset as if it were not there
        modified = false
        // a preset the firmware does not take loads as an empty one: saved, it would be a slot emptied
        dropped = held != null && held.blocks.isNotEmpty() && buffer.blocks.isEmpty()
        ignored = false
        globals[TEMPO] = Mp.F32(buffer.tempo)
    }

    private fun taken(cell: Int) = buffer.blocks.any { it.cell == cell }

    private fun grid(change: (MutableList<Mp>) -> Unit) {
        val s0 = buffer.sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        buffer = Preset(buffer.magic, buffer.sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also(change)))))
    }

    /** What is assigned to a block goes where it goes: the footswitches, the controllers, and what each snapshot keeps for it. */
    private fun follow(from: Int, to: Int) {
        fun Mp.Map.moved(key: Long) = if (this[key]?.long == from.toLong()) with(key, Mp.Int(to.toLong())) else this
        fun Mp.Arr.swapped() = copy(items = items.toMutableList().also { if (maxOf(from, to) in it.indices) { val x = it[from]; it[from] = it[to]; it[to] = x } })
        val s3 = buffer.sections[3]!!.map!!; val s10 = buffer.sections[10]!!.map!!
        val nodes = (s3[8] as Mp.Arr).let { ls -> ls.copy(items = ls.items.map { l -> if (l !is Mp.Arr) l else l.copy(items = l.items.map { n ->
            val look = n.map?.get(11)?.map; if (look == null || look[0]?.long == 3L) n else n.map!!.with(11, look.moved(8)) }) }) }
        val lists = (buffer.sections[4] as Mp.Arr).let { ls -> ls.copy(items = ls.items.map { l -> if (l !is Mp.Arr) l else l.copy(items = l.items.map { e ->
            e.map?.get(1)?.map?.let { e.map!!.with(1, it.moved(5)) } ?: e }) }) }
        // whether it is on goes with the block in the three snapshots of the bank that plays, and stays with the cell in the others (seen on a
        // unit with nine, 28/12/2026)
        val later = moreSnapshots && liveBank != 0
        val snaps = (s10[10] as Mp.Arr).let { l -> if (later) l else l.copy(items = l.items.map { r -> (r.map?.get(3) as? Mp.Arr)?.let { r.map!!.with(3, it.swapped()) } ?: r }) }
        val flags = s10[13] as? Mp.Arr
        buffer = Preset(buffer.magic, buffer.sections.with(3, s3.with(8, nodes)).with(4, lists).with(10, s10.with(10, snaps).let { if (flags == null) it else it.with(13, flags.swapped()) }))
        if (later) buffer.blocks.firstOrNull { it.cell == to }?.let { b -> buffer = buffer.withOn(to, buffer.snapshotStates(buffer.snapshot).getOrElse(to) { b.on }) }
        if (later) for (n in secondOn.keys.map { it.first }.filter { it / 3 == beyond / 3 }.toSet()) { val a = secondOn.remove(n to from); val b = secondOn.remove(n to to); a?.let { secondOn[n to to] = it }; b?.let { secondOn[n to from] = it } }
        for ((k, v) in secondValues.filterKeys { it.second == from }) { secondValues.remove(k); secondValues[k.copy(second = to)] = v }
    }

    private fun body(cell: Int, change: (Mp.Map) -> Mp.Map) {
        if (!taken(cell)) no()
        val e = buffer.grid[cell].map!!
        grid { it[cell] = e.with(20, change(e[20]!!.map!!)) }
    }

    private fun values(old: Mp.Map?, v: List<Mp>): Mp.Map {
        val n = Mp.Int(v.size.toLong())
        return (old ?: Mp.map()).with(2, n).with(3, n).with(4, Mp.Arr(v, if (v.size > 15) 0xdc else 0x90))
    }

    private fun setModel(cell: Int, model: Int, cab: Int) {
        // the input's cell: what the app asked for when it lost the cell of a paste, and what a unit answered it (30/12/2026)
        if (cell == 0) no(-303)
        if (cell !in Preset.ROW_A + Preset.ROW_B) no()
        val first = models[model] ?: no(-22)
        val second = if (cab >= 0) models[cab] ?: no(-22) else null
        val fresh = !taken(cell)
        val was = buffer
        if (!taken(cell) && buffer.blocks.size >= maxBlocks) no(-28)
        val template = TEMPLATE
        val e = buffer.grid[cell].map!!
        val old = if (taken(cell)) e[20]!!.map!! else template[20]!!.map!!
        var made = old.with(24, (old[24]?.map ?: Mp.map()).with(25, Mp.Int(model.toLong(), 0xcd)).with(26, Mp.Int(cab.toLong(), if (cab < 0) 0xd1 else 0xcd)))
            .with(11, values(old[11]?.map, first))
        made = if (second != null) made.with(12, values(old[12]?.map ?: old[11]?.map, second)) else made.with(12, Mp.Nil)
        grid { it[cell] = e.with(19, template[19]!!).with(20, made) }
        if ((cost?.invoke(buffer) ?: 0) > dspLimit) { buffer = was; no(RefusedException.NO_DSP) }
        irTakes?.let { takes -> if (buffer.blocks.sumOf { takes(it.model) + (if (it.secondModel >= 0) takes(it.secondModel) else 0) } > 2) { buffer = was; no(RefusedException.NO_DSP) } }
        // seen on a unit (24/12/2026): a Pan it makes comes on EXP 2, its on/off on the fifth footswitch
        if (fresh && model == PAN) buffer = buffer.withController(cell, 0, 2, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.5f), "Pan").withBypass(cell, 4, "Pan", 0 to 0)
        // HXtra places the split as the block comes; Line 6's own says 0 until a whole preset is written (both on a unit, 27/12/2026)
        if (extras != null) buffer = buffer.placed()
    }

    /** A footswitch's own node for its command (kind 3), which the unit makes and takes away itself. */
    private fun commandNode(fs: Int, there: Boolean) {
        val s3 = buffer.sections[3]!!.map!!
        val lists = s3[8] as Mp.Arr
        buffer = Preset(buffer.magic, buffer.sections.with(3, s3.with(8, lists.copy(items = lists.items.mapIndexed { i, l ->
            if (i != fs) return@mapIndexed l
            val kept = l.list.orEmpty().filterNot { it.map?.get(11)?.map?.get(0)?.long == 3L }
            val place = (0 until Preset.NODES).first { p -> kept.none { it.map?.get(10)?.long == p.toLong() } }
            val nodes = if (!there) kept else kept + Mp.map(10L to Mp.Int(place.toLong()),
                11L to Mp.map(0L to Mp.Int(3), 5L to text("Command"), 6L to Mp.Int(Preset.VALUE_UNLIT), 7L to Mp.Bool(false), 8L to Mp.Int(0), 2L to Mp.Int(0)),
                12L to Mp.Bool(true), 14L to Mp.Str("\u0000"), 13L to Mp.Bool(false), 16L to Mp.Int(0), 15L to Mp.Bool(false))
            if (nodes.isEmpty()) Mp.Nil else Mp.Arr(nodes) }))))
    }

    private fun entry(source: Int, number: Int, cell: Int, param: Int, bypass: Boolean, value: Mp) = Mp.map(0L to Mp.Int(freeNumber().toLong()),
        1L to Mp.map(0L to Mp.Int(source.toLong()), 1L to Mp.Int(number.toLong()), 2L to value, 3L to value, 4L to Mp.Int(if (bypass) 2 else 0), 5L to Mp.Int(cell.toLong()),
            6L to Mp.map(28L to Mp.Int(0), 29L to Mp.Int(param.toLong()), 41L to Mp.Bool(false)), 7L to Mp.Int(0), 13L to Mp.Bool(false)))

    private fun addController(e: Mp.Map) {
        val lists = buffer.sections[4] as Mp.Arr
        val source = e[1]!!.map!![0]!!.long!!.toInt()
        buffer = Preset(buffer.magic, buffer.sections.with(4, lists.copy(items = lists.items.mapIndexed { i, l ->
            if (i != source) l else if (l is Mp.Arr) l.copy(items = l.items + e) else Mp.Arr(listOf(e)) })))
    }

    /** The unit's own command takes the entry out and leaves its number free (seen on a unit, 26/12/2026); a whole write closes the gap, or loses the last one ([taking]). */
    private fun unassign(cell: Int, param: Int, now: Mp) {
        val c = buffer.controllers.first { it.cell == cell && it.param == param && !it.bypass }
        if (c.source in 3..7 || buffer.controllers.none { it.index > c.index }) { buffer = buffer.withController(cell, param, 0, now, now, now, ""); return }
        val lists = buffer.sections[4] as Mp.Arr
        buffer = Preset(buffer.magic, buffer.sections.with(4, lists.copy(items = lists.items.map { l -> if (l !is Mp.Arr) l else l.copy(items = l.items.filter { it.map?.get(0)?.long?.toInt() != c.index || it.map?.get(1)?.map == null }) })))
        row(-1) { l -> l.filterNot { it.list!![1].long == c.index.toLong() } }
    }
    /** Each snapshot's row of values made anew from the ones it has, one after another, and their count moved by [by] (as a unit has them after its own commands, 30/12/2026). */
    private fun row(by: Int, change: (List<Mp>) -> List<Mp>) {
        val s10 = buffer.sections[10]!!.map!!; val snaps = s10[10] as Mp.Arr
        val count = (s10[8]?.long ?: 0L) + by
        buffer = Preset(buffer.magic, buffer.sections.with(10, s10.with(8, Mp.Int(count)).with(10, snaps.copy(items = snaps.items.map { r ->
            val table = r.map?.get(2) as? Mp.Arr ?: return@map r
            val now = change(table.items.filter { it.list?.getOrNull(1)?.long != Preset.UNUSED })
            r.map!!.with(2, table.copy(items = now + List(table.items.size - now.size) { Mp.Arr(listOf(Mp.Bool(false), Mp.Int(Preset.UNUSED), Mp.Nil)) })) }))))
    }
    /** Of a document whose controllers' numbers have a gap the last one is not applied (seen on a unit, 26/12/2026). */
    private fun taking(p: Preset): Preset {
        val numbers = p.controllers.map { it.index }.sorted()
        if (numbers.isEmpty() || numbers.distinct().size != numbers.size || numbers == numbers.indices.toList()) return p
        val lists = p.sections[4] as Mp.Arr
        return Preset(p.magic, p.sections.with(4, lists.copy(items = lists.items.map { l -> if (l !is Mp.Arr) l else l.copy(items = l.items.filter { it.map?.get(0)?.long?.toInt() != numbers.last() }) })))
    }
    /** the number the next assignment gets: the first free one (a guess: not looked at on a unit) */
    private fun freeNumber() = buffer.controllers.map { it.index }.toSet().let { used -> generateSequence(0) { it + 1 }.first { it !in used } }

    /** What moves a value (0x25): a MIDI CC is made here, as the unit makes it; the others as the app itself writes them. */
    private fun assign(cell: Int, param: Int, source: Int, number: Int) {
        // a block's value, or one of the split's, the mixer's or an end's of the path (a unit took a held footswitch on the mixer's B Level, 25/12/2026)
        val values = buffer.blocks.firstOrNull { it.cell == cell }?.values ?: when (cell) {
            0, 9 -> buffer.endValues(cell)
            Preset.SPLIT, Preset.MERGE -> buffer.routing(cell)?.values
            else -> null
        } ?: no()
        val now = values.getOrNull(param) ?: no()
        if (buffer.controllers.any { it.cell == cell && it.param == param && !it.bypass }) unassign(cell, param, now)
        when (source) {
            0 -> {}
            Preset.MIDI_CC -> {
                if (number !in 1..127 || now !is Mp.F32) no()
                val index = freeNumber()
                addController(entry(Preset.MIDI_CC, number, cell, param, false, now))
                row(1) { it + Mp.Arr(listOf(Mp.Bool(false), Mp.Int(index.toLong()), now)) }
            }
            else -> buffer = buffer.withController(cell, param, source, now, now, now, "Value")
        }
    }

    /** A block turned on and off by a MIDI CC (0x3f): one such entry a block, made or taken away. */
    /** What the unit leaves of a document written whole: an assignment to a CC it keeps for itself is dropped. */
    private fun kept(p: Preset): Preset = p.controllers.firstOrNull { it.source == Preset.MIDI_CC && it.number in Preset.RESERVED_CC }?.let { kept(p.without(it)) } ?: p

    private fun bypassCc(cell: Int, source: Int, cc: Int) {
        if (!taken(cell)) no()
        val lists = buffer.sections[4] as Mp.Arr
        buffer = Preset(buffer.magic, buffer.sections.with(4, lists.copy(items = lists.items.map { l ->
            val kept = l.list.orEmpty().filterNot { it.map?.get(1)?.map?.let { c -> c[4]?.long == 2L && c[5]?.long == cell.toLong() } == true }
            if (kept.isEmpty()) Mp.Nil else if (l is Mp.Arr) l.copy(items = kept) else Mp.Arr(kept) })))
        if (source == 0) return
        if (source != Preset.MIDI_CC || cc !in 1..127) no()
        if (buffer.controllers.any { it.source == Preset.MIDI_CC && it.number == cc }) no(-17)
        addController(entry(Preset.MIDI_CC, cc, cell, 0, true, Mp.Bool(false)))
    }

    fun Preset.withSnapshotNow(index: Int): Preset = sections[10]!!.map!!.let { Preset(magic, sections.with(10, it.with(6, Mp.Int(index.toLong())))) }

    private fun snapRecord(index: Int) = buffer.sections[10]?.map?.get(10)?.list?.getOrNull(index)?.map ?: no()

    private fun snap(index: Int, change: (Mp.Map) -> Mp.Map) {
        val s10 = buffer.sections[10]!!.map!!
        val snaps = s10[10] as Mp.Arr
        val r = snapRecord(index)
        buffer = Preset(buffer.magic, buffer.sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also { it[index] = change(r) }))))
    }

    /** the loaded snapshot takes each block's on and off as it is now */
    private fun keepStates() {
        for (b in buffer.blocks) buffer = buffer.withSnapshotState(snapshot, b.cell, b.on)
        for ((c, i) in played()) heard(c)?.getOrNull(c.param)?.let { v -> buffer = runCatching { buffer.withSnapshotValue(snapshot, i, v) }.getOrDefault(buffer) }
    }
    /** what the snapshots give back (all that is assigned but what a pedal moves), and the number each keeps it under */
    private fun played() = buffer.controllers.filter { it.source !in 1..2 && !it.bypass }.map { it to it.index }
    private fun heard(c: Preset.Controller) = if (c.part == 1) buffer.blocks.firstOrNull { it.cell == c.cell }?.second else buffer.pathValues(c.cell)

    private fun applyStates(index: Int) {
        val states = buffer.snapshotStates(index)
        for (b in buffer.blocks) { val cell = b.cell; body(cell) { it.with(10, Mp.Bool(states.getOrElse(cell) { b.on })) } }
        for ((c, i) in played()) buffer.snapshotValue(index, i)?.first?.let { v -> buffer = runCatching {
            buffer.blocks.firstOrNull { it.cell == c.cell }?.let { b -> buffer.withValue(b.row, b.column, c.param, v, c.part) } ?: buffer.withPathValue(c.cell, c.param, v) }.getOrDefault(buffer) }
    }

    /**
     * The unit keeps the values of a snapshot one after another, one for each controller that moves a value and none for an on/off,
     * and counts them (key 8). Of a document with a place left free among the first so many it refuses to recall any snapshot, with
     * -3 (seen on a unit, 30/12/2026).
     */
    private fun recallable(): Boolean {
        val s10 = buffer.sections[10]?.map ?: return true
        val count = s10[8]?.long?.toInt() ?: return true
        return s10[10]?.list.orEmpty().all { r -> r.map?.get(2)?.list.orEmpty().take(count).let { l -> l.size == count && l.none { it.list?.getOrNull(1)?.long == Preset.UNUSED } } }
    }

    private fun recall(index: Int) {
        if (index !in buffer.snapshots.indices) no()
        keepStates()
        val left = snapshot; val was = buffer.blocks.associate { it.cell to it.on }
        // the one that is left was visited, and what was changed there is its own: the mark comes as it is left (a restored setlist
        // lacked it only in each preset's last one, 26/12/2026)
        if (left != index) buffer = buffer.withSnapshotValid(left, true)
        snapshot = index
        // one never saved plays on as the one before it, and is not marked as saved for that (seen on a unit, 27/12/2026)
        if (buffer.snapshots[index].valid) applyStates(index) else keepStates()
        if (buffer.snapshots[index].valid) buffer = buffer.withCommandsOf(index)
        if (lateRecalls) late = was.entries.fold(if (left == index) buffer else buffer.withSnapshotValid(left, false)) { p, (cell, on) -> p.withOn(cell, on) }
    }

    // ---- the librarian service

    private var irTransfer = false

    private fun inTransfer(what: String) { if (!irTransfer) violations += "$what outside an IR transfer (no BEGIN before it)" }

    private fun librarian(command: Int, params: Mp): Mp = when (command) {
        0x00 -> Mp.Arr(listOf(Mp.map(0L to Mp.map(NAME to text("FACTORY")))))
        0x01 -> Mp.Arr(names.mapIndexed { i, n -> Mp.map(i.toLong() to Mp.map(NAME to text(n))) }, 0xdc)
        0x04 -> if (int(params, PRESET) in unreadable) no() else stored.getOrNull(int(params, PRESET))?.let(::doc) ?: Mp.Nil
        0x05 -> { violations += "the librarian's slot write (0x05) was sent: it has emptied a unit's slots"; no() }
        0x06 -> { val slot = int(params, PRESET); names[slot] = name(params.map?.get(NAME)); if (slot == current) bufferName = names[slot]; Mp.Nil }
        0x09 -> {
            inTransfer("an IR was sent")
            val data = (params.map?.get(BLOB) as? Mp.Str)?.bytes ?: no()
            val declared = when (int(params, 0x73)) { 2 -> 4 * 1024; 3 -> 4 * 2048; else -> no() }
            if (data.size > declared) violations += "an IR longer than its declared length was sent: it has wedged a unit"
            if (data.size != declared) no()
            val words = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            var sum = 0L
            while (words.hasRemaining()) sum = (sum + (words.int.toLong() and 0xffffffffL)) and 0xffffffffL
            if (params.map?.get(0x71)?.long != sum) no()
            irs[int(params, 0x70)] = name(params.map?.get(NAME)) to data
            Mp.Nil
        }
        0x0a -> { inTransfer("an IR was renamed"); val slot = int(params, 0x70); irs[slot] = name(params.map?.get(NAME)) to (irs[slot]?.second ?: no()); Mp.Nil }
        0x0c -> { val slot = int(params, 0x70); val ir = irs[slot]; val w = java.nio.ByteBuffer.wrap(ir?.second ?: ByteArray(0)).order(java.nio.ByteOrder.LITTLE_ENDIAN); var sum = 0L
            while (w.hasRemaining()) sum = (sum + (w.int.toLong() and 0xffffffffL)) and 0xffffffffL
            Mp.map(0x70L to Mp.Int(slot.toLong()), 0x71L to Mp.Int(sum), NAME to text(ir?.first.orEmpty()), 0x72L to Mp.Int(if (ir == null) 0 else 1),
                0x73L to Mp.Int(when (ir?.second?.size) { 8192 -> 3; 4096 -> 2; else -> 1 })) }
        0x0b -> { inTransfer("an IR was read"); Mp.Str(irs[int(params, 0x70)]?.second ?: no(), 0xda) }
        0x0d -> if (irs.isEmpty() && noListOfNone) Mp.Nil else Mp.Arr(irs.map { (slot, ir) -> Mp.map(0x70L to Mp.Int(slot.toLong()), NAME to text(ir.first)) }, 0xdc)
        0x0f -> { inTransfer("an IR was deleted"); val slot = int(params, 0x70); if (!keepsIrs) irs.remove(slot); Mp.Nil }
        0x70 -> Mp.Nil
        0xfe -> { irTransfer = false; Mp.Nil }
        0xff -> { irTransfer = true; Mp.Nil }
        else -> no(-45)
    }

    /** Puts a document into a slot as if it had always been there. */
    fun store(slot: Int, name: String, preset: Preset) { stored[slot] = preset.encode(); names[slot] = name }

    companion object {
        const val PAN = 263
        /** the catalogs' numbers (both, the same) of the other blocks [heard] knows */
        const val GAIN_MONO = 260
        const val SEND_1 = 250
        const val SEND_2 = 251
        const val SEND_12 = 254
        val RETURNS = 232..237
        const val EDITOR = 6
        const val LIBRARIAN = 2
        const val NOTIFY = 4
        const val TEMPO = 16
        private const val SETLIST = 0x6bL
        private const val PRESET = 0x6cL
        private const val NAME = 0x6dL
        private const val BLOB = 0x6eL

        /** [p] with a block's on/off on a pedal, as the unit keeps one: an entry with a number, and nothing in the snapshots. */
        fun onByPedal(p: Preset, cell: Int): Preset {
            val lists = p.sections[4] as Mp.Arr
            val e = Mp.map(0L to Mp.Int(p.controllers.size.toLong()), 1L to Mp.map(0L to Mp.Int(1), 1L to Mp.Int(4), 2L to Mp.Bool(false), 3L to Mp.Bool(true), 4L to Mp.Int(2), 5L to Mp.Int(cell.toLong()),
                6L to Mp.map(28L to Mp.Int(0), 29L to Mp.Int(0), 41L to Mp.Bool(false)), 7L to Mp.Int(0), 13L to Mp.Bool(false)))
            return Preset(p.magic, p.sections.with(4, lists.copy(items = lists.items.mapIndexed { i, l -> if (i == 1) Mp.Arr(l.list.orEmpty() + e) else l })))
        }
        /** The sample preset the repository carries: two rows, footswitches, controllers, snapshots. */
        fun sample(): Preset = Preset.decode(FakeUnit::class.java.getResourceAsStream("/ltd12.hxp")!!.readBytes())
        /** [sample] with the first value of its first block that has a knob moved by the snapshots. */
        fun snapshotSample(): Preset = sample().let { p -> val b = p.blocks.first { it.values.firstOrNull() is Mp.F32 }
            p.withController(b.cell, 0, 9, Mp.F32(0f), Mp.F32(1f), b.values[0], "Knob") }

        /** A grid cell of the sample that holds a block of one model: what a new block is made from. */
        private val TEMPLATE: Mp.Map by lazy {
            val p = sample()
            val b = p.blocks.first { it.secondModel < 0 && it.kind != 7 && it.values.isNotEmpty() }
            p.grid[b.cell].map!!
        }

        /** The sample with nothing in it: no block, nothing assigned, no command; its snapshots as a new preset's, none visited but the first. */
        fun empty(): Preset {
            var p = sample()
            for (b in p.blocks) {
                val cell = b.cell
                p = p.withoutAssignments(cell).withoutBlock(cell)
            }
            // what moved a value of the split, the merge or an end of the path
            while (true) { val c = p.controllers.firstOrNull { !it.bypass } ?: break; p = p.withController(c.cell, c.param, 0, c.min, c.max, c.min, "", c.part) }
            for (c in p.commands) if (c.type != 0) p = p.withCommand(c.slot, 0, emptyList())
            return p.withNewSnapshots()
        }
    }
}
