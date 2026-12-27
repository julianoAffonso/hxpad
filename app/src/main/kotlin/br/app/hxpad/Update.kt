package br.app.hxpad

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import br.app.hxpad.core.InstallPlan
import br.app.hxpad.core.PublishedVersion
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/** Whether Android would take one over the other, as far as can be told: what could not be read is left for Android to say. */
internal fun sameSigner(installed: Set<String>, published: Set<String>) = installed.isEmpty() || published.isEmpty() || installed.any { it in published }

/**
 * App update from the latest GitHub release: reads the published version, downloads the APK and opens the Android installer,
 * through an installer session on Android 12+ (no tap when the system allows it), the system screen otherwise.
 */
class AppUpdater(private val context: Context) {
    // fixed file addresses (tests swap them for a local server)
    internal var apkUrl = APK_URL
    internal var versionUrl = VERSION_URL
    internal var bridgeUrl = br.app.hxpad.core.BridgeVersion.URL

    // waits before each new try after a server error or a network failure
    internal var retryDelaysMs = longArrayOf(1000, 3000, 6000)

    // the version doesn't change with the app open (updating restarts the process): ask the system only once
    val installedCode: Long by lazy { PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)) }

    // last read (time, content): in the same launch the offer and "check for updates" use the same one
    private val last = AtomicReference<Pair<Long, PublishedVersion>?>(null)

    /** What's published, or null with no internet / no answer. Reuses a read up to maxAgeMs old (0 = read now). Never on the main thread. */
    fun published(maxAgeMs: Long = 10 * 60 * 1000L): PublishedVersion? {
        last.get()?.let { (at, p) -> if (SystemClock.elapsedRealtime() - at < maxAgeMs) return p }
        return runCatching { PublishedVersion.parse(get(versionUrl) { input, _ -> input.bufferedReader().readText() }) }
            .onFailure { Log.w(TAG, "couldn't read the published version", it) }
            .getOrNull()
            ?.also { last.set(SystemClock.elapsedRealtime() to it) }
    }

    /** The Bridge's published version, or null when it cannot be known now. Never on the main thread. */
    fun publishedBridge(): String? = runCatching { PublishedVersion.parse(get(bridgeUrl) { input, _ -> input.bufferedReader().readText() }).versionName }
        .onFailure { Log.w(TAG, "couldn't read the bridge's published version", it) }.getOrNull()

    /**
     * Downloads the published APK and checks it's HXpad and newer than the installed one. `progress` goes from 0 to 100.
     * Throws IOException if it doesn't download or doesn't check out. Never on the main thread.
     */
    fun download(progress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val apk = File(dir, "hxpad.apk")
        val part = File(dir, "hxpad.apk.part")
        get(apkUrl) { input, total ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) progress((done * 100 / total).toInt())
                }
            }
        }
        val info = context.packageManager.getPackageArchiveInfo(part.path, 0)
        if (info?.packageName != context.packageName || PackageInfoCompat.getLongVersionCode(info) <= installedCode) {
            part.delete()
            throw IOException("the downloaded file isn't a newer HXpad version")
        }
        if (!sameSigner(signers(context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)),
                signers(context.packageManager.getPackageArchiveInfo(part.path, PackageManager.GET_SIGNING_CERTIFICATES)))) {
            part.delete()
            throw OtherSignerException()
        }
        if (!part.renameTo(apk)) throw IOException("couldn't save the downloaded file")
        return apk
    }

    private fun signers(info: PackageInfo?): Set<String> {
        val s = info?.signingInfo ?: return emptySet()
        val now = s.apkContentsSigners?.toList().orEmpty()
        val before = if (s.hasMultipleSigners()) emptyList() else s.signingCertificateHistory?.toList().orEmpty()
        return (now + before).map { it.toCharsString() }.toSet()
    }

    /** Opens the Android installer with the downloaded APK. */
    fun installIntent(apk: File): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.updates", apk), APK_MIME)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Installs through an installer session: on Android 12+ the system applies an update without asking again when this app
     * installed the previous version (the first time it still asks). False if the session couldn't start; the caller then
     * falls back to installIntent. The result comes later through InstallResultReceiver. Never on the main thread: copying
     * the whole APK into the session freezes the screen of a slow tablet.
     */
    fun installWithSession(apk: File): Boolean {
        val installer = context.packageManager.packageInstaller
        // the sessions let go below answer "aborted": that isn't about the one being started
        InstallResults.session = InstallResults.BETWEEN_SESSIONS
        // sessions left waiting by an earlier try hold the APK: let go first
        installer.mySessions.filter { it.appPackageName == context.packageName }.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        var id = -1
        return try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            id = installer.createSession(params)
            InstallResults.session = id
            installer.openSession(id).use { session ->
                apk.inputStream().use { input -> session.openWrite("hxpad.apk", 0, apk.length()).use { out -> input.copyTo(out); session.fsync(out) } }
                session.commit(InstallResultReceiver.pending(context, id).intentSender)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "couldn't start the install session", e)
            InstallResults.session = InstallResults.BETWEEN_SESSIONS
            if (id >= 0) runCatching { installer.abandonSession(id) }
            false
        }
    }

    /** Whether Android lets this app install the APK, or it still needs to allow "install apps from this source". */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /**
     * Installs the downloaded APK. The first time, Android must allow "install apps from this source" for HXpad: that screen
     * opens instead (then Install again). On Android 12+ it goes through an installer session; otherwise, or when the session
     * cannot start, Android's own installer screen opens. [free]: another install may be asked for; [going]: the session is about
     * to be handed over; [stopped]: it was not; [ended]: how Android answered, later.
     */
    fun install(context: Context, apk: File, free: () -> Unit, going: () -> Unit, stopped: () -> Unit, ended: (Boolean) -> Unit) {
        when (InstallPlan.choose(Build.VERSION.SDK_INT, canInstall(), InstallResults.sessionFailed)) {
            InstallPlan.NEEDS_SOURCE_PERMISSION -> {
                free()
                runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.fromParts("package", context.packageName, null))) }
            }
            InstallPlan.SESSION -> kotlin.concurrent.thread(name = "update-install") {
                InstallResults.onEnded = ended
                going()      // before the session: the install can close the app at any moment
                try { if (!installWithSession(apk)) { stopped(); runCatching { context.startActivity(installIntent(apk)) } } } finally { free() }
            }
            InstallPlan.SCREEN -> { free(); runCatching { context.startActivity(installIntent(apk)) } }
        }
    }

    /** Whoever was to hear how an install ended is gone. */
    fun forget(ended: (Boolean) -> Unit) { if (InstallResults.onEnded === ended) InstallResults.onEnded = {} }

    /** Deletes the APK of an update already installed (or abandoned). */
    fun clean() { File(context.cacheDir, DIR).deleteRecursively() }

    // "Not now" holds the same version until the next day
    private val prefs get() = context.getSharedPreferences("update", Context.MODE_PRIVATE)
    private fun today() = System.currentTimeMillis() / 86_400_000L
    fun declinedToday(code: Long) = prefs.getLong("declined", 0) == code && prefs.getLong("day", 0) == today()
    fun decline(code: Long) = prefs.edit().putLong("declined", code).putLong("day", today()).apply()

    // the same for the bridge's, which has a name for a version and no number
    fun bridgeDeclinedToday(version: String) = prefs.getString("bridge", "") == version && prefs.getLong("bridgeDay", 0) == today()
    fun declineBridge(version: String) = prefs.edit().putString("bridge", version).putLong("bridgeDay", today()).apply()

    /**
     * Reads `url`, trying again after a server error (5xx) or a network failure, waiting longer each time. A client error
     * (4xx) is final.
     */
    private fun <T> get(url: String, read: (InputStream, Long) -> T): T {
        var attempt = 0
        while (true) {
            try {
                return getOnce(url, read)
            } catch (e: IOException) {
                val wait = retryDelaysMs.getOrNull(attempt)
                if (e is ClientError || wait == null) throw e
                Log.w(TAG, "download of $url failed (${e.message}), trying again in $wait ms")
                attempt++
                Thread.sleep(wait)
            }
        }
    }

    private class ClientError(code: Int) : IOException("HTTP $code")

    private fun <T> getOnce(url: String, read: (InputStream, Long) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 20000
        c.instanceFollowRedirects = true
        try {
            val code = c.responseCode
            if (code in 400..499) throw ClientError(code)
            if (code != 200) throw IOException("HTTP $code")
            return c.inputStream.use { read(it, c.contentLengthLong) }
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val TAG = "hxpad"
        const val DIR = "update"
        const val APK_MIME = "application/vnd.android.package-archive"
        // latest version published on GitHub Releases: "latest/download" always points to the newest release
        const val RELEASES = "https://github.com/julianoAffonso/hxpad/releases/latest/download/"
        const val APK_URL = RELEASES + "hxpad.apk"
        const val VERSION_URL = RELEASES + "hxpad-version.json"
    }
}

/** What the installer session said, for the screen (the receiver has none). */
object InstallResults {
    /** A session failed in this launch: the next try uses the system installer screen instead of another session. */
    @Volatile var sessionFailed = false
        private set

    /**
     * The session this launch is waiting on: NO_SESSION before it starts one (an answer is then about the last launch's),
     * BETWEEN_SESSIONS while the next one is prepared. Starting a session abandons the older ones, and their "aborted"
     * answers say nothing about the new one.
     */
    @Volatile var session = NO_SESSION
        internal set

    /** told when a session ended with the app still here (true: it failed; false: the user said no), on whatever thread the system answers on */
    @Volatile var onEnded: (failed: Boolean) -> Unit = {}

    fun isAbout(sessionId: Int): Boolean = session == NO_SESSION || session == sessionId

    fun failed() { sessionFailed = true; onEnded(true) }
    fun declined() = onEnded(false)

    const val ACTION = "br.app.hxpad.INSTALL_RESULT"
    const val NO_SESSION = 0
    const val BETWEEN_SESSIONS = -1
}

/**
 * What the system answers once the update session is committed. When it wants a tap (the first update by this installer, or it
 * decided to ask), its screen opens. Success replaces the app, so there's nothing to say.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val about = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, InstallResults.NO_SESSION)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                runCatching { confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity) }
                    .onFailure { Log.w("hxpad", "couldn't open the install confirmation", it); InstallResults.failed() }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> if (InstallResults.isAbout(about)) InstallResults.declined()      // the user said no
            else -> {
                Log.w("hxpad", "update install failed: status=$status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                if (InstallResults.isAbout(about)) InstallResults.failed()
            }
        }
    }

    internal companion object {
        /**
         * The PendingIntent the system fires with the result: mutable, because the installer adds its extras. Addressed to
         * this receiver by name: it has no intent filter, so an action alone would reach nothing.
         */
        fun pending(context: Context, sessionId: Int): PendingIntent = PendingIntent.getBroadcast(
            context, sessionId, Intent(context, InstallResultReceiver::class.java).setAction(InstallResults.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }
}
