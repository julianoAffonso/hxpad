/**
 * What the files the two versions share (shared/) ask of the system, answered on a computer. Android's answers are in
 * app/src/main/kotlin/br/app/hxpad/platform, under the same names: a new need of the shared files is one more name in both.
 */
package br.app.hxpad.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.lifecycle.ViewModel
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.Properties

open class Context {
    val resources = Resources
    val assets = Assets
    val contentResolver = ContentResolver
    val noBackupFilesDir: File get() = home
    val filesDir: File get() = File(home, "files").apply { mkdirs() }
    val cacheDir: File get() = File(home, "cache").apply { mkdirs() }
    fun getString(id: Int, vararg args: Any?): String = Resources.getString(id, *args)

    companion object {
        internal val stores = HashMap<String, Store>()
        /** where the program keeps what is the user's: each system's own place for it, or the one a test gives */
        val home: File by lazy {
            val user = System.getProperty("user.home")
            val os = System.getProperty("os.name").lowercase()
            File(System.getProperty("hxpad.home") ?: when {
                "mac" in os -> "$user/Library/Application Support/HXpad"
                "win" in os -> (System.getenv("APPDATA") ?: user) + "/HXpad"
                else -> (System.getenv("XDG_DATA_HOME") ?: "$user/.local/share") + "/hxpad"
            }).apply { mkdirs(); if (Linux.here) ownersAlone(this) }
        }
        /** what is kept (the paired bridges' codes, TONE3000's token) is for this user's eyes: Linux's folders are made open to others */
        internal fun ownersAlone(folder: File) { runCatching { java.nio.file.Files.setPosixFilePermissions(folder.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) } }
    }
}

class Application : Context() {
    /** what outlives its screen (see [lasting]) */
    val models = HashMap<Class<*>, ViewModel>()
}

open class AndroidViewModel(private val app: Application) : ViewModel() { @Suppress("UNCHECKED_CAST") fun <T : Application> getApplication(): T = app as T }

object Assets { fun open(name: String): InputStream = javaClass.getResourceAsStream("/$name") ?: throw java.io.FileNotFoundException(name) }

/** The files the user picked. */
object ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = read[uri]?.invoke() ?: uri.file.inputStream()
    fun openOutputStream(uri: Uri, @Suppress("UNUSED_PARAMETER") mode: String): OutputStream? = written[uri] ?: uri.file.outputStream()
    fun delete(uri: Uri) = deleting(uri)

    // the tests' documents, which are no files
    internal val read = java.util.concurrent.ConcurrentHashMap<Uri, () -> InputStream>()
    internal val written = java.util.concurrent.ConcurrentHashMap<Uri, OutputStream>()
    internal var deleting: (Uri) -> Unit = { it.file.delete() }
}

/** Read as Android reads one: what a page answers with is taken as it comes, a space or an accent in it is no reason to fail. */
data class Uri(private val text: String) {
    private val rest = text.substringAfter("://", "").substringBefore('#')
    val scheme: String? get() = text.substringBefore(':', "").ifEmpty { null }
    val host: String? get() = rest.substringBefore('?').substringBefore('/').substringBefore(':').ifEmpty { null }
    /** only of one made by [fromFile] */
    val file: File get() = File(java.net.URI(text))
    val lastPathSegment: String? get() = plain(text.substringBefore('#').substringBefore('?').substringAfterLast('/'), false).ifEmpty { null }
    fun getQueryParameter(k: String): String? = rest.substringAfter('?', "").split('&').firstOrNull { plain(it.substringBefore('='), true) == k }?.let { plain(it.substringAfter('=', ""), true) }
    private fun plain(s: String, plus: Boolean) = runCatching { java.net.URLDecoder.decode(if (plus) s else s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
    override fun toString() = text
    companion object {
        fun parse(text: String) = Uri(text)
        fun fromFile(f: File) = Uri(f.toURI().toString())
    }
}

class Configuration { val locales = listOf(Locale.getDefault()) }

/** The app's texts, in the computer's language: Portuguese, or English for every other. */
object Resources {
    val configuration get() = Configuration()
    val portuguese get() = (System.getProperty("hxpad.language") ?: Locale.getDefault().language) == "pt"
    private val texts by lazy {
        val language = if (portuguese) "pt" else "en"
        Properties().apply { Resources::class.java.getResourceAsStream("/texts-$language.properties")!!.use(::load) }
    }
    fun getString(id: Int, vararg args: Any?): String = texts.getProperty("$id").let { if (args.isEmpty()) it else String.format(Locale.getDefault(), it, *args) }
}

/** One file each, written whole and then put in the old one's place; only the user may read it (the paired bridges' codes are in one). */
class Store(private val file: File) {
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
        fun commit(): Boolean = synchronized(this@Store) {
            changes.forEach { it(values) }
            val next = java.nio.file.Files.createTempFile(file.parentFile.toPath(), file.name, ".new").toFile()      // made for the user's eyes alone (File's own is not)
            next.outputStream().use { values.store(it, null) }
            // on Windows an antivirus may be reading the file for a moment, and it cannot be replaced meanwhile
            var tries = 0
            while (true) try { java.nio.file.Files.move(next.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); break }
                catch (e: java.nio.file.AccessDeniedException) { if (++tries > 20) throw e; Thread.sleep(50) }
            true
        }
    }
}

/** The program's own small store of that name. */
fun Context.kept(name: String): Store = synchronized(Context.stores) { Context.stores.getOrPut(name) { Store(File(Context.home, "$name.properties")) } }

val LocalContext = staticCompositionLocalOf<Context> { error("no context given") }
val LocalResources = staticCompositionLocalOf { Resources }
val LocalConfiguration = staticCompositionLocalOf { Configuration() }

@Composable fun stringResource(id: Int, vararg args: Any): String = Resources.getString(id, *args)
/** the only picture the shared screens show: TONE3000's name */
@Composable fun painterResource(@Suppress("UNUSED_PARAMETER") id: Int) = remember { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Assets.open("tone3000_logo.png").use { it.readBytes() }).toComposeImageBitmap()) }

/** What Escape does: the last screen that asked for it has it, as Android's back. */
object Back {
    private val stack = ArrayList<() -> Unit>()
    internal fun put(a: () -> Unit) { stack += a }
    internal fun drop(a: () -> Unit) { stack -= a }
    fun go(): Boolean = stack.lastOrNull()?.also { it() } != null
}

@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val now = rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val a = { now.value() }
        if (enabled) Back.put(a)
        onDispose { Back.drop(a) }
    }
}

/** What this computer is called on the bridge it goes through. */
val deviceName: String by lazy { runCatching { java.net.InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.ifEmpty { null } ?: "HXpad" }

/** The user's browser at an address; throws where there is none. */
fun Context.openPage(address: String) {
    // Java opens one only where GNOME's libraries are (not on KDE, for one): Linux's own tool first
    if (Linux.here && runCatching { open("xdg-open", address) }.isSuccess) return
    java.awt.Desktop.getDesktop().browse(java.net.URI(address))
}

private fun open(tool: String, address: String) {
    val p = ProcessBuilder(tool, address).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
    System.getProperty("jpackage.app-path")?.let { br.app.hxpad.bridge.Updates.clean(p.environment(), File(it)) }      // the browser is no Java of ours
    p.start()
}

/** A computer's language does not change under a program that runs. */
fun Application.followLanguage(@Suppress("UNUSED_PARAMETER") changed: (Configuration) -> Unit): () -> Unit = {}

/** On the thread of the screens: at once when this is it. */
fun onMain(work: () -> Unit) { if (EventQueue.isDispatchThread()) work() else EventQueue.invokeLater(work) }

fun warn(what: String, e: Throwable? = null) { System.err.println("hxpad: $what" + (e?.let { " ($it)" } ?: "")) }

/** The system's own window for files. */
object Files {
    private fun ask(mode: Int, name: String = "", many: Boolean = false): List<Uri> {
        val d = FileDialog(Frame.getFrames().firstOrNull { it.isVisible }, "HXpad", mode)
        if (name.isNotEmpty()) d.file = name
        d.isMultipleMode = many
        d.isVisible = true
        return d.files.map(Uri::fromFile)
    }
    fun open(): Uri? = ask(FileDialog.LOAD).firstOrNull()
    fun openMany(): List<Uri> = ask(FileDialog.LOAD, many = true)
    fun save(name: String): Uri? = ask(FileDialog.SAVE, fileName(name)).firstOrNull()
    /** A suggested name Windows takes: a preset's name may have what it refuses. */
    fun fileName(name: String, os: String = System.getProperty("os.name")) = if (!os.startsWith("Windows")) name else name.replace(Regex("""[<>:"/\\|?*\x00-\x1F]"""), "_").trimEnd(' ', '.').ifEmpty { "HXpad" }
}

/** The system's window to pick one file; the picked one, or null. */
@Composable fun rememberFilePicker(onPicked: (Uri?) -> Unit): () -> Unit { val now = rememberUpdatedState(onPicked); return remember { { now.value(Files.open()) } } }

/** Whether a QR code can be read here. */
const val READS_QR = false
/**
 * Whether a page in the browser can hand the program a link (hxpad://): a Mac does, by the package's Info.plist, the Windows
 * package by what it writes in the registry, and Linux by its menu entry. Elsewhere TONE3000 is signed in to with a code.
 */
val TAKES_LINKS get() = System.getProperty("os.name").let { os -> val launcher = System.getProperty("jpackage.app-path")
    "mac" in os.lowercase() || os.startsWith("Windows") && launcher != null || Linux.here && Linux.takesLinks(launcher) }

/** The right to reach the local network: a computer's program has it (macOS asks by itself, on the first try). */
class NetworkAccess internal constructor(val allowed: () -> Boolean, val ask: () -> Unit)
@Composable fun rememberNetworkAccess(onAnswer: (Boolean) -> Unit): NetworkAccess = NetworkAccess({ true }, { onAnswer(true) })

/** Keeps the computer from going to sleep while there is work on the unit; the program itself no system here ends. */
fun Context.keepAlive() = Awake.whileWorking()
private object Awake {
    private var on = false
    @Synchronized private fun over(): Boolean = (br.app.hxpad.UnitWork.running.value == 0).also { if (it) on = false }
    @Synchronized fun whileWorking() {
        if (on) return
        if (System.getProperty("os.name").startsWith("Windows")) {
            on = true
            // Windows ties it to the thread that asked
            kotlin.concurrent.thread(name = "awake", isDaemon = true) { br.app.hxpad.bridge.windows.Windows.awake { while (!over()) Thread.sleep(500) } }
            return
        }
        val mac = "mac" in System.getProperty("os.name").lowercase()
        if (!mac && !Linux.here) return
        val command = if (mac) listOf("caffeinate", "-is", "-w", "${ProcessHandle.current().pid()}") else Linux.INHIBIT
        // a Linux with no systemd has no such tool: the work goes on all the same
        val p = runCatching { ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull() ?: return
        on = true
        kotlin.concurrent.thread(name = "awake", isDaemon = true) { try { while (!over()) Thread.sleep(500) } finally { runCatching { p.outputStream.close() }; if (mac) p.destroy() } }
    }
}

/** A file of the user's is read for as long as it is there. */
fun Context.keepReading(@Suppress("UNUSED_PARAMETER") uri: Uri) {}
fun Context.stillReadable(): (Uri) -> Boolean = { runCatching { it.file.isFile }.getOrDefault(false) }

/** A model that outlives its screen, for as long as the program runs. */
@Composable inline fun <reified T : ViewModel> lasting(crossinline make: (Application) -> T): T {
    val app = LocalContext.current as Application
    return remember { app.models.getOrPut(T::class.java) { make(app) } as T }
}
