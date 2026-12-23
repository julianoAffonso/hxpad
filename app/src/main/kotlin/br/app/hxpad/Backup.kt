package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything of the unit that its owner made, in one zip: every stored preset as the unit keeps it (presets/NNN.hxp, the bytes
 * of its document), the presets' names, the IRs (irs/NNN.f32, the samples as the unit keeps them, and their names in irs.json),
 * and the Global Settings by ID with their types. Nothing is changed on the unit: the presets are read from their slots without
 * being loaded.
 */
object Backup {
    const val FORMAT = 1
    /** the Global Settings' IDs a unit may answer: the main store, the I/O store and a customised firmware's own */
    private val SETTINGS = 0..255

    fun write(s: Session, names: List<String>, appVersion: String, out: OutputStream, progress: (done: Int, of: Int) -> Unit): Written {
        val irs = s.irs(); val of = names.size + irs.size
        val missed = ArrayList<String>(); val irIndex = JSONArray()
        ZipOutputStream(out).use { zip ->
            val index = JSONArray()
            for ((i, name) in names.withIndex()) {
                progress(i, of)
                val doc = s.stored(i)
                index.put(JSONObject().put("slot", i).put("name", name).put("empty", doc == null))
                if (doc != null) {
                    zip.putNextEntry(ZipEntry("presets/%03d.hxp".format(i)))
                    zip.write(doc)
                    zip.closeEntry()
                }
            }
            for ((i, ir) in irs.withIndex()) {
                progress(names.size + i, of)
                // one that does not come does not take the rest with it, and is told
                val got = try { s.readIr(ir.slot) } catch (e: Exception) { if (e !is RefusedException && e !is ProtocolException) throw e; missed += "%03d %s".format(ir.slot + 1, ir.name); continue }
                zip.putNextEntry(ZipEntry("irs/%03d.f32".format(ir.slot))); zip.write(got.samples); zip.closeEntry()
                irIndex.put(JSONObject().put("slot", ir.slot).put("name", got.name))
            }
            val settings = JSONObject()
            for (id in SETTINGS) when (val v = s.global(id)) {
                is Mp.Bool -> settings.put(id.toString(), JSONObject().put("type", "bool").put("value", v.value))
                is Mp.Int -> settings.put(id.toString(), JSONObject().put("type", "int").put("value", v.value))
                is Mp.F32 -> settings.put(id.toString(), JSONObject().put("type", "float").put("value", v.value.toDouble()))
                else -> {}
            }
            progress(of, of)
            fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            entry("presets.json", index.toString(1))
            entry("irs.json", irIndex.toString(1))
            entry("settings.json", settings.toString(1))
            entry("manifest.json", JSONObject().put("format", FORMAT).put("app", "hxpad").put("version", appVersion)
                .put("device", "HX Stomp").put("presets", names.size).put("irs", irIndex.length()).put("made", java.time.Instant.now().toString()).toString(1))
        }
        return Written(irIndex.length(), missed)
    }

    /** What a backup took with it besides the presets and the settings: how many IRs, and those that could not be read. */
    class Written(val irs: Int, val missed: List<String>)

    /** A preset of an opened backup: the slot it came from, its name there and its document. */
    class Entry(val slot: Int, val name: String, val doc: ByteArray)

    /** An opened backup: its presets in slot order and its Global Settings by ID, typed as the unit gave them. */
    class Opened(val presets: List<Entry>, val settings: Map<Int, Mp>, val irs: List<Session.IrData> = emptyList())

    /** How a whole restore went: what was written, what was already the same, and what the unit would not take. */
    class Report(val presets: Int, val presetsSame: Int, val settings: Int, val settingsSame: Int, val refused: List<String>, val irs: Int = 0, val irsSame: Int = 0)

    fun open(zip: ByteArray): Opened {
        val docs = HashMap<Int, ByteArray>()
        val samples = HashMap<Int, ByteArray>()
        var names = ""; var settings = ""; var irNames = ""
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                when {
                    e.name.startsWith("presets/") && e.name.endsWith(".hxp") ->
                        e.name.substringAfterLast('/').take(3).toIntOrNull()?.let { docs[it] = z.readBytes() }
                    e.name.startsWith("irs/") && e.name.endsWith(".f32") ->
                        e.name.substringAfterLast('/').take(3).toIntOrNull()?.let { samples[it] = z.readBytes() }
                    e.name == "irs.json" -> irNames = z.readBytes().toString(Charsets.UTF_8)
                    e.name == "presets.json" -> names = z.readBytes().toString(Charsets.UTF_8)
                    e.name == "settings.json" -> settings = z.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        val named = runCatching { JSONArray(names) }.getOrNull()
        val presets = docs.toSortedMap().map { (slot, doc) -> Entry(slot, named?.optJSONObject(slot)?.optString("name").orEmpty(), doc) }
        val values = HashMap<Int, Mp>()
        runCatching { JSONObject(settings) }.getOrNull()?.let { o ->
            for (key in o.keys()) {
                val id = key.toIntOrNull() ?: continue
                val v = o.optJSONObject(key) ?: continue
                when (v.optString("type")) {
                    "bool" -> values[id] = Mp.Bool(v.getBoolean("value"))
                    "int" -> values[id] = Mp.Int(v.getLong("value"))
                    "float" -> values[id] = Mp.F32(v.getDouble("value").toFloat())
                }
            }
        }
        val called = HashMap<Int, String>()
        runCatching { JSONArray(irNames) }.getOrNull()?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { called[it.optInt("slot", -1)] = it.optString("name") } }
        val irs = samples.toSortedMap().filter { (slot, b) -> slot in 0..127 && (b.size == 4096 || b.size == 8192) }.map { (slot, b) -> Session.IrData(slot, called[slot].orEmpty().ifEmpty { "IR ${slot + 1}" }, b) }
        return Opened(presets, values, irs)
    }

    /**
     * Everything of a backup back into the unit: the IRs first, which the presets call by their position (one that is in the way is
     * replaced, one in a position the backup has nothing for stays); then each preset whose stored document or name differs is written into its slot
     * (loaded and saved there, as a paste goes: the unit ends on the last slot written), then each Global Setting that differs. What is already the same is left
     * alone, so a restore over an unchanged unit writes nothing. The settings in `keep` are never written.
     * `fit` makes a preset one this unit takes, when a build with more knobs saved it ([Catalog.fit]).
     */
    fun restore(s: Session, backup: Opened, names: List<String>, keep: Set<Int>, fit: (Preset) -> Preset = { it }, why: (Exception) -> String = { it.message ?: it.toString() }, progress: (done: Int, of: Int) -> Unit): Report {
        var written = 0; var same = 0; var set = 0; var setSame = 0
        val refused = ArrayList<String>()
        val of = backup.irs.size + backup.presets.size + 1
        var irs = 0; var irsSame = 0
        if (backup.irs.isNotEmpty()) {
            val there = s.irs().associateBy { it.slot }
            for ((i, ir) in backup.irs.withIndex()) {
                progress(i, of)
                try {
                    val now = there[ir.slot]
                    if (now != null && s.irSum(ir.slot) == s.irSumOf(ir.samples)) {
                        if (now.name.trim() == ir.name.trim()) irsSame++ else { s.renameIr(ir.slot, ir.name); irs++ }
                        continue
                    }
                    if (now != null) s.deleteIr(ir.slot)
                    s.sendIr(ir.slot, ir.name, ir.samples)
                    if (s.irSum(ir.slot) != s.irSumOf(ir.samples)) throw ProtocolException("the unit holds something else")
                    irs++
                } catch (e: Exception) { refused += "IR %03d: %s".format(ir.slot + 1, why(e)) }
            }
        }
        for ((i, p) in backup.presets.withIndex()) {
            progress(backup.irs.size + i, of)
            try {
                val now = s.stored(p.slot)
                // as this unit takes it; the backup's own bytes when that changes nothing
                val read = Preset.decode(p.doc); val fitted = fit(read)
                val doc = if (fitted === read) p.doc else fitted.encode()
                val name = p.name.ifEmpty { names.getOrNull(p.slot).orEmpty() }
                when {
                    now == null || !sameForAPlayer(now, doc) -> { s.restore(p.slot, name, doc); written++ }
                    name.trim() != names.getOrNull(p.slot).orEmpty().trim() -> { s.rename(p.slot, name); written++ }
                    else -> same++
                }
            } catch (e: Exception) { refused += "preset %03d: %s".format(p.slot, why(e)) }
        }
        progress(backup.irs.size + backup.presets.size, of)
        for ((id, v) in backup.settings.toSortedMap()) {
            if (id in keep) continue
            val now = s.global(id) ?: continue          // a setting this unit's firmware does not have
            val equal = when {
                v is Mp.Bool && now is Mp.Bool -> v.value == now.value
                v is Mp.Int && now is Mp.Int -> v.value == now.value
                v is Mp.F32 && now is Mp.F32 -> Math.abs(v.value - now.value) <= 1e-4f * maxOf(1f, Math.abs(v.value))
                else -> { refused += "setting $id: the unit holds another type"; continue }
            }
            if (equal) { setSame++; continue }
            try { s.setGlobal(id, if (v is Mp.Int && now is Mp.Int) Mp.Int(v.value, now.format) else v); set++ }
            catch (e: Exception) { refused += "setting $id: ${why(e)}" }
        }
        progress(of, of)
        return Report(written, same, set, setSame, refused, irs, irsSame)
    }

    /**
     * Whether a stored document is the backup's in everything a player set. Byte for byte it rarely is: the unit rewrites a
     * footswitch's default label, the visited mark of snapshots, and adds the values of knobs its firmware gives a model.
     */
    fun sameForAPlayer(stored: ByteArray, backup: ByteArray): Boolean {
        if (stored.contentEquals(backup)) return true
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false
        val want = runCatching { Preset.decode(backup) }.getOrNull() ?: return false
        fun same(a: Preset.Block, b: Preset.Block) = a.row == b.row && a.column == b.column && a.model == b.model && a.secondModel == b.secondModel &&
            a.on == b.on && a.values.take(b.values.size) == b.values && a.second.take(b.second.size) == b.second
        return got.blocks.size == want.blocks.size && got.blocks.zip(want.blocks).all { same(it.first, it.second) } &&
            got.switches.map { it.copy(label = "") } == want.switches.map { it.copy(label = "") } &&
            got.controllers.toSet() == want.controllers.toSet() && got.commands == want.commands &&
            got.snapshots.map { it.name to it.colour } == want.snapshots.map { it.name to it.colour } &&
            want.snapshots.indices.all { !want.snapshots[it].valid || got.snapshotStates(it) == want.snapshotStates(it) } &&
            got.inputSource == want.inputSource && got.tempo == want.tempo &&
            listOf(Preset.SPLIT, Preset.MERGE).all { got.routing(it) == want.routing(it) }
    }
}
