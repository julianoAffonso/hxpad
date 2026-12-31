package br.app.hxpad

import org.json.JSONArray
import org.json.JSONObject

/** No folder is named: on a phone nobody can open it, and on a computer its path has the person's account in it. */
private const val KEPT = "HXpad's kept copies, from where restore_kept_copy puts it back"

/** The question as the assistant is given it to put to the person: everything a yes would do, and what it would lose. */
internal fun Ask.told(model: HxViewModel): JSONObject {
    val o = JSONObject()
    fun lost(what: String, copy: Boolean) { o.put("lost", what); if (copy) o.put("copy_kept_first_in", KEPT) }
    fun holds(blocks: List<String>, commands: Int) = blocks.joinToString().ifEmpty { "no blocks" } + if (commands > 0) "; $commands Command Center commands" else ""
    fun empties(choices: List<Ask.Choice>, first: Int) = JSONArray(choices.filter { it.empty }.take(6).map { it.slot + first })
    fun Ask.Import.source(into: JSONObject) {
        into.put("bring", if (capture) "a NAM capture (it takes a User IR slot)" else "an IR").put("title", title)
        if (this.model.isNotEmpty() && this.model != title) into.put("model", this.model)
        if (file.isNotEmpty()) into.put("file", file) else into.put("maker", maker).put("gear", gear).put("licence", license)
        if (asked.isNotEmpty()) into.put("name_shortened_from", asked)
    }
    when (val ask = this) {
        is Ask.Save -> {
            val there = ask.choices.getOrNull(ask.slot)
            o.put("do", "save the open preset").put("preset", "%03d %s".format(ask.number, ask.was)).put("into_slot", ask.slot).put("under_the_name", ask.name)
            if (ask.asked.isNotEmpty()) o.put("name_shortened_from", ask.asked)
            if (ask.slot == ask.number && ask.ownHolds != null) lost("what this preset had before these edits: " + holds(ask.ownHolds, ask.ownCommands), true)
            else if (there?.empty == true) o.put("that_slot", "is empty")
            o.put("other_empty_slots", empties(ask.choices.filter { it.slot != ask.slot }, 0))
                .put("may_change", "They may say another slot or name: pass it with the yes. A slot that holds something is asked about then.")
        }
        is Ask.Import -> {
            o.put("do", "store it in the unit and point the block at it"); ask.source(o)
            o.put("into_ir_slot", ask.slot + 1).put("under_the_name", ask.name).put("other_empty_slots", empties(ask.choices.filter { it.slot != ask.slot }, 1))
                .put("may_change", "They may say another slot or name: pass it with the yes. A slot that holds something is asked about then.")
        }
        is Ask.Replace -> {
            o.put("do", if (ask.ir) "replace the IR in a slot" else "save the open preset over another one")
            ask.from?.source(o)
            o.put(if (ask.ir) "into_ir_slot" else "into_slot", if (ask.ir) ask.slot + 1 else ask.slot).put("under_the_name", ask.newName)
            lost("\"${AssistantStore.told(ask.there, 40)}\"" + if (ask.ir) ". Other presets may use this IR: they would then play the new one" else ": " + holds(ask.holds, ask.commands), ask.copy)
        }
        is Ask.Settings -> {
            val say = model.labels
            o.put("do", "change settings of the unit, for ALL presets")
            o.put("settings", JSONArray(ask.changes.map { JSONObject().put("name", say(it.name)).put("now", it.before?.let { b -> say(b) } ?: "?").put("becomes", say(it.after)) }))
            ask.hold?.let { h ->
                o.put("holding", "FS${h.n}").put("does_now", say(h.before)).put("will_do", say(h.after))
                if (h.perPreset) o.put("by_preset", "FS${h.via} does what each preset gives it")
                val also = h.shared.map { "holding FS$it also acts as FS${h.via}, so it will do the same" } +
                    (if (h.stops.isEmpty()) emptyList() else listOf("FS${h.via} will no longer act, in this preset, on ${h.stops.joinToString { AssistantStore.place(it) }}"))
                if (also.isNotEmpty()) o.put("also", JSONArray(also))
            }
            if (ask.functions.isNotEmpty()) o.put("other_presets", "what they give ${ask.functions.joinToString { "FS$it" }} may work differently")
            o.put("undo", "does not bring this back; the former values are returned")
        }
        is Ask.Plan -> {
            o.put("do", ask.title).put("steps", JSONArray(ask.steps))
            if (ask.loses.isNotEmpty()) { o.put("lost", JSONArray(ask.loses)); if (ask.copy) o.put("copy_kept_first_in", KEPT) }
            o.put("undo", "does not bring this back")
        }
        is Ask.Folder -> o.put("do", "see which IRs (.wav), NAM captures (.nam) and preset files (.hxp, .hlx) are in this folder and the ones inside it").put("folder", ask.folder)
            .put("means", "their names and sizes go to the AI service in use, until HXpad is closed; the files are not changed")
        is Ask.Pair, is Ask.SignIn -> Unit      // the app's own screen's
    }
    return o
}
