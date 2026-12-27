// What the app's shared files still ask of Android, answered on a computer. Each of these goes away as its use in the app moves
// behind an interface of the app's own (Cable was the first).
@file:Suppress("unused", "UNUSED_PARAMETER")

package android.content

import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties

open class Context {
    val applicationContext get() = this
    val packageName = "br.app.hxpad"
    val resources = Resources
    val assets = Assets
    val contentResolver = ContentResolver
    val filesDir: File get() = File(home, "files").apply { mkdirs() }
    val cacheDir: File get() = File(home, "cache").apply { mkdirs() }
    fun getString(id: Int, vararg args: Any?): String = Resources.getString(id, *args)
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = synchronized(kept) { kept.getOrPut(name) { SharedPreferences(File(home, "$name.properties")) } }
    fun startActivity(i: Intent) = java.awt.Desktop.getDesktop().browse(java.net.URI(i.data.toString()))
    fun registerComponentCallbacks(c: ComponentCallbacks) {}
    fun unregisterComponentCallbacks(c: ComponentCallbacks) {}
    fun checkSelfPermission(p: String) = 0

    companion object {
        const val MODE_PRIVATE = 0
        private val kept = HashMap<String, SharedPreferences>()
        /** where the program keeps what is the user's: each system's own place for it, or the one a test gives */
        val home: File by lazy {
            val user = System.getProperty("user.home")
            val os = System.getProperty("os.name").lowercase()
            File(System.getProperty("hxpad.home") ?: when {
                "mac" in os -> "$user/Library/Application Support/HXpad"
                "win" in os -> (System.getenv("APPDATA") ?: user) + "/HXpad"
                else -> (System.getenv("XDG_DATA_HOME") ?: "$user/.local/share") + "/hxpad"
            }).apply { mkdirs() }
        }
    }
}

object Assets { fun open(name: String): InputStream = javaClass.getResourceAsStream("/$name") ?: throw java.io.FileNotFoundException(name) }

object ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = uri.file.inputStream()
    fun openOutputStream(uri: Uri, mode: String): OutputStream? = uri.file.outputStream()
}

interface ComponentCallbacks { fun onConfigurationChanged(newConfig: Configuration); fun onLowMemory() }

class Intent(val action: String, val data: Uri) { companion object { const val ACTION_VIEW = "view" } }

/** One file each, written whole and then put in the old one's place; only the user may read it (the paired bridges' codes are in one). */
class SharedPreferences(private val file: File) {
    private val values = Properties().apply { if (file.isFile) file.inputStream().use(::load) }
    @Synchronized fun getString(k: String, d: String?): String? = values.getProperty(k) ?: d
    @Synchronized fun getLong(k: String, d: Long) = values.getProperty(k)?.toLongOrNull() ?: d
    @Synchronized fun getBoolean(k: String, d: Boolean) = values.getProperty(k)?.toBooleanStrictOrNull() ?: d
    @Synchronized fun getStringSet(k: String, d: Set<String>?): Set<String>? = values.getProperty(k)?.let { v -> v.split('\n').filter { it.isNotEmpty() }.toSet() } ?: d
    @Synchronized fun contains(k: String) = values.containsKey(k)
    val all: Map<String, String> @Synchronized get() = values.stringPropertyNames().associateWith { values.getProperty(it) }
    fun edit() = Editor()

    inner class Editor {
        private val changes = ArrayList<(Properties) -> Unit>()
        private fun set(k: String, v: String?) = apply { changes += { p -> if (v == null) p.remove(k) else p.setProperty(k, v) } }
        fun putString(k: String, v: String?) = set(k, v)
        fun putLong(k: String, v: Long) = set(k, "$v")
        fun putBoolean(k: String, v: Boolean) = set(k, "$v")
        fun putStringSet(k: String, v: Set<String>?) = set(k, v?.joinToString("\n"))
        fun remove(k: String) = set(k, null)
        fun clear() = apply { changes += { it.clear() } }
        fun apply() { commit() }
        fun commit(): Boolean = synchronized(this@SharedPreferences) {
            changes.forEach { it(values) }
            val next = File.createTempFile(file.name, ".new", file.parentFile)      // made for the user's eyes alone
            next.outputStream().use { values.store(it, null) }
            java.nio.file.Files.move(next.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            true
        }
    }
}
