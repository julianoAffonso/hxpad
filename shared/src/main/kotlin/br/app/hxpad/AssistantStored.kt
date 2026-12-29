package br.app.hxpad

import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import br.app.hxpad.core.Wav
import br.app.hxpad.core.secondBank
import br.app.hxpad.core.thirdBank
import br.app.hxpad.platform.Application
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * What an assistant may read and rearrange of what is stored in the unit: the presets in their positions and the User IRs in
 * their slots. A whole request is one question ([AssistantStore.plan]) that writes down every step and what is lost by it.
 * The steps are all looked at before it is asked, what they replace or erase is kept in files before the first write, each
 * is done by the view model's own call that a tap makes, and read back before the next: the first that is not as it should
 * be ends it, and the answer says what was done and what was not.
 */
internal class AssistantStored(private val on: AssistantTools, private val model: HxViewModel) {
    private val store get() = on.store
    private val app: Application get() = model.getApplication()
    private fun say(id: Int, vararg args: Any) = app.getString(id, *args)

    val tools = listOf(
        Tool("read_preset", "Read a stored preset", "What a preset position of the unit holds, without opening it: blocks and their values, snapshot names, footswitches, " +
            "what is assigned and commands. It is what is stored: edits not saved in the open preset are not in it.",
            Tool.Kind.READ, Takes().whole("number", 0..999, "The preset position, as list_presets gives it.")) { a -> read(on.whole(a, "number")) },
        Tool("arrange_presets", "Rename, copy, move, swap or delete stored presets", "Changes what is stored in the unit's preset positions, up to $MOST steps in one call, done in order: " +
            "rename (preset, name), copy (preset over to), move (preset to to; the ones between shift by one), swap (preset and to), delete (preset). Numbers in a step are the " +
            "positions as the steps before it leave them. It returns one question for the person, for the whole list (answer_question); give every step of one request in one call. What is replaced or erased " +
            "is kept in files first. Undo does not bring it back, edits not saved in the open preset are lost (except by rename), and anything that calls a preset by number does not follow it.",
            Tool.Kind.LOSES, Takes().each("steps", MOST, Takes().one("op", listOf("rename", "copy", "move", "swap", "delete"), "What to do.")
                .whole("preset", 0..999, "The position acted on.").whole("to", 0..999, "For copy, move and swap: the other position.", must = false)
                .text("name", 64, "For rename: the new name, ${AssistantStore.PRESET_NAME} plain characters.", must = false), "The steps, in order.")) { a -> once("arrange_presets", a, ::presets) },
        Tool("arrange_irs", "Rename, copy, move or delete User IRs", "Changes the unit's User IR slots (1 to ${HxViewModel.IR_SLOTS}; NAM captures use them too), up to $MOST steps in one call, done in order: " +
            "rename (slot, name), copy (slot over to), move (slot to to), delete (slot). It returns one question for the person, for the whole list (answer_question). Presets use an IR by its slot number and do not " +
            "follow it, and HXpad does not know which presets use a slot. What is replaced or erased is kept as .wav files first. Undo does not bring it back.",
            Tool.Kind.LOSES, Takes().each("steps", MOST, Takes().one("op", listOf("rename", "copy", "move", "delete"), "What to do.")
                .whole("slot", 1..HxViewModel.IR_SLOTS, "The slot acted on, as list_irs gives it.").whole("to", 1..HxViewModel.IR_SLOTS, "For copy and move: the other slot.", must = false)
                .text("name", 64, "For rename: the new name, ${HxViewModel.IR_NAME_MAX} plain characters.", must = false), "The steps, in order.")) { a -> once("arrange_irs", a, ::irs) },
    )

    /** The same request asked again while it waits is the same one; a new one waits for what else is under way. */
    private fun once(tool: String, a: JSONObject, what: (JSONObject) -> JSONObject): JSONObject {
        store.already(tool, a)?.let { return it }
        on.ready(edit = true)
        on.settle()
        return what(a)
    }

    // ---- one preset, read

    private fun read(number: Int): JSONObject {
        on.ready()
        val (names, doc, open) = store.onUnit(false) { s ->
            val names = s.presetNames()
            if (number !in names.indices) throw Refused("The presets are numbered 0 to ${names.lastIndex}.")
            Triple(names, spot(s, number, names), s.current().preset)
        }
        val p = doc.preset ?: throw Refused("Position ${on.label(number)} could not be read" + if (doc.none) ": the unit gave no preset for it." else ".")
        val runs = on.st.runs
        val o = JSONObject().put("number", number).put("label", on.label(number)).put("name", names[number]).put("open", number == open)
            .put("empty", free(names[number], p))
        if (on.st.demo) o.put("demo", true)
        if (number == open && on.st.modified) o.put("note", "This is what is stored: the open preset has edits not saved (get_preset shows them).")
        runs.lacking(p).takeIf { it.isNotEmpty() }?.let { o.put("blocks_this_firmware_lacks", JSONArray(it.map { b -> b.name })) }
        if (p.secondBank != null || p.thirdBank != null) o.put("has_snapshots_from_4_up", true)
        o.put("snapshots", JSONArray(p.snapshots.mapIndexed { i, x -> JSONObject().put("number", i + 1).put("name", if (x.named) x.name else "") }))
        fun values(model_: Int, kind: Int, values: List<Mp>, second: Boolean): JSONArray {
            val knobs = model.catalog.knobs(model_, kind, values, second)
            return JSONArray(values.indices.mapNotNull { i -> knobs.getOrNull(i)?.takeIf { !it.hidden && !it.unknown }?.let { on.param(it, i, values[i]) } })
        }
        o.put("blocks", JSONArray(p.blocks.sortedBy { it.cell }.map { b ->
            val j = JSONObject().put("block", on.place(b.cell)).put("model_id", b.model).put("name", on.name(b.model)).put("on", b.on)
            if (!runs.known) return@map j
            j.put("values", values(b.model, b.kind, b.values, false))
            if (b.secondModel >= 0) j.put("cab", JSONObject().put("model_id", b.secondModel).put("name", on.name(b.secondModel)).put("values", values(b.secondModel, b.kind, b.second, true)))
            j
        }))
        o.put("footswitches", JSONArray(p.switches.sortedBy { it.switch }.map { w ->
            JSONObject().put("footswitch", "FS${w.switch + 1}").also { j -> if (w.custom.isNotBlank()) j.put("label", w.custom.trim()); if (w.kind == 1) j.put("block", on.place(w.cell)) }
        }))
        o.put("assigned", JSONArray(p.controllers.map { c ->
            val knob = p.blocks.firstOrNull { it.cell == c.cell }?.let { b -> if (c.part == 1) model.catalog[b.secondModel]?.knobs?.getOrNull(c.param) else model.catalog.knobs(b.model, b.kind, b.values).getOrNull(c.param) }
            JSONObject().put("block", on.place(c.cell)).put("source", when {
                c.source == Preset.SNAPSHOT_SOURCE -> "snapshots"; c.source == Preset.MIDI_CC -> "MIDI CC ${c.number}"; c.source in 1..2 -> "EXP${c.source}"; else -> "source ${c.source}" })
                .put("changes", if (c.bypass) "on/off" else knob?.name ?: "#${c.param + 1}")
        }))
        o.put("commands", JSONArray(p.commands.filter { it.type != 0 }.map { JSONObject().put("slot", it.slot).put("command", Commands.name(it.type)).put("numbers", JSONArray(it.values)) }))
        return o
    }

    private fun free(name: String, p: Preset) = store.nothing(p) && (name.isBlank() || name.trim() == HxbRestore.NEW)

    /** What is waited for is the session's own work, which a long move of presets makes minutes. */
    private fun waitForUnit() {
        val done = CountDownLatch(1)
        if (!model.afterAsked(true) { done.countDown() }) throw Refused("The session with the unit ended.")
        val until = System.currentTimeMillis() + LONGEST_MS
        while (!done.await(50, TimeUnit.MILLISECONDS)) {
            if (on.st.link != Link.Connected) throw Refused("The session with the unit ended.")
            if (System.currentTimeMillis() > until) throw Refused("The unit is taking too long. Check the app's screen.")
        }
    }

    /** What the screen said of the step just done, taken off it. */
    private fun said() = model.takeSaid().let { (message, notice) -> "$message $notice".trim() }

    /** Does [steps] one after another; the first that fails ends it, and what was and was not done is told. */
    private fun <T> run(steps: List<T>, told: (T) -> String, copies: List<String>, /** what is put back after a stop, and told */ stopped: () -> String = { "" }, work: (T) -> Unit) {
        for ((i, step) in steps.withIndex()) {
            try { work(step) } catch (e: Exception) {
                if (e !is Refused && e !is ProtocolException) throw e
                fun list(l: List<T>) = l.joinToString("; ") { told(it) }
                throw Refused("Stopped at step ${i + 1} of ${steps.size} (${told(step)}): ${e.message?.trimEnd('.')}. " +
                    "Done: ${if (i == 0) "none" else list(steps.take(i))}. Not done: ${list(steps.drop(i + 1)).ifEmpty { "none" }}; the step that stopped may be half done: look at it." + stopped() +
                    if (copies.isEmpty()) "" else " What was there before is kept in ${copies.joinToString { "replaced/$it" }}.")
            }
        }
    }

    // ---- presets

    private class Step(val op: String, val at: Int, val to: Int, val name: String, val asked: String)

    private fun steps(a: JSONObject, key: String, range: IntRange, nameMax: Int, offset: Int): List<Step> = a.getJSONArray("steps").let { list ->
        List(list.length()) { i ->
            val o = list.getJSONObject(i)
            val op = o.getString("op")
            val n = i + 1
            val at = AssistantStore.whole(o, key)
            val two = op in listOf("copy", "move", "swap")
            if (two != o.has("to")) throw Refused(if (two) "Step $n: $op needs \"to\". Nothing was done." else "Step $n: $op takes no \"to\". Nothing was done.")
            if ((op == "rename") != o.has("name")) throw Refused(if (op == "rename") "Step $n: rename needs \"name\". Nothing was done." else "Step $n: $op takes no \"name\". Nothing was done.")
            val to = if (two) AssistantStore.whole(o, "to") else at
            if (at !in range || to !in range) throw Refused("Step $n: the numbers go from ${range.first} to ${range.last}. Nothing was done.")
            if (two && to == at) throw Refused("Step $n: \"to\" is the same place. Nothing was done.")
            val asked = o.optString("name")
            val name = AssistantStore.plain(asked, nameMax)
            if (op == "rename" && name.isEmpty()) throw Refused("Step $n: a name is 1 to $nameMax plain characters. Nothing was done.")
            Step(op, at - offset, to - offset, name, asked)
        }
    }

    /** A position as it was read. With no document there is a reason: the unit gave [none] for it, or did not let it be read. */
    private class Spot(val name: String, val doc: ByteArray?, val none: Boolean = false) {
        val preset: Preset? = doc?.let { runCatching { Preset.decode(it) }.getOrNull() }
        fun same(o: Spot) = name == o.name && doc.contentEquals(o.doc)
    }
    private fun spot(s: Session, n: Int, names: List<String>): Spot = try { s.stored(n).let { Spot(names[n], it, none = it == null) } }
        catch (e: ProtocolException) { if (store.lost(e)) throw e; Spot(names[n], null) }
        catch (e: RefusedException) { Spot(names[n], null) }

    /** What the question is about, as read from the unit: the positions any step changes, and the edit buffer that would be dropped. */
    private class Presets(val spots: Map<Int, Spot>, val open: Int, val openName: String, /** its unsaved edits; null: none to lose */ val buffer: ByteArray?,
                          /** positions with snapshots this firmware does not keep */ val short: Set<Int>) {
        override fun equals(other: Any?) = other is Presets && open == other.open && spots.keys == other.spots.keys && spots.all { (n, x) -> x.same(other.spots.getValue(n)) } &&
            buffer.contentEquals(other.buffer)
        override fun hashCode() = open
    }

    private fun touched(x: Step): Set<Int> = if (x.op == "move") Reorder.plan(x.at, x.to, false).keys else setOf(x.at, x.to)

    /** A position while the steps are gone through ahead: its name, and whose content it has (the position it was read at; -1: an empty one). */
    private class Sim(val name: String, val of: Int)

    private class Looked(val lost: List<Int>, val carried: Set<Int>, val end: Map<Int, Sim>)

    /** All the steps gone through over what was read, before anything is asked. */
    private fun ahead(steps: List<Step>, read: Presets): Looked {
        val now = read.spots.mapValues { (n, x) -> Sim(x.name, n) }.toMutableMap()
        fun held(n: Int) = now.getValue(n)
        fun isFree(x: Sim) = x.of < 0 || read.spots.getValue(x.of).let { s -> s.preset?.let { free(x.name, it) } == true }
        val carried = HashSet<Int>()
        for ((i, x) in steps.withIndex()) {
            val n = i + 1
            fun readable(p: Int) { val x = read.spots[held(p).of] ?: return
                if (x.preset == null) throw Refused("Step $n: position ${on.label(p)} could not be read" + (if (x.none) " (the unit gave no preset for it)" else "") +
                    ", so it counts as taken and is not written over. Nothing was done.") }
            when (x.op) {
                "rename" -> now[x.at] = Sim(x.name, held(x.at).of)
                "delete" -> {
                    readable(x.at)
                    if (isFree(held(x.at))) throw Refused("Step $n: position ${on.label(x.at)} is empty already. Nothing was done.")
                    now[x.at] = Sim(HxbRestore.NEW, -1)
                }
                "copy" -> {
                    readable(x.at); readable(x.to)
                    val from = held(x.at)
                    if (isFree(from)) throw Refused("Step $n: position ${on.label(x.at)} is empty: to empty another, use delete. Nothing was done.")
                    carried += from.of
                    now[x.to] = from
                }
                else -> {
                    val plan = Reorder.plan(x.at, x.to, x.op == "swap")
                    plan.keys.forEach(::readable)
                    val was = plan.values.associateWith(::held)
                    for ((to, from) in plan) { val s = was.getValue(from); if (!isFree(s)) carried += s.of; now[to] = s }
                }
            }
        }
        val there = now.values.map { it.of }.toSet()
        val lost = read.spots.keys.sorted().filter { n -> n !in there && read.spots.getValue(n).let { s -> s.preset?.let { !free(s.name, it) } == true } }
        return Looked(lost, carried, now)
    }

    private fun presets(a: JSONObject): JSONObject {
        val count = on.st.names.size
        val steps = steps(a, "preset", 0 until count, AssistantStore.PRESET_NAME, 0)
        val touched = steps.flatMap(::touched).toSortedSet()
        val loads = steps.any { it.op != "rename" }

        fun shown(s: Session): Presets {
            val names = s.presetNames()
            if (touched.last() >= names.size) throw Refused("The presets are numbered 0 to ${names.lastIndex}.")
            val spots = touched.associateWith { spot(s, it, names) }
            val open = s.current().preset
            val buffer = if (loads) store.edits(s) else null
            return Presets(spots, open, names[open], buffer, spots.filterValues { x -> x.preset?.let { Backup.lacks(s, it) } == true }.keys)
        }

        fun label(n: Int, name: String) = "${on.label(n)} “${AssistantStore.told(name, 40)}”"

        /** the position as it is when step [upTo] comes */
        fun names(read: Presets, upTo: Int): Map<Int, String> = if (upTo == 0) read.spots.mapValues { it.value.name } else ahead(steps.take(upTo), read).end.mapValues { it.value.name }

        fun ask(read: Presets): Ask.Plan {
            val looked = ahead(steps, read)
            val runs = on.st.runs
            fun lacking(n: Int) = read.spots.getValue(n).preset?.let { runs.lacking(it) }.orEmpty()
            looked.carried.filter { it >= 0 && lacking(it).isNotEmpty() }.firstOrNull()?.let { n ->
                throw Refused("Position ${on.label(n)} holds ${lacking(n).joinToString { it.name }}, which this unit's firmware does not have: moving or copying it would lose that. Nothing was done.")
            }
            val lines = steps.mapIndexed { i, x ->
                val now = names(read, i)
                val one = label(x.at, now.getValue(x.at))
                when (x.op) {
                    "rename" -> say(R.string.assistant_stored_rename, one, x.name)
                    "delete" -> say(R.string.assistant_stored_delete, one)
                    "copy" -> say(R.string.assistant_stored_copy, one, label(x.to, now.getValue(x.to)))
                    "swap" -> say(R.string.assistant_stored_swap, one, label(x.to, now.getValue(x.to)))
                    else -> say(R.string.assistant_stored_move, one, on.label(x.to))
                }
            }
            val loses = ArrayList<String>()
            for (n in looked.lost) {
                val p = read.spots.getValue(n).preset!!
                val holds = store.blocks(p).joinToString().ifEmpty { say(R.string.assistant_no_blocks) } +
                    store.commands(p).let { if (it == 0) "" else ". " + say(R.string.assistant_commands, it) }
                loses += say(R.string.assistant_stored_lost, label(n, read.spots.getValue(n).name), holds)
                lacking(n).takeIf { it.isNotEmpty() }?.let { l -> loses += say(R.string.assistant_stored_lost_lacking, label(n, read.spots.getValue(n).name), l.joinToString { it.name }) }
            }
            for (n in read.short.sorted()) if (n in looked.carried) loses += say(R.string.assistant_stored_lost_snapshots, label(n, read.spots.getValue(n).name))
            if (read.buffer != null) loses += say(R.string.assistant_stored_lost_edits, label(read.open, read.openName))
            val copies = loses.isNotEmpty() || steps.any { it.op != "rename" }
            return Ask.Plan(say(R.string.assistant_stored_presets_title), lines, loses, copies)
        }

        fun told(x: Step) = when (x.op) { "rename" -> "rename ${on.label(x.at)} to \"${x.name}\""; "delete" -> "delete ${on.label(x.at)}"; else -> "${x.op} ${on.label(x.at)} to ${on.label(x.to)}" }

        return store.plan("arrange_presets", a, ::shown, ::ask) { _, at, read ->
            val looked = ahead(steps, read)
            // before the first write: all that has something and will hold something else, and the edits that will be dropped
            val copies = ArrayList<String>()
            for ((n, x) in read.spots) {
                val p = x.preset ?: continue
                val end = looked.end.getValue(n)
                if (end.of != n && !free(x.name, p)) copies += store.keep("preset-${on.label(n)}-${store.safe(x.name)}", "hxp", x.doc!!).name
            }
            read.buffer?.let { copies += store.keep("edits-${on.label(read.open)}-${store.safe(read.openName)}", "hxp", it).name }
            val spots = HashMap(read.spots)
            /** the position whose content each one holds now, to find the open preset again */
            val of = read.spots.keys.associateWith { it }.toMutableMap()

            fun session() { if (!model.sameSession(at.visit) || on.st.link != Link.Connected) throw Refused("The session with the unit ended.") }
            fun now(positions: Collection<Int>): Map<Int, Spot> { session(); return store.onUnit(false) { s -> val names = s.presetNames(); positions.associateWith { spot(s, it, names) } } }

            /** whether a step may have loaded another preset */
            var loaded = false
            /** where the preset that was open is now, by the steps done */
            fun back() = if (of[read.open] == read.open || read.open !in of) read.open else of.entries.firstOrNull { it.value == read.open }?.key ?: read.open
            fun reopen() { if (on.st.preset != back()) { model.selectPreset(back()); waitForUnit() } }
            fun afterStop(): String {
                if (!loads) return ""
                if (!model.sameSession(at.visit) || on.st.link != Link.Connected) return " The session ended: which preset is open is not known."
                if (loaded && on.st.unfinishedMove == 0) runCatching { reopen(); said() }
                return " Open now: ${on.label(on.st.preset)} \"${on.st.name}\"."
            }

            run(steps, ::told, copies, ::afterStop) { x ->
                val places = touched(x)
                if (now(places).any { (n, s) -> !s.same(spots.getValue(n)) }) throw Refused("what is stored there changed meanwhile, so it was not written")
                if (on.st.unfinishedMove > 0 || on.st.working || on.st.restoring) throw Refused("HXpad is at work on the unit")
                /** what each position it changes is to hold: a name and a document (null: an empty preset) */
                val wanted: Map<Int, Pair<String, ByteArray?>> = when (x.op) {
                    "rename" -> mapOf(x.at to (x.name to spots.getValue(x.at).doc))
                    "delete" -> mapOf(x.at to (HxbRestore.NEW to null))
                    "copy" -> mapOf(x.to to spots.getValue(x.at).let { it.name to it.doc })
                    else -> Reorder.plan(x.at, x.to, x.op == "swap").mapValues { (_, from) -> spots.getValue(from).let { it.name.trim() to it.doc } }
                }
                said()
                if (x.op != "rename" && !loaded) {
                    // this step loads another preset: what was edited since the question is in no copy
                    if (store.onUnit(false) { s -> store.edits(s)?.toList() } != read.buffer?.toList()) throw Refused("the open preset was edited meanwhile, and that would be lost")
                    loaded = true
                }
                when (x.op) {
                    "rename" -> model.renamePresetAt(x.at, x.name)
                    "delete" -> model.erasePreset(x.at)
                    "copy" -> { model.copyPreset(x.at); model.pastePreset(x.to) }
                    else -> { model.carryPreset(x.at); model.movePreset(x.to, x.op == "swap") }
                }
                waitForUnit()
                on.st.moveLoses?.let {
                    // only the loss the question wrote down is answered for the person
                    val known = places.any { n -> n in read.short || of.getValue(n) in read.short }
                    model.answerMoveLoss(known)
                    waitForUnit()
                    if (!known) throw Refused("the move would lose snapshots the person was not told of")
                }
                val words = said()
                if (on.st.unfinishedMove > 0) throw Refused("the move stopped half way and HXpad is asking the person to finish it (no preset is lost). $words".trim())
                session()
                val read2 = store.onUnit(false) { s ->
                    val names = s.presetNames()
                    val got = wanted.keys.associateWith { spot(s, it, names) }
                    val wrong = wanted.entries.firstOrNull { (n, w) ->
                        val g = got.getValue(n)
                        val doc = w.second
                        g.name.trim() != w.first.trim() || when {
                            x.op == "delete" -> g.preset?.blocks?.isEmpty() != true
                            doc == null -> x.op != "rename"
                            g.doc == null -> true
                            else -> !g.doc.contentEquals(doc) && !Backup.recognised(s, g.doc, doc)
                        }
                    }
                    got to wrong?.key
                }
                read2.second?.let { throw Refused("position ${on.label(it)} is not as it should be. $words".trim()) }
                spots.putAll(read2.first)
                when (x.op) {
                    "rename" -> {}
                    "delete" -> of[x.at] = -1
                    "copy" -> of[x.to] = of.getValue(x.at)
                    else -> { val was = HashMap(of); for ((to, from) in Reorder.plan(x.at, x.to, x.op == "swap")) of[to] = was.getValue(from) }
                }
            }

            // back to the preset that was open, wherever it is now
            // all was done by now: a session that ends here does not make it undone
            val back = !loads || runCatching { session(); reopen() }.isSuccess
            JSONObject().put("done", JSONArray(steps.map(::told))).put("open_preset", JSONObject().put("number", on.st.preset).put("name", on.st.name))
                .also { o ->
                    if (!back) o.put("warning", "All of it was done. Then the session with the unit ended, before the preset that was open was opened again.")
                    if (copies.isNotEmpty()) o.put("copies", JSONArray(copies.map { "replaced/$it" }))
                        .put("restore", "In HXpad: open the position to restore into, then Import preset and pick the file from its data folder, and save.")
                    steps.filter { it.op == "rename" && it.name != it.asked.trim() }.takeIf { it.isNotEmpty() }?.let { l ->
                        o.put("name_note", l.joinToString(" ") { "A preset takes ${AssistantStore.PRESET_NAME} plain characters: \"${it.asked}\" became \"${it.name}\"." })
                    }
                }
        }
    }

    // ---- User IRs

    /** A slot as the unit's list and its sum have it; absent: empty. */
    private data class Ir(val name: String, val sum: Long?)

    private fun irsAt(s: Session, slots: Collection<Int>): Map<Int, Ir?> {
        val list = s.irsRead() ?: throw Refused("The unit did not give its User IR list, so no slot is known to be free. Nothing was done.")
        return slots.associateWith { n -> list.firstOrNull { it.slot == n }?.let { Ir(it.name, s.irSum(n)) } }
    }

    private fun irs(a: JSONObject): JSONObject {
        val steps = steps(a, "slot", 1..HxViewModel.IR_SLOTS, HxViewModel.IR_NAME_MAX, 1)
        val touched = steps.flatMap { listOf(it.at, it.to) }.toSortedSet()

        /** all the steps gone through ahead: for each, its names; and what each slot has at the end */
        class Sim(val name: String, val of: Int)
        fun ahead(read: Map<Int, Ir?>): Pair<List<Pair<String, String>>, Map<Int, Sim?>> {
            val now = read.mapValues { (n, ir) -> ir?.let { Sim(it.name, n) } }.toMutableMap()
            val names = steps.mapIndexed { i, x ->
                val from = now[x.at] ?: throw Refused("Step ${i + 1}: IR slot ${x.at + 1} is empty. Nothing was done.")
                val there = now[x.to]?.name.orEmpty()
                when (x.op) {
                    "rename" -> now[x.at] = Sim(x.name, from.of)
                    "delete" -> now[x.at] = null
                    "copy" -> now[x.to] = from
                    else -> { now[x.to] = from; now[x.at] = null }
                }
                from.name to there
            }
            return names to now
        }
        /** the slots that will not play what they played */
        fun changed(read: Map<Int, Ir?>, end: Map<Int, Sim?>) = read.keys.filter { n ->
            val here = read[n]; val then = end[n]
            // a sum the unit did not give counts as another
            if (then?.of == n) false else if (here == null || then == null) (here == null) != (then == null) else here.sum == null || read.getValue(then.of)?.sum != here.sum
        }.sorted()

        fun ask(read: Map<Int, Ir?>): Ask.Plan {
            val (names, end) = ahead(read)
            fun told(n: String) = AssistantStore.told(n, 40)
            val lines = steps.mapIndexed { i, x ->
                val name = told(names[i].first)
                when (x.op) {
                    "rename" -> say(R.string.assistant_stored_ir_rename, x.at + 1, name, x.name)
                    "delete" -> say(R.string.assistant_stored_ir_delete, x.at + 1, name)
                    "copy" -> say(R.string.assistant_stored_ir_copy, x.at + 1, name, x.to + 1)
                    else -> say(R.string.assistant_stored_ir_move, x.at + 1, name, x.to + 1)
                }
            }
            val there = end.values.mapNotNull { it?.of }.toSet()
            val loses = ArrayList<String>()
            for ((n, ir) in read) if (ir != null && n !in there) loses += say(R.string.assistant_stored_ir_lost, told(ir.name), n + 1)
            val changed = changed(read, end)
            if (changed.isNotEmpty()) loses += say(R.string.assistant_stored_ir_used, changed.joinToString { "${it + 1}" })
            for ((cell, n) in openUses()) if (n in changed) loses += say(R.string.assistant_stored_ir_open, on.place(cell), n + 1)
            return Ask.Plan(say(R.string.assistant_stored_irs_title), lines, loses, changed.any { read[it] != null })
        }

        fun told(x: Step) = when (x.op) { "rename" -> "rename slot ${x.at + 1} to \"${x.name}\""; "delete" -> "delete slot ${x.at + 1}"; else -> "${x.op} slot ${x.at + 1} to ${x.to + 1}" }

        return store.plan("arrange_irs", a, { s -> irsAt(s, touched) }, ::ask) { _, at, read ->
            val end = ahead(read).second
            val changed = changed(read, end)
            fun session() { if (!model.sameSession(at.visit) || on.st.link != Link.Connected) throw Refused("The session with the unit ended.") }
            // every IR that will no longer be where it is is read and kept before the first write
            val copies = ArrayList<String>()
            for (n in changed) {
                val ir = read[n] ?: continue
                session()
                val data = store.onUnit(false) { s ->
                    try { s.readIr(n) } catch (e: ProtocolException) {
                        // a unit that is gone ends the session; an IR of a kind that cannot be copied is only not touched
                        if (e.limit == ProtocolException.Limit.SILENT || e.limit == ProtocolException.Limit.GONE) throw e
                        throw Refused("The IR in slot ${n + 1} could not be read to be kept (${e.message}). Nothing was written.")
                    }
                }
                copies += store.keep("ir-%03d-%s".format(n + 1, store.safe(ir.name)), "wav", Wav.file(data.samples)).name
            }
            val now = HashMap(read)

            run(steps, ::told, copies) { x ->
                session()
                val places = setOf(x.at, x.to)
                if (store.onUnit(false) { s -> irsAt(s, places) }.any { (n, ir) -> ir != now[n] }) throw Refused("what is in those slots changed meanwhile, so it was not written")
                if (on.st.working || on.st.restoring || on.st.unfinishedMove > 0) throw Refused("HXpad is at work on the unit")
                val from = now.getValue(x.at)!!
                said()
                when (x.op) {
                    "rename" -> model.renameIr(x.at, x.name)
                    "delete" -> model.deleteIr(x.at)
                    else -> model.copyIr(x.at, x.to, x.op == "move")
                }
                waitForUnit()
                val words = said()
                session()
                val got = store.onUnit(false) { s -> irsAt(s, places).also { model.irsSeen(s.irs()) } }
                val ok = when (x.op) {
                    "rename" -> got[x.at]?.let { it.name.trim() == x.name && it.sum == from.sum } == true
                    "delete" -> got[x.at] == null
                    else -> got[x.to] != null && got.getValue(x.to)!!.sum == from.sum && (if (x.op == "move") got[x.at] == null else got[x.at] == from)
                }
                if (!ok) throw Refused("the unit does not hold what it should. $words".trim())
                now.putAll(got)
            }
            JSONObject().put("done", JSONArray(steps.map(::told))).also { o ->
                if (copies.isNotEmpty()) o.put("copies", JSONArray(copies.map { "replaced/$it" }))
                    .put("restore", "In HXpad: pick the slot in an IR block and import the file from its data folder (import_file).")
                if (changed.isNotEmpty()) o.put("note", "Presets use an IR by its slot number: look at those that use slot ${changed.joinToString { "${it + 1}" }}.")
                steps.filter { it.op == "rename" && it.name != it.asked.trim() }.takeIf { it.isNotEmpty() }?.let { l ->
                    o.put("name_note", l.joinToString(" ") { "An IR takes ${HxViewModel.IR_NAME_MAX} plain characters: \"${it.asked}\" became \"${it.name}\"." })
                }
            }
        }
    }

    /** The blocks of the open preset that play a User IR, and which slot (from 0): the only preset whose use the app knows. */
    private fun openUses(): List<Pair<Int, Int>> = on.st.blocks.flatMap { b ->
        fun of(id: Int, values: List<Mp>, second: Boolean) = model.catalog.knobs(id, b.kind, values, second).mapIndexedNotNull { i, k ->
            if (k.display != "dynamicList") return@mapIndexedNotNull null
            val v = values.getOrNull(i)
            ((v as? Mp.Int)?.value ?: (v as? Mp.F32)?.value?.toLong())?.let { b.cell to it.toInt() - 1 }
        }
        of(b.model, b.values, false) + if (b.secondModel >= 0) of(b.secondModel, b.second, true) else emptyList()
    }

    private companion object {
        const val MOST = 40
        const val LONGEST_MS = 600_000L
    }
}
