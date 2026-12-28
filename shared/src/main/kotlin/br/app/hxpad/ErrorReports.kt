package br.app.hxpad

import br.app.hxpad.platform.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The app's serious errors go, by themselves, to a relay of the maker's: no screen, no button.
 * The relay (tools/error-relay) passes them to the queue the maker follows; the queue's name is not here, where anyone could read it.
 * A crash, or an error a background thread caught, is written to a small queue with what was on the app's own window (a
 * small JPEG, when it can be drawn) and sent at once or the next time the app opens with internet; sent, it is deleted. The
 * queue keeps the last MAX_KEPT only.
 *
 * Nothing leaves without the relay's address (a build made without it) or offline. The text carries the error, the screen's name, the
 * device, the app's version and the unit's firmware; the picture shows what was on that screen, a preset's name and values with it.
 * No preset, IR or setting is sent as a file.
 *
 * The user turns them off in About ([turn]): from then on nothing is written or sent, and what was waiting is deleted.
 */
object ErrorReports {
    /** The screen in view, as the navigation names it (set by the nav host). */
    @Volatile var screen: String = ""

    /** The unit on the cable, as it named itself (set when it connects). */
    @Volatile var unit: String = ""

    private var dir: File? = null
    private var relay: String = ""
    private var version: String = ""
    private var internetOn: () -> Boolean = { true }
    private var online: () -> Boolean = { false }
    /** the device, its system and its version, as the report names it */
    internal var device = "?"
    /** draws the program's own window into the first file and then gives it the second's name; without one the text goes alone */
    internal var capture: (part: File, to: File) -> Unit = { _, _ -> }
    /** takes out of an error's text what tells of the device's user; a computer's errors name its folders */
    internal var clean: (String) -> String = { it }
    /** how many windows of the program's are open over the screen (see [AppDialog]) */
    @Volatile internal var dialogs = 0
    private val sending = AtomicBoolean(false)
    private val _on = MutableStateFlow(true)
    /** Whether the user lets the reports go; so until they say otherwise. */
    val on: StateFlow<Boolean> = _on.asStateFlow()

    /** What the user chose the last time, read before anything can be reported ([setUp]). */
    internal fun choice(kept: Store) { _on.value = kept.getBoolean(ON, true) }

    /** The user's choice, for now and for the next times the app opens. */
    fun turn(on: Boolean, kept: Store) {
        _on.value = on
        if (!on) forget()
        runCatching { kept.edit().putBoolean(ON, on).apply() }       // a computer's full disk throws here: the choice holds until the program ends
    }

    private fun forget() { dir?.listFiles().orEmpty().filter { f -> KINDS.any { f.name.endsWith(it) } }.forEach { it.delete() } }
    private val seen = HashSet<String>()   // one report per error and session: a loop that fails doesn't fill the queue
    internal var reached: () -> Unit = {}       // for a test: the relay answered the call, and nothing was sent yet
    internal var post: (text: String, image: File?) -> Boolean = ::send   // the tests take its place

    internal fun setUp(dir: File, relay: String, version: String, internetOn: () -> Boolean, online: () -> Boolean) {
        this.dir = dir; this.relay = relay; this.version = version; this.internetOn = internetOn; this.online = online
        synchronized(seen) { seen.clear() }
        if (!on.value) forget()
        // what an app closed in the middle of a report left: the text is still good, half a picture is not, nor one with no text
        for (f in dir.listFiles().orEmpty()) when {
            f.name.endsWith(NEW) -> f.renameTo(File(dir, f.name.removeSuffix(NEW) + TEXT))
            f.name.endsWith(PART) || f.name.endsWith(IMAGE) && !File(dir, f.name.removeSuffix(IMAGE) + TEXT).isFile && !File(dir, f.name.removeSuffix(IMAGE) + NEW).isFile -> f.delete()
        }
    }

    /** An error a background thread caught instead of crashing: reported once, and sent now. */
    fun background(error: Throwable) {
        if (dir == null || error is InterruptedException) return
        runCatching { if (record(error, crash = false)) Thread({ flush() }, "error-report").start() }
    }

    /** Sends what is waiting (app open, or right after an error that didn't close the app). Never on the main thread. */
    fun flush() {
        val d = dir ?: return
        if (!on.value || relay.isEmpty() || !internetOn() || !online() || !sending.compareAndSet(false, true)) return
        try {
            // asked again after each: another error may have come while one was on its way
            while (on.value) {
                val text = d.listFiles { f -> f.name.endsWith(TEXT) }?.minByOrNull { it.name } ?: break
                val image = File(d, text.name.removeSuffix(TEXT) + IMAGE).takeIf { it.isFile }
                if (!post(text.readText(), image)) return   // still offline, or the service refused: the rest waits too
                image?.delete(); if (!text.delete()) return
            }
        } catch (_: Throwable) {
        } finally { sending.set(false) }
    }

    // writes the report to the queue; false when this error was already reported in this session
    internal fun record(error: Throwable, crash: Boolean): Boolean {
        val d = dir ?: return false
        if (!on.value) return false
        val trace = error.stackTraceToString().lineSequence().take(TRACE_LINES).joinToString("\n")
        val key = trace.lineSequence().take(3).joinToString("|")
        if (!synchronized(seen) { seen.add(key) }) return false
        d.mkdirs()
        val name = System.currentTimeMillis().toString()
        val text = buildString {
            append(if (crash) "O app fechou" else "Erro em segundo plano").append('\n')
            append("Tela: ").append(screen.ifEmpty { "?" }).append('\n')
            append("Aparelho: ").append(device).append('\n')
            append("Versão: ").append(version).append('\n')
            append("HX Stomp: ").append(unit.ifEmpty { "?" }).append('\n')
            append("Quando: ").append(SimpleDateFormat("dd/MM HH:mm", Locale.ROOT).format(Date())).append("\n\n")
            append(clean(trace))
        }.take(TEXT_CHARS)
        // sent only when whole: the text takes its own name after the picture has
        val written = File(d, name + NEW).apply { writeText(text) }
        // the window as it was, when it can still be had; never after running out of memory
        if (error !is OutOfMemoryError) runCatching { capture(File(d, name + PART), File(d, name + IMAGE)) }
        written.renameTo(File(d, name + TEXT))
        // only the newest stay: a weak tablet must not fill up with reports nobody got
        d.listFiles { f -> f.name.endsWith(TEXT) }?.sortedBy { it.name }?.dropLast(MAX_KEPT)?.forEach { old ->
            old.delete(); File(d, old.name.removeSuffix(TEXT) + IMAGE).delete()
        }
        if (!on.value) forget()     // turned off while this one was being written
        return true
    }

    /** The report in the form the relay takes (tools/error-relay/worker.js). */
    internal fun body(text: String, image: File?): ByteArray = org.json.JSONObject().put("text", text).apply {
        if (image != null) put("image", java.util.Base64.getEncoder().encodeToString(image.readBytes()))
    }.toString().toByteArray()

    // true when the report is done with: taken, or one the relay will never take, which must not hold the others
    private fun send(text: String, image: File?): Boolean = runCatching {
        val c = URL(relay).openConnection() as HttpURLConnection
        try {
            val body = body(text, image)
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setFixedLengthStreamingMode(body.size)
            c.connect(); reached()
            if (!on.value) return@runCatching false     // turned off while it was being reached
            c.outputStream.use { it.write(body) }
            c.responseCode in DONE
        } finally { c.disconnect() }
    }.getOrDefault(false)

    private val DONE = setOf(200, 400, 413)
    private const val TEXT = ".txt"
    private const val NEW = ".new"
    private const val PART = ".part"
    private const val IMAGE = ".jpg"
    private val KINDS = listOf(TEXT, NEW, PART, IMAGE)
    /** the store the choice is kept in, and its name there */
    const val KEPT = "reports"
    internal const val ON = "on"
    internal const val MAX_KEPT = 5
    private const val TRACE_LINES = 14
    private const val TEXT_CHARS = 3_000    // the relay takes no more
    private const val TIMEOUT_MS = 10_000
}
