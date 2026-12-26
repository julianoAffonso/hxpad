package br.app.hxpad.core

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.TreeMap

/** Why no catalog could be read out of a firmware file. */
class CatalogException(message: String) : Exception(message)

/**
 * The model catalog the app shows names and knobs from, read out of an .hxf on the device: the knobs and models of the very
 * build a unit runs, which the two catalogs the app ships cannot know for a build they were not made from. It is tools/catalog.py
 * over again (with the parts of HXtra's tools/patch_amp.py that one uses) and says the same: change one, change the other.
 * core's FirmwareCatalogRealFilesTest compares the two on real firmware.
 *
 * The result is the JSON of those catalogs: by preset ID, each model's symbol, name, category, sub, cost and knobs in the order
 * a preset keeps their values, each with id, name, type, min, max, default, display and, for a choice, labels. Keys come in the
 * order Python's sort_keys writes them; a whole float is written without its point.
 *
 * Only entries 0 (the application, for the table of preset IDs) and 3 (the model database) are kept of the file's fifteen.
 */
object FirmwareCatalog {
    /**
     * Where an application keeps the table of models a preset may name, by the address of its last segment, which tells the
     * builds apart: a word that holds the table's address, and the `movw` that loads its number of rows (patch_amp.py's
     * E0_DEVICES: TAB1_BASE_PTRS[0] and TAB1_CNT_INSN). 3.80 only; a build of HXtra keeps them where stock has them.
     */
    private class Device(val tableAt: Long, val countAt: Long)

    private val DEVICES = mapOf(
        0x28d8fa80L to Device(0x28e01c08L, 0x28e01c74L),     // HX Stomp
        0x28d92230L to Device(0x28e07d28L, 0x28e07d94L),     // HX Stomp XL
    )
    private const val SEGMENTS = 7
    private const val E3_MAGIC = 0x4023245eL
    private const val MODEL_RECORD = 56
    private const val PARAM_RECORD = 32
    private const val ROW = 12
    private const val META_RECORD = 12
    /** the meta type of a value that is an index into the strings */
    private const val META_STRING = 7L

    /** The longest text of a real database has 36 characters. */
    private const val TEXT_MAX = 256

    /** The catalog as JSON, the product the file is for (a key of [RamImage.PRODUCTS]), and what the build says it has ([buildInfo]). */
    class Read(val json: String, val product: Int, val build: BuildInfo? = null)

    fun json(hxf: ByteArray): String = json(ByteArrayInputStream(hxf))

    fun json(hxf: InputStream): String = read(hxf).json

    /** Without holding the file whole (it is some 45 MB). The caller's stream is closed. */
    fun read(hxf: InputStream): Read = try {
        var product = 0
        val (app, database) = RamImage.Hxf(hxf, "the firmware").use { f ->
            product = f.product
            val app = f.entry(true)!!
            f.entry(false); f.entry(false)
            app to f.entry(true)!!
        }
        Read(Json.write(catalog(app, database(database).models.associateBy { it.nameIndex }, Budget(database.size))), product, buildInfo(app))
    } catch (e: RamRunException) {
        throw CatalogException(e.message!!)
    } catch (e: IndexOutOfBoundsException) {
        throw CatalogException("the firmware's model database is not laid out as expected (${e.message})")
    } finally {
        runCatching { hxf.close() }
    }

    /** far more than a real reply takes: some 40 features and as many settings are 2 KB */
    private const val REPLY_MAX = 0x4000
    private const val HEADS_MAX = 64
    private val FEATURE = Regex("[a-z0-9_]{1,64}")

    /**
     * What a build of HXtra answers to command 0x50 ([BuildInfo]): it holds the reply ready in its application (HXtra's
     * tools/features/build_info.py packs it), so the file says it as the unit does. Looked for by its first bytes, a map
     * from 0 to the version and from 1 to a list, and taken only when all of it reads as that reply. Null when there is
     * none, or more than one: then the file does not say.
     */
    internal fun buildInfo(e0: ByteArray): BuildInfo? {
        var found: BuildInfo? = null
        var heads = 0
        for (at in 0..e0.size - 5) {
            // a later version may have more in its map than these four
            if (e0[at].toInt() and 0xFF !in 0x84..0x8f || e0[at + 1].toInt() != 0 || e0[at + 2] < 1 || e0[at + 3].toInt() != 1) continue
            val list = e0[at + 4].toInt() and 0xFF
            if (list !in 0x91..0x9f && list != 0xdc) continue
            if (++heads > HEADS_MAX) return null
            val info = try { BuildInfo.parse(Mp.read(e0.copyOfRange(at, minOf(at + REPLY_MAX, e0.size))).first.takeIf(::isReply)) } catch (e: ProtocolException) { null }
            if (info == null || info.namSlots !in 0..16 || !info.features.all(FEATURE::matches)) continue
            if (found != null) return null
            found = info
        }
        return found
    }

    /** Whether a map has a list, a count and a map of numbers where the reply has them: what [BuildInfo.parse] passes over is no reply here. */
    private fun isReply(v: Mp): Boolean {
        val m = v.map ?: return false
        return !m[1]?.list.isNullOrEmpty() && m[2]?.long != null && m[3]?.map?.entries?.all { (k, x) -> k is Mp.Str && x.long != null } == true
    }

    /** A knob's record: its own name (the key), 1 for an on/off, 2 for a whole number, else a float; the three values as their bits. */
    internal class Param(val key: String, val type: Long, val slot: Long, val min: Int, val max: Int, val default: Int, val meta: Map<String, Any>)

    internal class Model(val nameIndex: Long, val symbol: String, val meta: Map<String, Any>, val params: List<Param>)

    /** Entry 3: its strings, and its models in the order of their records. */
    internal class Database(val strings: List<String>, val models: List<Model>)

    /** A little-endian image read by offset; anything past its end is an [IndexOutOfBoundsException]. */
    private class Words(val b: ByteArray) {
        fun int(at: Long): Int {
            if (at < 0 || at + 4 > b.size) throw IndexOutOfBoundsException("offset $at of ${b.size}")
            val i = at.toInt()
            return (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or ((b[i + 2].toInt() and 0xFF) shl 16) or (b[i + 3].toInt() shl 24)
        }
        fun word(at: Long): Long = int(at).toLong() and 0xFFFFFFFFL
    }

    /**
     * How many records may be read out of a database of that size. In a real one they fill a third of it: four times what
     * could lie in it side by side is a file that names the same ones over and over.
     */
    private class Budget(size: Int) {
        private var knobs = 4L * size / PARAM_RECORD
        private var named = 4L * size / META_RECORD
        fun take(knobs: Long, named: Long) {
            this.knobs -= knobs; this.named -= named
            if (this.knobs < 0 || this.named < 0) throw CatalogException("the firmware's model database has too many knobs")
        }
    }

    /** Entry 3 read; a model's [Model.nameIndex], its symbol's place in the strings, is the number the application's table names it by. */
    internal fun database(e3: ByteArray): Database {
        val w = Words(e3)
        if (w.word(0) != E3_MAGIC) throw CatalogException("the firmware's model database has magic 0x%x".format(w.word(0)))
        val strAt = w.word(12); val modelsAt = w.word(24); val modelCount = w.word(28)
        val stringCount = w.word(strAt)
        // every string has a 12-byte record, so a count that cannot fit is damage, not a reason to make a huge list
        if (stringCount > e3.size / 12) throw IndexOutOfBoundsException("$stringCount strings")
        val data = strAt + 8 + 12 * stringCount
        val budget = Budget(e3.size)
        val strings = List(stringCount.toInt()) { i ->
            val from = data + w.word(strAt + 8 + 12L * i)
            val length = w.word(strAt + 8 + 12L * i + 8)
            if (from + length > e3.size) throw IndexOutOfBoundsException("string $i")
            if (length > TEXT_MAX) throw CatalogException("a text of the firmware's model database is too long ($length)")
            String(e3, from.toInt(), length.toInt(), Charsets.ISO_8859_1)
        }
        fun string(i: Long): String = strings[if (i < strings.size) i.toInt() else throw IndexOutOfBoundsException("string $i")]
        /** A record's named values: a text (String), or the word as it is (Long). */
        fun meta(at: Long, count: Long): Map<String, Any> {
            budget.take(0, count)
            val m = HashMap<String, Any>()
            for (k in 0 until count) {
                val p = at + 12 * k
                val type = w.word(p + 4); val v = w.word(p + 8)
                m[string(w.word(p))] = if (type == META_STRING && v < strings.size) strings[v.toInt()] else v
            }
            return m
        }
        val out = ArrayList<Model>()
        for (i in 0 until modelCount) {
            val at = modelsAt + MODEL_RECORD * i
            fun field(n: Int) = w.word(at + 4L * n)
            val paramsAt = field(11)
            budget.take(field(7), 0)
            val params = ArrayList<Param>()
            for (p in 0 until field(7)) {
                val r = paramsAt + PARAM_RECORD * p
                params += Param(string(w.word(r + 8)), w.word(r + 12), w.word(r + 16), w.int(r + 20), w.int(r + 24), w.int(r + 28), meta(w.word(r + 4), w.word(r)))
            }
            out += Model(field(2), string(field(2)), meta(field(1), field(0)), params)
        }
        return Database(strings, out)
    }

    /** The catalog: the rows of the application's table (name, preset ID, DSP cost) that the database has a model for. */
    private fun catalog(e0: ByteArray, byName: Map<Long, Model>, budget: Budget): Map<Int, Any> {
        val (segments, _) = RamImage.appSegments(e0, "the firmware")
        val device = segments.takeIf { it.size == SEGMENTS }?.let { DEVICES[it.last().addr] }
            ?: throw CatalogException("the firmware's application is neither the HX Stomp's nor the HX Stomp XL's 3.80 (${segments.size} segments, the last at 0x%x)".format(segments.lastOrNull()?.addr ?: 0L))
        /** n bytes of the application at that address. */
        fun read(at: Long, n: Int): Words {
            val s = segments.firstOrNull { it.addr <= at && at + n <= it.addr + it.bytes.size }
                ?: throw CatalogException("0x%x (+%d) is not in the firmware's application".format(at, n))
            val from = (at - s.addr).toInt()
            return Words(s.bytes.copyOfRange(from, from + n))
        }
        val table = read(device.tableAt, 4).word(0)
        val count = movw(read(device.countAt, 4).word(0))
        val out = TreeMap<Int, Any>()
        for (k in 0 until count) {
            val row = read(table + ROW * k, ROW)
            val model = byName[row.word(0)] ?: continue
            budget.take(model.params.size.toLong(), 0)
            out[(row.word(4) and 0xFFFF).toInt()] = entry(model, row.word(8))
        }
        return out
    }

    /** The number a Thumb-2 `movw Rd, #imm16` loads; [word] is the instruction's two halfwords, the first one low. */
    internal fun movw(word: Long): Int {
        val first = (word and 0xFFFF).toInt()
        val second = ((word shr 16) and 0xFFFF).toInt()
        if (first and 0xFBF0 != 0xF240 || second and 0x8000 != 0)
            throw CatalogException("the firmware's application has no movw where the number of models is (%04x %04x)".format(first, second))
        return ((first and 0xF) shl 12) or (((first shr 10) and 1) shl 11) or (((second shr 12) and 7) shl 8) or (second and 0xFF)
    }

    private fun entry(m: Model, cost: Long): Map<String, Any> = sortedMapOf(
        "symbol" to m.symbol, "name" to (m.meta["displayName"]?.takeIf(::says) ?: m.symbol),
        "category" to (m.meta["category"] ?: ""), "sub" to (m.meta["subcategory"] ?: ""), "cost" to cost,
        "knobs" to m.params.sortedBy { it.slot }.map(::knob),
    )

    /** Whether a meta value says something: not an empty text, not a zero. */
    private fun says(v: Any): Boolean = v != "" && v != 0L

    /**
     * What a knob is called: its displayName; without one its key, as the unit shows it. A model added to the firmware keeps a
     * name of several words in displayNameShort alone, its key being the same name with the spaces out ("Octave -1" under the
     * key "Octave-1"): then the short name is the name. A stock short name is the key cut to the seven characters of the unit's
     * screen ("Psition" for "Position"), and is not.
     */
    internal fun knobName(key: String, meta: Map<String, Any>): Any {
        meta["displayName"]?.takeIf(::says)?.let { return it }
        val short = meta["displayNameShort"] as? String ?: ""
        return if (short != key && short.replace(" ", "") == key) short else key
    }

    /**
     * The names of a choice's values, by the value a preset keeps: the parameter's meta has one text a value ('0': 'Fuzz 1',
     * '1': 'Fuzz 2'; for an on/off 'false' and 'true', both or neither). Only the values the knob can take: some records name more.
     */
    internal fun valueLabels(meta: Map<String, Any>, kind: String, lo: Long, hi: Long): Map<String, Any> {
        val out = TreeMap<String, Any>()
        if (kind == "bool") {
            val off = meta["false"]?.takeIf(::says)
            val on = meta["true"]?.takeIf(::says)
            if (off != null && on != null) { out["0"] = off; out["1"] = on }
        } else if (kind == "int") {
            for ((key, text) in meta) {
                val digits = key.trimStart('-')
                if (digits.isEmpty() || digits.any { it !in '0'..'9' } || text !is String || text.isEmpty()) continue
                val value = key.toLongOrNull() ?: continue
                if (value in lo..hi) out[value.toString()] = text
            }
        }
        return out
    }

    /** A knob as the catalog says it: an int's values are the whole numbers its floats' bits are, an on/off's whether they are not zero. */
    internal fun knob(p: Param): Map<String, Any> {
        val kind = when (p.type) { 1L -> "bool"; 2L -> "int"; else -> "float" }
        fun value(bits: Int): Any = when (kind) {
            "int" -> bits
            "bool" -> bits and 0x7FFFFFFF != 0      // either zero is off
            else -> Float.fromBits(bits)
        }
        val lo: Any = if (kind == "bool") 0 else value(p.min)
        val hi: Any = if (kind == "bool") 1 else value(p.max)
        // id: the knob's own name in the firmware, the one a preset file of HX Edit (.hlx) calls it by
        val out = sortedMapOf("id" to p.key, "name" to knobName(p.key, p.meta), "type" to kind, "min" to lo, "max" to hi,
            "default" to value(p.default), "display" to (p.meta["displayType"] ?: ""))
        val labels = if (kind == "int") valueLabels(p.meta, kind, p.min.toLong(), p.max.toLong()) else valueLabels(p.meta, kind, 0, 1)
        if (labels.isNotEmpty()) out["labels"] = labels
        return out
    }
}
