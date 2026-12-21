package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Session
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Everything of the unit that its owner made, in one zip: every stored preset as the unit keeps it (presets/NNN.hxp, the bytes
 * of its document), the presets' names, and the Global Settings by ID with their types. Nothing is changed on the unit: the
 * presets are read from their slots without being loaded.
 */
object Backup {
    const val FORMAT = 1
    /** the Global Settings' IDs a unit may answer: the main store, the I/O store and a customised firmware's own */
    private val SETTINGS = 0..255

    fun write(s: Session, names: List<String>, appVersion: String, out: OutputStream, progress: (done: Int, of: Int) -> Unit) {
        ZipOutputStream(out).use { zip ->
            val index = JSONArray()
            for ((i, name) in names.withIndex()) {
                progress(i, names.size)
                val doc = s.stored(i)
                index.put(JSONObject().put("slot", i).put("name", name).put("empty", doc == null))
                if (doc != null) {
                    zip.putNextEntry(ZipEntry("presets/%03d.hxp".format(i)))
                    zip.write(doc)
                    zip.closeEntry()
                }
            }
            val settings = JSONObject()
            for (id in SETTINGS) when (val v = s.global(id)) {
                is Mp.Bool -> settings.put(id.toString(), JSONObject().put("type", "bool").put("value", v.value))
                is Mp.Int -> settings.put(id.toString(), JSONObject().put("type", "int").put("value", v.value))
                is Mp.F32 -> settings.put(id.toString(), JSONObject().put("type", "float").put("value", v.value.toDouble()))
                else -> {}
            }
            progress(names.size, names.size)
            fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            entry("presets.json", index.toString(1))
            entry("settings.json", settings.toString(1))
            entry("manifest.json", JSONObject().put("format", FORMAT).put("app", "hxpad").put("version", appVersion)
                .put("device", "HX Stomp").put("presets", names.size).put("made", java.time.Instant.now().toString()).toString(1))
        }
    }
}
