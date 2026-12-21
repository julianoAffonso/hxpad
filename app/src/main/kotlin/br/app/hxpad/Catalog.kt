package br.app.hxpad

import android.content.Context
import org.json.JSONObject

/**
 * The models a block may hold, by preset ID, with their knobs in the order a preset keeps their values: made from the firmware
 * the unit runs (tools/catalog.py), so the knobs a build adds are named too. Without the file every block shows its number and
 * plain values.
 */
class Catalog(private val models: Map<Int, Model>) {
    data class Knob(val name: String, val type: String, val min: Float, val max: Float, val display: String)
    data class Model(val name: String, val category: String, val cost: Int, val knobs: List<Knob>)

    operator fun get(id: Int): Model? = models[id]

    companion object {
        fun load(context: Context): Catalog = runCatching {
            val root = JSONObject(context.assets.open("catalog.json").bufferedReader().use { it.readText() })
            Catalog(root.keys().asSequence().associate { id ->
                val m = root.getJSONObject(id)
                val knobs = m.getJSONArray("knobs")
                id.toInt() to Model(m.getString("name"), m.getString("category"), m.optInt("cost"),
                    List(knobs.length()) { i ->
                        val k = knobs.getJSONObject(i)
                        Knob(k.getString("name"), k.getString("type"), k.optDouble("min", 0.0).toFloat(), k.optDouble("max", 1.0).toFloat(), k.optString("display"))
                    })
            })
        }.getOrElse { Catalog(emptyMap()) }
    }
}
