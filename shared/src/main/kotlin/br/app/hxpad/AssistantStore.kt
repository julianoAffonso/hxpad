package br.app.hxpad

import br.app.hxpad.core.HxbRestore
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
 * slot. Nothing is written blindly. The person says where on the app's screen, with an empty place suggested; a place that
 * holds something is read then, shown, and asked about a second time; it is read again right before the write; and what is
 * about to be replaced is kept in a file on this computer first. A place that could not be read counts as taken.
 */
internal class AssistantStore(
    private val model: HxViewModel,
    private val assistant: () -> Assistant,
    private val by: String,
    /** how long a call waits before it says "still waiting", under the minute an assistant gives one */
    private val callMs: Long,
    /** how long a question stays on the screen */
    private val askMs: Long,
    private val unitMs: Long,
    /** how long the unit is given to take a whole IR or preset */
    private val writeMs: Long = 90_000,
) {
    private val st get() = model.state.value
    private val app: Application get() = model.getApplication()

    // ---- what is in the unit

    /** A preset slot as it was read. */
    private sealed class Held(val name: String) {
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

    private fun read(s: Session, slot: Int, name: String): Held {
        val doc = try { s.stored(slot) } catch (e: ProtocolException) {
            if (e.limit == ProtocolException.Limit.SILENT || e.limit == ProtocolException.Limit.GONE) throw e; null
        } catch (e: RefusedException) { null }
        val preset = doc?.let { runCatching { Preset.decode(it) }.getOrNull() } ?: return Held.Unread(name)
        val nothing = preset.blocks.isEmpty() && preset.controllers.isEmpty() && preset.commands.all { it.type == 0 } && preset.switches.all { it.custom.isBlank() }
        return if (nothing && (name.isBlank() || name.trim() == HxbRestore.NEW)) Held.Empty(name) else Held.Holds(name, preset, doc)
    }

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
        val seen = onUnit(false, unitMs) { s ->
            val names = s.presetNames()
            Seen(names, read(s, number, names.getOrElse(number) { openName }), empties(s, names, SUGGESTED), s.preset())
        }
        if (given != null && given !in seen.names.indices) throw Refused("The preset slots are numbered 0 to ${seen.names.lastIndex}.")
        val ownsIt = seen.own is Held.Empty || (seen.own as? Held.Holds)?.let { sameTone(seen.buffer, it.preset) } == true
        val slot = given ?: if (ownsIt) number else seen.empty.firstOrNull()
            ?: throw Refused("Not saved: no preset slot is empty, and the open preset is no longer what its own slot ${label(number)} holds. " +
                "Tell the person; if they say which slot to replace, pass it as slot.")
        val choices = seen.names.mapIndexed { n, it -> Ask.Choice(n, it, n in seen.empty || n == number && seen.own is Held.Empty) }
        val note = if (asked != null && name != asked.trim()) "The unit takes $PRESET_NAME plain characters: \"$asked\" became \"$name\"." else ""

        return await(assistant().begin("save", key) { job -> doSave(job, number, openName, name, choices, slot, (seen.own as? Held.Holds)?.let { blocks(it.preset) }, note) })
    }

    /** Whether the open preset is still the one its slot holds, edited, and not another tone built over it. */
    private fun sameTone(open: Preset, stored: Preset): Boolean {
        val left = open.blocks.map { it.model }.toMutableList()
        return stored.blocks.count { left.remove(it.model) } * 2 >= stored.blocks.size
    }

    private fun blocks(p: Preset) = p.blocks.sortedBy { it.cell }.map { "${place(it.cell)} ${model.catalog.named(it.model)?.name ?: "model ${it.model}"}" }

    private fun doSave(job: Job, number: Int, was: String, name: String, choices: List<Ask.Choice>, slot: Int, ownHolds: List<String>?, note: String): JSONObject {
        val ask = Ask.Save(by, number, was, name, choices, slot, ownHolds, note)
        if (!put(job, ask)) throw Refused("Not saved: the person did not allow it on the app's screen. The edits are still there, unsaved. Do not ask again unless the person wants you to.")
        val to = ask.slot
        if (choices.none { it.slot == to }) throw Refused("Not saved: there is no such slot.")
        val typed = plain(ask.name, PRESET_NAME).ifEmpty { name }

        repeat(TRIES) {
            val (there, open) = onUnit(false, unitMs) { s -> read(s, to, s.presetNames()[to]) to s.preset() }
            if (there is Held.Unread) throw Refused("Not saved: slot ${label(to)} could not be read, so it counts as taken. Nothing was written.")
            val old = there as? Held.Holds
            val own = to == number && old != null && sameTone(open, old.preset)
            if (old != null && !own && !put(job, Ask.Replace(by, false, to, there.name, blocks(old.preset), typed, folder().absolutePath)))
                throw Refused("Not saved: ${label(to)} \"${there.name}\" holds something and the person kept it. Nothing was written.")

            onUnit(true, writeMs) { s ->
                mayWrite()
                if (s.current().preset != number) throw Refused("Not saved: the open preset changed meanwhile. Call get_preset and look again.")
                // what the person saw is what is replaced, or nothing is
                val now = read(s, to, s.presetNames()[to])
                if (!now.sameAs(there)) return@onUnit null
                val copy = old?.let { keep("preset-${label(to)}-${safe(it.name)}", "hxp", it.doc) }
                job.write()
                val said = model.takeSaid()
                try {
                    val done = model.saveHere(s, number, to, typed)
                    if (!done || st.names.getOrNull(to) != typed) throw Refused("Not saved. ${st.message} ${st.notice}".trim() +
                        (copy?.let { " What slot ${label(to)} held is kept in replaced/${it.name}." } ?: ""))
                } finally { model.giveBack(said) }
                val out = JSONObject().put("ok", true).put("saved", true).put("preset", to).put("label", label(to)).put("name", typed)
                    .put("unsaved_edits", st.modified)
                if (old != null) out.put("replaced", JSONObject().put("name", old.name).put("copy", "replaced/${copy!!.name}")
                    .put("restore", "In HXpad: Import preset, and pick that file from its data folder."))
                if (typed != ask.name.trim() || note.isNotEmpty()) out.put("name_note", note.ifEmpty { "The unit takes $PRESET_NAME plain characters: the name is \"$typed\"." })
                if (st.demo) out.put("demo", true)
                out
            }?.let { return it }
        }
        throw Refused("Not saved: slot ${label(to)} kept changing while the person was asked. Nothing was written.")
    }

    // ---- a tone into a User IR slot

    fun importTone(a: JSONObject, number: Int, cell: Int, tone3000: Tone3000): JSONObject {
        val b = st.blocks.firstOrNull { it.cell == cell } ?: throw Refused("There is no block at ${place(cell)}. Add an IR block (for an IR) or NAM A2 Lite (for a capture) first.")
        val m = model.catalog[b.model]
        val capture = m?.symbol?.contains("NAM") == true
        if (!capture && m?.category != "ir") throw Refused("${place(cell)} holds ${m?.name ?: "another model"}: a tone goes into an IR block (category ir) or a NAM A2 Lite block.")
        val index = model.catalog.knobs(b.model, b.kind, b.values).indexOfFirst { it.display == "dynamicList" }
        if (index < 0) throw Refused("This block has no IR slot to point.")
        val toneId = id(a, "tone"); val modelId = id(a, "model")
        val givenSlot = if (a.has("slot")) whole(a, "slot").also { if (it !in 1..HxViewModel.IR_SLOTS) throw Refused("The User IR slots are numbered 1 to ${HxViewModel.IR_SLOTS}.") } - 1 else null
        val asked = if (a.has("name")) a.getString("name") else null
        val givenName = asked?.let { plain(it, HxViewModel.IR_NAME_MAX) }
        if (givenName != null && givenName.isEmpty()) throw Refused("An IR's name is 1 to ${HxViewModel.IR_NAME_MAX} plain characters.")
        val key = key("import", a)
        assistant().running?.let { throw Refused("HXpad is still doing what was asked before: see job_status, or job_cancel.") }

        val list = onUnit(false, unitMs) { irList(it) }
        val tone = fromTone3000 { tone3000.tone(toneId) }
        val picked = tone.models.firstOrNull { it.id == modelId } ?: throw Refused("That tone has no model $modelId. Call get_tone.")
        val format = if (capture) "nam" else "ir"
        if (tone.format.isNotEmpty() && tone.format != format) throw Refused("That tone is ${if (capture) "an IR, and the block plays a capture" else "a capture, and the block plays an IR"}.")
        if (capture && picked.size.isNotEmpty() && picked.size != "lite") throw Refused("That capture is of the size \"${told(picked.size, 20)}\": the unit plays only NAM A2 Lite.")

        val named = if (givenName != null && givenSlot == null) list.filter { it.name.trim().equals(givenName, ignoreCase = true) } else emptyList()
        if (named.size > 1) throw Refused("Several IRs are called \"$givenName\", in slots ${named.joinToString { "${it.slot + 1}" }}. Ask the person which, and pass it as slot.")
        val slot = givenSlot ?: named.firstOrNull()?.slot ?: (0 until HxViewModel.IR_SLOTS).firstOrNull { n -> list.none { it.slot == n } }
            ?: throw Refused("All ${HxViewModel.IR_SLOTS} User IR slots are taken. Ask the person which to replace, and pass it as slot.")
        val whole = listOf(tone.title, picked.name.takeIf { it != tone.title }.orEmpty()).joinToString(" ").trim()
        val name = givenName ?: plain(whole, HxViewModel.IR_NAME_MAX).ifEmpty { "TONE3000" }
        val note = if (asked != null && name != asked.trim()) "The unit takes ${HxViewModel.IR_NAME_MAX} plain characters: \"$asked\" became \"$name\"." else ""
        val choices = (0 until HxViewModel.IR_SLOTS).map { n -> list.firstOrNull { it.slot == n }.let { Ask.Choice(n, it?.name.orEmpty(), it == null) } }

        return await(assistant().begin("import", key) { job ->
            // fetched and turned into what the block plays before anything is asked: one the unit cannot play asks nothing
            job.state = Job.DOWNLOADING
            val bytes = fromTone3000 { tone3000.download(picked) }
            val samples = try { if (capture) Nam.ir(Nam.read(String(bytes))) else Wav.ir(bytes) }
                catch (e: Nam.Refused) { throw Refused("The unit cannot play this capture: ${e.message}. Nothing was written.") }
                catch (e: Wav.Refused) { throw Refused("This file cannot be made into an IR: ${e.message}. Nothing was written.") }
                catch (e: RuntimeException) { throw Refused("This file could not be read. Nothing was written.") }
            if (job.cancelled) throw Refused("Cancelled: nothing was written.")
            val ask = Ask.Import(by, told(tone.title, 80), told(tone.creator, 40), told(tone.gear, 20), told(tone.license, 40), told(picked.name, 60), capture, choices, slot, name, note)
            if (!put(job, ask)) throw Refused("Not imported: the person did not allow it on the app's screen. Nothing was written. Do not ask again unless the person wants you to.")
            store(job, ask, samples, number, cell, b.model, index)
        })
    }

    private fun store(job: Job, ask: Ask.Import, samples: ByteArray, number: Int, cell: Int, blockModel: Int, index: Int): JSONObject {
        val to = ask.slot
        if (to !in 0 until HxViewModel.IR_SLOTS) throw Refused("Not imported: there is no such slot.")
        val name = plain(ask.name, HxViewModel.IR_NAME_MAX).ifEmpty { "TONE3000" }
        repeat(TRIES) {
            val there = onUnit(false, unitMs) { s -> irList(s).firstOrNull { it.slot == to } }
            if (there != null && !put(job, Ask.Replace(by, true, to, there.name, emptyList(), name, folder().absolutePath)))
                throw Refused("Not imported: IR slot ${to + 1} holds \"${there.name}\" and the person kept it. Nothing was written.")

            onUnit(true, writeMs) { s ->
                mayWrite()
                val open = s.current().preset == number && s.preset().blocks.any { it.cell == cell && it.model == blockModel }
                if (!open) throw Refused("Not imported: the open preset or the block changed meanwhile. Nothing was written.")
                if (irList(s).firstOrNull { it.slot == to } != there) return@onUnit null
                val copy = there?.let { old ->
                    val data = try { s.readIr(to) } catch (e: ProtocolException) {
                        if (e.limit != null) throw e; throw Refused("Not imported: the IR in slot ${to + 1} could not be read to be kept (${e.message}). Nothing was written.")
                    }
                    keep("ir-%03d-%s".format(to + 1, safe(old.name)), "wav", Wav.file(data.samples))
                }
                val kept = copy?.let { " The IR that was there is kept in replaced/${it.name}." }.orEmpty()
                job.write()
                try {
                    if (there != null) s.deleteIr(to)
                    s.sendIr(to, name, samples)
                } catch (e: ProtocolException) {
                    throw Refused("The unit did not confirm the IR in slot ${to + 1} (${e.message}). Check the app's IR list.$kept")
                } catch (e: RefusedException) {
                    throw Refused("The unit refused the IR: ${e.message}. Check IR slot ${to + 1}.$kept")
                }
                model.irsSeen(s.irs())
                if (ask.capture) app.kept("assistant").let { p -> p.edit().putStringSet(CAPTURES, p.getStringSet(CAPTURES, emptySet()).orEmpty() + s.irSumOf(samples).toString()).apply() }
                val pointed = try { model.pickHere(s, cell, index, to); true } catch (e: RefusedException) { false }
                val out = JSONObject().put("ok", true).put("imported", true).put("slot", to + 1).put("name", name).put("block", place(cell))
                    .put("block_plays_it", pointed).put("unsaved_edits", st.modified)
                    .put("note", "The IR is stored in the unit now. " + (if (pointed) "The preset points at it; the preset itself is not saved." else "The block was not pointed at it: set IR Select to ${to + 1}."))
                if (there != null) out.put("replaced", JSONObject().put("name", there.name).put("copy", "replaced/${copy!!.name}")
                    .put("restore", "In HXpad: pick the slot in an IR block and import that file from its data folder."))
                if (ask.note.isNotEmpty() || name != ask.name.trim()) out.put("name_note", ask.note.ifEmpty { "The unit takes ${HxViewModel.IR_NAME_MAX} plain characters: the name is \"$name\"." })
                if (st.demo) out.put("demo", true)
                out
            }?.let { return it }
        }
        throw Refused("Not imported: IR slot ${to + 1} kept changing while the person was asked. Nothing was written.")
    }

    // ---- asking, waiting, keeping

    /** The same call as one under way, or an import just done: its answer, so nothing is asked or written twice. */
    fun already(action: String, a: JSONObject): JSONObject? = assistant().same(key(action, a))?.let(::await)

    private fun key(action: String, a: JSONObject) = action + a.keys().asSequence().sorted().joinToString("") { "|$it=${a.get(it)}" }

    private fun put(job: Job, ask: Ask): Boolean {
        if (job.cancelled) throw Refused("Cancelled: nothing was written.")
        job.state = Job.WAITING
        job.asks = ask
        val yes = assistant().ask(ask, askMs)
        job.asks = null
        if (job.cancelled) throw Refused("Cancelled: nothing was written.")
        return yes
    }

    /** The job's answer to the call that started it: done, refused, or still under way. */
    private fun await(job: Job): JSONObject {
        // the unit and TONE3000 were read before this: what is left of the call's minute is less than for job_status
        job.done.await(minOf(callMs, if (job.action == "import") IMPORT_WAIT_MS else SAVE_WAIT_MS), java.util.concurrent.TimeUnit.MILLISECONDS)
        return when (job.state) {
            Job.DONE -> JSONObject(job.result.toString()).put("state", Job.DONE)
            Job.NOT_DONE, Job.CANCELLED -> throw Refused(job.error)
            else -> waiting(job)
        }
    }

    private fun waiting(job: Job) = JSONObject().put("job", job.id).put("action", job.action).put("state", job.state)
        .put("note", if (job.state == Job.WAITING) "The person is being asked on HXpad's screen. Tell them, then call job_status. Nothing is written until they answer."
            else "Under way: call job_status. Do not start it again.")

    fun status(a: JSONObject): JSONObject {
        val job = assistant().job(a.optString("job")) ?: throw Refused("There is no such job.")
        job.done.await(callMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        return when (job.state) {
            Job.DONE -> JSONObject(job.result.toString()).put("job", job.id).put("action", job.action).put("state", job.state)
            Job.NOT_DONE, Job.CANCELLED -> JSONObject().put("job", job.id).put("action", job.action).put("state", job.state).put("message", job.error)
            else -> waiting(job)
        }
    }

    fun cancel(a: JSONObject): JSONObject {
        val job = assistant().job(a.optString("job")) ?: throw Refused("There is no such job.")
        if (!job.cancel()) return JSONObject().put("job", job.id).put("state", job.state)
            .put("cancelled", false).put("note", if (job.active) "The unit is being written already: it is not stopped half way. Call job_status." else "It had ended already.")
        assistant().withdraw(job.asks)
        job.done.await(unitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        return JSONObject().put("job", job.id).put("state", job.state).put("cancelled", true).put("note", "Nothing was written.")
    }

    /** The session as it was asked, with its failures in words. */
    private fun <T> onUnit(writes: Boolean, ms: Long, work: (Session) -> T): T = try { model.onSession(writes, ms, work) }
        catch (e: HxViewModel.NoSession) { throw Refused("The session with the unit ended" + if (writes) " while writing: check the app's screen for what was stored." else ".") }
        catch (e: ProtocolException) { throw Refused("The unit did not answer as expected (${e.message})." + if (writes) " Check the app's screen for what was stored." else "") }
        catch (e: RefusedException) { throw Refused("The unit refused it: ${e.message}") }

    private fun mayWrite() {
        val s = st
        if (!s.runs.known) throw Refused("Nothing was written: this unit runs a firmware HXpad does not know.")
        if (s.working || s.restoring || UnitWork.running.value > 1 || s.unfinishedMove > 0) throw Refused("Nothing was written: HXpad is at work on the unit.")
    }

    private fun folder() = File(if (st.demo) app.cacheDir else app.filesDir, "replaced")

    /** What is about to be replaced, kept and read back before the write. */
    private fun keep(name: String, type: String, bytes: ByteArray): File {
        val file = runCatching {
            val dir = folder().apply { mkdirs() }
            var f = File(dir, "$name.$type"); var n = 2
            while (f.exists()) f = File(dir, "$name ($n).$type").also { n++ }
            f.writeBytes(bytes)
            f.takeIf { it.readBytes().contentEquals(bytes) }
        }.getOrNull()
        return file ?: throw Refused("Nothing was written: a copy of what is there could not be kept on this computer.")
    }

    private fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(31).ifEmpty { "unnamed" }

    companion object {
        /** how many empty preset slots are read for and suggested */
        private const val SUGGESTED = 6
        /** and how many slots under an empty slot's name are read at most looking for them */
        private const val LOOKED = 30
        private const val TRIES = 3
        private const val IMPORT_WAIT_MS = 15_000L
        private const val SAVE_WAIT_MS = 35_000L
        const val PRESET_NAME = 16
        private const val CAPTURES = "captures"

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
