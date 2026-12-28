package br.app.hxpad

import br.app.hxpad.core.PublishedVersion
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.warn
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/** The versions published on GitHub, the app's own ([versionUrl]) and the Bridge's, and what of them was put off. */
abstract class Published(private val context: Context, internal var versionUrl: String) {
    internal var bridgeUrl = br.app.hxpad.core.BridgeVersion.URL

    // waits before each new try after a server error or a network failure
    internal var retryDelaysMs = longArrayOf(1000, 3000, 6000)

    // last read (time, content): in the same launch the offer and "check for updates" use the same one
    private val last = AtomicReference<Pair<Long, PublishedVersion>?>(null)
    private fun now() = System.nanoTime() / 1_000_000

    /** The page to open instead, where this copy cannot put a new version in its own place. */
    open val page: String? get() = null

    /** What's published, or null with no internet / no answer. Reuses a read up to maxAgeMs old (0 = read now). Never on the main thread. */
    open fun published(maxAgeMs: Long = 10 * 60 * 1000L): PublishedVersion? {
        last.get()?.let { (at, p) -> if (now() - at < maxAgeMs) return p }
        return runCatching { read() }.onFailure { warn("couldn't read the published version", it) }.getOrNull()?.also { last.set(now() to it) }
    }

    /** What this copy is offered, read now. */
    protected open fun read(): PublishedVersion = PublishedVersion.parse(text(versionUrl))

    /** The Bridge's published version, or null when it cannot be known now. Never on the main thread. */
    open fun publishedBridge(): String? = runCatching { PublishedVersion.parse(text(bridgeUrl)).versionName }.onFailure { warn("couldn't read the bridge's published version", it) }.getOrNull()

    // "Not now" holds the same version until the next day
    private val prefs get() = context.kept("update")
    private fun today() = System.currentTimeMillis() / 86_400_000L
    fun declinedToday(code: Long) = prefs.getLong("declined", 0) == code && prefs.getLong("day", 0) == today()
    fun decline(code: Long) = prefs.edit().putLong("declined", code).putLong("day", today()).apply()

    // the same for the bridge's, which has a name for a version and no number
    fun bridgeDeclinedToday(version: String) = prefs.getString("bridge", "") == version && prefs.getLong("bridgeDay", 0) == today()
    fun declineBridge(version: String) = prefs.edit().putString("bridge", version).putLong("bridgeDay", today()).apply()

    protected fun text(url: String): String = get(url) { input, _ -> input.bufferedReader().readText() }

    /** A published file into [to]; `progress` goes from 0 to 100. */
    protected fun save(url: String, to: File, progress: (Int) -> Unit) = get(url) { input, total ->
        to.outputStream().use { out ->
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
                warn("download of $url failed (${e.message}), trying again in $wait ms")
                attempt++
                Thread.sleep(wait)
            }
        }
    }

    protected class ClientError(code: Int) : IOException("HTTP $code")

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
}
