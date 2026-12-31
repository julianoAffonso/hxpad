package br.app.hxpad

import br.app.hxpad.core.Keeper
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Session
import br.app.hxpad.core.takePlaceOf
import br.app.hxpad.platform.kept
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Presets moved to other positions. The unit has no move that is known to be safe, so each position that changes is written the
 * way a restore writes it (into the edit buffer, then saved). For a while two positions then hold the same preset and one is
 * nowhere on the unit: so all of them are read first and kept in a file on this device, and only then is anything written. A
 * move cut short (the cable, the battery) is finished from that file, and running it twice changes nothing.
 */
object Reorder {
    /** What a position is to hold: its name and its document. */
    class Place(val slot: Int, val name: String, val doc: ByteArray)

    /** Which preset each position gets, for those that change: `from` at `to`, the ones between one step along; or the two exchanged. */
    fun plan(from: Int, to: Int, swap: Boolean): Map<Int, Int> = when {
        from == to -> emptyMap()
        swap -> mapOf(to to from, from to to)
        from < to -> (from until to).associateWith { it + 1 } + (to to from)
        else -> ((to + 1)..from).associateWith { it - 1 } + (to to from)
    }

    /** The positions as they are to be, all read from the unit; nothing is written. */
    fun read(s: Session, plan: Map<Int, Int>, names: List<String>): List<Place> {
        val docs = plan.values.toSet().sorted().associateWith { slot ->
            // a position with no document is the unit's own empty preset once it is loaded
            s.stored(slot) ?: run { s.select(slot); s.preset().encode() }
        }
        return plan.toSortedMap().map { (slot, source) -> Place(slot, names.getOrNull(source).orEmpty().trim(), docs.getValue(source)) }
    }

    /**
     * The positions made as they are to be, each read back before the next. One is left alone only when it holds that very
     * document: two presets that differ in little are still two, and the one passed over would be nowhere. The first that goes
     * wrong ends it.
     */
    fun apply(s: Session, places: List<Place>, fit: (Preset) -> Preset, progress: (done: Int, of: Int) -> Unit) {
        val names = s.presetNames()
        fun fitted(p: Place): ByteArray { val read = Preset.decode(p.doc); val f = fit(read); return if (f === read) p.doc else f.encode() }
        // what goes to a position whole: a preset found here that is one of these is not lost by being written over
        val going = places.map(::fitted)
        for ((i, p) in places.withIndex()) {
            progress(i, places.size)
            val doc = going[i]
            val there = s.stored(p.slot)
            if (there?.contentEquals(doc) != true) {
                val elsewhere = there != null && going.any { it.contentEquals(there) } && runCatching { !Backup.lacks(s, Preset.decode(there)) }.getOrDefault(false)
                s.restore(p.slot, p.name, doc, was = Keeper.Was(there, names.getOrNull(p.slot).orEmpty()), keep = !elsewhere)
                if (!Backup.arrived(s, p.slot, doc)) throw ProtocolException("position ${p.slot} is not as it was written")
            } else if (names.getOrNull(p.slot).orEmpty().trim() != p.name) s.rename(p.slot, p.name)
        }
        progress(places.size, places.size)
    }

    /** Whose an interrupted move is, as far as a unit's positions tell. */
    enum class Whose { THIS, UNSURE, ANOTHER }

    /**
     * Whether the unit is the one an interrupted move belongs to: every position of it holds one of the presets being moved, or
     * nothing. Another unit's presets are never written over. Where not one of the positions holds a preset with something in it
     * the unit may be any with those positions empty, or the right one, emptied since: the user is the one who knows.
     */
    fun belongs(s: Session, places: List<Place>): Whose {
        var found = false
        for (p in places) {
            val now = s.stored(p.slot) ?: continue
            if (places.none { Backup.recognised(s, now, it.doc) }) return Whose.ANOTHER
            if (Preset.decode(now).blocks.isNotEmpty()) found = true
        }
        return if (found) Whose.THIS else Whose.UNSURE
    }

    fun keep(file: File, places: List<Place>) {
        val part = File(file.path + ".part")
        java.io.FileOutputStream(part).use { out ->
            val zip = ZipOutputStream(out)
            val names = JSONArray()
            for (n in 0..places.maxOf { it.slot }) names.put(JSONObject().put("slot", n).put("name", places.firstOrNull { it.slot == n }?.name.orEmpty()))
            for (p in places) { zip.putNextEntry(ZipEntry("presets/%03d.hxp".format(p.slot))); zip.write(p.doc); zip.closeEntry() }
            zip.putNextEntry(ZipEntry("presets.json")); zip.write(names.toString().toByteArray()); zip.closeEntry()
            zip.finish(); out.flush(); out.fd.sync()
        }
        part.takePlaceOf(file)
    }

    /** Every move left unfinished and kept in [dir]: one of another unit's, or one that could not be looked at, may be waiting there. */
    fun files(dir: File): List<File> = dir.listFiles { f -> KEPT.matches(f.name) }.orEmpty().sortedBy { it.name }

    /** A name for the next one that is none of theirs: what an unfinished move holds is on no unit, and nothing may be written over it. */
    fun free(dir: File): File = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "preset-move.zip" else "preset-move-$it.zip") }.first { !it.exists() }
    private val KEPT = Regex("preset-move(-\\d+)?\\.zip")

    /** The move left unfinished, or null. */
    fun kept(file: File): List<Place>? = if (!file.exists()) null else
        runCatching { Backup.open(file.readBytes()).presets.map { Place(it.slot, it.name, it.doc) } }.getOrNull()?.takeIf { it.isNotEmpty() }
}
