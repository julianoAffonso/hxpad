package br.app.hxpad.core

/**
 * What the unit runs, as far as it tells over USB, and what follows from it for the app: which catalog, which knobs, what is
 * offered. These are asked once, as a session starts:
 * - the edit buffer (every firmware): its section 7 names the firmware's version (key 35: 0x03800000 is 3.80.0), the device
 *   (key 36: "P33" is an HX Stomp) and the build (key 37). A customised firmware built on 3.80.0 says 3.80.0 too.
 * - HXtra's build info (command 0x50, its newest builds): the features built in, by name, and the NAM A2 Lite slots.
 * - HXtra's editor extras (command 0x36): a customised build from before it told what it has.
 * - where neither answers, one setting of each feature of HXtra that has settings of its own ([OWN_SETTINGS]): Line 6's
 *   firmware has no setting at those numbers and refuses them, so one that answers is a customised build older still.
 * Line 6's own firmware refuses all of these, and that is how it is known: no answer is [Kind.STOCK]. A customised build
 * with none of them (no extras, no feature with a setting) cannot be told from Line 6's; see [agrees] for what
 * still keeps its blocks read right.
 *
 * A customised build is not one thing: its features are chosen when it is built. With build info each is taken by its own
 * name. A build with the extras and no build info ([Kind.HXTRA_UNTOLD]) cannot say, and is taken for the build the app's
 * HXtra catalog was made from (every feature of that catalog), as the app did before it could ask; what such a unit does
 * not have shows in what it answers (a setting it has no value for, a block with fewer values), and those are never guessed.
 */
data class Firmware(val kind: Kind, val features: Set<String> = emptySet(), val namSlots: Int = 0,
                    /** the firmware's version as the edit buffer carries it, or null before one was read */
                    val version: Int? = null, val device: String = "", val build: String = "") {
    enum class Kind { STOCK, HXTRA_UNTOLD, HXTRA }

    val customised get() = kind != Kind.STOCK

    /** A feature of HXtra by its name there (the names build info lists). */
    fun has(feature: String) = when (kind) {
        Kind.STOCK -> false
        Kind.HXTRA -> feature in features
        Kind.HXTRA_UNTOLD -> true
    }

    /** The NAM A2 Lite block sits on the Xenomorph Fuzz's model. */
    val nam get() = when (kind) {
        Kind.STOCK -> false
        Kind.HXTRA -> namSlots > 0
        Kind.HXTRA_UNTOLD -> true
    }

    /**
     * The catalogs the app carries were read from this firmware: an HX Stomp's 3.80.0. On any other (another version, another
     * device, or a unit that names none) the app does not know which models and knobs the unit has.
     */
    val known get() = version == KNOWN_VERSION && device == KNOWN_DEVICE

    /** "3.80.0" for 0x03800000; empty when the unit named none. */
    val versionText get() = version?.let { "%x.%02x.%x".format(it ushr 24 and 0xff, it ushr 16 and 0xff, it ushr 8 and 0xff) }.orEmpty()

    /**
     * Whether a unit on this firmware is offered a model that only HXtra's catalog has. A block of HXtra's own ([OWN_BLOCKS])
     * is there when the build lists its feature: one that cannot say is older than the block. Any other such model goes to
     * a build that cannot say, with the rest of that catalog.
     */
    fun offers(symbol: String): Boolean {
        val own = OWN_BLOCKS.firstOrNull { it.symbol == symbol } ?: return kind == Kind.HXTRA_UNTOLD
        return kind == Kind.HXTRA && own.feature in features
    }

    /** HXtra's own blocks that the preset holds and this firmware does not list. */
    fun lacking(preset: Preset): List<OwnBlock> = preset.blocks.mapNotNull { b -> OWN_BLOCKS.firstOrNull { it.id == b.model && !offers(it.symbol) } }.distinct()

    /**
     * Stops a preset with such a block before it is written to the unit. What a unit does with a model it lacks has not been
     * tried; Line 6's loader leaves the whole preset empty over a block it cannot take.
     */
    fun require(preset: Preset) = lacking(preset).let { if (it.isNotEmpty()) throw LackingBlockException(it.map(OwnBlock::name)) }

    companion object {
        const val KNOWN_VERSION = 0x03800000
        const val KNOWN_DEVICE = "P33"

        const val FX_GATE = "fx_gate"
        const val GATE_SIDECHAIN = "gate_sidechain"
        const val REAL_COSTS = "real_costs"
        const val MORE_BLOCKS = "more_blocks"
        const val VOLUME_OFF = "volume_off"
        const val LONG_PRESS = "long_press"
        const val IO_METER = "io_meter"
        const val BASSIST = "bassist"

        /** The blocks HXtra adds of its own, which no catalog of Line 6's has. */
        val OWN_BLOCKS = listOf(OwnBlock(383, "HD2_PitchBassistMono", "Bassist", BASSIST, hidden = setOf("On")))

        /** The knobs of a model that the unit's screen does not show and the app does not either, nor writes. */
        fun hidden(symbol: String): Set<String> = OWN_BLOCKS.firstOrNull { it.symbol == symbol }?.hidden.orEmpty()

        /**
         * One Global Setting of each feature of HXtra that has its own (the held footswitches, the VOLUME knob's Off, More
         * Blocks, the DSP display, the I/O meters): Line 6's firmware holds nothing at 0xcc and up.
         */
        val OWN_SETTINGS = listOf(210, 244, 245, 229, 253)

        /**
         * What the session's first answers say. `extras`: the unit answered command 0x36. `ownSetting`: it answered for one
         * of [OWN_SETTINGS].
         */
        fun of(info: BuildInfo?, extras: Boolean, preset: Preset? = null, ownSetting: Boolean = false): Firmware {
            val version = preset?.firmwareVersion
            val device = preset?.device.orEmpty()
            val build = preset?.savedBy.orEmpty()
            return when {
                info != null -> Firmware(Kind.HXTRA, info.features.toSet(), info.namSlots, version, device, build)
                extras || ownSetting -> Firmware(Kind.HXTRA_UNTOLD, version = version, device = device, build = build)
                else -> Firmware(Kind.STOCK, version = version, device = device, build = build)
            }
        }

        /** The feature that adds a knob to one of Line 6's models, by the knob's own name in the firmware. */
        val ADDED_KNOBS = mapOf("InputSidechain" to GATE_SIDECHAIN, "NoiseGate" to FX_GATE, "GateThreshold" to FX_GATE, "GateDecay" to FX_GATE)

        /**
         * The knobs of one model on this firmware, from the model's list in Line 6's catalog and in HXtra's. HXtra only adds
         * knobs after Line 6's own, so Line 6's are always the first and no value ever moves; each added one is there when its
         * feature is. They are taken in order and the taking stops at the first one the unit lacks or the app cannot place
         * (a knob no feature is known for, a list that does not start with Line 6's): then the list is Line 6's so far, never
         * a knob the unit may not have.
         */
        fun <K> knobs(stock: List<K>, custom: List<K>, id: (K) -> String, firmware: Firmware): List<K> {
            if (!firmware.customised || !extends(stock.map(id), custom.map(id))) return stock
            if (firmware.kind == Kind.HXTRA_UNTOLD) return custom
            val added = custom.drop(stock.size).takeWhile { k -> ADDED_KNOBS[id(k)]?.let(firmware::has) ?: false }
            return stock + added
        }

        /** HXtra's list is Line 6's with knobs after it. */
        fun extends(stock: List<String>, custom: List<String>) = custom.size >= stock.size && custom.subList(0, stock.size) == stock

        /**
         * A model number that is another model in HXtra's catalog (NAM A2 Lite in the Xenomorph Fuzz's place): which of the
         * two the unit has there.
         */
        fun replaced(customSymbol: String, firmware: Firmware) = when {
            customSymbol.contains("NAM") -> firmware.nam
            else -> firmware.kind == Kind.HXTRA_UNTOLD
        }

        /** The DSP a model is counted at: HXtra's measured costs when the build counts by them, else Line 6's. */
        fun cost(stock: Int, custom: Int, firmware: Firmware) = if (firmware.has(REAL_COSTS)) custom else stock

        /**
         * Whether the rule above knows what to do with a model the two catalogs disagree on: the same model with knobs added
         * after Line 6's, each by a feature the app knows, or the capture player in another model's place. A new difference
         * in a regenerated catalog fails the test that asks this of every model, instead of being read wrongly on a unit.
         */
        fun handled(stockSymbol: String, stockKnobs: List<String>, customSymbol: String, customKnobs: List<String>): Boolean = when {
            stockSymbol != customSymbol -> customSymbol.contains("NAM")
            else -> extends(stockKnobs, customKnobs) && customKnobs.drop(stockKnobs.size).all { it in ADDED_KNOBS }
        }

        /**
         * How many values a unit keeps for a model, from the model's list in the catalog. The catalog lists a model's
         * parameters as the firmware declares them and a preset keeps them in that order, but not always all of them, and
         * sometimes one more (read from 126 presets of a unit, every block):
         * - a delay, a reverb or an FX Loop (block kinds 8 and 9) keeps its trails after its knobs; where the model's own last
         *   parameter is DryThru, that one is the last value and there is no other;
         * - a cab of the old kind keeps its microphone after its knobs;
         * - a cab of the new kind does not keep its last parameter (IrData);
         * - a looper keeps its first four.
         * A block that comes with another count is not the model the catalog describes: see [agrees].
         */
        fun values(category: String, knobs: List<String>, kind: Int, second: Boolean = false): Int = when {
            category == "looper" -> minOf(LOOPER_VALUES, knobs.size)
            category == "cab_ir_interp" -> if (knobs.lastOrNull() == "IrData") knobs.size - 1 else knobs.size
            category == "cab" -> knobs.size + 1
            !second && (kind == 8 || kind == 9) -> if (knobs.lastOrNull() == "DryThru") knobs.size else knobs.size + 1
            else -> knobs.size
        }

        /**
         * Whether a block's values, as the unit sent them, are the catalog's model: as many as [values] says, and each knob's
         * value of the knob's type. When they are not, a name from the catalog would sit on another value, so the app shows
         * the values plain and writes none of them from the catalog.
         */
        fun agrees(category: String, knobs: List<String>, types: List<String>, kind: Int, sent: List<Mp>, second: Boolean = false): Boolean =
            sent.size == values(category, knobs, kind, second) && sent.zip(types).all { (v, t) -> when (t) { "bool" -> v is Mp.Bool; "int" -> v is Mp.Int; else -> v is Mp.F32 } }

        /**
         * Which of a block's values the unit's firmware has no knob for, when the block was saved by a build with more knobs
         * (`full`, a catalog that starts with the unit's own list): the added ones, which sit between the unit's knobs and
         * the trails. Null when the block is the unit's as it is, or is neither.
         */
        fun extra(category: String, knobs: List<String>, types: List<String>, full: List<String>, fullTypes: List<String>, kind: Int, sent: List<Mp>, second: Boolean = false): IntRange? = when {
            full.size <= knobs.size || !extends(knobs, full) -> null
            agrees(category, knobs, types, kind, sent, second) || !agrees(category, full, fullTypes, kind, sent, second) -> null
            else -> knobs.size until full.size
        }

        private const val LOOPER_VALUES = 4
    }
}

/**
 * A block of HXtra's own: its preset ID, its name in the firmware and on the screen, the feature of the build that has it,
 * and its knobs that are not shown (an on/off the block's own on/off drives).
 */
data class OwnBlock(val id: Int, val symbol: String, val name: String, val feature: String, val hidden: Set<String> = emptySet())

/** A preset was not written: it holds blocks of HXtra's that the unit's firmware does not list. */
class LackingBlockException(val blocks: List<String>) : Exception("the firmware on the unit does not list: " + blocks.joinToString())

/**
 * The model catalog as the tools write it (tools/catalog.py), as far as a check against a unit needs it: each model's
 * name in the firmware, the name shown, its DSP cost and its knobs' own names and types, in the order a preset keeps them.
 */
class ModelList(val models: Map<Int, Model>) {
    data class Knob(val id: String, val name: String, val type: String, val default: Double = 0.0, val min: Double = 0.0, val max: Double = 1.0)
    data class Model(val symbol: String, val name: String, val category: String, val cost: Int, val knobs: List<Knob>)

    operator fun get(id: Int) = models[id]

    /** Whether the values a unit sent for a block of that model are this catalog's model ([Firmware.agrees]). */
    fun agrees(id: Int, kind: Int, sent: List<Mp>, second: Boolean = false): Boolean =
        models[id]?.let { m -> Firmware.agrees(m.category, m.knobs.map { it.id }, m.knobs.map { it.type }, kind, sent, second) } ?: false

    /** A preset as a unit with this catalog takes it, whatever build of `full`'s knobs saved it ([Preset.fitted]). */
    fun fit(p: Preset, full: ModelList): Preset = p.fitted { id, kind, sent, second ->
        val m = models[id]; val f = full[id]
        if (m == null || f == null || m.symbol != f.symbol) null
        else Firmware.extra(m.category, m.knobs.map { it.id }, m.knobs.map { it.type }, f.knobs.map { it.id }, f.knobs.map { it.type }, kind, sent, second)
    }

    /** The catalog of a unit on that firmware, from Line 6's and HXtra's. */
    fun on(firmware: Firmware, custom: ModelList): ModelList = ModelList((models.keys + custom.models.keys).mapNotNull { id ->
        val s = models[id]
        val c = custom.models[id]
        id to when {
            c == null -> s!!
            s == null -> if (firmware.offers(c.symbol)) c else return@mapNotNull null
            s.symbol != c.symbol -> if (Firmware.replaced(c.symbol, firmware)) c.copy(cost = Firmware.cost(c.cost, c.cost, firmware)) else s
            else -> s.copy(cost = Firmware.cost(s.cost, c.cost, firmware), knobs = Firmware.knobs(s.knobs, c.knobs, Knob::id, firmware))
        }
    }.toMap())

    companion object {
        private fun number(v: Any?) = when (v) { is Double -> v; is Boolean -> if (v) 1.0 else 0.0; else -> 0.0 }

        fun parse(json: String): ModelList {
            val root = Json.parse(json) as? Map<*, *> ?: throw IllegalArgumentException("the catalog is not an object")
            return ModelList(root.entries.associate { (id, v) ->
                val m = v as Map<*, *>
                id.toString().toInt() to Model(m["symbol"] as? String ?: "", m["name"] as? String ?: "", m["category"] as? String ?: "", (m["cost"] as? Double)?.toInt() ?: 0,
                    (m["knobs"] as? List<*>).orEmpty().map { k -> (k as Map<*, *>).let { Knob(it["id"] as? String ?: "", it["name"] as? String ?: "", it["type"] as? String ?: "", number(it["default"]), number(it["min"]), number(it["max"])) } })
            })
        }
    }
}
