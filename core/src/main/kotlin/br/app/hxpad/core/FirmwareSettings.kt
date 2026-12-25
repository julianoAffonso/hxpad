package br.app.hxpad.core

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The Global Settings catalog the app shows names and values from, read out of an .hxf on the device: one entry per setting the
 * unit's own menu shows, in menu order, with its ID, page, name, type, range, default and the text of each value of a list. It is
 * tools/settings.py over again and says the same: change one, change the other (FirmwareSettingsRealFilesTest compares them).
 *
 * As there, nothing comes from tables copied by hand: the image's own menu functions are run ([Thumb]) on its application as the
 * unit maps it, and their answers are what is written. Each runs twice, over RAM filled with two different bytes: an answer that
 * differs, or a run that fails, depends on what the unit holds at run time and is left out. A setting whose functions use an
 * instruction [Thumb] does not know is left out whole and named in [Result.leftOut].
 *
 * The addresses are those of the HX Stomp's 3.80.0 (hxtra's tools/patch_menu.py, STOMP_MENU), where a build of HXtra keeps them
 * too; any other application is refused.
 */
object FirmwareSettings {
    /** The catalog as JSON, and the settings it does not have though the menu shows them: the ID and why. */
    class Result(val json: String, val leftOut: List<Pair<Int, String>>)

    fun json(hxf: ByteArray): String = read(ByteArrayInputStream(hxf)).json

    /** The caller's stream is closed. */
    fun json(hxf: InputStream): String = read(hxf).json

    fun read(hxf: InputStream): Result = read(hxf, null)

    internal fun read(hxf: InputStream, watch: ((Thumb) -> Unit)?): Result = try {
        val (app, database) = RamImage.Hxf(hxf, "the firmware").use { f ->
            val app = f.entry(true)!!
            f.entry(false); f.entry(false)
            app to f.entry(true)!!
        }
        Menu(RamImage.appSegments(app, "the firmware").first, FirmwareCatalog.database(database), watch).catalog()
    } catch (e: RamRunException) {
        throw CatalogException(e.message!!)
    } catch (e: IndexOutOfBoundsException) {
        throw CatalogException("the firmware's model database is not laid out as expected (${e.message})")
    } finally {
        runCatching { hxf.close() }
    }

    // STOMP_MENU
    internal const val CODE_BASE = 0x28d8fa80L
    internal const val LOOKUP = 0x28dce650         // (view, slot) -> ID, by the view's category and page
    internal const val LOOKUP_HOOK = 0x28dce652
    internal const val LIMITS_INIT = 0x28e1ead4    // (record with the ID at +4): the main store's limits
    internal const val LIMITS_GET = 0x28e20280     // (ID, record): HXtra's engine answers a virtual ID from its own table
    internal const val LABEL = 0x28d97634          // (ID, dst, length): 'Lower line\nUpper line'
    internal const val TEXT = 0x28d9775c           // (ID, {type, -, -, -, value}, dst, length): what the unit prints for a value
    internal const val NAV_CMP = 0x28dcf162        // cmp r3,#last category
    internal const val PAGES_POINTER = 0x28dce99c
    internal const val NAMES_POINTER = 0x28dce9a4
    /** the I/O store's IDs take their limits from an app parameter of Entry 3: each one's i32 string index, -1 none */
    internal const val IO_KEYS = 0x28e3ec68
    private const val IO_FIRST = 0x96
    private const val IO_COUNT = 15
    private const val MAIN_LAST = 0x88
    private const val VIRTUAL_FIRST = 0xcc
    private const val EMPTY_SLOT = 0x17e
    private const val TITLE_LEN = 64
    private const val LABEL_LEN = 0x21
    private const val TEXT_LEN = 20
    private const val MAX_OPTIONS = 256
    private val TYPES = mapOf(1 to "bool", 2 to "int", 3 to "float")

    private const val RAM = 0x28000000L
    private const val RAM_SIZE = 0x01000000L
    private const val STACK = 0x2f010000
    private const val RETURN = 0x2f100000
    private const val BUF = 0x2f200000
    private const val REC = BUF
    private const val DST = BUF + 0x100
    private const val VIEW = BUF + 0x200
    private const val STEPS = 500_000
    /** all runs together, some hundred times what a whole catalog takes: a build whose functions loop must not hold a phone for hours */
    private const val ALL_STEPS = 20_000_000L

    /** The application mapped as the unit maps it, the rest of RAM filled with one byte; a call leaves no trace in RAM for the next. */
    private class Machine(segments: List<RamImage.Segment>, fill: Int, watch: ((Thumb) -> Unit)?) {
        val memory = ThumbMemory(RAM until RAM + RAM_SIZE, fill.toByte())
        val cpu = Thumb(memory).also { it.watch = watch }

        init {
            for (s in segments) {
                memory.map(s.addr, s.addr + s.bytes.size)
                memory.put(s.addr.toInt(), s.bytes)
            }
            for (base in intArrayOf(STACK - 0x10000, RETURN, BUF)) memory.map(base.toLong(), base + 0x10000L)
        }

        /** r0 and the bytes of each of [buffers] (address, length). */
        fun call(fn: Int, args: IntArray, buffers: List<Pair<Int, Int>>): Pair<Int, List<ByteArray>> {
            args.copyInto(cpu.r)
            cpu.r[13] = STACK - 0x100
            cpu.r[14] = RETURN or 1
            try {
                cpu.run(fn, RETURN, STEPS)
                return cpu.r[0] to buffers.map { (a, n) -> memory.get(a, n) }
            } finally {
                memory.restore()
            }
        }
    }

    private class Answer(val r0: Int, val buffers: List<ByteArray>)

    private class Menu(private val segments: List<RamImage.Segment>, private val database: FirmwareCatalog.Database, watch: ((Thumb) -> Unit)?) {
        private val machines: List<Machine>
        /** the unknown instruction a run has met since this was last cleared */
        private var unknown: String? = null

        init {
            if (segments.size != 7 || segments.last().addr != CODE_BASE ||
                !read(LOOKUP, 4).contentEquals(byteArrayOf(0x83.toByte(), 0x7a) + read(LOOKUP_HOOK, 2)) ||
                !read(LIMITS_INIT, 4).contentEquals(byteArrayOf(0x43, 0x68, 0x9b.toByte(), 0x2b)))
                throw CatalogException("the firmware does not have the HX Stomp 3.80.0 Global Settings menu where it is known to be")
            machines = listOf(Machine(segments, 0x00, watch), Machine(segments, 0xa5, watch))
        }

        /** n bytes of the application at that address. */
        fun read(at: Int, n: Int): ByteArray {
            val a = at.toLong() and 0xFFFFFFFFL
            val s = segments.firstOrNull { it.addr <= a && a + n <= it.addr + it.bytes.size }
                ?: throw CatalogException("0x%x (+%d) is not in the firmware's application".format(a, n))
            return s.bytes.copyOfRange((a - s.addr).toInt(), (a - s.addr).toInt() + n)
        }

        private fun word(b: ByteArray, at: Int) = RamImage.u32(b, at).toInt()
        private fun u32(at: Int) = word(read(at, 4), 0)

        /** The call's result when it is the same over both RAM fills, so nothing the unit holds at run time is in it; else null. */
        private fun run(fn: Int, vararg args: Int, data: List<Pair<Int, ByteArray>> = emptyList(), buffers: List<Pair<Int, Int>> = emptyList()): Answer? {
            val results = machines.map { m ->
                for ((at, bytes) in data) m.memory.put(at, bytes)
                try {
                    m.call(fn, args, buffers)
                } catch (e: UnknownInstruction) {
                    unknown = e.message
                    null
                } catch (e: ThumbFault) {
                    null
                }
            }
            if (machines.sumOf { it.cpu.executed } > ALL_STEPS) throw CatalogException("the firmware's menu takes too long to run")
            val (a, b) = results
            if (a == null || b == null || a.first != b.first || a.second.indices.any { !a.second[it].contentEquals(b.second[it]) }) return null
            return Answer(a.first, a.second)
        }

        private fun slotId(category: Int, page: Int, slot: Int): Int {
            val view = ByteArray(64).also { it[10] = category.toByte(); it[11] = page.toByte() }
            return run(LOOKUP, VIEW, slot, data = listOf(VIEW to view))?.r0
                ?: throw CatalogException("the slot lookup failed for category $category page $page slot $slot" + (unknown?.let { ": $it" } ?: ""))
        }

        private fun label(id: Int): String? =
            run(LABEL, id, DST, LABEL_LEN, data = listOf(DST to ByteArray(64)), buffers = listOf(DST to LABEL_LEN))
                ?.takeIf { it.r0 == 0 }?.let { text(it.buffers[0]) }

        /** (type, default, min, max), the last three as the unit's 32-bit words, or null. */
        private fun limits(id: Int): IntArray? {
            val answer = when {
                id in 0..MAIN_LAST -> {
                    val record = ByteArray(40).also { RamImage.put32(it, 4, id.toLong()) }
                    run(LIMITS_INIT, REC, data = listOf(REC to record), buffers = listOf(REC to 40))
                }
                id >= VIRTUAL_FIRST -> run(LIMITS_GET, id, REC, data = listOf(REC to ByteArray(40)), buffers = listOf(REC to 40))
                id in IO_FIRST until IO_FIRST + IO_COUNT -> return parameterLimits(u32(IO_KEYS + 4 * (id - IO_FIRST)))
                else -> null
            } ?: return null
            if (answer.r0 != 0) return null
            val record = answer.buffers[0]      // {type, value} +8, {type, min} +0x10, {type, max} +0x18
            return intArrayOf(record[8].toInt() and 0xFF, word(record, 0xc), word(record, 0x14), word(record, 0x1c))
        }

        private fun parameterLimits(key: Int): IntArray? {
            if (key !in database.strings.indices) return null
            val name = database.strings[key]
            val p = database.models.firstOrNull()?.params?.lastOrNull { it.key == name } ?: return null
            return intArrayOf(p.type.toInt(), p.default, p.min, p.max)
        }

        private fun valueText(id: Int, kind: Int, value: Int): String? {
            val record = ByteArray(8).also { RamImage.put32(it, 0, kind.toLong()); RamImage.put32(it, 4, value.toLong()) }
            return run(TEXT, id, REC, DST, TEXT_LEN, data = listOf(REC to record, DST to ByteArray(64)), buffers = listOf(DST to TEXT_LEN))
                ?.takeIf { it.r0 == 0 }?.let { text(it.buffers[0]) }
        }

        fun catalog(): Result {
            val last = read(NAV_CMP, 2)
            if (last[1].toInt() != 0x2b) throw CatalogException("the firmware's category navigation is not where it is known to be")
            val pages = u32(PAGES_POINTER)
            val names = u32(NAMES_POINTER)
            val settings = ArrayList<Map<String, Any>>()
            val leftOut = ArrayList<Pair<Int, String>>()
            val seen = HashSet<Int>()
            for (category in 0..(last[0].toInt() and 0xFF)) {
                val title = text(read(u32(names + 4 * category), TITLE_LEN))
                val count = u32(pages + 4 * category)
                if (count !in 0..255) throw CatalogException("category $category of the firmware's menu has $count pages")
                for (page in 0 until count) for (slot in 0 until 3) {
                    val id = slotId(category, page, slot)
                    if (id == EMPTY_SLOT || !seen.add(id)) continue
                    unknown = null
                    val entry = setting(id, title)
                    val met = unknown
                    if (met == null) settings += entry else leftOut += id to met
                }
            }
            return Result(Json.write(settings), leftOut)
        }

        private fun setting(id: Int, title: String): Map<String, Any> {
            val label = label(id)
            val entry = linkedMapOf<String, Any>("id" to id, "page" to title, "name" to if (label.isNullOrEmpty()) "Setting $id" else name(label))
            val limits = limits(id)
            val kind = limits?.get(0)
            if (limits == null || kind !in TYPES) entry["type"] = "int"
            else {
                val (_, default, lo, hi) = limits
                entry["type"] = TYPES.getValue(kind!!)
                if (kind == 3) {
                    entry["min"] = rounded(lo); entry["max"] = rounded(hi); entry["default"] = rounded(default)
                } else {
                    entry["min"] = lo; entry["max"] = hi; entry["default"] = if (kind == 1) default != 0 else default
                    // a range of one value, or of more than MAX_OPTIONS, stays a number
                    if (hi.toLong() - lo in 1 until MAX_OPTIONS) {
                        val values = (0..hi - lo).map { lo + it }
                        // every value's text is asked for, also after one has none: each run leaves registers for the next
                        val texts = values.map { valueText(id, kind, it) }
                        if (texts.none { it == null } && texts != values.map { it.toString() }) {   // else a plain number
                            if (kind == 2) entry["type"] = "enum"
                            entry["options"] = values.zip(texts).filter { !it.second.isNullOrEmpty() }
                                .map { (v, t) -> linkedMapOf("value" to if (kind == 1) v != 0 else v, "label" to t!!) }
                        }
                    }
                }
            }
            if (id >= VIRTUAL_FIRST) entry["readonly"] = true
            return entry
        }
    }

    /** The text up to its zero. */
    private fun text(b: ByteArray): String = String(b, 0, b.indexOf(0).let { if (it < 0) b.size else it }, Charsets.ISO_8859_1)

    /** 'Level\nInput' is shown as 'Input' over 'Level': the name reads top line first. */
    internal fun name(label: String): String = label.split('\n').asReversed().map { it.trim(::space) }.filter { it.isNotEmpty() }
        .joinToString("") { if (it.endsWith("/")) it else "$it " }.trim(::space)

    /** What Python calls white space, among the characters of a byte. */
    private fun space(c: Char) = c in '\t'..'\r' || c in '\u001c'..' ' || c == '\u0085' || c == '\u00a0'

    /** A float's word to four places, ties to even on its exact value (Python's round). */
    internal fun rounded(bits: Int): Double {
        val x = Float.fromBits(bits).toDouble()
        return if (x.isFinite()) BigDecimal(x).setScale(4, RoundingMode.HALF_EVEN).toDouble() else x
    }
}
