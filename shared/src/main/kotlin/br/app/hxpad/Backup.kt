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
import br.app.hxpad.core.SecondBank
import br.app.hxpad.core.Session
import br.app.hxpad.core.hasMoreSnapshots
import br.app.hxpad.core.secondBank
import br.app.hxpad.core.thirdBank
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
        return Written(irIndex.length(), missed)
    }

    /** What a backup took with it besides the presets and the settings: how many IRs, and those that could not be read. */
    class Written(val irs: Int, val missed: List<String>)

    /** A preset of an opened backup: the slot it came from, its name there and its document. */
    class Entry(val slot: Int, val name: String, val doc: ByteArray)

    /** An opened backup: its presets in slot order and its Global Settings by ID, typed as the unit gave them. */
    class Opened(val presets: List<Entry>, val settings: Map<Int, Mp>, val irs: List<Session.IrData> = emptyList())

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
        return Opened(presets, values, irs)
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

    /**
     * Whether a stored document is the backup's in everything a player set. Byte for byte it rarely is: the unit rewrites a
     * footswitch's default label, the visited mark of snapshots, and adds the values of knobs its firmware gives a model; in
     * series it has the merge at the end. What the snapshot the preset opens on keeps for itself is the blocks' own, which are
     * compared; one never visited says nothing, and what a pedal moves stands where the pedal does.
     * Snapshots 4 to 6 count ([SecondBank]) where [six] says that the firmware has them, and 7 to 9 where [nine] does: any
     * other drops them on a save. How the rows run counts where [rows] says that the firmware knows it.
     */
    fun sameForAPlayer(stored: ByteArray, backup: ByteArray, six: Boolean = true, nine: Boolean = six, rows: Boolean = true): Boolean {
        if (stored.contentEquals(backup)) return true
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false
        val want = runCatching { Preset.decode(backup) }.getOrNull() ?: return false
        return alike(got, want) && (!six || SecondBank.same(want, got.secondBank, want.secondBank)) && (!nine || SecondBank.same(want, got.thirdBank, want.thirdBank)) &&
            ends(got) == ends(want) && routes(got, rows) == routes(want, rows) && follows(got) == follows(want) &&
            (0 until minOf(got.snapshots.size, want.snapshots.size)).all { n -> n == want.snapshot || !want.snapshots[n].valid || keeps(got, n) == keeps(want, n) }
    }
    /** The blocks with all that is assigned to them, the commands, the snapshots' looks and what they turn on. */
    private fun alike(got: Preset, want: Preset): Boolean {
        fun same(a: Preset.Block, b: Preset.Block) = a.row == b.row && a.column == b.column && a.model == b.model && a.secondModel == b.secondModel &&
            a.on == b.on && a.values.take(b.values.size) == b.values && a.second.take(b.second.size) == b.second
        return got.blocks.size == want.blocks.size && got.blocks.zip(want.blocks).all { same(it.first, it.second) } &&
            switches(got) == switches(want) &&
            (got.hasMoreSnapshots && want.hasMoreSnapshots).let { assigned(got, it) == assigned(want, it) } && got.commands == want.commands &&
            got.snapshots.map { it.name to it.colour } == want.snapshots.map { it.name to it.colour } &&
            want.snapshots.indices.all { !want.snapshots[it].valid || got.snapshots.getOrNull(it)?.valid == true && got.heardStates(it) == want.heardStates(it) } &&
            got.inputSource == want.inputSource && got.tempo == want.tempo &&
            listOf(Preset.SPLIT, Preset.MERGE).all { got.routing(it) == want.routing(it) }
    }
    /**
     * What is assigned. The number is the unit's bookkeeping, and a write closes a gap in them ([Preset.dense]); but snapshots 4 to 9 keep
     * their values by it, so where both presets have some ([byNumber]) the same value under another number is another's value.
     */
    private fun assigned(p: Preset, byNumber: Boolean) = p.controllers.map { if (byNumber) it else it.copy(index = 0) }.toSet()
    /** What each footswitch holds; of the order only the first counts, which names and colours it. */
    private fun switches(p: Preset) = p.switches.map { it.copy(label = "", place = minOf(it.place, 1)) }.toSet()
    private fun ends(p: Preset) = listOf(p.endValues(0), p.endValues(9), p.inputImpedance, p.inputPad)
    /** How the rows run and where the second one leaves the first and comes back, as a unit that knows of it holds them once loaded. */
    private fun routes(p: Preset, known: Boolean): List<Int> {
        val lower = p.blocks.any { it.row == 1 }
        val merge = p.routingPosition(Preset.MERGE)
        val rows = when { !known -> Preset.PARALLEL; p.rows == Preset.TAIL && (merge !in 5..8 || p.routing(Preset.SPLIT) == null) -> Preset.PARALLEL; else -> p.rows }
        return if (!lower) listOf(rows) else listOf(rows, p.routingPosition(Preset.SPLIT), if (rows == Preset.SERIAL) 9 else merge)
    }
    private fun follows(p: Preset) = (p.blocks.map { it.cell } + if (p.blocks.any { it.row == 1 }) listOf(Preset.SPLIT, Preset.MERGE) else emptyList()).map { p.snapshotFollows(it) }
    /** What a snapshot keeps of its own for the values something moves, and for the commands. */
    private fun keeps(p: Preset, snapshot: Int) = p.controllers.filter { !it.bypass && it.source != 1 && it.source != 2 }.map { Triple(it.cell, it.part, it.param) to p.snapshotValue(snapshot, it.index) }.toSet() to
        p.commands.filter { it.type != 0 }.map { p.snapshotCommand(snapshot, it.slot) }

    /** That, by what the firmware of this unit has. */
    fun same(s: Session, stored: ByteArray, backup: ByteArray) = sameForAPlayer(stored, backup, s.banks != null, s.banks?.nine == true, s.runsRows)
    /**
     * Whether what is stored is [wanted] as this unit makes it: the same for a player or, where a firmware rewrites on a load
     * something not known here, the same as the edit buffer it was saved from, with the blocks and all on them as wanted.
     */
    fun arrived(s: Session, slot: Int, wanted: ByteArray): Boolean {
        val stored = s.stored(slot) ?: return false
        if (same(s, stored, wanted)) return true
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false; val want = Preset.decode(wanted)
        return alike(got, want) && (s.banks == null || SecondBank.same(want, got.secondBank, want.secondBank)) && (s.banks?.nine != true || SecondBank.same(want, got.thirdBank, want.thirdBank)) &&
            s.banks?.other != true && sameForAPlayer(stored, s.preset().withTempo(got.tempo).encode(), six = false)
    }
    /** Whether a stored document is one of a move's, however another firmware may have rewritten the details since. */
    fun recognised(s: Session, stored: ByteArray, one: ByteArray): Boolean {
        val got = runCatching { Preset.decode(stored) }.getOrNull() ?: return false; val p = runCatching { Preset.decode(one) }.getOrNull() ?: return false
        return alike(got, p) && (s.banks == null || SecondBank.same(p, got.secondBank, p.secondBank)) && (s.banks?.nine != true || SecondBank.same(p, got.thirdBank, p.thirdBank))
    }
    /** Whether the document has snapshots that the firmware of this unit has not. */
    fun lacks(s: Session, p: Preset) = s.banks == null && p.secondBank != null || s.banks?.nine != true && p.thirdBank != null
}
