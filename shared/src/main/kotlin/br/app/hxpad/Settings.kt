package br.app.hxpad

import br.app.hxpad.core.Firmware
import br.app.hxpad.platform.Context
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
                   val default: Float? = null) {
        /** Whether the unit's own menu offers this value for the setting. */
        fun takes(v: br.app.hxpad.core.Mp): Boolean = !readonly && when (v) {
            is br.app.hxpad.core.Mp.Bool -> type == "bool"
            is br.app.hxpad.core.Mp.F32 -> type == "float" && v.value >= (min ?: v.value) && v.value <= (max ?: v.value)
            is br.app.hxpad.core.Mp.Int -> if (options.isNotEmpty()) type == "enum" && options.any { it.first.toLong() == v.value }
                else type != "bool" && type != "float" && v.value >= (min ?: 0f) && v.value <= (max ?: v.value.toFloat())
            else -> false
        }
    }

    /**
     * Whether the app may not write the setting. A customised firmware's own are written where the unit says it takes them over
     * USB ([takesOwn]), and of those only the ones the app knows: what another build keeps under a number of its own is shown.
     */
    fun locked(d: Def, takesOwn: Boolean) = d.readonly && !(takesOwn && feature(d.id) != null)

    /** Line 6's Global Settings, read from its firmware as it is. */
    const val STOCK = "settings-stock.json"
    /** Those of a customised firmware (HXtra) with every feature that has settings of its own. */
    const val CUSTOM = "settings.json"

    /**
     * Which feature of a customised firmware a setting of its own belongs to, by the setting's ID (HXtra's virtual settings,
     * 0xcc and up): the held footswitches, the I/O meters, the DSP display, More Blocks, the VOLUME knob's Off.
     */
    fun feature(id: Int): String? = when (id) {
        in 210..222, 252 -> Firmware.LONG_PRESS
        253, 254 -> Firmware.IO_METER
        in 227..229 -> DSP_METER
        245 -> Firmware.MORE_BLOCKS
        244 -> Firmware.VOLUME_OFF
        else -> null
    }
    private const val DSP_METER = "dsp_meter"
    /** HXtra's Volume Controls (with Off) stands where Line 6's is in the menu. */
    private const val VOLUME_CONTROLS = 156
    private const val VOLUME_CONTROLS_CUSTOM = 244

    /**
     * The settings a unit on that firmware has, from Line 6's list and a customised firmware's: Line 6's alone on its own
     * firmware; on a customised one, of that firmware's own settings only those of a feature it has (a build that does not
     * say what it has is taken as having them, as before it could be asked), and Line 6's Volume Controls where the build
     * has not replaced it. One of no feature the app knows is there too: only a list read from the user's own firmware file has
     * such, and it is that build's ([locked]: shown, not written). The Global EQ, which every firmware has, is in both lists.
     */
    fun on(firmware: Firmware, stock: List<Def>, custom: List<Def>): List<Def> {
        if (!firmware.customised) return stock
        if (firmware.kind == Firmware.Kind.HXTRA_UNTOLD) return custom
        val volume = stock.firstOrNull { it.id == VOLUME_CONTROLS }
        return custom.mapNotNull { d ->
            val f = feature(d.id)
            when {
                f == null || firmware.has(f) -> d
                d.id == VOLUME_CONTROLS_CUSTOM -> volume
                else -> null
            }
        }
    }

    fun load(context: Context, file: String = STOCK): List<Def> = runCatching { parse(context.assets.open(file).bufferedReader().use { it.readText() }) }.getOrElse { emptyList() } + GLOBAL_EQ

    /** The settings of a firmware from their JSON, as tools/settings.py and core's `FirmwareSettings` write it; without the Global EQ. */
    fun parse(json: String): List<Def> {
        val root = JSONArray(json)
        return List(root.length()) { i ->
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
    }

    /** [parse] with the Global EQ, which every firmware has. */
    fun learned(json: String): List<Def> = parse(json) + GLOBAL_EQ

    fun isGlobalEq(id: Int) = id in 190..203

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
