package br.app.hxpad

import android.content.Context
import br.app.hxpad.core.FirmwareCatalog
import br.app.hxpad.core.FirmwareSettings
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The names read from the user's own firmware file. The app ships the models, knobs and Global Settings of Line 6's firmware
 * and of HXtra's features; a build with something of its own (a fork's knob, a new block) has names the app cannot know.
 * They are in that build's .hxf, which its owner has: read here on the device (core's `FirmwareCatalog` and
 * `FirmwareSettings`) and kept in the app's own files, so the file is asked for once. Nothing of the file leaves the device,
 * and the file itself is not kept.
 *
 * What is kept is of one file, and is one file here, put in the last one's place in a single step: whatever stops the app,
 * the old names are there whole or the new ones are.
 */
class Learned(context: Context) {
    /** What was read, for the screen: the file's name, how many models and settings, the settings left out, and when. */
    data class What(val file: String, val models: Int, val settings: Int, val leftOut: Int, val at: Long,
                    /** the unit the file is for (a key of core's `RamImage.PRODUCTS`); 0 for one read before this was kept */
                    val product: Int = 0)

    /** What is kept, ready for use. [settings]: null when the file's could not be read (a build that moved its menu): the app's own list stays then. */
    class Kept(val what: What, val catalog: Catalog, val settings: List<Settings.Def>?)

    /** A file read and not kept yet. */
    class Fresh internal constructor(internal val kept: Kept, internal val catalog: String, internal val settings: String?)

    private val dir = File(context.filesDir, "learned")
    private val whole = File(dir, "names.zip")
    /** as versions up to 0.1.261 kept it: three files, one for each part */
    private val old = listOf(CATALOG, SETTINGS, WHAT).map { File(dir, it) }

    private var looked = false
    private var inUse: Kept? = null

    /** What is kept, or null. Read from the device once: a session that begins again finds it here. */
    @Synchronized fun kept(): Kept? {
        if (!looked) { inUse = runCatching { if (whole.exists()) open() else openOld() }.getOrNull(); looked = true }
        return inUse
    }

    val what: What? get() = kept()?.what
    fun catalog(): Catalog? = kept()?.catalog
    fun settings(): List<Settings.Def>? = kept()?.settings

    private fun open(): Kept? = ZipFile(whole).use { zip ->
        fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).bufferedReader().use { it.readText() } }
        made(text(WHAT)!!, text(CATALOG)!!, text(SETTINGS))
    }

    private fun openOld(): Kept? {
        val (catalog, settings, what) = old
        return if (catalog.exists() && what.exists()) made(what.readText(), catalog.readText(), settings.takeIf { it.exists() }?.readText()) else null
    }

    private fun made(what: String, catalog: String, settings: String?): Kept? {
        val o = JSONObject(what)
        return Kept(What(o.getString("file"), o.getInt("models"), o.getInt("settings"), o.optInt("leftOut"), o.getLong("at"), o.optInt("product")),
            Catalog.parse(catalog).takeIf { it.size > 0 } ?: return null, settings?.let(::defs))
    }

    private fun defs(json: String): List<Settings.Def>? = runCatching { Settings.learned(json).takeIf { it.size > Settings.learned("[]").size } }.getOrNull()

    /**
     * Reads the firmware file [open] gives (twice: once for the models, once for the settings); nothing is kept yet. A file
     * that is no HX Stomp firmware, or one the reader cannot place, throws core's `CatalogException`. The settings are the
     * part that may fail on its own (they are found by running the firmware's menu code): then there are models and no settings.
     */
    fun read(file: String, open: () -> InputStream): Fresh {
        val read = FirmwareCatalog.read(open())
        val catalog = Catalog.parse(read.json)
        val settings = runCatching { FirmwareSettings.read(open()) }.getOrNull()
        return Fresh(Kept(What(file, catalog.size, settings?.let { Settings.parse(it.json).size } ?: 0, settings?.leftOut?.size ?: 0, System.currentTimeMillis(), read.product),
            catalog, settings?.let { defs(it.json) }), read.json, settings?.json)
    }

    /** Keeps what was read in the place of what was kept before, which stays in use when this fails (a full device). */
    @Synchronized fun keep(fresh: Fresh): What {
        dir.mkdirs()
        val what = fresh.kept.what
        val part = File(dir, whole.name + ".part")
        try {
            FileOutputStream(part).use { out ->
                val zip = ZipOutputStream(out)
                fun put(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
                put(WHAT, JSONObject().put("file", what.file).put("models", what.models).put("settings", what.settings).put("leftOut", what.leftOut).put("at", what.at).put("product", what.product).toString())
                put(CATALOG, fresh.catalog)
                if (fresh.settings != null) put(SETTINGS, fresh.settings)
                zip.finish(); out.flush(); out.fd.sync()
            }
            if (!part.renameTo(whole)) throw IOException("the names could not be kept on this device")
        } finally { part.delete() }
        old.forEach { it.delete() }         // only now: until here they were what is kept
        inUse = fresh.kept; looked = true
        return what
    }

    /** [read] and [keep] at once. */
    fun learn(file: String, open: () -> InputStream): What = keep(read(file, open))

    @Synchronized fun forget() {
        old.forEach { it.delete() }         // before the newer one, which stands in front of them
        dir.deleteRecursively()
        inUse = null; looked = true
    }

    private companion object {
        const val CATALOG = "catalog.json"
        const val SETTINGS = "settings.json"
        const val WHAT = "what.json"
    }
}
