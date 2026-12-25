package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * A whole-unit backup of HX Edit (.hxb), read: a container of named sections, of which this takes the presets. Laid out as
 * the one backup studied (an HX Stomp's, firmware 3.80, made by HX Edit 3.82) has it, every number little-endian. One file
 * is all this rests on: a backup of another device, or with more than one setlist, may hold sections not met here.
 *
 * - 24 bytes: the mark "AF6L", a version (1), where the index starts (8 bytes) and how many sections it lists (8 bytes).
 * - The sections' bytes, one after the other.
 * - The index, at the end: 36 bytes a section. Its name in four letters (written backwards in the file), where it starts
 *   (8 bytes), how long it is there (8), whether it is deflated (4: 1 for zlib), how long it is inflated (8), and 4 of zero.
 *
 * The sections of that backup, in the index's order:
 * - "HXDI", 24 bytes right after the first 24, not deflated: the device (2162694, an HX Stomp), its firmware (0x03800000),
 *   8 of zero, the time the backup was made (seconds since 1970) and 4 of zero.
 * - "GLOB": the Global Settings as JSON, by HX Edit's own names, in four groups ("EQ" the Global EQ, "Tuner", "DSP", "System").
 * - "UMDS": JSON of the schema "L6UMDArchive", a list of 1162 entries of a model's name with two flags and no values
 *   (the models, alone and in pairs; presumably the user's own model defaults, of which this unit had none).
 * - "SLNM", 8 bytes, not deflated: the setlist's name ("PRESETS").
 * - "SL00": the setlist as JSON of the schema "L6Setlist": `data.presets` holds one entry a position, each what a preset
 *   file (.hlx) holds under "data"; an empty position is an empty object.
 *
 * The Global Settings have HX Edit's own names there. HX Edit 3.82 carries the table of which of the unit's each one is, and
 * the ones an HX Stomp's own menu shows are read by it ([SWITCHES], [NUMBERS], [CHOICES]). What the unit keeps for itself (the
 * last preset, the VOLUME knob's level, a pedal's travel), the Global EQ and the tuner are left.
 */
object Hxb {
    class Refused(why: String) : Exception(why)

    /** A section as the index lists it. */
    data class Section(val tag: String, val offset: Long, val size: Long, val deflated: Boolean, val inflated: Long)

    /** A preset of the backup: its position, its name, and what a preset file holds under "data" (for `Hlx.of`). */
    class Entry(val slot: Int, val name: String, val data: Map<String, Any?>)

    class Opened(val device: Long, val firmware: Long, val made: Long, val sections: List<Section>, val setlist: String, val presets: List<Entry>,
                 /** the Global Settings by the unit's own IDs; none for a backup of another device */
                 val settings: Map<Int, Mp> = emptyMap())

    private const val STOMP = 2162694L
    private val SWITCHES = mapOf(
        "FX1InstLine" to 2, "FX2InstLine" to 3, "MIDIThru" to 10, "MIDIOverUSB" to 11, "LEDRingBrightness" to 25,
        "TapTempoLEDMode" to 26, "PresetNumbering" to 27, "GuitarPad" to 31, "TempoTapPitch" to 65, "BypassType" to 81,
        "P33OutputLevel" to 94, "P33ExpFsTip" to 95, "P33ExpFsRing" to 96)
    private val NUMBERS = mapOf("TempoGlobal" to 15, "UsbIn12Trim" to 153)
    private val CHOICES = mapOf(
        "MIDIBaseChannel" to 9, "MIDIPCSendReceive" to 12, "MIDIClockRXSource" to 13, "TempoSelect" to 14,
        "FSTouchSelect" to 17, "FSPedal1Position" to 66, "Pedal1Polarity" to 68, "Pedal2Polarity" to 69,
        "FSPedal2Position" to 71, "SnapshotEdits" to 73, "MIDIClockTxDest" to 76, "MIDIPCSend" to 77,
        "P33FS3Function" to 97, "P33FS4Function" to 98, "P33FS5Function" to 99, "SnapshotReselect" to 103,
        "AutoImpedence" to 127, "SnapshotCCSend" to 135, "LinkDualCabs" to 136, "P33ReturnType" to 154,
        "MasterVolSelect" to 156, "HeadphoneMonitor" to 158)

    private const val HEAD = 24
    private const val ROW = 36
    private const val MOST = 64L * 1024 * 1024      // no section of a backup comes near this inflated; a file that says more is not one

    fun isOne(bytes: ByteArray) = bytes.size >= 4 && bytes[0] == 'A'.code.toByte() && bytes[1] == 'F'.code.toByte() && bytes[2] == '6'.code.toByte() && bytes[3] == 'L'.code.toByte()

    /** The index alone: what the file says it holds. */
    fun sections(bytes: ByteArray): List<Section> {
        if (!isOne(bytes) || bytes.size < HEAD) throw Refused("not a backup of HX Edit")
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val at = b.getLong(8); val count = b.getLong(16)
        if (at < HEAD || count < 0 || count > 4096 || at + count * ROW > bytes.size) throw Refused("the backup's index is not where the file says (it may be cut short)")
        return List(count.toInt()) { i ->
            val o = (at + i * ROW).toInt()
            val tag = String(ByteArray(4) { bytes[o + 3 - it] }, Charsets.ISO_8859_1)
            val s = Section(tag, b.getLong(o + 4), b.getLong(o + 12), b.getInt(o + 20) == 1, b.getLong(o + 24))
            if (s.offset < 0 || s.size < 0 || s.offset + s.size > bytes.size || s.inflated < 0 || s.inflated > MOST) throw Refused("the backup's section ${s.tag} is not inside the file")
            s
        }
    }

    /** A section's bytes, inflated when the index says it is deflated. */
    fun bytes(file: ByteArray, s: Section): ByteArray {
        if (!s.deflated) return file.copyOfRange(s.offset.toInt(), (s.offset + s.size).toInt())
        val inflater = Inflater()
        try {
            inflater.setInput(file, s.offset.toInt(), s.size.toInt())
            val out = ByteArray(s.inflated.toInt())
            var n = 0
            while (n < out.size && !inflater.finished()) {
                val got = inflater.inflate(out, n, out.size - n)
                if (got == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                n += got
            }
            if (n != out.size) throw Refused("the backup's section ${s.tag} is cut short")
            return out
        } catch (e: DataFormatException) { throw Refused("the backup's section ${s.tag} is damaged: ${e.message}") } finally { inflater.end() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.obj() = this as? Map<String, Any?>

    /** The backup's presets, each with its position in its setlist. A backup with more than one setlist gives them all, one setlist after the other. */
    fun open(file: ByteArray): Opened {
        val sections = sections(file)
        val info = sections.firstOrNull { it.tag == "HXDI" && !it.deflated && it.size >= 24 }?.let { ByteBuffer.wrap(bytes(file, it)).order(ByteOrder.LITTLE_ENDIAN) }
        val name = sections.firstOrNull { it.tag == "SLNM" }?.let { String(bytes(file, it), Charsets.UTF_8).substringBefore('\u0000') }.orEmpty()
        val presets = ArrayList<Entry>()
        for (s in sections.filter { it.tag.matches(Regex("SL\\d\\d")) }.sortedBy { it.tag }) {
            val root = try { Json.parse(String(bytes(file, s), Charsets.UTF_8)).obj() } catch (e: IllegalArgumentException) { throw Refused("the backup's presets are damaged: ${e.message}") }
            val list = root?.get("data").obj()?.get("presets") as? List<*> ?: throw Refused("the backup's section ${s.tag} holds no presets")
            list.forEachIndexed { i, p ->
                val data = p.obj() ?: return@forEachIndexed
                if (data["tone"].obj() == null) return@forEachIndexed          // an empty position
                presets += Entry(i, data["meta"].obj()?.get("name") as? String ?: "", data)
            }
        }
        if (sections.none { it.tag.matches(Regex("SL\\d\\d")) }) throw Refused("the backup holds no presets")
        val device = info?.getInt(0)?.toLong() ?: 0
        val settings = sections.firstOrNull { it.tag == "GLOB" && device == STOMP }?.let { settings(bytes(file, it)) }.orEmpty()
        return Opened(device, info?.getInt(4)?.toLong()?.and(0xffffffffL) ?: 0, info?.getInt(16)?.toLong()?.and(0xffffffffL) ?: 0, sections, name, presets, settings)
    }

    /** What of the Global Settings has a place on the unit, each in the unit's own type; one written another way is left out. */
    private fun settings(json: ByteArray): Map<Int, Mp> {
        val root = try { Json.parse(String(json, Charsets.UTF_8)).obj() } catch (e: IllegalArgumentException) { throw Refused("the backup's Global Settings are damaged: ${e.message}") }
        val out = java.util.TreeMap<Int, Mp>()
        for ((k, v) in root?.get("System").obj().orEmpty() + root?.get("DSP").obj().orEmpty()) {
            SWITCHES[k]?.let { id -> (v as? Boolean)?.let { out[id] = Mp.Bool(it) } }
            NUMBERS[k]?.let { id -> (v as? Double)?.let { out[id] = Mp.F32(it.toFloat()) } }
            CHOICES[k]?.let { id -> (v as? Double)?.let { if (it == Math.rint(it)) out[id] = Mp.Int(it.toLong()) } }
        }
        return out
    }
}
