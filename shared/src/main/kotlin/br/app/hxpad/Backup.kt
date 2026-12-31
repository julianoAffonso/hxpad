package br.app.hxpad

import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.LackingBlockException
import br.app.hxpad.core.SnapshotCommandException
import br.app.hxpad.core.Mp
import br.app.hxpad.core.NotAppliedException
import br.app.hxpad.core.NotTakenException
import br.app.hxpad.core.Keeper
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.SamePreset
import br.app.hxpad.core.Session
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything of the unit that its owner made, in one zip: every stored preset as the unit keeps it (presets/NNN.hxp, the bytes
 * of its document), the presets' names, the IRs (irs/NNN.f32, the samples as the unit keeps them, and their names in irs.json),
 * and the Global Settings by ID with their types. Nothing is changed on the unit: the presets are read from their slots without
 * being loaded.
 */
object Backup {
    const val FORMAT = 1
    /** how the word of a backup made begins when presets are missing in it; those and the IRs follow, one a line */
    const val MISSED_PRESETS = "ok presets"
    /** the Global Settings' IDs a unit may answer: the main store, the I/O store and a customised firmware's own */
    private val SETTINGS = 0..255
    /** so many presets not read from the first on, and none that was: the backup ends there */
    private const val NONE_COMES = 8

    fun write(s: Session, names: List<String>, appVersion: String, out: OutputStream, progress: (done: Int, of: Int) -> Unit): Written {
        if (names.isEmpty()) throw ProtocolException("the unit did not give its list of presets", ProtocolException.Limit.NOT_ENDED)
        val irs = s.irs(); val of = names.size + irs.size
        val missed = ArrayList<String>(); val presetsMissed = ArrayList<String>(); val irIndex = JSONArray()
        ZipOutputStream(out).use { zip ->
            val index = JSONArray()
            for ((i, name) in names.withIndex()) {
                progress(i, of)
                // one that does not come does not take the rest with it, as with the IRs below; it is marked for what it is, and never as an empty one
                val doc = try { s.stored(i) } catch (e: Exception) {
                    if (e is ProtocolException) s.current() else if (e !is RefusedException) throw e
                    presetsMissed += "%03d %s".format(i, name)
                    index.put(JSONObject().put("slot", i).put("name", name).put("empty", false).put("unread", true))
                    // a unit that gives none of them is no unit backed up
                    if (presetsMissed.size == minOf(names.size, NONE_COMES) && presetsMissed.size == i + 1) throw e
                    continue
                }
                index.put(JSONObject().put("slot", i).put("name", name).put("empty", doc == null))
                if (doc != null) {
                    zip.putNextEntry(ZipEntry("presets/%03d.hxp".format(i)))
                    zip.write(doc)
                    zip.closeEntry()
                }
            }
            for ((i, ir) in irs.withIndex()) {
                progress(names.size + i, of)
                // one that does not come does not take the rest with it, and is told; but a unit that answers nothing more ends it all
                val got = try { s.readIr(ir.slot) } catch (e: Exception) {
                    if (e is ProtocolException) s.current() else if (e !is RefusedException) throw e
                    missed += "%03d %s".format(ir.slot + 1, ir.name); continue
                }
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
        return Written(irIndex.length(), missed, presetsMissed)
    }

    /** What a backup took with it besides the settings: how many IRs, those that could not be read, and the presets that could not. */
    class Written(val irs: Int, val missed: List<String>, val presetsMissed: List<String> = emptyList())

    /** A preset of an opened backup: the slot it came from, its name there and its document. */
    class Entry(val slot: Int, val name: String, val doc: ByteArray)

    /** An opened backup: its presets in slot order and its Global Settings by ID, typed as the unit gave them. */
    class Opened(val presets: List<Entry>, val settings: Map<Int, Mp>, val irs: List<Session.IrData> = emptyList(),
                 /** the presets that could not be read as it was made, by position and name: it has nothing for them, and a restore leaves what is there */
                 val unread: List<String> = emptyList())

    /** How a whole restore went: what was written, what was already the same, and what the unit would not take. */
    class Report(val presets: Int, val presetsSame: Int, val settings: Int, val settingsSame: Int, val refused: List<String>, val irs: Int = 0, val irsSame: Int = 0,
                 /** where the restore ended before its end, and why; null when it went through */
                 val stopped: Pair<String, String>? = null,
                 /** what was still to come then, and was not touched */
                 val presetsLeft: Int = 0, val irsLeft: Int = 0, val settingsLeft: Int = 0)

    /**
     * Whether the unit answered, and said no to this one thing: the next may be asked. A silence, or a link that is gone, says nothing
     * of what the unit did, and asking for the rest would leave presets half written one after another.
     */
    private fun refusal(e: Exception) = when (e) {
        is RefusedException, is NotTakenException, is NotAppliedException, is LackingBlockException, is SnapshotCommandException -> true
        is ProtocolException -> e.limit != ProtocolException.Limit.SILENT && e.limit != ProtocolException.Limit.GONE && e.limit != ProtocolException.Limit.NONE
        else -> false
    }

    /** The most of an entry that is read: a preset's document is some KB, an IR 8 KB, the lists less than one MB. */
    private const val ENTRY_MAX = 4 * 1024 * 1024

    fun open(zip: ByteArray): Opened {
        val docs = HashMap<Int, ByteArray>()
        val samples = HashMap<Int, ByteArray>()
        var names = ""; var settings = ""; var irNames = ""
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                when {
                    e.name.startsWith("presets/") && e.name.endsWith(".hxp") ->
                        e.name.substringAfterLast('/').take(3).toIntOrNull()?.let { docs[it] = z.readUpTo(ENTRY_MAX) }
                    e.name.startsWith("irs/") && e.name.endsWith(".f32") ->
                        e.name.substringAfterLast('/').take(3).toIntOrNull()?.let { samples[it] = z.readUpTo(ENTRY_MAX) }
                    e.name == "irs.json" -> irNames = z.readUpTo(ENTRY_MAX).toString(Charsets.UTF_8)
                    e.name == "presets.json" -> names = z.readUpTo(ENTRY_MAX).toString(Charsets.UTF_8)
                    e.name == "settings.json" -> settings = z.readUpTo(ENTRY_MAX).toString(Charsets.UTF_8)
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
        val unread = (0 until (named?.length() ?: 0)).mapNotNull { i -> named?.optJSONObject(i)?.takeIf { it.optBoolean("unread") }?.let { "%03d %s".format(it.optInt("slot", i), it.optString("name")).trim() } }
        return Opened(presets, values, irs, unread)
    }

    /**
     * Everything of a backup back into the unit: the IRs first, which the presets call by their position (one that is in the way is
     * replaced, one in a position the backup has nothing for stays); then each preset whose stored document or name differs is written into its slot
     * (loaded and saved there, as a paste goes: the unit ends on the last slot written), then each Global Setting that differs. What is already the same is left
     * alone, so a restore over an unchanged unit writes nothing. The settings in `keep` are never written.
     * `fit` makes a preset one this unit takes, when a build with more knobs saved it ([Catalog.fit]). What the unit refuses, or says
     * it saved and does not hold when read back, is told and the rest goes on; the first silence, or a lost link, ends it there, and the report says what was not touched.
     */
    fun restore(s: Session, backup: Opened, names: List<String>, keep: Set<Int>, fit: (Preset) -> Preset = { it }, why: (Exception) -> String = { it.message ?: it.toString() }, progress: (done: Int, of: Int) -> Unit): Report {
        var written = 0; var same = 0; var set = 0; var setSame = 0
        val refused = ArrayList<String>()
        val of = backup.irs.size + backup.presets.size + 1
        var irs = 0; var irsSame = 0
        val settings = backup.settings.toSortedMap().filterKeys { it !in keep }.entries.toList()
        /** What is done with one thing, called [what]: null when the next may go, else where and why it ended. */
        fun one(what: String, work: () -> Unit): Pair<String, String>? = try { work(); null } catch (e: Exception) {
            if (refusal(e)) { refused += "$what: ${why(e)}"; null } else what to why(e)
        }
        fun ended(at: Pair<String, String>, irsLeft: Int, presetsLeft: Int, settingsLeft: Int) =
            Report(written, same, set, setSame, refused, irs, irsSame, at, presetsLeft, irsLeft, settingsLeft)
        if (backup.irs.isNotEmpty()) {
            val there = s.irs().associateBy { it.slot }
            for ((i, ir) in backup.irs.withIndex()) {
                progress(i, of)
                val what = "IR %03d".format(ir.slot + 1)
                one(what) {
                    val now = there[ir.slot]
                    if (now != null && s.irSum(ir.slot) == s.irSumOf(ir.samples)) {
                        if (now.name.trim() == ir.name.trim()) irsSame++ else { s.renameIr(ir.slot, ir.name); irs++ }
                        return@one
                    }
                    if (now != null) s.deleteIr(ir.slot)
                    s.sendIr(ir.slot, ir.name, ir.samples)
                    if (s.irSum(ir.slot) == s.irSumOf(ir.samples)) irs++ else refused += what + ": " + why(ProtocolException("the unit holds something else"))
                }?.let { return ended(it, backup.irs.size - i - 1, backup.presets.size, settings.size) }
            }
        }
        for ((i, p) in backup.presets.withIndex()) {
            progress(backup.irs.size + i, of)
            val what = "preset %03d".format(p.slot)
            // as this unit takes it; the backup's own bytes when that changes nothing. Nothing is asked of the unit for one that does not read
            val doc = try { val read = Preset.decode(p.doc); val fitted = fit(read); if (fitted === read) p.doc else fitted.encode() }
                catch (e: Exception) { refused += "$what: ${why(e)}"; continue }
            one(what) {
                val now = s.stored(p.slot)
                val name = p.name.ifEmpty { names.getOrNull(p.slot).orEmpty() }
                when {
                    now == null || !same(s, now, doc) -> { s.restore(p.slot, name, doc, was = Keeper.Was(now, names.getOrNull(p.slot).orEmpty()))
                        if (arrived(s, p.slot, doc)) written++ else throw HxbRestore.notKept()
                        if (lacks(s, Preset.decode(doc))) refused += "$what: ${why(ProtocolException("no second bank", ProtocolException.Limit.NO_SECOND_BANK))}" }
                    name.trim() != names.getOrNull(p.slot).orEmpty().trim() -> { s.rename(p.slot, name); written++ }
                    else -> same++
                }
            }?.let { return ended(it, 0, backup.presets.size - i - 1, settings.size) }
        }
        progress(backup.irs.size + backup.presets.size, of)
        for ((i, entry) in settings.withIndex()) {
            val (id, v) = entry
            one("setting $id") {
                val now = s.global(id) ?: return@one          // a setting this unit's firmware does not have
                val equal = when {
                    v is Mp.Bool && now is Mp.Bool -> v.value == now.value
                    v is Mp.Int && now is Mp.Int -> v.value == now.value
                    v is Mp.F32 && now is Mp.F32 -> Math.abs(v.value - now.value) <= 1e-4f * maxOf(1f, Math.abs(v.value))
                    else -> { refused += "setting $id: the unit holds another type"; return@one }
                }
                if (equal) setSame++ else { s.setGlobal(id, if (v is Mp.Int && now is Mp.Int) Mp.Int(v.value, now.format) else v); set++ }
            }?.let { return ended(it, 0, 0, settings.size - i - 1) }
        }
        progress(of, of)
        return Report(written, same, set, setSame, refused, irs, irsSame)
    }

    // whether two presets are the same is the core's to say, for every write and every look ([SamePreset])
    fun sameForAPlayer(stored: ByteArray, backup: ByteArray, six: Boolean = true, nine: Boolean = six, rows: Boolean = true) = SamePreset.forAPlayer(stored, backup, six, nine, rows)
    fun same(s: Session, stored: ByteArray, backup: ByteArray) = SamePreset.on(s, stored, backup)
    fun arrived(s: Session, slot: Int, wanted: ByteArray) = SamePreset.arrived(s, slot, wanted)
    fun recognised(s: Session, stored: ByteArray, one: ByteArray) = SamePreset.recognised(s, stored, one)
    fun lacks(s: Session, p: Preset) = SamePreset.lacks(s, p)
}
