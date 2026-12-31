package br.app.hxpad.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A preset as the unit hands it over (the edit buffer, editor command 0x16) and takes it (0x15): the string "l6-helix", a 48-byte
 * table of offsets, and one map of sections. Section 0's key 22 is the grid: 20 cells, the Input at 0, row A's eight at 1..8,
 * the Output at 9, the Split at 10, row B's eight at 11..18, the Merge at 19.
 */
class Preset(val magic: Mp.Str, val sections: Mp.Map) {

    /** A processing block of the grid. */
    data class Block(val row: Int, val column: Int, val model: Int, val secondModel: Int, val kind: Int, val on: Boolean,
                     /** all its values; the first `shown` are the knobs the unit shows */
                     val values: List<Mp>, val shown: Int,
                     /** the values of the second model of an amp with its cab, or of a pair of cabs; empty for one model */
                     val second: List<Mp> = emptyList()) {
        /** its cell in the grid, as the unit's commands name it */
        val cell: Int get() = cell(row, column)
    }

    val grid: List<Mp> get() = sections[0]?.map?.get(22)?.list ?: throw ProtocolException("the preset has no grid")

    val blocks: List<Block>
        get() = buildList {
            for ((row, cells) in listOf(ROW_A, ROW_B).withIndex()) for ((column, cell) in cells.withIndex()) {
                val e = grid[cell].map ?: continue
                val body = e[20]?.map ?: continue
                if (e[19]?.long == EMPTY) continue
                val model = body[24]?.map
                // a looper's cell (kind 7) keeps its one model and its values where the split and the merge keep theirs
                val vals = (if (model == null) body[7] else body[11])?.map
                add(Block(row, column, (if (model == null) body[8] else model[25])?.long?.toInt() ?: -1, model?.get(26)?.long?.toInt() ?: -1,
                    body[9]?.long?.toInt() ?: 0, (body[10] as? Mp.Bool)?.value ?: true,
                    vals?.get(4)?.list ?: emptyList(), vals?.get(3)?.long?.toInt() ?: 0, body[12]?.map?.get(4)?.list ?: emptyList()))
            }
        }

    /** This preset with the value at `index` of the block in (row, column) replaced; the value keeps its type. `part` 1 is the block's second model. */
    fun withValue(row: Int, column: Int, index: Int, value: Mp, part: Int = 0): Preset {
        val cell = cell(row, column)
        val e = grid[cell].map ?: throw ProtocolException("no block there")
        val body = e[20]?.map ?: throw ProtocolException("no block there")
        val key = if (part == 1) 12L else 11L
        val vals = body[key]?.map ?: throw ProtocolException("the block has no values")
        val list = vals[4] as? Mp.Arr ?: throw ProtocolException("the block has no values")
        val old = list.items.getOrNull(index) ?: throw ProtocolException("the block has no value $index")
        if (old::class != value::class) throw ProtocolException("value $index is a ${old::class.simpleName}, not a ${value::class.simpleName}")
        val newList = list.copy(items = list.items.toMutableList().also { it[index] = value })
        val newCell = e.with(20, body.with(key, vals.with(4, newList)))
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = newCell }))))
    }

    /**
     * This preset without the values a firmware with fewer knobs would refuse a block for: `extra` says which of a block's
     * values those are ([Firmware.extra]), or null. Line 6's loader takes a block with a value too many for no block at all
     * and leaves the whole preset empty. A preset where a footswitch, a pedal or a snapshot moves one of those values is
     * given back as it is: what hangs on it cannot be taken away unseen.
     */
    fun fitted(extra: (model: Int, kind: Int, values: List<Mp>, second: Boolean) -> IntRange?): Preset {
        var p = this
        for (b in blocks) for (part in 0..1) {
            val sent = if (part == 1) b.second else b.values
            val cut = extra(if (part == 1) b.secondModel else b.model, b.kind, sent, part == 1) ?: continue
            val cell = b.cell
            if (controllers.any { !it.bypass && it.cell == cell && it.part == part && it.param in cut }) return this
            p = p.withoutValues(cell, if (part == 1) 12L else 11L, cut)
        }
        return p
    }

    private fun withoutValues(cell: Int, key: Long, cut: IntRange): Preset {
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[cell].map!!
        val body = e[20]!!.map!!
        val vals = body[key]?.map ?: return this
        val list = vals[4] as? Mp.Arr ?: return this
        var kept: Mp.Map = vals.with(4, list.copy(items = list.items.filterIndexed { i, _ -> i !in cut }))
        // the record says how many values it has and how many of them are shown: a count that does not match leaves the preset empty
        val all = vals[2]
        if (all is Mp.Int) kept = kept.with(2, Mp.Int(all.value - cut.count()))
        val shown = vals[3]
        if (shown is Mp.Int && shown.value > cut.first) kept = kept.with(3, Mp.Int(shown.value - minOf(shown.value - cut.first, cut.count().toLong())))
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = e.with(20, body.with(key, kept)) }))))
    }

    /**
     * Whether HXtra's More Blocks takes no whole preset while the unit holds this one: a block on the second row, and either two
     * blocks in one column or the rows in series (bit 0x10 of the routing byte, field 21).
     */
    /**
     * How HXtra's More Blocks runs the two rows (the high half of the routing byte, field 21; Line 6's firmware writes 0):
     * [PARALLEL] as stock, the second row between the split and the merge; [SERIAL] the second row after the first, one chain
     * of up to sixteen; [TAIL] parallel up to the merge, then the first row's cells past it and the second row's after them.
     */
    val rows: Int get() = (((sections[0]?.map?.get(21)?.long ?: 0L) shr 4) and 0xfL).toInt().takeIf { it == SERIAL || it == TAIL } ?: PARALLEL

    /** This preset with the block at `cell` on or off. */
    fun withOn(cell: Int, on: Boolean): Preset {
        val e = grid.getOrNull(cell)?.map ?: return this
        val body = e[20]?.map ?: return this
        if (body[10] !is Mp.Bool) return this
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = e.with(20, body.with(10, Mp.Bool(on))) }))))
    }

    /** This preset with each block that [other] has too (the same model in the same cell) on or off and at the values it has there. */
    fun withPlayOf(other: Preset): Preset = blocks.fold(this) { p, b ->
        val o = other.blocks.firstOrNull { it.cell == b.cell && it.model == b.model && it.secondModel == b.secondModel } ?: return@fold p
        var q = if (o.on != b.on) p.withOn(b.cell, o.on) else p
        o.values.forEachIndexed { i, v -> if (b.values.getOrNull(i) != v) q = runCatching { q.withValue(b.row, b.column, i, v) }.getOrDefault(q) }
        o.second.forEachIndexed { i, v -> if (b.second.getOrNull(i) != v) q = runCatching { q.withValue(b.row, b.column, i, v, 1) }.getOrDefault(q) }
        q
    }.let { p -> ENDS.filter { routing(it)?.model == other.routing(it)?.model }.fold(p) { q, c ->
        other.pathValues(c).foldIndexed(q) { i, r, v -> if (r.pathValues(c).getOrNull(i) == v) r else runCatching { r.withPathValue(c, i, v) }.getOrDefault(r) } } }

    /** The values of whatever is in a grid cell: a block's, the input's (0), the output's (9), the split's (10) or the merge's (19). */
    fun pathValues(cell: Int): List<Mp> = when (cell) {
        0, 9 -> endValues(cell)
        SPLIT, MERGE -> routing(cell)?.values ?: emptyList()
        else -> blocks.firstOrNull { it.cell == cell }?.values ?: emptyList()
    }

    /** This preset with one value of those ([pathValues]) replaced; the value keeps its type. */
    fun withPathValue(cell: Int, index: Int, value: Mp): Preset {
        val old = pathValues(cell).getOrNull(index) ?: throw ProtocolException("cell $cell has no value $index")
        if (old::class != value::class) throw ProtocolException("value $index is a ${old::class.simpleName}, not a ${value::class.simpleName}")
        if (cell == 0 || cell == 9) return withEndValues(cell, endValues(cell).toMutableList().also { it[index] = value })
        if (cell != SPLIT && cell != MERGE) return blocks.first { it.cell == cell }.let { withValue(it.row, it.column, index, value) }
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[cell].map!!; val body = e[20]!!.map!!; val key = if (cell == SPLIT) 15L else 17L
        val part = body[key]!!.map!!; val params = part[7]!!.map!!; val list = params[4] as Mp.Arr
        val now = e.with(20, body.with(key, part.with(7, params.with(4, list.copy(items = list.items.toMutableList().also { it[index] = value })))))
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = now }))))
    }

    /**
     * This preset with what a snapshot keeps of its own as [first] has it: the on and off of each block the snapshots
     * follow, and each value the snapshots move. For a document made while a snapshot of HXtra's second bank played, on its
     * way into the edit buffer, which is the first bank's.
     */
    fun withOwnOf(first: Preset): Preset {
        val moved = controllers.filter { it.source == 9 && !it.bypass }.map { Triple(it.cell, it.part, it.param) }.toSet()
        // a block that stands in another cell there is the same one, moved: what it has of its own is there
        val left = first.blocks.filter { o -> blocks.none { it.cell == o.cell } }.toMutableList()
        val stood = blocks.filter { b -> first.blocks.none { it.cell == b.cell } }.mapNotNull { b ->
            left.firstOrNull { it.model == b.model && it.secondModel == b.secondModel }?.let { o -> left -= o; b.cell to o } }.toMap()
        return blocks.fold(this) { p, b ->
            val o = first.blocks.firstOrNull { it.cell == b.cell && it.model == b.model && it.secondModel == b.secondModel } ?: stood[b.cell] ?: return@fold p
            var q = if (snapshotFollows(b.cell) && o.on != b.on) p.withOn(b.cell, o.on) else p
            for ((cell, part, index) in moved) if (cell == b.cell) (if (part == 1) o.second else o.values).getOrNull(index)?.let { v -> q = runCatching { q.withValue(b.row, b.column, index, v, part) }.getOrDefault(q) }
            q
        }.let { p -> moved.filter { it.first in ENDS && routing(it.first)?.model == first.routing(it.first)?.model }.fold(p) { q, (cell, _, index) ->
            first.pathValues(cell).getOrNull(index)?.let { v -> runCatching { q.withPathValue(cell, index, v) }.getOrNull() } ?: q } }.withSnapshotsOf(first, stood.mapValues { it.value.cell })
    }

    /**
     * With what each snapshot of the first bank has as [first] says it, not as it was when this document was read: a snapshot
     * takes what was changed in it when it is left, which can be after that. [stood]: where in [first] the block of a cell is.
     * What only this one has, a block or a value assigned, stays as it is here.
     */
    private fun withSnapshotsOf(first: Preset, stood: Map<Int, Int>): Preset {
        fun there(cell: Int) = stood[cell] ?: cell
        val same = blocks.filter { b -> first.blocks.any { it.cell == there(b.cell) && it.model == b.model && it.secondModel == b.secondModel } }.map { it.cell }
        // what a pedal moves stands where the pedal does, and is no snapshot's
        fun Controller.recalled() = !bypass && source != 1 && source != 2
        val given = controllers.filter { it.recalled() }.mapNotNull { c -> if (c.cell !in ENDS && c.cell !in same) null
            else first.controllers.firstOrNull { it.recalled() && it.cell == there(c.cell) && it.part == c.part && it.param == c.param }?.let { c.index to it.index } }
        return snapshots.indices.filter { it in first.snapshots.indices }.fold(this) { p, n ->
            val states = first.snapshotStates(n)
            var q = if (p.snapshots[n].valid != first.snapshots[n].valid) p.withSnapshotValid(n, first.snapshots[n].valid) else p
            for (c in same) states.getOrNull(there(c))?.let { if (q.snapshotStates(n).getOrNull(c) != it) q = q.withSnapshotState(n, c, it) }
            for ((here, its) in given) first.snapshotValue(n, its)?.first?.let { v -> if (q.snapshotValue(n, here)?.first != v) q = runCatching { q.withSnapshotValue(n, here, v) }.getOrDefault(q) }
            q
        }
    }

    /**
     * This preset after what the unit said on its notify stream, in that order: a value of a block, of an end of the path, of
     * the split or of the merge (0x1e) and a block on or
     * off (0x31), each under the cell it names. Anything else it says, and a value this document has no place for, is let be.
     */
    fun following(notices: List<Mp>): Preset = notices.fold(this) { p, n ->
        val m = n.map ?: return@fold p
        val inner = m[0x6a]?.map?.get(0x6a)?.map ?: return@fold p
        val cell = inner[0x62]?.long?.toInt() ?: return@fold p
        if (cell in ENDS) return@fold if (m[0x69]?.long?.toInt() != 0x1e) p else runCatching { p.withPathValue(cell, inner[0x1c]!!.long!!.toInt(), inner[0x77]!!) }.getOrDefault(p)
        val b = p.blocks.firstOrNull { it.cell == cell } ?: return@fold p
        when (m[0x69]?.long?.toInt()) {
            0x31 -> (inner[0x3b] as? Mp.Bool)?.let { p.withOn(cell, it.value) } ?: p
            0x1e -> runCatching { p.withValue(b.row, b.column, inner[0x1c]!!.long!!.toInt(), inner[0x77]!!, inner[0x1a]?.long?.toInt() ?: 0) }.getOrDefault(p)
            else -> p
        }
    }

    /** This preset with its rows run that way ([rows]); the low half of the routing byte, Line 6's own, is kept. */
    fun withRows(rows: Int): Preset {
        val s0 = sections[0]!!.map!!
        val low = (s0[21]?.long ?: 0L) and 0xfL
        return Preset(magic, sections.with(0, s0.with(21, Mp.Int(low or (rows.toLong() shl 4)))))
    }

    /**
     * This preset with its rows run another way, as the unit's own Lower Knob leaves it: in series the merge is at the end;
     * back in parallel it stays there, and the split and the merge have every block of the second row between them, those
     * of a tail too.
     */
    fun runningRows(rows: Int): Preset {
        if (ownSend && rows != PARALLEL) return withOwnSend(false).runningRows(rows)
        val low = blocks.filter { it.row == 1 }.map { it.cell - 10 }
        var p = withRows(rows)
        val merge = routingPosition(MERGE)
        if (merge != 9 && (rows == SERIAL || rows == PARALLEL && low.any { it >= merge })) p = p.withRoutingPosition(MERGE, 9)
        val first = low.minOrNull()
        if (rows == PARALLEL && first != null && routingPosition(SPLIT) > first) p = p.withRoutingPosition(SPLIT, first)
        return p
    }

    val keepsOthersOut: Boolean get() = blocks.any { it.row == 1 } &&
        (blocks.groupBy { it.column }.any { it.value.size > 1 } || rows != PARALLEL)

    /** This preset with the grid cell emptied: written back, the unit drops the block. */
    fun withoutBlock(cell: Int): Preset {
        if (cell !in ROW_A && cell !in ROW_B) throw ProtocolException("cell $cell holds no block")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val empty = (g.items[cell].map ?: throw ProtocolException("no cell $cell")).with(19, Mp.Int(EMPTY)).with(20, Mp.Nil)
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = empty }))))
    }

    /**
     * This preset with the split and the merge off and at the ends when nothing is on the second row, as a unit leaves them. One that
     * says they are on with no block there is taken by nobody: HXtra with More Blocks says yes and empties its edit buffer (seen on a
     * unit, 26/12/2026: the last block of the second row taken out, with a cell free on the first).
     */
    fun withRowClosed(): Preset {
        if (blocks.any { it.row == 1 }) return this
        if (sendB != 0) return withSendB(0, emptyList()).withRowClosed()
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val items = g.items.toMutableList()
        var open = false
        for (c in listOf(SPLIT, MERGE)) {
            val e = items.getOrNull(c)?.map ?: continue
            val body = e[20]?.map ?: continue
            if ((body[18] as? Mp.Bool)?.value != true) continue
            val key = if (c == SPLIT) 15L else 17L
            val part = body[key]?.map ?: continue
            items[c] = e.with(20, body.with(key, part.with(13, Mp.Int(0))).with(18, Mp.Bool(false)))
            open = true
        }
        return if (open) Preset(magic, sections.with(0, s0.with(22, g.copy(items = items)))) else this
    }

    /**
     * The split (cell 10) or the merge (cell 19): its model and values. They matter while the second row holds a block; the
     * cell's own flag (key 18) is not that: a unit leaves it false in a preset just given its first block there.
     */
    data class Routing(val model: Int, val values: List<Mp>)

    fun routing(cell: Int): Routing? {
        val body = grid.getOrNull(cell)?.map?.get(20)?.map ?: return null
        val part = body[if (cell == SPLIT) 15 else 17]?.map ?: return null
        return Routing(part[8]?.long?.toInt() ?: return null, part[7]?.map?.get(4)?.list ?: emptyList())
    }

    /** This preset with another kind of split, its values the ones given (the model's own defaults). */
    fun withSplit(model: Int, values: List<Mp>): Preset = withRouting(SPLIT, model, values)

    /** This preset with the split (cell 10) or the merge (19) of that model, with those values. A preset with nothing in the second row keeps them too. */
    fun withRouting(at: Int, model: Int, values: List<Mp>): Preset {
        val what = if (at == SPLIT) "split" else "merge"; val key = if (at == SPLIT) 15L else 17L
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[at].map ?: throw ProtocolException("the preset has no $what")
        val body = e[20]?.map ?: throw ProtocolException("the preset has no $what")
        val part = body[key]?.map ?: throw ProtocolException("the preset has no $what")
        val n = Mp.Int(values.size.toLong())
        val params = (part[7]?.map ?: Mp.map()).with(2, n).with(3, n).with(4, Mp.Arr(values))
        val cell = e.with(20, body.with(key, part.with(8, Mp.Int(model.toLong(), 0xcd)).with(7, params)))
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[at] = cell }))))
    }

    /** Where the first row's input comes from: a place in INPUTS. */
    val inputSource: Int get() = grid.getOrNull(0)?.map?.get(20)?.map?.get(5)?.long?.toInt() ?: 1

    fun withInputSource(source: Int): Preset {
        if (source !in 0..7) throw ProtocolException("no input $source")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[0].map ?: throw ProtocolException("the preset has no input")
        val body = e[20]?.map ?: throw ProtocolException("the preset has no input")
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[0] = e.with(20, body.with(5, Mp.Int(source.toLong()))) }))))
    }

    /** The values of the input (cell 0: gate on, threshold, decay) or of the output (cell 9: pan, level). */
    fun endValues(cell: Int): List<Mp> = grid.getOrNull(cell)?.map?.get(20)?.map?.get(7)?.map?.get(4)?.list ?: emptyList()

    /** This preset with other values at the input (cell 0) or the output (cell 9): as many as it holds, each of the type it has. */
    fun withEndValues(cell: Int, values: List<Mp>): Preset {
        if (cell != 0 && cell != 9) throw ProtocolException("cell $cell is no end of the path")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[cell].map ?: throw ProtocolException("no cell $cell")
        val body = e[20]?.map ?: throw ProtocolException("no cell $cell")
        val vals = body[7]?.map ?: throw ProtocolException("cell $cell has no values")
        val list = vals[4] as? Mp.Arr ?: throw ProtocolException("cell $cell has no values")
        if (values.size != list.items.size || values.zip(list.items).any { (a, b) -> a::class != b::class }) throw ProtocolException("not the values cell $cell holds")
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = e.with(20, body.with(7, vals.with(4, list.copy(items = values)))) }))))
    }

    /**
     * What a footswitch does in this preset: a node of section 3's key 8, which holds one list a footswitch (FS1..FS5; an
     * empty one is nil). kind 1 turns the block at `cell` on and off, kind 2 steps a value of it between two ends.
     */
    data class Switch(val switch: Int, val place: Int, val kind: Int, val cell: Int, val label: String, val custom: String, val momentary: Boolean,
                      /** 0 the category's own colour, else a place in COLOURS */
                      val colour: Int = 0,
                          /** the value it steps (kind 2), and of which of the block's models */
                          val param: Int = -1, val part: Int = 0,
                          /** whether it is lit as the preset loads, and the LED's colour then (red, green, blue in one number) */
                          val lit: Boolean = false, val led: Int = 0)

    val switches: List<Switch>
        get() = sections[3]?.map?.get(8)?.list.orEmpty().flatMapIndexed { fs, l ->
            l.list.orEmpty().mapNotNull { n ->
                val node = n.map ?: return@mapNotNull null
                val look = node[11]?.map ?: return@mapNotNull null
                Switch(fs, node[10]?.long?.toInt() ?: 0, look[0]?.long?.toInt() ?: 0, look[8]?.long?.toInt() ?: 0, text(look[5]),
                    if ((node[13] as? Mp.Bool)?.value == true) text(node[14]) else "", (node[12] as? Mp.Bool)?.value ?: false,
                    if ((node[15] as? Mp.Bool)?.value == true) node[16]?.long?.toInt() ?: 0 else 0,
                    look[9]?.map?.get(29)?.long?.toInt() ?: -1, look[9]?.map?.get(28)?.long?.toInt() ?: 0, (look[7] as? Mp.Bool)?.value ?: false, look[6]?.long?.toInt() ?: 0)
            }
        }

    /** This preset with that thing a footswitch holds in the first place, which names and colours it; what was there takes the place it had. */
    fun withFirst(s: Switch): Preset {
        if (s.place == 0) return this
        val s3 = sections[3]?.map ?: throw ProtocolException("the preset has no footswitch section")
        val lists = s3[8] as? Mp.Arr ?: throw ProtocolException("the preset has no footswitch lists")
        val out = lists.items.mapIndexed { fs, l -> if (fs != s.switch || l !is Mp.Arr) l else l.copy(items = l.items.map { n ->
            when (n.map?.get(10)?.long) { s.place.toLong() -> n.map!!.with(10, Mp.Int(0)); 0L -> n.map!!.with(10, Mp.Int(s.place.toLong())); else -> n } }) }
        return Preset(magic, sections.with(3, s3.with(8, lists.copy(items = out))))
    }

    /** This preset with the footswitch's own name (empty: what it does names it) and colour (0: the category's) on all it holds. */
    fun withSwitchLook(switch: Int, label: String, colour: Int): Preset {
        val s3 = sections[3]?.map ?: throw ProtocolException("the preset has no footswitch section")
        val lists = s3[8] as? Mp.Arr ?: throw ProtocolException("the preset has no footswitch lists")
        if (colour !in COLOURS.indices) throw ProtocolException("no colour $colour")
        val out = lists.items.mapIndexed { fs, l ->
            if (fs != switch || l !is Mp.Arr) l
            else l.copy(items = l.items.map { n ->
                n.map?.with(13, Mp.Bool(label.isNotEmpty()))?.with(14, Mp.Str(label.take(16) + "\u0000"))?.with(15, Mp.Bool(colour != 0))?.with(16, Mp.Int(colour.toLong())) ?: n
            })
        }
        return Preset(magic, sections.with(3, s3.with(8, lists.copy(items = out))))
    }

    /** This preset with the snapshot's LED colour: 0 the unit's own choice, else a place in COLOURS. */
    fun withSnapshotName(index: Int, name: String): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        var r = snaps.items.getOrNull(index)?.map ?: throw ProtocolException("no snapshot ${index + 1}")
        r = r.with(4, Mp.Str(name.take(10) + "\u0000"))
        if (r[14] is Mp.Bool) r = r.with(14, Mp.Bool(true))
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also { it[index] = r }))))
    }

    fun withSnapshotColour(index: Int, colour: Int): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        if (colour !in COLOURS.indices) throw ProtocolException("no colour $colour")
        val r = snaps.items.getOrNull(index)?.map ?: throw ProtocolException("no snapshot ${index + 1}")
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also { it[index] = r.with(12, Mp.Int(colour.toLong())) }))))
    }

    /** Where the second row goes out by itself: 0 nowhere (it comes back at the merge), [SEND] the Send jacks. */
    private val sendB: Int get() = grid.getOrNull(MERGE)?.map?.get(20)?.map?.get(16)?.map?.get(6)?.long?.toInt() ?: 0

    /**
     * Whether the second row does not come back to the first but goes out by the Send jacks, as its own chain: the merge off and the
     * second row's own output on. A unit takes and keeps a preset written so (HXtra 3.80, 27/12/2026: the edit buffer read back);
     * an input of its own (key 14 of the split's cell, the split off) it did not take, by the Return nor by USB.
     */
    val ownSend: Boolean get() = sendB == SEND && blocks.any { it.row == 1 } && (grid[MERGE].map?.get(20)?.map?.get(18) as? Mp.Bool)?.value != true

    /** This preset with the second row going out by the Send jacks, or back to the first at the merge, which is where it was. */
    fun withOwnSend(on: Boolean): Preset {
        if (on == ownSend) return this
        if (blocks.none { it.row == 1 }) throw ProtocolException("nothing in the second row")
        if (on) return withSendB(SEND, listOf(Mp.F32(0.5f), Mp.F32(0f), Mp.Bool(true))).flagged(MERGE, false)
        val at = grid[MERGE].map!![20]!!.map!![17]?.map?.get(13)?.long?.toInt() ?: 0
        val back = withSendB(0, emptyList()).flagged(MERGE, true)
        return if (at > blocks.filter { it.row == 1 }.maxOf { it.cell - 10 }) back else back.withRoutingPosition(MERGE, 9)
    }

    /**
     * Path B's own output while it goes out by the Send: pan 0..1, level in dB and whether it is stereo (key 16 of the merge's
     * cell, entry 7: what [withOwnSend] writes and a unit gave back, HXtra 3.80, 27/12/2026). Empty while it joins at the mixer.
     */
    val sendValues: List<Mp> get() = grid.getOrNull(MERGE)?.map?.get(20)?.map?.get(16)?.map?.get(7)?.map?.get(4)?.list ?: emptyList()

    /** This preset with other values at path B's own output: as many as it has, each of the type it has. */
    fun withSendValues(values: List<Mp>): Preset {
        if (!ownSend) throw ProtocolException("path B has no output of its own")
        val now = sendValues
        if (values.size != now.size || values.zip(now).any { (a, b) -> a::class != b::class }) throw ProtocolException("not the values path B's output holds")
        return withSendB(SEND, values)
    }

    /** Which jacks the first row's output goes to, by its `select` (key 6 of cell 9): 1 is the Main outputs, as a unit's presets have it. */
    val outputSelect: Int get() = grid.getOrNull(9)?.map?.get(20)?.map?.get(6)?.long?.toInt() ?: 1

    private fun inEnd(cell: Int, change: (Mp.Map) -> Mp.Map): Preset {
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[cell].map ?: throw ProtocolException("no cell $cell")
        val body = e[20]?.map ?: throw ProtocolException("the preset has no split")
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = e.with(20, change(body)) }))))
    }
    private fun flagged(cell: Int, on: Boolean) = inEnd(cell) { it.with(18, Mp.Bool(on)) }
    private fun withSendB(select: Int, values: List<Mp>) = inEnd(MERGE) { b ->
        val n = Mp.Int(values.size.toLong())
        b.with(16, (b[16]?.map ?: Mp.map()).with(6, Mp.Int(select.toLong())).with(7, Mp.map(2L to n, 3L to n, 4L to Mp.Arr(values)))) }

    /** Where the split (cell 10) leaves the first row, or the merge (cell 19) comes back to it: before the first row's cell of that number; 9 is after the last. */
    fun routingPosition(cell: Int): Int {
        val body = grid.getOrNull(cell)?.map?.get(20)?.map
        // while the cell's flag is off the unit keeps both at the ends, whatever the numbers say
        if ((body?.get(18) as? Mp.Bool)?.value != true) return if (cell == SPLIT) 0 else 9
        return body[if (cell == SPLIT) 15 else 17]?.map?.get(13)?.long?.toInt() ?: 0
    }

    /**
     * This preset with the split or the merge at another place; both cells' flags go on, without which the unit keeps the ends.
     * Where the second row has its own output there is no merge to move, and it stays off.
     */
    fun withRoutingPosition(cell: Int, position: Int): Preset {
        if (position !in 0..9) throw ProtocolException("no position $position")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val items = g.items.toMutableList()
        for (c in if (ownSend) listOf(SPLIT) else listOf(SPLIT, MERGE)) {
            val e = items[c].map ?: throw ProtocolException("no cell $c")
            val body = e[20]?.map ?: throw ProtocolException("the preset has no split")
            val key = if (c == SPLIT) 15L else 17L
            val part = body[key]?.map ?: throw ProtocolException("the preset has no split")
            val at = if (c == cell) position else routingPosition(c)
            items[c] = e.with(20, body.with(key, part.with(13, Mp.Int(at.toLong()))).with(18, Mp.Bool(true)))
        }
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = items))))
    }

    /** The footswitch that turns the block at `cell` on and off, or -1. */
    fun bypassSwitch(cell: Int): Int = switches.firstOrNull { it.kind == 1 && it.cell == cell }?.switch ?: -1

    /**
     * This preset with the on/off of the block at `cell` given to footswitch `switch` (0..4), or to none (-1). The node is
     * written as the unit writes it: the model's name, its category's colour (bright while the block is on) and lit as the
     * block is. A footswitch's nodes keep distinct places: two with the same place have frozen a unit as the preset loaded.
     */
    fun withBypass(cell: Int, switch: Int, label: String, colour: Pair<Int, Int>, momentary: Boolean = false): Preset {
        val s3 = sections[3]?.map ?: throw ProtocolException("the preset has no footswitch section")
        val lists = s3[8] as? Mp.Arr ?: throw ProtocolException("the preset has no footswitch lists")
        if (switch >= lists.items.size) throw ProtocolException("no footswitch ${switch + 1}")
        val on = blocks.firstOrNull { it.cell == cell }?.on ?: throw ProtocolException("no block at cell $cell")
        val out = lists.items.mapIndexed { fs, l ->
            val kept = l.list.orEmpty().filterNot { n -> n.map?.get(11)?.map?.let { it[0]?.long == 1L && it[8]?.long == cell.toLong() } == true }
            val nodes = if (fs != switch) kept else {
                if (kept.size >= NODES) throw ProtocolException("footswitch ${fs + 1} already holds $NODES assignments", ProtocolException.Limit.SWITCH_FULL, fs + 1)
                val place = (0 until NODES).first { p -> kept.none { it.map?.get(10)?.long == p.toLong() } }
                kept + Mp.map(
                    10L to Mp.Int(place.toLong()),
                    11L to Mp.map(0L to Mp.Int(1), 5L to Mp.Str(label.take(16) + "\u0000"), 6L to Mp.Int((if (on) colour.first else colour.second).toLong()),
                        7L to Mp.Bool(on), 8L to Mp.Int(cell.toLong()), 2L to Mp.Int(0)),
                    12L to Mp.Bool(momentary), 14L to Mp.Str("\u0000"), 13L to Mp.Bool(false), 16L to Mp.Int(0), 15L to Mp.Bool(false))
            }
            if (nodes.isEmpty()) Mp.Nil else if (l is Mp.Arr) l.copy(items = nodes) else Mp.Arr(nodes)
        }
        return Preset(magic, sections.with(3, s3.with(8, lists.copy(items = out))))
    }

    /**
     * What moves a value in this preset (section 4, one list a source): an expression pedal (1, 2), a footswitch that steps
     * between the two ends (3..7 for FS1..FS5, each with a node of its own on the footswitch) or the snapshots (9). `index`
     * numbers the preset's controllers from 0 with no gap; each snapshot keeps a value at that place of its table.
     */
    data class Controller(val source: Int, val index: Int, val cell: Int, val param: Int, val min: Mp, val max: Mp,
                          /** true when it turns the block on and off instead of moving a value (the entry's key 4 is 2) */
                          val bypass: Boolean = false,
                          /** the source's own number: a MIDI CC's (source 8) */
                          val number: Int = 0,
                          /** 1 when the value is of the block's second model (the cab of an amp, the second cab of a pair) */
                          val part: Int = 0)

    val controllers: List<Controller>
        get() = sections[4]?.list.orEmpty().flatMapIndexed { source, l ->
            l.list.orEmpty().mapNotNull { e ->
                val c = e.map?.get(1)?.map ?: return@mapNotNull null
                Controller(source, e.map?.get(0)?.long?.toInt() ?: return@mapNotNull null, c[5]?.long?.toInt() ?: 0,
                    c[6]?.map?.get(29)?.long?.toInt() ?: 0, c[2] ?: Mp.Nil, c[3] ?: Mp.Nil, c[4]?.long == 2L, c[1]?.long?.toInt() ?: 0,
                    c[6]?.map?.get(28)?.long?.toInt() ?: 0)
            }
        }

    /**
     * This preset without that controller: its entry, a value's footswitch node, and what every snapshot keeps for it, the
     * numbers and the entries after it closing the gap.
     */
    fun without(old: Controller): Preset {
        val lists = sections[4] as? Mp.Arr ?: throw ProtocolException("the preset has no controllers section")
        val s3 = sections[3]?.map ?: throw ProtocolException("the preset has no footswitch section")
        val nodes = s3[8] as? Mp.Arr ?: throw ProtocolException("the preset has no footswitch lists")
        fun Mp.Arr.keeping(keep: (Mp) -> Boolean) = copy(items = items.map { l ->
            val kept = l.list.orEmpty().filter(keep)
            if (kept.isEmpty()) Mp.Nil else if (l is Mp.Arr) l.copy(items = kept) else Mp.Arr(kept) })
        val left = lists.keeping { it.map?.get(0)?.long?.toInt() != old.index }
        val feet = if (old.bypass) nodes else nodes.keeping { n -> n.map?.get(11)?.map?.let { it[0]?.long == 2L && it[8]?.long == old.cell.toLong() && it[9]?.map?.get(29)?.long == old.param.toLong() &&
            (it[9]?.map?.get(28)?.long ?: 0L) == old.part.toLong() } != true }
        val rest = numbers().filter { it != old.index }
        return Preset(magic, sections.with(4, left).with(3, s3.with(8, feet))).numbered(rest.associateWith { if (it > old.index) it - 1 else it })
    }

    /**
     * This preset with its controllers numbered from 0 with no gap, and the snapshots' values one after another ([tidy]). The unit
     * leaves a gap in the numbers itself when its own command takes an assignment away, and of a document with one it does not
     * apply the last controller, in any snapshot (seen on a unit, 26/12/2026).
     */
    fun dense(): Preset {
        val now = numbers().sorted()
        if (now == now.indices.toList() || now.distinct().size != now.size) return tidy()
        return numbered(now.withIndex().associate { it.value to it.index })
    }
    private fun numbers() = sections[4]?.list.orEmpty().flatMap { l -> l.list.orEmpty().mapNotNull { e -> e.map?.takeIf { it[1]?.map != null }?.get(0)?.long?.toInt() } }

    /**
     * This preset with each snapshot's table of values as the unit has it: one entry for each controller that moves a value, one
     * after another from the first place, and their count beside the snapshots (key 8). An on/off has a number and no entry, so an
     * entry is known by the number in it and not by its place (kazt81, issue 7, and seen on a unit, 30/12/2026). Of a document with a
     * place left free among them, as HXpad wrote until 0.1.589 after an on/off, the unit refuses to recall any snapshot.
     */
    fun tidy(): Preset {
        val own = controllers.filter { !it.bypass }.map { it.index.toLong() }
        val s10 = sections[10]?.map ?: return this
        val rows = s10[10]?.list ?: return this
        if (own.distinct().size != own.size) return this
        val well = (s10[8] !is Mp.Int || s10[8]!!.long == own.size.toLong()) && rows.all { r -> r.map?.get(2)?.list?.let { l ->
            l.size < own.size || l.take(own.size).map { it.list?.getOrNull(1)?.long }.toSet() == own.toSet() } ?: true }
        return if (well) this else numbered(emptyMap())
    }

    /** The controllers under those numbers (one that is not named keeps its own), and each snapshot's table with what it has for them. */
    private fun numbered(to: Map<Int, Int>): Preset {
        val lists = sections[4] as Mp.Arr
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val entries = lists.copy(items = lists.items.map { l -> if (l !is Mp.Arr) l else l.copy(items = l.items.map { e ->
            val i = e.map?.get(0)?.long?.toInt(); val n = to[i]; if (n == null || n == i) e else e.map!!.with(0, Mp.Int(n.toLong())) }) })
        val own = controllers.filter { !it.bypass }
        val tables = snaps.copy(items = snaps.items.map { r ->
            val table = r.map?.get(2) as? Mp.Arr ?: return@map r
            val found = own.mapNotNull { c ->
                val at = table.items.indexOfFirst { it.list?.getOrNull(1)?.long == c.index.toLong() }
                // one with no entry starts as the preset has it
                val e = table.items.getOrNull(at) as? Mp.Arr ?: Mp.Arr(listOf(Mp.Bool(false), Mp.Int(c.index.toLong()), held(c) ?: return@mapNotNull null))
                val n = to[c.index] ?: c.index
                (if (at < 0) table.items.size else at) to if (n == c.index) e else e.copy(items = listOf(e.items[0], Mp.Int(n.toLong()), e.items[2]))
            }.sortedBy { it.first }.map { it.second }
            if (found.size > table.items.size) throw ProtocolException("the preset already holds $UNUSED controllers", ProtocolException.Limit.CONTROLLERS_FULL, UNUSED.toInt())
            r.map!!.with(2, table.copy(items = found + List(table.items.size - found.size) { Mp.Arr(listOf(Mp.Bool(false), Mp.Int(UNUSED), Mp.Nil)) }))
        })
        val counted = if (s10[8] is Mp.Int) s10.with(8, Mp.Int(own.size.toLong(), (s10[8] as Mp.Int).format)) else s10
        return Preset(magic, sections.with(4, entries).with(10, counted.with(10, tables)))
    }
    /** what the value a controller moves is now */
    private fun held(c: Controller): Mp? = (if (c.part == 1) blocks.firstOrNull { it.cell == c.cell }?.second else pathValues(c.cell))?.getOrNull(c.param)

    /**
     * This preset with the value `param` of the block at `cell` moved by `source` between `min` and `max`, or by nothing
     * (source 0). What moved it before is taken away first: its entry, its footswitch node, and what every
     * snapshot keeps for it, the controllers after it closing the gap. `current` is the value the snapshots start with. `part` is 1
     * for a value of the block's second model (a unit's own preset carries it twice in the entry, under keys 28 and 7).
     * `lit` is a footswitch's state as the preset loads: lit, the value is at `max`.
     */
    fun withController(cell: Int, param: Int, source: Int, min: Mp, max: Mp, current: Mp, label: String, part: Int = 0, lit: Boolean = false, momentary: Boolean = false): Preset {
        if (source != 0 && source !in SOURCES) throw ProtocolException("no controller source $source")
        val from = (controllers.firstOrNull { it.cell == cell && it.param == param && it.part == part && !it.bypass }?.let(::without) ?: this).let { if (source == 0) it else it.dense() }
        var lists = (from.sections[4] as? Mp.Arr ?: throw ProtocolException("the preset has no controllers section"))
        val s3 = from.sections[3]?.map ?: throw ProtocolException("the preset has no footswitch section")
        var nodes = s3[8] as? Mp.Arr ?: throw ProtocolException("the preset has no footswitch lists")
        val s10 = from.sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        var snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")

        // the values there are already: a new one is put after them, and an on/off has none there (see [tidy])
        var values = from.controllers.count { !it.bypass }
        if (source != 0) {
            val index = lists.items.sumOf { it.list.orEmpty().size }
            if (index >= UNUSED) throw ProtocolException("the preset already holds $UNUSED controllers", ProtocolException.Limit.CONTROLLERS_FULL, UNUSED.toInt())
            if (source >= lists.items.size) throw ProtocolException("no controller source $source")
            val entry = Mp.map(0L to Mp.Int(index.toLong()), 1L to Mp.map(0L to Mp.Int(source.toLong()), 1L to Mp.Int(4), 2L to min, 3L to max, 4L to Mp.Int(0),
                5L to Mp.Int(cell.toLong()), 6L to Mp.map(28L to Mp.Int(part.toLong()), 29L to Mp.Int(param.toLong()), 41L to Mp.Bool(false)), 7L to Mp.Int(part.toLong()), 13L to Mp.Bool(false)))
            lists = lists.copy(items = lists.items.mapIndexed { i, l -> if (i != source) l else if (l is Mp.Arr) l.copy(items = l.items + entry) else Mp.Arr(listOf(entry)) })
            if (source in 3..7) {
                val fs = source - 3
                nodes = nodes.copy(items = nodes.items.mapIndexed { i, l ->
                    if (i != fs) return@mapIndexed l
                    val there = l.list.orEmpty()
                    if (there.size >= NODES) throw ProtocolException("footswitch ${fs + 1} already holds $NODES assignments", ProtocolException.Limit.SWITCH_FULL, fs + 1)
                    val place = (0 until NODES).first { p -> there.none { it.map?.get(10)?.long == p.toLong() } }
                    val node = Mp.map(10L to Mp.Int(place.toLong()),
                        11L to Mp.map(0L to Mp.Int(2), 5L to Mp.Str(label.take(16) + "\u0000"), 6L to Mp.Int(if (lit) VALUE_LIT else VALUE_UNLIT), 7L to Mp.Bool(lit), 8L to Mp.Int(cell.toLong()),
                            2L to Mp.Int(0), 9L to Mp.map(28L to Mp.Int(part.toLong()), 29L to Mp.Int(param.toLong()), 41L to Mp.Bool(false))),
                        12L to Mp.Bool(momentary), 14L to Mp.Str("\u0000"), 13L to Mp.Bool(false), 16L to Mp.Int(0), 15L to Mp.Bool(false))
                    if (l is Mp.Arr) l.copy(items = there + node) else Mp.Arr(listOf(node))
                })
            }
            snaps = snaps.copy(items = snaps.items.map { r ->
                val table = r.map?.get(2) as? Mp.Arr ?: return@map r
                r.map!!.with(2, table.copy(items = table.items.toMutableList().also { it[values] = Mp.Arr(listOf(Mp.Bool(false), Mp.Int(index.toLong()), current)) }))
            })
            values++
        }
        // beside its snapshots the unit keeps how many values they have (key 8, in every preset read from one)
        val counted = if (s10[8] is Mp.Int) s10.with(8, Mp.Int(values.toLong(), (s10[8] as Mp.Int).format)) else s10
        return Preset(magic, sections.with(4, lists).with(3, s3.with(8, nodes)).with(10, counted.with(10, snaps)))
    }

    /**
     * This preset with other ends for a controller it already has (one the unit made itself, as it does for a MIDI CC): only
     * the two ends change, each of the type the entry holds or the value has.
     */
    fun withControllerRange(cell: Int, param: Int, part: Int, min: Mp, max: Mp): Preset {
        val lists = sections[4] as? Mp.Arr ?: throw ProtocolException("the preset has no controllers section")
        var found = false
        val out = lists.items.map { l ->
            if (l !is Mp.Arr) l else l.copy(items = l.items.map { e ->
                val c = e.map?.get(1)?.map
                if (c == null || c[4]?.long == 2L || c[5]?.long != cell.toLong() || c[6]?.map?.get(29)?.long != param.toLong() || (c[6]?.map?.get(28)?.long ?: 0L) != part.toLong()) e
                else { found = true; e.map!!.with(1, c.with(2, min).with(3, max)) }
            })
        }
        if (!found) throw ProtocolException("nothing moves value $param of cell $cell")
        return Preset(magic, sections.with(4, lists.copy(items = out)))
    }

    /**
     * This preset with nothing assigned to the block at `cell`: its on/off taken from its footswitch, and every value of it
     * from what moved it. An on/off by MIDI CC is the unit's own to take away (it made it by a command of its own).
     */
    fun withoutAssignments(cell: Int): Preset {
        var q = this
        if (q.bypassSwitch(cell) >= 0) q = q.withBypass(cell, -1, "", 0 to 0)
        for (c in controllers.filter { it.cell == cell && !it.bypass }) q = q.withController(cell, c.param, 0, c.min, c.max, c.min, "", c.part)
        return q
    }

    /** Where a snapshot's table has the entry of the controller of that `index`: by the number in it, which need not be its place ([tidy]). */
    private fun entryOf(table: List<Mp>, index: Int) = if (index.toLong() == UNUSED) -1 else table.indexOfFirst { it.list?.getOrNull(1)?.long == index.toLong() }

    /** What a snapshot keeps for the controller of that `index`: its value, and whether its footswitch is lit. Null for one with no entry (an on/off has none). */
    fun snapshotValue(snapshot: Int, index: Int): Pair<Mp, Boolean>? {
        val table = sections[10]?.map?.get(10)?.list?.getOrNull(snapshot)?.map?.get(2)?.list ?: return null
        val slot = table.getOrNull(entryOf(table, index))?.list ?: return null
        return (slot.getOrNull(2) ?: return null) to ((slot[0] as? Mp.Bool)?.value ?: false)
    }

    /** This preset with the value a snapshot keeps for the controller of that `index` (one made by `withController`). */
    fun withSnapshotValue(snapshot: Int, index: Int, value: Mp, lit: Boolean = false): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val r = snaps.items.getOrNull(snapshot)?.map ?: throw ProtocolException("no snapshot ${snapshot + 1}")
        val table = r[2] as? Mp.Arr ?: throw ProtocolException("the snapshot has no table of values")
        val at = entryOf(table.items, index)
        val old = table.items.getOrNull(at)?.list ?: throw ProtocolException("no controller $index")
        if (old[2]::class != value::class) throw ProtocolException("controller $index holds a ${old[2]::class.simpleName}, not a ${value::class.simpleName}")
        val slot = (table.items[at] as Mp.Arr).copy(items = listOf(Mp.Bool(lit), old[1], value))
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also {
            it[snapshot] = r.with(2, table.copy(items = table.items.toMutableList().also { t -> t[at] = slot })) }))))
    }

    /**
     * A Command Center slot (section 2): 0..5 the six Instant commands, sent as the preset loads; 6..10 FS1..FS5; 11 and 12
     * EXP 1 and 2. `type` 0 is none; the six numbers are the type's own values, as the unit keeps them.
     */
    data class Command(val slot: Int, val type: Int, val values: List<Int>) {
        /**
         * A Snapshot command whose Press or Release is past Snapshot 3 (5), the last Line 6's firmware has. It reads the name of
         * a snapshot that is not there: with 8 an HX Stomp restarted, and a preset that has it may do so at each start
         * (measured by kazt81, wisemandenny/hxtra#104).
         */
        val pastSnapshots get() = pastSnapshots(type, values)
    }

    val commands: List<Command>
        get() {
            val s2 = sections[2]?.map ?: return emptyList()
            val types = s2[0]?.list ?: return emptyList()
            val params = s2[1]?.list ?: return emptyList()
            return types.mapIndexed { i, t -> Command(i, t.long?.toInt() ?: 0, params.getOrNull(i)?.list.orEmpty().drop(1).map { it.long?.toInt() ?: 0 }) }
        }

    /**
     * This preset with no footswitch still told of a command: the unit's own command for one puts such an entry (kind 3) there and
     * takes it away, but in a document whose commands were cleared it stays, and the footswitch goes on showing its name.
     */
    fun withoutCommandSwitches(): Preset {
        if (switches.none { it.kind == 3 }) return this
        val s3 = sections[3]!!.map!!
        val lists = s3[8] as Mp.Arr
        return Preset(magic, sections.with(3, s3.with(8, lists.copy(items = lists.items.map { l ->
            if (l !is Mp.Arr) l
            else l.items.filterNot { it.map?.get(11)?.map?.get(0)?.long == 3L }.let { if (it.isEmpty()) Mp.Nil else l.copy(items = it) }
        }))))
    }

    /**
     * This preset with a slot's command (type 0 clears it). Every snapshot keeps its own copy of a used slot's values in a
     * table whose used places come first; the slot's copy is put there, or taken out.
     */
    fun withCommand(slot: Int, type: Int, values: List<Int>): Preset {
        val s2 = sections[2]?.map ?: throw ProtocolException("the preset has no commands section")
        val types = s2[0] as? Mp.Arr ?: throw ProtocolException("the preset has no commands")
        val params = s2[1] as? Mp.Arr ?: throw ProtocolException("the preset has no commands")
        if (slot !in types.items.indices || type !in 0..21 || values.size > 6) throw ProtocolException("no such command")
        val none = types.items.size.toLong()
        // a number written as wide as the one it replaces, so a command put and taken away leaves the preset byte for byte
        fun like(old: Mp?, v: Long) = Mp.Int(v, (old as? Mp.Int)?.format ?: 0)
        val oldRow = params.items[slot].list.orEmpty()
        val six = (if (type == 0) emptyList() else values).let { it + List(6 - it.size) { 0 } }.mapIndexed { i, v -> like(oldRow.getOrNull(i + 1), v.toLong()) }
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val newSnaps = snaps.copy(items = snaps.items.map { r ->
            val table = r.map?.get(1) as? Mp.Arr ?: return@map r
            val used = table.items.filter { e -> e.list?.getOrNull(0)?.long.let { it != null && it != none && it != slot.toLong() } }
            val empty = table.items.firstOrNull { it.list?.getOrNull(0)?.long == none } ?: Mp.Arr(listOf(Mp.Int(none), Mp.Bool(false), Mp.Arr(List(7) { Mp.Int(0) })))
            val shape = empty.list!!
            val numbers = listOf(0L) + six.map { it.value }
            val mine = if (type == 0) emptyList() else listOf((empty as Mp.Arr).copy(items = listOf(like(shape[0], slot.toLong()), Mp.Bool(false),
                (shape[2] as Mp.Arr).copy(items = shape[2].list!!.mapIndexed { i, o -> like(o, numbers[i]) }))))
            val all = (used + mine).sortedBy { it.list!![0].long }
            if (all.size > table.items.size) throw ProtocolException("the snapshots hold no more commands", ProtocolException.Limit.COMMANDS_FULL)
            r.map!!.with(1, table.copy(items = all + List(table.items.size - all.size) { empty }))
        })
        val newS2 = s2.with(0, types.copy(items = types.items.toMutableList().also { it[slot] = like(types.items[slot], type.toLong()) }))
            .with(1, params.copy(items = params.items.toMutableList().also { it[slot] = (params.items[slot] as? Mp.Arr ?: Mp.Arr(emptyList())).copy(items = listOf<Mp>(like(oldRow.getOrNull(0), type.toLong())) + six) }))
        // and how many slots hold a command (key 7)
        val count = newS2[0]!!.list!!.count { it.long != 0L }
        val counted = if (s10[7] is Mp.Int) s10.with(7, Mp.Int(count.toLong(), (s10[7] as Mp.Int).format)) else s10
        return Preset(magic, sections.with(2, newS2).with(10, counted.with(10, newSnaps)))
    }

    /** The Command Center slots that call a snapshot the firmware does not have, by themselves or in one of the snapshots. */
    val commandsPastSnapshots: List<Int>
        get() = commands.filter { c -> c.pastSnapshots || c.type == SNAPSHOT_COMMAND &&
            sections[10]?.map?.get(10)?.list.orEmpty().indices.any { n -> snapshotCommand(n, c.slot)?.let { pastSnapshots(c.type, it) } == true } }.map { it.slot }

    /** The values a snapshot keeps for a Command Center slot in use (the type's own, as `Command.values`), or null. */
    fun snapshotCommand(snapshot: Int, slot: Int): List<Int>? =
        sections[10]?.map?.get(10)?.list?.getOrNull(snapshot)?.map?.get(1)?.list?.firstOrNull { it.list?.getOrNull(0)?.long == slot.toLong() }
            ?.list?.getOrNull(2)?.list?.drop(1)?.map { it.long?.toInt() ?: 0 }

    /** This preset with its commands sending what that snapshot keeps for them, as the unit has them once it is recalled (seen on one, 29/12/2026). */
    fun withCommandsOf(snapshot: Int): Preset {
        val s2 = sections[2]?.map ?: return this
        val rows = s2[1] as? Mp.Arr ?: return this
        val now = rows.copy(items = rows.items.mapIndexed { slot, row -> val kept = (row as? Mp.Arr)?.let { snapshotCommand(snapshot, slot) } ?: return@mapIndexed row
            row.copy(items = row.items.mapIndexed { i, o -> if (i == 0 || o !is Mp.Int) o else kept.getOrNull(i - 1)?.takeIf { it.toLong() != o.long }?.let { Mp.Int(it.toLong(), o.format) } ?: o }) })
        return if (now == rows) this else Preset(magic, sections.with(2, s2.with(1, now)))
    }

    /** Whether a snapshot keeps a slot's footswitch lit (the entry's second place, HX Edit's "@fs_enabled" of a snapshot's command). */
    fun snapshotCommandLit(snapshot: Int, slot: Int): Boolean =
        (sections[10]?.map?.get(10)?.list?.getOrNull(snapshot)?.map?.get(1)?.list?.firstOrNull { it.list?.getOrNull(0)?.long == slot.toLong() }?.list?.getOrNull(1) as? Mp.Bool)?.value ?: false

    /** This preset with a snapshot's own values for a slot that holds a command, and (when given) whether the slot's footswitch is lit there. */
    fun withSnapshotCommand(snapshot: Int, slot: Int, values: List<Int>, lit: Boolean? = null): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val r = snaps.items.getOrNull(snapshot)?.map ?: throw ProtocolException("no snapshot ${snapshot + 1}")
        val table = r[1] as? Mp.Arr ?: throw ProtocolException("the snapshot has no table of commands")
        val at = table.items.indexOfFirst { it.list?.getOrNull(0)?.long == slot.toLong() }
        if (at < 0 || values.size > 6) throw ProtocolException("no command in slot $slot")
        val e = table.items[at] as Mp.Arr
        val row = e.items[2] as Mp.Arr
        val numbers = listOf(row.items[0]) + row.items.drop(1).mapIndexed { i, o -> Mp.Int((values.getOrNull(i) ?: 0).toLong(), (o as? Mp.Int)?.format ?: 0) }
        val entry = e.copy(items = listOf(e.items[0], if (lit != null && e.items[1] is Mp.Bool) Mp.Bool(lit) else e.items[1], row.copy(items = numbers)))
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also {
            it[snapshot] = r.with(1, table.copy(items = table.items.toMutableList().also { t -> t[at] = entry })) }))))
    }

    private fun text(v: Mp?) = (v as? Mp.Str)?.text?.substringBefore('\u0000') ?: ""

    data class Snapshot(val name: String, val valid: Boolean, val colour: Int = 0,
                        /** the tempo the snapshot keeps for itself */
                        val tempo: Float = 120f,
                        /** whether its name is one its owner gave it */
                        val named: Boolean = false)

    /** The preset's snapshots, in order. */
    val snapshots: List<Snapshot>
        get() = sections[10]?.map?.get(10)?.list?.map { r ->
            Snapshot((r.map?.get(4) as? Mp.Str)?.text?.substringBefore('\u0000') ?: "", (r.map?.get(0) as? Mp.Bool)?.value ?: false, r.map?.get(12)?.long?.toInt() ?: 0,
                (r.map?.get(5) as? Mp.F32)?.value ?: 120f, (r.map?.get(14) as? Mp.Bool)?.value ?: false)
        } ?: emptyList()

    /**
     * This preset with its snapshots as a new preset's are: the names the unit gives them, no colour, none visited but the first,
     * which is the loaded one. What they keep for blocks and controllers is of use only while there are any.
     */
    fun withNewSnapshots(): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val fresh = snaps.items.mapIndexed { i, r ->
            var m = r.map ?: throw ProtocolException("the preset has a snapshot without a record")
            m = m.with(0, Mp.Bool(i == 0)).with(4, Mp.Str("SNAPSHOT ${i + 1}\u0000"))
            if (m[14] is Mp.Bool) m = m.with(14, Mp.Bool(false))
            m
        }
        val now = (s10[6] as? Mp.Int) ?: throw ProtocolException("the preset names no snapshot")
        val out = Preset(magic, sections.with(10, s10.with(6, Mp.Int(0, now.format)).with(10, snaps.copy(items = fresh))))
        return snaps.items.indices.fold(out) { p, i -> p.withSnapshotColour(i, 0) }
    }

    /** This preset with a snapshot marked as visited or not: the unit gives one that was never visited what plays when it is first chosen. */
    fun withSnapshotValid(index: Int, valid: Boolean): Preset {
        if (snapshots.getOrNull(index)?.valid == valid) return this
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val r = snaps.items.getOrNull(index)?.map ?: throw ProtocolException("no snapshot ${index + 1}")
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also { it[index] = r.with(0, Mp.Bool(valid)) }))))
    }

    /**
     * This preset with a snapshot never visited made one that was, as the unit makes it when it is first chosen: with what plays
     * now ([playing]: which that is), so that what is then given to it alone is all that differs there. Only its name and its
     * colour stay its own. Marked and not filled in, it would bring back whatever its tables held.
     */
    fun withSnapshotVisited(index: Int, playing: Int = snapshot): Preset {
        if (snapshots.getOrNull(index)?.valid == true) return this
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val r = snaps.items.getOrNull(index)?.map ?: throw ProtocolException("no snapshot ${index + 1}")
        val now = snaps.items.getOrNull(playing)?.map ?: throw ProtocolException("no snapshot ${playing + 1}")
        // the commands' values, the controllers', what is on, and the tempo
        val made = listOf(1L, 2L, 3L, 5L).fold(r.with(0, Mp.Bool(true))) { m, k -> now[k]?.let { m.with(k, it) } ?: m }
        var p = Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also { it[index] = made }))))
        // the playing one's own record is from when it was last left: the blocks say how it is now
        for (b in blocks) p = p.withSnapshotState(index, b.cell, b.on)
        for (c in controllers) if (!c.bypass && c.source !in 1..2) {
            val v = (if (c.part == 1) blocks.firstOrNull { it.cell == c.cell }?.second.orEmpty() else pathValues(c.cell)).getOrNull(c.param) ?: continue
            val kept = snapshotValue(playing, c.index) ?: continue
            if (kept.first::class == v::class) p = p.withSnapshotValue(index, c.index, v, kept.second)
        }
        return p
    }

    /** Whether each grid cell's block is on in a snapshot (the record's key 3: one pair a cell, its second the state). */
    fun snapshotStates(index: Int): List<Boolean> =
        sections[10]?.map?.get(10)?.list?.getOrNull(index)?.map?.get(3)?.list.orEmpty().map { (it.list?.getOrNull(1) as? Mp.Bool)?.value ?: false }

    /** That for the blocks there are, and the split and the merge where a second row runs: a cell with nothing in it is on or off to nobody, and the unit changes it as it likes. */
    fun heardStates(index: Int): Map<Int, Boolean> = snapshotStates(index).let { s ->
        (blocks.map { it.cell } + if (blocks.any { it.row == 1 }) listOf(SPLIT, MERGE) else emptyList()).associateWith { s.getOrElse(it) { false } } }

    /**
     * This preset with the block of a grid cell on or off in a snapshot: the second of the cell's pair in the record's key 3
     * (the first is not touched). The snapshot that is loaded shows the block's own state, which is set live, not here.
     */
    fun withSnapshotState(index: Int, cell: Int, on: Boolean): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        val r = snaps.items.getOrNull(index)?.map ?: throw ProtocolException("no snapshot ${index + 1}")
        val states = r[3] as? Mp.Arr ?: throw ProtocolException("the snapshot has no table of blocks")
        val pair = states.items.getOrNull(cell) as? Mp.Arr ?: throw ProtocolException("the snapshot has no place for cell $cell")
        if (pair.items.size != 2 || pair.items[1] !is Mp.Bool) throw ProtocolException("the snapshot keeps cell $cell another way")
        val now = pair.copy(items = listOf(pair.items[0], Mp.Bool(on)))
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also {
            it[index] = r.with(3, states.copy(items = states.items.toMutableList().also { t -> t[cell] = now })) }))))
    }

    /**
     * Whether the snapshots turn the block in a grid cell on and off: true unless its Snapshot Bypass flag says to leave it
     * alone. The flags are section 10's key 13, one a cell, as the firmware's preset writer and reader keep them.
     */
    fun snapshotFollows(cell: Int): Boolean = (sections[10]?.map?.get(13)?.list?.getOrNull(cell) as? Mp.Bool)?.value ?: true

    fun withSnapshotFollows(cell: Int, follows: Boolean): Preset {
        if (snapshotFollows(cell) == follows) return this
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshot section")
        val flags = s10[13] as? Mp.Arr ?: throw ProtocolException("the preset has no Snapshot Bypass flags")
        if (cell !in flags.items.indices) throw ProtocolException("no Snapshot Bypass flag for cell $cell")
        return Preset(magic, sections.with(10, s10.with(13, flags.copy(items = flags.items.toMutableList().also { it[cell] = Mp.Bool(follows) }))))
    }

    /** [withSnapshotFollows] as the unit's own command 0x66 does it: the block's on or off of now goes to every snapshot too. */
    fun withSnapshotFollowing(cell: Int, follows: Boolean): Preset {
        if (snapshotFollows(cell) == follows) return this
        val on = blocks.firstOrNull { it.cell == cell }?.on ?: return withSnapshotFollows(cell, follows)
        return snapshots.indices.fold(withSnapshotFollows(cell, follows)) { p, i -> p.withSnapshotState(i, cell, on) }
    }

    /** The preset's tempo, in beats a minute. */
    val tempo: Float get() = (sections[5]?.map?.get(16) as? Mp.F32)?.value ?: 120f

    /** This preset with another tempo, and each snapshot's own (as many as given). */
    fun withTempo(tempo: Float, snapshots: List<Float> = emptyList()): Preset {
        if (!(tempo in 20f..240f) || snapshots.any { !(it in 20f..240f) }) throw ProtocolException("no tempo $tempo")
        val s5 = sections[5]?.map ?: throw ProtocolException("the preset has no tempo")
        val out = sections.with(5, s5.with(16, Mp.F32(tempo)))
        val s10 = sections[10]?.map ?: return Preset(magic, out)
        val snaps = s10[10] as? Mp.Arr ?: return Preset(magic, out)
        return Preset(magic, out.with(10, s10.with(10, snaps.copy(items = snaps.items.mapIndexed { i, r ->
            val t = snapshots.getOrNull(i); if (t == null || r !is Mp.Map) r else r.with(5, Mp.F32(t)) }))))
    }

    val snapshot: Int get() = sections[10]?.map?.get(6)?.long?.toInt() ?: 0

    /** The input's impedance (0 is Auto) and whether its pad is on, as the preset keeps them. */
    val inputImpedance: Int get() = sections[5]?.map?.get(30)?.long?.toInt() ?: 0
    val inputPad: Boolean get() = sections[5]?.map?.get(134)?.long == 1L

    fun withInput(impedance: Int, pad: Boolean): Preset {
        if (impedance !in 0..15) throw ProtocolException("no impedance $impedance")
        val s5 = sections[5]?.map ?: throw ProtocolException("the preset has no input settings")
        return Preset(magic, sections.with(5, s5.with(30, Mp.Int(impedance.toLong(), (s5[30] as? Mp.Int)?.format ?: 0)).with(134, Mp.Int(if (pad) 1 else 0, (s5[134] as? Mp.Int)?.format ?: 0))))
    }

    /** Which pedal the unit takes its expression pedal for as the preset loads (section 3's key 7, a file's "@pedalstate"). */
    val pedalState: Int get() = sections[3]?.map?.get(7)?.long?.toInt() ?: 0

    /** The firmware that last saved the preset, as it names its own build. */
    val savedBy: String get() = text(sections[7]?.map?.get(37))

    /**
     * The version of the firmware that wrote the document, one byte a part (0x03800000 is 3.80.0), and its device ("P33" is an
     * HX Stomp). In the edit buffer they are the running firmware's own, whatever saved the preset; a stored preset keeps
     * those of the firmware that saved it. Null and empty in a document without them.
     */
    val firmwareVersion: Int? get() = sections[7]?.map?.get(35)?.long?.toInt()
    val device: String get() = text(sections[7]?.map?.get(36))

    fun encode(): ByteArray {
        val head = Mp.encode(magic)
        val mapOff = head.size + 3 + TABLE
        val body = ByteArrayOutputStream()
        if (sections.entries.size > 15) throw ProtocolException("too many sections")
        body.write(0x80 or sections.entries.size)
        val offs = HashMap<Long, Int>()
        for ((k, v) in sections.entries) {
            offs[(k as Mp.Int).value] = mapOff + body.size()
            Mp.write(k, body)
            Mp.write(v, body)
        }
        val end = mapOff + body.size()
        val table = ByteBuffer.allocate(TABLE).order(ByteOrder.LITTLE_ENDIAN)
        table.putInt(mapOff)
        ORDER.forEach { table.putInt(offs[it] ?: end) }
        table.putInt(end).putInt(end)
        return head + byteArrayOf(0xda.toByte(), 0, TABLE.toByte()) + table.array() + body.toByteArray()
    }

    companion object {
        /** the Command Center's Snapshot command: Behavior, Press, Release */
        const val SNAPSHOT_COMMAND = 15
        /** Snapshot 3, the last of what its Press and Release take */
        private const val LAST_SNAPSHOT = 5
        fun pastSnapshots(type: Int, values: List<Int>) = type == SNAPSHOT_COMMAND && values.drop(1).take(2).any { it !in 0..LAST_SNAPSHOT }

        const val PARALLEL = 0
        const val SERIAL = 1
        const val TAIL = 2
        val ROW_A = (1..8).toList()
        val ROW_B = (11..18).toList()

        /** The grid's cell of a place in a row. */
        fun cell(row: Int, column: Int): Int = (if (row == 0) ROW_A else ROW_B)[column]
        const val EMPTY = 8L
        const val SPLIT = 10
        /** the grid's cells with values of their own that hold no block: the input, the output, the split and the merge ([MERGE]) */
        private val ENDS = listOf(0, 9, SPLIT, 19)
        /**
         * The inputs an HX Stomp offers, by the number the preset keeps: its screen routine at 0x28dd2f38 shows 4 as Return L/R,
         * 6 as USB 5/6 and 0 or 1 as Main L/R (stock 3.80). The numbers between are other Helix models' inputs.
         */
        /** The controller source that is "whatever each snapshot keeps". */
        const val SNAPSHOT_SOURCE = 9
        val INPUTS = mapOf(1 to "Main L/R", 4 to "Return L/R", 6 to "USB 5/6")
        /** a footswitch's and a snapshot's colours, as HX Edit lists them; the number stored is the place here */
        val COLOURS = listOf("Auto", "White", "Red", "Dark Orange", "Light Orange", "Yellow", "Green", "Turquoise", "Blue", "Violet", "Pink", "Off")
        /** the controller sources this writes: EXP 1 and 2, FS1..FS5, the snapshots */
        val SOURCES = listOf(1, 2, 3, 4, 5, 6, 7, 9)
        /** the source that is a MIDI CC: the unit makes such a controller itself, by a command of its own */
        const val MIDI_CC = 8
        /** The CC numbers the unit keeps for itself (for what its own footswitches and functions do): an assignment to one
         *  is gone from the preset as soon as it is written whole. Measured on the unit, every number from 0 to 127. */
        val RESERVED_CC = 49..81
        /** a snapshot's table has this many places; an unused one carries this number */
        const val UNUSED = 64L
        const val MERGE = 19
        /** an output's number for the Send jacks (its `select`, seen in a unit's edit buffer; HX Edit's `@output`) */
        const val SEND = 6
        /**
         * A footswitch's colour for a block of a category, lit and unlit, as the unit's own presets carry them (read from
         * the 404 on/off assignments of a unit's 125 presets; the unlit ones of the last two rows were not among them).
         */
        fun switchColour(category: String): Pair<Int, Int> = when (category) {
            "distortion" -> 0xd0af00 to 0x080600
            "dynamics", "eq" -> 0x84ff00 to 0x080c00
            "modulation" -> 0x0032ff to 0x00040d
            "delay" -> 0x06ff00 to 0x010900
            "reverb" -> 0xff2d00 to 0x100400
            "pitch", "synth", "filter", "wah" -> 0x3200ff to 0x03000b
            "amp", "preamp", "cab", "cab_ir_interp", "ir" -> 0xff0003 to 0x0c0002
            "looper" -> VALUE_LIT.toInt() to VALUE_UNLIT.toInt()     // unlit as a unit's preset has it; lit, as the footswitch of a value, which is unlit the same
            else -> 0x00ff80 to 0x000c06          // volume, sends, returns, loops, the looper
        }
        /** the colour of a footswitch that steps a value, at its far end and at its near one, as the unit's own presets carry them */
        const val VALUE_LIT = 0x6bffceL
        const val VALUE_UNLIT = 0x07100cL
        /** a footswitch holds at most this many assignments */
        const val NODES = 8
        private const val TABLE = 48
        private val ORDER = listOf(0L, 1L, 3L, 4L, 2L, 5L, 6L, 7L, 10L)      // the offset table's order after the map's own offset

        fun decode(blob: ByteArray): Preset {
            val (magic, a) = Mp.read(blob)
            val (_, b) = Mp.read(blob, a)
            val (sec, c) = Mp.read(blob, b)
            if (magic !is Mp.Str || !magic.text.startsWith("l6-helix") || sec !is Mp.Map || c != blob.size)
                throw ProtocolException("not a preset of the unit")
            return Preset(magic, sec)
        }
    }
}
