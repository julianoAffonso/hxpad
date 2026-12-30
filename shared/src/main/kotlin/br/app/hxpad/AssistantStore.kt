package br.app.hxpad

import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Nam
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import br.app.hxpad.core.Wav
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.kept
import java.io.File
import java.text.Normalizer
import org.json.JSONArray
import org.json.JSONObject

/**
 * What an assistant may write into the unit's storage: the open preset into a slot, and a tone from TONE3000 into a User IR
 * slot. Nothing is written blindly. The person says where in the conversation, with an empty place suggested; a place that
 * holds something is read then, told, and asked about by what it holds; it is read again right before the write; and what is
 * about to be replaced is kept by HXpad first ([keep]), and can be put back ([AssistantKept]). A place that could not be read counts as taken. All of it is
 * about one stay on one preset in one session ([At]): with that over the question is taken back and nothing is written.
 */
internal class AssistantStore(
    private val model: HxViewModel,
    private val assistant: () -> Assistant,
    /** the program that asks, by its own id: what one started or was allowed is not another's */
    val who: String,
    /** how long a call waits before it says "still waiting", under the minute an assistant gives one */
    private val callMs: Long,
    /** how long a question waits for its answer */
    private val askMs: Long,
    private val unitMs: Long,
    /** how long the unit is given to take a whole IR or preset */
    private val writeMs: Long = 90_000,
) {
    private val st get() = model.state.value
    private val app: Application get() = model.getApplication()

    // ---- what is in the unit

    /** A preset slot as it was read. */
    internal sealed class Held(val name: String) {
        /** read, holds nothing, and has the name an empty one has */
        class Empty(name: String) : Held(name)
        class Holds(name: String, val preset: Preset, val doc: ByteArray) : Held(name)
        class Unread(name: String) : Held(name)

        fun sameAs(other: Held) = name == other.name && when (this) {
            is Empty -> other is Empty
            is Holds -> other is Holds && doc.contentEquals(other.doc)
            is Unread -> other is Unread
        }
    }

    internal fun read(s: Session, slot: Int, name: String): Held {
        val doc = try { s.stored(slot) } catch (e: ProtocolException) {
            if (lost(e)) throw e; null
        } catch (e: RefusedException) { null }
        val preset = doc?.let { runCatching { Preset.decode(it) }.getOrNull() } ?: return Held.Unread(name)
        return if (nothing(preset) && (name.isBlank() || name.trim() == HxbRestore.NEW)) Held.Empty(name) else Held.Holds(name, preset, doc)
    }

    /** the unit answers no more */
    internal fun lost(e: ProtocolException) = e.limit == ProtocolException.Limit.SILENT || e.limit == ProtocolException.Limit.GONE

    internal fun nothing(p: Preset) = p.blocks.isEmpty() && p.controllers.isEmpty() && commands(p) == 0 && p.switches.all { it.custom.isBlank() }
    internal fun commands(p: Preset) = p.commands.count { it.type != 0 }

    /** What was asked about: the stay on the preset, and whether it then had edits not saved, by the unit's own word. */
    class At(val visit: HxViewModel.Visit) { @Volatile var edited = false }
    private fun at() = At(model.visit() ?: throw Refused("The session with the unit ended."))
    /** [At] as it is now, with whether the preset has edits. */
    fun now(): At = at().also { at -> onUnit(false, unitMs, at) { s -> at.edited = edited(s) } }
    private fun edited(s: Session) = (s.currentRaw()[EDITED] as? Mp.Bool)?.value == true

    /**
     * The preset slots seen to be empty, at most [limit]. Only those under an empty slot's name are read: any other name says
     * something is there, and a name alone never says a slot is empty.
     */
    private fun empties(s: Session, names: List<String>, limit: Int): List<Int> {
        val out = ArrayList<Int>()
        var looked = 0
        for ((n, name) in names.withIndex()) {
            if (name.isNotBlank() && name.trim() != HxbRestore.NEW) continue
            if (out.size >= limit || ++looked > LOOKED) break
            if (read(s, n, name) is Held.Empty) out += n
        }
        return out
    }

    fun findEmptySlots(limit: Int): JSONObject {
        val (names, found) = onUnit(false, unitMs) { s -> s.presetNames().let { it to empties(s, it, limit) } }
        return JSONObject().put("empty_preset_slots", JSONArray(found.map { JSONObject().put("number", it).put("label", label(it)).put("name", names[it]) }))
            .put("open_preset", st.preset)
            .put("note", if (found.isEmpty()) "No preset slot was seen to be empty. Tell the person; they can name the slot to replace."
                else "Each was read and holds nothing. There may be more: ask with a higher limit.")
    }

    private fun irList(s: Session) = s.irsRead() ?: throw Refused("The unit did not give its User IR list, so no slot is known to be free. Nothing was done.")

    fun listIrs(): JSONObject {
        val irs = onUnit(false, unitMs) { s ->
            val l = irList(s)
            val mine = captures()
            l.sortedBy { it.slot }.map { ir ->
                JSONObject().put("slot", ir.slot + 1).put("name", ir.name)
                    // only of those this app stored can it tell
                    .also { o -> if (mine.isNotEmpty() && s.irSum(ir.slot)?.toString() in mine) o.put("nam_capture", true) }
            }
        }
        val used = irs.map { it.getInt("slot") }.toSet()
        return JSONObject().put("slots", HxViewModel.IR_SLOTS).put("used", JSONArray(irs))
            .put("free", HxViewModel.IR_SLOTS - used.size).put("first_free", JSONArray((1..HxViewModel.IR_SLOTS).filter { it !in used }.take(8)))
            .put("note", "Slots count from 1, as a block's IR Select does. NAM captures use these slots too; nam_capture is told only for those this app stored. Presets use an IR by its slot number.")
    }

    /** The sums of the captures this app stored: the unit's list does not tell a capture from an IR. */
    private fun captures(): Set<String> = app.kept("assistant").getStringSet(CAPTURES, emptySet()).orEmpty()

    // ---- the open preset into a slot

    fun save(a: JSONObject, number: Int, openName: String): JSONObject {
        val given = if (a.has("slot")) whole(a, "slot") else null
        val asked = if (a.has("name")) a.getString("name") else null
        val name = asked?.let { plain(it, PRESET_NAME) } ?: openName
        if (asked != null && name.isEmpty()) throw Refused("A preset's name is 1 to $PRESET_NAME plain characters.")
        val key = key("save", a)

        class Seen(val names: List<String>, val own: Held, val empty: List<Int>, val buffer: Preset)
        val at = at()
        val seen = onUnit(false, unitMs, at) { s ->
            at.edited = edited(s)
            val names = s.presetNames()
            Seen(names, read(s, number, names.getOrElse(number) { openName }), empties(s, names, SUGGESTED), s.preset())
        }
        if (given != null && given !in seen.names.indices) throw Refused("The preset slots are numbered 0 to ${seen.names.lastIndex}.")
        val ownsIt = seen.own is Held.Empty || (seen.own as? Held.Holds)?.let { sameTone(seen.buffer, it.preset) } == true
        val slot = given ?: if (ownsIt) number else seen.empty.firstOrNull()
            ?: throw Refused("Not saved: no preset slot is empty, and the open preset is no longer what its own slot ${label(number)} holds. " +
                "Tell the person; if they say which slot to replace, pass it as slot.")
        val choices = seen.names.mapIndexed { n, it -> Ask.Choice(n, it, n in seen.empty || n == number && seen.own is Held.Empty) }
        val cut = if (asked != null && name != asked.trim()) told(asked, 80) else ""
        val own = (seen.own as? Held.Holds)?.preset
        val ask = Ask.Save(number, openName, name, choices, slot, own?.let(::blocks), own?.let(::commands) ?: 0, cut)

        return await(assistant().begin(who, "save", key) { job -> doSave(job, at, ask, name, seen.own) })
    }

    /**
     * Whether the open preset is still the one its slot holds, edited, and not another tone built over it: more than half of the
     * stored blocks are where they were. One stored with no block and something else in it (commands, say) is never told to be.
     */
    private fun sameTone(open: Preset, stored: Preset): Boolean {
        if (stored.blocks.isEmpty()) return nothing(stored)
        return stored.blocks.count { b -> open.blocks.any { it.cell == b.cell && it.model == b.model } } * 2 > stored.blocks.size
    }

    internal fun blocks(p: Preset) = p.blocks.sortedBy { it.cell }.map { "${place(it.cell)} ${model.catalog.named(it.model)?.name ?: "model ${it.model}"}" }

    private fun doSave(job: Job, at: At, ask: Ask.Save, name: String, shown: Held): JSONObject {
        val number = ask.number
        var told = -1        // the slot the first question was about
        repeat(TRIES + 1) {
            val to = ask.slot
            if (ask.choices.none { it.slot == to }) throw Refused("Not saved: there is no such slot.")
            val typed = plain(ask.name, PRESET_NAME).ifEmpty { name }
            val (there, open) = onUnit(false, unitMs, at) { s -> read(s, to, s.presetNames()[to]) to s.preset() }
            if (there is Held.Unread) throw Refused("Not saved: slot ${label(to)} could not be read, so it counts as taken. Nothing was written.")
            val old = there as? Held.Holds
            // the first question named what the preset's own slot holds: one yes, while it is that
            val own = to == number && (told < 0 || told == number) && old != null && there.sameAs(shown) && sameTone(open, old.preset)
            // one question for one place: over something else it is about what is lost there
            if (old != null && !own) {
                if (!put(job, Ask.Replace(false, to, there.name, blocks(old.preset), typed, true, commands(old.preset)), at))
                    throw Refused("Not saved: ${label(to)} \"${there.name}\" holds something and the person kept it. Nothing was written.")
            } else if (told < 0) {
                told = to
                if (!put(job, ask, at)) throw Refused("Not saved: the person did not say yes. The edits are still there, unsaved. Do not ask again unless the person wants you to.")
                // they may have said another place or name: it is looked at anew
                return@repeat
            }

            onUnit(true, writeMs, at) { s ->
                mayWrite(s, at)
                if (s.current().preset != number) throw Refused("Not saved: the open preset changed meanwhile. Call get_preset and look again.")
                // what the person saw is what is replaced, or nothing is
                val now = read(s, to, s.presetNames()[to])
                if (!now.sameAs(there)) return@onUnit null
                val copy = old?.let { keep("preset", to, it.name, "hxp", it.doc) }
                job.write()
                val said = model.takeSaid()
                try {
                    val end = model.saveHere(s, number, to, typed)
                    val kept = copy?.let { " What slot ${label(to)} held is ${keptAs(it)}." }.orEmpty()
                    if (end == HxViewModel.Saved.NO) throw Refused("Not saved. ${st.message} ${st.notice}".trim() + kept)
                    if (end == HxViewModel.Saved.UNSURE || st.names.getOrNull(to) != typed) throw Refused("The unit did not confirm the save: slot ${label(to)} may hold what it had " +
                        "or the new preset. Tell the person, and look at it before saving again.$kept")
                } finally { model.giveBack(said) }
                val out = JSONObject().put("ok", true).put("saved", true).put("preset", to).put("label", label(to)).put("name", typed)
                    .put("unsaved_edits", st.modified)
                if (old != null) out.put("replaced", replaced(old.name, copy!!))
                nameNote(typed, name, ask.asked, ask.name, PRESET_NAME)?.let { out.put("name_note", it) }
                if (st.demo) out.put("demo", true)
                out
            }?.let { return it }
        }
        throw Refused("Not saved: slot ${label(ask.slot)} kept changing while the person was asked. Nothing was written.")
    }

    // ---- a tone into a User IR slot

    /** What is brought in: as it is told to the person, and [read] into what it holds. */
    private class Source(val title: String, val maker: String, val gear: String, val license: String, val model: String, val name: String, val file: String, val read: () -> ByteArray)

    fun importTone(a: JSONObject, number: Int, cell: Int, tone3000: Tone3000): JSONObject {
        val toneId = id(a, "tone"); val modelId = id(a, "model")
        return bring(a, number, cell) { capture ->
            val tone = fromTone3000 { tone3000.tone(toneId) }
            val picked = tone.models.firstOrNull { it.id == modelId } ?: throw Refused("That tone has no model $modelId. Call get_tone.")
            val format = if (capture) "nam" else "ir"
            if (tone.format.isNotEmpty() && tone.format != format) throw Refused("That tone is ${if (capture) "an IR, and the block plays a capture" else "a capture, and the block plays an IR"}.")
            if (capture && picked.size.isNotEmpty() && picked.size != "lite") throw Refused("That capture is of the size \"${told(picked.size, 20)}\": the unit plays only NAM A2 Lite.")
            val whole = listOf(tone.title, picked.name.takeIf { it != tone.title }.orEmpty()).joinToString(" ").trim()
            Source(told(tone.title, 80), told(tone.creator, 40), told(tone.gear, 20), told(tone.license, 40), told(picked.name, 60), whole, "") { fromTone3000 { tone3000.download(picked) } }
        }
    }

    /** The same from a file of this computer. */
    fun importFile(a: JSONObject, number: Int, cell: Int, file: AssistantFiles.Local): JSONObject = bring(a, number, cell) { capture ->
        if (file.capture != capture) throw Refused(if (capture) "That file is an IR, and the block plays a capture." else "That file is a capture, and the block plays an IR.")
        Source(told(file.name, 80), "", "", "", "", file.name, file.shown) {
            file.bytes().also { b ->
                val long = if (capture) 0.0 else try { Wav.seconds(b) } catch (e: Wav.Refused) { throw Refused("This file cannot be made into an IR: ${e.message}. Nothing was written.") }
                if (long > IR_SECONDS) throw Refused("This .wav is ${long.toInt()} seconds long: a recording, not an IR. Nothing was written.")
            }
        }
    }

    private fun bring(a: JSONObject, number: Int, cell: Int, find: (capture: Boolean) -> Source): JSONObject {
        val b = st.blocks.firstOrNull { it.cell == cell } ?: throw Refused("There is no block at ${place(cell)}. Add an IR block (for an IR) or NAM A2 Lite (for a capture) first.")
        val m = model.catalog[b.model]
        val capture = m?.symbol?.contains("NAM") == true
        if (!capture && m?.category != "ir") throw Refused("${place(cell)} holds ${m?.name ?: "another model"}: a tone goes into an IR block (category ir) or a NAM A2 Lite block.")
        val index = model.catalog.knobs(b.model, b.kind, b.values).indexOfFirst { it.display == "dynamicList" }
        if (index < 0) throw Refused("This block has no IR slot to point.")
        val givenSlot = if (a.has("slot")) whole(a, "slot").also { if (it !in 1..HxViewModel.IR_SLOTS) throw Refused("The User IR slots are numbered 1 to ${HxViewModel.IR_SLOTS}.") } - 1 else null
        val asked = if (a.has("name")) a.getString("name") else null
        val givenName = asked?.let { plain(it, HxViewModel.IR_NAME_MAX) }
        if (givenName != null && givenName.isEmpty()) throw Refused("An IR's name is 1 to ${HxViewModel.IR_NAME_MAX} plain characters.")
        val key = key("import", a)
        assistant().running?.let { throw Refused("HXpad is still ${it.doing}: see job_status, or job_cancel.") }

        val at = at()
        val list = onUnit(false, unitMs, at) { s -> at.edited = edited(s); irList(s) }
        val source = find(capture)

        val named = if (givenName != null && givenSlot == null) list.filter { it.name.trim().equals(givenName, ignoreCase = true) } else emptyList()
        if (named.size > 1) throw Refused("Several IRs are called \"$givenName\", in slots ${named.joinToString { "${it.slot + 1}" }}. Ask the person which, and pass it as slot.")
        val slot = givenSlot ?: named.firstOrNull()?.slot ?: (0 until HxViewModel.IR_SLOTS).firstOrNull { n -> list.none { it.slot == n } }
            ?: throw Refused("All ${HxViewModel.IR_SLOTS} User IR slots are taken. Ask the person which to replace, and pass it as slot.")
        val choices = (0 until HxViewModel.IR_SLOTS).map { n -> list.firstOrNull { it.slot == n }.let { Ask.Choice(n, it?.name.orEmpty(), it == null) } }

        return await(assistant().begin(who, "import", key, again = { was -> importedBefore(was, at, number, cell, index) }) { job ->
            val name = givenName ?: plain(source.name, HxViewModel.IR_NAME_MAX).ifEmpty { UNNAMED }
            val cut = if (asked != null && name != asked.trim()) told(asked, 80) else ""
            // fetched and turned into what the block plays before anything is asked: one the unit cannot play asks nothing
            job.state = Job.DOWNLOADING
            val bytes = source.read()
            val samples = try { if (capture) Nam.ir(Nam.read(String(bytes))) else Wav.ir(bytes) }
                catch (e: Nam.Refused) { throw Refused("The unit cannot play this capture: ${e.message}. Nothing was written.") }
                catch (e: Wav.Refused) { throw Refused("This file cannot be made into an IR: ${e.message}. Nothing was written.") }
                catch (e: RuntimeException) { throw Refused("This file could not be read. Nothing was written.") }
            if (job.cancelled) throw Refused("Cancelled: nothing was written.")
            val ask = Ask.Import(source.title, source.maker, source.gear, source.license, source.model, capture, choices, slot, name, cut, source.file)
            store(job, at, ask, name, samples, number, cell, b.model, index)
        })
    }

    /**
     * What the same import asked again is told: nothing is done twice, and how things are now, for the person may have undone it.
     * Null when it is to be done anew: another session, or the IR is not in its slot any more.
     */
    private fun importedBefore(job: Job, at: At, number: Int, cell: Int, index: Int): JSONObject? {
        val was = job.result ?: return null
        val slot = was.getInt("slot")
        val s = st
        if (!model.sameSession(at.visit) || s.irs.none { it.slot == slot - 1 && it.name.trim() == was.getString("name").trim() }) return null
        val value = s.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index)
        val plays = s.preset == number && (value?.long ?: (value as? Mp.F32)?.value?.toLong()) == slot.toLong()
        return JSONObject(was.toString()).put("repeated", true).put("block_plays_it", plays).put("unsaved_edits", s.modified)
            .put("note", "Nothing was done now: this was imported ${(System.currentTimeMillis() - job.endedAt) / 1000} seconds ago, and the IR is in slot $slot." +
                if (plays) "" else " The block does not play it now: if the person wants it, set IR Select to $slot.")
    }

    private fun store(job: Job, at: At, ask: Ask.Import, suggested: String, samples: ByteArray, number: Int, cell: Int, blockModel: Int, index: Int): JSONObject {
        var told = false
        repeat(TRIES + 1) {
            val to = ask.slot
            if (to !in 0 until HxViewModel.IR_SLOTS) throw Refused("Not imported: there is no such slot.")
            val name = plain(ask.name, HxViewModel.IR_NAME_MAX).ifEmpty { UNNAMED }
            val there = onUnit(false, unitMs, at) { s -> irList(s).firstOrNull { it.slot == to } }
            if (there != null) {
                if (!put(job, Ask.Replace(true, to, there.name, emptyList(), name, true, from = ask), at))
                    throw Refused("Not imported: IR slot ${to + 1} holds \"${there.name}\" and the person kept it. Nothing was written.")
            } else if (!told) {
                if (!put(job, ask, at)) throw Refused("Not imported: the person did not say yes. Nothing was written. Do not ask again unless the person wants you to.")
                told = true
                return@repeat
            }

            onUnit(true, writeMs, at) { s ->
                mayWrite(s, at)
                val open = s.current().preset == number && s.preset().blocks.any { it.cell == cell && it.model == blockModel }
                if (!open) throw Refused("Not imported: the open preset or the block changed meanwhile. Nothing was written.")
                if (irList(s).firstOrNull { it.slot == to } != there) return@onUnit null
                val copy = there?.let { old ->
                    val data = try { s.readIr(to) } catch (e: ProtocolException) {
                        // a unit that is gone ends the session; an IR of a kind that cannot be copied is only not replaced
                        if (lost(e)) throw e
                        throw Refused("Not imported: the IR in slot ${to + 1} could not be read to be kept (${e.message}). Nothing was written.")
                    }
                    keep("ir", to + 1, old.name, "wav", Wav.file(data.samples))
                }
                val kept = copy?.let { " The IR that was there is ${keptAs(it)}." }.orEmpty()
                job.write()
                try {
                    if (there != null) s.deleteIr(to)
                    s.sendIr(to, name, samples)
                } catch (e: ProtocolException) {
                    throw Refused("The unit did not confirm the IR in slot ${to + 1} (${e.message}). ${irNow(s, to, e)}$kept")
                } catch (e: RefusedException) {
                    throw Refused("The unit refused the IR: ${e.message}. ${irNow(s, to)}$kept")
                }
                model.irsSeen(s.irs())
                if (ask.capture) app.kept("assistant").let { p -> p.edit().putStringSet(CAPTURES, p.getStringSet(CAPTURES, emptySet()).orEmpty() + s.irSumOf(samples).toString()).apply() }
                var why = "the open preset or the block changed meanwhile, so nothing of it was touched. Call get_preset"
                val pointed = try { model.pickHere(s, number, cell, blockModel, index, to) } catch (e: RefusedException) { why = "the unit refused it. Set IR Select to ${to + 1}"; false }
                val out = JSONObject().put("ok", true).put("imported", true).put("slot", to + 1).put("name", name).put("block", place(cell))
                    .put("block_plays_it", pointed).put("unsaved_edits", st.modified)
                    .put("note", "The IR is stored in the unit now. " + (if (pointed) "The preset points at it; the preset itself is not saved." else "The block was not pointed at it: $why."))
                if (there != null) out.put("replaced", replaced(there.name, copy!!))
                nameNote(name, suggested, ask.asked, ask.name, HxViewModel.IR_NAME_MAX)?.let { out.put("name_note", it) }
                if (st.demo) out.put("demo", true)
                out
            }?.let { return it }
        }
        throw Refused("Not imported: IR slot ${ask.slot + 1} kept changing while the person was asked. Nothing was written.")
    }

    /** What an IR slot holds after a write that failed, read again so that the app's own list says it too: the old one may be gone. */
    private fun irNow(s: Session, slot: Int, e: ProtocolException? = null): String {
        val list = (if (e != null && lost(e)) null else runCatching { s.irsRead() }.getOrNull()) ?: return "Check the app's IR list."
        model.irsSeen(list)
        return list.firstOrNull { it.slot == slot }?.let { "IR slot ${slot + 1} holds \"${told(it.name, 40)}\" now." } ?: "IR slot ${slot + 1} is empty now."
    }

    // ---- asking, waiting, keeping

    /** The same call as one under way, or an import just done: its answer, so nothing is asked or written twice. */
    fun already(action: String, a: JSONObject): JSONObject? = assistant().same(who, key(action, a))?.let { if (it.active) await(it) else it.again?.invoke(it)?.put("state", Job.DONE) }

    /** What is told of a name the unit could not take as it was: the one asked for, or what the person typed in its place. */
    private fun nameNote(stored: String, suggested: String, asked: String, typed: String, max: Int): String? =
        if (asked.isNotEmpty() && stored == suggested) "The unit takes $max plain characters: \"$asked\" became \"$stored\"."
        else if (stored != typed.trim()) "The unit takes $max plain characters: the name is \"$stored\"." else null

    fun key(action: String, a: JSONObject) = action + a.keys().asSequence().sorted().joinToString("") { "|$it=${a.get(it)}" }

    fun put(job: Job, ask: Ask, at: At): Boolean {
        if (job.cancelled) throw Refused("Cancelled: nothing was written.")
        val yes = assistant().ask(job, ask, askMs) { model.stillAt(at.visit) }
        if (job.cancelled) throw Refused("Cancelled: nothing was written.")
        if (!model.stillAt(at.visit)) throw Refused(LEFT)
        return yes
    }

    /** The job's answer to the call that started it: done, refused, or still under way. */
    /**
     * Several things done to what the unit keeps, asked as one ([Ask.Plan]) and then done by [work]. [shown] reads, from the unit, what the
     * question is about; it is read again after the yes and right before the write, and with anything of it changed nothing is written.
     */
    fun <T> plan(action: String, a: JSONObject, shown: (Session) -> T, ask: (T) -> Ask.Plan, work: (Job, At, T) -> JSONObject): JSONObject {
        val at = now()
        return await(assistant().begin(who, action, key(action, a)) { job ->
            val before = onUnit(false, at, shown)
            if (!put(job, ask(before), at)) throw Refused("Not done: the person did not say yes, or did not answer. Nothing was written. Do not ask again unless the person wants you to.")
            onUnit(false, at) { s ->
                mayWrite(s, at)
                if (shown(s) != before) throw Refused("Not done: what the person was shown changed while they were being asked. Nothing was written. Look again, tell the person, and ask only if they still want it.")
            }
            job.write()
            val said = model.takeSaid()
            try { work(job, at, before).put("ok", true).also { if (st.demo) it.put("demo", true) } } finally { model.giveBack(said) }
        })
    }

    /** Until [job] is over or has something to ask, for [ms] at most. */
    private fun follow(job: Job, ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (job.active && open(job) == null && System.currentTimeMillis() < until) job.done.await(20, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
    private fun open(job: Job) = job.question?.takeIf { it.answered.count > 0 }

    fun await(job: Job): JSONObject {
        // the unit and TONE3000 were read before this: what is left of the call's minute is less than for job_status
        follow(job, minOf(callMs, if (job.action == "import") IMPORT_WAIT_MS else SAVE_WAIT_MS))
        return when (job.state) {
            Job.DONE -> JSONObject(job.result.toString()).put("state", Job.DONE)
            Job.NOT_DONE, Job.CANCELLED -> throw Refused(job.error)
            else -> waiting(job)
        }
    }

    private fun waiting(job: Job): JSONObject {
        val o = JSONObject().put("job", job.id).put("action", job.action)
        val q = open(job) ?: return o.put("state", if (job.state == Job.WAITING) Job.WORKING else job.state).put("note", "Under way: call job_status. Do not start it again.")
        return o.put("state", Job.WAITING).put("question_id", q.id).put("question", q.ask.told(model)).put("note", ASKED)
    }

    /** What the person said in the conversation to a question of a job: a yes is for that one alone, and only while it waits. */
    fun answer(a: JSONObject): JSONObject {
        val job = assistant().job(who, a.optString("job")) ?: throw Refused("There is no such job.")
        val yes = a.opt("yes") as? Boolean ?: throw Refused("\"yes\" is true or false: what the person answered.")
        val q = open(job)?.takeIf { it.id == a.optString("question_id") }
            ?: throw Refused("That question is over: nothing was answered. Call job_status to see how it stands; if it asks something now, tell the person that one.")
        val slot = if (a.has("slot")) whole(a, "slot") else null
        val name = if (a.has("name")) a.getString("name") else null
        // looked at and changed as one: an answer that comes too late changes nothing of the one that was taken
        synchronized(q) {
        if (q.answered.count == 0L) throw Refused("That question was answered already: call job_status.")
        if (slot != null || name != null) {
            if (!yes) throw Refused("slot and name go with a yes: they are where, or under what name, the person said instead.")
            when (val ask = q.ask) {
                is Ask.Save -> {
                    if (slot != null && ask.choices.none { it.slot == slot }) throw Refused("The preset slots are numbered 0 to ${ask.choices.size - 1}. The question still waits.")
                    name?.let { ask.name = plain(it, PRESET_NAME).ifEmpty { throw Refused("A preset's name is 1 to $PRESET_NAME plain characters. The question still waits.") } }
                    slot?.let { ask.slot = it }
                }
                is Ask.Import -> {
                    if (slot != null && slot !in 1..HxViewModel.IR_SLOTS) throw Refused("The User IR slots are numbered 1 to ${HxViewModel.IR_SLOTS}. The question still waits.")
                    name?.let { ask.name = plain(it, HxViewModel.IR_NAME_MAX).ifEmpty { throw Refused("An IR's name is 1 to ${HxViewModel.IR_NAME_MAX} plain characters. The question still waits.") } }
                    slot?.let { ask.slot = it - 1 }
                }
                else -> throw Refused("This question takes only a yes or a no. If the person wants it otherwise, answer no and ask for it anew.")
            }
        }
        q.yes = yes; q.answered.countDown()
        }
        follow(job, callMs)
        return status(a)
    }

    fun status(a: JSONObject): JSONObject {
        val job = assistant().job(who, a.optString("job")) ?: throw Refused("There is no such job.")
        follow(job, callMs)
        return when (job.state) {
            Job.DONE -> JSONObject(job.result.toString()).put("job", job.id).put("action", job.action).put("state", job.state)
            Job.NOT_DONE, Job.CANCELLED -> JSONObject().put("job", job.id).put("action", job.action).put("state", job.state).put("message", job.error)
            else -> waiting(job)
        }
    }

    fun cancel(a: JSONObject): JSONObject {
        val job = assistant().job(who, a.optString("job")) ?: throw Refused("There is no such job.")
        if (!job.cancel()) return JSONObject().put("job", job.id).put("state", job.state)
            .put("cancelled", false).put("note", if (job.active) "The unit is being written already: it is not stopped half way. Call job_status." else "It had ended already.")
        job.done.await(unitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        return JSONObject().put("job", job.id).put("state", job.state).put("cancelled", true).put("note", "Nothing was written.")
    }

    fun <T> onUnit(writes: Boolean, at: At? = null, work: (Session) -> T): T = onUnit(writes, unitMs, at, work)

    /** The session as it was asked, with its failures in words. */
    fun <T> onUnit(writes: Boolean, ms: Long, at: At? = null, work: (Session) -> T): T = try { model.onSession(writes, ms, at?.visit, work) }
        catch (e: HxViewModel.Elsewhere) { throw Refused(LEFT) }
        catch (e: HxViewModel.NoSession) { throw Refused(if (!writes) "The session with the unit ended." else if (e.begun) "The session with the unit ended while writing: check the app's screen for what was stored."
            else "Nothing was written: the session with the unit ended, or it was too long at other work.") }
        catch (e: ProtocolException) { throw Refused("The unit did not answer as expected (${e.message})." + if (writes) " Check the app's screen for what was stored." else "") }
        catch (e: RefusedException) { throw Refused("The unit refused it: ${e.message}") }

    fun mayWrite(s0: Session, at: At) {
        // a footswitch there and back is too quick for the screen to follow, but it takes the edits with it
        if (at.edited && !edited(s0)) throw Refused(LEFT)
        val s = st
        if (!s.runs.known) throw Refused("Nothing was written: this unit runs a firmware HXpad does not know.")
        if (s.working || s.restoring || UnitWork.running.value > 1 || s.unfinishedMove > 0) throw Refused("Nothing was written: HXpad is at work on the unit.")
    }

    fun folder() = File(if (st.demo) app.cacheDir else app.filesDir, "replaced")

    /**
     * What is about to be replaced, kept and read back before the write: [kind] "preset", "edits" or "ir", [at] its position or
     * its slot from 1, [real] its name in the unit. Nothing of it is ever deleted. The file's name says all three; a name a file
     * cannot have is written beside it.
     */
    fun keep(kind: String, at: Int, real: String, type: String, bytes: ByteArray): File {
        val file = runCatching {
            val dir = folder().apply { mkdirs() }
            val name = "$kind-${label(at)}-${safe(real)}"
            var f = File(dir, "$name.$type"); var n = 2
            while (f.exists()) f = File(dir, "$name ($n).$type").also { n++ }
            if (safe(real) != real) named(f).writeText(real)
            f.writeBytes(bytes)
            f.takeIf { it.readBytes().contentEquals(bytes) }
        }.getOrNull()
        return file ?: throw Refused("Nothing was written: a copy of what is there could not be kept.")
    }

    /** Where a copy's name in the unit is written, when its file's name could not say it: hidden beside it. */
    fun named(copy: File) = File(copy.parentFile, ".${copy.name}.name")

    /** How an answer says that [file] is kept: by name, for on a phone nobody can open the folder it is in. */
    fun keptAs(file: File) = "kept by HXpad as \"${file.name}\" (restore_kept_copy puts it back)"

    fun replaced(name: String, copy: File): JSONObject = JSONObject().put("name", name).put("copy", copy.name).put("restore", RESTORE)

    /**
     * The open preset's edits not saved, kept in a file before it is left; null: there are none, all undone again included. A file has no place for
     * what was edited in the snapshots after the third: with those in use nobody but the person drops the edits ([drop]).
     */
    fun keepEdits(drop: Boolean): File? = onUnit(false) { s ->
        if (!edited(s) || model.onlyRecalled(s)) return@onUnit null
        if (!drop && s.banks?.let { it.more || it.other } == true) throw Refused("Nothing was done: the open preset has edits not saved and uses snapshots after the third, whose edits a copy " +
            "in a file would not have. Ask the person, here: save it first (save_preset), or drop those edits (open_preset again with drop_edits true, only if they said so).")
        val number = s.current().preset
        keep("edits", number, s.presetNames().getOrElse(number) { "" }, "hxp", s.preset().encode())
    }

    /** The open preset's edits not saved, as a file would keep them, for what is about to load another over them; null: none to lose. */
    fun edits(s: Session): ByteArray? {
        if (!edited(s) || model.onlyRecalled(s)) return null
        if (s.banks?.let { it.more || it.other } == true) throw Refused("Nothing was done: the open preset has edits not saved and uses snapshots after the third, whose edits a copy " +
            "in a file would not have. Ask the person, here, to save it first (save_preset) or to undo those edits.")
        return s.preset().encode()
    }

    fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(31).ifEmpty { "unnamed" }

    companion object {
        /** how many empty preset slots are read for and suggested */
        private const val SUGGESTED = 6
        /** and how many slots under an empty slot's name are read at most looking for them */
        private const val LOOKED = 30
        private const val TRIES = 3
        private const val IMPORT_WAIT_MS = 15_000L
        private const val SAVE_WAIT_MS = 35_000L
        const val PRESET_NAME = 16
        /** how every answer that kept a copy says it is had back */
        const val RESTORE = "HXpad keeps it. To have it back, call restore_kept_copy with this copy's name; list_kept_copies shows all of them."
        /** what an assistant is told with every question */
        private const val ASKED = "Nothing is written yet. Tell the person HERE, in the conversation and in their language, all that `question` says: what will be done, where, and what " +
            "is lost. Wait for their own answer to it, then call answer_question with this job, question_id and what they said. What they asked for before is not the answer, and you " +
            "never answer for them. Do not send them to HXpad: there is nothing to answer there. With no answer_question among your tools, hxpad-mcp is older than HXpad: tell the person to update it."
        /** an IR whose own name has nothing the unit can write */
        private const val UNNAMED = "IR"
        /** the longest reverbs are of some seconds; what goes on for longer is music */
        private const val IR_SECONDS = 20
        private const val CAPTURES = "captures"
        /** of what the unit says of the edit buffer: whether it has edits not saved */
        private const val EDITED = 117L
        private const val LEFT = "Nothing was written: since this was asked, the session with the unit ended or its preset was left, saved or loaded again. " +
            "Call get_preset, tell the person, and ask again only if they still want it."

        /** A name as the unit takes it: accents dropped from letters, what else it cannot write left out, cut to [max]. */
        fun plain(text: String, max: Int): String = Normalizer.normalize(text, Normalizer.Form.NFD).filter { it.code in 32..126 }
            .replace(Regex(" +"), " ").trim().take(max).trim()

        /** Words written by strangers (TONE3000's users): one line of bounded length with nothing that hides or reorders text. */
        fun told(text: String, max: Int): String = text.map { if (it.isWhitespace()) ' ' else it }
            .filter { !it.isISOControl() && it.category != CharCategory.FORMAT && it.category != CharCategory.PRIVATE_USE }
            .joinToString("").replace(Regex(" +"), " ").trim().take(max)

        fun <T> fromTone3000(call: () -> T): T = try { call() } catch (e: Refused) { throw e }
            catch (e: Tone3000.Failed) { throw Refused("TONE3000: ${told(e.message.orEmpty(), 120)}") }
            catch (e: java.io.IOException) { throw Refused("TONE3000 could not be reached.") }
            catch (e: org.json.JSONException) { throw Refused("TONE3000 sent an answer HXpad does not understand.") }

        fun id(a: JSONObject, key: String): String = a.opt(key)?.toString()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
            ?: throw Refused("\"$key\" is missing or is no id: give the one search_tones or get_tone told.")

        fun whole(a: JSONObject, key: String): Int {
            val v = a.opt(key) as? Number ?: throw Refused("\"$key\" is missing: give a whole number.")
            if (v.toDouble() != Math.floor(v.toDouble()) || v.toDouble() !in 0.0..1e9) throw Refused("\"$key\" is a whole number.")
            return v.toInt()
        }

        fun label(n: Int) = "%03d".format(n)
        fun place(cell: Int) = if (cell in 1..8) "A$cell" else if (cell in 11..18) "B${cell - 10}" else when (cell) {
            0 -> "input"; 9 -> "output"; Preset.SPLIT -> "split"; Preset.MERGE -> "mixer"; else -> "cell $cell"
        }
    }
}
