package br.app.hxpad.core

/**
 * What the app keeps of blocks on its own, outside any preset: a block copied to be pasted, the values its owner wants a
 * model to start with, and the models marked as favourites. Nothing here talks to the unit: each gives the values to set,
 * and the caller sets them with the commands that add a block and turn its knobs.
 */
object Blocks {
    /** The footswitch (0..4) that turned the copied block on and off, with the name and the colour its owner gave it. */
    data class Bypass(val switch: Int, val momentary: Boolean = false, val custom: String = "", val colour: Int = 0)

    /**
     * What moved a value of the copied block (`part` 1: of its cab): the source as a preset numbers it (1, 2 the pedals, 3 to 7
     * the footswitches, 8 a MIDI CC with its `number`, 9 the snapshots), the two ends, a footswitch's look, and what each
     * snapshot kept for it (the value, and whether its footswitch was lit; null where it kept none).
     */
    data class Moved(val part: Int, val param: Int, val source: Int, val min: Any, val max: Any, val number: Int = 0,
                     val momentary: Boolean = false, val lit: Boolean = false, val custom: String = "", val colour: Int = 0,
                     val snapshots: List<Pair<Any, Boolean>?> = emptyList())

    /**
     * A block as it was when copied: its model, the cab that goes with it (-1: none), on or off, every value of both, and what
     * was assigned to it: the footswitch of its on/off, the MIDI CC of its on/off (0: none), what moved its values, and
     * whether it was on in each snapshot (null for a snapshot never visited). A value is an `Mp` as the block held it or,
     * read back from what the app stores, a Boolean or a number: `typed` gives it the type of the block it goes into.
     */
    data class Clip(val model: Int, val cab: Int, val on: Boolean, val values: List<Any?>, val second: List<Any?>,
                    val bypass: Bypass? = null, val bypassCc: Int = 0, val moved: List<Moved> = emptyList(), val states: List<Boolean?> = emptyList()) {
        companion object {
            /** The block alone, with nothing of what is assigned to it. */
            fun of(b: Preset.Block) = Clip(b.model, b.secondModel, b.on, b.values, b.second)
        }

        /** Whether the cell's block is already of this model and cab, so only values are left to set. */
        fun sameModel(b: Preset.Block?) = b != null && b.model == model && b.secondModel == cab

        val assigned get() = bypass != null || bypassCc != 0 || moved.isNotEmpty()
    }


    /** The block of a grid cell copied out of a preset, with what the preset assigns to it. `current` is the snapshot that is loaded. */
    fun copy(p: Preset, cell: Int, current: Int = p.snapshot): Clip? {
        val b = p.blocks.firstOrNull { it.cell == cell } ?: return null
        val switches = p.switches
        val moved = p.controllers.filter { it.cell == cell && !it.bypass && (it.source in Preset.SOURCES || it.source == Preset.MIDI_CC) }.map { c ->
            val node = if (c.source in 3..7) switches.firstOrNull { it.kind == 2 && it.switch == c.source - 3 && it.cell == cell && it.param == c.param && it.part == c.part } else null
            Moved(c.part, c.param, c.source, c.min, c.max, if (c.source == Preset.MIDI_CC) c.number else 0, node?.momentary ?: false, node?.lit ?: false, node?.custom.orEmpty(), node?.colour ?: 0,
                p.snapshots.indices.map { s -> p.snapshotValue(s, c.index) })
        }
        return Clip(b.model, b.secondModel, b.on, b.values, b.second,
            switches.firstOrNull { it.kind == 1 && it.cell == cell }?.let { Bypass(it.switch, it.momentary, it.custom, it.colour) },
            p.controllers.firstOrNull { it.bypass && it.source == Preset.MIDI_CC && it.cell == cell }?.number ?: 0, moved,
            // the snapshot that is loaded has the block as it is now, whatever its record still says
            p.snapshots.mapIndexed { i, s -> if (!s.valid) null else if (i == current) b.on else p.snapshotStates(i).getOrNull(cell) })
    }

    /**
     * The preset without what the unit assigned to the block of `cell` by itself as it made it (a pedal and a footswitch, for a
     * pan and its like): what `was` did not have there. A copy brings its own. Itself when there is nothing of that.
     */
    fun asItWas(now: Preset, was: Preset, cell: Int): Preset {
        var q = now
        fun what(c: Preset.Controller) = listOf(c.source, c.param, c.part, c.number)
        val had = was.controllers.filter { it.cell == cell && !it.bypass }.map(::what)
        for (c in now.controllers) if (c.cell == cell && !c.bypass && what(c) !in had) q = q.withController(cell, c.param, 0, c.min, c.max, c.min, "", c.part)
        if (now.bypassSwitch(cell) >= 0 && was.bypassSwitch(cell) < 0) q = q.withBypass(cell, -1, "", 0 to 0)
        return q
    }

    /** Whether the pasted block is to be on in the snapshot that is loaded: as the copy was in that snapshot or, where it says nothing of it, as it was when copied. */
    fun onNow(clip: Clip, snapshot: Int) = clip.states.getOrNull(snapshot) ?: clip.on

    /** An assignment of the copied block: which, and (for a value's) of which value. */
    enum class What { BYPASS, BYPASS_CC, VALUE, SNAPSHOT }
    /** Why one was not carried: its footswitch or its MIDI CC already does something else in this preset, or the preset or the unit would not take it. */
    enum class Why { SWITCH_IN_USE, CC_IN_USE, NOT_BY_CC, REFUSED }
    /** `source` and `number` as in `Moved` (a footswitch is source 3..7; for the on/off, `source` is the footswitch's too). `detail`: what the preset or the unit answered. */
    data class NotCarried(val what: What, val why: Why, val source: Int, val number: Int = 0, val part: Int = 0, val param: Int = -1, val detail: String = "")
    /** The preset with what could be written into it, what is left to ask of the unit by command (a MIDI CC is the unit's to make), and what was not carried. */
    class Assigned(val preset: Preset, val midi: List<Moved>, val bypassCc: Int, val notCarried: List<NotCarried>)

    /**
     * The copied block's assignments given to the block now at `cell` (the paste: same model, same cab). A footswitch that
     * already does something else in this preset (another block's on/off or value, a command) is not taken: that assignment
     * is left out and said. So is a MIDI CC already in use. Each snapshot the preset has visited takes the block on or off
     * as the copy was in the snapshot of that number, but the one that is loaded (`onNow`, set live).
     * `label` names the on/off on the footswitch and `knob` a value's; `colour` is the category's (`Preset.switchColour`);
     * `current` is the snapshot that is loaded.
     */
    fun assign(p: Preset, cell: Int, clip: Clip, label: String, colour: Pair<Int, Int>, current: Int = p.snapshot, knob: (part: Int, param: Int) -> String): Assigned {
        val b = p.blocks.firstOrNull { it.cell == cell } ?: throw ProtocolException("no block at cell $cell")
        var q = p
        val not = ArrayList<NotCarried>()
        val midi = ArrayList<Moved>()
        fun taken(fs: Int) = p.switches.any { it.switch == fs && it.cell != cell } || (p.commands.getOrNull(6 + fs)?.type ?: 0) != 0
        fun ccTaken(n: Int) = p.controllers.any { it.source == Preset.MIDI_CC && it.number == n }
        clip.bypass?.let { f ->
            if (taken(f.switch)) not += NotCarried(What.BYPASS, Why.SWITCH_IN_USE, f.switch + 3)
            else try {
                var n = q.withBypass(cell, f.switch, label, colour, f.momentary)
                if (f.custom.isNotBlank() || f.colour != 0) n = n.withSwitchLook(f.switch, f.custom, f.colour)
                q = n
            } catch (e: ProtocolException) { not += NotCarried(What.BYPASS, Why.REFUSED, f.switch + 3, detail = e.message.orEmpty()) }
        }
        for (m in clip.moved) {
            val held = (if (m.part == 0) b.values else b.second).getOrNull(m.param)
            val min = held?.let { typed(it, m.min) }; val max = held?.let { typed(it, m.max) }
            fun said(why: Why, detail: String = "") = NotCarried(What.VALUE, why, m.source, m.number, m.part, m.param, detail)
            when {
                held == null || min == null || max == null -> not += said(Why.REFUSED)
                m.source == Preset.MIDI_CC -> if (m.part != 0 || m.number !in 1..127) not += said(Why.NOT_BY_CC) else if (ccTaken(m.number)) not += said(Why.CC_IN_USE) else midi += m
                m.source in 3..7 && taken(m.source - 3) -> not += said(Why.SWITCH_IN_USE)
                else -> try {
                    var n = q.withController(cell, m.param, m.source, min, max, held, knob(m.part, m.param), m.part, m.lit, m.momentary)
                    val index = n.controllers.first { it.cell == cell && it.param == m.param && it.part == m.part && !it.bypass }.index
                    m.snapshots.forEachIndexed { s, kept -> if (kept != null && s < n.snapshots.size) typed(held, kept.first)?.let { n = n.withSnapshotValue(s, index, it, kept.second) } }
                    if (m.source in 3..7 && (m.custom.isNotBlank() || m.colour != 0)) n = n.withSwitchLook(m.source - 3, m.custom, m.colour)
                    q = n
                } catch (e: ProtocolException) { not += said(Why.REFUSED, e.message.orEmpty()) }
            }
        }
        val cc = clip.bypassCc.takeIf { it in 1..127 }?.let { if (ccTaken(it)) { not += NotCarried(What.BYPASS_CC, Why.CC_IN_USE, Preset.MIDI_CC, it); 0 } else it } ?: 0
        clip.states.forEachIndexed { i, on ->
            if (on == null || i == current || p.snapshots.getOrNull(i)?.valid != true || p.snapshotStates(i).getOrNull(cell) == on) return@forEachIndexed
            try { q = q.withSnapshotState(i, cell, on) } catch (e: ProtocolException) { not += NotCarried(What.SNAPSHOT, Why.REFUSED, Preset.SOURCES.last(), i, detail = e.message.orEmpty()) }
        }
        return Assigned(q, midi, cc, not)
    }

    /**
     * After the unit was asked, by its own command, for each MIDI CC of `midi`: the preset with the two ends of each and what
     * each snapshot keeps for it, and those the unit did not make.
     */
    fun ranged(p: Preset, cell: Int, midi: List<Moved>): Pair<Preset, List<NotCarried>> {
        val b = p.blocks.firstOrNull { it.cell == cell } ?: return p to emptyList()
        var q = p
        val not = ArrayList<NotCarried>()
        for (m in midi) {
            fun said(detail: String = "") = NotCarried(What.VALUE, Why.REFUSED, m.source, m.number, m.part, m.param, detail)
            val made = q.controllers.firstOrNull { it.source == Preset.MIDI_CC && !it.bypass && it.cell == cell && it.param == m.param && it.part == m.part && it.number == m.number }
            val held = b.values.getOrNull(m.param)
            val min = held?.let { typed(it, m.min) }; val max = held?.let { typed(it, m.max) }
            if (made == null || held == null || min == null || max == null) { not += said(); continue }
            try {
                var n = if (made.min == min && made.max == max) q else q.withControllerRange(cell, m.param, m.part, min, max)
                m.snapshots.forEachIndexed { s, kept ->
                    val wanted = kept?.let { k -> typed(held, k.first)?.let { it to k.second } }
                    if (wanted != null && s < n.snapshots.size && n.snapshotValue(s, made.index).let { it != null && it != wanted }) n = n.withSnapshotValue(s, made.index, wanted.first, wanted.second)
                }
                q = n
            } catch (e: ProtocolException) { not += said(e.message.orEmpty()) }
        }
        return q to not
    }

    // ---- the copied block as the text the app stores, so it is still there after the app is closed

    private fun plain(v: Any?): Any? = when (v) {
        is Mp.Bool -> v.value; is Mp.Int -> v.value.toDouble(); is Mp.F32 -> v.value.toDouble().takeIf { it.isFinite() }
        is Boolean -> v; is Number -> v.toDouble().takeIf { it.isFinite() }; else -> null
    }
    /** a value's name in the stored text: its knob's, or its place for one past the knobs (a delay's trails, a cab's microphone) */
    private fun nameOf(keys: List<String>, i: Int) = keys.getOrNull(i)?.takeIf { it.isNotEmpty() && !it.startsWith("@") } ?: "@$i"
    private fun placeOf(keys: List<String>, name: String) = if (name.startsWith("@")) name.drop(1).toIntOrNull() ?: -1 else keys.indexOf(name)

    /**
     * The copied block as a JSON text: its model and cab by their symbols and every value by its knob's name (as a saved
     * default names them, `keys`), so a catalog made again still finds them. Null for a model with no symbol.
     */
    fun encodeClip(clip: Clip, symbol: (Int) -> String?, keys: (Int) -> List<String>): String? {
        val model = symbol(clip.model)?.takeIf { it.isNotEmpty() } ?: return null
        val cab = if (clip.cab >= 0) symbol(clip.cab)?.takeIf { it.isNotEmpty() } ?: return null else null
        fun values(id: Int, l: List<Any?>) = keys(id).let { k -> LinkedHashMap<String, Any?>().apply { l.forEachIndexed { i, v -> plain(v)?.let { put(nameOf(k, i), it) } } } }
        val o = linkedMapOf<String, Any?>("version" to 1, "model" to model, "on" to clip.on, "values" to values(clip.model, clip.values))
        if (cab != null) { o["cab"] = cab; o["second"] = values(clip.cab, clip.second) }
        clip.bypass?.let { o["bypass"] = linkedMapOf("switch" to it.switch, "momentary" to it.momentary, "custom" to it.custom, "colour" to it.colour) }
        if (clip.bypassCc != 0) o["bypassCc"] = clip.bypassCc
        if (clip.moved.isNotEmpty()) o["moved"] = clip.moved.mapNotNull { m ->
            val id = if (m.part == 1) clip.cab else clip.model
            linkedMapOf("part" to m.part, "knob" to nameOf(keys(id), m.param), "source" to m.source, "number" to m.number, "min" to (plain(m.min) ?: return@mapNotNull null),
                "max" to (plain(m.max) ?: return@mapNotNull null), "momentary" to m.momentary, "lit" to m.lit, "custom" to m.custom, "colour" to m.colour,
                "snapshots" to m.snapshots.map { s -> s?.let { (v, lit) -> plain(v)?.let { listOf(it, lit) } } })
        }
        if (clip.states.isNotEmpty()) o["states"] = clip.states
        return Json.write(o)
    }

    /** The stored text back, by the catalog there is now; a text that is no copied block, or of a model the catalog no longer has, is none. */
    @Suppress("UNCHECKED_CAST")
    fun decodeClip(text: String, find: (String) -> Int?, keys: (Int) -> List<String>): Clip? = runCatching {
        val o = Json.parse(text) as? Map<String, Any?> ?: return null
        val model = (o["model"] as? String)?.let(find) ?: return null
        val cab = (o["cab"] as? String)?.let { find(it) ?: return null } ?: -1
        fun ok(v: Any?) = v is Boolean || (v is Double && v.isFinite())
        fun values(id: Int, m: Any?): List<Any?> {
            val k = keys(id)
            val placed = (m as? Map<String, Any?>).orEmpty().mapNotNull { (name, v) -> placeOf(k, name).takeIf { it in 0..4095 && ok(v) }?.let { it to v } }.toMap()
            return List((placed.keys.maxOrNull() ?: -1) + 1) { placed[it] }
        }
        fun int(v: Any?) = (v as? Double)?.takeIf { it.isFinite() }?.toInt()
        val bypass = (o["bypass"] as? Map<String, Any?>)?.let { f -> int(f["switch"])?.takeIf { it in 0..4 }?.let { Bypass(it, f["momentary"] == true, f["custom"] as? String ?: "", int(f["colour"])?.takeIf { c -> c in Preset.COLOURS.indices } ?: 0) } }
        val moved = (o["moved"] as? List<*>).orEmpty().mapNotNull { e ->
            val m = e as? Map<String, Any?> ?: return@mapNotNull null
            val part = int(m["part"])?.takeIf { it == 0 || (it == 1 && cab >= 0) } ?: return@mapNotNull null
            val param = placeOf(keys(if (part == 1) cab else model), m["knob"] as? String ?: return@mapNotNull null).takeIf { it >= 0 } ?: return@mapNotNull null
            val source = int(m["source"])?.takeIf { it in Preset.SOURCES || it == Preset.MIDI_CC } ?: return@mapNotNull null
            if (!ok(m["min"]) || !ok(m["max"])) return@mapNotNull null
            Moved(part, param, source, m["min"]!!, m["max"]!!, int(m["number"]) ?: 0, m["momentary"] == true, m["lit"] == true, m["custom"] as? String ?: "",
                int(m["colour"])?.takeIf { c -> c in Preset.COLOURS.indices } ?: 0,
                (m["snapshots"] as? List<*>).orEmpty().map { s -> (s as? List<*>)?.takeIf { it.size == 2 && ok(it[0]) }?.let { it[0]!! to (it[1] == true) } })
        }
        Clip(model, cab, o["on"] != false, values(model, o["values"]), if (cab >= 0) values(cab, o["second"]) else emptyList(), bypass,
            int(o["bypassCc"])?.takeIf { it in 1..127 } ?: 0, moved, (o["states"] as? List<*>).orEmpty().map { it as? Boolean })
    }.getOrNull()

    /**
     * A wanted value in the type the block holds there (a whole number keeps the block's own encoding), or null when it is
     * not a value a knob takes or is of another kind (a switch for a number). `wanted` is a value of a block, or what a
     * saved default holds: a Boolean or a number.
     */
    fun typed(held: Mp, wanted: Any?): Mp? = when (held) {
        is Mp.Bool -> when (wanted) { is Mp.Bool -> wanted; is Boolean -> Mp.Bool(wanted); else -> null }
        is Mp.Int -> when (wanted) {
            is Mp.Int -> Mp.Int(wanted.value, held.format)
            is Number -> wanted.toDouble().takeIf { it.isFinite() }?.let { Mp.Int(Math.round(it), held.format) }
            else -> null
        }
        is Mp.F32 -> when (wanted) {
            is Mp.F32 -> wanted
            is Number -> wanted.toFloat().takeIf { it.isFinite() }?.let { Mp.F32(it) }
            else -> null
        }
        else -> null
    }

    /**
     * The values to set, by index, for a block that holds `held` to hold `wanted`: only those that differ, each in the type
     * the block has there. A wanted value the block has no place for, or of another kind, is left out.
     */
    fun changes(held: List<Mp>, wanted: List<Any?>): List<Pair<Int, Mp>> = held.indices.mapNotNull { i ->
        val v = typed(held[i], wanted.getOrNull(i) ?: return@mapNotNull null) ?: return@mapNotNull null
        if (v == held[i]) null else i to v
    }

    /**
     * Whether the unit's count of DSP has room for a block of this cost in the place of one of `replaced` (0 for a free
     * cell) under the firmware's limit ([Firmware.dspLimit]); all in hundredths of a per cent. Only a reading of why the unit said no: the unit is the one that decides.
     */
    fun fits(counted: Int, cost: Int, limit: Int, replaced: Int = 0) = counted - replaced + cost <= limit

    /**
     * A model's knobs as a saved default names them: each by its name, and a name that comes again in the same model with
     * its turn after it ("Level", "Level#2"), so every value has a name of its own and a catalog made again, with knobs
     * added or in another order, still finds them.
     */
    fun keys(names: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return names.map { n -> val k = seen.merge(n, 1, Int::plus)!!; if (k == 1) n else "$n#$k" }
    }

    /**
     * A model's knobs as its default names them: `keys`, but a knob that picks one of the unit's slots (the IR of an IR block,
     * the capture of a capture player) has no name there. Which slot holds what is the unit's, not the model's: a default
     * neither keeps it nor sets it, and one saved before with a slot in it leaves the slot alone.
     */
    fun defaultKeys(names: List<String>, picksSlot: List<Boolean>): List<String> = keys(names).mapIndexed { i, k -> if (picksSlot.getOrElse(i) { false }) "" else k }

    /** The values of a block to keep as its model's default: those with a named knob, as a Boolean or a number. */
    fun capture(keys: List<String>, values: List<Mp>): Map<String, Any> = buildMap {
        for ((k, v) in keys.zip(values)) if (k.isNotEmpty()) when (v) {
            is Mp.Bool -> put(k, v.value)
            is Mp.Int -> put(k, v.value.toDouble())
            is Mp.F32 -> if (v.value.isFinite()) put(k, v.value.toDouble())
            else -> {}
        }
    }

    /** The values to set, by index, on a block just added for it to start with its model's saved default. */
    fun apply(keys: List<String>, saved: Map<String, Any>, held: List<Mp>): List<Pair<Int, Mp>> = changes(held, keys.map { saved[it] })

    /** A default as the text the app stores: a JSON object, knob name to true, false or a number. */
    fun encode(saved: Map<String, Any>): String = saved.entries.joinToString(",", "{", "}") { (k, v) ->
        val name = buildString {
            for (c in k) when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        // a whole number is written as one; a float by its shortest text, which reads back as the same float
        val text = when (v) { is Boolean -> v.toString(); is Float -> v.toString(); else -> (v as Number).toDouble().let { d -> if (d == Math.rint(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toFloat().toString() } }
        "\"$name\":$text"
    }

    /** The stored text back; a text that is not a default (damaged, or of something else) is no default. */
    fun decode(text: String): Map<String, Any> = runCatching {
        (Json.parse(text) as? Map<*, *>)?.entries?.mapNotNull { (k, v) -> if (k is String && (v is Boolean || (v is Double && v.isFinite()))) k to v!! else null }?.toMap()
    }.getOrNull() ?: emptyMap()

    /**
     * The favourites' own shelf of the model browser: of the shelves offered, the entries whose symbol is a favourite, in
     * the shelves' order and each shelf's own. A favourite the catalog no longer has is simply not there.
     */
    fun <T> favourites(shelves: List<Pair<String, List<T>>>, favourites: Set<String>, symbol: (T) -> String): List<T> =
        shelves.flatMap { it.second }.filter { symbol(it).let { s -> s.isNotEmpty() && s in favourites } }
}
