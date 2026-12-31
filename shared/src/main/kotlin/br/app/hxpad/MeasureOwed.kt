package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.platform.warn
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a measurement has changed in the unit's edit buffer and not yet put back, kept in a file: an app killed in the middle
 * reads it when it next finds the unit on that preset (Measure.recover). Written before each change, gone once all is back.
 */
internal class MeasureOwed(private val file: File) {
    /** a knob that was turned from [from] to [to]; as [Measure] reaches it */
    data class Turned(val cell: Int, val end: Int?, val cab: Boolean, val index: Int, val from: Double, val to: Double, val bySnapshots: Boolean)
    /** [input]: the source the input block had before, null where it was not changed */
    data class Note(val preset: Int, val name: String, val snapshot: Int, val input: Int?, val knobs: List<Turned> = emptyList())

    @Synchronized fun write(n: Note) {
        val o = JSONObject().put("preset", n.preset).put("name", n.name).put("snapshot", n.snapshot).putOpt("input", n.input)
            .put("knobs", JSONArray(n.knobs.map { JSONObject().put("cell", it.cell).putOpt("end", it.end).put("cab", it.cab).put("index", it.index).put("from", it.from).put("to", it.to).put("snapshots", it.bySnapshots) }))
        // whole or not at all: half of one says nothing
        runCatching {
            val half = File(file.path + ".new")
            half.writeText(o.toString())
            if (!half.renameTo(file)) { file.delete(); check(half.renameTo(file)) }
        }.onFailure { warn("measure: what is changed could not be noted: $it") }
    }

    @Synchronized fun read(): Note? = if (!file.isFile) null else runCatching {
        val o = JSONObject(file.readText())
        val knobs = o.getJSONArray("knobs")
        Note(o.getInt("preset"), o.getString("name"), o.getInt("snapshot"), if (o.has("input")) o.getInt("input") else null, (0 until knobs.length()).map { i ->
            val k = knobs.getJSONObject(i)
            Turned(k.getInt("cell"), if (k.has("end")) k.getInt("end") else null, k.getBoolean("cab"), k.getInt("index"), k.getDouble("from"), k.getDouble("to"), k.getBoolean("snapshots"))
        })
    }.onFailure { warn("measure: the note of what was changed cannot be read: $it"); file.delete() }.getOrNull()

    @Synchronized fun clear() { file.delete() }

    companion object {
        fun number(v: Mp): Double = when (v) { is Mp.F32 -> v.value.toDouble(); is Mp.Int -> v.value.toDouble(); else -> Double.NaN }
    }
}
