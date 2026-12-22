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
    }.getOrElse { emptyList() } + GLOBAL_EQ

    /**
     * The Global EQ, which the unit keeps in settings of its own (190..203) and shows on a screen apart from Global Settings.
     * The ranges are wide on purpose: the unit refuses what is outside its own.
     */
    private val GLOBAL_EQ = listOf(
        Def(203, "Global EQ", "Global EQ", "bool", null, null, listOf(1 to "Bypassed", 0 to "Active"), false),
        Def(199, "Global EQ", "Low Cut", "float", 19.9f, 1000f, emptyList(), false),
        Def(192, "Global EQ", "Low Gain", "float", -12f, 12f, emptyList(), false),
        Def(190, "Global EQ", "Low Freq", "float", 20f, 1000f, emptyList(), false),
        Def(191, "Global EQ", "Low Q", "float", 0.1f, 10f, emptyList(), false),
        Def(195, "Global EQ", "Mid Gain", "float", -12f, 12f, emptyList(), false),
        Def(193, "Global EQ", "Mid Freq", "float", 125f, 8000f, emptyList(), false),
        Def(194, "Global EQ", "Mid Q", "float", 0.1f, 10f, emptyList(), false),
        Def(198, "Global EQ", "High Gain", "float", -12f, 12f, emptyList(), false),
        Def(196, "Global EQ", "High Freq", "float", 500f, 20000f, emptyList(), false),
        Def(197, "Global EQ", "High Q", "float", 0.1f, 10f, emptyList(), false),
        Def(200, "Global EQ", "High Cut", "float", 1000f, 20100f, emptyList(), false),
    )
}
