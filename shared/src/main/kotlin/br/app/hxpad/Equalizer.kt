package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Equalize
import br.app.hxpad.core.hasMoreSnapshots
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Profile
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Reamp
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import br.app.hxpad.core.Take
import br.app.hxpad.core.Wav
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.warn
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Match volumes": the presets the person marked are played one by one over USB with the signal of each one's instrument, what
 * comes out is measured, and only their final volume is changed ([Equalize]). The screen is EqualizeScreen.kt.
 *
 * While a preset is measured its input takes USB 5/6 in the edit buffer only; the preset that was open is loaded again on every
 * way out, and an app killed in between puts the input back when it next finds the unit ([MeasureOwed]). Nothing is saved until
 * the person taps to, and then each preset is kept first ([Kept]) and read back after.
 */
internal class Equalizer(private val model: HxViewModel) {
    enum class Phase { SETUP, MEASURING, RESULTS, LISTENING, WRITING, WRITTEN, CHECKING }

    data class Instrument(val id: Int, val name: String, /** how loud its recorded playing is, LUFS; null: never read */ val strength: Double? = null)

    /** A preset marked: its instrument (0: the first) and, by snapshot, how many dB above the others each solo is. */
    data class Mark(val instrument: Int = 0, val solos: Map<Int, Int> = emptyMap())

    /** Which outputs are matched: one of them alone, each by itself (a solo rises on the left one), or both by one change. */
    enum class Outputs { LEFT, RIGHT, EACH, TOGETHER }

    data class Choice(val marks: Map<Int, Mark> = emptyMap(), /** null: the first marked */ val reference: Int? = null, val safe: Boolean = false,
                      /** as one stereo output unless asked: one change, the balance between L and R kept */ val outputs: Outputs = Outputs.TOGETHER)

    /** A text of the app's and what goes into it. */
    data class Said(val id: Int, val args: List<Any> = emptyList()) {
        constructor(id: Int, vararg args: Any) : this(id, args.toList())
    }

    /** The reading of an instrument under way. */
    data class Reading(val instrument: Int, val waiting: Boolean = true, val left: Int = SECONDS.toInt())

    /** One output of a line: how loud it is today and will be, and the change. */
    data class Cell(val now: Double, val then: Double, val change: Equalize.Change, /** this output is left as it is, whatever it sounds like */ val stays: Boolean = false)

    /** A preset, or one of its snapshots, in the results. [left] holds both outputs where they change together ([joined]). */
    data class Row(val slot: Int, val name: String, val snapshot: Int, /** null: the preset has no snapshots to tell apart */ val snapshotName: String?,
                   val instrument: Int, val boost: Int, val reference: Boolean, val joined: Boolean, val left: Cell?, val right: Cell?, val goalLeft: Double, val goalRight: Double,
                   /** why its preset is left as it is though it is not at the goal; on the first of its lines */ val alone: Said? = null) {
        val changes get() = (left?.change?.db ?: 0.0) != 0.0 || (right?.change?.db ?: 0.0) != 0.0
    }

    /** What is to be written into one preset: by level, the value of each of its lines. */
    class Plan(val slot: Int, val name: String, val doc: ByteArray, val values: Map<Equalize.Level, Map<Int, Float>>)

    data class Results(val rows: List<Row> = emptyList(), val notes: List<Said> = emptyList(), val plans: List<Plan> = emptyList(),
                       /** the two outputs have columns of their own */ val apart: Boolean = false)

    /** What the list says of a stored preset: why one side cannot change alone, or null when it can. */
    data class Way(val why: Equalize.Joined?)

    data class State(
        val phase: Phase = Phase.SETUP,
        val instruments: List<Instrument> = emptyList(),
        val choice: Choice = Choice(),
        /** of the marked presets that have two snapshots or more: their numbers from 0 and names */
        val snapshots: Map<Int, List<Pair<Int, String>>> = emptyMap(),
        /** of the presets read so far; one not here has not been read, and nothing is said of it */
        val ways: Map<Int, Way> = emptyMap(),
        val reading: Reading? = null,
        val done: Int = 0, val of: Int = 0,
        /** what is being played or written */
        val now: String = "",
        val results: Results = Results(),
        val said: Said? = null,
        /** asked before anything that drops the open preset's edits not saved */
        val asking: Boolean = false,
        /** which line is being heard, an index of the results' */
        val heard: Int = -1,
    ) {
        /** it is left as it is by what is chosen, as far as the preset has been read */
        fun stays(slot: Int) = choice.outputs != Outputs.TOGETHER && ways[slot]?.why != null
        /** how many of the marked ones may change */
        val count get() = choice.marks.keys.count { !stays(it) }
        val busy get() = phase == Phase.MEASURING || phase == Phase.WRITING || phase == Phase.CHECKING
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val running get() = _state.value.busy || _state.value.phase == Phase.LISTENING || _state.value.reading != null

    private val app get() = model.getApplication<Application>()
    /** the unit's sound, made up by a test; in a demonstration it is the made-up unit's */
    internal var device: () -> Reamp? = { reampOf(app) }
    internal var notHere: () -> Int? = { noReamp(app) }
    /** how long the unit is given to take a preset or a value before it is heard */
    internal var settleMs = 400L

    @Volatile private var stopAsked = false
    private var worker: Thread? = null
    private var reader: Thread? = null
    private var after: (() -> Unit)? = null

    private class Line(val snapshot: Int, val name: String?, var heard: Equalize.Heard)
    private class Measured(val slot: Int, val name: String, val doc: ByteArray, val lines: List<Line>, val why: Said?,
                           /** not played: what is asked for cannot be done to it */ val stays: Said? = null)
    private var measured: List<Measured> = emptyList()

    /** Whether this device can never measure: the screen is not offered. */
    val never get() = !model.state.value.demo && notHere() == R.string.measure_no_windows

    /** The session goes through another device or through the board: no sound passes there, only the editing. */
    val elsewhere get() = !model.state.value.demo && model.measure.away()
    internal var viaBoard: () -> Boolean = { model.onBoard }

    /** What keeps a measurement or a write from being made now; null: it can be. */
    fun barred(): Said? {
        val s = model.state.value
        if (!s.demo) {
            if (elsewhere) return Said(if (viaBoard()) R.string.eq_bridge else R.string.eq_elsewhere)
            notHere()?.let { return Said(it) }
        }
        return when {
            s.link != Link.Connected || s.target >= 0 -> Said(R.string.eq_no_unit)
            !s.runs.known -> Said(R.string.eq_unknown_firmware)
            model.measure.running || model.recorder.running -> Said(R.string.eq_other_at_work)
            s.working || s.restoring || UnitWork.running.value > 0 || s.pendingPreset >= 0 || s.unfinishedMove > 0 -> Said(R.string.eq_at_work)
            else -> null
        }
    }

    // ---- the instruments, kept on this device

    private fun folder() = File(if (model.state.value.demo) app.cacheDir else app.noBackupFilesDir, "equalize")
    private fun take(id: Int) = File(folder(), "take-$id.wav")

    private var openedInDemo: Boolean? = null

    /** What was chosen and the instruments, as kept on this device; what is damaged is as if never kept. */
    private fun remembered(): State {
        val p = app.kept(KEPT)
        val choice = Choice(safe = runCatching { p.getBoolean(SAFE, false) }.getOrDefault(false),
            outputs = runCatching { Outputs.valueOf(p.getString(OUTPUTS, null)!!) }.getOrDefault(Outputs.TOGETHER))
        val list = runCatching {
            val a = JSONArray(p.getString(INSTRUMENTS, "[]"))
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                val id = o.getInt("id")
                // a reading whose take is gone is no reading
                val strength = if (o.has("strength") && take(id).isFile) o.getDouble("strength") else null
                Instrument(id, o.getString("name").also { require(id > 0 && it.isNotBlank()) }, strength)
            } }.also { all -> require(all.map { it.id }.toSet().size == all.size) }
        }.getOrDefault(emptyList())
        return State(instruments = list, choice = choice)
    }

    /** The made-up unit's: two instruments never read. Nothing of the demonstration is kept. */
    private fun madeUp() = State(instruments = listOf(Instrument(1, app.getString(R.string.eq_demo_acoustic)), Instrument(2, app.getString(R.string.eq_demo_electric))))

    /** The screen is shown. */
    fun open() {
        // what was marked and measured on the made-up unit says nothing of a real one, and the other way round
        val demo = model.state.value.demo
        if (demo != openedInDemo && !running) { measured = emptyList(); openedInDemo = demo; _state.value = if (demo) madeUp() else remembered() }
        // a preset may have been saved over since it was read
        if (!running) { forget(); _state.value.choice.marks.keys.forEach(::look) }
    }

    private fun keep(list: List<Instrument>) {
        _state.update { it.copy(instruments = list) }
        if (model.state.value.demo) return
        val kept = JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).putOpt("strength", it.strength) })
        app.kept(KEPT).edit().putString(INSTRUMENTS, kept.toString()).apply()
    }

    private fun keepChoice() {
        if (model.state.value.demo) return
        val c = _state.value.choice
        app.kept(KEPT).edit().putString(OUTPUTS, c.outputs.name).putBoolean(SAFE, c.safe).apply()
    }

    fun add(name: String) {
        val named = name.trim().take(40)
        if (named.isEmpty()) return
        val list = _state.value.instruments
        val id = (list.maxOfOrNull { it.id } ?: 0) + 1
        take(id).delete()
        keep(list + Instrument(id, named))
        choiceMade()
    }

    fun rename(id: Int, name: String) {
        val named = name.trim().take(40)
        if (named.isNotEmpty()) keep(_state.value.instruments.map { if (it.id == id) it.copy(name = named) else it })
    }

    fun remove(id: Int) {
        if (running) return
        take(id).delete()
        keep(_state.value.instruments.filter { it.id != id })
        choiceMade()
    }

    /** Listens to the person playing for some seconds, from the first note: how strong this instrument is, and what is played for it. */
    @Synchronized fun read(id: Int) {
        if (running) return
        barred()?.let { return say(it) }
        stopAsked = false
        _state.update { it.copy(reading = Reading(id), said = null) }
        reader = thread(name = "hx-equalize-read") {
            var said: Said? = null
            try {
                val take = Take(SECONDS)
                reamp(id).listen { l, r ->
                    val more = take.add(l, r)
                    val waiting = take.phase == Take.Phase.WAITING; val left = Math.ceil(take.left).toInt()
                    _state.value.reading.let { if (it != null && (it.waiting != waiting || it.left != left)) _state.update { s -> s.copy(reading = Reading(id, waiting, left)) } }
                    more && !stopAsked && !take.clipped && take.waited < PATIENCE
                }
                if (!stopAsked) said = when {
                    take.clipped -> Said(R.string.own_clipped)
                    take.phase != Take.Phase.DONE -> Said(if (take.alive) R.string.own_nothing else R.string.own_dead)
                    take.fault() == Take.Fault.QUIET -> Said(R.string.own_quiet)
                    take.fault() == Take.Fault.GAPS -> Said(R.string.own_gaps)
                    else -> {
                        val audio = take.audio()
                        val x = audio.mono()
                        val bytes = ByteBuffer.allocate(x.size * 4).order(ByteOrder.LITTLE_ENDIAN); x.forEach { bytes.putFloat(it) }
                        folder().mkdirs(); take(id).writeBytes(Wav.file(bytes.array()))
                        keep(_state.value.instruments.map { if (it.id == id) it.copy(strength = Profile.loudness(audio)) else it })
                        null
                    }
                }
            } catch (e: Reamp.Failed) { if (e.problem != Reamp.Problem.STOPPED) said = Said(words(e.problem))
            } catch (e: Exception) { warn("equalize: reading: $e"); said = Said(R.string.own_failed)
            } finally { _state.update { it.copy(reading = null, said = said ?: it.said) } }
        }
    }

    private fun reamp(instrument: Int = 0): Reamp {
        val unit = model.demoUnit
        // the made-up unit's instruments are not all as strong
        if (model.state.value.demo && unit != null) return unit.levelled { DrySignal.make().also { x -> val g = 1f - 0.25f * (instrument % 3); for (i in x.indices) x[i] *= g } }
        return device() ?: throw Reamp.Failed(Reamp.Problem.NO_DEVICE)
    }

    // ---- what the list says of each preset, read where it is stored: nothing is loaded, nothing sounds

    private val toRead = LinkedHashSet<Int>()
    private var listReader: Thread? = null
    /** raised when what was read is let go: an answer of before is not taken */
    private var reads = 0

    private fun keeps(model_: Int) = model.catalog[model_].let { Equalize.keepsSides(it?.category, it?.symbol) }
    private fun way(p: Preset) = Way(Equalize.apart(p, ::keeps).why)

    /** The line of [slot] is in sight: what its preset lets be done, read when its turn comes. */
    fun look(slot: Int) = synchronized(toRead) {
        if (running || slot in _state.value.ways) return@synchronized
        toRead.add(slot)
        if (listReader == null) listReader = thread(name = "hx-equalize-list") {
            while (true) {
                val (next, turn) = synchronized(toRead) {
                    val n = toRead.firstOrNull()
                    // a measurement has the unit to itself
                    if (n == null || running) { toRead.clear(); listReader = null; return@thread }
                    n to reads
                }
                val read = stored(next)
                synchronized(toRead) {
                    toRead.remove(next)
                    if (read != null && turn == reads) _state.update { it.copy(ways = it.ways + (next to way(read))) }
                }
            }
        }
    }

    private fun stored(slot: Int): Preset? = runCatching { model.onSession(false, 20_000) { s -> s.stored(slot) }?.let(Preset::decode) }.onFailure { warn("equalize: preset $slot: $it") }.getOrNull()

    private fun forget() = synchronized(toRead) { reads++; toRead.clear(); _state.update { it.copy(ways = emptyMap()) } }

    // ---- what the person chooses

    private fun say(said: Said) = _state.update { it.copy(said = said) }

    private fun choose(change: (Choice) -> Choice) {
        if (_state.value.busy) return
        _state.update { it.copy(choice = change(it.choice)) }
        choiceMade()
    }

    /** What was measured stands: the results are worked out again by what is chosen now. */
    private fun choiceMade() = _state.update { if (it.phase == Phase.RESULTS) it.copy(results = results(it)) else it }

    fun mark(slot: Int, on: Boolean) {
        choose { c -> c.copy(marks = if (on) c.marks + (slot to (c.marks[slot] ?: Mark())) else c.marks - slot, reference = c.reference?.takeIf { on || it != slot }) }
        if (on) thread(name = "hx-equalize-snapshots") {
            val p = stored(slot)
            _state.update { it.copy(ways = if (p == null) it.ways - slot else it.ways + (slot to way(p))) }
            if (p == null) return@thread
            val lines = Equalize.lines(p)
            // read again at each mark: the preset may have been given snapshots, or lost them, since
            if (lines.size < 2) { _state.update { it.copy(snapshots = it.snapshots - slot) }; return@thread }
            val named = lines.map { it to p.snapshots[it].name }
            _state.update { it.copy(snapshots = it.snapshots + (slot to named)) }
            // one its owner named a solo starts as one
            val solos = named.filter { it.second.contains("solo", ignoreCase = true) }.associate { it.first to Equalize.SOLO_DB }
            if (solos.isNotEmpty()) choose { c -> c.marks[slot]?.let { m -> if (m.solos.isNotEmpty()) c else c.copy(marks = c.marks + (slot to m.copy(solos = solos))) } ?: c }
        }
    }

    fun instrument(slot: Int, id: Int) = choose { c -> c.marks[slot]?.let { c.copy(marks = c.marks + (slot to it.copy(instrument = id))) } ?: c }
    /** [db] 0: the snapshot is as loud as the rest */
    fun solo(slot: Int, snapshot: Int, db: Int) = choose { c -> c.marks[slot]?.let { m -> c.copy(marks = c.marks + (slot to m.copy(solos = if (db <= 0) m.solos - snapshot else m.solos + (snapshot to db.coerceAtMost(Equalize.MOST_SOLO))))) } ?: c }
    fun reference(slot: Int) { choose { it.copy(reference = slot, safe = false) }; keepChoice() }
    fun safe(on: Boolean) { choose { it.copy(safe = on) }; keepChoice() }
    fun outputs(which: Outputs) { choose { it.copy(outputs = which) }; keepChoice() }

    /** The preset the others follow: the one chosen, else the first marked. */
    fun referenceSlot(c: Choice = _state.value.choice): Int? = c.reference ?: c.marks.keys.minOrNull()

    // ---- the unit

    private class Oops(val why: Said) : Exception("${why.id}")

    /** [work] on the session's thread, and the screens as the unit is after it. */
    private fun <T> unit(ms: Long = 30_000, work: (Session) -> T): T = model.onSession(true, ms) { s -> try { work(s) } finally { runCatching { model.seen(s) } } }

    private fun still() { if (stopAsked) throw Reamp.Failed(Reamp.Problem.STOPPED) }

    fun stop() { stopAsked = true }

    fun close() {
        stop()
        reader?.join(5000)
        worker?.join(10_000)
        if (_state.value.phase == Phase.LISTENING) { back(); worker?.join(5000) }
    }

    /** Begins [work] on a thread of its own, after asking about edits not saved where [discard] is not yet said. */
    private fun begin(phase: Phase, discard: Boolean, again: () -> Unit, work: (original: Int, snapshot: Int) -> Unit) {
        stopAsked = false
        val before = _state.value.phase
        _state.update { it.copy(phase = phase, said = null, done = 0, of = 0, now = "", asking = false) }
        worker = thread(name = "hx-equalize") {
            var held = false
            UnitWork.begin(app)
            val said = model.takeSaid()
            try {
                val open = unit { s ->
                    if (!discard && model.state.value.modified && !model.onlyRecalled(s)) return@unit null
                    if (discard && model.state.value.modified) model.keepOpenEdits(s)
                    s.current().preset to (s.currentRaw()[92]?.long?.toInt() ?: 0)
                }
                if (open == null) { after = again; _state.update { it.copy(phase = before, asking = true) } }
                else { model.holdSteps(); held = true; work(open.first, open.second) }
            } catch (e: Exception) {
                failed(before, e)
            } finally {
                if (held) model.releaseSteps(record = false)
                model.giveBack(said)
                UnitWork.end()
                // whatever happened, the screen is left in a phase that has a way out
                _state.update { if (it.phase == phase && phase != Phase.LISTENING) it.copy(phase = before) else it }
            }
        }
    }

    private fun failed(back: Phase, e: Exception) {
        warn("equalize: $e")
        val why = why(e)
        _state.update { it.copy(phase = back, said = why) }
    }

    private fun why(e: Exception): Said = when (e) {
        is Oops -> e.why
        is Reamp.Failed -> Said(words(e.problem))
        is HxViewModel.NoSession, is HxViewModel.Elsewhere -> Said(R.string.measure_lost)
        is RefusedException -> Said(R.string.eq_refused, Why.of(app, e, true))
        is ProtocolException -> if (e.limit == ProtocolException.Limit.SILENT || e.limit == ProtocolException.Limit.GONE) Said(R.string.measure_lost) else Said(R.string.eq_failed, Why.of(app, e, true))
        else -> { ErrorReports.background(e); Said(R.string.eq_failed, e.message.orEmpty()) }
    }

    private fun words(p: Reamp.Problem) = when (p) {
        Reamp.Problem.NO_DEVICE -> R.string.measure_no_device
        Reamp.Problem.BUSY_OR_DENIED -> R.string.measure_denied
        Reamp.Problem.FORMAT -> R.string.measure_format
        Reamp.Problem.RATE -> R.string.measure_rate
        Reamp.Problem.SILENT -> R.string.measure_silent
        Reamp.Problem.MUTED -> R.string.measure_muted
        Reamp.Problem.CLIPPED -> R.string.measure_clipped
        Reamp.Problem.LOST -> R.string.measure_lost
        Reamp.Problem.USB -> R.string.measure_usb_failed
        Reamp.Problem.STOPPED -> R.string.eq_stopped
    }

    /** The answer to the question about edits not saved: saved (true), dropped with a copy kept (false), or nothing done (null). */
    fun answer(save: Boolean?) {
        val then = after
        after = null
        _state.update { it.copy(asking = false) }
        if (save == null || then == null) return
        if (save) { val st = model.state.value; model.save(st.preset, st.name); then() }
        else { discard = true; try { then() } finally { discard = false } }
    }
    private var discard = false

    /** The preset that was open, loaded again: the edit buffer used for a measurement or to listen is gone with it. */
    private fun giveBack(original: Int, snapshot: Int) {
        try {
            unit { s ->
                s.select(original)
                val p = s.preset()
                if (snapshot != p.snapshot && snapshot in p.snapshots.indices && s.banks?.other != true) s.recallSnapshot(snapshot)
            }
            model.measure.owed.clear()
        } catch (e: Exception) {
            // still owed: put back when the unit is there again (Measure.recover)
            warn("equalize: could not load the open preset again: $e")
            throw Oops(Said(R.string.measure_owed))
        }
    }

    // ---- measuring

    @Synchronized fun measure() {
        if (running || _state.value.count == 0) return
        barred()?.let { return say(it) }
        begin(Phase.MEASURING, discard, ::measure) { original, snapshot ->
            val choice = _state.value.choice
            val slots = (choice.marks.keys + listOfNotNull(if (choice.safe) null else referenceSlot(choice))).sorted()
            val out = measure(slots, original, snapshot)
            measured = out
            _state.update { it.copy(phase = Phase.RESULTS, results = results(it.copy(choice = it.choice)), now = "") }
        }
    }

    /** What each of [slots] gives, one by one; the open preset is loaded again however it ends. */
    private fun measure(slots: List<Int>, original: Int, snapshot: Int): List<Measured> {
        val names = model.state.value.names
        val docs = slots.associateWith { slot -> still(); unit { s -> s.stored(slot) } }
        val presets = docs.mapValues { (_, d) -> d?.let { runCatching { Preset.decode(it) }.getOrNull() } }
        // by what was just read, not by what the list had said
        synchronized(toRead) { reads++; _state.update { it.copy(ways = it.ways + presets.mapNotNull { (slot, p) -> p?.let { q -> slot to way(q) } }) } }
        val choice = _state.value.choice
        val reference = if (choice.safe) null else referenceSlot(choice)
        // one that would stay as it is is not played, unless the others are to follow it
        fun left(slot: Int) = _state.value.stays(slot) && slot != reference
        _state.update { it.copy(of = presets.entries.sumOf { (slot, p) -> if (p == null || left(slot)) 0 else Equalize.lines(p).size }) }
        val signals = signals()
        val out = ArrayList<Measured>()
        var heardAnything = false
        var changed = false
        var failure: Exception? = null
        try {
            for (slot in slots) {
                still()
                val name = names.getOrElse(slot) { "" }
                val doc = docs[slot]; val stored = presets[slot]
                if (doc == null || stored == null) { out += Measured(slot, name, ByteArray(0), emptyList(), Said(R.string.eq_unreadable, label(slot, name))); continue }
                if (left(slot)) { out += Measured(slot, name, doc, emptyList(), null, Said(R.string.eq_stays_joined)); continue }
                val signal = signals.of[instrumentOf(choice.marks[slot])] ?: signals.of.values.first()
                changed = true
                var why: Said? = null
                val taken = unit(60_000) { s ->
                    s.select(slot)
                    val p = s.preset()
                    when {
                        stored.blocks.isNotEmpty() && p.blocks.isEmpty() -> why = Said(R.string.eq_opens_empty, label(slot, name))
                        s.banks?.other == true -> why = Said(R.string.eq_later_snapshot, label(slot, name))
                        p.inputSource != USB -> {
                            // noted first: an app killed now puts it back when it next finds this preset (Measure.recover)
                            model.measure.owed.write(MeasureOwed.Note(slot, s.current().name, p.snapshot, p.inputSource))
                            s.write(p.withInputSource(USB))
                            if (s.preset().inputSource != USB) why = Said(R.string.eq_no_usb_input, label(slot, name))
                        }
                    }
                    why == null
                }
                if (!taken) { out += Measured(slot, name, doc, emptyList(), why); continue }
                val lines = ArrayList<Line>()
                var playing = stored.snapshot
                for (n in Equalize.lines(stored)) {
                    still()
                    val snapName = if (Equalize.lines(stored).size > 1) stored.snapshots[n].name else null
                    _state.update { it.copy(now = label(slot, name) + (snapName?.let { s -> " · $s" } ?: "")) }
                    if (n != playing) { unit { s -> s.recallSnapshot(n) }; playing = n }
                    var audio = play(signal)
                    var down = 0.0
                    if (audio.channels.any { c -> c.any { abs(it) >= FULL } }) {
                        // past full scale its loudness cannot be told: heard again with the output turned down, and counted back
                        val level = unit { s -> (s.preset().endValues(Equalize.OUTPUT.cell).getOrNull(Equalize.OUTPUT.index) as? Mp.F32)?.value }
                        if (level != null) {
                            unit { s -> s.setValue(Equalize.OUTPUT.cell, Equalize.OUTPUT.index, Mp.F32(maxOf(OUT_MIN, level - DOWN))) }
                            down = (level - maxOf(OUT_MIN, level - DOWN)).toDouble()
                            audio = play(signal)
                            unit { s -> s.setValue(Equalize.OUTPUT.cell, Equalize.OUTPUT.index, Mp.F32(level)) }
                        }
                        if (audio.channels.any { c -> c.any { abs(it) >= FULL } }) why = Said(R.string.eq_distorts, label(slot, name))
                    }
                    val silent = audio.channels.all { c -> c.all { it == 0f } }
                    // nothing at all, not even noise, before anything was heard: the system does not let HXpad listen
                    if (silent && !heardAnything) throw Reamp.Failed(Reamp.Problem.MUTED)
                    if (!silent) heardAnything = true
                    val heard = Equalize.Heard.of(audio, signals.louder + down)
                    lines += Line(n, snapName, heard)
                    _state.update { it.copy(done = it.done + 1) }
                }
                if (lines.all { it.heard.both.silent }) why = Said(R.string.eq_silent, label(slot, name))
                out += Measured(slot, name, doc, lines, why)
            }
        } catch (e: Exception) { failure = e }
        if (changed) giveBack(original, snapshot)
        failure?.let { throw it }
        return out
    }

    private fun play(signal: FloatArray): Audio {
        still()
        Thread.sleep(settleMs)
        val heard = reamp().reamp(signal, TAIL) { stopAsked }
        still()
        return heard
    }

    /** The instrument of a mark: its own, else the first; 0 with none registered. */
    private fun instrumentOf(mark: Mark?): Int = _state.value.instruments.let { all -> all.firstOrNull { it.id == mark?.instrument }?.id ?: all.firstOrNull()?.id ?: 0 }

    private fun signals(): Equalize.Signals {
        val takes = _state.value.instruments.associate { i -> i.id to take(i.id).takeIf { it.isFile && i.strength != null }?.let { runCatching { Audio.wav(it.readBytes()).mono() }.getOrNull() } }
        return Equalize.signals(takes.ifEmpty { mapOf(0 to null) }, DrySignal.make())
    }

    private fun label(slot: Int, name: String) = "%03d %s".format(slot, name).trim()

    // ---- what comes of it

    private fun range(level: Equalize.Level) = if (level == Equalize.OUTPUT) OUT_MIN to OUT_MAX else PATH_MIN to PATH_MAX

    private fun results(st: State): Results {
        val choice = st.choice
        val notes = ArrayList<Said>()
        val usable = measured.filter { it.lines.isNotEmpty() && it.why == null }
        measured.mapNotNull { it.why }.let(notes::addAll)
        fun boost(slot: Int, snapshot: Int) = choice.marks[slot]?.solos?.get(snapshot) ?: 0

        /** the one output that is matched, 0 the left and 1 the right; null: both */
        val one = when (choice.outputs) { Outputs.LEFT -> 0; Outputs.RIGHT -> 1; else -> null }
        val letter = if (one == 1) "R" else "L"
        fun side(h: Equalize.Heard) = if (one == 1) h.right else h.left
        val ways = usable.associate { m -> m.slot to if (choice.outputs == Outputs.TOGETHER) null else Equalize.apart(Preset.decode(m.doc), ::keeps) }

        val reference = if (choice.safe) null else referenceSlot(choice)
        val of = usable.firstOrNull { it.slot == reference }
        // the first line that is no solo; a solo's own boost is taken off if all are
        val followed = of?.let { m -> m.lines.firstOrNull { boost(m.slot, it.snapshot) == 0 } ?: m.lines.first() }
        // one that does not sound on the output asked for gives nothing to follow there
        val follows = followed != null && !(one != null && side(followed.heard).silent)
        val goal = if (follows) Equalize.goal(followed!!.heard).let { g -> boost(of!!.slot, followed.snapshot).let { b -> Equalize.Goal(g.left - b, g.right - b, g.both - b) } }
            // with one output asked for, a preset that will not be changed takes no headroom from the others
            else Equalize.safe(usable.filter { it.slot in choice.marks && (choice.outputs == Outputs.TOGETHER || ways[it.slot]?.apart == true) }.flatMap { m -> m.lines.map { it.heard to boost(m.slot, it.snapshot) } })
        if (!choice.safe && followed == null) notes += Said(R.string.eq_no_reference)
        else if (!choice.safe && !follows) notes += Said(R.string.eq_reference_silent, letter)

        val rows = ArrayList<Row>()
        val plans = ArrayList<Plan>()
        for (m in usable) {
            val marked = m.slot in choice.marks
            val label = label(m.slot, m.name)
            val p = Preset.decode(m.doc)
            val way = ways[m.slot]
            val apart = way?.takeIf { it.apart }
            // why the output asked for cannot be changed alone here: it is then left, never moved with the other
            var cannot: Said? = null
            if (choice.outputs != Outputs.TOGETHER) cannot = when {
                apart == null -> Said(R.string.eq_stays_joined)
                one != null && m.lines.all { side(it.heard).silent } -> Said(R.string.eq_side_silent, label, letter)
                else -> null
            }
            val levels = when {
                choice.outputs == Outputs.TOGETHER -> listOf(Equalize.OUTPUT)
                cannot != null -> emptyList()
                one != null -> listOf(if (one == 0) apart!!.left!! else apart!!.right!!)
                else -> listOf(apart!!.left!!, apart.right!!)
            }
            val held = levels.firstNotNullOfOrNull { Equalize.held(p, it) }
            var left: Said? = null
            var mine = ArrayList<Row>()
            val values = levels.associateWith { LinkedHashMap<Int, Float>() }
            var distorts = false
            for (line in m.lines) {
                val h = line.heard
                val b = boost(m.slot, line.snapshot)
                val isReference = follows && m.slot == of!!.slot && line === followed
                fun cell(side: Equalize.Side, to: Double, boost: Int, level: Equalize.Level): Cell? {
                    if (side.silent) return null
                    if (side.peak > 0) distorts = true
                    val now = Equalize.level(p, level, line.snapshot) ?: return null
                    val (min, max) = range(level)
                    val change = if (isReference) Equalize.Change(0.0, 0.0) else Equalize.change(side, to, boost, now, min, max)
                    values.getValue(level)[line.snapshot] = (now + change.db).toFloat()
                    return Cell(side.loudness, side.loudness + change.db, change)
                }
                fun stays(side: Equalize.Side) = if (side.silent) null else Cell(side.loudness, side.loudness, Equalize.Change(0.0, 0.0), stays = true)
                val instrument = instrumentOf(choice.marks[m.slot])
                val row = if (one != null) {
                    // a solo rises on the output asked for
                    val l = if (one == 0 && cannot == null) cell(h.left, goal.left, b, levels[0]) else stays(h.left)
                    val r = if (one == 1 && cannot == null) cell(h.right, goal.right, b, levels[0]) else stays(h.right)
                    Row(m.slot, m.name, line.snapshot, line.name, instrument, b, isReference, false, l, r,
                        goal.left + if (one == 0) b else 0, goal.right + if (one == 1) b else 0)
                } else if (choice.outputs == Outputs.EACH) {
                    // each side to its own, and a solo on the left one alone
                    Row(m.slot, m.name, line.snapshot, line.name, instrument, b, isReference, false,
                        if (cannot == null) cell(h.left, goal.left, b, levels[0]) else stays(h.left), if (cannot == null) cell(h.right, goal.right, 0, levels[1]) else stays(h.right), goal.left + b, goal.right)
                } else {
                    // one level for both outputs: by both together, and by the higher of the two peaks
                    val both = h.both.copy(peak = maxOf(h.left.peak, h.right.peak))
                    Row(m.slot, m.name, line.snapshot, line.name, instrument, b, isReference, true,
                        cell(both, goal.both, b, Equalize.OUTPUT), null, goal.both + b, goal.both + b)
                }
                mine.add(row)
            }
            // already as loud as what it follows, as far as a measurement tells: not written
            if (!distorts && mine.none { it.boost > 0 } && mine.all { r -> listOfNotNull(r.left, r.right).all { abs(it.change.wanted) <= Equalize.TOLERANCE } }) {
                fun equal(c: Cell) = c.copy(then = c.now, change = Equalize.Change(0.0, c.change.wanted))
                mine = ArrayList(mine.map { it.copy(left = it.left?.let(::equal), right = it.right?.let(::equal)) })
            }
            // the reference only lends its volume, unless it was marked
            if (!marked) { rows += mine.map { it.copy(left = it.left?.let { c -> c.copy(then = c.now, change = Equalize.Change(0.0, 0.0)) }, right = it.right?.let { c -> c.copy(then = c.now, change = Equalize.Change(0.0, 0.0)) }) }; continue }
            cannot?.let { why -> notes += why; mine[0] = mine[0].copy(alone = why) }
            val wanted = mine.any { it.changes }
            if (held != null && wanted) left = Said(when (held) { 1, 2 -> R.string.eq_held_pedal; 8 -> R.string.eq_held_midi; in 3..7 -> R.string.eq_held_switch; else -> R.string.eq_held }, label)
            val given = values.filterValues { it.isNotEmpty() }
            val needsSnapshots = given.any { (level, v) -> !Equalize.oneValue(p, level, v) }
            if (left == null && wanted && needsSnapshots && p.hasMoreSnapshots) left = Said(R.string.eq_more_snapshots, label)
            if (left == null && wanted) try {
                given.entries.fold(p) { q, (level, v) -> val (min, max) = range(level); Equalize.with(q, level, v, min, max) }
                plans += Plan(m.slot, m.name, m.doc, given)
            } catch (e: ProtocolException) { left = Said(R.string.eq_no_room, label) }
            left?.let { why ->
                notes += why
                mine = ArrayList(mine.mapIndexed { n, r -> r.copy(left = r.left?.let { c -> c.copy(then = c.now, change = Equalize.Change(0.0, c.change.wanted), stays = true) }, right = r.right?.let { c -> c.copy(then = c.now, change = Equalize.Change(0.0, c.change.wanted), stays = true) }, alone = if (n == 0) why else null) })
            }
            // a volume of its own block under the pedal was measured where the pedal stood
            if (p.controllers.any { c -> !c.bypass && c.source in 1..2 && c.cell !in listOf(0, 9) && p.blocks.any { it.cell == c.cell && model.catalog[it.model]?.category == "volume" } }) notes += Said(R.string.eq_pedal_volume, label)
            rows += mine
        }
        for (m in measured) m.stays?.takeIf { choice.outputs != Outputs.TOGETHER }?.let { why ->
            notes += why
            rows += Row(m.slot, m.name, 0, null, instrumentOf(choice.marks[m.slot]), 0, false, false, null, null, goal.left, goal.right, why)
        }
        return Results(rows.sortedBy { it.slot }, notes.distinct(), plans, choice.outputs != Outputs.TOGETHER)
    }

    /** Back to the three steps; what was measured is let go. */
    fun cancel() {
        if (_state.value.busy) return
        if (_state.value.phase == Phase.LISTENING) back()
        worker?.join(10_000)
        measured = emptyList()
        _state.update { it.copy(phase = Phase.SETUP, results = Results(), said = null, heard = -1) }
    }

    // ---- hearing one before writing

    /** The preset of that line with its change, in the edit buffer only, to be played by the person. */
    @Synchronized fun listen(row: Int) {
        val st = _state.value
        if (st.phase != Phase.RESULTS) return
        val line = st.results.rows.getOrNull(row) ?: return
        val plan = st.results.plans.firstOrNull { it.slot == line.slot } ?: return
        barred()?.let { return say(it) }
        begin(Phase.LISTENING, discard, { listen(row) }) { original, snapshot ->
            listenedFrom = original to snapshot
            try {
                unit(60_000) { s ->
                    s.select(line.slot)
                    var p = s.preset()
                    if (line.snapshot != p.snapshot) { s.recallSnapshot(line.snapshot); p = s.preset() }
                    val turned = plan.values.mapNotNull { (level, v) ->
                        val to = v[line.snapshot] ?: return@mapNotNull null
                        val from = (p.pathValues(level.cell).getOrNull(level.index) as? Mp.F32)?.value ?: return@mapNotNull null
                        MeasureOwed.Turned(level.cell, if (level.cell == Preset.MERGE) HxViewModel.MERGE else HxViewModel.OUT, false, level.index, from.toDouble(), to.toDouble(), false)
                    }
                    model.measure.owed.write(MeasureOwed.Note(line.slot, s.current().name, line.snapshot, null, turned))
                    turned.forEach { s.setValue(it.cell, it.index, Mp.F32(it.to.toFloat())) }
                }
                _state.update { it.copy(heard = row) }
            } catch (e: Exception) { runCatching { giveBack(original, snapshot) }; throw e }
        }
    }
    private var listenedFrom = 0 to 0

    @Synchronized fun back() {
        if (_state.value.phase != Phase.LISTENING) return
        val (original, snapshot) = listenedFrom
        worker?.join(30_000)
        worker = thread(name = "hx-equalize") {
            UnitWork.begin(app)
            var said: Said? = null
            try {
                // the slot it heard first, so that nothing of the change stays in the edit buffer whatever was open before
                giveBack(original, snapshot)
            } catch (e: Exception) { said = why(e) }
            finally { UnitWork.end(); _state.update { it.copy(phase = Phase.RESULTS, heard = -1, said = said) } }
        }
    }

    // ---- writing

    @Synchronized fun write() {
        val st = _state.value
        if (st.phase != Phase.RESULTS || st.results.plans.isEmpty()) return
        barred()?.let { return say(it) }
        val plans = st.results.plans
        begin(Phase.WRITING, discard, ::write) { original, snapshot ->
            _state.update { it.copy(of = plans.size) }
            val written = ArrayList<Int>()
            var failure: Said? = null
            try {
                model.kept.beginGroup(VOLUMES)
                // every copy first: with one that cannot be made, nothing is written
                for (plan in plans) {
                    still()
                    unit { s ->
                        val there = s.stored(plan.slot)
                        if (there == null || !there.contentEquals(plan.doc)) throw Oops(Said(R.string.eq_changed_since, label(plan.slot, plan.name)))
                        model.kept.write(Kept.PRESET, plan.slot, plan.name, "hxp", there)
                    }
                }
                for (plan in plans) {
                    still()
                    _state.update { it.copy(now = label(plan.slot, plan.name)) }
                    write(plan)
                    written += plan.slot
                    _state.update { it.copy(done = written.size) }
                }
            } catch (e: Exception) {
                warn("equalize: writing: $e")
                failure = why(e)
            } finally { model.kept.group = null }
            runCatching { giveBack(original, snapshot) }.onFailure { if (failure == null) failure = why(it as Exception) }
            fun said(list: List<Plan>) = list.joinToString { "%03d".format(it.slot) }.ifEmpty { "–" }
            val outcome = failure
            _state.update { it.copy(phase = Phase.WRITTEN, now = "", done = written.size, said = if (outcome == null) Said(R.string.eq_written, written.size)
                else Said(R.string.eq_write_stopped, app.getString(outcome.id, *outcome.args.toTypedArray()), said(plans.filter { p -> p.slot in written }), said(plans.filter { p -> p.slot !in written }))) }
        }
    }

    /** One preset: loaded, its volume changed, saved over itself and read back. */
    private fun write(plan: Plan) = unit(90_000) { s ->
        s.select(plan.slot)
        val p = s.preset()
        val label = label(plan.slot, plan.name)
        val one = plan.values.all { (level, v) -> Equalize.oneValue(p, level, v) }
        if (one) plan.values.forEach { (level, v) -> s.setValue(level.cell, level.index, Mp.F32(v[p.snapshot] ?: v.values.first())) }
        else s.write(plan.values.entries.fold(p) { q, (level, v) -> val (min, max) = range(level); Equalize.with(q, level, v, min, max) })
        val buffer = s.preset()
        fun holds(q: Preset) = plan.values.all { (level, v) -> v.all { (n, x) -> Equalize.level(q, level, n)?.let { abs(it - x) < Equalize.NOTHING } == true } }
        if (!holds(buffer) || buffer.inputSource != p.inputSource) throw Oops(Said(R.string.eq_not_taken, label))
        s.save(plan.slot, s.current().name, from = plan.slot)
        val saved = s.stored(plan.slot)?.let(Preset::decode)
        if (saved == null || !holds(saved) || saved.inputSource != p.inputSource || !s.holds(plan.slot, buffer)) throw Oops(Said(R.string.eq_not_saved, label))
    }

    /** What was written, measured again: whether it came out as meant, within [Equalize.TOLERANCE]. */
    @Synchronized fun check() {
        val st = _state.value
        if (st.phase != Phase.WRITTEN) return
        barred()?.let { return say(it) }
        begin(Phase.CHECKING, discard, ::check) { original, snapshot ->
            val expected = st.results.rows.filter { r -> st.results.plans.any { it.slot == r.slot } }
            val again = measure(expected.map { it.slot }.distinct().sorted(), original, snapshot)
            val off = expected.filter { r ->
                val heard = again.firstOrNull { it.slot == r.slot }?.lines?.firstOrNull { it.snapshot == r.snapshot }?.heard ?: return@filter true
                fun far(cell: Cell?, side: Equalize.Side) = cell != null && !(abs(side.loudness - cell.then) <= Equalize.TOLERANCE)
                if (r.joined) far(r.left, heard.both) else far(r.left, heard.left) || far(r.right, heard.right)
            }
            _state.update { it.copy(phase = Phase.WRITTEN, now = "", said = if (off.isEmpty()) Said(R.string.eq_check_good) else Said(R.string.eq_check_off, off.joinToString { r -> "%03d".format(r.slot) + (r.snapshotName?.let { " $it" } ?: "") })) }
        }
    }

    companion object {
        const val SECONDS = 6.0
        private const val PATIENCE = 60.0
        private const val USB = 6
        private const val TAIL = 1.0
        private const val FULL = 0.999f
        private const val DOWN = 18f
        /** the knobs' ends, as the catalog has them: the output block's level and the mixer's */
        const val OUT_MIN = -120f
        const val OUT_MAX = 20f
        const val PATH_MIN = -60f
        const val PATH_MAX = 12f
        /** the mark of a group of copies made here ([Kept.beginGroup]) */
        const val VOLUMES = "v"
        /** the name what is chosen and the instruments are kept under on this device */
        private const val KEPT = "equalize"
        private const val OUTPUTS = "outputs"
        private const val SAFE = "safe"
        private const val INSTRUMENTS = "instruments"
    }
}
