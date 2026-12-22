package br.app.hxpad

import android.content.Context
import org.json.JSONObject

/**
 * The models a block may hold, by preset ID, with their knobs in the order a preset keeps their values: made from the firmware
 * the unit runs (tools/catalog.py), so the knobs a build adds are named too, and so are the values of a knob that is a choice.
 * Without the file every block shows its number and plain values.
 */
class Catalog(private val models: Map<Int, Model>) {
    data class Knob(val name: String, val type: String, val min: Float, val max: Float, val display: String, val default: Float = 0f,
                    /** the knob's own name in the firmware, the one a preset file of HX Edit calls it by */
                    val id: String = "",
                    /** a choice's values by name, as the firmware names them ("Fuzz 1", "Fuzz 2"; an on/off's two under 0 and 1): empty for a number */
                    val labels: Map<Int, String> = emptyMap()) {
        /** The name of that value, when it has one. */
        fun label(value: Long): String? = labels[value.toInt()]
        /** An on/off whose two states have names of their own ("Slow", "Fast"), not just off and on. */
        val named: Boolean get() = labels.size == 2 && !(labels[0].equals("off", true) && labels[1].equals("on", true))
    }
    data class Model(val name: String, val category: String, val cost: Int, val knobs: List<Knob>, val symbol: String = "")

    operator fun get(id: Int): Model? = models[id]

    private val bySymbol: Map<String, Int> by lazy { models.entries.associate { it.value.symbol to it.key } }

    /** The model of that symbol. (Which model a preset file of HX Edit names is core's to say: `Hlx.model`.) */
    fun id(symbol: String): Int? = bySymbol[symbol]

    /** The models a block may be given, by category, each list in name order; the routing ends (input, output, split, join) are not blocks. */
    val browser: List<Pair<String, List<Pair<Int, Model>>>> = models.entries
        .filter { it.value.category !in NOT_BLOCKS && it.value.category.isNotEmpty() }
        .groupBy { shelf(it.value) }
        .map { (c, l) -> c to l.map { it.key to it.value }.sortedBy { it.second.name.lowercase() } }
        .sortedBy { ORDER.indexOf(it.first).let { i -> if (i < 0) 99 else i } }

    companion object {
        /** Where the browser lists a model: its category, but for the capture players, which get a shelf of their own at the top. */
        fun shelf(m: Model) = if (m.symbol.contains("NAM")) "nam" else m.category
        private val NOT_BLOCKS = setOf("input", "output", "split", "join")
        private val ORDER = listOf("nam", "distortion", "dynamics", "eq", "modulation", "delay", "reverb", "pitch", "synth", "filter", "wah",
            "amp", "preamp", "cab", "cab_ir_interp", "ir", "volume", "send", "return", "fxloop", "looper")
        fun load(context: Context): Catalog = runCatching {
            val root = JSONObject(context.assets.open("catalog.json").bufferedReader().use { it.readText() })
            Catalog(root.keys().asSequence().associate { id ->
                val m = root.getJSONObject(id)
                val knobs = m.getJSONArray("knobs")
                id.toInt() to Model(m.getString("name"), m.getString("category"), m.optInt("cost"),
                    List(knobs.length()) { i ->
                        val k = knobs.getJSONObject(i)
                        Knob(k.getString("name"), k.getString("type"), k.optDouble("min", 0.0).toFloat(), k.optDouble("max", 1.0).toFloat(), k.optString("display"), k.optDouble("default", 0.0).toFloat(), k.optString("id"),
                            k.optJSONObject("labels")?.let { l -> l.keys().asSequence().associate { it.toInt() to l.getString(it) } } ?: emptyMap())
                    }, m.optString("symbol"))
            })
        }.getOrElse { Catalog(emptyMap()) }
    }
}
