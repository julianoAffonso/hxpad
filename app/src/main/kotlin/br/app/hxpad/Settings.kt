package br.app.hxpad

import android.content.Context
import org.json.JSONArray

/**
 * The unit's Global Settings as its own menu shows them, in menu order: made from the firmware the unit runs
 * (tools/settings.py). Without the file the settings screen has nothing to show.
 */
object Settings {
    data class Def(val id: Int, val page: String, val name: String, val type: String, val min: Float?, val max: Float?,
                   /** value (a bool as 0 or 1) and the text the unit shows for it */
                   val options: List<Pair<Int, String>>, val readonly: Boolean)

    fun load(context: Context): List<Def> = runCatching {
        val root = JSONArray(context.assets.open("settings.json").bufferedReader().use { it.readText() })
        List(root.length()) { i ->
            val d = root.getJSONObject(i)
            val o = d.optJSONArray("options")
            Def(d.getInt("id"), d.optString("page"), d.optString("name"), d.optString("type"),
                if (d.has("min")) d.getDouble("min").toFloat() else null, if (d.has("max")) d.getDouble("max").toFloat() else null,
                if (o == null) emptyList() else List(o.length()) {
                    val e = o.getJSONObject(it)
                    val v = e.get("value")
                    (if (v is Boolean) (if (v) 1 else 0) else (v as Number).toInt()) to e.getString("label")
                }, d.optBoolean("readonly"))
        }
    }.getOrElse { emptyList() }
}
