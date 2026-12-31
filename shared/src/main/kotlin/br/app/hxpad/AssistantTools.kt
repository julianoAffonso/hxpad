package br.app.hxpad

import br.app.hxpad.core.Blocked
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.JackIn
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Parting
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Shape
import br.app.hxpad.core.ToB
import br.app.hxpad.core.Wiring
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
 * meanwhile is not written; unsaved edits are kept by HXpad before another preset is opened; what is
 * written into the unit's storage, moved or erased in it is asked of the person in the conversation, one question for a whole request,
 * where it goes included ([AssistantStore]); so is each change of a setting of the whole unit, one the app's own screen offers
 * ([AssistantSettings]); a file goes out without a question, always a new one ([AssistantOut]); and there is nothing here for
 * installing firmware, restoring a whole backup, the remote control or what an assistant itself is allowed.
 */
internal class AssistantTools(
    private val model: HxViewModel,
    private val assistant: () -> Assistant,
    private val by: String,
    /** how long a call waits for what it started, before job_status: under the minute an assistant gives a call */
    private val personMs: Long = 40_000,
    /** how long what was asked of the unit is waited for */
    private val unitMs: Long = 20_000,
    /** how long a question waits for the answer from the conversation ([Job]) */
    private val askMs: Long = 15 * 60_000,
    /** the program itself, for two may give the same name */
    private val who: String = by,
    /** the unit on this device's cable is being edited from another one (a phone's remote control): said instead of "none connected" */
    private val elsewhere: () -> Boolean = { false },
) {
    internal val st get() = model.state.value
    internal val store = AssistantStore(model, assistant, who, personMs, askMs, unitMs)
    private val settings = AssistantSettings(model, store, assistant)
    private val tones = AssistantTones(model, assistant, by)
    private val files = AssistantFiles(model, store, assistant, askMs)

    fun call(tool: String, a: JSONObject): JSONObject {
        // what follows a job is asked while it waits for the person, not after
        if (tool == "job_status") return store.status(a)
        if (tool == "job_cancel") return store.cancel(a)
        if (tool == "answer_question") return store.answer(a)
        // what there is to ask for does not depend on the unit, nor wait for it
        if (tool == "tools") return told()
        // what the person let in when this was asked: ended or turned off while it waits for its turn, it is not done
        val let = assistant().let()
        // one at a time: what one says on the screen is not taken for another's
        if (!turn.tryLock(2, TimeUnit.SECONDS)) throw Refused("HXpad is still doing what was asked before (or is waiting for the person to answer). Try again in a moment.")
        val away = elsewhere()
        try {
            if (assistant().let() != let) throw Refused(ENDED)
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
                "list_irs" -> { ready(); store.listIrs() }
                "find_empty_slots" -> { ready(); store.findEmptySlots(if (a.has("limit")) whole(a, "limit").coerceIn(1, 20) else 5) }
                "set_routing" -> setRouting(a)
                "set_snapshot_values" -> setSnapshotValues(a)
                "rename_snapshot" -> renameSnapshot(a)
                "search_tones" -> { ready(); tones.search(a) }
                "tone3000_sign_in" -> tones.signIn(unitMs)
                "get_tone" -> { ready(); tones.tone(a) }
                "import_tone" -> importTone(a)
                "list_local_tones" -> files.list(a)
                "import_file" -> importFile(a)
                "get_footswitch_holds" -> { ready(); settle(); settings.footswitchHolds() }
                "set_footswitch_hold" -> ofTheUnit(tool, a, settings::setHold)
                "measure_start", "measure_status", "measure_stop" -> measureTool(model, assistant(), by, tool, a, who)
                // everything else is in the app's own book
                else -> { val t = byName[tool] ?: throw Refused("HXpad has no tool named $tool. Update HXpad or hxpad-mcp."); t.takes.check(a); t.run(a) }
            }
        } catch (e: Refused) {
            // taken by another device while this was under way: what of it reached the unit is not known here
            if (!away && elsewhere()) throw Refused(TAKEN) else throw e
        } finally { turn.unlock() }
    }

    /** What is told to the assistant by the app itself ([Tool]), each part of the app in a file of its own. */
    internal val book: List<Tool> by lazy {
        val stored = AssistantStored(this, model)
        val out = AssistantOut(this, model, files, assistant)
        AssistantPlaying(this, model).tools + AssistantShaping(this, model).tools + stored.tools +
            out.tools + AssistantKept(this, model, stored, out, assistant).tools + AssistantUnit(this, model, settings, assistant).tools +
            AssistantReference(model, assistant, who).tools + AssistantOwn(model, assistant, who).tools
    }
    private val byName by lazy { book.associateBy { it.name }.also { check(it.size == book.size) { "two tools of one name" } } }
    private fun told() = JSONObject().put("tools", JSONArray(book.map { it.told() }))

    // ---- the state of things

    private fun status(): JSONObject {
        val s = st
        val o = JSONObject().put("app", "HXpad").put("version", BuildConfig.VERSION_NAME).put("connection", s.link.name)
        if (s.demo) o.put("demo", true).put("note", DEMO_NOTE)
        if (s.link == Link.Connected) {
            o.put("firmware", firmware(s.runs)).put("can_edit", s.runs.known)
                .put("open_preset", JSONObject().put("number", s.preset).put("name", s.name).put("unsaved_edits", s.modified))
                .put("limits", JSONObject().put("dsp_percent", percent(s.runs.dspLimit)).put("max_blocks", s.maxBlocks).put("max_amps", MAX_AMPS)
                    .put("user_ir_slots", HxViewModel.IR_SLOTS).put("nam_blocks_per_preset", if (s.runs.nam) maxOf(s.runs.namSlots, 1) else 0))
                .put("tone3000", JSONObject().put("available", model.tone3000.available).put("signed_in", model.tone3000.signedIn))
            o.put("asked_for_a_tone", AssistantReference.ASK_FIRST)
            busy(s)?.let { o.put("busy", it) }
        } else if (elsewhere()) o.put("note", ELSEWHERE)
        else o.put("note", "No HX Stomp in this session: the person plugs it in, or taps \"Try without an HX Stomp connected\" to use the demonstration.")
        return o
    }

    private fun firmware(f: Firmware) = (if (f.kind == Firmware.Kind.STOCK) "Line 6" else "HXtra") + " " + f.versionText

    internal fun busy(s: UiState): String? = when {
        model.equalizer.running -> "HXpad is matching the presets' volumes: nothing else is changed meanwhile"
        model.measure.running -> "HXpad is measuring the sound (measure_status): nothing else is changed meanwhile"
        UnitWork.running.value > 0 || s.working || s.restoring -> "HXpad is at work on the unit (a backup, a restore, a move of presets or an import)"
        s.pendingPreset >= 0 -> "HXpad is asking the person what to do with unsaved edits"
        s.unfinishedMove > 0 -> "a move of presets was cut short and HXpad is asking the person about it"
        else -> null
    }

    /** The session as it is when there is a unit to talk to; another preset on its way is waited for. */
    internal fun ready(edit: Boolean = false): UiState {
        val until = System.currentTimeMillis() + unitMs
        while (st.link == Link.Connected && st.target >= 0 && System.currentTimeMillis() < until) Thread.sleep(30)
        val s = st
        if (s.link != Link.Connected && elsewhere()) throw Refused(ELSEWHERE)
        if (s.link != Link.Connected) throw Refused("HXpad has no HX Stomp connected right now (${s.link.name}${s.error.let { if (it.isEmpty()) "" else ": $it" }}). " +
            "Ask the person to plug it in, or to try the demonstration.")
        if (s.target >= 0) throw Refused("HXpad is still changing preset. Try again in a moment.")
        if (edit) {
            busy(s)?.let { throw Refused("Nothing was done: $it.") }
            // what the person was asked about stays as it was until they have answered
            assistant().running?.let { throw Refused("Nothing was done: HXpad is still ${it.doing} (see job_status, or job_cancel).") }
            if (!s.runs.known) throw Refused("Nothing was done: this unit runs a firmware HXpad does not know, so it only shows and selects presets.")
        }
        return s
    }

    /** Waits until everything asked of the session is done. */
    internal fun settle(step: Boolean = true) {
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
    internal fun openAs(a: JSONObject, s: UiState): Int {
        val number = whole(a, "preset")
        if (number != s.preset) throw Refused("Nothing was done: the open preset is now ${label(s.preset)} \"${s.name}\", not ${label(number)}. Call get_preset and look again.")
        return number
    }

    /**
     * One edit of the open preset: what the person did before stays a step of its own, [what] is asked of the session, and
     * what came of it is checked with [took]. A refusal by the unit comes back in the app's own words, and nothing more is done.
     */
    internal fun edit(a: JSONObject, what: (UiState) -> Unit, took: (UiState) -> Boolean): JSONObject {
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

    internal fun done(s: UiState): JSONObject = JSONObject().put("ok", true).put("preset", s.preset).put("unsaved_edits", s.modified)
        .put("dsp_used_percent", percent(s.dsp)).put("can_undo", s.canUndo).also { if (s.demo) it.put("demo", true) }

    internal fun cellOf(text: String): Int {
        val m = Regex("([ABab])([1-8])").matchEntire(text.trim()) ?: throw Refused("\"$text\" is no position: use A1 to A8 (the upper path) or B1 to B8 (the lower one).")
        return Preset.cell(if (m.groupValues[1].uppercase() == "A") 0 else 1, m.groupValues[2].toInt() - 1)
    }

    internal fun place(cell: Int) = AssistantStore.place(cell)

    internal fun taken(s: UiState, cell: Int) = s.blocks.firstOrNull { it.cell == cell } ?: throw Refused("There is no block at ${place(cell)}. Call get_preset.")
    internal fun free(s: UiState, cell: Int) {
        s.blocks.firstOrNull { it.cell == cell }?.let { throw Refused("${place(cell)} already holds ${name(it.model)}: use replace_block, or choose a free position.") }
    }

    /** A model that may be put in a block, from the app's own list. */
    internal fun modelId(a: JSONObject, key: String = "model_id"): Int {
        val id = whole(a, key)
        if (model.catalog.browser.none { shelf -> shelf.second.any { it.first == id } }) throw Refused("There is no model $id in this unit's list. Use search_models.")
        return id
    }

    internal fun name(id: Int) = model.catalog.named(id)?.name ?: "model $id"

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
    internal fun cabFits(of: Int, cab: Int) {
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

    internal fun indexOf(knobs: List<Catalog.Knob>, key: String, at: String): Int {
        val open = knobs.indices.filter { !knobs[it].hidden && !knobs[it].unknown }
        Regex("#(\\d{1,3})").matchEntire(key)?.let { m -> return (m.groupValues[1].toInt() - 1).takeIf { it in open } ?: throw Refused("There is no knob $key at $at.") }
        val named = open.filter { knobs[it].name.equals(key.trim(), ignoreCase = true) }
        if (named.size == 1) return named[0]
        if (named.size > 1) throw Refused("More than one knob at $at is called \"$key\": use ${named.joinToString(" or ") { "#${it + 1}" }}.")
        throw Refused("$at has no knob \"$key\". It has: ${open.joinToString(", ") { knobs[it].name }}.")
    }

    /** What was asked, as the unit keeps that value; [given] is a number as a player types it, a choice's name, or on/off. */
    internal fun typed(k: Catalog.Knob, current: Mp, given: Any): Mp {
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

    internal fun picture(s: UiState): List<Any> = listOf(s.blocks, s.controllers, s.switches, s.commands, s.input, s.output, s.inputSource, s.rows, s.snapshots, s.canUndo, s.canRedo,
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
        assistant().running?.let { throw Refused("Nothing was done: HXpad is still ${it.doing} (see job_status, or job_cancel).") }
        val n = whole(a, "number")
        if (n !in s.names.indices) throw Refused("The presets are numbered 0 to ${s.names.lastIndex}.")
        settle()
        s = st
        // the preset already open is not loaded again: that would drop its edits
        if (n == s.preset) return done(s).put("note", "That preset is already open.")
        // edits not saved are not lost and nobody is stopped for them: they are kept in a file, and the assistant says so
        val kept = store.keepEdits(a.optBoolean("drop_edits"))
        val said = model.takeSaid()
        try {
            model.selectKept(n)
            val until = System.currentTimeMillis() + unitMs
            while (true) {
                val now = st
                if (now.link != Link.Connected) throw Refused("The session with the unit ended.")
                if (now.message.isNotEmpty()) throw Refused("The unit refused it: ${now.message}")
                if (now.target < 0) {
                    settle()
                    val after = st
                    if (after.preset == n && after.target < 0) return done(after).put("name", after.name).also { o ->
                        if (kept != null) o.put("unsaved_edits_kept", JSONObject().put("copy", kept.name).put("restore", AssistantStore.RESTORE))
                            .put("note", "The preset left had edits not saved: tell the person HXpad keeps them, and that you can put them back.")
                    }
                    if (after.target < 0) throw Refused("The preset did not open. ${after.notice}".trim())
                }
                if (System.currentTimeMillis() > until) throw Refused("The preset is taking too long to open. Call status to see which is open.")
                Thread.sleep(30)
            }
        } finally { model.giveBack(said) }
    }

    private fun save(a: JSONObject): JSONObject {
        // the same save asked again while it waits is the same one, not refused for the question under way
        store.already("save", a)?.let { return it }
        openAs(a, ready(edit = true))
        settle()
        val s = st
        val number = openAs(a, s)
        return store.save(a, number, s.name)
    }

    /** A change of settings of the whole unit; the same one asked again while it waits is the same one. */
    internal fun ofTheUnit(tool: String, a: JSONObject, what: (JSONObject, AssistantStore.At) -> JSONObject): JSONObject {
        store.already(tool, a)?.let { return it }
        ready(edit = true)
        settle()
        return what(a, store.now())
    }

    private fun importTone(a: JSONObject): JSONObject {
        store.already("import", a)?.let { return it }
        openAs(a, ready(edit = true))
        settle()
        val s = st
        val number = openAs(a, s)
        tones.signedIn()
        return store.importTone(a, number, cellOf(a.getString("block")), model.tone3000)
    }

    private fun importFile(given: JSONObject): JSONObject {
        // the same file changed since is another import, not one done already
        if (given.optString("path").isBlank()) throw Refused("\"path\" is missing: ask the person, here, for the file's whole path.")
        val file = files.local(given.getString("path"))
        val a = JSONObject(given.toString()).put("stamp", file.stamp)
        store.already("import", a)?.let { return it }
        openAs(a, ready(edit = true))
        settle()
        val s = st
        val number = openAs(a, s)
        return store.importFile(a, number, cellOf(a.getString("block")), file)
    }

    // ---- the routing and the snapshots

    private fun setRouting(a: JSONObject): JSONObject {
        val given = listOf("shape", "split", "input", "path_b_to").filter { a.has(it) }
        if (given.size != 1) throw Refused("Give one of shape, split, input or path_b_to: each is one step.")
        val what = given[0]
        val word = a.getString(what).trim().lowercase(Locale.ROOT)
        fun <T> from(map: Map<String, T>) = map[word] ?: throw Refused("$what is one of: ${map.keys.joinToString(", ")}.")
        fun route(s: UiState): Wiring {
            if (s.rows != Preset.PARALLEL) throw Refused("The rows of this preset run one after the other: change that on the app first.")
            return s.route?.wiring ?: throw Refused("This preset's routing is one HXpad does not rearrange. The person can change it on the app.")
        }
        fun wired(s: UiState, to: Wiring) {
            s.route?.blocked(to)?.let { throw Refused("That cannot be done as the preset is: ${blockedWords(it)}.") }
            model.setWiring(to)
        }
        fun needsB(s: UiState) { if (s.blocks.none { it.row == 1 }) throw Refused("Path B holds no block: add one (B1 to B8) first.") }
        var wanted: Wiring? = null
        return when (what) {
            "shape" -> {
                val shape = from(mapOf("one" to Shape.ONE, "joined" to Shape.JOINED, "two_outputs" to Shape.TWO_OUT, "two_inputs" to Shape.TWO_IN, "apart" to Shape.APART))
                edit(a, { s ->
                    needsB(s)
                    if (shape == Shape.ONE) throw Refused("One path: remove or move the blocks of path B.")
                    val now = route(s)
                    if (now.shape == shape) throw Refused("It is like that already.")
                    wanted = now.shaped(shape) ?: throw Refused("That shape cannot be made from this routing.")
                    wired(s, wanted!!)
                }) { s -> s.route?.wiring?.shape == shape }
            }
            "path_b_to" -> {
                val to = from(mapOf("mixer" to ToB.MIXER, "main_left" to ToB.MAIN_LEFT, "main_right" to ToB.MAIN_RIGHT, "send" to ToB.SEND_BOTH))
                edit(a, { s ->
                    needsB(s)
                    wanted = route(s).going(to) ?: throw Refused("Path B cannot go there from this routing.")
                    if (wanted == s.route?.wiring) throw Refused("It goes there already.")
                    wired(s, wanted!!)
                }) { s -> s.route?.wiring == wanted }
            }
            "input" -> {
                val jack = from(mapOf("main" to JackIn.MAIN, "return" to JackIn.RETURN, "usb" to JackIn.USB))
                edit(a, { s ->
                    if (s.inputSource == jack.source) throw Refused("The input comes from there already.")
                    val now = s.route?.wiring
                    if (now != null && s.rows == Preset.PARALLEL) wired(s, now.inBy(false, jack)) else model.setInputSource(jack.source)
                }) { s -> s.inputSource == jack.source }
            }
            else -> {
                // the split's own models, by the numbers the catalogs give them (Routing.kt's Parting)
                val to = from(mapOf("y" to Parting.SIDES, "a_b" to Parting.AB, "crossover" to Parting.CROSSOVER, "dynamic" to Parting.DYNAMIC))
                edit(a, { s ->
                    needsB(s)
                    if (model.catalog[to.model] == null) throw Refused("This unit's list has no such split.")
                    if (s.split?.model == to.model) throw Refused("The split is that already.")
                    model.setSplitModel(to.model)
                }) { s -> s.split?.model == to.model }
            }
        }.put(what, word)
    }

    private fun blockedWords(why: Blocked) = when (why) {
        Blocked.NO_B -> "path B has no block"
        Blocked.SAME_INPUT -> "both paths listen to one pair of jacks: only a Return can be path B's own"
        Blocked.AFTER_MIXER -> "path A has blocks after the mixer that would take path B's sound too"
        Blocked.BEFORE_SPLIT -> "path A has blocks before the split that would take path B's sound too"
        Blocked.SEND_TAKEN -> "the other path goes out by the Send already"
        Blocked.NOT_OURS -> "a Return, a Send or a Pan there was set by hand: the person changes it in the chain"
        Blocked.NOT_MEASURED -> "the Main and the Send at once are not offered"
        Blocked.JACK_USED -> "another block has that Return jack"
        Blocked.SEND_USED -> "another block has that Send jack"
        Blocked.A_ON_RETURN -> "path A listens to the Return jacks"
        Blocked.NO_ROOM -> "there is no free position in the path"
        Blocked.FULL -> "the preset holds as many blocks as it takes"
        Blocked.NO_DSP -> "there is no DSP left for the block it needs"
    }

    private fun renameSnapshot(a: JSONObject): JSONObject {
        val n = whole(a, "snapshot")
        val asked = a.getString("name")
        val name = AssistantStore.plain(asked, SNAPSHOT_NAME)
        if (name.isEmpty()) throw Refused("A snapshot's name is 1 to $SNAPSHOT_NAME plain characters.")
        return edit(a, { s ->
            if (s.snapshotName(n - 1) == null) throw Refused("This preset has no snapshot $n.")
            model.renameSnapshot(n - 1, name)
        }) { s -> s.snapshotName(n - 1) == name }.put("snapshot", n).put("name", name)
            .also { if (name != asked.trim()) it.put("name_note", "A snapshot takes $SNAPSHOT_NAME plain characters: \"$asked\" became \"$name\".") }
    }

    private fun setSnapshotValues(a: JSONObject): JSONObject {
        val cell = cellOf(a.getString("block"))
        val wanted = a.getJSONObject("values")
        if (wanted.length() == 0) throw Refused("Give the value of each snapshot, e.g. {\"1\": 4, \"2\": 7}.")
        val set = HashMap<Int, Mp>()
        var index = -1
        var knob: Catalog.Knob? = null
        return edit(a, { s ->
            taken(s, cell)
            val (knobs, values) = valuesAt(s, model.catalog, cell) ?: throw Refused("There is nothing at ${place(cell)}.")
            index = indexOf(knobs.take(values.size), a.getString("knob"), place(cell))
            val k = knobs[index].also { knob = it }
            val had = s.controllers.firstOrNull { it.cell == cell && it.param == index && it.part == 0 && !it.bypass }
            if (had != null && had.source != Preset.SNAPSHOT_SOURCE) throw Refused("\"${k.name}\" is moved by a footswitch, a pedal or MIDI: take that away first (set_controller, source none).")
            for (key in wanted.keys()) {
                val n = key.toIntOrNull()?.takeIf { it in 1..s.snapshots.size } ?: throw Refused("The snapshots are 1 to ${s.snapshots.size}.")
                set[n - 1] = typed(k, values[index], wanted.get(key))
            }
            val (min, max) = ends(k, values[index])
            model.setSnapshotValues(cell, index, set, min, max)
        }) { s -> s.controllers.any { it.cell == cell && it.param == index && it.source == Preset.SNAPSHOT_SOURCE } &&
            set[s.snapshot]?.let { v -> s.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index) == v } != false }
            .put("block", place(cell)).put("knob", knob?.name.orEmpty()).put("snapshots", JSONArray(set.keys.sorted().map { it + 1 }))
    }

    /** The whole run of a knob, which is what a snapshot's value moves in. */
    internal fun ends(k: Catalog.Knob, current: Mp): Pair<Mp, Mp> = when (current) {
        is Mp.Bool -> Mp.Bool(false) to Mp.Bool(true)
        is Mp.Int -> current.copy(value = k.min.toLong()) to current.copy(value = k.max.toLong())
        else -> Mp.F32(k.min) to Mp.F32(k.max)
    }

    // ---- what a preset holds

    private fun preset(): JSONObject {
        val s = st
        val catalog = model.catalog
        val o = JSONObject()
        if (s.demo) o.put("demo", true).put("note", DEMO_NOTE)
        o.put("preset", JSONObject().put("number", s.preset).put("label", label(s.preset)).put("name", s.name).put("unsaved_edits", s.modified))
        val count = if (s.thirdBank != null) 9 else if (s.secondBank != null) 6 else s.snapshots.size
        o.put("snapshot", JSONObject().put("current", s.snapshot + 1).put("list", JSONArray((0 until count).map { n -> JSONObject().put("number", n + 1).put("name", s.snapshotName(n).orEmpty())
            .also { j -> s.snapshotColour(n)?.let { c -> Preset.COLOURS.getOrNull(c)?.let { j.put("color", it) } } } })))
        o.put("dsp", JSONObject().put("used_percent", percent(s.dsp)).put("limit_percent", percent(s.runs.dspLimit)))
        o.put("max_blocks", s.maxBlocks).put("can_edit", s.runs.known).put("can_undo", s.canUndo).put("can_redo", s.canRedo)
        fun block(b: Preset.Block): JSONObject {
            val m = catalog.named(b.model)
            val j = JSONObject().put("block", place(b.cell)).put("model_id", b.model).put("name", m?.name ?: "model ${b.model}").put("category", m?.category.orEmpty()).put("on", b.on)
            if (!s.runs.known) return j
            if (b.cell in s.apart) j.put("snapshots_leave_on_off_alone", true)
            val defaults = model.blockPrefs.defaults.value
            if (catalog[b.model]?.symbol in defaults) j.put("model_has_saved_default", true)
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
        if (s.rowChoices.isNotEmpty()) routing.put("rows_offered", JSONArray(s.rowChoices.map { when (it) { Preset.SERIAL -> "series"; Preset.TAIL -> "tail"; else -> "parallel" } }))
        o.put("routing", routing)
        if (s.volume >= 0f) o.put("unit_volume", JSONObject().put("level", Math.round(s.volume * 100)).put("controls", listOf("phones", "main", "off").getOrElse(s.volumeControls) { "unknown" }))
        model.endClips.value.keys.takeIf { it.isNotEmpty() }?.let { kept -> o.put("copied_ends", JSONArray(kept.sorted().map { listOf("input", "output", "split", "mixer")[it - 1] })) }
        if (s.commandClip.size > 1) o.put("command_center_copied", true)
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
    internal fun param(k: Catalog.Knob, i: Int, v: Mp): JSONObject {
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
            JSONObject().put("slot", AssistantPlaying.SLOTS[slot]).put("command", Commands.name(it.type)).put("values", AssistantPlaying.values(it))
        }
        val holds = Holds(model.settingDefs, s)
        val feet = JSONArray()
        for (k in 1..5) {
            val mine = s.switches.filter { it.switch == k - 1 }
            val blocks = mine.filter { it.kind == 1 }.map { place(it.cell) }
            val values = refs.by(k)
            val cmd = command(k + 5)
            val label = mine.filter { it.custom.isNotBlank() }.minByOrNull { it.place }?.custom?.trim().orEmpty()
            val colour = mine.minByOrNull { it.place }?.colour ?: 0
            if (blocks.isEmpty() && values.isEmpty() && cmd == null && label.isEmpty()) continue
            val j = JSONObject().put("footswitch", "FS$k")
            if (label.isNotEmpty()) j.put("label", label)
            if (colour != 0) Preset.COLOURS.getOrNull(colour)?.let { j.put("color", it) }
            mine.filter { it.kind == 1 && it.momentary }.map { place(it.cell) }.takeIf { it.isNotEmpty() }?.let { j.put("momentary", JSONArray(it)) }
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
            JSONObject().put("cc", cc).also { j -> holds.heldBy(cc)?.let { j.put("by_holding", "FS$it") } }.put("turns_on_and_off", JSONArray(midi.filter { it.bypass && it.number == cc }.map { place(it.cell) }))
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
        val gear = gear()
        val found = shelves.filter { category.isEmpty() || it.first == category }.flatMap { (shelf, list) ->
            list.filter { (_, m) -> words.all { it in "${m.name} $shelf ${gear.of(m.symbol).orEmpty()}".lowercase(Locale.ROOT) } }.map { (id, m) ->
                about(JSONObject().put("model_id", id).put("name", m.name).put("category", shelf).put("dsp_percent", percent(m.cost)), m, gear) }
        }
        return JSONObject().put("categories", JSONArray(shelves.map { it.first })).put("found", found.size).put("models", JSONArray(found.take(limit)))
    }

    private fun getModel(a: JSONObject): JSONObject {
        ready()
        val id = modelId(a)
        val m = model.catalog[id]!!
        return about(JSONObject().put("model_id", id).put("name", m.name).put("category", Catalog.shelf(m)).put("dsp_percent", percent(m.cost)), m, gear())
            .put("knobs", JSONArray(m.knobs.mapIndexedNotNull { i, k ->
                if (k.hidden) null else param(k, i, when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) })
            }))
            .put("note", "shown and value here are the model's defaults")
    }

    private fun gear() = gears ?: Gear.load(model.getApplication()).also { gears = it }

    /** The gear a model is said to be based on, and whether it is mono or stereo, as far as the lists say. */
    private fun about(o: JSONObject, m: Catalog.Model, gear: Gear): JSONObject {
        o.put("gear", gear.of(m.symbol) ?: Gear.UNKNOWN)
        // an effect's subcategory says it; an IR block and others by their symbol; what says neither is left unsaid
        val channels = when { m.sub == "mono" || m.sub == "stereo" -> m.sub; "Mono" in m.symbol -> "mono"; "Stereo" in m.symbol -> "stereo"; else -> null }
        channels?.let { o.put("channels", it) }
        return o
    }

    // ----

    internal fun whole(a: JSONObject, key: String) = AssistantStore.whole(a, key)

    internal fun label(n: Int) = AssistantStore.label(n)
    internal fun percent(hundredths: Int) = Math.round(hundredths / 10.0) / 10.0
    /** as typed, without the noise a float carries into JSON */
    internal fun number(x: Float): Double = String.format(Locale.ROOT, "%.3f", x).toDouble()
    private fun raw(v: Mp): String = when (v) { is Mp.Bool -> v.value.toString(); is Mp.Int -> v.value.toString(); is Mp.F32 -> Units.plain(v.value); else -> "?" }

    companion object {
        const val ENDED = "Nothing was done: the person ended this connection, or turned the assistant off, while this waited its turn."
        const val ELSEWHERE = "Nothing was done: the HX Stomp is being edited from another device, through HXpad's remote control. " +
            "Tell the person to turn on Claude on that device, or to take the HX Stomp back on this one."
        const val TAKEN = "Another device took the HX Stomp, through HXpad's remote control, while this was under way: it may have been done or not. " +
            "Do not repeat it here. Tell the person to turn on Claude on that device, or to take the HX Stomp back on this one, and then look with get_preset."
        /** one for every program that was let in */
        private val turn = ReentrantLock()
        private const val SNAPSHOTS = Preset.SNAPSHOT_SOURCE
        private const val SNAPSHOT_NAME = 10
        /** the amps a preset of the unit takes */
        private const val MAX_AMPS = 2
        /** the same for every session: it is the app's own file */
        @Volatile private var gears: Gear? = null
        const val DEMO_NOTE = "This is HXpad's demonstration, a made-up unit: there is no HX Stomp, nothing makes sound, and changes are lost when it is left."
    }
}
