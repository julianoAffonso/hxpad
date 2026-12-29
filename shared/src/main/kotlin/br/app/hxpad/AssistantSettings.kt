package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Session
import java.util.Locale
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * The settings of the whole unit an assistant may read and ask to change: what holding a footswitch does ([Holds] works it out,
 * as for the screen), here, and the other Global Settings the app's screen offers ([AssistantUnit]). There is no way in by a bare
 * number: a setting is one the app's list for this firmware names, and its value one that list offers.
 *
 * Every change is asked of the person in the conversation, with what it is and what it becomes. What was shown is read again from the unit
 * right before the write, and nothing is written when it is another by then; each setting is read back after it, and when one
 * of several is not taken, those before it are put back.
 */
internal class AssistantSettings(private val model: HxViewModel, private val store: AssistantStore, private val assistant: () -> Assistant) {
    private val st get() = model.state.value
    private val defs get() = model.settingDefs
    private val holds get() = Holds(defs, st)

    /** One setting to be written, with the unit's texts for what it is and what it becomes. */
    class Write(val def: Settings.Def, val before: Mp, val after: Mp)

    fun known() { if (!st.runs.known) throw Refused("This unit runs a firmware HXpad does not know, so its settings are neither read nor changed from here.") }
    fun read(ids: Collection<Int>, at: AssistantStore.At? = null): Map<Int, Mp> = store.onUnit(false, at) { s -> model.readSettings(s, ids) }

    // ---- holding a footswitch

    private fun readHolds() {
        known()
        val there = defs.map { it.id }.filter { it in HOLD_READ }
        if (there.none { it in HOLD_IDS } || read(there).keys.none { it in HOLD_IDS })
            throw Refused("This HX Stomp's firmware has no hold functions: only a customised one (HXtra) with its long press does. Nothing can be read or changed here.")
    }

    private fun named(text: String) = JSONObject().put("name", text).put("shown", model.labels(text))

    fun footswitchHolds(): JSONObject {
        readHolds()
        val h = holds
        val o = JSONObject().put("footswitches", JSONArray((1..5).map { n -> told(h, n) }))
            .put("can_change", h.writable)
        h.text(Holds.HOLD_TIME)?.let { o.put("hold_time", it) }
        if (st.demo) o.put("demo", true)
        return o.put("note", "A hold set for all presets does the same in every one. scope per_preset: each preset says what it does; in_open_preset is what the open one gives it.")
    }

    private fun told(h: Holds, n: Int): JSONObject {
        val o = JSONObject().put("footswitch", n)
        when (val now = h.now(n)) {
            Holds.Unknown -> o.put("hold", "unknown")
            Holds.Idle -> o.put("hold", NOTHING).put("scope", "all_presets")
            is Holds.Function -> o.put("hold", now.text).put("shown", model.labels(now.text)).put("scope", "all_presets")
            is Holds.Through -> {
                o.put("acts_as", "FS${now.via}")
                if (now.stomp) {
                    val here = JSONObject().put("turns_on_and_off", JSONArray(now.cells.map(AssistantStore::place)))
                        .put("changes_values_of", JSONArray(now.values.distinct().map(AssistantStore::place)))
                    now.command?.let { here.put("sends", Commands.name(it.type)) }
                    o.put("hold", PER_PRESET).put("scope", "per_preset").put("in_open_preset", here)
                } else now.function?.let { o.put("hold", it).put("shown", model.labels(it)).put("scope", "all_presets") } ?: o.put("hold", "unknown")
            }
        }
        return o.put("offers", JSONArray(listOf(named(NOTHING)) + h.functions(n).map(::named) + if (h.perPreset(n, OWN) != null) listOf(named(PER_PRESET)) else emptyList()))
    }

    /** What was asked for a hold: the unit's name of the function, "Off" or [PER_PRESET]. */
    private fun wanted(h: Holds, n: Int, given: String): String {
        val g = plain(given)
        if (g in setOf(NOTHING, "off", "none")) return OFF
        if (g in setOf(PER_PRESET, "per_preset")) return PER_PRESET
        val offered = h.functions(n)
        return offered.firstOrNull { plain(it) == g } ?: offered.filter { f -> model.labels.spellings(f).any { plain(it) == g } }.singleOrNull()
            ?: throw Refused("\"${AssistantStore.told(given, 40)}\" is nothing a hold of FS$n can do on this unit. It offers: $NOTHING, ${offered.joinToString(", ")}, $PER_PRESET.")
    }

    private fun already(h: Holds, n: Int, f: String) = when (val now = h.now(n)) {
        Holds.Unknown -> false
        Holds.Idle -> f == OFF
        is Holds.Function -> now.text == f
        is Holds.Through -> if (now.stomp) f == PER_PRESET else now.function == f
    }

    private fun plan(h: Holds, n: Int, f: String) = when (f) { OFF -> h.off(n); PER_PRESET -> h.perPreset(n, OWN); else -> h.function(n, f) }

    /** what a hold does, in one word for the question: a function, "Off", or the footswitch each preset gives a job */
    private fun word(h: Holds, n: Int) = when (val now = h.now(n)) { Holds.Unknown -> "?"; Holds.Idle -> OFF; is Holds.Function -> now.text; is Holds.Through -> if (now.stomp) "FS${now.via}" else now.function ?: "?" }

    fun setHold(a: JSONObject, at: AssistantStore.At): JSONObject {
        val n = AssistantStore.whole(a, "footswitch")
        if (n !in 1..5) throw Refused("The footswitches are 1 to 5.")
        readHolds()
        val h = holds
        if (!h.writable) throw Refused("This firmware shows its hold functions and does not take a change of them over USB: the person can change it on the unit, in Global Settings, Footswitches.")
        val f = wanted(h, n, a.getString("function"))
        if (h.now(n) == Holds.Unknown) throw Refused("The unit did not tell what holding FS$n does now, so it is not changed.")
        if (already(h, n, f)) return told(h, n).put("ok", true).put("changed", false).put("note", "It is like that already: nothing was asked or written.")
        val p = plan(h, n, f)?.takeIf { it.changes.isNotEmpty() } ?: throw Refused("This unit cannot give that to a hold of FS$n.")
        val writes = p.changes.map { c ->
            if (c.id !in HOLD_WRITTEN) throw Refused("Nothing was done: that would change a setting the assistant may not.")
            Write(defs.first { it.id == c.id }, st.settings.getValue(c.id), h.value(c)!!)
        }
        val before = told(h, n)
        val ask = Ask.Settings(p.changes, Ask.Hold(n, word(h, n), if (f == PER_PRESET) "FS${p.via}" else f, p.via, f == PER_PRESET, p.shared, p.stops),
            p.changes.mapNotNull { c -> (6..10).firstOrNull { Holds.functionId(it) == c.id } })
        // the question tells what else is touched: with that no longer so, it was about something else
        return change("set_footswitch_hold", a, at, ask, writes, HOLD_READ.filter { id -> defs.any { it.id == id } }, { plan(holds, n, f) == p }) {
            val now = holds
            if (!already(now, n, f)) throw Refused("The unit took the settings, and holding FS$n still does something else. Call get_footswitch_holds and tell the person.")
            told(now, n).also { it.remove("offers") }.put("before", before.also { it.remove("offers") })
        }
    }

    // ---- asked, looked at again, written, read back

    fun same(a: Mp?, b: Mp?) = if (a is Mp.F32 && b is Mp.F32) abs(a.value - b.value) <= 1e-4f * maxOf(1f, abs(b.value)) else number(a).let { it != null && it == number(b) }

    /** Through the view model's own call, the one the screens use. */
    private fun send(w: Write, v: Mp) = if (w.def.id == HxViewModel.VOLUME) model.setVolume((v as Mp.F32).value) else model.setSetting(w.def.id, v)

    /** The setting the app has for the VOLUME level: it is on the top bar, not in the unit's menu. */
    private val volume = Settings.Def(HxViewModel.VOLUME, "Ins/Outs", VOLUME_NAME, "float", 0f, 100f, emptyList(), false)
    fun all() = defs + volume

    fun shown(d: Settings.Def, v: Mp): String = number(v)?.let { n -> d.options.firstOrNull { it.first == n }?.second } ?: when (v) {
        is Mp.F32 -> if (d.id == HxViewModel.VOLUME) "${Math.round(v.value * 100)}%" else shown(v.value, d.min ?: v.value, d.max ?: v.value)
        is Mp.Bool -> if (v.value) "On" else "Off"
        is Mp.Int -> v.value.toString()
        else -> "?"
    }

    fun change(action: String, a: JSONObject, at: AssistantStore.At, ask: Ask.Settings, writes: List<Write>, watched: List<Int>, still: () -> Boolean, done: (Map<Int, Mp>) -> JSONObject): JSONObject {
        val shown = watched.associateWith { st.settings[it] ?: writes.firstOrNull { w -> w.def.id == it }?.before }
        return store.await(assistant().begin(store.who, action, store.key(action, a)) { job ->
            if (!store.put(job, ask, at)) throw Refused("Not changed: the person did not say yes, or did not answer. Nothing was written. Do not ask again unless the person wants you to.")
            store.onUnit(false, at) { s: Session ->
                store.mayWrite(s, at)
                val now = model.readSettings(s, watched)
                val other = watched.firstOrNull { shown[it] != null && !same(shown[it], now[it]) }
                if (other != null || !still()) throw Refused("Not changed: " + (other?.let { id -> "\"${all().first { it.id == id }.name}\"" } ?: "what the open preset gives these footswitches") +
                    " changed while the person was being asked, so what they said yes to is no longer how things are. Nothing was written. Read it again, tell the person, and ask only if they still want it.")
            }
            job.write()
            val said = model.takeSaid()
            try {
                for ((i, w) in writes.withIndex()) {
                    send(w, w.after)
                    val now = after(at, listOf(w.def.id))[w.def.id]
                    if (same(now, w.after)) continue
                    val why = st.message
                    for (back in writes.take(i + 1).reversed()) if (!same(after(at, listOf(back.def.id))[back.def.id], back.before)) send(back, back.before)
                    val left = after(at, writes.map { it.def.id }).let { v -> writes.filter { !same(v[it.def.id], it.before) }.map { it.def.name to v[it.def.id] } }
                    throw Refused("The unit did not take \"${w.def.name}\"${if (why.isEmpty()) "" else " ($why)"}. " + if (left.isEmpty()) "Nothing is changed: every setting is as it was, read back from the unit."
                        else "These are not as they were: ${left.joinToString { (name, v) -> name + (v?.let { x -> " (" + shown(all().first { it.name == name }, x) + ")" } ?: "") }}. Tell the person.")
                }
                done(after(at, writes.map { it.def.id })).put("ok", true).put("changed", true).also { if (st.demo) it.put("demo", true) }
            } finally { model.giveBack(said) }
        })
    }

    /** What the unit says after a write. The preset may have been left by then, or loaded again by the setting itself; the session may not. */
    private fun after(at: AssistantStore.At, ids: List<Int>): Map<Int, Mp> {
        val gone = "The session with the unit ended while its settings were being written: some may have changed. Tell the person to check them."
        if (!model.sameSession(at.visit)) throw Refused(gone)
        return try { store.onUnit(false) { s -> if (!model.sameSession(at.visit)) throw Refused(gone); model.readSettings(s, ids) } } catch (e: Refused) { throw Refused(if (e.message == gone) gone else "$gone (${e.message})") }
    }

    companion object {
        const val NOTHING = "nothing"
        const val PER_PRESET = "per preset"
        const val VOLUME_NAME = "VOLUME level"
        private const val OFF = "Off"
        /** FS6 to FS10, the footswitches that exist only to be held: one a preset gives a block. FS4 and FS5 are real ones and are left alone */
        private val OWN = 6..10
        val HOLD_IDS = (1..5).map(Holds::holdId)
        /** the only settings a hold changes: the five holds, and the functions of FS6 to FS10 */
        val HOLD_WRITTEN = (HOLD_IDS + OWN.mapNotNull(Holds::functionId)).toSet()
        /** and those it is worked out from */
        private val HOLD_READ = HOLD_WRITTEN + listOfNotNull(Holds.functionId(4), Holds.functionId(5)) + Holds.HOLD_TIME

        private fun plain(text: String) = text.trim().lowercase(Locale.ROOT)
    }
}
