package br.app.hxpad

import android.content.Context
import br.app.hxpad.core.FirmwareCatalog
import br.app.hxpad.core.FirmwareSettings
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/**
 * The names read from the user's own firmware file. The app ships the models, knobs and Global Settings of Line 6's firmware
 * and of HXtra's features; a build with something of its own (a fork's knob, a new block) has names the app cannot know.
 * They are in that build's .hxf, which its owner has: read here on the device (core's `FirmwareCatalog` and
 * `FirmwareSettings`) and kept in the app's own files, so the file is asked for once. Nothing of the file leaves the device,
 * and the file itself is not kept.
 *
 * What is kept is of one file. A unit that runs another build is not harmed by it: a block's knobs are named only when its
 * values are the catalog's (`Catalog.knobs`), and what does not fit falls back to the catalogs the app ships.
 */
class Learned(context: Context) {
    /** What was read, for the screen: the file's name, how many models and settings, the settings left out, and when. */
    data class What(val file: String, val models: Int, val settings: Int, val leftOut: Int, val at: Long)

    private val dir = File(context.filesDir, "learned")
    private val catalogFile = File(dir, "catalog.json")
    private val settingsFile = File(dir, "settings.json")
    private val whatFile = File(dir, "what.json")

    val what: What? get() = runCatching {
        val o = JSONObject(whatFile.readText())
        What(o.getString("file"), o.getInt("models"), o.getInt("settings"), o.optInt("leftOut"), o.getLong("at")).takeIf { catalogFile.exists() }
    }.getOrNull()

    fun catalog(): Catalog? = runCatching { Catalog.parse(catalogFile.readText()).takeIf { it.size > 0 } }.getOrNull()

    /** Null when the file's settings could not be read (a build that moved its menu): the app's own list stays then. */
    fun settings(): List<Settings.Def>? = runCatching { Settings.learned(settingsFile.readText()).takeIf { it.size > Settings.learned("[]").size } }.getOrNull()

    /**
     * Reads the firmware file [open] gives (twice: once for the models, once for the settings) and keeps what it says. A file
     * that is no HX Stomp firmware, or one the reader cannot place, throws core's `CatalogException` and what was kept
     * before stays. The settings are the part that may fail on its own (they are found by running the firmware's menu code):
     * then the models are kept and the settings are not.
     */
    fun learn(file: String, open: () -> InputStream): What {
        val catalog = FirmwareCatalog.json(open())
        val models = Catalog.parse(catalog).size
        val settings = runCatching { FirmwareSettings.read(open()) }.getOrNull()
        dir.mkdirs()
        catalogFile.writeText(catalog)
        if (settings != null) settingsFile.writeText(settings.json) else settingsFile.delete()
        val what = What(file, models, settings?.let { Settings.parse(it.json).size } ?: 0, settings?.leftOut?.size ?: 0, System.currentTimeMillis())
        whatFile.writeText(JSONObject().put("file", what.file).put("models", what.models).put("settings", what.settings).put("leftOut", what.leftOut).put("at", what.at).toString())
        return what
    }

    fun forget() { dir.deleteRecursively() }
}
