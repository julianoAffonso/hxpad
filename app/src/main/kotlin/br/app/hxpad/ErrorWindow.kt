package br.app.hxpad

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import br.app.hxpad.platform.kept
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Android's side of [ErrorReports]: the relay's address in the manifest, the crash that ends the app, and the picture of its window. */
object ErrorWindow {
    private var started = false
    private var front: WeakReference<Activity>? = null

    fun start(app: Application) {
        if (started) return
        started = true
        val relay = runCatching {
            app.packageManager.getApplicationInfo(app.packageName, android.content.pm.PackageManager.GET_META_DATA).metaData?.getString(META).orEmpty()
        }.getOrDefault("")
        if (relay.isEmpty()) return
        ErrorReports.device = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
        ErrorReports.capture = ::capture
        ErrorReports.choice(app.kept(ErrorReports.KEPT))
        ErrorReports.setUp(File(app.noBackupFilesDir, DIR), relay, runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty(), { true }) { true }      // offline, the send fails and the report waits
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
            runCatching { ErrorReports.record(error, crash = true) }
            before?.uncaughtException(thread, error)
        }
    }

    // the app's own window, small, in a JPEG (no permission: it is the app's own; a dialog over it is another window and is not in
    // it). From any thread: most errors are caught away from the screen's. Whatever fails, there is no picture and the text goes alone
    @android.annotation.SuppressLint("ThreadConstraint")      // of the view only its size is read; the picture is the system's to make
    @androidx.annotation.AnyThread
    internal fun capture(part: File, to: File) {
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

    private const val META = "br.app.hxpad.ERROR_RELAY"
    private const val DIR = "error-reports"
    private const val IMAGE_SIDE = 640      // the longer side, in pixels
    private const val IMAGE_QUALITY = 55
    private const val IMAGE_WAIT_MS = 1_500L
}
