package br.app.hxpad

import br.app.hxpad.core.Mp
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * The unit's Global Settings, those the app's own screen lets a person change, and what of the app itself an assistant may ask:
 * the demonstration, and another try at connecting. A change of settings is asked and written as a change of a hold is
 * ([AssistantSettings.change]): one question for the whole request, with what each is and what it becomes.
 */
internal class AssistantUnit(private val on: AssistantTools, private val model: HxViewModel, private val settings: AssistantSettings,
                             private val assistant: () -> Assistant) {
    private val st get() = model.state.value

    val tools = listOf(
        Tool("get_global_settings", "Read the unit's settings", "The Global Settings of the whole HX Stomp, as the app's own screen has them, by page, with what each takes. " +
            "Read from the unit now.", Tool.Kind.READ, Takes().text("page", 40, "Only this page, e.g. Ins/Outs, Preferences, MIDI/Tempo, Global EQ.", must = false)) { a ->
            on.ready(); on.settle(); read(a)
        },
        Tool("set_global_settings", "Change the unit's settings", "Changes Global Settings, which apply to ALL presets: 1 to $MOST in one call, one question for the person, " +
            "asked in the conversation (answer_question), with each before and after. Not undone by undo: to go back, set the former values (returned as before). Use the names and options " +
            "get_global_settings tells. What holding FS1 to FS5 does is set_footswitch_hold's.",
            Tool.Kind.LOSES, Takes().each("settings", MOST, Takes().text("name", 40, "The setting's name, as get_global_settings told it.")
                .value("value", "One of its options' names, a number within its min and max, or true or false."), "What to change.")) { a ->
            on.ofTheUnit("set_global_settings", a, ::change)
        },
        Tool("app_control", "The demonstration and the connection", "try_demo: the app with a made-up HX Stomp, only while none is connected. leave_demo: out of it (what was " +
            "changed there is dropped). reconnect: the app's \"Try again\", when it has no session with the unit. See status for how things are.",
            Tool.Kind.EDIT, Takes().one("action", listOf("try_demo", "leave_demo", "reconnect"), "What to do.")) { a -> app(a.getString("action")) },
    )

    private fun read(a: JSONObject): JSONObject {
        settings.known()
        val all = settings.all()
        val pages = all.map { it.page }.distinct()
        val page = a.optString("page").trim().ifEmpty { null }?.let { g -> pages.firstOrNull { p -> model.labels.spellings(p).any { plain(it) == plain(g) } } ?: throw Refused("The pages are: ${pages.joinToString(", ")}.") }
        val list = all.filter { page == null || it.page == page }
        val values = settings.read(list.map { it.id })
        val out = JSONObject()
        for ((p, of) in list.groupBy { it.page }) {
            val rows = of.mapNotNull { d -> values[d.id]?.let { v -> about(d, v) } }
            if (rows.isNotEmpty()) out.put(p, JSONArray(rows))
        }
        return JSONObject().put("pages", out).also { if (st.demo) it.put("demo", true) }
    }

    private fun about(d: Settings.Def, v: Mp): JSONObject {
        val o = JSONObject().put("name", d.name).put("shown", settings.shown(d, v))
        model.labels(d.name).takeIf { it != d.name }?.let { o.put("name_on_screen", it) }
        if (d.options.isNotEmpty()) o.put("options", JSONArray(d.options.map { it.second }))
        else if (v !is Mp.Bool) { d.min?.let { o.put("min", it.toDouble()) }; d.max?.let { o.put("max", it.toDouble()) } }
        when {
            Settings.locked(d, st.writesOwnSettings) || d.id in NOT_FROM_HERE -> o.put("can_change", false)
            d.id in AssistantSettings.HOLD_IDS -> o.put("change_with", "set_footswitch_hold")
        }
        return o
    }

    private fun find(given: String): Settings.Def {
        val g = plain(given)
        val list = settings.all()
        return list.filter { plain(it.name) == g }.ifEmpty { list.filter { d -> model.labels.spellings(d.name).any { plain(it) == g } } }.singleOrNull()
            ?: throw Refused("HXpad knows no setting \"${AssistantStore.told(given, 40)}\" on this unit. Call get_global_settings and use its name.")
    }

    /** What was asked, in the type the unit keeps that setting in; only what its own menu offers. */
    private fun value(d: Settings.Def, held: Mp, given: Any): Mp {
        if (d.options.isNotEmpty()) {
            val g = plain(if (given is Boolean) (if (given) "On" else "Off") else given.toString())
            val option = d.options.firstOrNull { plain(it.second) == g } ?: d.options.filter { o -> model.labels.spellings(o.second).any { plain(it) == g } }.singleOrNull()
                ?: throw Refused("\"${d.name}\" is one of: ${d.options.joinToString(", ") { it.second }}.")
            return if (held is Mp.Bool || held is Mp.Int) typed(held, option.first) else throw Refused("\"${d.name}\" cannot be changed from here.")
        }
        if (held is Mp.Bool) return Mp.Bool(given as? Boolean ?: throw Refused("\"${d.name}\" is on or off: give true or false."))
        val x = (given as? Number)?.toFloat()?.takeIf { !it.isNaN() && !it.isInfinite() } ?: throw Refused("\"${d.name}\" takes a number.")
        val lo = d.min; val hi = d.max
        if (lo == null || hi == null || x < lo || x > hi) throw Refused("\"${d.name}\" goes from $lo to $hi.")
        return when (held) {
            is Mp.F32 -> Mp.F32(if (d.id == HxViewModel.VOLUME) x / 100f else x)
            is Mp.Int -> if (x == Math.round(x).toFloat()) held.copy(value = x.toLong()) else throw Refused("\"${d.name}\" takes a whole number.")
            else -> throw Refused("\"${d.name}\" cannot be changed from here.")
        }
    }

    private fun change(a: JSONObject, at: AssistantStore.At): JSONObject {
        settings.known()
        val given = a.getJSONArray("settings")
        val asked = (0 until given.length()).map { given.getJSONObject(it).let { o -> find(o.getString("name")) to o.get("value") } }
        asked.groupBy { it.first.id }.values.firstOrNull { it.size > 1 }?.let { throw Refused("\"${it[0].first.name}\" is given twice.") }
        for ((d, _) in asked) {
            if (d.id in AssistantSettings.HOLD_IDS) throw Refused("\"${d.name}\" is what holding a footswitch does: use set_footswitch_hold.")
            if (d.id in NOT_FROM_HERE) throw Refused("\"${d.name}\" is not changed by an assistant: it is about the USB cable the app talks through. The person can change it on the app.")
            if (Settings.locked(d, st.writesOwnSettings)) throw Refused("\"${d.name}\" can only be changed on the unit itself.")
        }
        val held = settings.read(asked.map { it.first.id })
        // all are looked at before anything is asked: one that does not fit changes nothing
        val writes = asked.map { (d, g) -> val v = held[d.id] ?: throw Refused("This unit does not tell its \"${d.name}\", so it is not changed."); AssistantSettings.Write(d, v, value(d, v, g)) }
            .filter { !settings.same(it.before, it.after) }
        if (writes.isEmpty()) return JSONObject().put("ok", true).put("changed", false).put("note", "It is like that already: nothing was asked or written.")
        val ask = Ask.Settings(writes.map { Holds.Change(it.def.id, 0, it.def.name, settings.shown(it.def, it.before), settings.shown(it.def, it.after)) }, null,
            // FS3 up given a function of the unit no longer do what presets give them
            writes.mapNotNull { w -> (3..10).firstOrNull { Holds.functionId(it) == w.def.id } })
        return settings.change("set_global_settings", a, at, ask, writes, writes.map { it.def.id }, { true }) { now ->
            JSONObject().put("settings", JSONArray(writes.map { w -> JSONObject().put("name", w.def.name).put("before", settings.shown(w.def, w.before)).put("now", settings.shown(w.def, now.getValue(w.def.id))) }))
        }
    }

    // ---- the app itself

    private fun app(action: String): JSONObject {
        assistant().running?.let { throw Refused("Nothing was done: HXpad is still ${it.doing} (see job_status, or job_cancel).") }
        on.busy(st)?.let { throw Refused("Nothing was done: $it.") }
        if (UnitWork.firmware.value > 0 || UnitWork.away.value) throw Refused("Nothing was done: the unit is taken by a firmware install or by a device through the remote control.")
        when (action) {
            "leave_demo" -> {
                if (!st.demo) throw Refused("The app is not in the demonstration.")
                model.leaveDemo()
                await { !st.demo && st.link != Link.Connecting }
            }
            "try_demo" -> {
                if (st.demo) throw Refused("The app is in the demonstration already.")
                if (st.link == Link.Connected || st.link == Link.Connecting) throw Refused("An HX Stomp is connected: the demonstration is for when none is.")
                model.connectDemo()
                await { st.demo && st.link == Link.Connected }
                if (!st.demo) throw Refused("The demonstration did not start.")
            }
            else -> {
                if (st.link == Link.Connected) throw Refused("HXpad is connected already.")
                if (st.link != Link.Connecting) model.retry()
                await { st.link != Link.Connecting }
            }
        }
        val s = st
        return JSONObject().put("ok", true).put("connection", s.link.name).put("demo", s.demo).also { o -> if (s.error.isNotEmpty()) o.put("app_says", s.error) }
    }

    private fun await(done: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < until) Thread.sleep(30)
    }

    private companion object {
        /** how many settings one question may be about */
        const val MOST = 12
        /**
         * USB MIDI (11): what turning it does to the cable the app and the assistant's edits go through is not measured, so the
         * person alone turns it
         */
        val NOT_FROM_HERE = setOf(11)
        const val WAIT_MS = 10_000L

        fun plain(text: String) = text.trim().lowercase(Locale.ROOT)
    }
}
