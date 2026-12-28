package br.app.hxpad

import br.app.hxpad.platform.Context
import org.json.JSONObject

/**
 * The real gear each model is said to be based on, by the catalog's symbol (assets/gear.json, which says where the names come
 * from). Only what a source says: a model that is not listed has no known gear.
 */
internal class Gear(private val names: Map<String, String>) {
    fun of(symbol: String): String? = names[symbol]
    val symbols get() = names.keys

    companion object {
        const val FILE = "gear.json"
        const val UNKNOWN = "unknown"
        fun parse(json: String): Gear {
            val root = JSONObject(json)
            val names = HashMap<String, String>()
            for (part in listOf("fromHxtra", "gear")) root.optJSONObject(part)?.let { o -> o.keys().forEach { names[it] = o.getString(it) } }
            return Gear(names)
        }
        fun load(context: Context): Gear = runCatching { parse(context.assets.open(FILE).bufferedReader().use { it.readText() }) }.getOrElse { Gear(emptyMap()) }
    }
}
