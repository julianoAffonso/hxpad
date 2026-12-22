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
                     val second: List<Mp> = emptyList())

    val grid: List<Mp> get() = sections[0]?.map?.get(22)?.list ?: throw ProtocolException("the preset has no grid")

    val blocks: List<Block>
        get() = buildList {
            for ((row, cells) in listOf(ROW_A, ROW_B).withIndex()) for ((column, cell) in cells.withIndex()) {
                val e = grid[cell].map ?: continue
                val body = e[20]?.map ?: continue
                if (e[19]?.long == EMPTY) continue
                val model = body[24]?.map
                val vals = body[11]?.map
                add(Block(row, column, model?.get(25)?.long?.toInt() ?: -1, model?.get(26)?.long?.toInt() ?: -1,
                    body[9]?.long?.toInt() ?: 0, (body[10] as? Mp.Bool)?.value ?: true,
                    vals?.get(4)?.list ?: emptyList(), vals?.get(3)?.long?.toInt() ?: 0, body[12]?.map?.get(4)?.list ?: emptyList()))
            }
        }

    /** This preset with the value at `index` of the block in (row, column) replaced; the value keeps its type. */
    fun withValue(row: Int, column: Int, index: Int, value: Mp): Preset {
        val cell = (if (row == 0) ROW_A else ROW_B)[column]
        val e = grid[cell].map ?: throw ProtocolException("no block there")
        val body = e[20]?.map ?: throw ProtocolException("no block there")
        val vals = body[11]?.map ?: throw ProtocolException("the block has no values")
        val list = vals[4] as? Mp.Arr ?: throw ProtocolException("the block has no values")
        val old = list.items.getOrNull(index) ?: throw ProtocolException("the block has no value $index")
        if (old::class != value::class) throw ProtocolException("value $index is a ${old::class.simpleName}, not a ${value::class.simpleName}")
        val newList = list.copy(items = list.items.toMutableList().also { it[index] = value })
        val newCell = e.with(20, body.with(11, vals.with(4, newList)))
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = newCell }))))
    }

    /** This preset with the grid cell emptied: written back, the unit drops the block. */
    fun withoutBlock(cell: Int): Preset {
        if (cell !in ROW_A && cell !in ROW_B) throw ProtocolException("cell $cell holds no block")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val empty = (g.items[cell].map ?: throw ProtocolException("no cell $cell")).with(19, Mp.Int(EMPTY)).with(20, Mp.Nil)
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = empty }))))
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
    fun withSplit(model: Int, values: List<Mp>): Preset {
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[SPLIT].map ?: throw ProtocolException("the preset has no split")
        val body = e[20]?.map ?: throw ProtocolException("the preset has no split")
        val part = body[15]?.map ?: throw ProtocolException("the preset has no split")
        val n = Mp.Int(values.size.toLong())
        val params = (part[7]?.map ?: Mp.map()).with(2, n).with(3, n).with(4, Mp.Arr(values))
        val cell = e.with(20, body.with(15, part.with(8, Mp.Int(model.toLong(), 0xcd)).with(7, params)))
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[SPLIT] = cell }))))
    }

    /** Where the first row's input comes from: a place in INPUTS. */
    val inputSource: Int get() = grid.getOrNull(0)?.map?.get(20)?.map?.get(5)?.long?.toInt() ?: 1

    fun withInputSource(source: Int): Preset {
        if (source !in INPUTS) throw ProtocolException("no input $source")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val e = g.items[0].map ?: throw ProtocolException("the preset has no input")
        val body = e[20]?.map ?: throw ProtocolException("the preset has no input")
        return Preset(magic, sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[0] = e.with(20, body.with(5, Mp.Int(source.toLong()))) }))))
    }

    /** The values of the input (cell 0: gate on, threshold, decay) or of the output (cell 9: pan, level). */
    fun endValues(cell: Int): List<Mp> = grid.getOrNull(cell)?.map?.get(20)?.map?.get(7)?.map?.get(4)?.list ?: emptyList()

    /**
     * What a footswitch does in this preset: a node of section 3's key 8, which holds one list a footswitch (FS1..FS5; an
     * empty one is nil). kind 1 turns the block at `cell` on and off, kind 2 steps a value of it between two ends.
     */
    data class Switch(val switch: Int, val place: Int, val kind: Int, val cell: Int, val label: String, val custom: String, val momentary: Boolean,
                      /** 0 the category's own colour, else a place in COLOURS */
                      val colour: Int = 0)

    val switches: List<Switch>
        get() = sections[3]?.map?.get(8)?.list.orEmpty().flatMapIndexed { fs, l ->
            l.list.orEmpty().mapNotNull { n ->
                val node = n.map ?: return@mapNotNull null
                val look = node[11]?.map ?: return@mapNotNull null
                Switch(fs, node[10]?.long?.toInt() ?: 0, look[0]?.long?.toInt() ?: 0, look[8]?.long?.toInt() ?: 0, text(look[5]),
                    if ((node[13] as? Mp.Bool)?.value == true) text(node[14]) else "", (node[12] as? Mp.Bool)?.value ?: false,
                    if ((node[15] as? Mp.Bool)?.value == true) node[16]?.long?.toInt() ?: 0 else 0)
            }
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
    fun withSnapshotColour(index: Int, colour: Int): Preset {
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        val snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        if (colour !in COLOURS.indices) throw ProtocolException("no colour $colour")
        val r = snaps.items.getOrNull(index)?.map ?: throw ProtocolException("no snapshot ${index + 1}")
        return Preset(magic, sections.with(10, s10.with(10, snaps.copy(items = snaps.items.toMutableList().also { it[index] = r.with(12, Mp.Int(colour.toLong())) }))))
    }

    /** Where the split (cell 10) leaves the first row, or the merge (cell 19) comes back to it: before the first row's cell of that number; 9 is after the last. */
    fun routingPosition(cell: Int): Int {
        val body = grid.getOrNull(cell)?.map?.get(20)?.map
        // while the cell's flag is off the unit keeps both at the ends, whatever the numbers say
        if ((body?.get(18) as? Mp.Bool)?.value != true) return if (cell == SPLIT) 0 else 9
        return body[if (cell == SPLIT) 15 else 17]?.map?.get(13)?.long?.toInt() ?: 0
    }

    /** This preset with the split or the merge at another place; both cells' flags go on, without which the unit keeps the ends. */
    fun withRoutingPosition(cell: Int, position: Int): Preset {
        if (position !in 0..9) throw ProtocolException("no position $position")
        val s0 = sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        val items = g.items.toMutableList()
        for (c in listOf(SPLIT, MERGE)) {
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
        val on = blocks.firstOrNull { (if (it.row == 0) ROW_A else ROW_B)[it.column] == cell }?.on ?: throw ProtocolException("no block at cell $cell")
        val out = lists.items.mapIndexed { fs, l ->
            val kept = l.list.orEmpty().filterNot { n -> n.map?.get(11)?.map?.let { it[0]?.long == 1L && it[8]?.long == cell.toLong() } == true }
            val nodes = if (fs != switch) kept else {
                if (kept.size >= NODES) throw ProtocolException("footswitch ${fs + 1} already holds $NODES assignments")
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
                          val number: Int = 0)

    val controllers: List<Controller>
        get() = sections[4]?.list.orEmpty().flatMapIndexed { source, l ->
            l.list.orEmpty().mapNotNull { e ->
                val c = e.map?.get(1)?.map ?: return@mapNotNull null
                Controller(source, e.map?.get(0)?.long?.toInt() ?: return@mapNotNull null, c[5]?.long?.toInt() ?: 0,
                    c[6]?.map?.get(29)?.long?.toInt() ?: 0, c[2] ?: Mp.Nil, c[3] ?: Mp.Nil, c[4]?.long == 2L, c[1]?.long?.toInt() ?: 0)
            }
        }

    /**
     * This preset with the value `param` of the block at `cell` moved by `source` between `min` and `max`, or by nothing
     * (source 0). What moved it before is taken away first: its entry, its footswitch node, and its place in every
     * snapshot's table, the controllers after it closing the gap. `current` is the value the snapshots start with.
     */
    fun withController(cell: Int, param: Int, source: Int, min: Mp, max: Mp, current: Mp, label: String): Preset {
        if (source != 0 && source !in SOURCES) throw ProtocolException("no controller source $source")
        var lists = (sections[4] as? Mp.Arr ?: throw ProtocolException("the preset has no controllers section"))
        val s3 = sections[3]?.map ?: throw ProtocolException("the preset has no footswitch section")
        var nodes = s3[8] as? Mp.Arr ?: throw ProtocolException("the preset has no footswitch lists")
        val s10 = sections[10]?.map ?: throw ProtocolException("the preset has no snapshots")
        var snaps = s10[10] as? Mp.Arr ?: throw ProtocolException("the preset has no snapshots")
        fun isIt(c: Mp.Map?) = c != null && c[4]?.long != 2L && c[5]?.long == cell.toLong() && c[6]?.map?.get(29)?.long == param.toLong()

        controllers.firstOrNull { it.cell == cell && it.param == param && !it.bypass }?.let { old ->
            lists = lists.copy(items = lists.items.map { l ->
                val kept = l.list.orEmpty().filterNot { isIt(it.map?.get(1)?.map) }.map { e ->
                    val i = e.map!![0]!!.long!!
                    if (i > old.index) e.map!!.with(0, Mp.Int(i - 1)) else e
                }
                if (kept.isEmpty()) Mp.Nil else if (l is Mp.Arr) l.copy(items = kept) else Mp.Arr(kept)
            })
            nodes = nodes.copy(items = nodes.items.map { l ->
                val kept = l.list.orEmpty().filterNot { n -> n.map?.get(11)?.map?.let { it[0]?.long == 2L && it[8]?.long == cell.toLong() && it[9]?.map?.get(29)?.long == param.toLong() } == true }
                if (kept.isEmpty()) Mp.Nil else if (l is Mp.Arr) l.copy(items = kept) else Mp.Arr(kept)
            })
            snaps = snaps.copy(items = snaps.items.map { r ->
                val table = r.map?.get(2) as? Mp.Arr ?: return@map r
                val closed = table.items.filterIndexed { i, _ -> i != old.index }.mapIndexed { i, slot ->
                    val s = slot as? Mp.Arr ?: return@mapIndexed slot
                    if (s.items.getOrNull(1)?.long == UNUSED) slot else s.copy(items = listOf(s.items[0], Mp.Int(i.toLong()), s.items[2]))
                } + Mp.Arr(listOf(Mp.Bool(false), Mp.Int(UNUSED), Mp.Nil))
                r.map!!.with(2, table.copy(items = closed))
            })
        }
        if (source != 0) {
            val index = lists.items.sumOf { it.list.orEmpty().size }
            if (index >= UNUSED) throw ProtocolException("the preset already holds $UNUSED controllers")
            if (source >= lists.items.size) throw ProtocolException("no controller source $source")
            val entry = Mp.map(0L to Mp.Int(index.toLong()), 1L to Mp.map(0L to Mp.Int(source.toLong()), 1L to Mp.Int(4), 2L to min, 3L to max, 4L to Mp.Int(0),
                5L to Mp.Int(cell.toLong()), 6L to Mp.map(28L to Mp.Int(0), 29L to Mp.Int(param.toLong()), 41L to Mp.Bool(false)), 7L to Mp.Int(0), 13L to Mp.Bool(false)))
            lists = lists.copy(items = lists.items.mapIndexed { i, l -> if (i != source) l else if (l is Mp.Arr) l.copy(items = l.items + entry) else Mp.Arr(listOf(entry)) })
            if (source in 3..7) {
                val fs = source - 3
                nodes = nodes.copy(items = nodes.items.mapIndexed { i, l ->
                    if (i != fs) return@mapIndexed l
                    val there = l.list.orEmpty()
                    if (there.size >= NODES) throw ProtocolException("footswitch ${fs + 1} already holds $NODES assignments")
                    val place = (0 until NODES).first { p -> there.none { it.map?.get(10)?.long == p.toLong() } }
                    val node = Mp.map(10L to Mp.Int(place.toLong()),
                        11L to Mp.map(0L to Mp.Int(2), 5L to Mp.Str(label.take(16) + "\u0000"), 6L to Mp.Int(0x07100c), 7L to Mp.Bool(false), 8L to Mp.Int(cell.toLong()),
                            2L to Mp.Int(0), 9L to Mp.map(28L to Mp.Int(0), 29L to Mp.Int(param.toLong()), 41L to Mp.Bool(false))),
                        12L to Mp.Bool(false), 14L to Mp.Str("\u0000"), 13L to Mp.Bool(false), 16L to Mp.Int(0), 15L to Mp.Bool(false))
                    if (l is Mp.Arr) l.copy(items = there + node) else Mp.Arr(listOf(node))
                })
            }
            snaps = snaps.copy(items = snaps.items.map { r ->
                val table = r.map?.get(2) as? Mp.Arr ?: return@map r
                r.map!!.with(2, table.copy(items = table.items.toMutableList().also { it[index] = Mp.Arr(listOf(Mp.Bool(false), Mp.Int(index.toLong()), current)) }))
            })
        }
        return Preset(magic, sections.with(4, lists).with(3, s3.with(8, nodes)).with(10, s10.with(10, snaps)))
    }

    /**
     * A Command Center slot (section 2): 0..5 the six Instant commands, sent as the preset loads; 6..10 FS1..FS5; 11 and 12
     * EXP 1 and 2. `type` 0 is none; the six numbers are the type's own values, as the unit keeps them.
     */
    data class Command(val slot: Int, val type: Int, val values: List<Int>)

    val commands: List<Command>
        get() {
            val s2 = sections[2]?.map ?: return emptyList()
            val types = s2[0]?.list ?: return emptyList()
            val params = s2[1]?.list ?: return emptyList()
            return types.mapIndexed { i, t -> Command(i, t.long?.toInt() ?: 0, params.getOrNull(i)?.list.orEmpty().drop(1).map { it.long?.toInt() ?: 0 }) }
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
            if (all.size > table.items.size) throw ProtocolException("the snapshots hold no more commands")
            r.map!!.with(1, table.copy(items = all + List(table.items.size - all.size) { empty }))
        })
        val newS2 = s2.with(0, types.copy(items = types.items.toMutableList().also { it[slot] = like(types.items[slot], type.toLong()) }))
            .with(1, params.copy(items = params.items.toMutableList().also { it[slot] = (params.items[slot] as? Mp.Arr ?: Mp.Arr(emptyList())).copy(items = listOf<Mp>(like(oldRow.getOrNull(0), type.toLong())) + six) }))
        return Preset(magic, sections.with(2, newS2).with(10, s10.with(10, newSnaps)))
    }

    private fun text(v: Mp?) = (v as? Mp.Str)?.text?.substringBefore('\u0000') ?: ""

    data class Snapshot(val name: String, val valid: Boolean, val colour: Int = 0)

    /** The preset's snapshots, in order. */
    val snapshots: List<Snapshot>
        get() = sections[10]?.map?.get(10)?.list?.map { r ->
            Snapshot((r.map?.get(4) as? Mp.Str)?.text?.substringBefore('\u0000') ?: "", (r.map?.get(0) as? Mp.Bool)?.value ?: false, r.map?.get(12)?.long?.toInt() ?: 0)
        } ?: emptyList()

    /** Whether each grid cell's block is on in a snapshot (the record's key 3: one pair a cell, its second the state). */
    fun snapshotStates(index: Int): List<Boolean> =
        sections[10]?.map?.get(10)?.list?.getOrNull(index)?.map?.get(3)?.list.orEmpty().map { (it.list?.getOrNull(1) as? Mp.Bool)?.value ?: false }

    /** The preset's tempo, in beats a minute. */
    val tempo: Float get() = (sections[5]?.map?.get(16) as? Mp.F32)?.value ?: 120f

    val snapshot: Int get() = sections[10]?.map?.get(6)?.long?.toInt() ?: 0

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
        val ROW_A = (1..8).toList()
        val ROW_B = (11..18).toList()
        const val EMPTY = 8L
        const val SPLIT = 10
        /**
         * The input's number as the preset keeps it, 0..7. The stock firmware names three inputs (Main L/R, Return L/R, USB 5/6:
         * its block-name routine at 0x28dbec98) and every preset of a unit holds 1, Main L/R; which number is which of the
         * other two was not found, so no screen offers them.
         */
        val INPUTS = 0..7
        /** a footswitch's and a snapshot's colours, as HX Edit lists them; the number stored is the place here */
        val COLOURS = listOf("Auto", "White", "Red", "Dark Orange", "Light Orange", "Yellow", "Green", "Turquoise", "Blue", "Violet", "Pink", "Off")
        /** the controller sources this writes: EXP 1 and 2, FS1..FS5, the snapshots */
        val SOURCES = listOf(1, 2, 3, 4, 5, 6, 7, 9)
        /** a snapshot's table has this many places; an unused one carries this number */
        const val UNUSED = 64L
        const val MERGE = 19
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
            else -> 0x00ff80 to 0x000c06          // volume, sends, returns, loops, the looper
        }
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
