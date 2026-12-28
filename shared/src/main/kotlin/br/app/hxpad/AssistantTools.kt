package br.app.hxpad

import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * What an AI assistant may ask of the app (Assistant.kt lets it in). Everything goes through the view model's own calls, the
 * ones the screens use, so it shows at once, it is in the app's undo, and the unit is sent nothing it is not sent by a tap.
 *
 * The limits are here, not in the program that asks: edits go to the open preset, named by number so one the person changed
 * meanwhile is not written; another preset is not opened over unsaved edits unless the person answers on the app; a save is
 * asked of the person each time; and there is nothing here for firmware, Global Settings, backups, erasing or moving
 * presets, User IRs or the remote control.
 */
internal class AssistantTools(
    private val model: HxViewModel,
    private val assistant: () -> Assistant,
    private val by: String,
    /** how long an answer on the app's screen is waited for: under the minute an assistant gives a call */
    private val personMs: Long = 40_000,
    /** how long what was asked of the unit is waited for */
    private val unitMs: Long = 20_000,
) {
    private val st get() = model.state.value

    fun call(tool: String, a: JSONObject): JSONObject {
        // one at a time: what one says on the screen is not taken for another's
        if (!turn.tryLock(2, TimeUnit.SECONDS)) throw Refused("HXpad is still doing what was asked before (or is waiting for the person to answer). Try again in a moment.")
        try {
            return when (tool) {
                "status" -> status()
                "list_presets" -> listPresets()
                "get_preset" -> { ready(); settle(); preset() }
                "search_models" -> searchModels(a)
                "get_model" -> getModel(a)
                "open_preset" -> openPreset(a)
                "add_block" -> addBlock(a)
                "replace_block" -> replaceBlock(a)
                "remove_block" -> removeBlock(a)
                "move_block" -> moveBlock(a)
                "set_block_on" -> setBlockOn(a)
                "set_values" -> setValues(a)
                "choose_snapshot" -> chooseSnapshot(a)
                "undo" -> travel(a, back = true)
                "redo" -> travel(a, back = false)
                "save_preset" -> save(a)
                else -> throw Refused("HXpad has no tool named $tool. Update HXpad or hxpad-mcp.")
            }
        } finally { turn.unlock() }
    }

    // ---- the state of things

    private fun status(): JSONObject {
        val s = st
        val o = JSONObject().put("app", "HXpad").put("version", BuildConfig.VERSION_NAME).put("connection", s.link.name)
        if (s.demo) o.put("demo", true).put("note", DEMO_NOTE)
        if (s.link == Link.Connected) {
            o.put("firmware", firmware(s.runs)).put("can_edit", s.runs.known)
                .put("open_preset", JSONObject().put("number", s.preset).put("name", s.name).put("unsaved_edits", s.modified))
            busy(s)?.let { o.put("busy", it) }
        } else o.put("note", "No HX Stomp in this session: the person plugs it in, or taps \"Try without an HX Stomp connected\" to use the demonstration.")
        return o
    }

    private fun firmware(f: Firmware) = (if (f.kind == Firmware.Kind.STOCK) "Line 6" else "HXtra") + " " + f.versionText

    private fun busy(s: UiState): String? = when {
        UnitWork.running.value > 0 || s.working || s.restoring -> "HXpad is at work on the unit (a backup, a restore, a move of presets or an import)"
        s.pendingPreset >= 0 -> "HXpad is asking the person what to do with unsaved edits"
        s.unfinishedMove > 0 -> "a move of presets was cut short and HXpad is asking the person about it"
        else -> null
    }

    /** The session as it is when there is a unit to talk to; another preset on its way is waited for. */
    private fun ready(edit: Boolean = false): UiState {
        val until = System.currentTimeMillis() + unitMs
        while (st.link == Link.Connected && st.target >= 0 && System.currentTimeMillis() < until) Thread.sleep(30)
        val s = st
        if (s.link != Link.Connected) throw Refused("HXpad has no HX Stomp connected right now (${s.link.name}${s.error.let { if (it.isEmpty()) "" else ": $it" }}). " +
            "Ask the person to plug it in, or to try the demonstration.")
        if (s.target >= 0) throw Refused("HXpad is still changing preset. Try again in a moment.")
        if (edit) {
            busy(s)?.let { throw Refused("Nothing was done: $it.") }
            if (!s.runs.known) throw Refused("Nothing was done: this unit runs a firmware HXpad does not know, so it only shows and selects presets.")
        }
        return s
    }

    /** Waits until everything asked of the session is done. */
    private fun settle(step: Boolean = true) {
        val done = CountDownLatch(1)
        if (!model.afterAsked(step) { done.countDown() }) throw Refused("The session with the unit ended.")
        val until = System.currentTimeMillis() + unitMs
        while (!done.await(50, TimeUnit.MILLISECONDS)) {
            if (st.link != Link.Connected) throw Refused("The session with the unit ended. ${st.error}".trim())
            if (System.currentTimeMillis() > until) throw Refused("The unit is taking too long. Check the app's screen, then call get_preset to see what was done.")
        }
    }

    // ---- an edit

    /** The number of the preset the assistant read; another one open means the person, or a footswitch, changed it. */
    private fun openAs(a: JSONObject, s: UiState): Int {
        val number = whole(a, "preset")
        if (number != s.preset) throw Refused("Nothing was done: the open preset is now ${label(s.preset)} \"${s.name}\", not ${label(number)}. Call get_preset and look again.")
        return number
    }

    /**
     * One edit of the open preset: what the person did before stays a step of its own, [what] is asked of the session, and
     * what came of it is checked with [took]. A refusal by the unit comes back in the app's own words, and nothing more is done.
     */
    private fun edit(a: JSONObject, what: (UiState) -> Unit, took: (UiState) -> Boolean): JSONObject {
        openAs(a, ready(edit = true))
        settle()
        val s = st
        val number = openAs(a, s)
        val said = model.takeSaid()
        try {
            what(s)
            settle()
            val now = st
            if (now.message.isNotEmpty()) throw Refused("The unit refused it: ${now.message} (get_preset shows what the preset holds now.)")
            if (now.preset != number) throw Refused("The open preset changed meanwhile. Call get_preset and look again.")
            if (!took(now)) throw Refused(now.notice.ifEmpty { "The unit did not do it. Call get_preset to see what the preset holds." })
            val out = done(now)
            if (now.notice.isNotEmpty()) out.put("warning", now.notice)
            return out
        } finally { model.giveBack(said) }
    }

    private fun done(s: UiState): JSONObject = JSONObject().put("ok", true).put("preset", s.preset).put("unsaved_edits", s.modified)
        .put("dsp_used_percent", percent(s.dsp)).put("can_undo", s.canUndo).also { if (s.demo) it.put("demo", true) }

    private fun cellOf(text: String): Int {
        val m = Regex("([ABab])([1-8])").matchEntire(text.trim()) ?: throw Refused("\"$text\" is no position: use A1 to A8 (the upper path) or B1 to B8 (the lower one).")
        return Preset.cell(if (m.groupValues[1].uppercase() == "A") 0 else 1, m.groupValues[2].toInt() - 1)
    }

    private fun place(cell: Int) = if (cell in 1..8) "A$cell" else if (cell in 11..18) "B${cell - 10}" else when (cell) {
        0 -> "input"; 9 -> "output"; Preset.SPLIT -> "split"; Preset.MERGE -> "mixer"; else -> "cell $cell"
    }

    private fun taken(s: UiState, cell: Int) = s.blocks.firstOrNull { it.cell == cell } ?: throw Refused("There is no block at ${place(cell)}. Call get_preset.")
    private fun free(s: UiState, cell: Int) {
        s.blocks.firstOrNull { it.cell == cell }?.let { throw Refused("${place(cell)} already holds ${name(it.model)}: use replace_block, or choose a free position.") }
    }

    /** A model that may be put in a block, from the app's own list. */
    private fun modelId(a: JSONObject, key: String = "model_id"): Int {
        val id = whole(a, key)
        if (model.catalog.browser.none { shelf -> shelf.second.any { it.first == id } }) throw Refused("There is no model $id in this unit's list. Use search_models.")
        return id
    }

    private fun name(id: Int) = model.catalog.named(id)?.name ?: "model $id"

    private fun addBlock(a: JSONObject): JSONObject {
        val cell = cellOf(a.getString("block"))
        val id = modelId(a)
        val cab = if (a.has("cab_model_id")) modelId(a, "cab_model_id") else -1
        if (cab >= 0) cabFits(id, cab)
        val o = edit(a, { s ->
            free(s, cell)
            if (s.blocks.size >= s.maxBlocks) throw Refused("The preset already holds ${s.blocks.size} blocks, the most it takes.")
            model.setModel(cell, id, s.preset)
            if (cab >= 0) {
                settle(step = false)
                if (st.blocks.any { it.cell == cell }) model.setCab(cell, cab, s.preset)
            }
        }) { s -> s.blocks.any { it.cell == cell && model.catalog.alone(it.model) == id && (cab < 0 || it.secondModel >= 0) } }
        return o.put("block", place(cell)).put("model", name(id))
    }

    /** An amp takes a cab, and a cab a second one of its own kind, as the app's own list offers them. */
    private fun cabFits(of: Int, cab: Int) {
        val family = model.catalog[of]?.category
        val wanted = when (family) { "amp" -> setOf("cab", "cab_ir_interp"); "cab", "cab_ir_interp" -> setOf(family); else -> throw Refused("${name(of)} takes no cab: only amps and cabs do.") }
        if (model.catalog[cab]?.category !in wanted) throw Refused("${name(cab)} is not a cab that goes with ${name(of)}. Search the categories ${wanted.joinToString(" or ")}.")
    }

    private fun replaceBlock(a: JSONObject): JSONObject {
        val cell = cellOf(a.getString("block"))
        val id = modelId(a)
        return edit(a, { s -> taken(s, cell); model.setModel(cell, id, s.preset) }) { s -> s.blocks.any { it.cell == cell && model.catalog.alone(it.model) == id } }
            .put("block", place(cell)).put("model", name(id))
    }

    private fun removeBlock(a: JSONObject): JSONObject {
        val cell = cellOf(a.getString("block"))
        return edit(a, { s -> taken(s, cell); model.remove(cell) }) { s -> s.blocks.none { it.cell == cell } }.put("removed", place(cell))
    }

    private fun moveBlock(a: JSONObject): JSONObject {
        val from = cellOf(a.getString("from")); val to = cellOf(a.getString("to"))
        var moved = 0
        return edit(a, { s -> moved = taken(s, from).model; free(s, to); model.drop(from, to) }) { s -> s.blocks.any { it.cell == to && it.model == moved } }
            .put("from", place(from)).put("to", place(to))
    }

    private fun setBlockOn(a: JSONObject): JSONObject {
        val cell = cellOf(a.getString("block"))
        val on = a.getBoolean("on")
        return edit(a, { s -> taken(s, cell); model.setOn(cell, on) }) { s -> s.blocks.any { it.cell == cell && it.on == on } }.put("block", place(cell)).put("on", on)
    }

    private class Change(val index: Int, val knob: Catalog.Knob, val value: Mp)

    private fun setValues(a: JSONObject): JSONObject {
        val where = a.getString("block").trim()
        val cab = a.optString("part") == "cab"
        if (a.has("part") && a.getString("part") !in listOf("cab", "block")) throw Refused("part is \"block\" or \"cab\".")
        val wanted = a.getJSONObject("values")
        if (wanted.length() == 0 || wanted.length() > 32) throw Refused("Give 1 to 32 values.")
        val end = mapOf("input" to HxViewModel.IN, "output" to HxViewModel.OUT, "split" to HxViewModel.SPLIT, "mixer" to HxViewModel.MERGE)[where.lowercase(Locale.ROOT)]
        val cell = if (end != null) HxViewModel.endCell(end) else cellOf(where)
        if (cab && end != null) throw Refused("Only a block has a cab.")

        fun knobsAndValues(s: UiState): Pair<List<Catalog.Knob>, List<Mp>> {
            if (!cab) return valuesAt(s, model.catalog, cell) ?: throw Refused("There is nothing at ${place(cell)} in this preset.")
            val b = taken(s, cell)
            if (b.secondModel < 0) throw Refused("The block at ${place(cell)} has no cab of its own.")
            return model.catalog.knobs(b.secondModel, b.kind, b.second, true) to b.second
        }
        val changes = mutableListOf<Change>()
        return edit(a, { s ->
            if (end == null) taken(s, cell)
            val (knobs, values) = knobsAndValues(s)
            // all are looked at before any is sent: one that does not fit changes nothing
            for (key in wanted.keys()) {
                val i = indexOf(knobs.take(values.size), key, place(cell))
                if (changes.any { it.index == i }) throw Refused("\"${knobs[i].name}\" is given twice.")
                changes += Change(i, knobs[i], typed(knobs[i], values[i], wanted.get(key)))
            }
            for (c in changes) when {
                end != null -> model.setEndValue(end, c.index, c.value, s.preset)
                cab -> model.setSecondValue(cell, c.index, c.value, s.preset)
                else -> model.setValue(cell, c.index, c.value, s.preset)
            }
        }) { s -> knobsAndValues(s).second.let { now -> changes.all { now.getOrNull(it.index) == it.value } } }.let { out ->
            val now = knobsAndValues(st).second
            out.put("block", place(cell)).put("set", JSONArray(changes.map { c -> param(c.knob, c.index, now.getOrElse(c.index) { c.value }) }))
        }
    }

    private fun indexOf(knobs: List<Catalog.Knob>, key: String, at: String): Int {
        val open = knobs.indices.filter { !knobs[it].hidden && !knobs[it].unknown }
        Regex("#(\\d{1,3})").matchEntire(key)?.let { m -> return (m.groupValues[1].toInt() - 1).takeIf { it in open } ?: throw Refused("There is no knob $key at $at.") }
        val named = open.filter { knobs[it].name.equals(key.trim(), ignoreCase = true) }
        if (named.size == 1) return named[0]
        if (named.size > 1) throw Refused("More than one knob at $at is called \"$key\": use ${named.joinToString(" or ") { "#${it + 1}" }}.")
        throw Refused("$at has no knob \"$key\". It has: ${open.joinToString(", ") { knobs[it].name }}.")
    }

    /** What was asked, as the unit keeps that value; [given] is a number as a player types it, a choice's name, or on/off. */
    private fun typed(k: Catalog.Knob, current: Mp, given: Any): Mp {
        val choice = (given as? String)?.let { g -> k.labels.entries.firstOrNull { it.value.equals(g.trim(), ignoreCase = true) }?.key }
        fun options() = k.labels.values.joinToString(", ")
        return when (current) {
            is Mp.Bool -> Mp.Bool(given as? Boolean ?: choice?.let { it != 0 } ?: throw Refused("\"${k.name}\" is on or off: give true or false" + if (k.labels.isEmpty()) "." else " (${options()})."))
            is Mp.Int -> {
                val v = choice?.toLong() ?: (given as? Number)?.toDouble()?.takeIf { it == Math.floor(it) }?.toLong()
                    ?: throw Refused("\"${k.name}\" takes " + if (k.labels.isEmpty()) "a whole number." else "one of: ${options()}.")
                if (v < k.min.toLong() || v > k.max.toLong()) throw Refused("\"${k.name}\" goes from ${k.min.toLong()} to ${k.max.toLong()}.")
                current.copy(value = v)
            }
            is Mp.F32 -> {
                if (choice != null) return Mp.F32(choice.toFloat())
                val x = (given as? Number)?.toFloat()?.takeIf { !it.isNaN() && !it.isInfinite() } ?: throw Refused("\"${k.name}\" takes a number.")
                val lo = Units.toTyped(k, k.min).toFloat(); val hi = Units.toTyped(k, k.max).toFloat()
                val slack = 0.011f
                if (x < lo - slack || x > hi + slack) throw Refused("\"${k.name}\" goes from ${number(lo)} to ${number(hi)} ${Units.typedUnit(k)}".trim() + ".")
                Mp.F32(Units.fromTyped(k, x))
            }
            else -> throw Refused("\"${k.name}\" cannot be set.")
        }
    }

    private fun chooseSnapshot(a: JSONObject): JSONObject {
        val n = whole(a, "snapshot")
        return edit(a, { s ->
            val count = if (s.thirdBank != null) 9 else if (s.secondBank != null) 6 else s.snapshots.size
            if (n !in 1..count) throw Refused("This preset has snapshots 1 to $count.")
            model.recallSnapshot(n - 1)
        }) { s -> s.snapshot == n - 1 }.put("snapshot", n)
    }

    private fun travel(a: JSONObject, back: Boolean): JSONObject {
        var before: List<Any> = emptyList()
        return edit(a, { s ->
            if (!(if (back) s.canUndo else s.canRedo)) throw Refused(if (back) "There is nothing to undo in this preset." else "There is nothing to redo.")
            before = picture(s)
            if (back) model.undo() else model.redo()
        }) { s -> picture(s) != before }.put(if (back) "undone" else "redone", true)
    }

    private fun picture(s: UiState): List<Any> = listOf(s.blocks, s.controllers, s.switches, s.commands, s.input, s.output, s.inputSource, s.rows, s.snapshots, s.canUndo, s.canRedo,
        s.split ?: "", s.merge ?: "", s.splitAt, s.mergeAt, s.ownSend)

    // ---- presets

    private fun listPresets(): JSONObject {
        val s = ready()
        return JSONObject().put("open", s.preset).put("presets", JSONArray(s.names.mapIndexed { n, name -> JSONObject().put("number", n).put("label", label(n)).put("name", name) }))
            .also { if (s.demo) it.put("demo", true).put("note", DEMO_NOTE) }
    }

    private fun openPreset(a: JSONObject): JSONObject {
        var s = ready()
        busy(s)?.let { throw Refused("Nothing was done: $it.") }
        val n = whole(a, "number")
        if (n !in s.names.indices) throw Refused("The presets are numbered 0 to ${s.names.lastIndex}.")
        settle()
        s = st
        // the preset already open is not loaded again: that would drop its edits
        if (n == s.preset) return done(s).put("note", "That preset is already open.")
        val asks = s.modified
        val said = model.takeSaid()
        try {
            model.changePreset(n)
            val until = System.currentTimeMillis() + if (asks) personMs else unitMs
            var asked = false
            while (true) {
                val now = st
                if (now.link != Link.Connected) throw Refused("The session with the unit ended.")
                if (now.message.isNotEmpty()) throw Refused("The unit refused it: ${now.message}")
                if (now.pendingPreset >= 0) { if (!asked) assistant().attention(); asked = true }
                else if (now.target < 0) {
                    settle()
                    val after = st
                    if (after.preset == n && after.target < 0) return done(after).put("name", after.name)
                        .also { if (asked) it.put("note", "The preset had unsaved edits; the person answered on the app.") }
                    if (after.pendingPreset < 0 && after.target < 0) throw Refused(if (asked) "The person chose to stay: ${label(after.preset)} is still open, with its edits." else "The preset did not open. ${after.notice}".trim())
                }
                if (System.currentTimeMillis() > until) {
                    // the question is withdrawn: nothing is opened after the assistant was told it was not
                    model.answerPending(null)
                    throw Refused(if (asked) "Not opened: the open preset has unsaved edits, and only the person can say on the app's screen whether to save or drop them. They did not answer. Nothing changed."
                        else "The preset is taking too long to open. Call status to see which is open.")
                }
                Thread.sleep(30)
            }
        } finally { model.giveBack(said) }
    }

    private fun save(a: JSONObject): JSONObject {
        openAs(a, ready(edit = true))
        settle()
        val s = st
        val number = openAs(a, s)
        val name = if (a.has("name")) a.getString("name").trim() else s.name
        if (a.has("name") && (name.isEmpty() || name.length > 16 || name.any { it.code !in 32..126 })) throw Refused("A preset's name is 1 to 16 plain characters (no accents).")
        if (!assistant().ask(Ask.Save(by, number, s.name, name), personMs))
            throw Refused("Not saved: the person did not allow it on the app's screen. The edits are still there, unsaved. Do not ask again unless the person wants you to.")
        openAs(a, ready(edit = true))
        val said = model.takeSaid()
        try {
            model.save(number, name, number)
            settle()
            val now = st
            if (now.message.isNotEmpty()) throw Refused("The unit refused the save: ${now.message}")
            if (now.notice.isNotEmpty() || now.preset != number || now.names.getOrNull(number) != name) throw Refused("Not saved. ${now.notice}".trim())
            return done(now).put("saved", true).put("name", now.name)
        } finally { model.giveBack(said) }
    }

    // ---- what a preset holds

    private fun preset(): JSONObject {
        val s = st
        val catalog = model.catalog
        val o = JSONObject()
        if (s.demo) o.put("demo", true).put("note", DEMO_NOTE)
        o.put("preset", JSONObject().put("number", s.preset).put("label", label(s.preset)).put("name", s.name).put("unsaved_edits", s.modified))
        val count = if (s.thirdBank != null) 9 else if (s.secondBank != null) 6 else s.snapshots.size
        o.put("snapshot", JSONObject().put("current", s.snapshot + 1).put("list", JSONArray((0 until count).map { JSONObject().put("number", it + 1).put("name", s.snapshotName(it).orEmpty()) })))
        o.put("dsp", JSONObject().put("used_percent", percent(s.dsp)).put("limit_percent", percent(s.runs.dspLimit)))
        o.put("max_blocks", s.maxBlocks).put("can_edit", s.runs.known).put("can_undo", s.canUndo).put("can_redo", s.canRedo)
        fun block(b: Preset.Block): JSONObject {
            val m = catalog.named(b.model)
            val j = JSONObject().put("block", place(b.cell)).put("model_id", b.model).put("name", m?.name ?: "model ${b.model}").put("category", m?.category.orEmpty()).put("on", b.on)
            if (!s.runs.known) return j
            if (b.cell in s.apart) j.put("snapshots_leave_on_off_alone", true)
            j.put("values", params(catalog.knobs(b.model, b.kind, b.values), b.values))
            if (b.secondModel >= 0) j.put("cab", JSONObject().put("model_id", b.secondModel).put("name", name(b.secondModel))
                .put("values", params(catalog.knobs(b.secondModel, b.kind, b.second, true), b.second)))
            return j
        }
        fun path(row: Int) = JSONArray(s.blocks.filter { it.row == row }.sortedBy { it.column }.map(::block))
        o.put("path_a", path(0)).put("path_b", path(1))
        fun part(cell: Int) = valuesAt(s, catalog, cell)?.let { (knobs, values) -> params(knobs, values) } ?: JSONArray()
        val routing = JSONObject().put("input_from", Preset.INPUTS[s.inputSource.coerceAtLeast(1)] ?: "#${s.inputSource}")
            .put("rows", when (s.rows) { Preset.SERIAL -> "series"; Preset.TAIL -> "tail"; else -> "parallel" })
        if (s.blocks.any { it.row == 1 }) {
            routing.put("path_b_leaves_before_a", s.splitAt).put("path_b_comes_back_before_a", s.mergeAt).put("path_b_out_by_send", s.ownSend)
            s.split?.let { routing.put("split", JSONObject().put("type", name(it.model)).put("values", part(Preset.SPLIT))) }
            s.merge?.let { routing.put("mixer", JSONObject().put("values", part(Preset.MERGE))) }
        }
        o.put("routing", routing)
        o.put("input", JSONObject().put("values", part(0))).put("output", JSONObject().put("values", part(9)))
        control(o, s)
        return o
    }

    private fun params(knobs: List<Catalog.Knob>, values: List<Mp>) = JSONArray(values.indices.mapNotNull { i ->
        val k = knobs.getOrNull(i)
        if (k == null) JSONObject().put("name", "#${i + 1}").put("shown", raw(values[i])).put("read_only", true)
        else if (k.hidden) null
        else if (k.unknown) JSONObject().put("name", "#${i + 1}").put("shown", raw(values[i])).put("read_only", true)
        else param(k, i, values[i])
    })

    /** One knob: what the unit's screen writes, and what set_values takes. */
    private fun param(k: Catalog.Knob, i: Int, v: Mp): JSONObject {
        val j = JSONObject().put("name", k.name).put("knob", "#${i + 1}")
        val lo = k.min; val hi = k.max
        when (v) {
            is Mp.Bool -> j.put("shown", k.label(if (v.value) 1 else 0) ?: if (v.value) "On" else "Off").put("value", v.value)
            is Mp.Int -> {
                j.put("shown", k.label(v.value) ?: v.value.toString()).put("value", v.value)
                if (k.labels.isEmpty()) j.put("min", lo.toLong()).put("max", hi.toLong()) else j.put("options", JSONArray(k.labels.toSortedMap().values.toList()))
            }
            is Mp.F32 -> {
                if (k.labels.isNotEmpty()) j.put("shown", k.label(v.value.toLong()) ?: v.value.toString()).put("value", v.value.toDouble()).put("options", JSONArray(k.labels.toSortedMap().values.toList()))
                else {
                    j.put("shown", Units.read(k, v.value).toString()).put("value", number(Units.toTyped(k, v.value).toFloat()))
                        .put("min", number(Units.toTyped(k, lo).toFloat())).put("max", number(Units.toTyped(k, hi).toFloat()))
                    Units.typedUnit(k).takeIf { it.isNotEmpty() }?.let { j.put("unit", it) }
                    // a knob that rests in the middle is typed from -100 to 100: which side is which
                    if (Units.toTyped(k, lo) == "-100") j.put("sides", "-100 = ${Units.read(k, lo).unit}, 100 = ${Units.read(k, hi).unit}")
                }
            }
            else -> j.put("shown", raw(v)).put("read_only", true)
        }
        // a value that picks a User IR slot, an int in an IR block and a float in a NAM's, counts from 1; the unit's list from 0
        if (k.display == "dynamicList") ((v as? Mp.Int)?.value ?: (v as? Mp.F32)?.value?.toLong())?.let { n -> model.state.value.irs.firstOrNull { it.slot + 1L == n } }?.let { j.put("ir", it.name) }
        return j
    }

    /** What the footswitches, the pedals, MIDI and the snapshots do in this preset. */
    private fun control(o: JSONObject, s: UiState) {
        val refs = blockRefs(s, model.catalog)
        fun moved(list: List<Moved>) = JSONArray(list.map { m -> JSONObject().put("block", place(m.cell)).put("value", m.name).put("from", m.from).put("to", m.to) })
        fun command(slot: Int): JSONObject? = s.commands.getOrNull(slot)?.takeIf { it.type != 0 }?.let {
            JSONObject().put("command", Commands.name(it.type)).put("numbers", JSONArray(it.values))
        }
        val feet = JSONArray()
        for (k in 1..5) {
            val mine = s.switches.filter { it.switch == k - 1 }
            val blocks = mine.filter { it.kind == 1 }.map { place(it.cell) }
            val values = refs.by(k)
            val cmd = command(k + 5)
            val label = mine.filter { it.custom.isNotBlank() }.minByOrNull { it.place }?.custom?.trim().orEmpty()
            if (blocks.isEmpty() && values.isEmpty() && cmd == null && label.isEmpty()) continue
            val j = JSONObject().put("footswitch", "FS$k")
            if (label.isNotEmpty()) j.put("label", label)
            if (blocks.isNotEmpty()) j.put("turns_on_and_off", JSONArray(blocks))
            if (values.isNotEmpty()) j.put("changes", moved(values))
            cmd?.let { j.put("sends", it) }
            feet.put(j)
        }
        o.put("footswitches", feet)
        val pedals = JSONArray()
        for (k in 1..2) {
            val toggles = s.controllers.filter { it.bypass && it.source == k }.map { place(it.cell) }
            val values = refs.byPedal(k)
            val cmd = command(10 + k)
            if (toggles.isEmpty() && values.isEmpty() && cmd == null) continue
            val j = JSONObject().put("pedal", "EXP$k")
            if (toggles.isNotEmpty()) j.put("turns_on_and_off", JSONArray(toggles))
            if (values.isNotEmpty()) j.put("sweeps", moved(values))
            cmd?.let { j.put("sends", it) }
            pedals.put(j)
        }
        o.put("expression_pedals", pedals)
        val midi = s.controllers.filter { it.source == Preset.MIDI_CC }
        o.put("midi_cc", JSONArray(midi.map { it.number }.distinct().map { cc ->
            JSONObject().put("cc", cc).put("turns_on_and_off", JSONArray(midi.filter { it.bypass && it.number == cc }.map { place(it.cell) }))
                .put("changes", moved(refs.moved.filter { it.source == Preset.MIDI_CC && it.number == cc }))
        }))
        o.put("changed_by_snapshots", JSONArray(s.controllers.filter { !it.bypass && it.source == SNAPSHOTS }.map { c ->
            val knob = if (c.part == 1) s.blocks.firstOrNull { it.cell == c.cell }?.let { model.catalog[it.secondModel]?.knobs?.getOrNull(c.param) } else valuesAt(s, model.catalog, c.cell)?.first?.getOrNull(c.param)
            JSONObject().put("block", place(c.cell)).put("value", knob?.name ?: "#${c.param + 1}")
        }))
        val instant = (0..5).mapNotNull(::command)
        if (instant.isNotEmpty()) o.put("sent_when_the_preset_loads", JSONArray(instant))
    }

    // ---- the models

    private fun searchModels(a: JSONObject): JSONObject {
        ready()
        val query = a.optString("query").trim().lowercase(Locale.ROOT)
        val category = a.optString("category").trim().lowercase(Locale.ROOT)
        val limit = a.optInt("limit", 50).coerceIn(1, 500)
        val shelves = model.catalog.browser
        if (category.isNotEmpty() && shelves.none { it.first == category }) throw Refused("The categories are: ${shelves.joinToString(", ") { it.first }}.")
        val words = query.split(' ').filter { it.isNotEmpty() }
        val found = shelves.filter { category.isEmpty() || it.first == category }.flatMap { (shelf, list) ->
            list.filter { (_, m) -> words.all { it in "${m.name} $shelf".lowercase(Locale.ROOT) } }.map { (id, m) ->
                JSONObject().put("model_id", id).put("name", m.name).put("category", shelf).put("dsp_percent", percent(m.cost)) }
        }
        return JSONObject().put("categories", JSONArray(shelves.map { it.first })).put("found", found.size).put("models", JSONArray(found.take(limit)))
    }

    private fun getModel(a: JSONObject): JSONObject {
        ready()
        val id = modelId(a)
        val m = model.catalog[id]!!
        return JSONObject().put("model_id", id).put("name", m.name).put("category", Catalog.shelf(m)).put("dsp_percent", percent(m.cost))
            .put("knobs", JSONArray(m.knobs.mapIndexedNotNull { i, k ->
                if (k.hidden) null else param(k, i, when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) })
            }))
            .put("note", "shown and value here are the model's defaults")
    }

    // ----

    private fun whole(a: JSONObject, key: String): Int {
        val v = a.opt(key) as? Number ?: throw Refused("\"$key\" is missing: give a whole number.")
        if (v.toDouble() != Math.floor(v.toDouble()) || v.toDouble() !in 0.0..1e9) throw Refused("\"$key\" is a whole number.")
        return v.toInt()
    }

    private fun label(n: Int) = "%03d".format(n)
    private fun percent(hundredths: Int) = Math.round(hundredths / 10.0) / 10.0
    /** as typed, without the noise a float carries into JSON */
    private fun number(x: Float): Double = String.format(Locale.ROOT, "%.3f", x).toDouble()
    private fun raw(v: Mp): String = when (v) { is Mp.Bool -> v.value.toString(); is Mp.Int -> v.value.toString(); is Mp.F32 -> Units.plain(v.value); else -> "?" }

    companion object {
        /** one for every program that was let in */
        private val turn = ReentrantLock()
        private const val SNAPSHOTS = 9
        const val DEMO_NOTE = "This is HXpad's demonstration, a made-up unit: there is no HX Stomp, nothing makes sound, and changes are lost when it is left."
    }
}
