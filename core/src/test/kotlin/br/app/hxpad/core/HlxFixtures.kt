package br.app.hxpad.core

import java.io.File

/** What the tests of HX Edit's files share: the catalog the app ships, and unit presets put together for a test. */
object HlxFixtures {
    /** The catalog, read as the app does not (no Android here): from its file in the app's assets. */
    @Suppress("UNCHECKED_CAST")
    private val catalog: Map<String, Map<String, Any?>> by lazy {
        val f = listOf("../app/src/main/assets/catalog.json", "app/src/main/assets/catalog.json").map { File(it) }.first { it.exists() }
        Json.parse(f.readText()) as Map<String, Map<String, Any?>>
    }
    @Suppress("UNCHECKED_CAST")
    private fun knobList(id: Int) = (catalog[id.toString()]?.get("knobs") as? List<Map<String, Any?>>).orEmpty()
    private val bySymbol by lazy { catalog.entries.associate { (it.value["symbol"] as String) to it.key.toInt() } }
    val ids: List<Int> get() = catalog.keys.map { it.toInt() }

    val models = object : Hlx.Models {
        override fun symbol(id: Int) = catalog[id.toString()]?.get("symbol") as? String
        override fun name(id: Int) = catalog[id.toString()]?.get("name") as? String ?: "$id"
        override fun category(id: Int) = catalog[id.toString()]?.get("category") as? String ?: ""
        override fun knobs(id: Int) = knobList(id).map { it["id"] as String }
        override fun find(symbol: String) = bySymbol[symbol]
        override fun default(id: Int, knob: Int): Any? = knobList(id).getOrNull(knob)?.let { k ->
            val d = k["default"]
            if (k["type"] == "bool") d == true || d == 1.0 else d as? Double ?: if (d == true) 1.0 else 0.0
        }
    }

    /** A model's knobs at what they start with, each of the type the unit keeps it in. */
    fun values(id: Int): List<Mp> = knobList(id).mapIndexed { i, k ->
        val d = models.default(id, i)
        when (k["type"]) { "bool" -> Mp.Bool(d == true); "int" -> Mp.Int(Math.round(d as Double)); else -> Mp.F32((d as Double).toFloat()) }
    }

    private fun cellOf(b: Preset.Block) = (if (b.row == 0) Preset.ROW_A else Preset.ROW_B)[b.column]
    private fun table(values: List<Mp>, shown: Int = values.size) = Mp.map(2L to Mp.Int(values.size.toLong()), 3L to Mp.Int(shown.toLong()), 4L to Mp.Arr(values))
    private fun withCell(p: Preset, cell: Int, kind: Long, body: Mp): Preset {
        val s0 = p.sections[0]!!.map!!
        val g = s0[22] as Mp.Arr
        return Preset(p.magic, p.sections.with(0, s0.with(22, g.copy(items = g.items.toMutableList().also { it[cell] = it[cell].map!!.with(19, Mp.Int(kind)).with(20, body) }))))
    }

    /** A block put into a grid cell as the unit keeps one: `shown` of its values are its knobs, what follows is the unit's own. */
    fun withBlock(p: Preset, cell: Int, model: Int, second: Int = -1, kind: Int = 1, values: List<Mp>, shown: Int = values.size, secondValues: List<Mp> = emptyList(), on: Boolean = true): Preset =
        withCell(p, cell, 6, Mp.map(24L to Mp.map(23L to Mp.Bool(second >= 0), 25L to Mp.Int(model.toLong()), 26L to Mp.Int(second.toLong())), 9L to Mp.Int(kind.toLong()), 10L to Mp.Bool(on),
            11L to table(values, shown), 12L to table(secondValues)))

    /** A looper, in the cell of its own kind. */
    fun withLooper(p: Preset, cell: Int, model: Int, values: List<Mp>): Preset =
        withCell(p, cell, 7, Mp.map(8L to Mp.Int(model.toLong()), 9L to Mp.Int(22), 10L to Mp.Bool(false), 7L to table(values)))

    /** The unit's preset with all that `Hlx.dress` gives taken away, its blocks left as the unit would have just made them. */
    fun bare(p: Preset): Preset {
        var q = p
        for (c in p.controllers.filter { !it.bypass }) q = q.withController(c.cell, c.param, 0, c.min, c.max, c.min, "", c.part)
        for (f in p.switches.filter { it.kind == 1 }) q = q.withBypass(f.cell, -1, "", 0 to 0)
        for (c in p.commands.filter { it.type != 0 }) q = q.withCommand(c.slot, 0, emptyList())
        for (b in p.blocks) {
            val hidden = b.values.getOrNull(b.shown).takeIf { b.shown == b.values.size - 1 }
            if (hidden is Mp.Bool) q = q.withValue(b.row, b.column, b.shown, Mp.Bool(false)) else if (hidden is Mp.Int) q = q.withValue(b.row, b.column, b.shown, Mp.Int(0, hidden.format))
            val last = b.second.lastOrNull()
            if (b.secondModel >= 0 && last is Mp.Int && b.second.size > models.knobs(b.secondModel).size) q = q.withValue(b.row, b.column, b.second.size - 1, Mp.Int(0, last.format), 1)
        }
        q = q.withTempo(120f, q.snapshots.map { 97f }).withInput(0, false)
        q = q.withEndValues(0, listOf(Mp.Bool(false), Mp.F32(-48f), Mp.F32(0.5f))).withEndValues(9, listOf(Mp.F32(0.5f), Mp.F32(0f)))
        if (p.blocks.any { it.row == 1 }) q = q.withRoutingPosition(Preset.SPLIT, 1).withRoutingPosition(Preset.MERGE, 9)
        return q
    }

    /** A unit's preset with no block in it: the repository's one, emptied. */
    fun empty(): Preset {
        var q = bare(Preset.decode(javaClass.getResourceAsStream("/ltd12.hxp")!!.readBytes()))
        for (b in q.blocks) q = q.withoutBlock(cellOf(b))
        val s10 = q.sections[10]!!.map!!
        val snaps = s10[10] as Mp.Arr
        return Preset(q.magic, q.sections.with(10, s10.with(10, snaps.copy(items = snaps.items.map { (it as Mp.Map).with(12, Mp.Int(0)) }))))
    }

    /**
     * What the unit holds once the app has had it make a plan's blocks and given them the plan's values: each model's knobs
     * and, past them, the value a delay or a reverb keeps for its trails and a cab of the older kind for its microphone.
     */
    fun made(plan: Hlx.Plan): Preset = plan.blocks.fold(empty()) { p, b ->
        fun own(id: Int): List<Mp> = values(id) + when (models.category(id)) { "delay", "reverb", "fxloop" -> listOf(Mp.Bool(false)); "cab" -> listOf(Mp.Int(0)); else -> emptyList() }
        fun given(id: Int, part: Int) = own(id).toMutableList().also { l -> for (v in b.values.filter { it.part == part }) l[v.index] = when (val o = l[v.index]) {
            is Mp.Bool -> Mp.Bool(v.value == true || v.value == 1.0); is Mp.Int -> Mp.Int(Math.round(v.value as Double)); is Mp.F32 -> Mp.F32((v.value as Double).toFloat()); else -> o } }
        val category = models.category(b.model)
        withBlock(p, b.cell, b.model, b.cab, when { category == "amp" -> if (b.cab >= 0) 18 else 17; category in setOf("delay", "reverb") -> 8; else -> 1 },
            given(b.model, 0), models.knobs(b.model).size, if (b.cab >= 0) given(b.cab, 1) else emptyList(), b.block.on)
    }

    /**
     * What the unit holds once it was asked, by its own command, for a MIDI CC to move a value: an entry like any other
     * controller's in the list of source 8, the CC's number under key 1 (as the one entry a unit was seen to write for a
     * MIDI CC, a block's on/off, has it), every snapshot starting with the value the block has.
     */
    fun withMidiCc(p: Preset, cell: Int, param: Int, cc: Int, min: Mp, max: Mp, now: Mp): Preset {
        val q = p.withController(cell, param, 9, min, max, now, "")
        val lists = q.sections[4] as Mp.Arr
        val mine = lists.items[9].list!!.first { e -> e.map!![1]!!.map!!.let { it[5]?.long == cell.toLong() && it[6]?.map?.get(29)?.long == param.toLong() } }
        val made = mine.map!!.with(1, mine.map!![1]!!.map!!.with(0, Mp.Int(8)).with(1, Mp.Int(cc.toLong())))
        val items = lists.items.toMutableList()
        items[9] = lists.items[9].list!!.filter { it !== mine }.let { if (it.isEmpty()) Mp.Nil else Mp.Arr(it) }
        items[8] = Mp.Arr(lists.items[8].list.orEmpty() + made)
        return Preset(q.magic, q.sections.with(4, lists.copy(items = items)))
    }

    /** A preset's footswitches and controllers as what they do, whatever place each took. */
    fun looks(p: Preset) = p.switches.map { it.copy(place = 0) }.sortedBy { it.toString() }
    fun moves(p: Preset) = p.controllers.map { c -> c.copy(index = 0) to (0 until p.snapshots.size).map { p.snapshotValue(it, c.index) } }.sortedBy { it.first.toString() }
}
