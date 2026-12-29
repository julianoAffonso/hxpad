package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import br.app.hxpad.platform.Application
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * The rest of what the screens do to the open preset: whole blocks, the snapshots, how the two rows run and, by the person's
 * answer, the unit's VOLUME, which is the one thing here that is not the preset's.
 */
internal class AssistantShaping(private val on: AssistantTools, private val model: HxViewModel) {
    val tools = listOf(
        Tool("edit_blocks", "Copy, cab, clear and more for blocks", "Other things done to the blocks of the open preset. copy: a block (from) to another position (to) with its values, cab and what is assigned to it; " +
            "a block already at 'to' is replaced (this also takes the place of what the person had copied in the app). set_cab: the cab of an amp, or a second cab of a cab (block, cab_model_id; without it the cab is taken off). " +
            "clear_all: every block out, one undo brings them back. follow_snapshots and ignore_snapshots: whether the snapshots turn a block on and off. " +
            "use_ir: point an IR or NAM block at a User IR slot that holds one (block, ir_slot as list_irs counts). save_default and clear_default: what a model starts with when a block of it is added, " +
            "kept by the app, not by the preset and not undone.",
            Tool.Kind.EDIT, Takes().preset().one("action", ACTIONS, "What to do").text("block", 8, "A1 to A8 or B1 to B8", must = false)
                .text("from", 8, "For copy", must = false).text("to", 8, "For copy", must = false)
                .whole("cab_model_id", 0..99999, "For set_cab: from search_models", must = false)
                .whole("ir_slot", 1..HxViewModel.IR_SLOTS, "For use_ir", must = false)
                .one("part", listOf("block", "cab"), "For save_default: the block or its cab", must = false)) { a -> blocks(a) },
        Tool("edit_snapshot", "Copy, name or colour a snapshot", "copy: snapshot 'from' over snapshot 'to', both of the same three (1-3, 4-6 or 7-9); the unit then plays 'to'. " +
            "color: the LED colour of a snapshot. name: the name of any snapshot the preset has, 1 to 9 (10 plain characters).",
            Tool.Kind.EDIT, Takes().preset().one("action", listOf("copy", "color", "name"), "What to do").whole("from", 1..9, "For copy", must = false)
                .whole("to", 1..9, "For copy", must = false).whole("snapshot", 1..9, "For color and name", must = false)
                .text("name", 40, "For name", must = false)
                .one("color", Preset.COLOURS, "For color", must = false)) { a -> snapshot(a) },
        Tool("set_paths", "How the two paths run", "Give one. rows: series, tail or parallel (a customised firmware with More Blocks). path_b_out: send (path B leaves by the Send jacks as its own chain: " +
            "only when the person asks for it) or mixer. split_before or mixer_before: the position of the split (1 to 8) or of the mixer (1 to 9, 9 is after the last) along path A; blocks of path B in the way give way. " +
            "copy or paste: the settings of the input, split, mixer or output, to take from one preset to another (the split's kind, or the input's source, and the values). The shape, the split's kind and the input's source are set_routing.",
            Tool.Kind.EDIT, Takes().preset().one("rows", ROWS.keys, "How the rows run", must = false).one("path_b_out", listOf("send", "mixer"), "Where path B goes", must = false)
                .whole("split_before", 1..8, "The split's position", must = false).whole("mixer_before", 1..9, "The mixer's position", must = false)
                .one("copy", ENDS.keys, "Keep this end's settings in the app", must = false).one("paste", ENDS.keys + "all", "Put the kept settings in the open preset", must = false)) { a -> paths(a) },
        Tool("set_volume", "Set the unit's volume", "The HX Stomp's VOLUME knob: its level (0 to 100 per cent of the knob) and what it controls (phones only, main and phones, or off). " +
            "It is of the whole unit, not of the preset, so it returns a question for the person (answer_question), and undo does not bring it back (the former setting is returned).",
            Tool.Kind.LOSES, Takes().whole("level", 0..100, "Per cent of the knob's turn", must = false).one("controls", CONTROLS, "What the knob controls", must = false)) { a -> volume(a) },
    )

    private fun cell(a: JSONObject, key: String) = on.cellOf(if (a.has(key)) a.getString(key) else throw Refused("\"$key\" is missing."))

    /** Only what the action takes: anything else said with it is a misunderstanding, not something to drop. */
    private fun only(a: JSONObject, vararg keys: String) {
        val extra = a.keys().asSequence().filter { it !in keys && it != "preset" && it != "action" }.toList()
        if (extra.isNotEmpty()) throw Refused("\"${extra[0]}\" does not go with ${a.optString("action")}.")
    }

    // ---- blocks

    private fun blocks(a: JSONObject): JSONObject = when (a.getString("action")) {
        "copy" -> { only(a, "from", "to"); copy(a) }
        "set_cab" -> { only(a, "block", "cab_model_id"); cab(a) }
        "clear_all" -> {
            only(a)
            var count = 0
            on.edit(a, { s -> count = s.blocks.size; if (count == 0) throw Refused("The preset has no blocks."); model.clearBlocks() }) { it.blocks.isEmpty() }.put("removed", count)
        }
        "follow_snapshots", "ignore_snapshots" -> {
            only(a, "block")
            val cell = cell(a, "block")
            val follows = a.getString("action") == "follow_snapshots"
            on.edit(a, { s ->
                if (on.taken(s, cell).kind == LOOPER) throw Refused("A looper has no on and off for the snapshots to keep.")
                if ((cell !in s.apart) == follows) throw Refused("It is like that already: nothing was written.")
                model.setSnapshotFollows(cell, follows)
            }) { s -> (cell !in s.apart) == follows }.put("block", on.place(cell)).put("follows_snapshots", follows)
        }
        "use_ir" -> { only(a, "block", "ir_slot"); ir(a) }
        else -> { only(a, "block", "part"); default(a) }
    }

    private fun copy(a: JSONObject): JSONObject {
        val from = cell(a, "from"); val to = cell(a, "to")
        if (from == to) throw Refused("from and to are the same position.")
        var model0 = 0; var cab = -1; var replaced: Int? = null
        val out = on.edit(a, { s ->
            val b = on.taken(s, from)
            model0 = b.model; cab = b.secondModel
            replaced = s.blocks.firstOrNull { it.cell == to }?.model
            if (replaced == null && s.blocks.size >= s.maxBlocks) throw Refused("The preset already holds ${s.blocks.size} blocks, the most it takes.")
            model.copyBlock(from)
            // the copy is read from the unit, with what is assigned to it, before it is pasted
            on.settle(step = false)
            if (on.st.message.isEmpty()) model.pasteBlock(to)
        }) { s -> s.blocks.any { it.cell == to && it.model == model0 && it.secondModel == cab } }
        out.put("from", on.place(from)).put("to", on.place(to)).put("model", on.name(model0))
        replaced?.let { out.put("replaced", on.name(it)) }
        return out
    }

    private fun cab(a: JSONObject): JSONObject {
        val cell = cell(a, "block")
        val cab = if (a.has("cab_model_id")) on.modelId(a, "cab_model_id") else -1
        val alone = model.catalog::alone
        var before = -1
        val out = on.edit(a, { s ->
            val b = on.taken(s, cell)
            before = b.secondModel
            if (cab >= 0) {
                on.cabFits(alone(b.model), cab)
                if (before >= 0 && alone(before) == alone(cab)) throw Refused("That cab is there already.")
            } else if (before < 0) throw Refused("The block at ${on.place(cell)} has no cab to take off.")
            model.setCab(cell, cab, s.preset)
        }) { s -> s.blocks.any { it.cell == cell && if (cab < 0) it.secondModel < 0 else it.secondModel >= 0 && alone(it.secondModel) == alone(cab) } }
        out.put("block", on.place(cell))
        if (cab >= 0) out.put("cab", on.name(cab))
        if (before >= 0) out.put("cab_before", on.name(alone(before)))
        return out
    }

    private fun ir(a: JSONObject): JSONObject {
        val cell = cell(a, "block")
        if (!a.has("ir_slot")) throw Refused("\"ir_slot\" is missing.")
        val slot = on.whole(a, "ir_slot")
        on.openAs(a, on.ready(edit = true))
        val irs = on.store.onUnit(false) { s -> s.irsRead()?.also { model.irsSeen(it) } } ?: throw Refused("The unit did not give its User IR list. Nothing was done.")
        val ir = irs.firstOrNull { it.slot == slot - 1 } ?: throw Refused("IR slot $slot is empty. list_irs tells which hold one.")
        var index = -1
        fun at(s: UiState) = s.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index)?.let { (it as? Mp.Int)?.value ?: (it as? Mp.F32)?.value?.toLong() }
        var before: Long? = null
        val out = on.edit(a, { s ->
            val b = on.taken(s, cell)
            val knobs = model.catalog.knobs(b.model, b.kind, b.values)
            index = knobs.take(b.values.size).indexOfFirst { it.display == SLOT_LIST && !it.hidden }
            if (index < 0) throw Refused("${on.name(b.model)} takes no User IR: only IR and NAM blocks do.")
            before = at(s)
            if (before == slot.toLong()) throw Refused("The block uses that slot already.")
            model.pickIr(cell, index, slot - 1)
        }) { s -> at(s) == slot.toLong() }
        out.put("block", on.place(cell)).put("ir_slot", slot).put("ir", ir.name)
        before?.let { out.put("ir_slot_before", it) }
        return out
    }

    private fun default(a: JSONObject): JSONObject {
        val cell = cell(a, "block")
        val save = a.getString("action") == "save_default"
        on.openAs(a, on.ready(edit = true))
        on.settle()
        val s = on.st
        on.openAs(a, s)
        val b = on.taken(s, cell)
        val part = if (a.optString("part") == "cab") 1 else 0
        if (part == 1 && b.secondModel < 0) throw Refused("The block has no cab.")
        val id = if (part == 1) b.secondModel else b.model
        val symbol = model.catalog[id]?.symbol.orEmpty()
        if (symbol.isEmpty()) throw Refused("The app has no name for this model, so it keeps no default for it.")
        val had = symbol in model.blockPrefs.defaults.value
        val said = model.takeSaid()
        try {
            if (save) model.saveDefault(cell, part) else {
                if (!had) throw Refused("${on.name(id)} has no saved default.")
                model.clearDefault(id)
            }
        } finally { model.giveBack(said) }
        if (save != (symbol in model.blockPrefs.defaults.value)) throw Refused("The app did not keep it.")
        return on.done(on.st).put("model", on.name(id)).put(if (save) "default_saved" else "default_cleared", true)
            .also { if (had && save) it.put("note", "It takes the place of the default saved before.") }
    }

    // ---- snapshots

    private fun exists(s: UiState, n: Int) = s.snapshotName(n - 1) != null

    private fun snapshot(a: JSONObject): JSONObject {
        fun number(key: String, s: UiState): Int {
            if (!a.has(key)) throw Refused("\"$key\" is missing.")
            return on.whole(a, key).also { if (!exists(s, it)) throw Refused("This preset has no snapshot $it.") }
        }
        if (a.getString("action") == "color") {
            only(a, "snapshot", "color")
            if (!a.has("color")) throw Refused("\"color\" is missing.")
            val colour = Preset.COLOURS.indexOf(a.getString("color"))
            var n = 0; var before: Int? = null
            val out = on.edit(a, { s ->
                n = number("snapshot", s)
                before = s.snapshotColour(n - 1) ?: throw Refused("This firmware gives an app no way to the colour of snapshot $n.")
                if (before == colour) throw Refused("It has that colour already.")
                model.setSnapshotColour(n - 1, colour)
            }) { s -> s.snapshotColour(n - 1) == colour }
            out.put("snapshot", n).put("color", a.getString("color"))
            Preset.COLOURS.getOrNull(before!!)?.let { out.put("before", it) }
            return out
        }
        if (a.getString("action") == "name") {
            only(a, "snapshot", "name")
            if (!a.has("name")) throw Refused("\"name\" is missing.")
            val name = AssistantStore.plain(a.getString("name"), NAME)
            if (name.isEmpty()) throw Refused("A snapshot's name is 1 to $NAME plain characters.")
            var n = 0; var before = ""
            return on.edit(a, { s -> n = number("snapshot", s); before = s.snapshotName(n - 1).orEmpty(); model.renameSnapshot(n - 1, name) }) { s -> s.snapshotName(n - 1) == name }
                .put("snapshot", n).put("name", name).put("before", before)
                .also { if (name != a.getString("name").trim()) it.put("name_note", "A snapshot takes $NAME plain characters: the name is \"$name\".") }
        }
        only(a, "from", "to")
        var from = 0; var to = 0
        var played = emptyList<Any>()
        /** what plays of the blocks and the ends: what a snapshot keeps */
        fun picture(s: UiState): List<Any> = listOf(s.blocks, s.input, s.output, s.split ?: "", s.merge ?: "")
        fun recall(n: Int) { model.recallSnapshot(n - 1); on.settle(step = false) }
        return on.edit(a, { s ->
            from = number("from", s); to = number("to", s)
            if (from == to) throw Refused("from and to are the same snapshot.")
            if ((from - 1) / 3 != (to - 1) / 3) throw Refused("The unit copies within one bank of three (1-3, 4-6, 7-9).")
            if (s.snapshot != from - 1) recall(from)
            if (on.st.snapshot != from - 1) throw Refused("Snapshot $from did not come.")
            played = picture(on.st)
            model.copySnapshot(); on.settle(step = false)
            recall(to)
            if (on.st.snapshot != to - 1) throw Refused("Snapshot $to did not come: nothing was pasted.")
            model.pasteSnapshot()
        }) { s -> s.snapshot == to - 1 && picture(s) == played }.put("from", from).put("to", to).put("now_playing", to)
    }

    // ---- the two paths

    private fun paths(a: JSONObject): JSONObject {
        val given = listOf("rows", "path_b_out", "split_before", "mixer_before", "copy", "paste").filter { a.has(it) }
        if (given.size != 1) throw Refused("Give one of rows, path_b_out, split_before, mixer_before, copy or paste.")
        return when (val what = given[0]) {
            "rows" -> {
                val rows = ROWS.getValue(a.getString(what))
                on.edit(a, { s ->
                    if (s.rowChoices.isEmpty()) throw Refused("This unit's firmware has only the two rows in parallel.")
                    if (rows == s.rows) throw Refused("The rows run that way already.")
                    if (rows !in s.rowChoices) throw Refused("This unit offers: ${ROWS.filterValues { it in s.rowChoices }.keys.joinToString(", ")}.")
                    model.setRows(rows)
                }) { s -> s.rows == rows }.put("rows", a.getString(what))
            }
            "path_b_out" -> {
                val own = a.getString(what) == "send"
                on.edit(a, { s ->
                    if (s.blocks.none { it.row == 1 }) throw Refused("Path B holds no block: add one (B1 to B8) first.")
                    if (own == s.ownSend) throw Refused("Path B goes there already.")
                    // the screen offers this only where the routing is not one of its own shapes, whose way there is path_b_to
                    if (s.route?.wiring != null || s.rows != Preset.PARALLEL) throw Refused("Use set_routing with path_b_to (send or mixer) for this preset.")
                    model.setOwnSend(own)
                }) { s -> s.ownSend == own }.put("path_b_out", a.getString(what))
            }
            "split_before", "mixer_before" -> {
                val end = if (what == "split_before") HxViewModel.SPLIT else HxViewModel.MERGE
                val position = on.whole(a, what)
                var before = emptyList<Preset.Block>()
                val out = on.edit(a, { s ->
                    if (s.split == null || s.merge == null || s.rows == Preset.SERIAL) throw Refused("This preset has no split or mixer to move: path B holds no block, or the rows run in series.")
                    if (end == HxViewModel.MERGE && s.ownEnds != null) throw Refused("Path B has its own end here: there is no mixer to move.")
                    if (position == (if (end == HxViewModel.SPLIT) s.splitAt.coerceIn(1, 8) else s.mergeAt.coerceIn(1, 9))) throw Refused("It is there already.")
                    val range = junctionRange(s, end)
                    if (position !in range) throw Refused("It can go from ${range.first} to ${range.last} as the blocks are.")
                    before = s.blocks
                    model.setRoutingPosition(end, position)
                }) { s -> (if (end == HxViewModel.SPLIT) s.splitAt else s.mergeAt) == position }
                out.put(what, position).put("split_before", on.st.splitAt).put("mixer_before", on.st.mergeAt)
                val gone = before.filter { b -> on.st.blocks.none { it.cell == b.cell && it.model == b.model } }
                if (gone.isNotEmpty()) out.put("blocks_moved", JSONArray(gone.map { on.place(it.cell) }))
                out
            }
            "copy" -> {
                on.openAs(a, on.ready(edit = true)); on.settle()
                val name = a.getString(what)
                on.openAs(a, on.st)
                model.copyEnd(ENDS.getValue(name))
                if (ENDS.getValue(name) !in model.endClips.value) throw Refused("This preset has no $name to copy.")
                on.done(on.st).put("copied", name).put("kept", JSONArray(ENDS.filterValues { it in model.endClips.value }.keys.toList()))
            }
            else -> {
                val name = a.getString(what)
                var wanted = emptySet<Int>()
                on.edit(a, { s ->
                    val kept = model.endClips.value
                    wanted = model.endsToPaste(s, kept).filter { name == "all" || it == ENDS.getValue(name) }.toSet()
                    if (wanted.isEmpty()) throw Refused(if (kept.isEmpty()) "Nothing was copied: use copy first." else "Nothing kept differs from what this preset has a place for.")
                    model.pasteEnds(wanted)
                }) { s -> model.endsToPaste(s, model.endClips.value).none { it in wanted } }.put("pasted", JSONArray(ENDS.filterValues { it in wanted }.keys.toList()))
            }
        }
    }

    // ---- the unit's volume

    private data class Volume(val level: Float, val controls: Int)

    private fun read(s: Session): Volume {
        val level = (s.global(VOLUME) as? Mp.F32)?.value ?: throw Refused("The unit did not tell its volume. Nothing was done.")
        val own = if (on.st.runs.has(br.app.hxpad.core.Firmware.VOLUME_OFF)) s.global(VOLUME_CONTROLS_CUSTOM)?.long?.toInt() else null
        return Volume(level, own ?: when (s.global(VOLUME_CONTROLS)?.long?.toInt()) { 1 -> 0; 2 -> 1; else -> -1 })
    }

    private fun db(level: Float) = if (level <= 0.001f) "-inf" else String.format(Locale.ROOT, "%.1f", volumeDb(level))

    private fun told(v: Volume) = JSONObject().put("level", (v.level * 100).roundToInt()).put("db", db(v.level)).put("controls", CONTROLS.getOrNull(v.controls) ?: "unknown")

    private fun volume(a: JSONObject): JSONObject {
        on.store.already("set_volume", a)?.let { return it }
        if (!a.has("level") && !a.has("controls")) throw Refused("Give level, controls or both.")
        val level = if (a.has("level")) on.whole(a, "level") / 100f else null
        val controls = if (a.has("controls")) CONTROLS.indexOf(a.getString("controls")) else null
        val s = on.ready(edit = true)
        on.settle()
        if (controls == 2 && !s.writesOwnSettings) throw Refused("This unit takes \"off\" only from its own menu.")
        val app = model.getApplication<Application>()
        val names = listOf(R.string.volume_phones, R.string.volume_main, R.string.volume_off)
        fun name(c: Int) = names.getOrNull(c)?.let { app.getString(it) } ?: "?"
        val now = on.store.onUnit(false) { read(it) }
        val newLevel = level?.takeIf { (it * 100).roundToInt() != (now.level * 100).roundToInt() }
        val newControls = controls?.takeIf { it != now.controls }
        if (newLevel == null && newControls == null) return told(now).put("ok", true).put("changed", false).put("note", "It is like that already: nothing was asked or written.")
        return on.store.plan("set_volume", a, ::read, { before ->
            Ask.Plan(app.getString(R.string.assistant_volume_title), listOfNotNull(
                newLevel?.let { app.getString(R.string.assistant_volume_level, db(before.level), db(it)) },
                newControls?.let { app.getString(R.string.assistant_volume_controls, name(before.controls), name(it)) },
            ), emptyList())
        }) { job, at, before ->
            newLevel?.let { model.setVolume(it) }
            newControls?.let { model.setVolumeControls(it) }
            on.settle()
            val after = on.store.onUnit(false) { read(it) }
            if (newLevel != null && kotlin.math.abs(after.level - newLevel) > 0.005f || newControls != null && after.controls != newControls)
                throw Refused("The unit did not take it all: it now holds ${told(after)}. Tell the person.")
            told(after).put("before", told(before)).put("changed", true)
        }
    }

    companion object {
        private val ACTIONS = listOf("copy", "set_cab", "clear_all", "follow_snapshots", "ignore_snapshots", "use_ir", "save_default", "clear_default")
        private val ROWS = linkedMapOf("series" to Preset.SERIAL, "tail" to Preset.TAIL, "parallel" to Preset.PARALLEL)
        private val ENDS = linkedMapOf("input" to HxViewModel.IN, "split" to HxViewModel.SPLIT, "mixer" to HxViewModel.MERGE, "output" to HxViewModel.OUT)
        private val CONTROLS = listOf("phones", "main", "off")
        /** a looper's cell, which has no on and off of the snapshots' sort */
        private const val LOOPER = 7
        /** the longest name of a snapshot, as the screen takes it */
        private const val NAME = 10
        private const val SLOT_LIST = "dynamicList"
        /** as the view model numbers them */
        private const val VOLUME = 157
        private const val VOLUME_CONTROLS = 156
        private const val VOLUME_CONTROLS_CUSTOM = 244
    }
}
