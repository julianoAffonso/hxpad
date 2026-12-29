package br.app.hxpad

import br.app.hxpad.core.Instrument
import org.json.JSONArray
import org.json.JSONObject

/**
 * The assistant's three tools for measuring (Measure.kt does it). What it may say is here: the preset, a few knobs and how far
 * each may go, and the person's own dry take. The recording compared with is the one they had it read (read_reference). It starts at
 * once, after the person was told in the conversation; once they press Stop, the next is refused until it was talked about.
 */
internal fun measureTool(model: HxViewModel, assistant: Assistant, by: String, tool: String, a: JSONObject, who: String = by): JSONObject {
    val measure = model.measure
    return when (tool) {
        "measure_start" -> {
            assistant.running?.let { throw Refused("Nothing was started: HXpad is still ${it.doing} (see job_status, or job_cancel).") }
            measure.barred()?.let { throw Refused(it) }
            val refine = when (a.optString("mode")) { "check" -> false; "refine" -> true; else -> throw Refused("mode is \"check\" or \"refine\".") }
            val preset = (a.opt("preset") as? Number)?.toInt() ?: throw Refused("\"preset\" is missing: the number get_preset gave.")
            val given = a.optJSONArray("knobs") ?: JSONArray()
            if (refine && given.length() !in 1..Measure.MOST_KNOBS) throw Refused("To refine, name 1 to ${Measure.MOST_KNOBS} knobs.")
            if (!refine && given.length() > 0) throw Refused("A check turns no knob: leave knobs out, or use mode \"refine\".")
            val knobs = (0 until given.length()).map { i ->
                val k = given.getJSONObject(i)
                fun bound(key: String) = if (!k.has(key)) null else (k.get(key) as? Number)?.toDouble()?.takeIf { !it.isNaN() } ?: throw Refused("\"$key\" is a number.")
                val part = k.optString("part", "block")
                if (part != "block" && part != "cab") throw Refused("part is \"block\" or \"cab\".")
                Measure.Wanted(k.getString("block").trim(), part == "cab", k.getString("name"), bound("min"), bound("max"))
            }
            if (assistant.wasHalted(who)) throw Refused("Nothing was started: the person pressed Stop on the last one. Ask them, here, whether they want another, and call measure_start again only if they do.")
            val let = assistant.let()
            val from = assistant.recording(who)
            val reference = from?.let { soundOf(model, it) } ?: throw Refused("Nothing was started: there is no recording to compare with (none was read, or the file is gone or " +
                "changed since). Ask the person, here, for its path or name and call read_reference, then measure_start again.")
            // taken out of the song it is the instrument alone, but for a bass, whose numbers are then still 3 dB off (measured): no better than another tone's
            val only = if (from.alone != null) from.only?.let { br.app.hxpad.core.Wanted(it.instrument, false, separated = true) } else from.only
            if (refine && from.only?.mix == true && from.only.instrument == Instrument.BASS) throw Refused("Nothing was started: with others playing in the recording, the numbers of a bass " +
                "lead its knobs the wrong way, also where HXpad took it out of the song. Ask the person for a stretch where the bass plays alone, or its own track; mode check may still be used.")
            val own = if (a.has("own_take")) AssistantReference(model, { assistant }, who).take(a.getString("own_take"), from) else null
            assistant.plays(measure)
            measure.halted = { assistant.halted(who) }
            if (!assistant.whileLet(let) { measure.begin(by, preset, refine, knobs, a.optInt("max_tries", Measure.TRIES), from.file.fileName.toString(), reference, own?.first.orEmpty(), own?.second, only) })
                throw Refused("Nothing was started: the person turned the AI assistant off, or removed it.")
            assistant.attention()
            measure.status().put("note", "Started: sound is coming out of the unit's outputs now. To stop it: the Stop button in HXpad's window, or measure_stop as soon as the person says so here (tell them both). Compared with the recording read last. Call measure_status now and then.")
        }
        "measure_status" -> measure.status()
        else -> { measure.stop(); measure.status() }
    }
}
