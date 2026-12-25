package br.app.hxpad.core

import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * HX Edit's setlist (.hls) and bundle of setlists (.hlb), read and written. Laid out as HX Edit 3.82's own code writes
 * them (read in the program; no file made by it was at hand): JSON with a "schema" ("L6Setlist", version 2; "L6PresetBundle",
 * version 1) and the content either under "data" or, packed, under "encoded_data": Base64 of the zlib stream of its JSON,
 * with "compression" giving the unpacked size and its CRC-32. A setlist's content is {"meta": {"name"}, "presets": [one a
 * position, each what a .hlx holds under "data", or {}]}; a bundle's holds "setlists", a list of those.
 */
object Hls {
    class Refused(why: String) : Exception(why)

    /** [backup]: the presets as a backup of HX Edit gives them, each at its position; [setlists]: how many hold any. */
    class Opened(val backup: Hxb.Opened, val setlists: Int)

    private const val SETLIST = "L6Setlist"
    private const val BUNDLE = "L6PresetBundle"
    private const val MOST = 64 * 1024 * 1024

    @Suppress("UNCHECKED_CAST")
    private fun Any?.obj() = this as? Map<String, Any?>

    /** The file's presets, or null when it is no setlist and no bundle (a preset file is JSON too). */
    fun open(text: String): Opened? {
        val root = try { Json.parse(text).obj() } catch (e: IllegalArgumentException) { return null } ?: return null
        val schema = root["schema"] as? String
        if (schema != SETLIST && schema != BUNDLE) return null
        val data = (if (root["encoded_data"] != null) unpack(root) else root["data"].obj()) ?: throw Refused("the file has nothing in it")
        val lists = if (schema == SETLIST) listOf(data) else (data["setlists"] as? List<*> ?: throw Refused("the bundle holds no setlists")).mapNotNull { it.obj() }
        val names = lists.map { it["meta"].obj()?.get("name") as? String ?: "" }
        val presets = lists.map { list ->
            (list["presets"] as? List<*> ?: emptyList<Any?>()).mapIndexedNotNull { i, p ->
                val d = p.obj()?.takeIf { it["tone"].obj() != null } ?: return@mapIndexedNotNull null
                Hxb.Entry(i, d["meta"].obj()?.get("name") as? String ?: "", d)
            }
        }
        val used = presets.count { it.isNotEmpty() }
        if (used == 0) throw Refused("the file holds no presets")
        return Opened(Hxb.Opened(0, 0, 0, emptyList(), if (used == 1) names[presets.indexOfFirst { it.isNotEmpty() }] else "", presets.flatten()), used)
    }

    private fun unpack(root: Map<String, Any?>): Map<String, Any?> {
        val how = root["compression"].obj() ?: throw Refused("the file does not say how it is packed")
        if (how["type"] != "zlib" || root["encoding"] != "Base64") throw Refused("the file is packed in a way this app does not read")
        val size = (how["decompressed_size"] as? Double)?.toInt()?.takeIf { it in 1..MOST } ?: throw Refused("the file does not say its size")
        val packed = try { Base64.getMimeDecoder().decode(root["encoded_data"] as? String ?: throw Refused("the file has nothing in it")) }
            catch (e: IllegalArgumentException) { throw Refused("the file is damaged") }
        val out = ByteArray(size)
        val inflater = Inflater()
        try {
            inflater.setInput(packed)
            var n = 0
            while (n < size && !inflater.finished()) {
                val got = inflater.inflate(out, n, size - n)
                if (got == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                n += got
            }
            if (n != size) throw Refused("the file is cut short")
        } catch (e: DataFormatException) { throw Refused("the file is damaged") } finally { inflater.end() }
        if ((how["crc32"] as? Double)?.toLong() != CRC32().apply { update(out) }.value) throw Refused("the file is damaged: its checksum is not the content's")
        return try { Json.parse(String(out, Charsets.UTF_8)).obj() } catch (e: IllegalArgumentException) { null } ?: throw Refused("the file is damaged")
    }

    /**
     * A setlist file of these presets, one a position: each what `Hlx.write` puts under "data", or null for none. As a
     * [bundle], a file of setlists with this one in it, which is all an HX Stomp has.
     */
    fun write(name: String, presets: List<Map<String, Any?>?>, bundle: Boolean = false): String {
        val list = linkedMapOf("meta" to linkedMapOf("name" to name), "presets" to presets.map { it ?: emptyMap<String, Any?>() })
        val bytes = Json.write(if (bundle) linkedMapOf("meta" to linkedMapOf("name" to name), "setlists" to listOf(list)) else list).toByteArray(Charsets.UTF_8)
        val deflater = Deflater(9)
        val packed = java.io.ByteArrayOutputStream()
        try {
            deflater.setInput(bytes); deflater.finish()
            val buffer = ByteArray(65536)
            while (!deflater.finished()) packed.write(buffer, 0, deflater.deflate(buffer))
        } finally { deflater.end() }
        return Json.write(linkedMapOf("version" to (if (bundle) 1 else 2), "schema" to (if (bundle) BUNDLE else SETLIST), "meta" to linkedMapOf("name" to name),
            "compression" to linkedMapOf("type" to "zlib", "crc32" to CRC32().apply { update(bytes) }.value, "decompressed_size" to bytes.size),
            "encoding" to "Base64", "encoded_data" to Base64.getEncoder().encodeToString(packed.toByteArray())))
    }
}
