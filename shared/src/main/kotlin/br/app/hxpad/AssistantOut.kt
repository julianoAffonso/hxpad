package br.app.hxpad

import br.app.hxpad.AssistantStore.Companion.label
import br.app.hxpad.AssistantStore.Companion.plain
import br.app.hxpad.AssistantStore.Companion.told
import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.Uri
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import br.app.hxpad.core.NotAppliedException
import br.app.hxpad.core.NotTakenException

/**
 * Files in and out, for an assistant: what the app's screen exports (a preset, the setlist, an IR, a backup) to a new file, and a
 * preset file of this computer brought in. A file goes to the folder the person named in the conversation, or to Downloads, and
 * never over one that exists; it is read back and understood before it is said to be done. Restoring a whole backup is not here.
 */
internal class AssistantOut(private val on: AssistantTools, private val model: HxViewModel, private val files: AssistantFiles,
                            private val assistant: () -> Assistant) {
    private val st get() = model.state.value
    private val app: Application get() = model.getApplication()
    private val store get() = on.store

    val tools = listOf(
        Tool("export_file", "Export to a file", "Writes a new file on this computer with what the unit keeps: a stored preset (.hxp or HX Edit's .hlx), every preset as a setlist " +
            "(.hls or .hlb), a User IR (.wav) or a whole backup (.zip). Into the folder the person named, else into Downloads; the answer says where. No file is overwritten. " +
            "A preset is exported as stored: unsaved edits are not in it. If it returns state writing, call job_status.",
            Tool.Kind.EDIT, Takes().one("what", listOf("preset", "setlist", "ir", "backup"), "What to export.")
                .whole("number", 0..999, "The preset's number (0 is the first), or the IR's slot (1 up). Needed for preset and ir.", must = false)
                .one("format", listOf("hxp", "hlx", "hls", "hlb"), "preset: hxp (default) or hlx. setlist: hls (default) or hlb.", must = false)
                .text("folder", 4096, "The whole path of a folder that exists, only if the person named one.", must = false)
                .text("name", 80, "The file's name without extension, if the person gave one.", must = false)) { a -> export(a) },
        Tool("import_preset", "Import a preset file", "Brings a preset file (.hxp or .hlx) of this computer into the unit, by the whole path the person gave. " +
            "Without slot: into the open preset, not saved, one step of undo (changes not saved in snapshots 4 to 9 are lost). With slot (.hxp only): stored in that position, once the person " +
            "said yes in the conversation (answer_question), what was there kept by HXpad first (restore_kept_copy); not undone by undo. An .hlx goes into the open preset, then save_preset.",
            Tool.Kind.LOSES, Takes().preset().text("path", 4096, "The file's whole path.")
                .whole("slot", 0..999, "Only the position the person said (0 is the first).", must = false)
                .text("name", 40, "With slot: the preset's name. Without it, the file's. 16 plain characters.", must = false)) { a -> import(a) },
    )

    // ---- out

    /** What is to be written: [name] the file's; [write] asks the app for it; [wrong] says it did not come out. */
    private class Out(val name: String, val type: String, val write: (Uri) -> Unit, val wrong: (ByteArray) -> Boolean)

    private fun export(a: JSONObject): JSONObject {
        store.already("export_file", a)?.let { return it }
        val s = on.ready()
        on.busy(s)?.let { throw Refused("Nothing was done: $it.") }
        assistant().running?.let { throw Refused("Nothing was done: HXpad is still ${it.doing} (see job_status, or job_cancel).") }
        on.settle()
        val out = out(a, a.getString("what"))
        val given = a.optString("folder").trim()
        val folder = if (given.isNotEmpty()) files.folderToWrite(given) else downloads().let { d ->
            if (!d.isDirectory) throw Refused("There is no Downloads folder here: ask the person for a folder.")
            files.folderToWrite(d.absolutePath)
        }
        fun at(n: Int) = folder.resolve(if (n < 2) "${out.name}.${out.type}" else "${out.name} ($n).${out.type}")
        fun taken(p: Path) = Files.exists(p, LinkOption.NOFOLLOW_LINKS)
        // a name the person gave is that one or none; HXpad's own is numbered
        if (a.has("name") && taken(at(1))) throw exists(at(1))
        return store.await(assistant().begin(store.who, "export_file", store.key("export_file", a)) { job ->
            job.write()
            val said = model.takeSaid()
            try {
                val target = if (a.has("name")) at(1) else (1..NUMBERED).map(::at).firstOrNull { !taken(it) } ?: throw exists(at(1))
                write(out, target).put("ok", true).also { if (st.demo) it.put("demo", true) }
            } finally { model.giveBack(said) }
        })
    }

    private fun exists(target: Path) = Refused("There is a file ${target.fileName} in that folder already, and no file is overwritten. Give another name.")

    private fun out(a: JSONObject, what: String): Out {
        val format = a.optString("format")
        fun formats(vararg of: String) = format.ifEmpty { of[0] }.also { if (it !in of) throw Refused("A $what is written as ${of.joinToString(" or ")}.") }
        fun number(): Int = if (a.has("number")) AssistantStore.whole(a, "number") else throw Refused("\"number\" is missing: which ${if (what == "ir") "IR slot" else "preset"}?")
        val asked = if (a.has("name")) a.getString("name") else null
        fun name(own: String): String {
            val n = (asked ?: own).replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().trimStart('.').trim().trimEnd('.')
            if (asked != null && n != asked.trim()) throw Refused("A file's name is letters without accents, digits, spaces, _ . and -, and does not start with a dot.")
            return n.ifEmpty { what }
        }
        return when (what) {
            "preset" -> {
                val n = number()
                val names = st.names
                if (n !in names.indices) throw Refused("The presets are numbered 0 to ${names.lastIndex}.")
                val type = formats("hxp", "hlx")
                val hlx = type == "hlx"
                Out(name("%03d %s".format(n, names[n].replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().ifEmpty { "preset" })), type, { model.exportPresetAt(it, n, hlx) }) { bytes ->
                    runCatching { if (hlx) br.app.hxpad.core.Hlx.read(String(bytes)) else Preset.decode(bytes) }.isFailure
                }
            }
            "setlist" -> {
                val type = formats("hls", "hlb")
                Out(name("HXpad"), type, { model.exportSetlistAt(it, type == "hlb") }) { bytes -> runCatching { br.app.hxpad.core.Hls.open(String(bytes))!! }.isFailure }
            }
            "ir" -> {
                formats("wav")
                val slot = number()
                if (slot !in 1..HxViewModel.IR_SLOTS) throw Refused("The User IR slots are numbered 1 to ${HxViewModel.IR_SLOTS}.")
                val list = store.onUnit(false) { s -> s.irsRead()?.also(model::irsSeen) } ?: throw Refused("The unit did not give its User IR list. Nothing was done.")
                val ir = list.firstOrNull { it.slot == slot - 1 } ?: throw Refused("User IR slot $slot is empty.")
                Out(name(ir.name.replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().ifEmpty { "IR $slot" }), "wav", { model.exportIrAt(it, slot - 1, ir.name) }) { bytes ->
                    bytes.size <= 44 || String(bytes, 0, 4) != "RIFF"
                }
            }
            else -> {
                formats("zip")
                if (a.has("number")) throw Refused("A backup is of everything: it takes no number.")
                Out(name("hx-stomp-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())), "zip", { model.clearBackupResult(); model.backup(it) }) { bytes ->
                    !st.backupResult.startsWith("ok") || runCatching { Backup.open(bytes) }.isFailure
                }
            }
        }
    }

    /** The file is made empty, which fails over one that is there, and then filled by the app's own export. */
    private fun write(out: Out, target: Path): JSONObject {
        try { Files.createFile(target) } catch (e: FileAlreadyExistsException) { throw exists(target) }
        catch (e: IOException) { throw Refused("Not written: no file can be made in that folder.") }
        catch (e: SecurityException) { throw Refused("Not written: the system does not let HXpad write in that folder.") }
        var good = false
        try {
            out.write(Uri.fromFile(target.toFile()))
            await()
            val bytes = if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) Files.readAllBytes(target) else ByteArray(0)
            if (bytes.isEmpty() || out.wrong(bytes)) throw Refused("Not written: ${assistant().homely(st.notice.ifEmpty { st.backupResult.ifEmpty { "the file did not come out as it should." } })}")
            good = true
            val o = JSONObject().put("written", true).put("file", assistant().homely(target.toString())).put("bytes", bytes.size)
            if (out.type == "zip") st.backupResult.substringAfter('\n', "").takeIf { it.isNotEmpty() }?.let { o.put("missed", it).put("warning", "Some things could not be read and are not in the backup.") }
            else if (st.notice.isNotEmpty()) o.put("app_says", assistant().homely(st.notice))
            return o
        } finally {
            // only the file made here, when it did not come out
            if (!good) runCatching { Files.deleteIfExists(target) }
        }
    }

    /** Until the session is done with what was asked of it: a setlist or a backup reads the whole unit. */
    private fun await() {
        val done = CountDownLatch(1)
        if (!model.afterAsked(false) { done.countDown() }) throw Refused("The session with the unit ended: no file was written.")
        val until = System.currentTimeMillis() + LONG_MS
        while (!done.await(100, TimeUnit.MILLISECONDS)) {
            if (st.link != Link.Connected) throw Refused("The session with the unit ended: no file was written.")
            if (System.currentTimeMillis() > until) throw Refused("The unit is taking too long. Check the app's screen.")
        }
    }

    // ---- in

    private fun import(given: JSONObject): JSONObject {
        val file = files.presetFile(given.getString("path"))
        // the same file changed since is another import, not one done already
        val a = JSONObject(given.toString()).put("stamp", file.stamp)
        store.already("import_preset", a)?.let { return it }
        val hlx = given.getString("path").trim().endsWith(".hlx", ignoreCase = true)
        val bytes = file.bytes()
        val preset = if (hlx) null else runCatching { Preset.decode(bytes) }.getOrNull()
        val good = if (hlx) runCatching { val text = String(bytes); br.app.hxpad.core.Hls.open(text) == null && br.app.hxpad.core.Hlx.read(text).let { true } }.getOrDefault(false) else preset != null
        if (!good) throw Refused("This file is not a preset HXpad can read: a setlist or a backup is not imported from here.")
        if (!a.has("slot")) {
            if (a.has("name")) throw Refused("name goes with slot: the open preset keeps its own until it is saved.")
            return intoOpen(a, bytes, if (hlx) "hlx" else "hxp", file)
        }
        if (hlx) throw Refused("An .hlx is built in the open preset: import it without slot, then use save_preset.")
        val slot = AssistantStore.whole(a, "slot")
        return intoSlot(a, slot, bytes, preset!!, "import_preset", app.getString(R.string.assistant_put_title), file.name.replace(Regex("^\\d{3} "), ""), "imported") { name ->
            app.getString(R.string.assistant_put_step, file.shown, label(slot), name)
        }
    }

    private fun intoOpen(a: JSONObject, bytes: ByteArray, type: String, file: AssistantFiles.Local): JSONObject {
        // what was checked is what is read, whatever becomes of the person's file meanwhile
        val copy = File(app.cacheDir, "assistant-import.$type")
        val done = app.getString(R.string.import_done)
        try {
            return on.edit(a, { _ ->
                copy.writeBytes(bytes)
                // refused where a copy would not hold the edits, as before another preset is opened
                if (model.state.value.editsHidden) store.onUnit(false) { s -> store.edits(s) }
                model.importPreset(Uri.fromFile(copy))
            }) { s -> s.notice.startsWith(done) }.put("imported", told(file.name, 80)).put("saved", false)
                .also { o -> o.opt("warning")?.let { o.remove("warning"); o.put("app_says", it) } }
        } finally { copy.delete() }
    }

    private data class There(val name: String, val doc: List<Byte>, /** the open preset's, which the write drops; null: none */ val edits: List<Byte>?)

    /**
     * A preset document stored in a position, once the person said yes: a file's, or a copy HXpad kept ([AssistantKept]).
     * [own] is its name when none is given, [step] the question's first line for the name it gets, [done] the answer's word.
     */
    internal fun intoSlot(a: JSONObject, slot: Int, bytes: ByteArray, preset: Preset, action: String, title: String, own0: String, done: String, step: (String) -> String): JSONObject {
        on.ready(edit = true)
        on.settle()
        if (a.has("preset")) on.openAs(a, st)
        if (slot !in st.names.indices) throw Refused("The preset slots are numbered 0 to ${st.names.lastIndex}.")
        try { st.runs.require(preset) } catch (e: Exception) { throw Refused("This unit cannot hold that preset: ${e.message}. Nothing was written.") }
        val asked = if (a.has("name")) a.getString("name") else null
        val name = plain(asked ?: own0, AssistantStore.PRESET_NAME).ifEmpty { if (asked != null) throw Refused("A preset's name is 1 to ${AssistantStore.PRESET_NAME} plain characters.") else "Preset" }
        val own = st.preset
        val open = "${label(st.preset)} ${told(st.name, 40)}"
        fun empty(t: There) = (t.name.isBlank() || t.name.trim() == HxbRestore.NEW) &&
            runCatching { Preset.decode(t.doc.toByteArray()).let { p -> p.blocks.isEmpty() && p.controllers.isEmpty() && p.commands.all { it.type == 0 } && p.switches.all { it.custom.isBlank() } } }.getOrDefault(false)
        return store.plan(action, a,
            shown = { s ->
                val there = s.stored(slot) ?: throw Refused("Position ${label(slot)} could not be read, so it counts as taken. Nothing was written.")
                There(s.presetNames()[slot], there.toList(), store.edits(s)?.toList())
            },
            ask = { t ->
                val loses = ArrayList<String>()
                if (!empty(t)) {
                    val blocks = runCatching { Preset.decode(t.doc.toByteArray()).blocks.sortedBy { it.cell }.joinToString { "${AssistantStore.place(it.cell)} ${on.name(it.model)}" } }.getOrDefault("")
                    loses += app.getString(R.string.assistant_put_holds, "${label(slot)} \"${told(t.name, 40)}\"", blocks.ifEmpty { app.getString(R.string.assistant_no_blocks) })
                }
                if (t.edits != null) loses += app.getString(R.string.assistant_put_unsaved, open)
                Ask.Plan(title,
                    listOf(step(name), app.getString(R.string.assistant_put_stays, label(slot))),
                    loses, loses.isNotEmpty())
            },
        ) { _, at, t ->
            // the write keeps the open preset's edits itself ([HxViewModel.keepOpenEdits])
            model.keptEdits = null
            val mark = model.kept.mark()
            fun copy() = model.kept.since(mark).firstOrNull { it != model.keptEdits }
            fun kept() = copy()?.let { " What position ${label(slot)} held is ${store.keptAs(it)}." }.orEmpty() +
                model.keptEdits?.let { " The edits of the open preset are ${store.keptAs(it)}." }.orEmpty()
            val unsure = "position ${label(slot)} may hold what it had or the file's preset. Tell the person to look at it."
            // however it ends, where the copies are is told
            val arrived = try {
                store.onUnit(true, WRITE_MS, at) { s ->
                    store.mayWrite(s, at)
                    if (s.stored(slot)?.toList() != t.doc) throw Refused("Nothing was written: position ${label(slot)} changed meanwhile.")
                    if (store.edits(s)?.toList() != t.edits) throw Refused("Nothing was written: the open preset was edited meanwhile, and that would be lost.")
                    model.putPreset(s, slot, name, bytes)
                }
            } catch (e: Refused) { throw Refused(e.message + kept())
            } catch (e: NotTakenException) { throw Refused("The unit did not take it: $unsure${kept()}")
            } catch (e: NotAppliedException) { throw Refused("The unit did not take it: $unsure${kept()}") }
            if (!arrived || st.names.getOrNull(slot) != name) throw Refused("The unit did not confirm it: $unsure${kept()}")
            JSONObject().put(done, true).put("preset", slot).put("label", label(slot)).put("name", name).put("open_preset", st.preset)
                .also { o -> copy()?.let { o.put("replaced", store.replaced(t.name, it)) } }
                .also { o -> model.keptEdits?.let { o.put("edits_kept", it.name) } }
                .also { o -> if (asked != null && name != asked.trim()) o.put("name_note", "The unit takes ${AssistantStore.PRESET_NAME} plain characters: the name is \"$name\".") }
        }
    }

    companion object {
        /** where a file goes when the person named no folder; a test gives its own */
        @Volatile internal var downloads: () -> File = { File(System.getProperty("user.home"), "Downloads") }
        /** how far the app's own names are numbered before it gives up */
        private const val NUMBERED = 99
        const val LONG_MS = 15 * 60_000L
        const val WRITE_MS = 90_000L
    }
}
