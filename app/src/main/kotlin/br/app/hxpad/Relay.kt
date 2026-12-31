package br.app.hxpad

import android.util.Log
import br.app.hxpad.platform.Store
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/** Claude asks to be paired: it showed the right code, and its page shows [number]. */
internal data class RelayAsk(val id: String, val number: String)

/** Why there is no connection to the relay now; it is tried again meanwhile. */
/** The next 00:00 UTC after [now], when Cloudflare's quota renews. */
internal fun nextRenewal(now: Long): Long = (now / 86_400_000 + 1) * 86_400_000

/** [until] as a clock of the device's zone reads it. */
internal fun clockAt(until: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault(), locale: java.util.Locale = java.util.Locale.getDefault()): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, locale).apply { timeZone = zone }.format(java.util.Date(until))

internal enum class Trouble {
    NO_INTERNET, UNREACHABLE,
    /** the relay answers, and does not take this connection now */
    REFUSED,
    /** Cloudflare's free quota for the day is spent: it is not tried again until it renews, or the person asks */
    SPENT,
}

internal data class RelayState(
    val on: Boolean = false,
    val connected: Boolean = false,
    /** Claude is paired with this app */
    val linked: Boolean = false,
    /** to be typed on the relay's page, once, until [codeUntil] */
    val code: String? = null,
    val codeUntil: Long = 0,
    val asks: RelayAsk? = null,
    /** a code was asked for too many times in the last hour */
    val tooMany: Boolean = false,
    val trouble: Trouble? = null,
    /** a code was asked for and has not come yet; the person allowed Claude and the relay has not said it is in yet */
    val askingCode: Boolean = false,
    val pairing: Boolean = false,
    /** the access was ended here and the relay has not heard of it yet */
    val revoking: Boolean = false,
    /** until when Cloudflare's quota is spent */
    val spentUntil: Long = 0,
    /** Claude is paused for having made this many requests in an hour, until the person answers */
    val paused: Int? = null,

)

/**
 * The way Claude reaches an HXpad that no computer is beside: the app goes out to a relay (relay/ in this repository) over a
 * WebSocket, and Claude's calls come down it. What they may ask, what is asked of the person in the conversation and what is
 * refused are those of [AssistantTools], as for a program on a computer; [assistant] is one that opens no port.
 *
 * The app is known to the relay by a secret of its own, made here and kept here: it goes in a header, never in an address.
 * Who is paired is confirmed on this app's screen ([answer]), and [revoke] ends it at once.
 */
internal class Relay(
    private val kept: Store,
    private val assistant: Assistant,
    private val tools: (by: String, id: String) -> AssistantTools,
    url: String = ADDRESS,
    client: OkHttpClient = OkHttpClient(),
    /** the first wait before connecting again; it doubles, up to a minute */
    private val retryMs: Long = 1000,
    /** what the secret is closed with before it is kept */
    private val vault: Vault = KeystoreVault,
    /** the time of day, by which a spent quota renews */
    private val now: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val address = url.toHttpUrl().newBuilder().addPathSegments("app/socket").build().also {
        require(it.isHttps || it.host == "127.0.0.1") { "the relay is reached over TLS only" }
    }
    // a ping finds a network that was changed or lost; the relay answers it without waking
    private val client = client.newBuilder().pingInterval(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false).followSslRedirects(false).build()

    private val _state = MutableStateFlow(RelayState(linked = kept.getBoolean(LINKED, false), revoking = kept.getBoolean(REVOKE, false)))
    val state: StateFlow<RelayState> = _state.asStateFlow()

    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-relay-timer").apply { isDaemon = true } }
    private val calls = ThreadPoolExecutor(0, CALLS, 10, TimeUnit.SECONDS, SynchronousQueue()) { r -> Thread(r, "hx-relay-call").apply { isDaemon = true } }
    private var socket: WebSocket? = null           // these three under this object's lock
    private var again: ScheduledFuture<*>? = null
    private var wait = retryMs
    private var internet = true                     // and this one
    private var secretNow: String? = null           // under this object's lock

    init { if (kept.getBoolean(ON, false)) set(true) }

    /** The "Claude" switch: kept, and as it was left when the app comes back. */
    @Synchronized fun set(on: Boolean) {
        if (on == _state.value.on) return
        kept.edit().putBoolean(ON, on).apply()
        assistant.set(on)
        _state.update { it.copy(on = on) }
        _state.update { it.copy(spentUntil = 0) }
        // on the timer's thread: the secret may be slow to open
        if (on) again = timer.schedule(::connect, 0, TimeUnit.MILLISECONDS) else disconnect()
    }

    /** The device's network was lost ([up] false), or there is one again, or another: the connection is made anew at once. */
    @Synchronized fun network(up: Boolean) {
        if (timer.isShutdown) return
        internet = up
        // no change of network brings the quota back: the wait for its renewal stands, until its time has come
        if (_state.value.trouble == Trouble.SPENT && !(up && renewed())) return
        socket?.cancel(); socket = null
        again?.cancel(false); again = null
        wait = retryMs
        _state.update { it.copy(connected = false, asks = null, code = null, askingCode = false, pairing = false, trouble = if (up) null else Trouble.NO_INTERNET) }
        if (up && _state.value.on) again = timer.schedule(::connect, 0, TimeUnit.MILLISECONDS)
    }

    /** The person asks to try the relay again, its quota spent or not. */
    @Synchronized fun tryAgain() {
        if (timer.isShutdown || !_state.value.on) return
        _state.update { it.copy(spentUntil = 0, trouble = if (it.trouble == Trouble.SPENT) null else it.trouble) }
        if (socket != null) return
        again?.cancel(false); wait = retryMs
        again = timer.schedule(::connect, 0, TimeUnit.MILLISECONDS)
    }

    /** The quota was spent, and by the time of day it has renewed. The timer that waits for it stands still while the device sleeps. */
    private fun renewed() = _state.value.let { it.trouble == Trouble.SPENT && now() >= it.spentUntil }

    /** The app is seen again: a quota that renewed meanwhile is tried at once. */
    fun keepUp() { if (renewed()) tryAgain() }

    /** The person says a paused Claude may go on ([revoke] is the other answer). */
    fun goOn() {
        _state.update { it.copy(paused = null) }
        send(JSONObject().put("t", "continue"))
    }

    /** Asks the relay for a new pairing code, which [state] then shows; the one before it is dead. */
    fun newCode() {
        _state.update { it.copy(code = null, tooMany = false, askingCode = it.connected) }
        send(JSONObject().put("t", "code"))
    }

    /** The person's answer on the app's screen. */
    fun answer(ask: RelayAsk, yes: Boolean) {
        if (ask != _state.value.asks) return
        _state.update { it.copy(asks = null, code = null, pairing = yes) }
        send(JSONObject().put("t", "pair").put("id", ask.id).put("yes", yes))
    }

    /**
     * Ends what Claude was given, and what was under way for it. With no network now, it is kept and said as soon as there
     * is one; until the relay has heard it, no call is answered.
     */
    fun revoke() {
        kept.edit().putBoolean(REVOKE, true).putBoolean(LINKED, false).apply()
        assistant.forget()
        _state.update { it.copy(linked = false, asks = null, code = null, pairing = false, revoking = true, paused = null) }
        send(JSONObject().put("t", "revoke"))
    }

    @Volatile private var closed = false

    override fun close() {
        synchronized(this) { closed = true; disconnect() }
        timer.shutdownNow()
        calls.shutdown()
    }

    /**
     * The secret, kept closed by a key that never leaves the device's key store. One that is [lostForGood] (the key is gone) is
     * replaced, and Claude has to be paired again; with no key store that works it lasts as long as the app, and is never
     * written as it is. Any other failure to open it is thrown, and what is kept stays: the key store may answer the next time.
     */
    @Synchronized private fun secret(): String = secretNow
        ?: (kept.getString(SECRET, null)?.let { sealed -> try { vault.open(sealed) } catch (e: Exception) { if (lostForGood(e)) null else throw e } }
            ?: ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
                .also { made -> runCatching { kept.edit().putString(SECRET, vault.seal(made)).apply() } })
            .also { secretNow = it }

    @Synchronized private fun send(message: JSONObject) { socket?.send(message.toString()) }

    @Synchronized internal fun connect() {
        again = null
        if (closed || !_state.value.on || socket != null) return
        val secret = try { secret() } catch (e: Exception) {
            Log.w("hxpad", "the relay's secret could not be opened now", e)
            again = timer.schedule(::connect, wait, TimeUnit.MILLISECONDS)
            wait = minOf(wait * 2, LONGEST_MS)
            return
        }
        socket = client.newWebSocket(Request.Builder().url(address).header("Authorization", "Bearer $secret").build(), Listener())
    }

    @Synchronized private fun disconnect() {
        again?.cancel(false); again = null
        socket?.close(1000, "off"); socket = null
        _state.update { it.copy(connected = false, asks = null, code = null, askingCode = false, pairing = false, trouble = null, spentUntil = 0, paused = null) }
    }

    @Synchronized private fun lost(old: WebSocket, after: Long = 0, why: Trouble = Trouble.UNREACHABLE) {
        if (socket !== old) return
        socket = null
        val trouble = if (!internet) Trouble.NO_INTERNET else why
        val renews = if (trouble == Trouble.SPENT) nextRenewal(now()) else 0
        _state.update { it.copy(connected = false, asks = null, code = null, askingCode = false, pairing = false, paused = null, trouble = trouble,
            spentUntil = if (renews > 0) renews else it.spentUntil) }
        if (!_state.value.on) return
        // once, when it renews: a little after, and not everybody in the same instant
        val ms = if (renews > 0) renews - now() + SecureRandom().nextInt(LONGEST_MS.toInt()) else maxOf(after, wait)
        wait = minOf(wait * 2, LONGEST_MS)
        again = timer.schedule(::connect, ms, TimeUnit.MILLISECONDS)
    }

    private inner class Listener : WebSocketListener() {
        private fun current(ws: WebSocket) = synchronized(this@Relay) { socket === ws }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!current(webSocket)) return
            synchronized(this@Relay) { wait = retryMs }
            // first of all, so that nothing is answered to what was taken away
            if (kept.getBoolean(REVOKE, false)) webSocket.send(JSONObject().put("t", "revoke").toString())
            val told = tools(NAME, ID).call("tools", JSONObject()).getJSONArray("tools")
            val here = JSONArray((0 until told.length()).map(told::getJSONObject).filter { it.getString("name") !in NOT_HERE })
            webSocket.send(JSONObject().put("t", "hello").put("version", BuildConfig.VERSION_NAME).put("tools", here)
                // the relay tells Claude when the day renews by this device's clock
                .put("utcOffset", java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000).toString())
            _state.update { it.copy(connected = true, trouble = null, spentUntil = 0) }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!current(webSocket) || text.length > MESSAGE_MAX) return
            val m = runCatching { JSONObject(text) }.getOrNull() ?: return
            when (m.optString("t")) {
                "linked" -> {
                    val linked = m.optBoolean("linked")
                    if (!linked) kept.edit().putBoolean(REVOKE, false).apply()
                    val now = linked && !kept.getBoolean(REVOKE, false)
                    kept.edit().putBoolean(LINKED, now).apply()
                    _state.update { it.copy(linked = now, pairing = false, revoking = kept.getBoolean(REVOKE, false)) }
                }
                "code" -> _state.update {
                    if (m.has("error")) it.copy(code = null, tooMany = true, askingCode = false)
                    else it.copy(code = m.optString("code"), codeUntil = System.currentTimeMillis() + m.optLong("seconds") * 1000, tooMany = false, askingCode = false)
                }
                "pair" -> {
                    val number = m.optString("number").filter(Char::isDigit).take(4)
                    _state.update { it.copy(asks = RelayAsk(m.optString("id"), number)) }
                    assistant.attention()
                }
                "pair_over" -> _state.update { if (it.asks?.id == m.optString("id")) it.copy(asks = null, pairing = false) else it.copy(pairing = false) }
                "quota" -> _state.update { it.copy(spentUntil = nextRenewal(now()), askingCode = false, pairing = false) }
                "paused" -> { _state.update { it.copy(paused = m.optInt("count")) }; assistant.attention() }
                "resumed" -> _state.update { it.copy(paused = null) }
                "call" -> run(webSocket, m)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            // replaced: another connection with this secret took its place, which is not to be fought over
            lost(webSocket, if (code == REPLACED) LONGEST_MS else 0)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            // the relay says it by a header; with the Worker's own requests spent it is Cloudflare that answers, its error 1027
            val spent = response != null && (response.header("x-hxpad-quota") != null ||
                response.code == 429 && runCatching { CLOUDFLARE_SPENT.containsMatchIn(response.peekBody(4096).string()) }.getOrDefault(false))
            when {
                spent -> lost(webSocket, why = Trouble.SPENT)
                // our limit on how often one address opens a connection, or Cloudflare's own
                response?.code == 429 -> lost(webSocket, LONGEST_MS, Trouble.REFUSED)
                else -> lost(webSocket)
            }
        }
    }

    private fun run(on: WebSocket, m: JSONObject) {
        val id = m.optString("id")
        val tool = m.optString("tool")
        fun say(status: Int, body: JSONObject) {
            var text = body.put("t", "result").put("id", id).put("ok", status == 200).put("status", status).toString()
            if (text.length > MESSAGE_MAX) text = JSONObject().put("t", "result").put("id", id).put("ok", false).put("status", 500)
                .put("error", "The answer is too large to be sent from here.").toString()
            on.send(text)       // on the socket it came by: after a reconnection nobody waits for it
        }
        fun refuse(why: String) = say(409, JSONObject().put("error", why))
        if (kept.getBoolean(REVOKE, false)) return refuse("The person ended this connection in HXpad.")
        if (tool in NOT_HERE) return refuse("This needs HXpad on a computer: it cannot be done on a phone or tablet. Nothing was done.")
        val args = m.optJSONObject("args") ?: JSONObject()
        // as it stood when this came: it may wait here for a thread
        val let = assistant.let()
        runCatching {
            calls.execute {
                if (assistant.let() != let) return@execute refuse(AssistantTools.ENDED)
                val (status, body) = assistant.run(NAME, ID, tool, args); say(status, body)
            }
        }.onFailure { refuse("HXpad is still answering other calls: wait a moment and try again. Nothing was done.") }
    }

    companion object {
        /** the relay's one address (relay/wrangler.jsonc); a build may be given another, to try a relay (-PrelayUrl=) */
        val ADDRESS: String = BuildConfig.RELAY_URL
        /** what needs a computer's files or its way of measuring sound; the relay does not list them either (relay/src/app-relay.ts) */
        val NOT_HERE = setOf("list_local_tones", "import_file", "export_file", "import_preset", "read_reference",
            "measure_start", "measure_status", "measure_stop", "list_own_playing", "record_own_playing", "own_playing_status")
        private const val NAME = "Claude"
        private const val ID = "relay"
        const val ON = "on"
        private const val SECRET = "secret"
        private const val LINKED = "linked"
        private const val REVOKE = "revoke"
        private const val CALLS = 4
        private const val MESSAGE_MAX = 512 * 1024
        private const val REPLACED = 4000
        /** how Cloudflare words its error 1027, in text, in its page and in JSON; the number alone may be part of an identifier */
        private val CLOUDFLARE_SPENT = Regex("(error code:\\s*|Error\\s+|\"error_code\"\\s*:\\s*)1027(?!\\d)", RegexOption.IGNORE_CASE)
        private const val LONGEST_MS = 60_000L
    }
}
