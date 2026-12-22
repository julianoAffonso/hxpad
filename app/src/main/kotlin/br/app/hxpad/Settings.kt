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
                   val options: List<Pair<Int, String>>, val readonly: Boolean,
                   /** the value the unit starts a number at, where the catalog tells it */
                   val default: Float? = null)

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
                }, d.optBoolean("readonly"), (d.opt("default") as? Number)?.toFloat())
        }
    }.getOrElse { emptyList() } + GLOBAL_EQ

    /**
     * The Global EQ, which the unit keeps in settings of its own (190..203) and shows on a screen apart from Global Settings.
     * Each is a value of the unit's stereo parametric EQ: the store's keys at 0x28e3ec68 + 4 * (id - 0x96) name them, and the
     * ranges are that model's (HD2_EQParametricStereo, stock 3.80). 203 is the key enableGlobalEQ: true is the EQ working.
     */
    private val GLOBAL_EQ = listOf(
        Def(203, "Global EQ", "Global EQ", "bool", null, null, listOf(0 to "Bypassed", 1 to "Active"), false),
        Def(202, "Global EQ", "Apply EQ", "enum", 1f, 3f, listOf(1 to "1/4\"", 2 to "Send", 3 to "1/4\"+Send"), false),
        Def(199, "Global EQ", "Low Cut", "float", 19.9f, 1000f, emptyList(), false),
        Def(192, "Global EQ", "Low Gain", "float", -12f, 12f, emptyList(), false),
        Def(190, "Global EQ", "Low Freq", "float", 20f, 495f, emptyList(), false),
        Def(191, "Global EQ", "Low Q", "float", 0.1f, 10f, emptyList(), false),
        Def(195, "Global EQ", "Mid Gain", "float", -12f, 12f, emptyList(), false),
        Def(193, "Global EQ", "Mid Freq", "float", 125f, 8000f, emptyList(), false),
        Def(194, "Global EQ", "Mid Q", "float", 0.1f, 10f, emptyList(), false),
        Def(198, "Global EQ", "High Gain", "float", -12f, 12f, emptyList(), false),
        Def(196, "Global EQ", "High Freq", "float", 500f, 18000f, emptyList(), false),
        Def(197, "Global EQ", "High Q", "float", 0.1f, 10f, emptyList(), false),
        Def(200, "Global EQ", "High Cut", "float", 1000f, 20100f, emptyList(), false),
    )
}
