package br.app.hxpad

import org.json.JSONArray
import org.json.JSONObject

/**
 * The assistant's three tools for measuring (Measure.kt does it). What it may say is here: the preset, a few knobs and how far
 * each may go. Never a file: the recording compared with is the person's to choose, on the app's screen.
 */
internal fun measureTool(model: HxViewModel, assistant: Assistant, by: String, tool: String, a: JSONObject): JSONObject {
    val measure = model.measure
    return when (tool) {
        "measure_start" -> {
            assistant.running?.let { throw Refused("Nothing was started: HXpad is still ${if (it.action == "save") "saving" else "importing"} (see job_status, or job_cancel).") }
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
            measure.attention = assistant.attention
            measure.propose(by, preset, refine, knobs, a.optInt("max_tries", Measure.TRIES))
            measure.status().put("note", "HXpad now asks the person, on its screen, to choose the recording to compare with and to start. Tell them; it makes sound at " +
                "the unit's outputs, so they should turn the volume down. Then call measure_status now and then.")
        }
        "measure_status" -> measure.status()
        else -> { measure.stop(); measure.status() }
    }
}
