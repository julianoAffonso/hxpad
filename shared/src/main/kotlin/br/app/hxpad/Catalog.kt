package br.app.hxpad

import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Context
import org.json.JSONObject

/**
 * The models a block may hold, by preset ID, with their knobs in the order a preset keeps their values: made from the firmware
 * the unit runs (tools/catalog.py), so the knobs a build adds are named too, and so are the values of a knob that is a choice.
 * Without the file every block shows its number and plain values.
 */
class Catalog(private val models: Map<Int, Model>,
              /** the same model numbers as other catalogs have them (Line 6's, a customised firmware's): what a block may turn out to be */
              private val others: List<Map<Int, Model>> = emptyList(),
              /** which values of a block the unit has no knob for, when that is not this catalog's to say ([learnedFor]) */
              private val cut: ((id: Int, kind: Int, sent: List<Mp>, second: Boolean) -> IntRange?)? = null) {
    data class Knob(val name: String, val type: String, val min: Float, val max: Float, val display: String, val default: Float = 0f,
                    /** the knob's own name in the firmware, the one a preset file of HX Edit calls it by */
                    val id: String = "",
                    /** a choice's values by name, as the firmware names them ("Fuzz 1", "Fuzz 2"; an on/off's two under 0 and 1): empty for a number */
                    val labels: Map<Int, String> = emptyMap(),
                    /** not shown and not written by the app (core's `Firmware.hidden`): the unit sets it itself */
                    val hidden: Boolean = false,
                    /** a value the unit's build has and no catalog names (`Firmware.added`): shown by its number, not turned */
                    val unknown: Boolean = false) {
        /** The name of that value, when it has one. */
        fun label(value: Long): String? = labels[value.toInt()]
        /** An on/off whose two states have names of their own ("Slow", "Fast"), not just off and on. */
        val named: Boolean get() = labels.size == 2 && !(labels[0].equals("off", true) && labels[1].equals("on", true))
    }
    data class Model(val name: String, val category: String, val cost: Int, val knobs: List<Knob>, val symbol: String = "",
                     /** the list's own subcategory: mono or stereo for an effect, guitar or bass for an amp */ val sub: String = "")

    operator fun get(id: Int): Model? = models[id]

    /**
     * What to call a model the unit holds in a block: this catalog's, else another's (a block of HXtra's own on a build that
     * did not say it has it is still that block, by its number, which nothing else takes).
     */
    fun named(id: Int): Model? = models[id] ?: others.firstNotNullOfOrNull { it[id] }

    /**
     * This catalog (Line 6's) as a unit on that firmware has it, with a customised firmware's catalog for what such a unit
     * adds: core's `Firmware` says which knobs, which model and which cost, feature by feature.
     */
    fun on(firmware: Firmware, custom: Catalog): Catalog = Catalog((models.keys + custom.models.keys).mapNotNull { id ->
        val s = models[id]
        val c = custom.models[id]
        id to when {
            c == null -> s!!
            s == null -> if (firmware.offers(c.symbol)) c else return@mapNotNull null
            s.symbol != c.symbol -> if (Firmware.replaced(c.symbol, firmware)) c else s
            else -> s.copy(cost = Firmware.cost(s.cost, c.cost, firmware), knobs = Firmware.knobs(s.knobs, c.knobs, Knob::id, firmware))
        }
    }.toMap(), listOf(models, custom.models))

    /**
     * The knobs of a block as the unit sent it: this catalog's for its model when the values are that model's (as many, and
     * of the knobs' types: `Firmware.agrees`), else those of the catalog they do agree with (a customised build that did not
     * say what it has, or said less), else none. With none the values show plain: a name is never put on a value that may
     * be another. A block that starts as a model does and goes on (a build with knobs of its own after the model's) keeps the
     * model's names on the first values, and the rest are [Knob.unknown]: of the catalogs, the one that names the most.
     */
    fun knobs(id: Int, kind: Int, sent: List<Mp>, second: Boolean = false): List<Knob> {
        val all = (listOf(models) + others).mapNotNull { it[id] }
        all.firstOrNull { m -> Firmware.agrees(m.category, m.knobs.map { it.id }, m.knobs.map { it.type }, kind, sent, second) }?.let { return it.knobs }
        return all.map { m -> m to Firmware.added(m.category, m.symbol, m.knobs.map { it.id }, m.knobs.map { it.type }, kind, sent, second) }
            .filter { it.second > 0 }.maxByOrNull { it.first.knobs.size }
            ?.let { (m, more) -> m.knobs + List(more) { Knob("", "", 0f, 1f, "", unknown = true) } } ?: emptyList()
    }

    /**
     * A preset from a file or a backup as this unit takes it: without the values of knobs only another build has, for which
     * the unit would leave the whole preset empty (core's `Preset.fitted`).
     */
    fun fit(p: Preset): Preset = p.fitted(cut ?: ::lacking)

    private fun lacking(id: Int, kind: Int, sent: List<Mp>, second: Boolean): IntRange? {
        val m = models[id] ?: return null
        return others.firstNotNullOfOrNull { l -> l[id]?.takeIf { it.symbol == m.symbol }?.let { f ->
            Firmware.extra(m.category, m.knobs.map { it.id }, m.knobs.map { it.type }, f.knobs.map { it.id }, f.knobs.map { it.type }, kind, sent, second) } }
    }

    /**
     * This catalog, read from the firmware file of the unit's own build (core's `FirmwareCatalog`), as that unit has it: all
     * of it, since it is that build's, less a block of HXtra's own that such a unit has not (`Firmware.offers`: the file is of
     * another build than the unit's). The catalogs the app ships stay behind it for a block whose values are not this catalog's.
     *
     * It names, and takes no value out of a preset ([fit]) by itself: only what the shipped catalogs say the build's features
     * lack ([plain], the catalog the unit has without the file) and the file does not have either is cut. With [plain] null,
     * when it is not certain that the file is this build's, nothing is.
     */
    fun learnedFor(firmware: Firmware, shipped: List<Catalog>, plain: Catalog? = null): Catalog =
        Catalog(models.filter { (_, m) -> Firmware.OWN_BLOCKS.none { it.symbol == m.symbol } || firmware.offers(m.symbol) },
            shipped.map { it.models }) { id, kind, sent, second ->
            val m = models[id]
            if (plain == null || (m != null && Firmware.agrees(m.category, m.knobs.map { it.id }, m.knobs.map { it.type }, kind, sent, second))) null
            else plain.lacking(id, kind, sent, second)
        }

    /** Whether it has the very models the other has. */
    fun same(other: Catalog) = models == other.models

    /**
     * Which features of HXtra this catalog, read from a firmware file, shows: true for one whose knobs or block it has, false
     * for one it has nothing of where it would be; one that cannot be told is left out. [stock] and [custom]: the shipped ones.
     */
    fun marks(stock: Catalog, custom: Catalog): Map<String, Boolean> {
        val seen = HashMap<String, Boolean>()
        val as6 = HashMap<String, Int>()        // of a feature's models, those just as Line 6 has them, less those with other knobs
        for ((id, c) in custom.models) {
            val s = stock.models[id]?.takeIf { it.symbol == c.symbol } ?: continue
            val plain = s.knobs.map { it.id }
            val features = c.knobs.map { it.id }.minus(plain.toSet()).mapNotNull { k -> Firmware.ADDED_KNOBS[k]?.let { k to it } }
            val m = models[id]?.takeIf { it.symbol == s.symbol } ?: continue
            val more = m.knobs.map { it.id }.minus(plain.toSet())
            for ((_, f) in features.filter { (knob, _) -> knob in more }) seen[f] = true
            for (f in features.map { it.second }.distinct()) as6.merge(f, if (more.isEmpty()) 1 else -1, Int::plus)
        }
        // knobs none of which the app knows there may be the feature's in a newer HXtra: where they are the rule, they say nothing
        for ((f, n) in as6) if (n > 0) seen.putIfAbsent(f, false)
        for (b in Firmware.OWN_BLOCKS) if (models[b.id]?.symbol == b.symbol) seen[b.feature] = true else if (models[b.id] == null) seen[b.feature] = false
        return seen
    }

    /** Whether the capture player is in it. */
    val hasNam: Boolean get() = models.values.any { it.symbol.contains("NAM") }

    val size get() = models.size

    private val bySymbol: Map<String, Int> by lazy { models.entries.associate { it.value.symbol to it.key } }

    /** The model of that symbol. (Which model a preset file of HX Edit names is core's to say: `Hlx.model`.) */
    fun id(symbol: String): Int? = bySymbol[symbol]

    /**
     * A cab of 3.50 on is two models: one that plays alone or behind an amp, and one for each half of a pair of cabs, with Pan and
     * Delay besides. So the unit's own presets have them. [alone] and [paired] give the one of the two; any other model is itself.
     */
    fun alone(id: Int): Int = models[id]?.symbol?.takeIf { it.endsWith(PAIR) }?.let { id(it.removeSuffix(PAIR)) } ?: id
    fun paired(id: Int): Int = models[id]?.symbol?.let { id(it + PAIR) } ?: id

    /** Every model a block may hold, those of a pair of cabs too. */
    val blocks: List<Pair<Int, Model>> by lazy { models.entries.filter { it.value.category !in NOT_BLOCKS && it.value.category.isNotEmpty() }.map { it.key to it.value } }

    /** The models a block may be given, by category, each list in name order; the routing ends (input, output, split, join) are not blocks. */
    val browser: List<Pair<String, List<Pair<Int, Model>>>> by lazy { blocks
        .filter { alone(it.first) == it.first }
        .groupBy { shelf(it.second) }
        .map { (c, l) -> c to l.sortedBy { it.second.name.lowercase() } }
        .sortedBy { ORDER.indexOf(it.first).let { i -> if (i < 0) 99 else i } } }

    companion object {
        /** Where the browser lists a model: its category, but for the capture players, which get a shelf of their own at the top. */
        fun shelf(m: Model) = if (m.symbol.contains("NAM")) "nam" else m.category
        internal const val PAIR = "WithPan"
        /** four of the older cabs, which Line 6's firmware calls all by the name of a fifth: what their symbols say they are */
        private const val FIFTH = "4x12 SoloLead EM"
        private val CABS = mapOf("HD2_Cab1x12CaliExt" to "1x12 Cali EXT", "HD2_Cab1x12CaliIV" to "1x12 Cali IV", "HD2_Cab1x12DelSol" to "1x12 Del Sol", "HD2_Cab1x18DelSol" to "1x18 Del Sol")
        private val NOT_BLOCKS = setOf("input", "output", "split", "join")
        private val ORDER = listOf("nam", "distortion", "dynamics", "eq", "modulation", "delay", "reverb", "pitch", "synth", "filter", "wah",
            "amp", "preamp", "cab", "cab_ir_interp", "ir", "volume", "send", "return", "fxloop", "looper")
        /** Line 6's catalog, read from its firmware as it is. */
        const val STOCK = "catalog-stock.json"
        /** The catalog of a customised firmware (HXtra) with every feature that changes a model. */
        const val CUSTOM = "catalog.json"

        fun load(context: Context, file: String = STOCK): Catalog = runCatching { parse(context.assets.open(file).bufferedReader().use { it.readText() }) }.getOrElse { Catalog(emptyMap()) }

        /** A catalog from its JSON, as tools/catalog.py and core's `FirmwareCatalog` write it. */
        fun parse(json: String): Catalog {
            val root = JSONObject(json)
            return Catalog(root.keys().asSequence().associate { id ->
                val m = root.getJSONObject(id)
                val knobs = m.getJSONArray("knobs")
                val hidden = Firmware.hidden(m.optString("symbol"))
                id.toInt() to Model(m.getString("name").let { n -> if (n == FIFTH) CABS[m.optString("symbol")] ?: n else n }, m.getString("category"), m.optInt("cost"),
                    List(knobs.length()) { i ->
                        val k = knobs.getJSONObject(i)
                        Knob(k.getString("name"), k.getString("type"), k.optDouble("min", 0.0).toFloat(), k.optDouble("max", 1.0).toFloat(), k.optString("display"), k.optDouble("default", 0.0).toFloat(), k.optString("id"),
                            k.optJSONObject("labels")?.let { l -> l.keys().asSequence().associate { it.toInt() to l.getString(it) } } ?: emptyMap(), k.optString("id") in hidden)
                    }, m.optString("symbol"), m.optString("sub"))
            })
        }
    }
}
