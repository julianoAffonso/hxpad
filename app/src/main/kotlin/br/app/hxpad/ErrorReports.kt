package br.app.hxpad

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    private var front: WeakReference<Activity>? = null
    private val sending = AtomicBoolean(false)
    private val seen = HashSet<String>()   // one report per error and session: a loop that fails doesn't fill the queue
    internal var post: (text: String, image: File?) -> Boolean = ::send   // the tests take its place

    fun start(app: Application) {
        if (dir != null) return
        relay = runCatching {
            app.packageManager.getApplicationInfo(app.packageName, android.content.pm.PackageManager.GET_META_DATA).metaData?.getString(META).orEmpty()
        }.getOrDefault("")
        if (relay.isEmpty()) return
        setUp(File(app.noBackupFilesDir, DIR), relay, runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty(), { true }) { true }      // offline, the send fails and the report waits
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { front = WeakReference(a) }
            override fun onActivityPaused(a: Activity) { if (front?.get() === a) front = null }
            override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // whatever happens here, the crash goes on as Android expects
            runCatching { record(error, crash = true) }
            before?.uncaughtException(thread, error)
        }
    }

    internal fun setUp(dir: File, relay: String, version: String, internetOn: () -> Boolean, online: () -> Boolean) {
        this.dir = dir; this.relay = relay; this.version = version; this.internetOn = internetOn; this.online = online
        synchronized(seen) { seen.clear() }
        // what an app closed in the middle of a report left: the text is still good, half a picture is not, nor one with no text
        for (f in dir.listFiles().orEmpty()) when {
            f.name.endsWith(NEW) -> f.renameTo(File(dir, f.name.removeSuffix(NEW) + TEXT))
            f.name.endsWith(PART) || f.name.endsWith(IMAGE) && !File(dir, f.name.removeSuffix(IMAGE) + TEXT).isFile && !File(dir, f.name.removeSuffix(IMAGE) + NEW).isFile -> f.delete()
        }
    }

    /** An error a background thread caught instead of crashing: reported once, and sent now. */
    @androidx.annotation.AnyThread
    fun background(error: Throwable) {
        if (dir == null || error is InterruptedException) return
        runCatching { if (record(error, crash = false)) Thread({ flush() }, "error-report").start() }
    }

    /** Sends what is waiting (app open, or right after an error that didn't close the app). Never on the main thread. */
    fun flush() {
        val d = dir ?: return
        if (relay.isEmpty() || !internetOn() || !online() || !sending.compareAndSet(false, true)) return
        try {
            // asked again after each: another error may have come while one was on its way
            while (true) {
                val text = d.listFiles { f -> f.name.endsWith(TEXT) }?.minByOrNull { it.name } ?: break
                val image = File(d, text.name.removeSuffix(TEXT) + IMAGE).takeIf { it.isFile }
                if (!post(text.readText(), image)) return   // still offline, or the service refused: the rest waits too
                image?.delete(); if (!text.delete()) return
            }
        } catch (_: Throwable) {
        } finally { sending.set(false) }
    }

    // writes the report to the queue; false when this error was already reported in this session
    @androidx.annotation.AnyThread
    private fun record(error: Throwable, crash: Boolean): Boolean {
        val d = dir ?: return false
        val trace = error.stackTraceToString().lineSequence().take(TRACE_LINES).joinToString("\n")
        val key = trace.lineSequence().take(3).joinToString("|")
        if (!synchronized(seen) { seen.add(key) }) return false
        d.mkdirs()
        val name = System.currentTimeMillis().toString()
        val text = buildString {
            append(if (crash) "O app fechou" else "Erro em segundo plano").append('\n')
            append("Tela: ").append(screen.ifEmpty { "?" }).append('\n')
            append("Aparelho: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append('\n')
            append("Versão: ").append(version).append('\n')
            append("HX Stomp: ").append(unit.ifEmpty { "?" }).append('\n')
            append("Quando: ").append(SimpleDateFormat("dd/MM HH:mm", Locale.ROOT).format(Date())).append("\n\n")
            append(trace)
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
        return true
    }

    // the app's own window, small, in a JPEG (no permission: it is the app's own; a dialog over it is another window and is not in
    // it). From any thread: most errors are caught away from the screen's. Whatever fails, there is no picture and the text goes alone
    @android.annotation.SuppressLint("ThreadConstraint")      // of the view only its size is read; the picture is the system's to make
    @androidx.annotation.AnyThread
    private fun capture(part: File, to: File) {
        val window = front?.get()?.window ?: return
        val view = window.peekDecorView() ?: return
        if (view.width <= 0 || view.height <= 0) return
        val scale = minOf(1f, IMAGE_SIDE.toFloat() / maxOf(view.width, view.height))
        val bitmap = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1), (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val thread = android.os.HandlerThread("error-report-image").also { it.start() }
        try {
            val done = CountDownLatch(1); val taken = AtomicBoolean(false)
            copy(window, bitmap, android.os.Handler(thread.looper)) { ok -> if (ok) { taken.set(compress(bitmap, part)) }; done.countDown() }
            // waited for a moment: after a crash nothing runs later
            if (done.await(IMAGE_WAIT_MS, TimeUnit.MILLISECONDS) && taken.get()) part.renameTo(to) else part.delete()
        } finally { thread.quitSafely() }
    }
    /** what Android has on the screen for the window, scaled to the bitmap; the tests take its place */
    internal var copy: (android.view.Window, Bitmap, android.os.Handler, (Boolean) -> Unit) -> Unit = { w, b, h, done ->
        android.view.PixelCopy.request(w, b, { done(it == android.view.PixelCopy.SUCCESS) }, h) }
    internal fun inFront(a: Activity?) { front = a?.let(::WeakReference) }

    private fun compress(bitmap: Bitmap, to: File): Boolean =
        runCatching { to.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, IMAGE_QUALITY, it) } }.getOrDefault(false)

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
            c.outputStream.use { it.write(body) }
            c.responseCode in DONE
        } finally { c.disconnect() }
    }.getOrDefault(false)

    private const val META = "br.app.hxpad.ERROR_RELAY"
    private val DONE = setOf(200, 400, 413)
    private const val DIR = "error-reports"
    private const val TEXT = ".txt"
    private const val NEW = ".new"
    private const val PART = ".part"
    private const val IMAGE = ".jpg"
    internal const val MAX_KEPT = 5
    private const val TRACE_LINES = 14
    private const val TEXT_CHARS = 3_000    // the relay takes no more
    private const val IMAGE_SIDE = 640      // the longer side, in pixels
    private const val IMAGE_QUALITY = 55
    private const val IMAGE_WAIT_MS = 1_500L
    private const val TIMEOUT_MS = 10_000
}
