package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Equalize
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.Resources
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * Not a test: "Match volumes" proved from end to end, by hand, against the unit or against the made-up one.
 *
 *   HXPAD_UNIT_PROOF=fake|real HXPAD_PROOF_OUT=<an empty folder outside the repository> ./gradlew :desktop:equalizeProof
 *
 * Without the variable nothing is done. With "real" an HX Stomp on this computer's USB is written to, in the positions [TEST]
 * alone, which must be empty and are given back so; the run ends on the preset [HOME]. On a Mac it is run inside Terminal
 * (the microphone permission), with --no-daemon. Nothing is played on the computer: the sound goes to the unit's USB 5/6.
 *
 * For a proof made by another device (the tablet), which this cannot run on, HXPAD_PROOF_STEP splits it (nothing is heard):
 * "put" leaves "PROVA A" and "PROVA B" in [TEST] and keeps the lock; "clear", with HXPAD_PROOF_FROM the folder "put" wrote,
 * gives the two positions back empty, checks that nothing else changed and lets the lock go.
 *
 * Every recording is written to a .wav there and read again by ffmpeg's ebur128, which is not the app's arithmetic. The
 * unit's documents go to the same folder: they are never to be committed.
 */
private val TEST = listOf(123, 125)
private const val HOME = 120
private const val A = 123
private const val B = 125

fun main() {
    val mode = System.getenv("HXPAD_UNIT_PROOF")
    if (mode != "fake" && mode != "real") return println("HXPAD_UNIT_PROOF is not set to fake or real: nothing was done.")
    val out = File(checkNotNull(System.getenv("HXPAD_PROOF_OUT")) { "HXPAD_PROOF_OUT: where to write" }).absoluteFile
    check(out.list().isNullOrEmpty()) { "$out is not empty" }
    out.mkdirs()
    System.setProperty("hxpad.home", File(out, "home").apply { mkdirs() }.path)      // never the user's own
    System.setProperty("hxpad.language", "pt")
    if (mode == "fake") System.setProperty("hxpad.nousb", "1")
    val step = System.getenv("HXPAD_PROOF_STEP").orEmpty()
    check(step in listOf("", "put", "clear")) { "HXPAD_PROOF_STEP: put, clear or nothing" }
    val from = if (step != "clear") null else File(checkNotNull(System.getenv("HXPAD_PROOF_FROM")) { "HXPAD_PROOF_FROM: the folder put wrote" }).absoluteFile
    val lock = System.getenv("HXPAD_PROOF_LOCK")?.let(::File)
    val who = if (step == "") "prova do igualar volumes" else "igualar volumes, tablet"
    if (lock != null) {
        // "clear" comes to the lock that "put" left
        val held = File(lock, "who").takeIf { it.isFile }?.readText()?.trim()
        if (!(step == "clear" && held == who)) {
            if (!lock.mkdir()) return println("The unit is taken ($held): nothing was done.")
            File(lock, "who").writeText("$who\n")
        }
    }
    val proof = Proof(mode == "real", out, from)
    var ok = false
    try { ok = when (step) { "put" -> proof.put(); "clear" -> proof.clear(); else -> proof.run() } } finally {
        // kept while the presets of the proof are in the unit
        val keep = step == "put" && proof.left || step == "clear" && !ok
        if (lock != null && !keep) { File(lock, "who").delete(); lock.delete() }
    }
    exitProcess(if (ok) 0 else 1)
}

/** what the unit, or the app's screen, would not do: nothing more is tried */
private class Stop(why: String) : Exception(why)

private class Loud(val left: Double, val right: Double, val both: Double, val peak: Double) {
    override fun toString() = "L %s  R %s  L+R %s LUFS  pico %.1f dBFS".format(n(left), n(right), n(both), peak)
}
private fun n(x: Double) = if (x.isNaN()) "—" else "%.1f".format(x)

private class Proof(val real: Boolean, val out: File, val from: File? = null) {
    /** whether "put" leaves presets of the proof in the unit */
    var left = false
        private set
    private val began = System.currentTimeMillis()
    private val app = Application()
    private val vm = HxViewModel(app).also { it.updater.versionUrl = "http://127.0.0.1:1/v.json"; if (!real) { it.quick(); it.stepPauseMs = 100 } }
    private val eq get() = vm.equalizer
    private val now get() = eq.state.value
    private val report = File(out, "relatorio.txt")
    private var failed = 0
    private var passed = 0

    private val made: FakeUnit? = if (real) null else Demo.unit(vm.catalog, vm.settingDefs).also(Demo::more).also { u ->
        for (slot in TEST) u.store(slot, "New Preset", FakeUnit.empty())
        // the made-up unit does not outlive its run: what "put" left is put into the next one by hand
        if (from != null) for (slot in TEST) u.store(slot, File(from, "posto/$slot.name").readText(), Preset.decode(File(from, "posto/$slot.hxp").readBytes()))
    }
    private val sound: Reamp by lazy { made?.levelled() ?: checkNotNull(reampOf(app)) { "no sound on this computer" } }

    /** every recording, the app's and this program's own, in the order made */
    private val recorded = ArrayList<Loud>()
    private var onPlay: (Int) -> Unit = {}
    private val recorder = object : Reamp {
        override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
            onPlay(recorded.size)
            val heard = sound.reamp(dry, tailSeconds, stopped)
            recorded += read(heard, File(out, "wav/%02d.wav".format(recorded.size)))
            return heard
        }
    }

    private fun say(line: String) { println(line); report.appendText("$line\n") }
    private fun verdict(ok: Boolean, what: String) { if (ok) passed++ else failed++; say("  ${if (ok) "PASSOU" else "FALHOU"}  $what") }
    private fun until(what: String, ms: Long = 90_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) throw Stop("não aconteceu em ${ms / 1000} s: $what (${words()})"); Thread.sleep(50) }
    }
    private fun words() = now.said?.let { Resources.getString(it.id, *it.args.toTypedArray()) } ?: vm.state.value.error.ifEmpty { "sem mensagem" }

    // ---- the independent reading

    /** [audio] into a .wav, and that file as ffmpeg's ebur128 (BS.1770, not the app's code) reads it. */
    private fun read(audio: Audio, file: File): Loud {
        val l = audio.channels.first(); val r = audio.channels.last()
        val b = ByteBuffer.allocate(44 + l.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + l.size * 8).put("WAVEfmt ".toByteArray()).putInt(16).putShort(3).putShort(2)
            .putInt(48000).putInt(48000 * 8).putShort(8).putShort(32).put("data".toByteArray()).putInt(l.size * 8)
        for (i in l.indices) { b.putFloat(l[i]); b.putFloat(r[i]) }
        file.parentFile.mkdirs(); file.writeBytes(b.array())
        fun ebur(side: String?): Pair<Double, Double> {
            val filter = (side?.let { "pan=mono|c0=$it," } ?: "") + "ebur128=peak=sample"
            val ffmpeg = listOf("/opt/homebrew/bin/ffmpeg", "/usr/local/bin/ffmpeg").firstOrNull { File(it).isFile } ?: "ffmpeg"
            val p = ProcessBuilder(ffmpeg, "-nostats", "-hide_banner", "-i", file.path, "-af", filter, "-f", "null", "-").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText().substringAfterLast("Summary:")
            check(p.waitFor() == 0) { "ffmpeg failed on $file" }
            fun number(label: String) = Regex("""$label:\s+(-?[\d.]+|-inf)""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            val loud = number("I") ?: Double.NaN
            return (if (loud <= -69.0) Double.NaN else loud) to (number("Peak") ?: -200.0)
        }
        val both = ebur(null)
        return Loud(ebur("c0").first, ebur("c1").first, both.first, both.second)
    }

    // ---- the unit, by the app's own session

    private fun <T> unit(ms: Long = 60_000, work: (br.app.hxpad.core.Session) -> T): T = vm.onSession(true, ms) { s -> try { work(s) } finally { runCatching { vm.seen(s) } } }
    private fun stored(slot: Int): ByteArray = unit { s -> s.stored(slot) } ?: throw Stop("a posição $slot não foi lida")
    private fun preset(slot: Int) = Preset.decode(stored(slot))
    private fun idle() = vm.state.value.let { !it.busy && !it.working && !it.restoring && UnitWork.running.value == 0 && it.pendingPreset < 0 }

    private fun connect() {
        if (real) vm.connect() else vm.connectTo { made!!.also { it.again() } }
        until("conectar à pedaleira") { vm.state.value.link == Link.Connected && vm.state.value.blocks.isNotEmpty() && idle() && vm.state.value.names.isNotEmpty() }
    }

    /** A document into one of the test positions, the way the app puts a preset back. */
    private fun put(slot: Int, name: String, document: ByteArray) {
        check(slot in TEST)
        unit(120_000) { s -> s.restore(slot, name, document) }
    }

    private class State(val names: List<String>, val docs: List<ByteArray>, val irs: String, val preset: Int)
    private fun state(folder: String): State {
        val names = unit { s -> s.presetNames() }
        val docs = names.indices.map(::stored)
        val dir = File(out, folder).apply { mkdirs() }
        docs.forEachIndexed { i, d -> File(dir, "%03d.hxp".format(i)).writeBytes(d) }
        val irs = unit { s -> s.irsRead()?.joinToString { "${it.slot}:${it.name}" } } ?: throw Stop("a lista de IRs não foi lida")
        File(dir, "nomes.txt").writeText(names.joinToString("\n"))
        File(dir, "irs.txt").writeText(irs)
        return State(names, docs, irs, unit { s -> s.current().preset })
    }

    /** The preset of [slot] played by this program itself, as stored, in the edit buffer alone. */
    private fun own(slot: Int, snapshot: Int? = null): Loud {
        try {
            unit { s ->
                s.select(slot)
                val p = s.preset()
                s.write(p.withInputSource(6))
                check(s.preset().inputSource == 6) { "the input was not taken" }
                if (snapshot != null && snapshot != p.snapshot) s.recallSnapshot(snapshot)
            }
            Thread.sleep(if (real) 400 else 0)
            recorder.reamp(DrySignal.make(), 1.0) { false }
            return recorded.last()
        } finally { unit { s -> s.select(slot) } }
    }

    // ---- the screen's steps

    private fun choose(outputs: Equalizer.Outputs, reference: Int = A, vararg marks: Int) {
        eq.cancel()
        eq.open()
        now.choice.marks.keys.toList().forEach { eq.mark(it, false) }
        eq.outputs(outputs)
        marks.forEach { eq.mark(it, true) }
        eq.reference(reference)
        until("ler os marcados") { marks.all { it in now.ways } }
    }

    /** One measurement's recordings of the first snapshot of A and of B (null: not played), and of B's second. */
    private class Heard(val a: Loud, val b: Loud?, val second: Loud?)

    /** Plays are in the order of the positions, snapshot by snapshot. A is the same all through: each reading of it is kept for [spread]. */
    private fun measure(): Heard {
        check(now.choice.marks.keys.all { it in TEST })
        val from = recorded.size
        eq.measure()
        until("medir", 300_000) { now.phase == Equalizer.Phase.RESULTS || now.said != null && !now.busy }
        if (now.phase != Equalizer.Phase.RESULTS) throw Stop("não mediu: ${words()}")
        val got = recorded.drop(from)
        val rows = now.results.rows.filter { it.slot == A }
        val lines = rows.size
        // one past full scale is played again, turned down: the plays would no longer be told apart by their order
        if (got.size != now.results.rows.count { it.left != null || it.right != null }) throw Stop("${got.size} gravações para outra conta de linhas (o som passou do fundo de escala?)")
        mine += got[0].both
        rows.first().let { r -> its.getOrPut(if (r.joined) "L+R" else "L") { ArrayList() } += r.left!!.now }
        return Heard(got[0], got.getOrNull(lines), got.getOrNull(lines + 1))
    }
    private val mine = ArrayList<Double>()
    private val its = LinkedHashMap<String, ArrayList<Double>>()

    private fun spread() {
        say("\nDispersão: o preset A, o mesmo na prova inteira, a cada medida (limite do app: ${Equalize.TOLERANCE} dB)")
        fun list(x: List<Double>) = x.joinToString(" ") { "%.2f".format(it) } + "  → amplitude ${"%.2f".format(x.max() - x.min())} dB em ${x.size}"
        say("  ffmpeg L+R: ${list(mine)}")
        its.forEach { (side, x) -> say("  app $side: ${list(x)}") }
        verdict(mine.size >= 5 && mine.max() - mine.min() <= Equalize.TOLERANCE && its.values.all { it.max() - it.min() <= Equalize.TOLERANCE },
            "${mine.size} medidas do mesmo preset dentro de ${Equalize.TOLERANCE} dB entre si")
    }

    private fun write() {
        check(now.results.plans.all { it.slot in TEST }) { "a plan outside the test positions" }
        eq.write()
        until("gravar") { now.phase == Equalizer.Phase.WRITTEN && !now.busy || now.said != null && !now.busy }
        if (now.said?.id != R.string.eq_written) throw Stop("não gravou: ${words()}")
    }

    private fun rows() = now.results.rows.forEach { r ->
        fun cell(name: String, c: Equalizer.Cell?) = c?.let { "$name ${n(it.now)} → ${n(it.then)} (${"%+.1f".format(it.change.db)} dB)" }
        say("  app:  %03d%s  %s".format(r.slot, r.snapshotName?.let { " $it" } ?: "", listOfNotNull(cell(if (r.joined) "L+R" else "L", r.left), cell("R", r.right)).joinToString("  ").ifEmpty { "fica como está" }))
    }
    private fun near(a: Double, b: Double, by: Double = Equalize.TOLERANCE) = abs(a - b) <= by

    // ---- the presets of the proof, all made from the repository's sample

    private val base = FakeUnit.sample().withController(Preset.MERGE, 2, 0, Mp.F32(0f), Mp.F32(0f), Mp.F32(0f), "").withNewSnapshots()
    // the unit marks every snapshot visited as it loads a preset: they are so from the start, the same here and there
    private fun made(a: Float = 0f, b: Float = 0f, output: Float = -8f) = base.withPathValue(Preset.MERGE, 0, Mp.F32(a)).withPathValue(Preset.MERGE, 2, Mp.F32(b))
        .withPathValue(Preset.MERGE, 1, Mp.F32(0f)).withPathValue(Preset.MERGE, 3, Mp.F32(1f)).withPathValue(Equalize.OUTPUT.cell, Equalize.OUTPUT.index, Mp.F32(output))
        .let { p -> (1 until p.snapshots.size).fold(p) { q, i -> q.withSnapshotVisited(i) } }
    private val loud = made()
    private val quiet = made(output = -18f)                                        // 10 dB under, both sides
    private val lopsided = made(a = -10f, b = -4f)                                 // 10 dB under on the left, 4 on the right
    private val soloed = quiet.withSnapshotName(1, "Solo")
    private val after = lopsided.withRoutingPosition(Preset.MERGE, 8)              // the reverb after the mixer
    private val equal = made(output = -8.4f)

    private fun fresh(p: Preset, name: String) = put(B, name, p.encode())

    // ---- the run

    fun run(): Boolean {
        say("Igualar volumes, ${if (real) "na HX Stomp" else "na pedaleira inventada (FakeUnit)"}")
        eq.device = { recorder }
        eq.notHere = { null }
        if (!real) { eq.settleMs = 0; vm.measure.notHere = { null } }
        var before: State? = null
        var wrote = false
        try {
            connect()
            val was = state("antes")
            for (slot in TEST) if (was.names[slot] != "New Preset" || Preset.decode(was.docs[slot]).blocks.isNotEmpty())
                throw Stop("a posição $slot não está vazia (\"${was.names[slot]}\"): nada foi gravado")
            before = was
            if (vm.state.value.modified) File(out, "editado-nao-salvo.hxp").writeBytes(unit { s -> s.preset().encode() })
            say("posições ${TEST.joinToString()} vazias; preset aberto ${was.preset}; 126 documentos guardados")

            wrote = true
            put(A, "PROVA A", loud.encode())
            fresh(quiet, "PROVA B")
            vm.lend(); vm.takeBack(); connect()       // the list of names, as it now is
            stereo()
            side(Equalizer.Outputs.LEFT, "Só a L")
            side(Equalizer.Outputs.RIGHT, "Só a R")
            side(Equalizer.Outputs.EACH, "L e R")
            solo()
            reverb()
            already()
            stopMidway()
            spread()
        } catch (e: Throwable) {
            failed++
            say("PAROU: ${e.message ?: e}")
            e.printStackTrace()
        } finally {
            val was = before
            if (was != null && wrote) try { giveBack(was) } catch (e: Throwable) {
                failed++
                say("NÃO DEVOLVIDO: ${e.message ?: e}. Os documentos de antes estão em ${File(out, "antes")}")
                e.printStackTrace()
            }
            made?.let { verdict(it.violations.isEmpty(), "nada que a pedaleira nunca pode receber ${it.violations.toList()}") }
            runCatching { vm.lend() }
            say("\n$passed passaram, $failed falharam, ${(System.currentTimeMillis() - began) / 1000} s, ${recorded.size} gravações em ${File(out, "wav")}")
        }
        return failed == 0
    }

    // ---- the two halves of a proof made on another device

    private fun output(p: Preset) = (p.endValues(Equalize.OUTPUT.cell)[Equalize.OUTPUT.index] as Mp.F32).value

    /** "PROVA A" and "PROVA B" into the test positions, and left there. */
    fun put(): Boolean {
        say("Presets da prova no ${TEST.joinToString(" e ")}, ${if (real) "na HX Stomp" else "na pedaleira inventada (FakeUnit)"}")
        var before: State? = null
        var wrote = false
        try {
            connect()
            val was = state("antes")
            for (slot in TEST) if (was.names[slot] != "New Preset" || Preset.decode(was.docs[slot]).blocks.isNotEmpty())
                throw Stop("a posição $slot não está vazia (\"${was.names[slot]}\"): nada foi gravado")
            before = was
            say("posições ${TEST.joinToString()} vazias; preset aberto ${was.preset}; 126 documentos guardados")
            wrote = true
            put(A, "PROVA A", loud.encode())
            put(B, "PROVA B", soloed.encode())
            val names = unit { s -> s.presetNames() }
            val dir = File(out, "posto").apply { mkdirs() }
            for ((slot, name, meant) in listOf(Triple(A, "PROVA A", loud), Triple(B, "PROVA B", soloed))) {
                val doc = stored(slot); val p = Preset.decode(doc)
                File(dir, "$slot.hxp").writeBytes(doc); File(dir, "$slot.name").writeText(names[slot])
                val lines = Equalize.lines(p).map { p.snapshots[it].name }
                say("  $slot \"${names[slot]}\": saída ${n(output(p).toDouble())} dB, snapshots ${lines.joinToString()}")
                verdict(names[slot] == name && near(output(p).toDouble(), output(meant).toDouble(), Equalize.NOTHING) &&
                    p.blocks.map { it.model } == meant.blocks.map { it.model } && (slot != B || p.snapshots[1].name == "Solo"), "$slot lido de volta como foi escrito")
            }
            unit { s -> s.select(HOME) }
            verdict(unit { s -> s.current().preset } == HOME, "preset aberto no fim: $HOME")
            left = failed == 0
        } catch (e: Throwable) {
            failed++
            say("PAROU: ${e.message ?: e}")
            e.printStackTrace()
        } finally {
            val was = before
            // half of it is no proof: the positions go back to what they were
            if (!left && was != null && wrote) try { giveBack(was) } catch (e: Throwable) {
                left = true      // whatever is there, the lock stays
                say("NÃO DEVOLVIDO: ${e.message ?: e}. Os documentos de antes estão em ${File(out, "antes")}")
            }
            end()
        }
        return failed == 0
    }

    /** The test positions empty again, if what they hold is the proof's; and the rest as [put] found it. */
    fun clear(): Boolean {
        say("Devolução do ${TEST.joinToString(" e ")}, ${if (real) "na HX Stomp" else "na pedaleira inventada (FakeUnit)"}")
        try {
            val kept = File(checkNotNull(from), "antes")
            val names = File(kept, "nomes.txt").readText().split("\n")
            val was = State(names, names.indices.map { File(kept, "%03d.hxp".format(it)).readBytes() }, File(kept, "irs.txt").readText(), HOME)
            connect()
            val there = unit { s -> s.presetNames() }
            for (slot in TEST) when {
                there[slot] == "PROVA A" || there[slot] == "PROVA B" -> put(slot, was.names[slot], was.docs[slot])
                there[slot] == "New Preset" && preset(slot).blocks.isEmpty() -> say("  posição $slot já estava vazia")
                else -> verdict(false, "posição $slot tem \"${there[slot]}\", que não é da prova: não foi tocada")
            }
            compare(was)
        } catch (e: Throwable) {
            failed++
            say("PAROU: ${e.message ?: e}")
            e.printStackTrace()
        } finally { end() }
        return failed == 0
    }

    private fun end() {
        made?.let { verdict(it.violations.isEmpty(), "nada que a pedaleira nunca pode receber ${it.violations.toList()}") }
        runCatching { vm.lend() }
        say("\n$passed passaram, $failed falharam, ${(System.currentTimeMillis() - began) / 1000} s, em $out")
    }

    private fun giveBack(was: State) {
        say("\nDevolução")
        onPlay = {}
        eq.stop()
        until("parar") { !now.busy }
        if (now.phase == Equalizer.Phase.LISTENING) { eq.back(); until("voltar") { now.phase != Equalizer.Phase.LISTENING } }
        for (slot in TEST) put(slot, was.names[slot], was.docs[slot])
        compare(was)
    }

    /** Preset [HOME], and everything against [was]. */
    private fun compare(was: State) {
        unit { s -> s.select(HOME) }
        val after = state("depois")
        for (slot in TEST) verdict(after.names[slot] == was.names[slot] && Preset.decode(after.docs[slot]).blocks.isEmpty(),
            "posição $slot vazia de novo (\"${after.names[slot]}\"${if (after.docs[slot].contentEquals(was.docs[slot])) ", idêntica byte a byte" else ", documento com diferenças que a pedaleira reescreve"})")
        val other = was.docs.indices.filter { it !in TEST && (!after.docs[it].contentEquals(was.docs[it]) || after.names[it] != was.names[it]) }
        verdict(other.isEmpty(), "as outras 124 posições idênticas ${if (other.isEmpty()) "" else "(mudaram: $other)"}")
        verdict(after.irs == was.irs, "lista de IRs igual")
        verdict(after.preset == HOME, "preset aberto no fim: ${after.preset}")
    }

    private fun stereo() {
        say("\nEstéreo: dois presets a cerca de 10 dB")
        choose(Equalizer.Outputs.TOGETHER, A, A, B)
        val heard = measure(); val a0 = heard.a; val b0 = heard.b!!
        say("  antes A: $a0\n  antes B: $b0")
        rows()
        val kept = stored(B); val reference = stored(A)
        listen(kept)
        write()
        eq.check()
        until("conferir") { now.phase == Equalizer.Phase.WRITTEN && !now.busy && now.said != null && now.said!!.id != R.string.eq_written }
        say("  conferência do app: ${words()}")
        verdict(now.said!!.id == R.string.eq_check_good, "a conferência do app aprova")
        val a1 = own(A); val b1 = own(B)
        say("  depois A: $a1\n  depois B: $b1")
        verdict(!near(a0.both, b0.both, 8.0), "antes havia diferença: ${n(a0.both - b0.both)} dB")
        verdict(near(a1.both, b1.both), "depois: ${n(a1.both - b1.both)} dB")
        verdict(stored(A).contentEquals(reference), "o seguido não foi gravado")
        verdict(vm.keptCopies().any { it.at == B && it.group?.startsWith("v") == true && it.file.readBytes().contentEquals(kept) }, "cópia guardada do 125 como era")
    }

    private fun side(outputs: Equalizer.Outputs, name: String) {
        say("\n$name")
        fresh(lopsided, "PROVA B")
        choose(outputs, A, A, B)
        val heard = measure(); val a0 = heard.a; val b0 = heard.b!!
        say("  antes A: $a0\n  antes B: $b0")
        rows()
        val kept = stored(B)
        write()
        val b1 = own(B)
        say("  depois B: $b1")
        val changedLeft = outputs != Equalizer.Outputs.RIGHT; val changedRight = outputs != Equalizer.Outputs.LEFT
        if (changedLeft) verdict(near(b1.left, a0.left), "L chegou ao de A: ${n(b0.left)} → ${n(b1.left)} (A ${n(a0.left)})")
        else verdict(near(b1.left, b0.left), "L ficou como estava: ${n(b0.left)} → ${n(b1.left)}")
        if (changedRight) verdict(near(b1.right, a0.right), "R chegou ao de A: ${n(b0.right)} → ${n(b1.right)} (A ${n(a0.right)})")
        else verdict(near(b1.right, b0.right), "R ficou como estava: ${n(b0.right)} → ${n(b1.right)}")
        verdict(vm.keptCopies().any { it.at == B && it.file.readBytes().contentEquals(kept) }, "cópia guardada como era")
    }

    private fun solo() {
        say("\nSnapshot marcado como solo (+${Equalize.SOLO_DB} dB)")
        fresh(soloed, "PROVA B")
        choose(Equalizer.Outputs.TOGETHER, A, A, B)
        eq.solo(B, 1, Equalize.SOLO_DB)
        val heard = measure()
        say("  antes A: ${heard.a}\n  antes B base: ${heard.b}\n  antes B solo: ${heard.second}")
        rows()
        write()
        val base = own(B, 0); val solo = own(B, 1)
        say("  depois B base: $base\n  depois B solo: $solo")
        verdict(near(base.both, heard.a.both), "a base chegou ao de A: ${n(base.both - heard.a.both)} dB")
        verdict(near(solo.both - base.both, Equalize.SOLO_DB.toDouble()), "o solo ficou ${n(solo.both - base.both)} dB acima")
    }

    private fun reverb() {
        say("\nReverb depois do mixer, pedindo só a L")
        fresh(after, "PROVA B")
        val kept = stored(B)
        choose(Equalizer.Outputs.LEFT, A, A, B)
        verdict(now.stays(B), "a lista já avisa que o 125 não separa L e R")
        measure()
        rows()
        now.results.notes.forEach { say("  aviso: ${Resources.getString(it.id, *it.args.toTypedArray())}") }
        verdict(now.results.plans.none { it.slot == B } && now.results.notes.any { it.id == R.string.eq_stays_joined }, "não há o que gravar no 125, e a tela diz por quê")
        verdict(stored(B).contentEquals(kept), "o preset ficou como estava")
    }

    private fun already() {
        say("\nUm que já está igual")
        fresh(equal, "PROVA B")
        val kept = stored(B)
        choose(Equalizer.Outputs.TOGETHER, A, A, B)
        val heard = measure(); val a0 = heard.a; val b0 = heard.b!!
        say("  A: $a0\n  B: $b0")
        rows()
        verdict(now.results.plans.isEmpty(), "nada a gravar (diferença ${n(a0.both - b0.both)} dB)")
        verdict(stored(B).contentEquals(kept), "o preset ficou como estava")
    }

    /** "Ouvir" on the measurement there is, before it is written. */
    private fun listen(kept: ByteArray) {
        say("  Ouvir")
        val open = unit { s -> s.current().preset }
        fun output() = unit { s -> (s.preset().endValues(Equalize.OUTPUT.cell)[Equalize.OUTPUT.index] as Mp.F32).value }
        eq.listen(now.results.rows.indexOfFirst { it.slot == B })
        until("ouvir") { now.phase == Equalizer.Phase.LISTENING && now.heard >= 0 || now.said != null }
        if (now.said != null) throw Stop("não deu para ouvir: ${words()}")
        val heard = output()
        verdict(heard > -12f, "no que toca, a saída do 125 está em ${n(heard.toDouble())} dB (guardada: -18)")
        eq.back()
        until("voltar") { now.phase == Equalizer.Phase.RESULTS }
        verdict(stored(B).contentEquals(kept), "nada foi salvo")
        verdict(unit { s -> s.current().preset } == open && vm.measure.owed.read() == null, "o preset que estava aberto voltou, sem pendência")
    }

    private fun stopMidway() {
        say("\nParar no meio")
        val kept = listOf(stored(A), stored(B))
        choose(Equalizer.Outputs.TOGETHER, A, A, B)
        unit { s -> s.select(B) }
        val input = unit { s -> s.preset().inputSource }
        val at = recorded.size + 1
        onPlay = { if (it == at) eq.stop() }
        eq.measure()
        until("parar") { !now.busy && now.said != null }
        onPlay = {}
        say("  ${words()}")
        verdict(now.phase == Equalizer.Phase.SETUP, "voltou aos passos")
        verdict(unit { s -> s.current().preset == B && s.preset().inputSource == input }, "a entrada do preset aberto voltou a ser a de antes ($input)")
        verdict(vm.measure.owed.read() == null, "nada pendente")
        verdict(stored(A).contentEquals(kept[0]) && stored(B).contentEquals(kept[1]), "nada gravado")
    }
}
