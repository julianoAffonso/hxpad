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
                     val values: List<Mp>, val shown: Int)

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
                    vals?.get(4)?.list ?: emptyList(), vals?.get(3)?.long?.toInt() ?: 0))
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

    /** The values of the input (cell 0: gate on, threshold, decay) or of the output (cell 9: pan, level). */
    fun endValues(cell: Int): List<Mp> = grid.getOrNull(cell)?.map?.get(20)?.map?.get(7)?.map?.get(4)?.list ?: emptyList()

    /**
     * What a footswitch does in this preset: a node of section 3's key 8, which holds one list a footswitch (FS1..FS5; an
     * empty one is nil). kind 1 turns the block at `cell` on and off, kind 2 steps a value of it between two ends.
     */
    data class Switch(val switch: Int, val place: Int, val kind: Int, val cell: Int, val label: String, val custom: String, val momentary: Boolean)

    val switches: List<Switch>
        get() = sections[3]?.map?.get(8)?.list.orEmpty().flatMapIndexed { fs, l ->
            l.list.orEmpty().mapNotNull { n ->
                val node = n.map ?: return@mapNotNull null
                val look = node[11]?.map ?: return@mapNotNull null
                Switch(fs, node[10]?.long?.toInt() ?: 0, look[0]?.long?.toInt() ?: 0, look[8]?.long?.toInt() ?: 0, text(look[5]),
                    if ((node[13] as? Mp.Bool)?.value == true) text(node[14]) else "", (node[12] as? Mp.Bool)?.value ?: false)
            }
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

    private fun text(v: Mp?) = (v as? Mp.Str)?.text?.substringBefore('\u0000') ?: ""

    data class Snapshot(val name: String, val valid: Boolean)

    /** The preset's snapshots, in order. */
    val snapshots: List<Snapshot>
        get() = sections[10]?.map?.get(10)?.list?.map { r ->
            Snapshot((r.map?.get(4) as? Mp.Str)?.text?.substringBefore('\u0000') ?: "", (r.map?.get(0) as? Mp.Bool)?.value ?: false)
        } ?: emptyList()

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
