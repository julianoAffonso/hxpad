package br.app.hxpad

import br.app.hxpad.platform.Store
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** What the app asks the person on behalf of an assistant; answered on the app's screen and nowhere else. */
internal sealed class Ask {
    /** a program on this computer wants to come in; [code] is the one it showed to whoever asked it to connect */
    class Pair(val name: String, val code: String) : Ask()
    /** to save the open preset into its own slot, under [name] ([was]: the name it has there now) */
    class Save(val by: String, val number: Int, val was: String, val name: String) : Ask()
}

internal data class AssistantState(
    val on: Boolean = false,
    /** where it listens; null: off, or it could not */
    val port: Int? = null,
    val failed: Boolean = false,
    /** the programs allowed in, by the names they gave */
    val programs: List<String> = emptyList(),
    val asks: Ask? = null,
)

/**
 * The door an AI assistant comes in by (the npm package hxpad-mcp): a small HTTP API on this computer's own address,
 * 127.0.0.1, and nowhere else, so nothing of it crosses a network. Off until the person turns it on, and then as they left
 * it. A program is let in once the person allows it on the app's screen, and is then known by a key of its own, of which
 * only a digest is kept here.
 *
 * A web page open in a browser on this computer can reach 127.0.0.1 too: a request that carries an Origin, or that names
 * another host (a name made to point here, "DNS rebinding"), or that lacks the header no page can send unasked, is refused
 * before anything of it is looked at.
 */
internal class Assistant(
    private val kept: Store,
    /** what a program allowed in may ask for */
    private val tools: (by: String) -> AssistantTools,
    private val ports: List<Int> = PORTS,
    /** how long a request to come in waits for the person */
    private val pairMs: Long = 120_000,
    /** after a "Deny", or a request nobody answered, how long until another is put on the screen */
    private val quietMs: Long = 60_000,
    /** brings the app's window in front when there is something to answer */
    var attention: () -> Unit = {},
) : AutoCloseable {
    private val _state = MutableStateFlow(AssistantState(programs = programs().map { it.name }))
    val state: StateFlow<AssistantState> = _state.asStateFlow()

    private val random = SecureRandom()
    private var server: ServerSocket? = null
    private var workers: ThreadPoolExecutor? = null
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-assistant-timer").apply { isDaemon = true } }

    private class Program(val id: String, val digest: String, val name: String)
    private class Pairing(val id: String, val ask: Ask.Pair, var answer: Boolean? = null)
    private class Question(val ask: Ask) { val answered = CountDownLatch(1); @Volatile var yes = false }

    private var pairing: Pairing? = null          // under this object's lock
    private var question: Question? = null        // under this object's lock
    private var quietUntil = 0L                   // under this object's lock
    /** how many requests may come at once, and how many a second after that */
    private var tokens = BURST.toDouble()
    private var filled = System.nanoTime()

    init { if (kept.getBoolean(ON, false)) start() }

    @Synchronized fun set(on: Boolean) {
        if (on == _state.value.on) return
        kept.edit().putBoolean(ON, on).apply()
        if (on) start() else stop()
    }

    /** Every program allowed in is forgotten: each has to be allowed again. */
    @Synchronized fun forget() {
        kept.edit().remove(PROGRAMS).apply()
        _state.update { it.copy(programs = emptyList()) }
    }

    /** The person's answer to what is on the screen. */
    @Synchronized fun answer(ask: Ask, yes: Boolean) {
        if (ask !== _state.value.asks) return      // an answer to a question that is gone is no answer to the next
        pairing?.takeIf { it.ask === ask }?.let { p ->
            p.answer = yes
            if (!yes) quietUntil = System.currentTimeMillis() + quietMs
        }
        question?.takeIf { it.ask === ask }?.let { it.yes = yes; it.answered.countDown() }
        _state.update { it.copy(asks = null) }
    }

    /** Puts [ask] on the screen and waits for the person; false: they said no, or said nothing in [ms]. */
    fun ask(ask: Ask, ms: Long): Boolean {
        val q = Question(ask)
        synchronized(this) {
            if (!_state.value.on) return false
            if (_state.value.asks != null) throw Refused("The person is already being asked something on the app's screen. Wait for them to answer it.")
            question = q
            _state.update { it.copy(asks = ask) }
        }
        attention()
        q.answered.await(ms, TimeUnit.MILLISECONDS)
        synchronized(this) {
            if (question === q) question = null
            _state.update { if (it.asks === ask) it.copy(asks = null) else it }
        }
        return q.yes
    }

    @Synchronized private fun start() {
        val socket = ports.firstNotNullOfOrNull { port -> runCatching { ServerSocket(port, 16, InetAddress.getByName(HOST)) }.getOrNull() }
        if (socket == null) return _state.update { it.copy(on = true, port = null, failed = true) }
        server = socket
        val pool = ThreadPoolExecutor(0, CONNECTIONS, 10, TimeUnit.SECONDS, SynchronousQueue()) { r -> Thread(r, "hx-assistant-call").apply { isDaemon = true } }
        workers = pool
        _state.update { it.copy(on = true, port = socket.localPort, failed = false) }
        thread(name = "hx-assistant", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                // over the most at once: the connection is closed, not queued
                runCatching { pool.execute { client.use { runCatching { serve(it, socket.localPort) } } } }.onFailure { runCatching { client.close() } }
            }
        }
    }

    @Synchronized private fun stop() {
        runCatching { server?.close() }
        server = null
        workers?.shutdown(); workers = null
        pairing = null
        question?.let { question = null; it.answered.countDown() }
        _state.update { it.copy(on = false, port = null, failed = false, asks = null) }
    }

    override fun close() { synchronized(this) { stop() }; timer.shutdownNow() }

    // ---- HTTP, as little of it as the package's client speaks

    private class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray)
    private class Bad(val status: Int, message: String) : Exception(message)

    private fun serve(socket: Socket, port: Int) {
        socket.soTimeout = READ_MS
        val out = socket.getOutputStream()
        fun answer(status: Int, body: JSONObject) {
            val bytes = body.toString().toByteArray()
            out.write(("HTTP/1.1 $status ${if (status < 300) "OK" else "Refused"}\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(bytes); out.flush()
        }
        try {
            if (!socket.inetAddress.isLoopbackAddress) throw Bad(403, "only this computer")
            val r = read(BufferedInputStream(socket.getInputStream()), port)
            val (status, body) = route(r, port)
            answer(status, body)
        } catch (e: Bad) {
            answer(e.status, JSONObject().put("error", e.message))
            // what was not read is let go, so the answer arrives: a close with bytes unread drops it
            runCatching { socket.shutdownOutput(); socket.soTimeout = 500; val skip = ByteArray(4096); var left = 1 shl 20; while (left > 0) { val n = socket.getInputStream().read(skip); if (n < 0) break; left -= n } }
        }
    }

    private fun read(input: InputStream, port: Int): Request {
        val until = System.currentTimeMillis() + READ_MS
        val head = ByteArrayOutputStream()
        var last = 0
        while (last != 0x0d0a0d0a) {
            val b = input.read()
            if (b < 0) throw Bad(400, "cut short")
            head.write(b); last = (last shl 8) or b
            if (head.size() > HEAD_MAX) throw Bad(431, "headers too long")
            if (System.currentTimeMillis() > until) throw Bad(408, "too slow")
        }
        val lines = head.toString("ISO-8859-1").split("\r\n").filter { it.isNotEmpty() }
        val first = lines.firstOrNull()?.split(' ') ?: throw Bad(400, "no request")
        if (first.size != 3) throw Bad(400, "no request")
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val at = line.indexOf(':')
            if (at <= 0) throw Bad(400, "bad header")
            // a header given twice could be read one way here and another on the way
            if (headers.put(line.substring(0, at).trim().lowercase(), line.substring(at + 1).trim()) != null) throw Bad(400, "header given twice")
        }
        // the checks against a browser come before anything of the request is used
        if ("origin" in headers) throw Bad(403, "a web page may not use this")
        if (headers["host"] !in listOf("$HOST:$port", "localhost:$port")) throw Bad(403, "wrong host")
        if (headers["x-hxpad"] != "1") throw Bad(403, "not an HXpad request")
        if (!allowed()) throw Bad(429, "too many requests: wait a moment")
        if ("transfer-encoding" in headers) throw Bad(400, "no chunks")
        val length = headers["content-length"]?.let { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: throw Bad(400, "bad length") } ?: 0
        if (length > BODY_MAX) throw Bad(413, "too large")
        val body = ByteArray(length)
        var got = 0
        while (got < length) {
            val n = input.read(body, got, length - got)
            if (n < 0 || System.currentTimeMillis() > until) throw Bad(400, "cut short")
            got += n
        }
        val target = first[1]
        val query = target.substringAfter('?', "").split('&').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        return Request(first[0], target.substringBefore('?'), query, headers, body)
    }

    @Synchronized private fun allowed(): Boolean {
        val now = System.nanoTime()
        tokens = minOf(BURST.toDouble(), tokens + (now - filled) / 1e9 * PER_SECOND)
        filled = now
        if (tokens < 1) return false
        tokens -= 1
        return true
    }

    private fun json(r: Request): JSONObject {
        if (r.headers["content-type"]?.substringBefore(';')?.trim() != "application/json") throw Bad(415, "send JSON")
        return runCatching { JSONObject(r.body.toString(Charsets.UTF_8).ifBlank { "{}" }) }.getOrElse { throw Bad(400, "not JSON") }
    }

    private fun route(r: Request, port: Int): Pair<Int, JSONObject> = when {
        r.method == "GET" && r.path == "/api/hello" -> 200 to hello(r.query["client"].orEmpty(), r.query["nonce"].orEmpty(), port)
        r.method == "POST" && r.path == "/api/pair" -> startPairing(json(r).optString("name"))
        r.method == "GET" && r.path == "/api/pair" -> pairingAnswer(r.query["id"].orEmpty())
        r.method == "POST" && r.path.startsWith("/api/tool/") -> call(r, r.path.removePrefix("/api/tool/"))
        else -> throw Bad(404, "no such thing")
    }

    /**
     * That it is HXpad, and, to a program it knows, that it is the one that allowed it: a digest of its key over what it
     * sent and this very port, so another program listening where HXpad was does not get the key from it.
     */
    private fun hello(client: String, nonce: String, port: Int): JSONObject {
        val o = JSONObject().put("app", "HXpad").put("api", API).put("version", BuildConfig.VERSION_NAME)
        val p = programs().firstOrNull { it.id == client }
        if (p != null && nonce.length in 16..64) o.put("proof", proof(p.digest, "$nonce:$port"))
        return o
    }

    private fun startPairing(given: String): Pair<Int, JSONObject> {
        val name = given.filter { !it.isISOControl() && it.category != CharCategory.FORMAT }.trim().take(40).ifEmpty { "AI assistant" }
        val p = synchronized(this) {
            val now = System.currentTimeMillis()
            if (!_state.value.on) throw Bad(403, "off")
            if (programs().size >= PROGRAMS_MAX) throw Bad(409, "too many programs are allowed already: the person can forget them in HXpad, AI assistant")
            if (_state.value.asks != null) throw Bad(429, "HXpad is already asking the person something: answer it there first")
            if (now < quietUntil) throw Bad(429, "a request was just denied or left unanswered: wait a minute")
            val p = Pairing(hex(8), Ask.Pair(name, "%04d".format(random.nextInt(10_000))))
            pairing = p
            _state.update { it.copy(asks = p.ask) }
            p
        }
        timer.schedule({ expire(p) }, pairMs, TimeUnit.MILLISECONDS)
        attention()
        return 200 to JSONObject().put("id", p.id).put("code", p.ask.code)
    }

    @Synchronized private fun expire(p: Pairing) {
        if (pairing !== p || p.answer != null) return
        pairing = null
        quietUntil = System.currentTimeMillis() + quietMs
        _state.update { if (it.asks === p.ask) it.copy(asks = null) else it }
    }

    @Synchronized private fun pairingAnswer(id: String): Pair<Int, JSONObject> {
        val p = pairing?.takeIf { it.id == id } ?: throw Bad(404, "that request is over")
        return when (p.answer) {
            null -> 202 to JSONObject().put("waiting", true)
            false -> { pairing = null; throw Bad(403, "denied on the app's screen") }
            true -> {
                pairing = null      // the key goes out once
                val client = hex(8); val key = hex(32)
                kept.edit().putStringSet(PROGRAMS, (programs().map { "${it.id}\t${it.digest}\t${it.name}" } + "$client\t${digest(key)}\t${p.ask.name}").toSet()).apply()
                _state.update { it.copy(programs = programs().map { q -> q.name }) }
                200 to JSONObject().put("client", client).put("key", key)
            }
        }
    }

    private fun call(r: Request, tool: String): Pair<Int, JSONObject> {
        val (client, key) = r.headers["authorization"].orEmpty().removePrefix("Bearer ").split('.', limit = 2).takeIf { it.size == 2 } ?: throw Bad(401, "not allowed in")
        val p = programs().firstOrNull { it.id == client }
        if (p == null || !MessageDigest.isEqual(p.digest.toByteArray(), digest(key).toByteArray())) throw Bad(401, "not allowed in")
        val args = json(r)
        return try { 200 to JSONObject().put("result", tools(p.name).call(tool, args)) }
        catch (e: Refused) { 409 to JSONObject().put("error", e.message) }
        catch (e: org.json.JSONException) { 409 to JSONObject().put("error", "A value is missing or of the wrong kind: ${e.message}") }
        // a fault of the app's own: said as one, and reported as any other, not taken for HXpad being gone
        catch (e: Exception) { ErrorReports.background(e); 500 to JSONObject().put("error", "HXpad failed while doing this. Call get_preset to see what was done.") }
    }

    private fun programs() = kept.getStringSet(PROGRAMS, emptySet()).orEmpty().mapNotNull { line ->
        line.split('\t', limit = 3).takeIf { it.size == 3 }?.let { Program(it[0], it[1], it[2]) } }.sortedBy { it.name }

    private fun hex(bytes: Int) = ByteArray(bytes).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    companion object {
        const val HOST = "127.0.0.1"
        /** the first of these that is free; hxpad-mcp looks in the same three */
        val PORTS = listOf(47831, 47832, 47833)
        const val API = 1
        private const val ON = "on"
        private const val PROGRAMS = "programs"
        private const val PROGRAMS_MAX = 10
        private const val CONNECTIONS = 8
        private const val HEAD_MAX = 8 * 1024
        private const val BODY_MAX = 32 * 1024
        private const val READ_MS = 5000
        private const val BURST = 40
        private const val PER_SECOND = 10

        fun digest(key: String): String = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        fun proof(digest: String, said: String): String = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(digest.toByteArray(), "HmacSHA256")) }
            .doFinal(said.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** What was asked and will not be done, with the reason in words the assistant can pass on. */
internal class Refused(message: String) : Exception(message)
