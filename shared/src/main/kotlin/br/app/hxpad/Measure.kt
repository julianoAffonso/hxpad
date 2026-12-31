package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.Comparison
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Profile
import br.app.hxpad.core.Reamp
import br.app.hxpad.core.Tune
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.warn
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * The open preset heard over USB and set beside a recording the person named; with knobs named, a search refines them.
 *
 * An assistant starts it (AssistantMeasure.kt), after saying in the conversation that sound comes out; the app's screen shows it
 * and stops it at a touch. While it runs the input block takes
 * USB 5/6, and it is put back on every way out, an app killed in the middle at its next start ([recover]). The tries are no
 * undo steps; what stays changed at the end is one. Nothing is ever saved. The recordings are held in memory while this runs and go nowhere: the assistant gets numbers in words.
 */
internal class Measure(private val model: HxViewModel) {
    /** a knob as an assistant names it; [min] and [max] in the units the screen writes */
    class Wanted(val block: String, val cab: Boolean, val name: String, val min: Double?, val max: Double?)

    enum class Phase(val word: String) { IDLE("idle"), RUNNING("measuring"), DONE("done"), STOPPED("stopped"), FAILED("failed") }

    data class State(
        val phase: Phase = Phase.IDLE,
        val by: String = "",
        val preset: Int = 0,
        val refine: Boolean = false,
        /** the knobs to be turned, as the screen writes them */
        val knobs: List<String> = emptyList(),
        val tries: Int = 0,
        val of: Int = 0,
        /** the files the person named */
        val reference: String = "",
        val di: String = "",
        /** about how long one try takes: the signal, the tail and the unit taking the values */
        val trySeconds: Int = 8,
        /** what is wrong with a file just chosen, or why it failed: a text of the app's */
        val said: Int = 0,
        /** what a knob left the preset with that the person has to see to */
        val left: Int = 0,
        /** whether knobs ended elsewhere than they began */
        val changed: Boolean = false,
        /** the score at the start and at the end */
        val before: Double? = null, val after: Double? = null,
        /** the dialog was closed; [status] still tells it */
        val seen: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val running get() = _state.value.phase == Phase.RUNNING

    private val app get() = model.getApplication<Application>()
    /** what is changed on the unit and not yet back, for an app that is killed meanwhile */
    internal val owed by lazy { MeasureOwed(File(app.noBackupFilesDir, "measure-owed.json")) }
    /** the unit's sound, made up by a test */
    internal var device: () -> Reamp? = { reampOf(app) }
    /** why this device does not measure at all; a test says it does */
    internal var notHere: () -> Int? = { noReamp(app) }
    /** the unit is one that another device holds; a test says so */
    internal var away: () -> Boolean = { model.bridge != null }
    /** how long the unit is given to take a value before it is heard */
    internal var settleMs = 300L

    private var wanted: List<Wanted> = emptyList()
    /** how many were started: a newer one takes over from what an older one still owes */
    @Volatile private var begun = 0
    private var result: JSONObject? = null
    private var problem = ""
    @Volatile private var stopAsked = false
    private var worker: Thread? = null
    /** how many wait for the unit, to put back what it was lost with: another would take the input as it was left for the preset's own */
    private val owing = java.util.concurrent.atomic.AtomicInteger()

    /** What is said of the sound of a unit that another device holds. */
    internal val ELSEWHERE = "The HX Stomp is plugged into another device, and its sound is only there: plug it into this device to measure or to record. Everything else works from here."

    /** What of this app keeps a measurement from being made at all, in words; null: it can be. */
    fun barred(): String? {
        val s = model.state.value
        return when {
            s.demo -> "This is HXpad's demonstration: there is no HX Stomp and nothing makes sound, so there is nothing to measure."
            // its sound goes by the USB of the device that has it: one plugged in here would be another unit, played on by mistake
            away() -> ELSEWHERE
            model.equalizer.running -> "HXpad is matching the presets' volumes: wait for it to end."
            model.recorder.running -> "HXpad is recording the person's playing: own_playing_status."
            notHere() != null -> "Measuring is not offered here: " + app.getString(notHere()!!)
            s.link != Link.Connected || s.target >= 0 -> "HXpad has no HX Stomp ready right now."
            !s.runs.known -> "This unit runs a firmware HXpad does not know, so nothing on it is changed."
            s.working || s.restoring || UnitWork.running.value > 0 || s.pendingPreset >= 0 || s.unfinishedMove > 0 -> "HXpad is at work on the unit, or asking the person something."
            s.otherBank -> "Snapshot 4 or higher is playing: choose one of 1 to 3 first."
            owing.get() > 0 -> "HXpad is still putting back what the last measurement changed on the unit: try again in a few seconds."
            else -> null
        }
    }

    /** Hears the open preset beside [reference], named [name]; with [own] the person's own dry take plays in the place of the made one. What cannot be is said at once. */
    @Synchronized fun begin(by: String, preset: Int, refine: Boolean, knobs: List<Wanted>, tries: Int, name: String, reference: Audio, ownName: String = "", own: Audio? = null, only: br.app.hxpad.core.Wanted? = null) {
        if (running) throw Refused("A measurement is already running: measure_status, or measure_stop first.")
        barred()?.let { throw Refused(it) }
        val s = model.state.value
        if (preset != s.preset) throw Refused("Nothing was done: the open preset is now %03d \"%s\". Call get_preset and look again.".format(s.preset, s.name))
        val found = resolve(knobs)
        fits(reference, "The recording"); own?.let { fits(it, "The dry take") }
        // a made-up signal has notes of its own, and they lead the knobs further off than leaving them alone (measured on real playing)
        if (refine && own == null) throw Refused("Nothing was started: turning knobs by measurement needs the person's own playing, for other notes than the reference's lead them the wrong way. " +
            "It is their choice: offer record_own_playing once (see list_own_playing first). Without it, set the knobs yourself from what you know of the gear and the song and what read_reference said, " +
            "ask the person to listen, and use mode check if a comparison helps.")
        val dry = own?.let(::take)
        wanted = knobs; result = null; problem = ""; stopAsked = false; begun++
        _state.value = State(Phase.RUNNING, by, preset, refine, found.map { it.label }, of = if (refine) tries.coerceIn(MIN_TRIES, MOST_TRIES) else 1,
            reference = name, di = ownName).let { if (dry != null) it.copy(trySeconds = seconds(dry)) else it }
        worker = thread(name = "hx-measure") { run(reference, dry, only) }
    }

    /** one that says nothing is refused now, not after the sound was made */
    private fun fits(audio: Audio, what: String) {
        if (audio.seconds < LEAST_SECONDS) throw Refused("$what is too short: at least $LEAST_SECONDS second of sound is needed.")
        if (Profile.loudness(audio).isNaN()) throw Refused("$what is silent.")
    }

    private fun take(audio: Audio) = DrySignal.leveled(audio.mono().let { it.copyOf(minOf(it.size, (DI_SECONDS * Audio.RATE).toInt())) }, turnUp = false)
    private fun seconds(di: FloatArray) = Math.ceil(di.size.toDouble() / Audio.RATE + TAIL + 0.5).toInt()

    /** Stop: the sound fades and everything is put back as it was. */
    @Synchronized fun stop() { if (running) stopAsked = true }

    /** whom to tell that the person stopped one on the screen */
    @Volatile internal var halted: () -> Unit = {}

    /** Stop, pressed by the person: the assistant's next one is talked about first. */
    fun halt() { stop(); halted() }

    /** The dialog is closed. */
    fun dismiss() = _state.update { if (it.phase == Phase.RUNNING) it else it.copy(seen = true) }

    fun close() { stop(); worker?.join(10_000) }

    private fun end(phase: Phase, why: String, said: Int = 0) {
        problem = why
        _state.update { it.copy(phase = phase, said = said) }
    }

    @Synchronized fun status(): JSONObject {
        val s = _state.value
        val o = JSONObject().put("state", s.phase.word)
        if (s.phase == Phase.IDLE) return o
        o.put("mode", if (s.refine) "refine" else "check").put("tries_done", s.tries).put("tries_max", s.of)
        if (problem.isNotEmpty()) o.put("message", problem)
        result?.let { o.put("result", it) }
        return o
    }

    // ---- the knobs

    private class Knob(val cell: Int, val end: Int?, val cab: Boolean, val index: Int, val knob: Catalog.Knob, val label: String, val block: String,
                       val start: Mp, val lo: Double, val hi: Double, val log: Boolean, val tone: Boolean, val bySnapshots: Boolean) {
        fun typed(v: Mp): Double = when (v) { is Mp.F32 -> Units.toTyped(knob, v.value).toDouble(); is Mp.Int -> v.value.toDouble(); else -> 0.0 }
        fun at(u: Double): Double = if (log) lo * Math.pow(hi / lo, u) else lo + (hi - lo) * u
        fun where(x: Double): Double = if (log) ln(x / lo) / ln(hi / lo) else (x - lo) / (hi - lo)
        fun value(u: Double): Mp = when (start) { is Mp.Int -> start.copy(value = at(u).roundToInt().toLong()); else -> Mp.F32(Units.fromTyped(knob, at(u).toFloat())) }
        /** where [x] is in the knob's whole travel */
        fun travel(x: Double): Double { val (a, b) = travel; return if (b > a) ((x - a) / (b - a)).coerceIn(0.0, 1.0) else 0.5 }
        val travel get() = Units.toTyped(knob, knob.min).toDouble() to Units.toTyped(knob, knob.max).toDouble()
    }

    private fun values(k: Knob, s: UiState): List<Mp>? = if (k.cab) s.blocks.firstOrNull { it.cell == k.cell }?.second else valuesAt(s, model.catalog, k.cell)?.second

    /**
     * A knob that only makes it louder: loudness is matched before anything is compared, so a search gains nothing by it and may
     * get very loud. Known by its name in the catalog; at the ends, the mixer, a volume block and a send, whatever is in dB is one.
     */
    private fun levelOnly(k: Catalog.Knob, category: String?) =
        Regex("(level|ch ?vol|volume|volume trim|output|[ab] level|level [ab])", RegexOption.IGNORE_CASE).matches(k.name) || k.id.equals("gain") && category == "input" ||
            category in listOf("output", "join", "volume", "send") && (Units.typedUnit(k) == "dB" || k.name == "Position")

    private fun resolve(wanted: List<Wanted>): List<Knob> {
        val s = model.state.value
        val catalog = model.catalog
        val out = wanted.map { w ->
            val end = mapOf("input" to HxViewModel.IN, "output" to HxViewModel.OUT, "split" to HxViewModel.SPLIT, "mixer" to HxViewModel.MERGE)[w.block.lowercase()]
            val cell = if (end != null) HxViewModel.endCell(end) else {
                val m = Regex("([ABab])([1-8])").matchEntire(w.block) ?: throw Refused("\"${w.block}\" is no position: use A1 to A8, B1 to B8, input, output, split or mixer.")
                Preset.cell(if (m.groupValues[1].uppercase() == "A") 0 else 1, m.groupValues[2].toInt() - 1)
            }
            val block = s.blocks.firstOrNull { it.cell == cell }
            if (end == null && block == null) throw Refused("There is no block at ${w.block}. Call get_preset.")
            if (w.cab && (block == null || block.secondModel < 0)) throw Refused("The block at ${w.block} has no cab of its own.")
            if (block != null && !block.on) throw Refused("The block at ${w.block} is off: turning its knobs would change nothing. Turn it on first.")
            val (knobs, now) = if (w.cab) catalog.knobs(block!!.secondModel, block.kind, block.second, true) to block.second
                else valuesAt(s, catalog, cell) ?: throw Refused("There is nothing at ${w.block} in this preset.")
            val open = now.indices.filter { it < knobs.size && !knobs[it].hidden && !knobs[it].unknown }
            val number = Regex("#(\\d{1,3})").matchEntire(w.name)?.let { it.groupValues[1].toInt() - 1 }
            val named = if (number != null) open.filter { it == number } else open.filter { knobs[it].name.equals(w.name.trim(), ignoreCase = true) }
            if (named.size != 1) throw Refused("${w.block} has " + (if (named.isEmpty()) "no knob" else "more than one knob") + " \"${w.name}\". It has: " +
                open.joinToString(", ") { "${knobs[it].name} (#${it + 1})" } + ".")
            val i = named[0]; val k = knobs[i]; val v = now[i]
            if (k.labels.isNotEmpty() || v !is Mp.F32 && v !is Mp.Int) throw Refused("\"${k.name}\" is a choice or an on/off: only knobs with a number are searched.")
            val model = when { w.cab -> block!!.secondModel; block != null -> block.model; end == HxViewModel.IN -> INPUT_MODEL; end == HxViewModel.OUT -> OUTPUT_MODEL
                end == HxViewModel.SPLIT -> s.split?.model; else -> s.merge?.model }
            val category = model?.let { catalog[it]?.category }
            if (levelOnly(k, category)) throw Refused("\"${k.name}\" at ${w.block} only makes it louder or quieter: loudness is matched before comparing, so it cannot be searched. Set it yourself with set_values.")
            val least = if (v is Mp.F32) Units.toTyped(k, k.min).toDouble() else k.min.toDouble()
            val most = if (v is Mp.F32) Units.toTyped(k, k.max).toDouble() else k.max.toDouble()
            val here = if (v is Mp.F32) Units.toTyped(k, v.value).toDouble() else (v as Mp.Int).value.toDouble()
            val hz = v is Mp.F32 && Units.typedUnit(k) == "Hz" && least > 0
            // without bounds: 30 % of the travel to each side; a frequency, an octave and a half
            var lo = w.min ?: if (hz) here / 2.8 else here - 0.3 * (most - least)
            var hi = w.max ?: if (hz) here * 2.8 else here + 0.3 * (most - least)
            if (w.min != null && w.min > here + 0.02 || w.max != null && w.max < here - 0.02) throw Refused("\"${k.name}\" is at $here, outside the range given: set it inside first, or widen the range.")
            lo = lo.coerceIn(least, most); hi = hi.coerceIn(least, most)
            // whatever a knob in dB does, no try is much louder than what was heard before it
            if (v is Mp.F32 && Units.typedUnit(k) == "dB") hi = minOf(hi, here + MOST_DB_UP)
            lo = minOf(lo, here); hi = maxOf(hi, here)
            if (hi - lo <= 0) throw Refused("\"${k.name}\" has no room to move in the range given.")
            val tone = Regex("bass|mid|treble|presence|.*(low|high).*gain.*", RegexOption.IGNORE_CASE).matches(k.name) || category == "eq" && Units.typedUnit(k) == "dB"
            val bySnapshots = s.controllers.any { !it.bypass && it.source == 9 && it.cell == cell && it.param == i && it.part == (if (w.cab) 1 else 0) }
            Knob(cell, end, w.cab, i, k, "${k.name} (${w.block.uppercase()}${if (w.cab) " cab" else ""})", w.block, v, lo, hi, hz && hi / lo > 4, tone, bySnapshots)
        }
        if (out.map { Triple(it.cell, it.cab, it.index) }.toSet().size != out.size) throw Refused("A knob is named twice.")
        return out
    }

    // ---- the run

    private class Oops(val said: Int, message: String) : Exception(message)

    private fun settle() {
        val done = CountDownLatch(1)
        if (!model.afterAsked(step = false) { done.countDown() }) throw Oops(R.string.measure_lost, "The session with the unit ended.")
        val until = System.currentTimeMillis() + 20_000
        while (!done.await(50, TimeUnit.MILLISECONDS)) {
            if (model.state.value.link != Link.Connected) throw Oops(R.string.measure_lost, "The session with the unit ended.")
            if (System.currentTimeMillis() > until) throw Oops(R.string.measure_lost, "The unit is taking too long.")
        }
    }

    private fun send(k: Knob, v: Mp, preset: Int) = when {
        k.end != null -> model.setEndValue(k.end, k.index, v, preset)
        k.cab -> model.setSecondValue(k.cell, k.index, v, preset)
        else -> model.setValue(k.cell, k.index, v, preset)
    }

    private fun same(a: Mp?, b: Mp) = if (a is Mp.F32 && b is Mp.F32) abs(a.value - b.value) <= 1e-3f * maxOf(1f, abs(b.value)) else a == b

    /** [Reamp.reamp], with what a system gives a program it does not let listen told apart from a quiet unit. */
    private fun play(reamp: Reamp, dry: FloatArray, tail: Double): Audio {
        val heard = reamp.reamp(dry, tail) { stopAsked }
        if (heard.channels.all { c -> c.all { it == 0f } }) throw Reamp.Failed(Reamp.Problem.MUTED)
        return heard
    }

    private fun run(referenceAudio: Audio, own: FloatArray?, only: br.app.hxpad.core.Wanted?) {
        UnitWork.begin(app)
        val began = model.state.value
        val preset = began.preset
        // left on USB 5/6 by one that never ended: the preset's own input is the one that was noted then
        val noted = owed.read()?.takeIf { it.preset == preset && it.name == began.name && began.inputSource == USB }?.input
        val original = noted ?: began.inputSource
        var knobs: List<Knob> = emptyList()
        /** what each knob was last sent */
        val sent = HashMap<Knob, Mp>()
        var keep = false          // the knobs stay where the search left them
        var held = false
        var inputTaken = false
        val said = model.takeSaid()
        var phase = Phase.FAILED; var why = ""; var text = R.string.measure_failed

        /** Still the preset, the snapshot and the values it left: anything else is the person's, on the unit or here, and ends it. */
        fun still() {
            val s = model.state.value
            if (stopAsked) throw Reamp.Failed(Reamp.Problem.STOPPED)
            if (s.link != Link.Connected || s.demo) throw Oops(R.string.measure_lost, "The session with the unit ended.")
            if (s.preset != preset || s.target >= 0 || s.pendingPreset >= 0) throw Oops(R.string.measure_changed, "The preset changed meanwhile.")
            if (s.snapshot != began.snapshot) throw Oops(R.string.measure_changed, "The snapshot changed meanwhile.")
            if (inputTaken && s.inputSource != USB) throw Oops(R.string.measure_changed, "The input was changed meanwhile, or the preset loaded again.")
            if (knobs.any { !same(values(it, s)?.getOrNull(it.index), sent[it] ?: it.start) }) throw Oops(R.string.measure_changed, "A knob being searched was turned meanwhile.")
            if (s.message.isNotEmpty()) throw Oops(R.string.measure_refused, "The unit refused something: ${s.message}")
        }
        fun turn(x: DoubleArray?) {
            still()
            var moved = false
            knobs.forEachIndexed { i, k ->
                val v = if (x == null) k.start else k.value(x[i])
                if (!same(sent[k] ?: k.start, v)) { sent[k] = v; note(began, original, inputTaken, sent); send(k, v, preset); moved = true }
            }
            if (moved) { settle(); Thread.sleep(settleMs) }
        }
        try {
            barred0()
            val reference = Profile.of(referenceAudio)
            val dry = own ?: DrySignal.make()
            val reamp = device() ?: throw Oops(R.string.measure_no_device, "No way to reach the unit's sound here.")
            settle()
            knobs = resolve(wanted)
            model.holdSteps(); held = true
            settle()
            if (original != USB) {
                inputTaken = true
                note(began, original, true, sent)
                model.setInputSource(USB); settle()
                if (model.state.value.inputSource != USB) { inputTaken = false; throw Oops(R.string.measure_refused, "The unit did not take USB 5/6 as its input. ${model.state.value.message}") }
                Thread.sleep(settleMs)
            }
            still()
            // first a short piece 18 dB down: a wrong device or routing shows before anything is loud
            // (of a take of the person's own its loudest part: it may begin with hiss alone, which a gate keeps in)
            val probe = DrySignal.leveled(if (own == null) dry.copyOf(PROBE) else DrySignal.loudest(dry, PROBE), turnUp = false).also { for (i in it.indices) it[i] *= 0.126f }
            val heard = play(reamp, probe, 0.5)
            if (!follows(probe, heard)) throw Reamp.Failed(Reamp.Problem.SILENT, "what came back does not follow what was played")

            val profiles = HashMap<List<Mp>, Profile>()
            fun hear(): Profile? {
                still()
                val audio = play(reamp, dry, TAIL)
                still()
                if (audio.channels.any { c -> c.any { abs(it) >= 0.999f } }) return null
                val p = try { Profile.of(audio) } catch (e: Profile.Silent) { throw Reamp.Failed(Reamp.Problem.SILENT) }
                // numbers only, to see what differs between two takes of the same preset
                warn("measure take: loudness %.2f peak %.2f crest %.2f dynamics %.2f decay %s".format(p.loudness, p.peakDb, p.crestDb, p.dynamicsDb, p.decaySeconds?.let { "%.2f".format(it) }))
                return p
            }
            fun now() = knobs.map { sent[it] ?: it.start }
            fun score(p: Profile) = Comparison.of(reference, p, only).score

            var search: Tune.Result? = null
            var improved = false
            var tries = 0
            fun counted() { tries++; _state.update { it.copy(tries = tries) } }
            val first: Profile
            var last: Profile
            var before: Double
            var after: Double
            if (knobs.isEmpty()) {
                first = hear() ?: throw Reamp.Failed(Reamp.Problem.CLIPPED); counted()
                last = first; before = score(first); after = before
            } else {
                fun measure(x: DoubleArray?): Double {
                    turn(x)
                    val p = hear(); counted()
                    if (p == null) { if (tries <= 2) throw Reamp.Failed(Reamp.Problem.CLIPPED); return Double.POSITIVE_INFINITY }
                    profiles[now()] = p
                    return score(p)
                }
                val start = DoubleArray(knobs.size) { knobs[it].where(knobs[it].typed(knobs[it].start)).coerceIn(0.0, 1.0) }
                // the start is the knobs as they are, not as rounded through 0..1: nothing is sent for it
                search = Tune.search(start, _state.value.of, { x -> if (x.contentEquals(start)) measure(null) else measure(x) },
                    snap = { x -> if (x.contentEquals(start)) x else DoubleArray(x.size) { Math.round(x[it] * 200) / 200.0 } },
                    penalty = { x -> (if (only == null) 0.0 else Tune.away(DoubleArray(knobs.size) { knobs[it].let { k -> moved(k.typed(k.start), k.at(x[it]), k.travel, k.log) } }, DoubleArray(knobs.size))) + knobs.indices.sumOf { i -> knobs[i].let { k -> if (k.tone) Tune.further(k.travel(k.at(x[i])), k.travel(k.typed(k.start))) else 0.0 } } },
                    stopped = { stopAsked })
                if (stopAsked) throw Reamp.Failed(Reamp.Problem.STOPPED)
                first = profiles[knobs.map { it.start }] ?: throw Oops(R.string.measure_failed, "The start could not be measured.")
                before = score(first); last = first; after = before
                val best = search.best
                // what is told is what was measured: only values that measured closer by themselves are kept
                if (search.improved) profiles.entries.firstOrNull { (at, _) -> knobs.indices.all { same(at[it], knobs[it].value(best[it])) } }?.value?.let { p -> val s = score(p); if (s < before) { improved = true; last = p; after = s } }
                turn(if (improved) best else null)
                keep = improved
            }
            result = report(reference, first, last, before, after, knobs, sent, search, improved, own != null, tries, only)
            _state.update { it.copy(before = before, after = after, changed = keep) }
            phase = Phase.DONE; text = 0
        } catch (e: Reamp.Failed) {
            if (e.problem == Reamp.Problem.STOPPED) { phase = Phase.STOPPED; why = "Stopped."; text = R.string.measure_stopped }
            else { why = words(e.problem) + (e.message?.substringAfter(": ", "")?.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""); text = said(e.problem) }
        } catch (e: Oops) { why = e.message.orEmpty(); text = e.said
        } catch (e: Refused) { why = e.message.orEmpty(); text = R.string.measure_changed
        } catch (e: Exception) { why = "HXpad failed while measuring."; ErrorReports.background(e)
        } catch (e: OutOfMemoryError) { why = "There was not the memory for it: a shorter stretch of the recording may do."
        } finally {
            var left = 0
            try {
                left = putBack(preset, began.snapshot, original, inputTaken, knobs, sent, keep)
            } catch (e: Exception) {
                warn("measure: could not put back: $e")
                // the session ended while it was being put back: owed, as when it had ended before
                owe(preset, began.snapshot, began.demo, original, inputTaken, knobs, sent, keep); left = R.string.measure_owed
            }
            if (held) model.releaseSteps()
            runCatching { settle() }
            model.giveBack(said)
            UnitWork.end()
            synchronized(this) {
                if (left != 0) why = (why + " " + app.getString(left)).trim() else if (phase == Phase.STOPPED) why += " Everything was put back."
                _state.update { it.copy(left = left) }
                end(phase, why, text)
                worker = null       // it holds the recordings
            }
        }
    }

    private fun barred0() {
        val s = model.state.value
        if (s.demo) throw Oops(R.string.measure_failed, "The demonstration makes no sound.")
        if (s.link != Link.Connected || s.preset != _state.value.preset || s.target >= 0) throw Oops(R.string.measure_changed, "The preset changed before it began.")
        if (s.otherBank) throw Oops(R.string.measure_changed, "Snapshot 4 or higher is playing.")
    }

    /**
     * The input and, unless [keep], the knobs as they were: each only where the unit still has what this put there, so nothing
     * of a preset loaded since, or of the person's own turning, is written over. With the unit gone it is owed: done when it
     * comes back on the same preset. Gives the text of what could not be put back, or 0.
     */
    private fun putBack(preset: Int, snapshot: Int, original: Int, inputTaken: Boolean, knobs: List<Knob>, sent: Map<Knob, Mp>, keep: Boolean): Int {
        if (!inputTaken && (keep || sent.isEmpty())) { owed.clear(); return 0 }
        val s = model.state.value
        if (s.link != Link.Connected) { owe(preset, snapshot, s.demo, original, inputTaken, knobs, sent, keep); return R.string.measure_owed }
        // another preset loaded dropped the edit buffer: nothing of it is left to put back
        if (s.preset != preset || s.target >= 0) { owed.clear(); return R.string.measure_other_preset }
        var left = 0
        if (!keep) for (k in knobs) {
            val put = sent[k] ?: continue
            if (k.bySnapshots && model.state.value.snapshot != snapshot) {      // it would land in another snapshot
                if (!same(put, k.start)) left = R.string.measure_left_snapshot
                continue
            }
            if (!same(values(k, model.state.value)?.getOrNull(k.index), put)) continue
            send(k, k.start, preset)
        }
        if (inputTaken && model.state.value.inputSource == USB) {
            model.setInputSource(original); settle()
            if (model.state.value.inputSource != original) left = R.string.measure_left_usb
        }
        settle()
        if (left == 0) owed.clear()
        return left
    }

    private fun note(began: UiState, original: Int, inputTaken: Boolean, sent: Map<Knob, Mp>) = owed.write(MeasureOwed.Note(began.preset, began.name, began.snapshot,
        original.takeIf { inputTaken }, sent.map { (k, v) -> MeasureOwed.Turned(k.cell, k.end, k.cab, k.index, MeasureOwed.number(k.start), MeasureOwed.number(v), k.bySnapshots) }))

    /**
     * The unit is there again: what a measurement that never ended left in its edit buffer is put back, on the same preset
     * only and only where the unit still has what was put there. A preset the person saved meanwhile is not written to.
     */
    fun recover() {
        if (running || owing.get() > 0) return
        val note = owed.read() ?: return
        val mine = begun
        owing.incrementAndGet()
        thread(name = "hx-measure-recover", isDaemon = true) { try {
            val until = System.currentTimeMillis() + 10 * 60_000
            while (System.currentTimeMillis() < until && begun == mine) {
                val s = model.state.value
                // the next connection tries again
                if (s.link != Link.Connected || s.demo) break
                if (s.preset != note.preset || s.name != note.name) { owed.clear(); break }
                if (s.target >= 0 || s.working || s.restoring || UnitWork.running.value > 0 || s.pendingPreset >= 0 || s.unfinishedMove > 0) { Thread.sleep(500); continue }
                runCatching {
                    model.holdSteps()
                    try { settle(); giveBack(note); settle() } finally { model.releaseSteps(record = false) }
                    settle()
                    val now = model.state.value
                    if (now.preset == note.preset && (note.input == null || now.inputSource != USB)) owed.clear()
                }.onFailure { warn("measure: could not put back what was left: $it") }
                break
            }
        } finally { owing.decrementAndGet() } }
    }

    private fun giveBack(note: MeasureOwed.Note) {
        for (k in note.knobs) {
            val s = model.state.value
            if (k.bySnapshots && s.snapshot != note.snapshot) continue
            val values = if (k.cab) s.blocks.firstOrNull { it.cell == k.cell }?.second else valuesAt(s, model.catalog, k.cell)?.second
            val here = values?.getOrNull(k.index) ?: continue
            if (abs(MeasureOwed.number(here) - k.to) > 1e-3 * maxOf(1.0, abs(k.to))) continue
            val back = when (here) { is Mp.F32 -> Mp.F32(k.from.toFloat()); is Mp.Int -> here.copy(value = k.from.toLong()); else -> continue }
            when { k.end != null -> model.setEndValue(k.end, k.index, back, note.preset); k.cab -> model.setSecondValue(k.cell, k.index, back, note.preset); else -> model.setValue(k.cell, k.index, back, note.preset) }
        }
        if (note.input != null && model.state.value.inputSource == USB) model.setInputSource(note.input)
    }

    /** The unit was lost with the input on USB 5/6 (it keeps its edit buffer): put back when it is there again. */
    private fun owe(preset: Int, snapshot: Int, demo: Boolean, original: Int, inputTaken: Boolean, knobs: List<Knob>, sent: Map<Knob, Mp>, keep: Boolean) {
        val mine = begun
        owing.incrementAndGet()
        thread(name = "hx-measure-owed", isDaemon = true) { try {
            val until = System.currentTimeMillis() + 30 * 60_000
            while (System.currentTimeMillis() < until && begun == mine) {
                Thread.sleep(500)
                val s = model.state.value
                if (s.link != Link.Connected || s.demo != demo || s.target >= 0) continue
                if (s.preset != preset || inputTaken && s.inputSource != USB) break
                val session = model.visit() ?: continue
                var left = 0
                val done = runCatching {
                    model.holdSteps()
                    try { settle(); left = putBack(preset, snapshot, original, inputTaken, knobs, sent, keep); _state.update { it.copy(left = left) } }
                    finally { model.releaseSteps(record = false) }
                    settle()
                }.isSuccess
                if (done || left == R.string.measure_owed) break       // owed again: another waits for it now
                // lost in the middle: still owed. There and not answering in time: said, not tried without end
                Thread.sleep(2000)      // a session that ended is known a little later
                if (model.sameSession(session) && model.state.value.link == Link.Connected) { _state.update { it.copy(left = if (inputTaken) R.string.measure_left_usb else it.left) }; break }
            }
        } finally { owing.decrementAndGet() } }
    }

    private fun tenth(x: Double) = Math.round(x * 10) / 10.0

    private fun report(reference: Profile, first: Profile, last: Profile, before: Double, after: Double, knobs: List<Knob>, sent: Map<Knob, Mp>,
                       search: Tune.Result?, improved: Boolean, ownDi: Boolean, tries: Int, only: br.app.hxpad.core.Wanted?): JSONObject {
        val (confidence, why) = Comparison.confidence(reference, only)
        val o = JSONObject()
        o.put("difference_score", JSONObject().put("before", tenth(before)).put("after", tenth(after)).put("meaning", "rough dB of difference, lower is closer; 0 would be no difference in what is measured"))
        if (search != null) {
            o.put("improved", improved).put("tries", tries).put("score_noise_between_identical_tries", tenth(search.noise))
            o.put("ended_because", when (search.why) { Tune.Why.BUDGET -> "all the tries were used"; else -> "no smaller step helped" })
            o.put("knobs", JSONArray(knobs.map { k -> JSONObject().put("knob", k.label).put("from", tenth(k.typed(k.start))).put("to", tenth(k.typed(sent[k] ?: k.start)))
                .put("allowed", JSONArray(listOf(tenth(k.lo), tenth(k.hi)))).also { j -> if (k.bySnapshots) j.put("note", "the snapshots change this knob: set for the playing one only") } }))
        }
        o.put("still_differs", JSONArray(Comparison.words(reference, last, Comparison.of(reference, last, only))))
        o.put("confidence", confidence).put("weak_because", JSONArray(why))
        if (only != null) o.put("compared_for", "${only.instrument.word}, ${only.from.toInt()} to ${only.to.toInt()} Hz" + if (only.mix) ", others playing in the recording" else if (only.separated) ", taken out of the song by HXpad" else "")
        o.put("dry_signal", if (ownDi) "the dry recording given as the person's own" else "HXpad's made-up plucked strings and sweep")
        o.put("note", "Numbers only: you did not hear it. Say the tone may now be closer in these respects, never that it matches, and ask the person to listen. " +
            "Knobs cannot make up for another amp, cab or effect than the recording's; if a large difference remains, consider other blocks. " +
            if (improved) "The new values are in the edit buffer only, not saved; one undo takes them all back." else "No knob was left changed.")
        return o
    }

    private fun words(p: Reamp.Problem) = when (p) {
        Reamp.Problem.NO_DEVICE -> "The system shows no HX Stomp among its sound devices."
        Reamp.Problem.BUSY_OR_DENIED -> "The unit's sound could not be opened: another program has it, or the system did not allow HXpad to record."
        Reamp.Problem.FORMAT -> "This device cannot open the unit's USB 5/6 and main output together as needed."
        Reamp.Problem.RATE -> "The sound does not run at 48 kHz."
        Reamp.Problem.SILENT -> "Nothing of the test signal came back: check that the preset has a path to the outputs."
        Reamp.Problem.MUTED -> "Only silence came back, not even noise. The system may not be letting HXpad listen: on a Mac the person allows it in System Settings, Privacy & Security, Microphone, and opens HXpad again. If it is allowed, check that the preset has a path to the outputs."
        Reamp.Problem.CLIPPED -> "The preset's output hits full scale: turn its level down (Ch Vol, or the output block) and try again."
        Reamp.Problem.LOST -> "The unit's sound stopped in the middle."
        Reamp.Problem.USB -> "This device's USB did not carry the unit's sound whole. Unplugging the HX Stomp and plugging it in again may help."
        Reamp.Problem.STOPPED -> "Stopped."
    }

    private fun said(p: Reamp.Problem) = when (p) {
        Reamp.Problem.NO_DEVICE -> R.string.measure_no_device
        Reamp.Problem.BUSY_OR_DENIED -> R.string.measure_denied
        Reamp.Problem.FORMAT -> R.string.measure_format
        Reamp.Problem.RATE -> R.string.measure_rate
        Reamp.Problem.SILENT -> R.string.measure_silent
        Reamp.Problem.MUTED -> R.string.measure_muted
        Reamp.Problem.CLIPPED -> R.string.measure_clipped
        Reamp.Problem.LOST -> R.string.measure_lost
        Reamp.Problem.USB -> R.string.measure_usb_failed
        Reamp.Problem.STOPPED -> R.string.measure_stopped
    }

    /** Whether what came back rises and falls with what was played, at some delay up to half a second. */
    private fun follows(played: FloatArray, heard: Audio): Boolean {
        val b = Profile.pieces(heard, STEP, STEP).map { Math.pow(10.0, it / 20) }
        // the silence after it counts too: of an even sound, that it ends is all there is to follow
        val a = Profile.pieces(Audio(listOf(played.copyOf(maxOf(played.size, heard.frames)))), STEP, STEP).map { Math.pow(10.0, it / 20) }
        if (b.maxOrNull().let { it == null || it < 1e-4 }) return false
        fun correlation(lag: Int): Double {
            val n = minOf(a.size, b.size - lag)
            if (n < 10) return 0.0
            val ma = a.subList(0, n).average(); val mb = b.subList(lag, lag + n).average()
            var ab = 0.0; var aa = 0.0; var bb = 0.0
            for (i in 0 until n) { val x = a[i] - ma; val y = b[i + lag] - mb; ab += x * y; aa += x * x; bb += y * y }
            return if (aa <= 0 || bb <= 0) 0.0 else ab / Math.sqrt(aa * bb)
        }
        return (0..50).maxOf { correlation(it) } > 0.3
    }

    companion object {
        const val MOST_KNOBS = 6
        const val TRIES = 30
        const val MIN_TRIES = 8
        const val MOST_TRIES = 60
        private const val USB = 6
        private const val TAIL = 1.5
        const val DI_SECONDS = 15.0
        /** how far a knob went, as a part of its [whole] travel and not of the range it was allowed; a frequency's by octaves */
        internal fun moved(from: Double, to: Double, whole: Pair<Double, Double>, log: Boolean): Double { val (a, b) = whole
            return if (b <= a) 0.0 else if (log && a > 0 && from > 0 && to > 0) ln(to / from) / ln(b / a) else (to - from) / (b - a) }
        /** a recording or a take shorter than this says too little */
        private const val LEAST_SECONDS = 1.0
        private const val PROBE = Audio.RATE * 3 / 2
        private const val MOST_DB_UP = 6.0
        private const val STEP = Audio.RATE / 100
    }
}
