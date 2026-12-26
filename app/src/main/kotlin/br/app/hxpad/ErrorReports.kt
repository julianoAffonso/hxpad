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
 * The app's serious errors go, by themselves, to one ntfy topic the maker follows: no screen, no button, no other service.
 * A crash, or an error a background thread caught, is written to a small queue with what was on the app's own window (a
 * small JPEG, when it can be drawn) and sent at once or the next time the app opens with internet; sent, it is deleted. The
 * queue keeps the last MAX_KEPT only.
 *
 * Nothing leaves without the topic (a build made without it) or offline. The text carries the error, the screen's name, the
 * device, the app's version and the unit's firmware; the picture shows what was on that screen, a preset's name and values with it.
 * No preset, IR or setting is sent as a file.
 */
object ErrorReports {
    /** The screen in view, as the navigation names it (set by the nav host). */
    @Volatile var screen: String = ""

    /** The unit on the cable, as it named itself (set when it connects). */
    @Volatile var unit: String = ""

    private var dir: File? = null
    private var topic: String = ""
    private var version: String = ""
    private var internetOn: () -> Boolean = { true }
    private var online: () -> Boolean = { false }
    private var front: WeakReference<Activity>? = null
    private val sending = AtomicBoolean(false)
    private val seen = HashSet<String>()   // one report per error and session: a loop that fails doesn't fill the queue
    internal var post: (text: String, image: File?) -> Boolean = ::send   // the tests take its place

    fun start(app: Application) {
        if (dir != null) return
        topic = runCatching {
            app.packageManager.getApplicationInfo(app.packageName, android.content.pm.PackageManager.GET_META_DATA).metaData?.getString(META).orEmpty()
        }.getOrDefault("")
        if (topic.isEmpty()) return
        setUp(File(app.noBackupFilesDir, DIR), topic, runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty(), { true }) { true }      // offline, the send fails and the report waits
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

    internal fun setUp(dir: File, topic: String, version: String, internetOn: () -> Boolean, online: () -> Boolean) {
        this.dir = dir; this.topic = topic; this.version = version; this.internetOn = internetOn; this.online = online
        synchronized(seen) { seen.clear() }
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
        if (topic.isEmpty() || !internetOn() || !online() || !sending.compareAndSet(false, true)) return
        try {
            for (text in d.listFiles { f -> f.name.endsWith(TEXT) }?.sortedBy { it.name }.orEmpty()) {
                val image = File(d, text.name.removeSuffix(TEXT) + IMAGE).takeIf { it.isFile }
                if (!post(text.readText(), image)) return   // still offline, or the service refused: the rest waits too
                text.delete(); image?.delete()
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
        File(d, name + TEXT).writeText(text)
        // the window as it was, when it can still be had; never after running out of memory
        if (error !is OutOfMemoryError) runCatching { capture(File(d, name + IMAGE)) }
        // only the newest stay: a weak tablet must not fill up with reports nobody got
        d.listFiles { f -> f.name.endsWith(TEXT) }?.sortedBy { it.name }?.dropLast(MAX_KEPT)?.forEach { old ->
            old.delete(); File(d, old.name.removeSuffix(TEXT) + IMAGE).delete()
        }
        return true
    }

    // the app's own window, small, in a JPEG (no permission: it is the app's own; a dialog over it is another window and is not in
    // it). From any thread: most errors are caught away from the screen's. Whatever fails, there is no picture and the text goes alone
    @androidx.annotation.AnyThread
    private fun capture(to: File) {
        val window = front?.get()?.window ?: return
        val view = window.peekDecorView() ?: return
        if (view.width <= 0 || view.height <= 0) return
        val scale = minOf(1f, IMAGE_SIDE.toFloat() / maxOf(view.width, view.height))
        val bitmap = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1), (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val thread = android.os.HandlerThread("error-report-image").also { it.start() }
        try {
            val done = CountDownLatch(1); val taken = AtomicBoolean(false)
            copy(window, bitmap, android.os.Handler(thread.looper)) { ok -> if (ok) { compress(bitmap, to); taken.set(to.isFile) }; done.countDown() }
            // waited for a moment: after a crash nothing runs later
            if (!done.await(IMAGE_WAIT_MS, TimeUnit.MILLISECONDS) || !taken.get()) to.delete()
        } finally { thread.quitSafely() }
    }
    /** what Android has on the screen for the window, scaled to the bitmap; the tests take its place */
    internal var copy: (android.view.Window, Bitmap, android.os.Handler, (Boolean) -> Unit) -> Unit = { w, b, h, done ->
        android.view.PixelCopy.request(w, b, { done(it == android.view.PixelCopy.SUCCESS) }, h) }
    internal fun inFront(a: Activity?) { front = a?.let(::WeakReference) }

    private fun compress(bitmap: Bitmap, to: File) {
        try {
            to.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, IMAGE_QUALITY, it) }
        } catch (e: Throwable) {
            to.delete()
        }
    }

    // one message on the topic: the text alone, or the picture as its attachment with the text in the headers
    private fun send(text: String, image: File?): Boolean = runCatching {
        val c = URL("$SERVER/$topic").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.doOutput = true
            c.setRequestProperty("Title", header("HXpad: " + text.lineSequence().first()))
            c.setRequestProperty("Tags", "warning")
            if (image == null) {
                c.requestMethod = "POST"
                c.outputStream.use { it.write(text.toByteArray()) }
            } else {
                c.requestMethod = "PUT"
                c.setRequestProperty("Filename", "tela.jpg")
                // a header is one line: ntfy reads "\n" written out as a line break
                c.setRequestProperty("Message", header(text.take(HEADER_CHARS).replace("\\", "/").replace("\n", "\\n")))
                c.outputStream.use { out -> image.inputStream().use { it.copyTo(out) } }
            }
            c.responseCode == 200
        } finally { c.disconnect() }
    }.getOrDefault(false)

    // a header takes plain ASCII only: anything else goes as RFC 2047, which ntfy reads
    internal fun header(value: String): String =
        if (value.all { it.code in 32..126 }) value else "=?UTF-8?B?" + java.util.Base64.getEncoder().encodeToString(value.toByteArray()) + "?="

    private const val META = "br.app.hxpad.ERROR_TOPIC"
    private const val SERVER = "https://ntfy.sh"
    private const val DIR = "error-reports"
    private const val TEXT = ".txt"
    private const val IMAGE = ".jpg"
    internal const val MAX_KEPT = 5
    private const val TRACE_LINES = 14
    private const val TEXT_CHARS = 3_000    // under ntfy's 4 KB a message
    private const val HEADER_CHARS = 1_500  // the text beside a picture travels in a header
    private const val IMAGE_SIDE = 640      // the longer side, in pixels
    private const val IMAGE_QUALITY = 55
    private const val IMAGE_WAIT_MS = 1_500L
    private const val TIMEOUT_MS = 10_000
}
