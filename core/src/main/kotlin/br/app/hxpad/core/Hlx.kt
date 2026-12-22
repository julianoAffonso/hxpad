package br.app.hxpad.core

/**
 * A preset file of HX Edit (.hlx, JSON) read into what an HX Stomp can be told to build: its blocks with their values by
 * name, the footswitches, the snapshots. A model is named by its symbol, without the Mono or Stereo that the unit's own
 * models carry (the file says which with "@stereo"), and a value by the name the firmware gives its knob.
 *
 * What the file holds and this does not carry over is listed in `left`, for the user to be told: nothing is dropped in
 * silence.
 */
object Hlx {
    class Refused(why: String) : Exception(why)

    /** `values`: a Boolean or a Double under each knob's name. `cab`: the second model of an amp with its cab. */
    data class Block(val path: Int, val position: Int, val model: String, val stereo: Boolean?, val on: Boolean, val values: Map<String, Any>, val cab: Block? = null)
    /** `index` counts the footswitches from 1, as the file does. */
    data class Switch(val path: Int, val position: Int, val index: Int, val momentary: Boolean, val label: String, val customLabel: Boolean, val colour: Int)
    data class Snapshot(val name: String, val colour: Int, val valid: Boolean, val states: Map<Pair<Int, Int>, Boolean>)
    data class Routing(val model: String, val values: Map<String, Any>)
    data class Preset(val name: String, val blocks: List<Block>, val split: Routing?, val join: Routing?, val switches: List<Switch>,
                      val snapshots: List<Snapshot>, val current: Int, val left: List<String>)

    @Suppress("UNCHECKED_CAST")
    private fun Any?.obj() = this as? Map<String, Any?>

    fun read(text: String): Preset {
        val root = try { Json.parse(text).obj() } catch (e: IllegalArgumentException) { throw Refused("not a preset file of HX Edit: ${e.message}") }
            ?: throw Refused("not a preset file of HX Edit")
        val data = root["data"].obj() ?: throw Refused("the file has no preset in it")
        val tone = data["tone"].obj() ?: throw Refused("the file has no preset in it")
        val dsp = tone["dsp0"].obj() ?: emptyMap()
        val left = ArrayList<String>()
        fun values(o: Map<String, Any?>) = o.filter { (k, v) -> !k.startsWith("@") && (v is Boolean || v is Double) }.mapValues { it.value!! }
        fun block(o: Map<String, Any?>, at: Map<String, Any?> = o): Block? {
            val model = o["@model"] as? String ?: return null
            // a cab's microphone is a setting of the file's ("@mic"), and a knob of the unit's ("Mic")
            val v = values(o) + listOfNotNull((o["@mic"] as? Double)?.let { "Mic" to it })
            return Block((at["@path"] as? Double)?.toInt() ?: 0, (at["@position"] as? Double)?.toInt() ?: 0, model, o["@stereo"] as? Boolean,
                o["@enabled"] as? Boolean ?: true, v)
        }
        // the file names its blocks block0, block1…; where each sits is said inside it
        val named = dsp.filterKeys { it.startsWith("block") }.mapNotNull { (key, v) ->
            val o = v.obj() ?: return@mapNotNull null
            val b = block(o) ?: return@mapNotNull null
            val cab = (o["@cab"] as? String)?.let { dsp[it].obj() }?.let { block(it, o) }
            key to b.copy(cab = cab)
        }.toMap()
        if (tone["dsp1"].obj()?.keys?.any { it.startsWith("block") } == true) left += "the blocks of a second DSP (the HX Stomp has one)"
        fun place(key: String) = named[key]?.let { it.path to it.position }
        val switches = tone["footswitch"].obj()?.get("dsp0").obj()?.mapNotNull { (key, v) ->
            val o = v.obj() ?: return@mapNotNull null
            val (path, position) = place(key) ?: return@mapNotNull null
            Switch(path, position, (o["@fs_index"] as? Double)?.toInt() ?: return@mapNotNull null, o["@fs_momentary"] as? Boolean ?: false,
                o["@fs_label"] as? String ?: "", o["@fs_customlabel"] as? Boolean ?: false, if (o["@fs_customcolor"] as? Boolean == true) (o["@fs_ledcolor"] as? Double)?.toInt() ?: 0 else 0)
        } ?: emptyList()
        val assigned = tone["controller"].obj()?.get("dsp0").obj()?.values?.sumOf { it.obj()?.size ?: 0 } ?: 0
        if (assigned > 0) left += "$assigned controller assignment(s) (pedals, footswitches or snapshots moving a value)"
        if (tone.keys.any { it.startsWith("command") || it == "commandCenter" }) left += "the Command Center"
        val snapshots = (0..2).mapNotNull { i ->
            val o = tone["snapshot$i"].obj() ?: return@mapNotNull null
            val states = o["blocks"].obj()?.get("dsp0").obj()?.mapNotNull { (key, v) -> place(key)?.let { p -> (v as? Boolean)?.let { p to it } } }?.toMap() ?: emptyMap()
            if (o["controllers"].obj()?.isNotEmpty() == true && "the values each snapshot keeps" !in left) left += "the values each snapshot keeps"
            Snapshot(o["@name"] as? String ?: "", (o["@ledcolor"] as? Double)?.toInt() ?: 0, o["@valid"] as? Boolean ?: false, states)
        }
        if (tone.keys.any { it.startsWith("snapshot") && (it.removePrefix("snapshot").toIntOrNull() ?: 0) > 2 && tone[it].obj()?.get("@valid") == true }) left += "the snapshots after the third"
        fun routing(key: String) = dsp[key].obj()?.let { o -> (o["@model"] as? String)?.let { Routing(it, values(o)) } }
        return Preset((data["meta"].obj()?.get("name") as? String ?: "").take(16), named.values.sortedWith(compareBy({ it.path }, { it.position })),
            routing("split"), routing("join"), switches, snapshots, (tone["global"].obj()?.get("@current_snapshot") as? Double)?.toInt() ?: 0, left)
    }

    /** What the writer needs to know of a model: the catalog the app carries, asked by the model's number in a preset. */
    interface Models {
        fun symbol(id: Int): String?
        fun category(id: Int): String
        /** the knobs' own names, in the order a preset keeps their values */
        fun knobs(id: Int): List<String>
    }

    /**
     * A preset as a file HX Edit reads. A model goes by its symbol without the Mono or Stereo the unit's carries, which
     * "@stereo" says; a value under its knob's own name. Controllers and the Command Center are not written: `read` would
     * not bring them back either. No HX Edit was at hand to open what this writes; what is checked is that `read` gives
     * the same blocks and values back.
     */
    fun write(p: br.app.hxpad.core.Preset, name: String, models: Models, madeAt: Long = 0): String {
        fun plain(v: Mp): Any? = when (v) { is Mp.Bool -> v.value; is Mp.F32 -> v.value.toDouble(); is Mp.F64 -> v.value; is Mp.Int -> v.value; else -> null }
        fun named(id: Int, values: List<Mp>): Map<String, Any?> = models.knobs(id).zip(values).mapNotNull { (k, v) -> plain(v)?.let { k to it } }.toMap()
        fun cell(b: br.app.hxpad.core.Preset.Block) = (if (b.row == 0) br.app.hxpad.core.Preset.ROW_A else br.app.hxpad.core.Preset.ROW_B)[b.column]
        fun bare(symbol: String) = when { symbol.endsWith("Stereo") -> symbol.removeSuffix("Stereo") to true; symbol.endsWith("Mono") -> symbol.removeSuffix("Mono") to false; else -> symbol to null }
        val dsp = LinkedHashMap<String, Any?>()
        val keys = HashMap<Int, String>()
        var cabs = 0
        for ((n, b) in p.blocks.sortedBy { cell(it) }.withIndex()) {
            val symbol = models.symbol(b.model) ?: throw Refused("the model ${b.model} has no name in this catalog")
            val (model, stereo) = bare(symbol)
            val category = models.category(b.model)
            val o = LinkedHashMap<String, Any?>()
            o["@model"] = model; o["@path"] = b.row; o["@position"] = b.column; o["@enabled"] = b.on; o["@no_snapshot_bypass"] = false
            if (stereo != null) o["@stereo"] = stereo
            // the kinds HX Edit's own files carry for these families
            o["@type"] = when (category) { "amp", "preamp" -> if (b.secondModel >= 0) 3 else 1; "cab", "cab_ir_interp" -> if (b.secondModel >= 0) 4 else 2; "ir" -> 5; "delay", "reverb" -> 7; "looper" -> 6; else -> 0 }
            if (category == "delay" || category == "reverb") o["@trails"] = false
            o.putAll(named(b.model, b.values))
            if (b.secondModel >= 0) models.symbol(b.secondModel)?.let { second ->
                val key = "cab${cabs++}"
                val c = LinkedHashMap<String, Any?>()
                c["@model"] = bare(second).first; c["@enabled"] = true
                for ((k, v) in named(b.secondModel, b.second)) if (k == "Mic") c["@mic"] = v else c[k] = v
                dsp[key] = c; o["@cab"] = key
            }
            keys[cell(b)] = "block$n"; dsp["block$n"] = o
        }
        fun end(model: String, what: String, select: Int, names: List<String>, values: List<Mp>) =
            LinkedHashMap<String, Any?>().apply { put("@model", model); put(what, select); names.zip(values).forEach { (k, v) -> plain(v)?.let { put(k, it) } } }
        dsp["inputA"] = end("HelixStomp_AppDSPFlowInput", "@input", p.inputSource, listOf("noiseGate", "threshold", "decay"), p.endValues(0))
        dsp["inputB"] = end("HelixStomp_AppDSPFlowInput", "@input", 0, listOf("noiseGate", "threshold", "decay"), listOf(Mp.Bool(false), Mp.F32(-48f), Mp.F32(0.5f)))
        dsp["outputA"] = end("HelixStomp_AppDSPFlowOutputMain", "@output", 1, listOf("pan", "gain"), p.endValues(9))
        dsp["outputB"] = end("HelixStomp_AppDSPFlowOutputSend", "@output", 0, listOf("pan", "gain"), listOf(Mp.F32(0.5f), Mp.F32(0f)))
        for ((key, c) in listOf("split" to br.app.hxpad.core.Preset.SPLIT, "join" to br.app.hxpad.core.Preset.MERGE)) p.routing(c)?.let { r ->
            val o = LinkedHashMap<String, Any?>()
            o["@model"] = models.symbol(r.model) ?: return@let; o["@enabled"] = true; o["@no_snapshot_bypass"] = false
            o["@position"] = if (c == br.app.hxpad.core.Preset.SPLIT) (p.routingPosition(c) - 1).coerceAtLeast(0) else (p.routingPosition(c) - 1).coerceIn(0, 8)
            o.putAll(named(r.model, r.values)); dsp[key] = o
        }
        val switches = LinkedHashMap<String, Any?>()
        for (f in p.switches.filter { it.kind == 1 }) {
            val key = keys[f.cell] ?: continue
            val b = p.blocks.first { cell(it) == f.cell }
            val colour = br.app.hxpad.core.Preset.switchColour(models.category(b.model)).let { if (b.on) it.first else it.second }
            switches[key] = linkedMapOf<String, Any?>("@fs_enabled" to b.on, "@fs_index" to f.switch + 1, "@fs_label" to f.custom.ifEmpty { f.label }, "@fs_customlabel" to f.custom.isNotEmpty(),
                "@fs_ledcolor" to colour, "@fs_momentary" to f.momentary, "@fs_primary" to true)
        }
        val tone = LinkedHashMap<String, Any?>()
        tone["dsp0"] = dsp; tone["dsp1"] = emptyMap<String, Any?>()
        tone["footswitch"] = mapOf("dsp0" to switches)
        tone["global"] = linkedMapOf<String, Any?>("@model" to "@global_params", "@tempo" to p.tempo.toDouble(), "@current_snapshot" to p.snapshot, "@topology0" to if (p.blocks.any { it.row == 1 }) "SABJ" else "A",
            "@topology1" to "", "@cursor_dsp" to 0, "@cursor_path" to 0, "@cursor_position" to 0, "@cursor_group" to "", "@pedalstate" to 2, "@guitarinputZ" to 0)
        p.snapshots.forEachIndexed { i, snap ->
            val states = p.snapshotStates(i)
            tone["snapshot$i"] = linkedMapOf<String, Any?>("@name" to snap.name, "@custom_name" to (snap.name != "SNAPSHOT ${i + 1}"), "@ledcolor" to snap.colour, "@tempo" to p.tempo.toDouble(), "@valid" to snap.valid,
                "@pedalstate" to 2, "blocks" to mapOf("dsp0" to keys.entries.sortedBy { it.value.removePrefix("block").toInt() }.associate { (c, key) -> key to (states.getOrNull(c) ?: true) }))
        }
        val root = linkedMapOf<String, Any?>("version" to 6, "schema" to "L6Preset", "meta" to linkedMapOf("original" to 0, "pbn" to 0, "premium" to 0),
            "data" to linkedMapOf("device" to 2162694, "device_version" to 58720256, "meta" to linkedMapOf("name" to name.take(16), "application" to "HXpad", "build_sha" to "", "modifieddate" to madeAt, "appversion" to 0),
                "tone" to tone))
        return StringBuilder().also { json(root, it) }.toString()
    }

    private fun json(v: Any?, out: StringBuilder) {
        when (v) {
            null -> out.append("null")
            is Boolean -> out.append(v)
            is Double -> out.append(if (v.isFinite()) (if (v == Math.rint(v) && Math.abs(v) < 1e15) "%.1f".format(java.util.Locale.ROOT, v) else v.toString()) else "0")
            is Number -> out.append(v.toLong())
            is String -> { out.append('"'); for (c in v) when { c == '"' || c == '\\' -> out.append('\\').append(c); c < ' ' -> out.append("\\u%04x".format(c.code)); else -> out.append(c) }; out.append('"') }
            is Map<*, *> -> { out.append('{'); var first = true; for ((k, x) in v) { if (!first) out.append(','); first = false; json(k.toString(), out); out.append(':'); json(x, out) }; out.append('}') }
            is Iterable<*> -> { out.append('['); var first = true; for (x in v) { if (!first) out.append(','); first = false; json(x, out) }; out.append(']') }
            else -> json(v.toString(), out)
        }
    }
}
