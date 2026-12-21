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

    /** The values of the input (cell 0: gate on, threshold, decay) or of the output (cell 9: pan, level). */
    fun endValues(cell: Int): List<Mp> = grid.getOrNull(cell)?.map?.get(20)?.map?.get(7)?.map?.get(4)?.list ?: emptyList()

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
