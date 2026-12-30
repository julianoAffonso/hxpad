package br.app.hxpad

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
) : AutoCloseable {
    private val address = url.toHttpUrl().newBuilder().addPathSegments("app/socket").build().also {
        require(it.isHttps || it.host == "127.0.0.1") { "the relay is reached over TLS only" }
    }
    // a ping finds a network that was changed or lost; the relay answers it without waking
    private val client = client.newBuilder().pingInterval(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false).followSslRedirects(false).build()

    private val _state = MutableStateFlow(RelayState(linked = kept.getBoolean(LINKED, false)))
    val state: StateFlow<RelayState> = _state.asStateFlow()

    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-relay-timer").apply { isDaemon = true } }
    private val calls = ThreadPoolExecutor(0, CALLS, 10, TimeUnit.SECONDS, SynchronousQueue()) { r -> Thread(r, "hx-relay-call").apply { isDaemon = true } }
    private var socket: WebSocket? = null           // these three under this object's lock
    private var again: ScheduledFuture<*>? = null
    private var wait = retryMs

    init { if (kept.getBoolean(ON, false)) set(true) }

    /** The "Claude" switch: kept, and as it was left when the app comes back. */
    @Synchronized fun set(on: Boolean) {
        if (on == _state.value.on) return
        kept.edit().putBoolean(ON, on).apply()
        assistant.set(on)
        _state.update { it.copy(on = on) }
        if (on) connect() else disconnect()
    }

    /** Asks the relay for a new pairing code, which [state] then shows; the one before it is dead. */
    fun newCode() {
        _state.update { it.copy(code = null, tooMany = false) }
        send(JSONObject().put("t", "code"))
    }

    /** The person's answer on the app's screen. */
    fun answer(ask: RelayAsk, yes: Boolean) {
        if (ask != _state.value.asks) return
        _state.update { it.copy(asks = null, code = null) }
        send(JSONObject().put("t", "pair").put("id", ask.id).put("yes", yes))
    }

    /**
     * Ends what Claude was given, and what was under way for it. With no network now, it is kept and said as soon as there
     * is one; until the relay has heard it, no call is answered.
     */
    fun revoke() {
        kept.edit().putBoolean(REVOKE, true).putBoolean(LINKED, false).apply()
        assistant.forget()
        _state.update { it.copy(linked = false, asks = null, code = null) }
        send(JSONObject().put("t", "revoke"))
    }

    override fun close() {
        synchronized(this) { disconnect() }
        timer.shutdownNow()
        calls.shutdown()
    }

    private fun secret(): String = kept.getString(SECRET, null) ?: ByteArray(32).also(SecureRandom()::nextBytes)
        .joinToString("") { "%02x".format(it) }.also { kept.edit().putString(SECRET, it).apply() }

    @Synchronized private fun send(message: JSONObject) { socket?.send(message.toString()) }

    @Synchronized private fun connect() {
        again?.cancel(false); again = null
        if (!_state.value.on || socket != null) return
        socket = client.newWebSocket(Request.Builder().url(address).header("Authorization", "Bearer ${secret()}").build(), Listener())
    }

    @Synchronized private fun disconnect() {
        again?.cancel(false); again = null
        socket?.close(1000, "off"); socket = null
        _state.update { it.copy(connected = false, asks = null, code = null) }
    }

    @Synchronized private fun lost(old: WebSocket, after: Long = 0) {
        if (socket !== old) return
        socket = null
        _state.update { it.copy(connected = false, asks = null, code = null) }
        if (!_state.value.on) return
        val ms = maxOf(after, wait)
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
            webSocket.send(JSONObject().put("t", "hello").put("version", BuildConfig.VERSION_NAME).put("tools", here).toString())
            _state.update { it.copy(connected = true) }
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
                    _state.update { it.copy(linked = now) }
                }
                "code" -> _state.update {
                    if (m.has("error")) it.copy(code = null, tooMany = true)
                    else it.copy(code = m.optString("code"), codeUntil = System.currentTimeMillis() + m.optLong("seconds") * 1000, tooMany = false)
                }
                "pair" -> {
                    val number = m.optString("number").filter(Char::isDigit).take(4)
                    _state.update { it.copy(asks = RelayAsk(m.optString("id"), number)) }
                    assistant.attention()
                }
                "pair_over" -> _state.update { if (it.asks?.id == m.optString("id")) it.copy(asks = null) else it }
                "call" -> run(webSocket, m)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            // replaced: another connection with this secret took its place, which is not to be fought over
            lost(webSocket, if (code == REPLACED) LONGEST_MS else 0)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            lost(webSocket, if (response?.code == 429 || response?.code == 503) LONGEST_MS else 0)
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
        runCatching {
            calls.execute { val (status, body) = assistant.run(NAME, ID, tool, args); say(status, body) }
        }.onFailure { refuse("HXpad is still answering other calls: wait a moment and try again. Nothing was done.") }
    }

    companion object {
        /** the relay's one address (relay/wrangler.jsonc) */
        const val ADDRESS = "https://ai.hxpad.app.br"
        /** what needs a computer's files or its way of measuring sound; the relay does not list them either (relay/src/app-relay.ts) */
        val NOT_HERE = setOf("list_local_tones", "import_file", "export_file", "import_preset", "read_reference",
            "measure_start", "measure_status", "measure_stop", "list_own_playing", "record_own_playing", "own_playing_status")
        private const val NAME = "Claude"
        private const val ID = "relay"
        private const val ON = "on"
        private const val SECRET = "secret"
        private const val LINKED = "linked"
        private const val REVOKE = "revoke"
        private const val CALLS = 4
        private const val MESSAGE_MAX = 512 * 1024
        private const val REPLACED = 4000
        private const val LONGEST_MS = 60_000L
    }
}
