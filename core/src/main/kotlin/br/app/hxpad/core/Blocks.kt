package br.app.hxpad.core

/**
 * What the app keeps of blocks on its own, outside any preset: a block copied to be pasted, the values its owner wants a
 * model to start with, and the models marked as favourites. Nothing here talks to the unit: each gives the values to set,
 * and the caller sets them with the commands that add a block and turn its knobs.
 */
object Blocks {
    /** A block as it was when copied: its model, the cab that goes with it (-1: none), on or off, and every value of both. */
    data class Clip(val model: Int, val cab: Int, val on: Boolean, val values: List<Mp>, val second: List<Mp>) {
        companion object {
            fun of(b: Preset.Block) = Clip(b.model, b.secondModel, b.on, b.values, b.second)
        }

        /** Whether the cell's block is already of this model and cab, so only values are left to set. */
        fun sameModel(b: Preset.Block?) = b != null && b.model == model && b.secondModel == cab
    }

    /**
     * A wanted value in the type the block holds there (a whole number keeps the block's own encoding), or null when it is
     * not a value a knob takes or is of another kind (a switch for a number). `wanted` is a value of a block, or what a
     * saved default holds: a Boolean or a number.
     */
    fun typed(held: Mp, wanted: Any?): Mp? = when (held) {
        is Mp.Bool -> when (wanted) { is Mp.Bool -> wanted; is Boolean -> Mp.Bool(wanted); else -> null }
        is Mp.Int -> when (wanted) {
            is Mp.Int -> Mp.Int(wanted.value, held.format)
            is Number -> wanted.toDouble().takeIf { it.isFinite() }?.let { Mp.Int(Math.round(it), held.format) }
            else -> null
        }
        is Mp.F32 -> when (wanted) {
            is Mp.F32 -> wanted
            is Number -> wanted.toFloat().takeIf { it.isFinite() }?.let { Mp.F32(it) }
            else -> null
        }
        else -> null
    }

    /**
     * The values to set, by index, for a block that holds `held` to hold `wanted`: only those that differ, each in the type
     * the block has there. A wanted value the block has no place for, or of another kind, is left out.
     */
    fun changes(held: List<Mp>, wanted: List<Any?>): List<Pair<Int, Mp>> = held.indices.mapNotNull { i ->
        val v = typed(held[i], wanted.getOrNull(i) ?: return@mapNotNull null) ?: return@mapNotNull null
        if (v == held[i]) null else i to v
    }

    /**
     * Whether the unit's count of DSP has room for a block of this cost in the place of one of `replaced` (0 for a free
     * cell); all in hundredths of a per cent. Only a reading of why the unit said no: the unit is the one that decides.
     */
    fun fits(counted: Int, cost: Int, replaced: Int = 0, limit: Int = 9500) = counted - replaced + cost <= limit

    /**
     * A model's knobs as a saved default names them: each by its name, and a name that comes again in the same model with
     * its turn after it ("Level", "Level#2"), so every value has a name of its own and a catalog made again, with knobs
     * added or in another order, still finds them.
     */
    fun keys(names: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return names.map { n -> val k = seen.merge(n, 1, Int::plus)!!; if (k == 1) n else "$n#$k" }
    }

    /** The values of a block to keep as its model's default: those with a named knob, as a Boolean or a number. */
    fun capture(keys: List<String>, values: List<Mp>): Map<String, Any> = buildMap {
        for ((k, v) in keys.zip(values)) if (k.isNotEmpty()) when (v) {
            is Mp.Bool -> put(k, v.value)
            is Mp.Int -> put(k, v.value.toDouble())
            is Mp.F32 -> if (v.value.isFinite()) put(k, v.value.toDouble())
            else -> {}
        }
    }

    /** The values to set, by index, on a block just added for it to start with its model's saved default. */
    fun apply(keys: List<String>, saved: Map<String, Any>, held: List<Mp>): List<Pair<Int, Mp>> = changes(held, keys.map { saved[it] })

    /** A default as the text the app stores: a JSON object, knob name to true, false or a number. */
    fun encode(saved: Map<String, Any>): String = saved.entries.joinToString(",", "{", "}") { (k, v) ->
        val name = buildString {
            for (c in k) when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        // a whole number is written as one; a float by its shortest text, which reads back as the same float
        val text = when (v) { is Boolean -> v.toString(); is Float -> v.toString(); else -> (v as Number).toDouble().let { d -> if (d == Math.rint(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toFloat().toString() } }
        "\"$name\":$text"
    }

    /** The stored text back; a text that is not a default (damaged, or of something else) is no default. */
    fun decode(text: String): Map<String, Any> = runCatching {
        (Json.parse(text) as? Map<*, *>)?.entries?.mapNotNull { (k, v) -> if (k is String && (v is Boolean || (v is Double && v.isFinite()))) k to v!! else null }?.toMap()
    }.getOrNull() ?: emptyMap()

    /**
     * The favourites' own shelf of the model browser: of the shelves offered, the entries whose symbol is a favourite, in
     * the shelves' order and each shelf's own. A favourite the catalog no longer has is simply not there.
     */
    fun <T> favourites(shelves: List<Pair<String, List<T>>>, favourites: Set<String>, symbol: (T) -> String): List<T> =
        shelves.flatMap { it.second }.filter { symbol(it).let { s -> s.isNotEmpty() && s in favourites } }
}
