package br.app.hxpad.core

/**
 * A preset file of HX Edit (.hlx, JSON) read into what an HX Stomp can be told to build, and a unit's preset written as one.
 * The rules here were read from HX Edit's own files (125 presets it exported, each beside the same preset as the unit stores
 * it) and from the model definitions it installs:
 *
 * - HX Edit knows a model by one name where the unit has two models, `…Mono` and `…Stereo` (once with a version after it,
 *   `…MonoV2`). The file gives the one name and, only for a model that comes both ways, which with "@stereo". A model that
 *   comes one way has no "@stereo", whatever the unit's own model is called.
 * - A value goes under the name the firmware gives its knob. The file of a mono model also carries the knobs only its
 *   stereo one has (Spread, Scale, the pans): they belong to no knob of the mono model, and are not a loss.
 * - Past its knobs a block keeps one more value the unit shows nowhere among them: whether a delay's or a reverb's tail
 *   rings on ("@trails"), the microphone of a cab of the older kind ("@mic").
 *
 * No file of those had a value moved by a MIDI CC, nor a command other than an Instant Bank/Program. How HX Edit writes
 * them was read from HX Edit itself (version 3.82, in the routines that turn a unit's preset into a file), not from a file:
 *
 * - `L6HelixPreset::ReadDeviceControllerDef` writes a controller's number as the unit has it under "@controller" and, when
 *   that number is the device's MIDI CC (8 on an HX Stomp, device 0x210006), the CC's number under "@cc".
 * - `ReadDeviceCommandCenterDef` writes a slot's command under the name `CommandTriggerIDtoCommandCenterGroup` gives the
 *   slot (commandInst1…6, commandFS1…5, commandExpPedal1…2 on an HX Stomp), its kind under "@command" and each value the
 *   unit keeps for it, in the unit's order, under the names `GetCommandParamsForCommand` lists for the kind.
 *   `ReadDeviceSnapshotsData` writes each snapshot's own values under the same names, and whether the slot's footswitch is
 *   lit there under "@fs_enabled".
 * No file with either was at hand to read against this, and no HX Edit opened one written here.
 *
 * What the file holds and this does not carry over is listed in `left`, for the user to be told: nothing is dropped in
 * silence, but what belongs to other devices (a Variax, a Powercab, a DT amp) and where HX Edit's cursor was.
 */
object Hlx {
    class Refused(why: String) : Exception(why)

    /** `values`: a Boolean or a Double under each knob's name. `cab`: the second model of an amp with its cab, or of a pair of cabs. */
    data class Block(val path: Int, val position: Int, val model: String, val stereo: Boolean?, val on: Boolean, val values: Map<String, Any>, val cab: Block? = null,
                     val mic: Int? = null, val trails: Boolean? = null,
                     /** false: the snapshots leave it on or off as it is ("@no_snapshot_bypass") */
                     val follows: Boolean = true)
    /** `index` counts the footswitches from 1, as the file does. `custom` is the name its owner gave it; `colour` a place in the unit's list, 0 its own. */
    data class Switch(val path: Int, val position: Int, val index: Int, val momentary: Boolean, val label: String, val custom: String, val colour: Int,
                      /** the one of all a footswitch holds that names and colours it ("@fs_primary") */
                      val primary: Boolean = false)
    data class Snapshot(val name: String, val colour: Int, val valid: Boolean, val states: Map<Pair<Int, Int>, Boolean>, val tempo: Double? = null)
    /** `position`: where the split leaves the first row or the merge comes back to it, counted as the file counts the row's places. */
    data class Routing(val model: String, val values: Map<String, Any>, val position: Int = 0, val follows: Boolean = true)
    /** What a snapshot keeps for a controller: the value, and whether its footswitch is lit. */
    data class Step(val value: Any, val lit: Boolean)
    /** How the footswitch of a controller looks. */
    data class Look(val label: String, val custom: String, val colour: Int, val momentary: Boolean, val lit: Boolean, val primary: Boolean = false)
    /**
     * A value moved between `min` and `max` by `source`, numbered as the unit numbers it (1 and 2 the pedals, 3 to 7 the
     * footswitches, 8 a MIDI CC, whose number is `cc`, 9 the snapshots). `where` is "block" (with its path and position;
     * `part` 1 for its cab), "split" or "join".
     */
    data class Controller(val where: String, val path: Int, val position: Int, val part: Int, val knob: String, val source: Int, val min: Any, val max: Any,
                          val snapshots: List<Step?>, val look: Look?, val cc: Int = 0)
    /**
     * A Command Center slot: 0 to 5 the Instant commands, 6 to 10 FS1 to FS5, 11 and 12 the pedals. `values` as the unit keeps
     * them for the type; `snapshots` each snapshot's own; `lit` whether the slot's footswitch is lit in each snapshot.
     */
    data class Command(val slot: Int, val type: Int, val values: List<Int>, val snapshots: List<List<Int>?>, val lit: List<Boolean> = emptyList())

    /** What a file held that did not come: said to the user in the app's own words, with these two details. */
    enum class What {
        SECOND_DSP, MORE_SNAPSHOTS, BLOCK, BLOCK_REFUSED, CAB, PLACE, KNOB, VALUE, SPLIT, SWITCH, CONTROLLER, COMMAND, INPUT_SOURCE, BYPASS_VOLUME,
        SNAPSHOT_DISABLE, TRAILS, MIC, TEMPO, INPUT, ROUTING
    }
    data class Left(val what: What, val a: String = "", val b: String = "")

    data class Preset(val name: String, val blocks: List<Block>, val split: Routing?, val join: Routing?, val switches: List<Switch>,
                      val snapshots: List<Snapshot>, val current: Int, val left: List<Left>, val tempo: Double? = null,
                      val input: Routing? = null, val output: Routing? = null, val impedance: Int = 0, val pad: Boolean = false,
                      val controllers: List<Controller> = emptyList(), val commands: List<Command> = emptyList(),
                      /** the second row goes out by the Send jacks */ val ownSend: Boolean = false,
                      /** that output's own pan and level */ val send: Routing? = null)

    @Suppress("UNCHECKED_CAST")
    private fun Any?.obj() = this as? Map<String, Any?>
    private fun Any?.int() = (this as? Double)?.toInt()

    /**
     * A command's values in a file, by its kind: the names HX Edit's `GetCommandParamsForCommand` gives for an HX Stomp on
     * firmware 3.80, in the order the unit keeps the values. Kind 19 (an Instant Bank/Program) is as the one real file had it.
     */
    val COMMAND_KEYS: Map<Int, List<String>> = mapOf(
        1 to listOf("@channel", "@cc", "@value"),
        2 to listOf("@channel", "@cc", "@initial", "@toggle", "@fs_momentary", "@current"),
        3 to listOf("@channel", "@cc", "@min", "@max"),
        4 to listOf("@channel", "@bank0", "@bank32", "@program", "@current"),
        5 to listOf("@channel", "@note", "@velocity", "@noteoff", "@pending"),
        6 to listOf("@message"),
        // 7 to 11 and 21 are kinds of other Helix devices (an HX Stomp's own list has none of them); HX Edit names them all the same
        7 to listOf("@select", "@fs_momentary"),
        8 to listOf("@select", "@waittime"),
        9 to listOf("@value"),
        10 to listOf("@min", "@max"),
        11 to listOf("@initial", "@toggle", "@fs_momentary", "@current"),
        21 to listOf("@value", "@waittime"),
        12 to listOf("@modifier1", "@modifier2", "@modifier3", "@keystroke", "@fs_momentary"),
        13 to listOf("@modifier1", "@modifier2", "@modifier3", "@keystroke", "@waittime"),
        14 to listOf("@preset"),
        15 to listOf("@behavior", "@press", "@relhold"),
        16 to listOf("@behavior", "@press", "@relhold"),
        17 to listOf("@function", "@waittime"),
        18 to listOf("@channel", "@cc", "@value", "@waittime"),
        19 to listOf("@channel", "@bank0", "@bank32", "@program", "@waittime"),
        20 to listOf("@message", "@waittime"))
    /** A slot's name in a file, by its number in the unit: HX Edit's table for an HX Stomp. */
    val COMMAND_SLOTS = (1..6).map { "commandInst$it" } + (1..5).map { "commandFS$it" } + listOf("commandExpPedal1", "commandExpPedal2")
    /** the slots sent as the preset loads: a preset written whole carries them; a footswitch's or a pedal's command the unit makes itself */
    private val INSTANT = 0..5

    fun read(text: String): Preset {
        val root = try { Json.parse(text).obj() } catch (e: IllegalArgumentException) { throw Refused("not a preset file of HX Edit: ${e.message}") }
            ?: throw Refused("not a preset file of HX Edit")
        return of(root["data"].obj() ?: throw Refused("the file has no preset in it"))
    }

    /** The preset of a file's "data": what a preset file holds under that name, and what a whole backup of HX Edit holds once for each preset. */
    fun of(data: Map<String, Any?>): Preset {
        val tone = data["tone"].obj() ?: throw Refused("the file has no preset in it")
        val dsp = tone["dsp0"].obj() ?: emptyMap()
        val left = ArrayList<Left>()
        fun values(o: Map<String, Any?>) = o.filter { (k, v) -> !k.startsWith("@") && (v is Boolean || v is Double) }.mapValues { it.value!! }
        fun block(o: Map<String, Any?>, at: Map<String, Any?> = o): Block? {
            val model = o["@model"] as? String ?: return null
            (o["@bypassvolume"] as? Double)?.let { if (it != 1.0) left += Left(What.BYPASS_VOLUME, model) }
            return Block(at["@path"].int() ?: 0, at["@position"].int() ?: 0, model, o["@stereo"] as? Boolean, o["@enabled"] as? Boolean ?: true, values(o),
                mic = o["@mic"].int(), trails = o["@trails"] as? Boolean, follows = o["@no_snapshot_bypass"] != true)
        }
        // the file names its blocks block0, block1…; where each sits is said inside it
        val named = dsp.filterKeys { it.startsWith("block") }.mapNotNull { (key, v) ->
            val o = v.obj() ?: return@mapNotNull null
            val b = block(o) ?: return@mapNotNull null
            val cab = (o["@cab"] as? String)?.let { dsp[it].obj() }?.let { block(it, o) }
            key to b.copy(cab = cab)
        }.toMap()
        if (tone["dsp1"].obj()?.keys?.any { it.startsWith("block") } == true) left += Left(What.SECOND_DSP)
        fun place(key: String) = named[key]?.let { it.path to it.position }
        val switches = tone["footswitch"].obj()?.get("dsp0").obj()?.mapNotNull { (key, v) ->
            val o = v.obj() ?: return@mapNotNull null
            val (path, position) = place(key) ?: return@mapNotNull null
            // a block turned on and off by a MIDI CC: HX Edit keeps the CC here; what else it writes for one was not read, so it is said and not made
            o["@cc"].int()?.let { left += Left(What.SWITCH, named[key]?.model.orEmpty(), "MIDI CC $it") }
            Switch(path, position, o["@fs_index"].int() ?: return@mapNotNull null, o["@fs_momentary"] as? Boolean ?: false,
                o["@fs_label"] as? String ?: "", o["@fs_customlabel"] as? String ?: "", o["@fs_customcolor"].int() ?: 0, o["@fs_primary"] == true)
        } ?: emptyList()
        val shots = (0..2).map { tone["snapshot$it"].obj() }
        val controllers = ArrayList<Controller>()
        for ((key, knobs) in tone["controller"].obj()?.get("dsp0").obj() ?: emptyMap()) for ((knob, v) in knobs.obj() ?: emptyMap()) {
            val c = v.obj() ?: continue
            // a cab's values are kept under the cab's own key; it sits where the block that names it does
            val owner = if (key.startsWith("cab")) dsp.entries.firstOrNull { it.key.startsWith("block") && it.value.obj()?.get("@cab") == key }?.key else key
            val at = owner?.let { place(it) }
            val where = when { at != null -> "block"; key == "split" || key == "join" -> key; else -> null }
            val source = c["@controller"].int()
            val min = c["@min"]; val max = c["@max"]
            if (where == null || source == null || min == null || max == null) { left += Left(What.CONTROLLER, "$key: $knob"); continue }
            if (c["@snapshot_disable"] == true) left += Left(What.SNAPSHOT_DISABLE, "${(dsp[key].obj()?.get("@model") as? String).orEmpty()}: $knob")
            val steps = shots.map { s -> s?.get("controllers").obj()?.get("dsp0").obj()?.get(key).obj()?.get(knob).obj()?.let { o -> o["@value"]?.let { Step(it, o["@fs_enabled"] as? Boolean ?: false) } } }
            val look = if ("@fs_label" !in c) null else Look(c["@fs_label"] as? String ?: "", c["@fs_customlabel"] as? String ?: "", c["@fs_customcolor"].int() ?: 0,
                c["@fs_momentary"] as? Boolean ?: false, c["@fs_enabled"] as? Boolean ?: false, c["@fs_primary"] == true)
            controllers += Controller(where, at?.first ?: 0, at?.second ?: 0, if (key.startsWith("cab")) 1 else 0, knob, source, min, max, steps, look, c["@cc"].int() ?: 0)
        }
        val commands = ArrayList<Command>()
        for ((key, v) in tone) if (key.startsWith("command")) {
            val o = v.obj()
            val slot = COMMAND_SLOTS.indexOf(key)
            val type = o?.get("@command").int()
            if (type == 0) continue                          // a slot with no command in it
            val keys = COMMAND_KEYS[type]
            // a switch may be written as true or false where the unit keeps 1 or 0
            fun numbers(m: Map<String, Any?>?) = if (m == null || keys == null) null else keys.map { k -> when (val x = m[k]) { is Boolean -> if (x) 1 else 0; else -> x.int() ?: 0 } }
            // a slot an HX Stomp does not have (another Helix's footswitch, a Variax's knob), or a kind of command not known here
            if (o == null || slot < 0 || type == null || keys == null) { left += Left(What.COMMAND, key.removePrefix("command")); continue }
            val kept = shots.map { s -> s?.get("commands").obj()?.get(key).obj() }
            // a larger Helix has eight snapshots to call; here one past the third can restart the unit (Preset.Command.pastSnapshots)
            if ((listOf(numbers(o)) + kept.map { numbers(it) }).any { it != null && br.app.hxpad.core.Preset.pastSnapshots(type, it) }) { left += Left(What.COMMAND, key.removePrefix("command")); continue }
            // an Instant command has no footswitch: nothing of it is ever lit
            commands += Command(slot, type, numbers(o)!!, kept.map { numbers(it) }, if (slot in INSTANT) emptyList() else kept.map { it?.get("@fs_enabled") == true })
        }
        val snapshots = shots.mapNotNull { o ->
            if (o == null) return@mapNotNull null
            val states = o["blocks"].obj()?.get("dsp0").obj()?.mapNotNull { (key, v) -> place(key)?.let { p -> (v as? Boolean)?.let { p to it } } }?.toMap() ?: emptyMap()
            Snapshot(o["@name"] as? String ?: "", o["@ledcolor"].int() ?: 0, o["@valid"] as? Boolean ?: false, states, o["@tempo"] as? Double)
        }
        if (tone.keys.any { it.startsWith("snapshot") && (it.removePrefix("snapshot").toIntOrNull() ?: 0) > 2 && tone[it].obj()?.get("@valid") == true }) left += Left(What.MORE_SNAPSHOTS)
        fun routing(key: String, place: String = "@position") = dsp[key].obj()?.let { o -> (o["@model"] as? String)?.let { Routing(it, values(o), o[place].int() ?: 0, o["@no_snapshot_bypass"] != true) } }
        val input = routing("inputA", "@input")
        // 1 is the unit's own input, the one number a file was seen with
        if (input != null && input.position != 1) left += Left(What.INPUT_SOURCE)
        val global = tone["global"].obj()
        return Preset((data["meta"].obj()?.get("name") as? String ?: "").take(16), named.values.sortedWith(compareBy({ it.path }, { it.position })),
            routing("split"), routing("join"), switches, snapshots, global?.get("@current_snapshot").int() ?: 0, left, global?.get("@tempo") as? Double,
            input, routing("outputA", "@output"), global?.get("@guitarinputZ").int() ?: 0, global?.get("@guitarpad").int() == 1, controllers, commands,
            global?.get("@topology0") == "SAB" && routing("outputB", "@output")?.position == br.app.hxpad.core.Preset.SEND,
            routing("outputB", "@output"))
    }

    /** What reading and writing need to know of the models: the catalog the app carries, asked by a model's number in a preset. */
    interface Models {
        fun symbol(id: Int): String?
        /** the name the unit shows */
        fun name(id: Int): String = symbol(id) ?: "$id"
        fun category(id: Int): String
        /** the knobs' own names, in the order a preset keeps their values */
        fun knobs(id: Int): List<String>
        /** the model of that symbol */
        fun find(symbol: String): Int?
        /** what a knob starts at: a Boolean or a Double */
        fun default(id: Int, knob: Int): Any?
    }

    private val SUFFIX = Regex("^(.*?)(Mono|Stereo)(V\\d+)?$")
    private val VERSION = Regex("^(.*?)(V\\d+)$")
    /** the older delays whose own names end in Stereo, in HX Edit as in the unit */
    private const val KEEPS_ITS_NAME = "HD2_DL4"
    /** models that come one way and still say "@stereo" in HX Edit's definitions */
    private val SAYS_STEREO = setOf("HD2_DistXenomorphFuzz", "HD2_ImpulseResponse1024Dual", "HD2_Rotary3Rotor")

    /** The name a file gives the unit's model of that symbol, and which of the two it is (null when the symbol says neither). */
    fun family(symbol: String): Pair<String, Boolean?> {
        val m = SUFFIX.matchEntire(symbol)
        if (m == null || symbol.startsWith(KEEPS_ITS_NAME)) return symbol to null
        return (m.groupValues[1] + m.groupValues[3]) to (m.groupValues[2] == "Stereo")
    }

    /**
     * The unit's model for the one a file names. With "@stereo" it is the name with Stereo or Mono (before the version, when
     * the name ends in one); without, the model comes one way: under the name itself or, where the unit's own carries the
     * word, with it. A model said stereo that this unit only has mono (or the other way) comes as the one there is.
     */
    fun model(models: Models, name: String, stereo: Boolean?): Int? {
        fun with(word: String) = models.find(name + word) ?: VERSION.matchEntire(name)?.let { models.find(it.groupValues[1] + word + it.groupValues[2]) }
        return when (stereo) {
            true -> with("Stereo") ?: models.find(name) ?: with("Mono")
            false -> with("Mono") ?: models.find(name) ?: with("Stereo")
            null -> models.find(name) ?: with("Stereo") ?: with("Mono")
        }
    }

    /** The knobs HX Edit spells its own way: the family, the unit's name, the file's. */
    private val SPELLED = listOf(
        Triple("HD2_DistHorizonDrive", "Gate Range", "Gate_Range"),
        Triple("HD2_RetroReel", "WowFlutter", "WowFluttr"),
        Triple("HD2_Cab1x10PrincessCopperhead", "EarlyReflections", "Early Reflections"),
        Triple("HD2_Cab1x12PrincessBlue", "EarlyReflections", "Early Reflections"),
        Triple("HD2_ImpulseResponse1024Dual", "Index.1", "Index_1"), Triple("HD2_ImpulseResponse1024Dual", "LowCut.1", "LowCut_1"),
        Triple("HD2_ImpulseResponse1024Dual", "HighCut.1", "HighCut_1"), Triple("HD2_ImpulseResponse1024Dual", "Level.1", "Level_1"))

    /**
     * Knobs this catalog's firmware has and HX Edit's definitions (3.80) do not, by family: a file of HX Edit never has them,
     * and one written here leaves them out. Read into a unit, they stay at what the model starts with.
     */
    private val NOT_IN_FILES: Map<String, Set<String>> = mapOf(
        // HXtra's Bassist: HX Edit has no such model at all, and its on/off is the block's "@enabled"
        "HD2_PitchBassist" to setOf("On"),
        "HD2_DelayTransistorTape" to setOf("DryThru"), "HD2_GateNoiseGate" to setOf("InputSidechain"), "HD2_ReverbNonLinear" to setOf("Width", "Manual", "RoomSize"),
        "Line6BronzeMaster" to setOf("Smart"), "KillerZ" to setOf("Smart"), "VIC_FeedbackSim" to setOf("Enable"), "VIC_LooperShuffling" to setOf("Transport", "DirectStop"),
        "HD2_Looper" to setOf("Slow", "Reverse", "OverdubEnable", "Once", "Undo", "PendingState"),
        "HD2_LooperOneSwitch" to setOf("Slow", "Reverse", "OverdubEnable", "Once", "Undo", "PendingState"),
        "HD2_DL4MultiheadStereo" to setOf("F16_meta", "HD1", "HD2", "HD3", "HD4"),
        "HD2_SynthSubtractive" to setOf("EnvelopeADSR_EF", "TriggerSensitivityEF", "EFAttack", "EFDecay", "EFSustain", "EFRelease", "EnvelopeADSR_EA", "TriggerSensitivityEA",
            "EAAttack", "EADecay", "EASustain", "EARelease", "ReleaseThresholdEF", "ReleaseThresholdEA", "Portamento", "Filter", "FrequencyEF", "ResonanceEF", "DepthEF"))
    private fun notInFiles(symbol: String, knob: String) = knob == "IrData" || family(symbol).first.let { f ->
        NOT_IN_FILES[f]?.contains(knob) == true || (f.startsWith("HD2_FXLoop") && knob in setOf("NoiseGate", "GateThreshold", "GateDecay")) }

    private fun plain(s: String) = s.filter { it.isLetterOrDigit() }.lowercase()

    /** Which of a model's knobs a file's name is: the same name, HX Edit's own spelling of it, or the name but for its spaces and marks. -1 for none. */
    fun knob(models: Models, id: Int, name: String): Int {
        val knobs = models.knobs(id)
        knobs.indexOf(name).let { if (it >= 0) return it }
        val f = family(models.symbol(id).orEmpty()).first
        SPELLED.firstOrNull { it.first == f && it.third == name }?.let { s -> knobs.indexOf(s.second).let { if (it >= 0) return it } }
        return knobs.indexOfFirst { plain(it) == plain(name) }
    }

    /** The file's name for a knob of a model. */
    private fun spelled(symbol: String, knob: String) = family(symbol).first.let { f -> SPELLED.firstOrNull { it.first == f && it.second == knob }?.third } ?: knob

    /** The stereo model of the pair a mono one belongs to. */
    private fun stereoOf(models: Models, id: Int): Int? {
        val (name, stereo) = family(models.symbol(id) ?: return null)
        return if (stereo == false) model(models, name, true)?.takeIf { it != id } else null
    }

    /** Whether a name is a knob only the stereo model of this mono one has: HX Edit writes those into a mono model's file all the same. */
    fun stereoOnly(models: Models, id: Int, name: String): Boolean = stereoOf(models, id)?.let { knob(models, it, name) >= 0 } == true

    /** A value for a knob: `part` 1 is the block's second model. */
    data class Value(val part: Int, val index: Int, val knob: String, val value: Any)
    /** A block of the file as the unit is to make it: its grid cell, its model, its cab's (-1 none), and the values to give it. */
    data class Placed(val block: Block, val cell: Int, val model: Int, val cab: Int, val values: List<Value>)
    data class Plan(val blocks: List<Placed>, val left: List<Left>)

    /** The file's blocks as this unit's models and knobs. */
    fun plan(file: Preset, models: Models): Plan {
        val left = ArrayList<Left>()
        val placed = file.blocks.mapNotNull { b ->
            val cell = (if (b.path == 0) br.app.hxpad.core.Preset.ROW_A else if (b.path == 1) br.app.hxpad.core.Preset.ROW_B else emptyList()).getOrNull(b.position)
            val id = model(models, b.model, b.stereo)
            if (cell == null) { left += Left(What.PLACE, b.model); return@mapNotNull null }
            if (id == null) { left += Left(What.BLOCK, b.model); return@mapNotNull null }
            val cab = b.cab?.let { model(models, it.model, it.stereo) }
            if (b.cab != null && cab == null) left += Left(What.CAB, b.cab.model)
            val values = ArrayList<Value>()
            for ((part, pair) in listOf(id to b.values, cab to b.cab?.values).withIndex()) {
                val (m, given) = pair
                if (m == null || given == null) continue
                for ((name, v) in given) {
                    val i = knob(models, m, name)
                    if (i >= 0) values += Value(part, i, models.knobs(m)[i], v)
                    else if (!stereoOnly(models, m, name)) left += Left(What.KNOB, models.name(m), name)
                }
            }
            Placed(b, cell, id, cab ?: -1, values)
        }
        return Plan(placed, left)
    }

    private fun like(old: Mp?, v: Any): Mp? = when (old) {
        is Mp.Bool -> Mp.Bool(if (v is Boolean) v else (v as? Double ?: return null) != 0.0)
        is Mp.Int -> Mp.Int(if (v is Boolean) (if (v) 1 else 0) else Math.round(v as? Double ?: return null), old.format)
        is Mp.F32 -> Mp.F32(if (v is Boolean) (if (v) 1f else 0f) else (v as? Double ?: return null).toFloat())
        else -> null
    }


    /**
     * A preset that already holds the file's blocks (the unit made them, model by model) given the rest of what the file says:
     * a delay's trails and an older cab's microphone, where the split and the merge sit, the tempo, the input's settings, the
     * footswitches, the snapshots' colours, the controllers with each snapshot's values, and the Instant Bank/Program
     * commands. Blocks the unit did not make are passed over. Returns the preset and what could not be given.
     */
    fun dress(preset: br.app.hxpad.core.Preset, file: Preset, models: Models): Pair<br.app.hxpad.core.Preset, List<Left>> {
        var q = preset
        val left = ArrayList<Left>()
        fun cell(path: Int, position: Int) = (if (path == 0) br.app.hxpad.core.Preset.ROW_A else if (path == 1) br.app.hxpad.core.Preset.ROW_B else emptyList()).getOrNull(position)
        fun live(c: Int?) = q.blocks.firstOrNull { it.cell == c }
        fun attempt(said: Left, change: () -> br.app.hxpad.core.Preset) { try { q = change() } catch (e: ProtocolException) { left += said.copy(b = e.message ?: "") } }

        for (b in file.blocks) {
            val l = live(cell(b.path, b.position)) ?: continue
            // the value after the knobs: the unit shows `shown` of them, and keeps this one more
            fun hidden(values: List<Mp>, at: Int, part: Int, v: Any, said: Left) {
                val now = like(values.getOrNull(at), v)
                if (at != values.size - 1 || now == null || now::class != (if (v is Boolean) Mp.Bool::class else Mp.Int::class)) { if (v != false) left += said }
                else if (now != values[at]) attempt(said) { q.withValue(l.row, l.column, at, now, part) }
            }
            attempt(Left(What.VALUE, models.name(l.model), "Snapshot Bypass")) { q.withSnapshotFollows(l.cell, b.follows) }
            b.trails?.let { hidden(l.values, l.shown, 0, it, Left(What.TRAILS, models.name(l.model))) }
            b.mic?.let { hidden(l.values, l.shown, 0, it.toDouble(), Left(What.MIC, models.name(l.model))) }
            b.cab?.mic?.let { if (l.secondModel >= 0) hidden(l.second, maxOf(models.knobs(l.secondModel).size, l.second.size - 1), 1, it.toDouble(), Left(What.MIC, models.name(l.secondModel))) }
        }
        if (file.split != null && file.join != null && q.blocks.any { it.row == 1 }) attempt(Left(What.ROUTING)) {
            q.withRoutingPosition(br.app.hxpad.core.Preset.SPLIT, file.split.position + 1).withRoutingPosition(br.app.hxpad.core.Preset.MERGE, file.join.position + 1)
        }
        if (q.blocks.any { it.row == 1 } && q.ownSend != file.ownSend) attempt(Left(What.ROUTING)) { q.withOwnSend(file.ownSend) }
        if (q.ownSend) file.send?.let { r ->
            val old = q.sendValues
            val new = old.mapIndexed { i, o -> listOf("pan", "gain").getOrNull(i)?.let { r.values[it] }?.let { like(o, it) } ?: o }
            if (new != old) attempt(Left(What.ROUTING)) { q.withSendValues(new) }
        }
        if (q.blocks.any { it.row == 1 }) for ((cell, r) in listOf(br.app.hxpad.core.Preset.SPLIT to file.split, br.app.hxpad.core.Preset.MERGE to file.join))
            if (r != null) attempt(Left(What.ROUTING)) { q.withSnapshotFollows(cell, r.follows) }
        file.tempo?.let { t -> attempt(Left(What.TEMPO)) { q.withTempo(t.toFloat(), file.snapshots.map { (it.tempo ?: t).toFloat() }.take(q.snapshots.size)) } }
        if (q.inputImpedance != file.impedance || q.inputPad != file.pad) attempt(Left(What.INPUT)) { q.withInput(file.impedance, file.pad) }
        for ((end, names, r) in listOf(Triple(0, listOf("noiseGate", "threshold", "decay"), file.input), Triple(9, listOf("pan", "gain"), file.output))) {
            val old = q.endValues(end)
            val new = old.mapIndexed { i, o -> names.getOrNull(i)?.let { r?.values?.get(it) }?.let { like(o, it) } ?: o }
            if (new != old) attempt(Left(What.INPUT)) { q.withEndValues(end, new) }
        }
        for (f in file.switches) {
            val at = cell(f.path, f.position)
            val l = live(at) ?: continue
            val said = Left(What.SWITCH, f.custom.ifEmpty { f.label.ifEmpty { models.name(l.model) } })
            if (f.index - 1 !in 0 until (q.sections[3]?.map?.get(8)?.list?.size ?: 0)) { left += said.copy(b = "FS${f.index}"); continue }
            attempt(said) { q.withBypass(at!!, f.index - 1, f.label.ifEmpty { models.name(l.model) }, br.app.hxpad.core.Preset.switchColour(models.category(l.model)), f.momentary) }
            // the name and the colour its owner gave the footswitch
            if (f.custom.isNotBlank() || f.colour != 0) attempt(said) { q.withSwitchLook(f.index - 1, f.custom, f.colour) }
        }
        // a colour the unit has no number for stays the unit's own
        file.snapshots.forEachIndexed { i, snap -> if (snap.colour in 1 until br.app.hxpad.core.Preset.COLOURS.size && i < q.snapshots.size) q = q.withSnapshotColour(i, snap.colour) }
        for (c in file.controllers) {
            val at = when (c.where) { "split" -> br.app.hxpad.core.Preset.SPLIT; "join" -> br.app.hxpad.core.Preset.MERGE; else -> cell(c.path, c.position) }
            val l = live(at)
            val model = when (c.where) { "block" -> if (c.part == 1) l?.secondModel else l?.model; else -> q.routing(at!!)?.model }
            val values = when (c.where) { "block" -> if (c.part == 1) l?.second else l?.values; else -> q.routing(at!!)?.values }
            if (c.where == "block" && l == null) continue        // its block did not come, and that was said
            val said = Left(What.CONTROLLER, "${model?.let { models.name(it) }.orEmpty()}: ${c.knob}")
            val i = if (model == null || model < 0) -1 else knob(models, model, c.knob)
            val now = values?.getOrNull(i)
            val min = like(now, c.min); val max = like(now, c.max)
            if (at == null || now == null || min == null || max == null) { left += said; continue }
            if (c.source == br.app.hxpad.core.Preset.MIDI_CC) {
                // the unit makes this one itself (`asked`), for a value of a block's own model; any other is said here
                if (!byCommand(c)) left += said.copy(b = "MIDI CC ${c.cc}")
                continue
            }
            if (c.source !in br.app.hxpad.core.Preset.SOURCES) { left += said.copy(b = "controller ${c.source}"); continue }
            attempt(said) {
                var n = q.withController(at, i, c.source, min, max, now, c.look?.label?.ifEmpty { null } ?: c.knob, c.part, c.look?.lit ?: false, c.look?.momentary ?: false)
                val index = n.controllers.first { it.cell == at && it.param == i && it.part == c.part && !it.bypass }.index
                c.snapshots.forEachIndexed { s, step -> if (step != null && s < n.snapshots.size) like(now, step.value)?.let { n = n.withSnapshotValue(s, index, it, step.lit) } }
                if (c.source in 3..7 && c.look != null && (c.look.custom.isNotBlank() || c.look.colour != 0)) n = n.withSwitchLook(c.source - 3, c.look.custom, c.look.colour)
                n
            }
        }
        // a footswitch's or a pedal's command is the unit's to make (`asked`)
        for (c in file.commands) if (c.slot in INSTANT) attempt(Left(What.COMMAND, slotName(c.slot))) {
            var n = q.withCommand(c.slot, c.type, c.values)
            c.snapshots.forEachIndexed { s, v -> if (v != null && s < n.snapshots.size) n = n.withSnapshotCommand(s, c.slot, v) }
            n
        }
        return firsts(q, file, models) to left
    }

    /** What the unit's preset has for a value the file says is moved. */
    private fun moved(q: br.app.hxpad.core.Preset, c: Controller, models: Models): br.app.hxpad.core.Preset.Controller? {
        val at = when (c.where) { "split" -> br.app.hxpad.core.Preset.SPLIT; "join" -> br.app.hxpad.core.Preset.MERGE
            else -> (if (c.path == 0) br.app.hxpad.core.Preset.ROW_A else br.app.hxpad.core.Preset.ROW_B).getOrNull(c.position) } ?: return null
        val b = q.blocks.firstOrNull { it.cell == at }
        val model = (if (b != null) (if (c.part == 1) b.secondModel else b.model) else q.routing(at)?.model) ?: return null
        val i = if (model < 0) -1 else knob(models, model, c.knob)
        return q.controllers.firstOrNull { !it.bypass && it.source == c.source && it.cell == at && it.param == i && it.part == c.part }
    }

    /** What the file says is the first thing of each footswitch in the first place: it names the footswitch and colours it. */
    private fun firsts(preset: br.app.hxpad.core.Preset, file: Preset, models: Models): br.app.hxpad.core.Preset {
        var q = preset
        fun cell(path: Int, position: Int) = (if (path == 0) br.app.hxpad.core.Preset.ROW_A else br.app.hxpad.core.Preset.ROW_B).getOrNull(position)
        for (f in file.switches) if (f.primary) q.switches.firstOrNull { it.kind == 1 && it.switch == f.index - 1 && it.cell == cell(f.path, f.position) }?.let { q = q.withFirst(it) }
        for (c in file.controllers) if (c.look?.primary == true) {
            val m = moved(q, c, models) ?: continue
            q.switches.firstOrNull { it.kind == 2 && it.switch == c.source - 3 && it.cell == m.cell && it.param == m.param && it.part == m.part }?.let { q = q.withFirst(it) }
        }
        return q
    }

    /**
     * A preset the unit built from the file, with what its answers cannot be trusted for said by the file: which snapshots were
     * visited and what each turns on (the unit may answer with the snapshot before the one just recalled, and marks the last one
     * late), and the split and the merge of a preset with nothing in the second row, which it keeps from the preset before.
     * Itself when all is as the file says. Seen on a unit, 2026-12-26: a setlist of 126 restored through the app.
     */
    fun settled(preset: br.app.hxpad.core.Preset, file: Preset, models: Models): br.app.hxpad.core.Preset {
        var q = preset
        for (b in file.blocks) {
            val at = (if (b.path == 0) br.app.hxpad.core.Preset.ROW_A else br.app.hxpad.core.Preset.ROW_B).getOrNull(b.position)
            if (at != null && q.blocks.any { it.cell == at && it.on != b.on }) q = q.withOn(at, b.on)
        }
        file.snapshots.forEachIndexed { i, snap ->
            if (i !in q.snapshots.indices || i == q.snapshot) return@forEachIndexed      // the one that plays is as its blocks are
            q = q.withSnapshotValid(i, snap.valid)
            if (snap.valid) for ((place, on) in snap.states) {
                val at = (if (place.first == 0) br.app.hxpad.core.Preset.ROW_A else br.app.hxpad.core.Preset.ROW_B).getOrNull(place.second) ?: continue
                if (q.blocks.any { it.cell == at } && q.snapshotStates(i).getOrNull(at) != on) q = q.withSnapshotState(i, at, on)
            }
        }
        // what each of them keeps for a value and for a command
        for (c in file.controllers) {
            val s = moved(q, c, models) ?: continue
            c.snapshots.forEachIndexed { i, step ->
                val now = q.snapshotValue(i, s.index)
                val v = now?.let { n -> step?.let { like(n.first, it.value) } }
                if (v != null && now != v to step!!.lit) q = q.withSnapshotValue(i, s.index, v, step.lit)
            }
        }
        for (c in file.commands) if (q.commands.getOrNull(c.slot)?.type == c.type) c.snapshots.forEachIndexed { i, v ->
            val now = q.snapshotCommand(i, c.slot)
            if (v != null && now != null && (now.take(v.size) != v || c.slot !in INSTANT && q.snapshotCommandLit(i, c.slot) != c.lit.getOrElse(i) { false }))
                q = q.withSnapshotCommand(i, c.slot, v, if (c.slot in INSTANT) null else c.lit.getOrElse(i) { false })
        }
        if (q.blocks.none { it.row == 1 }) for ((at, r) in listOf(br.app.hxpad.core.Preset.SPLIT to file.split, br.app.hxpad.core.Preset.MERGE to file.join)) {
            val id = models.find(r?.model ?: continue) ?: continue
            val now = q.routing(at) ?: continue
            val values = models.knobs(id).indices.map { k -> now.values.getOrNull(k).takeIf { now.model == id } ?: when (val d = models.default(id, k)) { is Boolean -> Mp.Bool(d); is Double -> Mp.F32(d.toFloat()); else -> null } }.toMutableList()
            for ((name, v) in r.values) { val k = knob(models, id, name); if (k >= 0) values[k] = like(values.getOrNull(k), v) }
            if (values.any { it == null } || (id == now.model && values == now.values)) continue
            q = q.withRouting(at, id, values.map { it!! })
        }
        return firsts(q, file, models)
    }

    private fun slotName(slot: Int) = COMMAND_SLOTS.getOrNull(slot)?.removePrefix("command") ?: "$slot"
    /** A MIDI CC the unit can be asked for by its command: on a value of a block's own model, with a number a CC has. */
    private fun byCommand(c: Controller) = c.where == "block" && c.part == 0 && c.cc in 1..127

    /** A value to be moved by a MIDI CC: the block's cell, the value's place among its knobs, the CC. */
    data class Midi(val cell: Int, val index: Int, val cc: Int)
    /** What the unit is to make by its own commands once the preset `dress` gave is written: it makes the entries (and a footswitch's node) itself. */
    data class Asked(val controllers: List<Midi>, val commands: List<Command>)

    private fun midi(preset: br.app.hxpad.core.Preset, file: Preset, models: Models): List<Pair<Controller, Midi>> = file.controllers.mapNotNull { c ->
        if (c.source != br.app.hxpad.core.Preset.MIDI_CC || !byCommand(c)) return@mapNotNull null
        val at = (if (c.path == 0) br.app.hxpad.core.Preset.ROW_A else if (c.path == 1) br.app.hxpad.core.Preset.ROW_B else emptyList()).getOrNull(c.position)
        val l = preset.blocks.firstOrNull { it.cell == at } ?: return@mapNotNull null
        val i = knob(models, l.model, c.knob)
        // a knob the model has not, or ends that are no value of it: `dress` said so
        if (i < 0 || like(l.values.getOrNull(i), c.min) == null || like(l.values.getOrNull(i), c.max) == null) null else c to Midi(at!!, i, c.cc)
    }

    /** What of the file the unit makes by command: the values moved by a MIDI CC, and the commands of the footswitches and the pedals. */
    fun asked(preset: br.app.hxpad.core.Preset, file: Preset, models: Models) = Asked(midi(preset, file, models).map { it.second }, file.commands.filter { it.slot !in INSTANT })

    /**
     * The preset once the unit was asked for all of `asked`, given what those commands do not carry: the two ends of each
     * value moved by a MIDI CC and what each snapshot keeps for it, and each snapshot's own values of a footswitch's or a
     * pedal's command. What the unit did not make (it refused, or made another thing) is said.
     */
    fun finish(preset: br.app.hxpad.core.Preset, file: Preset, models: Models): Pair<br.app.hxpad.core.Preset, List<Left>> {
        var q = preset
        val left = ArrayList<Left>()
        for ((c, m) in midi(preset, file, models)) {
            val l = q.blocks.first { it.cell == m.cell }
            val said = Left(What.CONTROLLER, "${models.name(l.model)}: ${c.knob}", "MIDI CC ${c.cc}")
            val made = q.controllers.firstOrNull { it.source == br.app.hxpad.core.Preset.MIDI_CC && !it.bypass && it.cell == m.cell && it.param == m.index && it.part == 0 && it.number == m.cc }
            if (made == null) { left += said; continue }
            val now = l.values[m.index]
            try {
                val min = like(now, c.min)!!; val max = like(now, c.max)!!
                // only what differs is written: a preset the unit already has right is left as it is
                var n = if (made.min == min && made.max == max) q else q.withControllerRange(m.cell, m.index, 0, min, max)
                c.snapshots.forEachIndexed { s, step ->
                    val wanted = step?.let { like(now, it.value) }?.let { it to step.lit }
                    if (wanted != null && s < n.snapshots.size && n.snapshotValue(s, made.index).let { it != null && it != wanted }) n = n.withSnapshotValue(s, made.index, wanted.first, wanted.second)
                }
                q = n
            } catch (e: ProtocolException) { left += said.copy(b = e.message ?: "") }
        }
        for (c in file.commands) if (c.slot !in INSTANT) {
            val said = Left(What.COMMAND, slotName(c.slot))
            if (q.commands.getOrNull(c.slot)?.type != c.type) { left += said; continue }
            try {
                var n = q
                c.snapshots.forEachIndexed { s, v ->
                    val lit = c.lit.getOrElse(s) { false }
                    if (v != null && s < n.snapshots.size && n.snapshotCommand(s, c.slot).let { it != null && (it.take(v.size) != v || n.snapshotCommandLit(s, c.slot) != lit) }) n = n.withSnapshotCommand(s, c.slot, v, lit)
                }
                q = n
            } catch (e: ProtocolException) { left += said.copy(b = e.message ?: "") }
        }
        return q to left
    }

    /** the kind HX Edit gives a block ("@type"), by the kind the unit keeps for it */
    private fun type(kind: Int, category: String, pair: Boolean) = when (kind) {
        8, 9 -> 7; 15, 31 -> 2; 16, 32 -> 4; 17 -> 1; 18, 33 -> 3; 22 -> 6; 23 -> 8; 1, 24, 25, 26 -> 0
        // a kind no preset read here had: by the model's family
        else -> when (category) { "amp", "preamp" -> if (pair) 3 else 1; "cab", "cab_ir_interp" -> if (pair) 4 else 2; "ir" -> 5; "delay", "reverb", "fxloop" -> 7; "looper" -> 6; else -> 0 }
    }

    /**
     * A preset as a file HX Edit reads, laid out as its own files are: the same keys, a model under HX Edit's name for it with
     * "@stereo" where HX Edit says it, a mono model's file with its stereo one's extra knobs at what they start with, and the
     * controllers (a MIDI CC's with its number), each snapshot's values and the Command Center's commands. Not written: a
     * block turned on and off by a MIDI CC (HX Edit keeps it under "footswitch" with "@cc"; what else it writes there was
     * not read). No HX Edit was at hand to open what this writes.
     */
    fun write(p: br.app.hxpad.core.Preset, name: String, models: Models, madeAt: Long = 0): String {
        fun plain(v: Mp?): Any? = when (v) { is Mp.Bool -> v.value; is Mp.F32 -> v.value.toDouble(); is Mp.F64 -> v.value; is Mp.Int -> v.value; else -> null }
        fun named(id: Int, values: List<Mp>): Map<String, Any?> {
            val symbol = models.symbol(id).orEmpty()
            val o = LinkedHashMap<String, Any?>()
            // a preset saved by an older firmware holds fewer values than the model has knobs now: the rest are at what they start with
            models.knobs(id).forEachIndexed { i, k -> if (!notInFiles(symbol, k)) (if (i < values.size) plain(values[i]) else models.default(id, i))?.let { o[spelled(symbol, k)] = it } }
            // HX Edit's file of a mono model carries the knobs only the stereo one has
            stereoOf(models, id)?.let { st -> models.knobs(st).forEachIndexed { i, k -> if (knob(models, id, k) < 0 && !notInFiles(symbol, k)) models.default(st, i)?.let { o[spelled(symbol, k)] = it } } }
            return o
        }
        val dsp = LinkedHashMap<String, Any?>()
        val keys = HashMap<Int, String>()
        val cabKeys = HashMap<Int, String>()
        var cabs = 0
        for ((n, b) in p.blocks.sortedBy { it.cell }.withIndex()) {
            val symbol = models.symbol(b.model) ?: throw Refused("the model ${b.model} has no name in this catalog")
            val (model, stereo) = family(symbol)
            val category = models.category(b.model)
            val o = LinkedHashMap<String, Any?>()
            o["@model"] = model; o["@path"] = b.row; o["@position"] = b.column; o["@enabled"] = b.on; o["@no_snapshot_bypass"] = !p.snapshotFollows(b.cell)
            // "@stereo" only for a model that comes both ways
            if (stereo != null && (model in SAYS_STEREO || model(models, model, !stereo).let { it != null && it != b.model })) o["@stereo"] = stereo
            o["@type"] = type(b.kind, category, b.secondModel >= 0)
            if (category == "amp" || category == "preamp") o["@bypassvolume"] = 1
            // past the knobs the unit shows, the one value more: the trails, or an older cab's microphone
            val hidden = b.values.getOrNull(b.shown).takeIf { b.shown == b.values.size - 1 }
            if (hidden is Mp.Bool && category in setOf("delay", "reverb", "fxloop")) o["@trails"] = hidden.value
            if (hidden is Mp.Int && category == "cab") o["@mic"] = hidden.value
            o.putAll(named(b.model, b.values.take(b.shown)))
            if (b.secondModel >= 0) models.symbol(b.secondModel)?.let { second ->
                val key = "cab${cabs++}"
                val c = LinkedHashMap<String, Any?>()
                c["@model"] = family(second).first; c["@enabled"] = true
                val knobs = models.knobs(b.secondModel).size
                if (models.category(b.secondModel) == "cab") (b.second.getOrNull(knobs) as? Mp.Int)?.let { c["@mic"] = it.value }
                c.putAll(named(b.secondModel, b.second.take(knobs)))
                dsp[key] = c; o["@cab"] = key; cabKeys[b.cell] = key
            }
            keys[b.cell] = "block$n"; dsp["block$n"] = o
        }
        fun end(model: String, what: String, select: Int, names: List<String>, values: List<Mp>) =
            LinkedHashMap<String, Any?>().apply { put("@model", model); put(what, select); names.zip(values).forEach { (k, v) -> plain(v)?.let { put(k, it) } } }
        dsp["inputA"] = end("HelixStomp_AppDSPFlowInput", "@input", p.inputSource, listOf("noiseGate", "threshold", "decay"), p.endValues(0))
        dsp["inputB"] = end("HelixStomp_AppDSPFlowInput", "@input", 0, listOf("noiseGate", "threshold", "decay"), listOf(Mp.Bool(false), Mp.F32(-48f), Mp.F32(0.5f)))
        dsp["outputA"] = end("HelixStomp_AppDSPFlowOutputMain", "@output", 1, listOf("pan", "gain"), p.endValues(9))
        dsp["outputB"] = end("HelixStomp_AppDSPFlowOutputSend", "@output", if (p.ownSend) br.app.hxpad.core.Preset.SEND else 0, listOf("pan", "gain"), if (p.ownSend) p.sendValues else listOf(Mp.F32(0.5f), Mp.F32(0f))).apply { put("Type", true) }
        val second = p.blocks.any { it.row == 1 }
        for ((key, c) in listOf("split" to br.app.hxpad.core.Preset.SPLIT, "join" to br.app.hxpad.core.Preset.MERGE)) p.routing(c)?.let { r ->
            val o = LinkedHashMap<String, Any?>()
            o["@model"] = models.symbol(r.model) ?: return@let; o["@enabled"] = true; o["@no_snapshot_bypass"] = !p.snapshotFollows(c)
            o["@position"] = if (c == br.app.hxpad.core.Preset.SPLIT) (p.routingPosition(c) - 1).coerceAtLeast(0) else (p.routingPosition(c) - 1).coerceIn(0, 8)
            o.putAll(named(r.model, r.values)); dsp[key] = o; keys[c] = key
        }
        fun look(f: br.app.hxpad.core.Preset.Switch) = linkedMapOf<String, Any?>("@fs_enabled" to f.lit, "@fs_label" to f.label, "@fs_ledcolor" to f.led, "@fs_momentary" to f.momentary).apply {
            // the first thing a footswitch holds names it on the unit
            if (f.place == 0) put("@fs_primary", true)
            if (f.custom.isNotEmpty()) put("@fs_customlabel", f.custom)
            if (f.colour != 0) put("@fs_customcolor", f.colour)
        }
        val switches = LinkedHashMap<String, Any?>()
        for (f in p.switches.filter { it.kind == 1 }) {
            val key = keys[f.cell]?.takeIf { it.startsWith("block") } ?: continue
            switches[key] = look(f).apply { put("@fs_index", f.switch + 1) }
        }
        // what moves a value, and what each snapshot keeps for it
        val moved = p.controllers.filter { !it.bypass && (it.source in br.app.hxpad.core.Preset.SOURCES || it.source == br.app.hxpad.core.Preset.MIDI_CC) }.mapNotNull { c ->
            val b = p.blocks.firstOrNull { it.cell == c.cell }
            val id = when { b != null -> if (c.part == 1) b.secondModel else b.model; else -> p.routing(c.cell)?.model } ?: return@mapNotNull null
            val key = (if (c.part == 1) cabKeys[c.cell] else keys[c.cell]) ?: return@mapNotNull null
            val knob = models.knobs(id).getOrNull(c.param)?.let { spelled(models.symbol(id).orEmpty(), it) } ?: return@mapNotNull null
            Triple(c, key, knob)
        }
        val controllers = LinkedHashMap<String, LinkedHashMap<String, Any?>>()
        for ((c, key, knob) in moved) {
            val o = linkedMapOf<String, Any?>("@min" to plain(c.min), "@max" to plain(c.max), "@controller" to c.source, "@snapshot_disable" to false)
            if (c.source == br.app.hxpad.core.Preset.MIDI_CC) o["@cc"] = c.number
            if (c.source in 3..7) p.switches.firstOrNull { it.kind == 2 && it.switch == c.source - 3 && it.cell == c.cell && it.param == c.param && it.part == c.part }?.let { o.putAll(look(it)) }
            controllers.getOrPut(key) { LinkedHashMap() }[knob] = o
        }
        // a kind with no names here (none the unit offers today) is not written
        val commands = p.commands.filter { it.type in COMMAND_KEYS && it.slot in COMMAND_SLOTS.indices }
        fun command(type: Int, values: List<Int>) = LinkedHashMap<String, Any?>().apply { COMMAND_KEYS.getValue(type).forEachIndexed { i, k -> put(k, values.getOrElse(i) { 0 }) } }
        val tone = LinkedHashMap<String, Any?>()
        tone["dsp0"] = dsp; tone["dsp1"] = emptyMap<String, Any?>()
        if (switches.isNotEmpty()) tone["footswitch"] = mapOf("dsp0" to switches)
        if (controllers.isNotEmpty()) tone["controller"] = mapOf("dsp0" to controllers)
        for (c in commands) tone[COMMAND_SLOTS[c.slot]] = command(c.type, c.values).apply { put("@command", c.type) }
        tone["global"] = linkedMapOf<String, Any?>("@model" to "@global_params", "@tempo" to p.tempo.toDouble(), "@current_snapshot" to p.snapshot, "@topology0" to if (p.ownSend) "SAB" else if (second) "SABJ" else "A",
            "@topology1" to 0, "@cursor_dsp" to 0, "@cursor_path" to 0, "@cursor_position" to 0, "@cursor_group" to "", "@pedalstate" to p.pedalState,
            "@guitarinputZ" to p.inputImpedance, "@guitarpad" to if (p.inputPad) 1 else 0, "@DtSelect" to 2, "@PowercabSelect" to 2, "@PowercabMode" to 0, "@PowercabVoicing" to 0)
        // an HX Stomp has no Variax input; HX Edit writes these all the same, at what they start with
        tone["variax"] = LinkedHashMap<String, Any?>().apply {
            put("@variax_model", 0); put("@variax_customtuning", true); put("@variax_lockctrls", 0); put("@variax_magmode", false)
            put("@variax_toneknob", -0.1f.toDouble()); put("@variax_volumeknob", -0.1f.toDouble())
            for (s in 1..6) { put("@variax_str${s}tuning", 0); put("@variax_str${s}level", 1) }
        }
        p.snapshots.take(3).forEachIndexed { i, snap ->
            val states = p.snapshotStates(i)
            val o = linkedMapOf<String, Any?>("@name" to snap.name, "@custom_name" to snap.named, "@ledcolor" to snap.colour, "@tempo" to snap.tempo.toDouble(), "@valid" to snap.valid, "@pedalstate" to 0)
            val blocks = keys.entries.filter { it.value.startsWith("block") }.sortedBy { it.value.removePrefix("block").toInt() }.associate { (c, key) -> key to (states.getOrNull(c) ?: true) }
            if (blocks.isNotEmpty()) o["blocks"] = mapOf("dsp0" to if (second) blocks + ("split" to true) else blocks)
            val kept = LinkedHashMap<String, LinkedHashMap<String, Any?>>()
            for ((c, key, knob) in moved) p.snapshotValue(i, c.index)?.let { (v, lit) -> kept.getOrPut(key) { LinkedHashMap() }[knob] = linkedMapOf("@fs_enabled" to lit, "@value" to plain(v)) }
            if (kept.isNotEmpty()) o["controllers"] = mapOf("dsp0" to kept)
            // an Instant command has no footswitch to be lit (false in HX Edit's own file); a footswitch's is lit as the snapshot keeps it
            val sent = commands.mapNotNull { c -> p.snapshotCommand(i, c.slot)?.let { COMMAND_SLOTS[c.slot] to command(c.type, it).apply { put("@fs_enabled", c.slot !in INSTANT && p.snapshotCommandLit(i, c.slot)) } } }.toMap()
            if (sent.isNotEmpty()) o["commands"] = sent
            tone["snapshot$i"] = o
        }
        val root = linkedMapOf<String, Any?>("version" to 6, "schema" to "L6Preset", "meta" to linkedMapOf("original" to 0, "pbn" to 0, "premium" to 0),
            "data" to linkedMapOf("device" to 2162694, "device_version" to 58720256, "meta" to linkedMapOf("name" to name.take(16), "application" to "HXpad", "build_sha" to p.savedBy, "modifieddate" to madeAt, "appversion" to 0),
                "tone" to tone))
        return Json.write(root)
    }
}
