package br.app.hxpad

import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.Keeper
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.SamePreset
import br.app.hxpad.core.Session
import br.app.hxpad.core.Wav
import br.app.hxpad.core.takePlaceOf
import br.app.hxpad.platform.Application
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The copies kept on this device of what was replaced or erased from it, by hand or by an assistant: one place, under the
 * [Session] ([Keeper]), so no screen and no tool does it for itself. A copy is a file whose name says its kind, where it was
 * and its name in the unit. There are at most [MOST]; the oldest go first, and none younger than [SPARED_DAYS] days, nor one
 * this session or the restore under way made. A device running out of room loses none of those either: a new copy that does not
 * fit is not made, and the person is asked about the write.
 */
internal class Kept(private val app: Application, /** the made-up unit's copies are kept apart */ private val demo: () -> Boolean,
                    /** the room left where the copies are, in bytes; 0: not known */ private val room: (File) -> Long = { it.usableSpace },
                    /** how a file is written; a test's fails as a full disk does */ private val put: (File, ByteArray) -> Unit = File::writeBytes,
                    /** told when a copy could not be made, and so nothing was written */ private val onRefused: () -> Unit) : Keeper {
    /** One kept copy, as its file and what is written beside it say. */
    class Copy(val file: File, val kind: String, val at: Int, val name: String, /** the restore of a backup it was made by; null: none */ val group: String?) {
        val ir get() = kind == IR
        val time get() = file.lastModified()
    }

    fun folder() = File(if (demo()) app.cacheDir else app.filesDir, "replaced")

    /** Where a copy's name in the unit is written, when its file's name could not say it: hidden beside it. */
    private fun named(copy: File) = File(copy.parentFile, ".${copy.name}.name")

    /** What is being put back from a whole backup is listed as one: set while it runs. */
    @Volatile var group: String? = null
    /** how many copies were made before this session */
    private var before = 0

    /** [mark]: empty for a restore's copies, "v" for those of the volumes matched */
    fun beginGroup(mark: String = "") { group = mark + SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).format(Date()) }

    /** the positions the edits of a visit were saved over and whose former preset is kept: saves of the same visit keep nothing more */
    private val saved = HashSet<Pair<Int, Any>>()
    /** what the person said may be written over with no copy, once */
    @Volatile private var allowed: String? = null
    /** what could not be copied last, for the screen to ask about */
    @Volatile var refused: String? = null
        private set

    fun allow() { allowed = refused; refused = null }
    fun forgetRefused() { refused = null }

    private val written = ArrayList<File>()

    /** a mark to ask [since] with */
    @Synchronized fun mark() = written.size
    /** the copies made after [mark] */
    @Synchronized fun since(mark: Int): List<File> = written.drop(mark)

    /** another session: what a visit had saved is over */
    @Synchronized fun newSession() { saved.clear(); group = null; before = written.size }

    override fun preset(s: Session, setlist: Int, slot: Int, name: String, coming: ByteArray?, stay: Any?, was: Keeper.Was?) {
        // whatever else is written there, a save after it keeps what it finds
        if (stay == null) saved.removeAll { it.first == slot } else if (slot to stay in saved) return
        orNot("preset $slot") {
            val doc = if (was != null) was.document else s.stored(slot, setlist)
            // a position with no document holds nothing that could be read back
            if (doc != null) {
                val old = was?.name ?: s.presetNames(setlist).getOrElse(slot) { "" }
                val p = runCatching { Preset.decode(doc) }.getOrNull()
                val empty = p != null && nothing(p) && (old.isBlank() || old.trim() == HxbRestore.NEW)
                val same = !empty && (if (coming != null) coming.contentEquals(doc) else p != null && SamePreset.nothingLost(s, slot, p))
                if (!empty && !same) write(PRESET, slot, old, "hxp", doc)
                if (stay != null && !same) saved += slot to stay
            }
        }
    }

    override fun ir(s: Session, there: Session.Ir, coming: ByteArray?) = orNot("ir ${there.slot}") {
        if (coming == null || s.irSum(there.slot) != s.irSumOf(coming)) write(IR, there.slot + 1, there.name, "wav", Wav.file(s.readIr(there.slot).samples))
    }

    /** The open preset's edits not saved, before something drops them; null: the person said it goes without the copy. */
    fun edits(slot: Int, name: String, doc: ByteArray): File? {
        var copy: File? = null
        orNot("edits $slot") { copy = write(EDITS, slot, name, "hxp", doc) }
        return copy
    }

    /** No write without its copy, unless the person was told and said so for this very place. A unit that is gone ends things anyway. */
    private fun orNot(what: String, copy: () -> Unit) {
        try { copy() } catch (e: Exception) {
            if (e is ProtocolException && (e.limit == ProtocolException.Limit.SILENT || e.limit == ProtocolException.Limit.GONE)) throw e
            if (e !is ProtocolException && e !is RefusedException && e !is IOException && e !is SecurityException) throw e
            if (allowed == what) { allowed = null; return }
            refused = what
            onRefused()
            throw ProtocolException("no copy of what is there could be made: ${e.message}", ProtocolException.Limit.NO_COPY)
        }
    }

    /** [bytes] kept: written and read back. [at] is the position, or the IR's slot from 1. */
    @Synchronized fun write(kind: String, at: Int, real: String, type: String, bytes: ByteArray): File {
        val dir = folder().apply { mkdirs() }
        val base = group?.let { "r$it." }.orEmpty() + "$kind-%03d-${safe(real)}".format(at)
        var f = File(dir, "$base.$type"); var n = 2
        while (f.exists()) {
            // what is kept already, byte for byte, is not kept twice
            // it counts as made now: listed first, spared as a young one, and told to whoever asks what this write kept
            if (f.readBytes().contentEquals(bytes) && realName(f, safe(real)) == real) return f.also { it.setLastModified(System.currentTimeMillis()); written += it }
            f = File(dir, "$base ($n).$type"); n++
        }
        // under a name that is no copy's until it is whole: a disk that fills in the middle leaves none that is half one
        dir.listFiles { f -> f.name.endsWith(PART) }?.forEach { it.delete() }      // one the app was ended over
        val part = File(dir, ".$base.$type$PART")
        try {
            // what another copy of that name left beside it is not this one's name
            if (safe(real) != real) named(f).writeText(real) else named(f).delete()
            put(part, bytes)
            if (!part.readBytes().contentEquals(bytes) || realName(f, safe(real)) != real) throw IOException("the copy did not come out as written")
            part.takePlaceOf(f)
        } catch (e: Exception) { part.delete(); named(f).delete(); throw e }
        written += f
        prune(f)
        return f
    }

    private fun realName(f: File, otherwise: String) = named(f).takeIf { it.isFile }?.let { n -> runCatching { n.readText() }.getOrNull() } ?: otherwise

    /** The newest first. */
    @Synchronized fun list(): List<Copy> = folder().listFiles().orEmpty().mapNotNull { f ->
        val m = NAME.matchEntire(f.name)?.takeIf { f.isFile } ?: return@mapNotNull null
        val (group, kind, at, safe, type) = m.destructured
        if ((kind == IR) != (type == "wav")) return@mapNotNull null
        Copy(f, kind, at.toInt(), realName(f, safe), group.ifEmpty { null })
    }.sortedWith(compareByDescending<Copy> { it.time }.thenBy { it.file.name })

    @Synchronized fun delete(copies: List<Copy>) = copies.forEach { it.file.delete(); named(it.file).delete() }

    private fun prune(just: File) {
        val all = list().filter { it.file.name != just.name }.asReversed()      // the oldest first
        val ours = written.drop(before).map { it.name }.toSet()
        fun kept(c: Copy) = c.file.name in ours || group != null && c.group == group
        val spared = System.currentTimeMillis() - SPARED_DAYS * 86_400_000L
        var over = all.size + 1 - MOST
        var bytes = all.sumOf { it.file.length() }
        // what is missing of the room the device should be left with, when the old ones can make it: some KB of copies would not, and go for nothing
        val left = room(folder())
        var short = if (left in 1 until LEFT_FREE) (LEFT_FREE - left).takeIf { it <= all.filter { c -> c.time <= spared && !kept(c) }.sumOf { c -> c.file.length() } } ?: 0 else 0
        for (c in all) {
            if (!(over > 0 && c.time <= spared || !kept(c) && (bytes > ROOM || short > 0 && c.time <= spared))) continue
            val size = c.file.length()
            bytes -= size; short -= size; over--
            delete(listOf(c))
        }
    }

    private fun nothing(p: Preset) = p.blocks.isEmpty() && p.controllers.isEmpty() && p.commands.all { it.type == 0 } && p.switches.all { it.custom.isBlank() }

    companion object {
        const val PRESET = "preset"
        const val EDITS = "edits"
        const val IR = "ir"
        private const val PART = ".part"
        const val MOST = 500
        const val SPARED_DAYS = 30
        /** what the copies may take at all, past which age spares nothing; and the room the device should be left with */
        private const val ROOM = 100L * 1024 * 1024
        private const val LEFT_FREE = 50L * 1024 * 1024
        /** the names [write] makes, and no other file */
        private val NAME = Regex("""(?:r(v?\d{14})\.)?(preset|edits|ir)-(\d{3})-(.*?)(?: \(\d+\))?\.(hxp|wav)""")

        /** the samples of a kept IR, which are what the unit held byte for byte; null: no .wav [write] made */
        fun samples(wav: ByteArray): ByteArray? = wav.drop(HEADER).toByteArray().takeIf { (it.size == 4 * 1024 || it.size == 4 * 2048) && Wav.file(it).contentEquals(wav) }
        /** the header of [Wav.file] */
        private const val HEADER = 44

        fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().take(31).ifEmpty { "unnamed" }
    }
}
