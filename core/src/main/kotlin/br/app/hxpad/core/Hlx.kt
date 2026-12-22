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
}
