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

/**
 * What the person is asked on behalf of an assistant. Only two are the app's own screen's: a program let in ([Pair]) and the sign-in to
 * TONE3000 ([SignIn]). All the others are asked where the person is, in their conversation with the assistant: it is given the
 * question ([told]), tells it, and brings the answer back with answer_question.
 */
internal sealed class Ask {
    /** a program on this computer wants to come in; [code] is the one it showed to whoever asked it to connect */
    class Pair(val name: String, val code: String) : Ask()
    /** A place on the unit the person can choose: [slot] counted from 0; [empty]: seen to hold nothing. */
    class Choice(val slot: Int, val name: String, val empty: Boolean)
    /**
     * To save the open preset ([number], named [was]). Where and under what name are the person's to change before they
     * answer: [slot] and [name] hold the choice. [ownHolds]: the blocks stored in the open preset's own slot, null when they
     * were not read, with [ownCommands] as in [Replace]. [asked]: the name asked for, when the unit cannot write it as it is.
     */
    class Save(val number: Int, val was: String, name: String, val choices: List<Choice>, slot: Int,
               val ownHolds: List<String>?, val ownCommands: Int = 0, val asked: String = "") : Ask() {
        @Volatile var name = name
        @Volatile var slot = slot
    }
    /** To bring a tone from TONE3000 into a User IR slot, or, with [file], one of this computer at that path; [slot] and [name] as in [Save]. */
    class Import(val title: String, val maker: String, val gear: String, val license: String, val model: String,
                 val capture: Boolean, val choices: List<Choice>, slot: Int, name: String, val asked: String = "", val file: String = "") : Ask() {
        @Volatile var name = name
        @Volatile var slot = slot
    }
    /** To see which IRs and captures [folder] of this computer has, for as long as the app is open. */
    class Folder(val folder: String) : Ask()
    /**
     * Asked in place of the others for a slot that holds something else, naming what will be lost. [ir]: a User IR slot, else a
     * preset's; [holds]: the blocks of that preset, and [commands] how many commands it sends; [copy]: whether the old one is kept in a file first.
     */
    class Replace(val ir: Boolean, val slot: Int, val there: String, val holds: List<String>, val newName: String, val copy: Boolean,
                  val commands: Int = 0, /** what is brought in, for an IR slot */ val from: Import? = null) : Ask()
    /**
     * To change settings of the whole unit: each of them ([changes]) with what it is and what it becomes, in the unit's words.
     * [hold]: what holding a footswitch will do, when that is what was asked. [functions]: the footswitches (3..10) whose function
     * changes for every preset, which other presets may count on.
     */
    class Settings(val changes: List<Holds.Change>, val hold: Hold?, val functions: List<Int> = emptyList()) : Ask()
    /** Holding [n] does [before] and will do [after], by acting as [via] when not by itself; [shared] and [stops] as in [Holds.Plan]. */
    class Hold(val n: Int, val before: String, val after: String, val via: Int?, val perPreset: Boolean, val shared: List<Int>, val stops: List<Int>)
    /**
     * To do several things to what the unit keeps, as one: [title], every step in the order it is done, and what is lost by it, all in the
     * person's language. One yes is for exactly what is written here.
     */
    class Plan(val title: String, val steps: List<String>, val loses: List<String>, /** whether what is lost is kept in files first */ val copy: Boolean = false) : Ask()
    /** TONE3000 was asked for and nobody is signed in: the app offers it, and the assistant has no part in it. */
    class SignIn(val by: String) : Ask()
}

/**
 * What takes longer than one call of an assistant: asked of the person, then done. It is read with job_status. [again]: what the
 * same call is told a while after it was done, as things are by then; null: it is to be done anew.
 */
internal class Job(val id: String, /** the program that asked: what came of it is told to no other */ val who: String, /** "save", "import", "folder", or the tool that changes a hold */ val action: String, val key: String, val again: ((Job) -> org.json.JSONObject?)? = null) {
    @Volatile var state = WAITING
    /** what was done, once [state] is [DONE] */
    @Volatile var result: org.json.JSONObject? = null
    @Volatile var error = ""
    @Volatile var cancelled = false
        private set
    /** the unit is being written: it is not given up half way */
    @Volatile var writing = false
        private set
    /** what the person is being asked in the conversation, by an id of its own: a yes is for this one alone */
    class Question(val id: String, val ask: Ask) { val answered = CountDownLatch(1); @Volatile var yes = false }
    @Volatile var question: Question? = null
    var endedAt = 0L
    val done = CountDownLatch(1)
    val active get() = done.count > 0
    /** what HXpad is still doing, for whoever asks for something else meanwhile */
    val doing get() = when (action) { "save" -> "saving"; "import" -> "importing"; "folder" -> "asking about a folder"; "set_footswitch_hold" -> "asking about what a footswitch does, or changing it"
        else -> "asking the person about ${action.replace('_', ' ')}, or doing it" } +
        if (question != null) ", and waits for the person's answer to its question: bring it with answer_question, or job_cancel if they want something else" else ""

    /** The write begins, unless it was called off first. */
    @Synchronized fun write() { if (cancelled) throw Refused("Cancelled: nothing was written."); writing = true; state = WRITING }
    @Synchronized fun cancel(): Boolean { if (writing || !active) return false; cancelled = true; return true }

    companion object {
        const val WAITING = "waiting_for_person"
        const val WORKING = "working"
        const val DOWNLOADING = "downloading"
        const val WRITING = "writing"
        const val DONE = "done"
        const val NOT_DONE = "not_done"
        const val CANCELLED = "cancelled"
    }
}

internal data class AssistantState(
    val on: Boolean = false,
    /** where it listens; null: off, or it could not */
    val port: Int? = null,
    val failed: Boolean = false,
    /** the programs allowed in, by the names they gave */
    val programs: List<String> = emptyList(),
    val asks: Ask? = null,
    /** the program that called last has an hxpad-mcp older than [Assistant.PACKAGE]: the window says to update it */
    val outdated: Boolean = false,
)

/** What sets Claude up with HXpad, on a computer (desktop's ClaudeInstall.kt). */
internal interface ClaudeSetup {
    /** whether the extension came with this HXpad: a build of one's own may have none */
    val came: Boolean
    /** hands the extension to the system's program for it, which asks the person; false: nothing took it */
    fun install(): Boolean
    /** the page Claude is downloaded from */
    fun download()

    companion object {
        /** for Claude Code, which runs the package from npm and needs Node */
        const val COMMAND = "claude mcp add --scope user hxpad -- npx -y hxpad-mcp@latest"
    }
}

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
    /** what a program allowed in may ask for: by the name it gave, which another may give too, and its own id */
    private val tools: (by: String, id: String) -> AssistantTools,
    private val ports: List<Int> = PORTS,
    /** how long a request to come in waits for the person */
    private val pairMs: Long = 120_000,
    /** after a "Deny", or a request nobody answered, how long until another is put on the screen */
    private val quietMs: Long = 60_000,
    /** brings the app's window in front when there is something to answer */
    var attention: () -> Unit = {},
    /** false: it opens no port, and calls come in by another way ([Relay]), which lets in whom it lets in */
    private val listens: Boolean = true,
) : AutoCloseable {
    private val _state = MutableStateFlow(AssistantState(programs = programs().map { it.name }))
    val state: StateFlow<AssistantState> = _state.asStateFlow()

    private val random = SecureRandom()
    private var server: ServerSocket? = null
    private var workers: ThreadPoolExecutor? = null
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-assistant-timer").apply { isDaemon = true } }

    private class Program(val id: String, val digest: String, val name: String)
    private class Pairing(val id: String, val ask: Ask.Pair, var answer: Boolean? = null)

    private var pairing: Pairing? = null          // under this object's lock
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

    init { kept.edit().remove("programs").apply() }        // those let in under the former words are forgotten

    /** Every program allowed in is forgotten: each has to be allowed again. */
    @Synchronized fun forget() {
        kept.edit().remove(PROGRAMS).apply()
        job?.cancel()
        folders.clear()
        silence()
        _state.update { it.copy(programs = emptyList(), outdated = false) }
    }

    /** What was read and who may measure are forgotten, and what sounds for an assistant stops. */
    private fun silence() {
        recordings.clear(); stopped.clear(); lets++
        measure?.stop(); recorder?.cancel()
    }

    /** The person's answer on the app's screen. */
    @Synchronized fun answer(ask: Ask, yes: Boolean) {
        if (ask !== _state.value.asks) return      // an answer to a question that is gone is no answer to the next
        pairing?.takeIf { it.ask === ask }?.let { p ->
            p.answer = yes
            if (!yes) quietUntil = System.currentTimeMillis() + quietMs
        }
        _state.update { it.copy(asks = null) }
    }

    /** Puts [ask] on the screen without waiting for the answer, when nothing else is being asked. */
    @Synchronized fun offer(ask: Ask) {
        if (!_state.value.on || _state.value.asks != null) return
        _state.update { it.copy(asks = ask) }
        attention()
    }

    /** the folders of this computer the person let each program look into, until the app closes or the assistant is turned off */
    private val folders = HashMap<String, MutableSet<java.nio.file.Path>>()        // under this object's lock
    @Synchronized fun mayLook(who: String, folder: java.nio.file.Path) = folders[who].orEmpty().any { folder.startsWith(it) }
    @Synchronized fun letLook(who: String, folder: java.nio.file.Path) { if (_state.value.on) folders.getOrPut(who) { HashSet() }.add(folder) }

    /** the person's home folder, where a recording they name is looked for; a test gives one of its own */
    var home = java.io.File(System.getProperty("user.home").orEmpty())
    /** [text] with the person's own folder written as ~, which is taken back too: its name is their account's, and what is told goes to the AI service */
    fun homely(text: String): String = setOf(home.path, runCatching { home.canonicalPath }.getOrDefault(home.path)).filter { it.length > 1 }
        // only where a path begins: another disk may hold a copy of the folder (/Volumes/Backup/Users/me)
        .fold(text) { t, h -> if (t == h) "~" else t.replace(Regex("(?<![\\w.~/\\\\-])" + Regex.escape(h + java.io.File.separator)), Regex.escapeReplacement("~" + java.io.File.separator)) }
    /** what each program had read last (read_reference), until the app closes or the assistant is turned off */
    private val recordings = HashMap<String, Recording>()        // under this object's lock
    @Synchronized fun remember(who: String, r: Recording?) { if (r == null) recordings.remove(who) else recordings[who] = r }
    @Synchronized fun recording(who: String) = recordings[who]

    private var measure: Measure? = null        // under this object's lock
    /** what plays for an assistant, to be stopped when the assistant is let go of */
    @Synchronized fun plays(m: Measure) { measure = m }
    private var recorder: Recorder? = null        // under this object's lock
    /** what records the person for an assistant: it ends with it too */
    @Synchronized fun records(r: Recorder) { recorder = r }
    /** the programs whose measurement the person stopped on the screen: the next is refused once, so that it is talked about first */
    private val stopped = HashSet<String>()        // under this object's lock
    @Synchronized fun halted(who: String) { stopped.add(who) }
    @Synchronized fun wasHalted(who: String) = stopped.remove(who)
    /** changes when the assistant is turned off or every program is removed: what was let before is let no more */
    private var lets = 0        // under this object's lock
    @Synchronized fun let() = lets
    /** [work] only while what was let at [let] still is. False: it was not done. */
    @Synchronized fun whileLet(let: Int, work: () -> Unit) = (_state.value.on && lets == let).also { if (it) work() }

    /** the one long thing under way, or the last one */
    private var job: Job? = null        // under this object's lock

    val running: Job? @Synchronized get() = job?.takeIf { it.active }
    @Synchronized fun job(who: String, id: String): Job? = job?.takeIf { it.who == who }?.takeIf { id.isEmpty() || it.id == id }
    /** The one already doing what [key] says, so asking again does not do it twice: under way, or one done a while ago that can say how it is now. */
    @Synchronized fun same(who: String, key: String): Job? = job?.takeIf { it.who == who && it.key == key && (it.active || it.again != null && it.state == Job.DONE && System.currentTimeMillis() - it.endedAt < REPEAT_MS) }

    @Synchronized fun begin(who: String, action: String, key: String, again: ((Job) -> org.json.JSONObject?)? = null, work: (Job) -> org.json.JSONObject): Job {
        running?.takeIf { it.who == who && it.key == key }?.let { return it }
        if (running != null) throw Refused("HXpad is still ${running?.doing}: see job_status, or job_cancel.")
        if (!_state.value.on) throw Refused("The person turned the AI assistant off.")
        val made = Job(hex(4), who, action, key, again)
        job = made
        thread(name = "hx-assistant-job") {
            try {
                made.result = work(made)
                made.state = Job.DONE
            } catch (e: Refused) {
                made.error = e.message.orEmpty()
                made.state = if (made.cancelled) Job.CANCELLED else Job.NOT_DONE
            } catch (e: Throwable) {
                // an Error too (no memory left for a file): a job that ended without saying so would be "under way" for ever
                ErrorReports.background(e)
                made.error = "HXpad failed while doing this." + if (made.writing) " Something may have been written: check the app's screen." else " Nothing was written."
                made.state = Job.NOT_DONE
            } finally {
                made.question = null
                made.endedAt = System.currentTimeMillis()
                made.done.countDown()
            }
        }
        return made
    }

    /**
     * Gives [ask] to the conversation and waits for the answer brought back; false: they said no, said nothing in [ms], or it no longer
     * [holds] and was taken back.
     */
    fun ask(job: Job, ask: Ask, ms: Long, holds: () -> Boolean = { true }): Boolean {
        val q = Job.Question(hex(4), ask)
        job.state = Job.WAITING
        job.question = q
        val until = System.currentTimeMillis() + ms
        while (!job.cancelled && holds()) { val left = until - System.currentTimeMillis(); if (left <= 0 || q.answered.await(minOf(left, HOLDS_MS), TimeUnit.MILLISECONDS)) break }
        job.state = Job.WORKING
        job.question = null
        return q.yes && !job.cancelled
    }

    @Synchronized private fun start() {
        if (!listens) return _state.update { it.copy(on = true) }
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
        job?.cancel()
        folders.clear()
        silence()
        _state.update { it.copy(on = false, port = null, failed = false, asks = null, outdated = false) }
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
        // only a program let in is listened to about this: the window is not for any program on the computer to write on
        val old = !current(r.headers["x-hxpad-package"])
        _state.update { if (it.on) it.copy(outdated = old) else it }
        val (status, body) = run(p.name, p.id, tool, args)
        // in status alone, which is asked at the start of a conversation: said once is enough
        if (old && tool == "status") body.optJSONObject("result")?.put("update_your_connection", UPDATE)
        return status to body
    }

    /** One call of a program that was let in: the status and what is answered, the refusals in their own words. */
    fun run(by: String, id: String, tool: String, args: JSONObject): Pair<Int, JSONObject> =
        try { 200 to JSONObject().put("result", tools(by, id).call(tool, args)) }
        catch (e: Refused) { 409 to JSONObject().put("error", e.message) }
        catch (e: org.json.JSONException) { 409 to JSONObject().put("error", "A value is missing or of the wrong kind: ${e.message}") }
        // a fault of the app's own: said as one, and reported as any other, not taken for HXpad being gone
        catch (e: Exception) { ErrorReports.background(e); 500 to JSONObject().put("error", "HXpad failed while doing this. Call get_preset to see what was done.") }

    private fun programs() = kept.getStringSet(PROGRAMS, emptySet()).orEmpty().mapNotNull { line ->
        line.split('\t', limit = 3).takeIf { it.size == 3 }?.let { Program(it[0], it[1], it[2]) } }.sortedBy { it.name }

    private fun hex(bytes: Int) = ByteArray(bytes).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    companion object {
        const val HOST = "127.0.0.1"
        /** the first of these that is free; hxpad-mcp looks in the same three */
        val PORTS = listOf(47831, 47832, 47833)
        /** 2: a save chooses its slot, and tones can be brought from TONE3000; 3: what holding a footswitch does, asked about each time;
         *  4: the app tells what there is to ask for ([Tool]); 5: what is stored is confirmed in the conversation (answer_question) */
        const val API = 5
        /**
         * The oldest hxpad-mcp that does all of this HXpad. One that is older, or says no version, still comes in, and is told to
         * update. Raise it when the package has to change with the app; never past mcp/package.json (AssistantTest holds it there).
         */
        const val PACKAGE = "0.4.2"
        private const val UPDATE = "Your connection to HXpad (hxpad-mcp, or HXpad's extension in Claude) is older than this HXpad, so some things may not work. " +
            "Tell the person once, in this conversation and in their language, how to update it. Claude app: in HXpad, the \u22ee menu, AI assistant, " +
            "Install in Claude, then a new conversation. Set up with npx: close the assistant program and open it again; if this note still " +
            "comes, write hxpad-mcp@latest where its settings say hxpad-mcp."
        private const val ON = "on"
        /** the programs let in to be answered through in the conversation. Those of before ("programs") were let in to ask on the screen each time: they ask again */
        private const val PROGRAMS = "programs_conversation"
        private const val PROGRAMS_MAX = 10
        private const val CONNECTIONS = 8
        private const val HEAD_MAX = 8 * 1024
        private const val BODY_MAX = 32 * 1024
        private const val READ_MS = 5000
        /** how long the same import asked again is answered with the one done, not done twice */
        private const val REPEAT_MS = 2 * 60_000L
        /** how often it is looked whether what a question is about is still there */
        private const val HOLDS_MS = 250L
        private const val BURST = 40
        private const val PER_SECOND = 10

        /** What a program says of its own version is taken only as three short numbers: anything else counts as said nothing. */
        fun current(said: String?): Boolean {
            val given = said?.let(VERSION::matchEntire)?.groupValues?.drop(1)?.map { it.toInt() } ?: return false
            val needed = PACKAGE.split('.').map { it.toInt() }
            return given.indices.firstOrNull { given[it] != needed[it] }?.let { given[it] > needed[it] } ?: true
        }
        private val VERSION = Regex("""([0-9]{1,4})\.([0-9]{1,4})\.([0-9]{1,4})""")

        fun digest(key: String): String = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        fun proof(digest: String, said: String): String = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(digest.toByteArray(), "HmacSHA256")) }
            .doFinal(said.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** What was asked and will not be done, with the reason in words the assistant can pass on. */
internal class Refused(message: String) : Exception(message)
