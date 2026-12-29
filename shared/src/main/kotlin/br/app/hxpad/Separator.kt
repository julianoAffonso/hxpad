package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.Instrument
import br.app.hxpad.core.Separate
import br.app.hxpad.platform.warn
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * One instrument taken out of a song, on this computer: Demucs (htdemucs_6s, by Alexandre Défossez and others at Meta). HXpad
 * carries how the model is computed ([Engine.graph], made by tools/separation_graph.py) and none of its numbers: those are
 * fetched from Meta's own address when the person asks for it, checked, and kept in [folder] until they remove them.
 */
internal class Separator(private val folder: File, private val engine: Engine, private val url: String = URL, private val size: Long = SIZE, private val sha: String = SHA256) {
    interface Engine {
        fun graph(): InputStream
        fun open(graph: File): Opened
        /** loads what runs it; throws where this computer cannot */
        fun check() {}
        /** bytes of memory this computer has; null: not known */
        fun memory(): Long?
    }
    interface Opened : Separate.Net, AutoCloseable {
        /** ends a run under way, from another thread */
        fun stop() {}
    }

    enum class Phase { OFF, FETCHING, READY }
    data class State(val phase: Phase = Phase.OFF, /** per cent fetched */ val done: Int = 0, /** what went wrong last: a text of the app's */ val said: Int = 0)

    private val running = Any()
    private val model = File(folder, MODEL)
    private val graph = File(folder, "separate.onnx")
    private val part = File(folder, "$MODEL.part")
    /** there from the moment it is turned off until it is fetched again: a model still in use then is deleted later, and never comes back by itself */
    private val off = File(folder, "off")
    private val _state = MutableStateFlow(State(if (model.length() == size && !off.exists()) Phase.READY else Phase.OFF))
    val state: StateFlow<State> = _state.asStateFlow()
    val ready get() = _state.value.phase == Phase.READY
    /** too little memory for the model to run beside everything else */
    val small get() = engine.memory()?.let { it < LEAST_MEMORY } ?: false
    @Volatile private var stop = false
    @Volatile private var line: HttpURLConnection? = null

    init { part.delete(); if (!ready) model.delete() }

    @Synchronized fun enable() {
        if (_state.value.phase != Phase.OFF) return
        if (small) { _state.value = State(said = R.string.separate_memory); return }
        stop = false; _state.value = State(Phase.FETCHING)
        thread(name = "hx-separator", isDaemon = true) {
            val said = try {
                folder.mkdirs()
                if (runCatching { engine.check() }.onFailure { warn("separator: does not run here: $it") }.isFailure) R.string.separate_engine
                else if (folder.usableSpace in 1 until size * 2) R.string.separate_space
                else if (!whole(part)) 0
                // another file than the one the graph was made for is never run
                else if (part.length() != size || hash(part) != sha) { warn("separator: not the file expected, ${part.length()} bytes"); R.string.separate_wrong }
                else synchronized(running) { model.delete(); if (!part.renameTo(model)) throw IOException("not renamed"); off.delete(); -1 }
            } catch (e: Exception) { warn("separator: not fetched: $e"); if (stop) 0 else R.string.separate_failed }
            part.delete(); if (said != -1) synchronized(running) { model.delete() }
            _state.value = if (said == -1) State(Phase.READY) else State(said = said)
        }
    }

    /** Stops the fetching; what came of it is dropped. */
    fun cancel() { stop = true; line?.let { l -> thread(isDaemon = true) { runCatching { l.disconnect() } } } }
    /** The model is erased from this computer. */
    @Synchronized fun remove() {
        if (_state.value.phase != Phase.READY) return
        runCatching { off.writeText("") }
        _state.value = State()
        // a song may be being taken apart with it: that ends first, and the window does not wait for it
        thread(name = "hx-separator-remove", isDaemon = true) { synchronized(running) { if (_state.value.phase == Phase.OFF) { model.delete(); graph.delete() } } }
    }

    /** before each new try, when the line falls: it goes on from where it was */
    internal var pauses = listOf(1000L, 3000L, 8000L)
    private fun whole(to: File): Boolean {
        for (pause in pauses) try { return fetch(to) } catch (e: IOException) {
            if (stop) return false
            warn("separator: the line fell at ${to.length()} bytes: $e")
            val until = System.nanoTime() + pause * 1_000_000
            while (System.nanoTime() < until) { if (stop) return false; Thread.sleep(20) }
        }
        return fetch(to)
    }

    private fun fetch(to: File): Boolean {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000; line = c
        val had = to.length()
        if (had in 1 until size) c.setRequestProperty("Range", "bytes=$had-")
        try {
            // a server that does not go on from there gives it from the start
            val on = c.responseCode == 206 && had in 1 until size && c.getHeaderField("Content-Range")?.startsWith("bytes $had-") == true
            if (!on && c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            var got = if (on) had else 0L
            val all = c.contentLengthLong.let { if (it < 0) -1 else got + it }
            c.inputStream.use { from -> java.io.FileOutputStream(to, on).use { out ->
                val b = ByteArray(1 shl 16)
                while (true) {
                    if (stop) return false
                    val n = from.read(b); if (n < 0) break
                    got += n; if (got > size) break
                    out.write(b, 0, n)
                    val percent = (got * 100 / size).toInt()
                    if (percent != _state.value.done) _state.update { it.copy(done = percent) }
                }
            } }
            // a line that only ends, with no error, reads as the end of the file
            if (!stop && got < minOf(all, size)) throw IOException("ended at $got of $all bytes")
            return !stop
        } finally { line = null; c.disconnect() }
    }

    private fun hash(f: File) = MessageDigest.getInstance("SHA-256").let { d -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; d.digest().joinToString("") { "%02x".format(it) } }

    /** [audio] with [instrument] alone; null: it took longer than [mostMs], or could not be done here. The model is in memory only meanwhile. */
    fun alone(audio: Audio, instrument: Instrument, mostMs: Long): Audio? = synchronized(running) {
        val until = System.nanoTime() + mostMs * 1_000_000
        if (!ready) return null
        // damaged since it was fetched it would still run, and give another sound
        if (runCatching { model.length() != size || hash(model) != sha }.getOrDefault(true)) { warn("separator: the model is damaged"); model.delete(); _state.value = State(said = R.string.separate_wrong); return null }
        val clock = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-separator-clock").apply { isDaemon = true } }
        try {
            // written anew each time: it is of this version of the app, and costs nothing beside the rest
            engine.graph().use { i -> graph.outputStream().use { i.copyTo(it) } }
            engine.open(graph).use { net -> clock.schedule({ runCatching { net.stop() } }, maxOf(0, until - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS); Separate(net).of(audio, instrument) { _, _ -> System.nanoTime() < until } }
        } catch (e: Separate.Stopped) { null
        } catch (e: Exception) { warn("separator: $e"); null
        } catch (e: LinkageError) { warn("separator: $e"); null
        } catch (e: OutOfMemoryError) { null
        } finally { clock.shutdownNow() }
    }

    companion object {
        const val MODEL = "5c90dfd2-34c22ccb.th"
        const val URL = "https://dl.fbaipublicfiles.com/demucs/hybrid_transformer/$MODEL"
        const val SIZE = 54_996_327L
        const val SHA256 = "34c22ccb381c6f9fdbf324f04e1e2fe21aaaf293f5ded163a162697ff9a02ddd"
        /** what it takes is about 2.6 GB (measured): a computer sold with 8 GB says a little less */
        private const val LEAST_MEMORY = 7_000_000_000L
    }
}
