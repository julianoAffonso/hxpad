package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Equalize
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Profile
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import kotlin.math.abs
import kotlin.math.log10
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Match volumes" from the marks to the saved presets, with a made-up unit whose sound goes by the levels it holds
 * (FakeUnit.levelled): what is written is heard again here, on a unit of the test's own, and compared with what was meant.
 */
@RunWith(SystemRunner::class)
class EqualizeSessionTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 100 }
    private val st get() = vm.state.value
    private val eq get() = vm.equalizer
    private val now get() = eq.state.value
    /** the sample with nothing holding a path's level and one snapshot saved, its two paths at these */
    private fun preset(a: Float = 0f, b: Float = 0f) = FakeUnit.sample().withController(Preset.MERGE, 2, 0, Mp.F32(0f), Mp.F32(0f), Mp.F32(0f), "")
        .withNewSnapshots().withPathValue(Preset.MERGE, 0, Mp.F32(a)).withPathValue(Preset.MERGE, 2, Mp.F32(b))
    private val unit: FakeUnit by lazy {
        Demo.unit(vm.catalog, vm.settingDefs).also(Demo::more).also { u ->
            u.store(0, Demo.NAME, preset())
            u.buffer = preset()
        }
    }
    private var plays = 0
    private var onPlay: (Int) -> Unit = {}
    private val others = ArrayList<HxViewModel>()

    private fun sound(): Reamp { val inside = unit.levelled(); return object : Reamp {
        override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio { onPlay(++plays); return inside.reamp(dry, tailSeconds, stopped) }
        override fun listen(heard: (FloatArray, FloatArray) -> Boolean) = inside.listen(heard)
    } }

    /** holds a play back, as an app that was killed there; let go when the test ends */
    private val held = java.util.concurrent.CountDownLatch(1)

    @After fun end() {
        held.countDown()
        onPlay = {}
        eq.stop()
        until("over") { !now.busy }
        vm.lend(); others.forEach { it.lend() }
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, ms: Long = 60_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what ($now, ${st.link}, ${st.message})"); Thread.sleep(10) }
    }

    private fun idle(model: HxViewModel) = model.state.value.let { !it.busy && !it.working && !it.restoring && UnitWork.running.value == 0 && it.pendingPreset < 0 }

    /** [outputs]: what is chosen under "Outputs"; null: left as the screen comes */
    private fun connect(model: HxViewModel = vm, outputs: Equalizer.Outputs? = null) {
        model.equalizer.device = { sound() }
        model.equalizer.notHere = { null }
        model.equalizer.settleMs = 0
        model.measure.notHere = { null }
        model.connectTo { unit.also { it.again() } }
        until("connected") { model.state.value.link == Link.Connected && model.state.value.blocks.isNotEmpty() && idle(model) && model.state.value.names.isNotEmpty() }
        model.equalizer.open()
        outputs?.let(model.equalizer::outputs)
    }

    private fun stored(slot: Int) = Preset.decode(unit.stored[slot]!!)
    private fun documents() = unit.stored.map { it!!.copyOf() }

    /** How loud a stored preset comes out, snapshot by snapshot, worked out here and not by what is tested. */
    private fun heard(slot: Int, snapshot: Int? = null): Equalize.Heard {
        val other = FakeUnit()
        var p = stored(slot)
        if (snapshot != null && snapshot != p.snapshot) for (c in p.controllers) if (!c.bypass && c.source == 9)
            p.snapshotValue(snapshot, c.index)?.let { p = p.withPathValue(c.cell, c.param, it.first) }
        other.buffer = p.withInputSource(6)
        return Equalize.Heard.of(other.levelled().reamp(DrySignal.make(), 0.1) { false })
    }

    /** what is shown comes a moment before the work is over, and until then the next one is refused */
    private fun rest() = until("at rest") { idle(vm) }

    private fun measure(vararg slots: Int) {
        slots.forEach { eq.mark(it, true) }
        rest(); eq.measure()
        until("measured") { now.phase == Equalizer.Phase.RESULTS || now.said != null && !now.busy }
        assertEquals("${now.said}", Equalizer.Phase.RESULTS, now.phase)
    }

    private fun write() {
        rest(); eq.write()
        until("written") { now.phase == Equalizer.Phase.WRITTEN }
    }

    private fun openAgain() {
        assertEquals(0, unit.current)
        assertEquals(stored(0).inputSource, unit.buffer.inputSource)
        assertArrayEquals(Preset.decode(unit.stored[0]!!).blocks.map { it.values }.toTypedArray(), unit.buffer.blocks.map { it.values }.toTypedArray())
        assertEquals("nothing left owed", null, vm.measure.owed.read())
    }

    private val inputs by lazy { (0..3).map { stored(it).inputSource } }

    @Test fun `the left and then the right of the marked presets come out as loud as the one followed, and no other is touched`() {
        connect()
        val before = documents(); val was = inputs
        for (side in listOf(Equalizer.Outputs.LEFT, Equalizer.Outputs.RIGHT)) {
            eq.outputs(side)
            val right = side == Equalizer.Outputs.RIGHT
            val saved = documents()
            measure(0, 1, 2)
            assertArrayEquals("measuring saves nothing", saved[1], unit.stored[1])
            openAgain()
            val row = now.results.rows.first { it.slot == 1 }
            assertTrue(now.results.apart)
            assertFalse(row.joined)
            // path A was 6 dB down against the reference's 0 and B 2 dB: each gets back what it lacks
            assertEquals(if (right) 2.0 else 6.0, (if (right) row.right else row.left)!!.change.db, 0.15)
            assertEquals(listOf(1, 2), now.results.plans.map { it.slot })
            write()
            assertEquals("${now.said}", R.string.eq_written, now.said!!.id)
            val copies = vm.keptCopies().filter { it.group?.startsWith("v") == true }
            for (at in 1..2) assertTrue("a copy of $at as it was", copies.any { it.at == at && it.file.readBytes().contentEquals(saved[at]) })
            eq.cancel()
        }
        val followed = heard(0)
        for (slot in listOf(1, 2)) {
            assertEquals("L of $slot", followed.left.loudness, heard(slot).left.loudness, 0.2)
            assertEquals("R of $slot", followed.right.loudness, heard(slot).right.loudness, 0.2)
            assertEquals("the input is the preset's own again", was[slot], stored(slot).inputSource)
            // nothing but the two levels changed
            val old = Preset.decode(before[slot]); val new = stored(slot)
            assertEquals(old.blocks.map { it.values }, new.blocks.map { it.values })
            assertEquals(old.endValues(9), new.endValues(9))
            val a = old.routing(Preset.MERGE)!!.values; val b = new.routing(Preset.MERGE)!!.values
            assertEquals(listOf(a[1], a[3], a[4], a[5]), listOf(b[1], b[3], b[4], b[5]))
        }
        assertArrayEquals("the reference", before[0], unit.stored[0])
        assertArrayEquals("not marked", before[3], unit.stored[3])
        openAgain()
    }

    @Test fun `what was written is measured again and says it came out as meant`() {
        connect()
        measure(0, 1, 2)
        write()
        rest(); eq.check()
        until("checked") { now.phase == Equalizer.Phase.WRITTEN && now.said?.id != R.string.eq_written }
        assertEquals("${now.said}", R.string.eq_check_good, now.said!!.id)
        openAgain()
    }

    @Test fun `listening changes the edit buffer alone, and going back takes it away`() {
        connect(outputs = Equalizer.Outputs.LEFT)
        measure(0, 1)
        val before = documents()
        val row = now.results.rows.indexOfFirst { it.slot == 1 }
        rest(); eq.listen(row)
        until("heard") { now.heard == row }
        assertEquals(1, unit.current)
        assertEquals("the person plays their own instrument", stored(1).inputSource, unit.buffer.inputSource)
        val was = (Preset.decode(before[1]).routing(Preset.MERGE)!!.values[0] as Mp.F32).value
        assertEquals(was + 6f, (unit.buffer.routing(Preset.MERGE)!!.values[0] as Mp.F32).value, 0.15f)
        assertEquals(0, unit.saves.size)
        assertNotNull("an app killed now puts it back", vm.measure.owed.read())
        eq.back()
        until("back") { now.phase == Equalizer.Phase.RESULTS }
        before.forEachIndexed { i, b -> assertArrayEquals(b, unit.stored[i]) }
        openAgain()
    }

    @Test fun `a solo snapshot comes out above the rest, the other side stays at the base`() {
        connect(outputs = Equalizer.Outputs.LEFT)
        val right = (0..2).map { heard(3, it).right.loudness }
        eq.mark(0, true); eq.mark(3, true)
        until("its snapshots are told") { now.snapshots[3]?.size == 3 && now.choice.marks[3]!!.solos.isNotEmpty() }
        assertEquals(mapOf(2 to 3), now.choice.marks[3]!!.solos)
        measure()
        assertEquals(listOf(0, 1, 2), now.results.rows.filter { it.slot == 3 }.map { it.snapshot })
        write()
        assertEquals("${now.said}", R.string.eq_written, now.said!!.id)
        val followed = heard(0)
        for (n in 0..1) assertEquals(followed.left.loudness, heard(3, n).left.loudness, 0.2)
        assertEquals(followed.left.loudness + 3, heard(3, 2).left.loudness, 0.2)
        for (n in 0..2) assertEquals("the other side", right[n], heard(3, n).right.loudness, 0.01)
        assertTrue(stored(3).controllers.any { it.cell == Preset.MERGE && it.param == 0 && it.source == Preset.SNAPSHOT_SOURCE })
        // and what the unit itself recalls is what was meant
        eq.cancel()
        vm.selectPreset(3); until("there") { st.preset == 3 && st.target < 0 && !st.busy }
        vm.recallSnapshot(0); until("base") { unit.snapshot == 0 }
        /** what the unit would give of the preset it holds, fed by USB */
        fun now() = FakeUnit().also { it.buffer = unit.buffer.withInputSource(6) }.gains()
        val (l, r) = now()
        vm.recallSnapshot(2); until("solo") { unit.snapshot == 2 }
        assertEquals(3.0, 20 * log10((now().first / l).toDouble()), 0.2)
        assertEquals(0.0, 20 * log10((now().second / r).toDouble()), 0.2)
    }

    @Test fun `each side to its own volume in one pass, and a solo rises on the left one alone`() {
        connect(outputs = Equalizer.Outputs.EACH)
        eq.mark(0, true); eq.mark(1, true); eq.mark(3, true)
        until("told") { now.choice.marks[3]!!.solos.isNotEmpty() }
        measure(); write()
        assertEquals("${now.said}", R.string.eq_written, now.said!!.id)
        val followed = heard(0)
        for (h in listOf(heard(1), heard(3, 0), heard(3, 1))) {
            assertEquals(followed.left.loudness, h.left.loudness, 0.2)
            assertEquals(followed.right.loudness, h.right.loudness, 0.2)
        }
        assertEquals(followed.left.loudness + 3, heard(3, 2).left.loudness, 0.2)
        assertEquals("the other side stays at the base", followed.right.loudness, heard(3, 2).right.loudness, 0.2)
    }

    @Test fun `with each side asked for, a preset whose sides are not apart stays as it is`() {
        unit.store(2, "Mixed", preset(-6f, -6f).withPathValue(Preset.MERGE, 3, Mp.F32(0.6f)))
        connect(outputs = Equalizer.Outputs.EACH)
        val docs = documents()
        eq.reference(0); eq.mark(1, true); eq.mark(2, true)
        until("read") { now.ways.size == 2 }
        assertEquals(1, now.count)
        measure()
        assertEquals(R.string.eq_stays_joined, now.results.rows.single { it.slot == 2 }.alone!!.id)
        assertEquals(listOf(1), now.results.plans.map { it.slot })
        write()
        assertArrayEquals(docs[2], unit.stored[2])
    }

    @Test fun `one change for both outputs goes to the output block`() {
        connect(outputs = null)
        assertEquals("stereo unless asked", Equalizer.Outputs.TOGETHER, now.choice.outputs)
        val balance = heard(1).let { it.left.loudness - it.right.loudness }
        measure(0, 1)
        assertTrue(now.results.rows.all { it.joined })
        val before = stored(1)
        write()
        assertEquals(before.routing(Preset.MERGE)!!.values, stored(1).routing(Preset.MERGE)!!.values)
        assertTrue(before.endValues(9)[1] != stored(1).endValues(9)[1])
        assertEquals(heard(0).both.loudness, heard(1).both.loudness, 0.2)
        assertEquals("the balance between L and R", balance, heard(1).let { it.left.loudness - it.right.loudness }, 0.01)
    }

    /** what each output of a saved preset is to give after the choice of one of them: the chosen as the reference, the other as before */
    private fun onlyOne(which: Equalizer.Outputs) {
        connect()
        eq.outputs(which)
        val right = which == Equalizer.Outputs.RIGHT
        fun chosen(h: Equalize.Heard) = if (right) h.right else h.left
        fun other(h: Equalize.Heard) = if (right) h.left else h.right
        val before = (0..2).map { heard(it) }; val docs = documents()
        measure(0, 1, 2)
        val row = now.results.rows.first { it.slot == 1 }
        val kept = if (right) row.left!! else row.right!!
        assertTrue(kept.stays); assertEquals(0.0, kept.change.db, 0.0)
        rest(); eq.listen(now.results.rows.indexOf(row))
        until("heard") { now.heard >= 0 }
        val listened = unit.buffer.routing(Preset.MERGE)!!.values
        val stored = Preset.decode(docs[1]).routing(Preset.MERGE)!!.values
        val (mine, theirs) = if (right) 2 to 0 else 0 to 2
        assertTrue(listened[mine] != stored[mine]); assertEquals(stored[theirs], listened[theirs])
        eq.back(); until("back") { now.phase == Equalizer.Phase.RESULTS }
        write()
        assertEquals("${now.said}", R.string.eq_written, now.said!!.id)
        for (slot in 1..2) {
            assertEquals(chosen(before[0]).loudness, chosen(heard(slot)).loudness, 0.2)
            assertEquals("the other side", other(before[slot]).loudness, other(heard(slot)).loudness, 0.01)
            assertEquals(Preset.decode(docs[slot]).routing(Preset.MERGE)!!.values[theirs], stored(slot).routing(Preset.MERGE)!!.values[theirs])
            assertEquals(Preset.decode(docs[slot]).endValues(9), stored(slot).endValues(9))
        }
        rest(); eq.check()
        until("checked") { now.phase == Equalizer.Phase.WRITTEN && now.said?.id != R.string.eq_written }
        assertEquals("${now.said}", R.string.eq_check_good, now.said!!.id)
        openAgain()
    }

    @Test fun `only the left output is matched, and the right one is never written`() = onlyOne(Equalizer.Outputs.LEFT)

    @Test fun `only the right output is matched, and the left one is never written`() = onlyOne(Equalizer.Outputs.RIGHT)

    @Test fun `one side changes that side's Mixer level, stereo the output block`() {
        connect()
        measure(0, 1)
        assertEquals(setOf(Equalize.OUTPUT), now.results.plans.single().values.keys)
        eq.outputs(Equalizer.Outputs.LEFT)
        assertEquals(setOf(Equalize.Level(Preset.MERGE, 0)), now.results.plans.single().values.keys)
        eq.outputs(Equalizer.Outputs.RIGHT)
        assertEquals(setOf(Equalize.Level(Preset.MERGE, 2)), now.results.plans.single().values.keys)
        eq.outputs(Equalizer.Outputs.EACH)
        assertEquals(setOf(Equalize.Level(Preset.MERGE, 0), Equalize.Level(Preset.MERGE, 2)), now.results.plans.single().values.keys)
    }

    @Test fun `a reverb after the mixer keeps a preset from one side, and stereo still reaches it`() {
        unit.store(2, "Wide", preset(-6f, -6f).withRoutingPosition(Preset.MERGE, 8))
        connect(outputs = Equalizer.Outputs.LEFT)
        val docs = documents()
        eq.reference(0); eq.mark(1, true); eq.mark(2, true)
        until("read") { now.ways.size == 2 }
        assertEquals(Equalize.Joined.AFTER, now.ways[2]!!.why)
        assertEquals(1, now.count)
        measure()
        assertEquals("it is not played", 2, plays)
        assertEquals(R.string.eq_stays_joined, now.results.rows.single { it.slot == 2 }.alone!!.id)
        assertEquals(listOf(1), now.results.plans.map { it.slot })
        write()
        assertArrayEquals(docs[2], unit.stored[2])
        eq.cancel(); eq.outputs(Equalizer.Outputs.TOGETHER)
        assertEquals(2, now.count)
        measure()
        assertTrue(2 in now.results.plans.map { it.slot })
    }

    @Test fun `a preset already as loud, as far as a measurement tells, is not written`() {
        unit.store(1, "Near", preset(-0.7f, -0.7f))
        unit.store(2, "Far", preset(-1.5f, -1.5f))
        connect()
        val docs = documents()
        measure(0, 1, 2)
        val near = now.results.rows.single { it.slot == 1 }
        assertEquals("$near", 0.0, near.left!!.change.db, 0.0)
        assertFalse(near.changes)
        assertEquals(listOf(2), now.results.plans.map { it.slot })
        write()
        assertArrayEquals(docs[1], unit.stored[1])
    }

    @Test fun `a solo asked for is raised however small, its preset written`() {
        var three = preset()
        listOf("Acoustic", "Electric", "Solo").forEachIndexed { n, name -> three = three.withSnapshotVisited(n).withSnapshotName(n, name) }
        unit.store(3, "Three", three)
        connect()
        eq.mark(0, true); eq.mark(3, true)
        until("told") { now.choice.marks[3]!!.solos.isNotEmpty() }
        eq.solo(3, 2, 1)
        measure()
        assertEquals(1.0, now.results.rows.single { it.slot == 3 && it.boost == 1 }.left!!.change.db, 0.15)
        assertEquals(listOf(3), now.results.plans.map { it.slot })
    }

    @Test fun `what was chosen and the instruments are kept, and read back by the next one`() {
        connect()
        eq.add("Strong"); eq.add("Soft")
        eq.read(now.instruments[0].id)
        until("read") { now.reading == null && now.instruments[0].strength != null }
        fun next() = HxViewModel(app).also { others += it }.equalizer.also { it.open() }.state.value
        eq.outputs(Equalizer.Outputs.RIGHT)
        assertEquals("on its own, too", Equalizer.Outputs.RIGHT, next().choice.outputs)
        eq.safe(true); eq.mark(1, true)
        val found = next()
        assertEquals(now.instruments, found.instruments)
        assertEquals(Equalizer.Outputs.RIGHT, found.choice.outputs)
        assertTrue(found.choice.safe)
        assertEquals("the ticked presets are not kept", emptyMap<Int, Equalizer.Mark>(), found.choice.marks)
        // following a preset again is kept too
        eq.reference(1)
        assertFalse(next().choice.safe)
    }

    @Test fun `what is kept and no longer makes sense is as if never kept`() {
        fun next() = HxViewModel(app).also { others += it }.equalizer.also { it.open() }.state.value
        fun kept(outputs: String, instruments: String) = app.kept("equalize").edit().putString("outputs", outputs).putString("safe", "perhaps").putString("instruments", instruments).apply()
        for (bad in listOf("{", "[{}]", """[{"id":1,"name":" "}]""", """[{"id":0,"name":"A"}]""", """[{"id":1,"name":"A"},{"id":1,"name":"B"}]""")) {
            kept("BOTH", bad)
            val found = next()
            assertEquals(bad, Equalizer.Outputs.TOGETHER, found.choice.outputs)
            assertFalse(found.choice.safe)
            assertEquals(bad, emptyList<Equalizer.Instrument>(), found.instruments)
        }
        // a reading whose take is gone is no reading
        kept("LEFT", """[{"id":7,"name":"A","strength":-20}]""")
        assertEquals(listOf(Equalizer.Instrument(7, "A")), next().instruments)
    }

    @Test fun `the demonstration neither reads nor writes what is kept`() {
        app.kept("equalize").edit().putString("outputs", "RIGHT").putBoolean("safe", true).putString("instruments", """[{"id":1,"name":"Mine"}]""").apply()
        val before = app.kept("equalize").all.toMap()
        vm.connectDemo()
        until("connected") { st.link == Link.Connected && st.names.isNotEmpty() && idle(vm) }
        eq.open()
        assertEquals(Equalizer.Outputs.TOGETHER, now.choice.outputs)
        assertFalse(now.choice.safe)
        assertEquals(2, now.instruments.size)
        assertFalse(now.instruments.any { it.name == "Mine" })
        eq.add("Made up"); eq.outputs(Equalizer.Outputs.LEFT); eq.safe(false)
        assertEquals(before, app.kept("equalize").all.toMap())
        vm.leaveDemo()
    }

    @Test fun `a device whose USB drops the sound is told so, and nothing is changed`() {
        connect()
        val before = documents()
        eq.device = { object : Reamp { override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio = throw Reamp.Failed(Reamp.Problem.USB) } }
        listOf(0, 1).forEach { eq.mark(it, true) }
        rest(); eq.measure()
        until("said") { now.said != null && !now.busy }
        assertEquals(R.string.measure_usb_failed, now.said!!.id)
        before.forEachIndexed { i, b -> assertArrayEquals("$i", b, unit.stored[i]) }
        openAgain()
    }

    @Test fun `with one output asked for, a preset that would move both is left as it is and says why`() {
        unit.store(1, "One path", FakeUnit.empty())
        unit.store(2, "Mixed", preset(-6f, -6f).withPathValue(Preset.MERGE, 3, Mp.F32(0.6f)))
        connect()
        eq.outputs(Equalizer.Outputs.LEFT)
        val docs = documents()
        measure(0, 1, 2)
        assertEquals(emptyList<Int>(), now.results.plans.map { it.slot })
        assertEquals(R.string.eq_stays_joined, now.results.rows.first { it.slot == 1 }.alone?.id)
        assertEquals(R.string.eq_stays_joined, now.results.rows.first { it.slot == 2 }.alone!!.id)
        assertTrue(now.results.rows.filter { it.slot > 0 }.all { it.left?.stays != false && it.right?.stays != false })
        rest(); eq.write()
        assertEquals(Equalizer.Phase.RESULTS, now.phase)
        docs.forEachIndexed { i, b -> assertArrayEquals(b, unit.stored[i]) }
    }

    @Test fun `the list says which presets cannot be separated, before anything sounds, and they are not counted`() {
        unit.store(1, "One path", FakeUnit.empty())
        connect()
        val open = unit.current; val docs = documents()
        eq.mark(0, true)
        for (slot in 0..2) eq.look(slot)
        until("read") { now.ways.keys.containsAll(listOf(0, 1, 2)) }
        assertEquals(null, now.ways[0]!!.why)
        assertEquals(Equalize.Joined.ONE_PATH, now.ways[1]!!.why)
        assertEquals(open, unit.current); assertEquals(0, plays); assertEquals(0, unit.saves.size)
        eq.mark(1, true); eq.mark(2, true)
        assertEquals("in stereo every one is matched", 3, now.count)
        eq.outputs(Equalizer.Outputs.LEFT)
        assertEquals(2, now.count)
        assertTrue(now.stays(1)); assertFalse(now.stays(2))
        measure()
        assertEquals("the one left is not played", 2, plays)
        assertEquals(R.string.eq_stays_joined, now.results.rows.single { it.slot == 1 }.alone!!.id)
        write()
        assertArrayEquals(docs[1], unit.stored[1])
    }

    @Test fun `a preset changed after it was read is read again, and the measurement goes by what it holds then`() {
        connect()
        eq.outputs(Equalizer.Outputs.LEFT)
        eq.mark(0, true); eq.mark(1, true)
        until("read") { now.ways.size == 2 }
        assertEquals(2, now.count)
        // saved over on the unit, in the meantime: the screen is opened again
        unit.store(1, "Now one path", FakeUnit.empty())
        eq.open()
        until("read again") { now.ways[1]?.why == Equalize.Joined.ONE_PATH }
        assertEquals(1, now.count)
        // and changed back with the screen open: what the list says is old, the measurement is not
        unit.store(1, "Two again", preset(-6f, -2f))
        measure()
        assertEquals(null, now.ways[1]!!.why)
        assertEquals(null, now.results.rows.single { it.slot == 1 }.alone)
    }

    @Test fun `a followed preset that cannot be separated is played, and is left as it is`() {
        unit.store(2, "Mixed", preset(-6f, -6f).withPathValue(Preset.MERGE, 3, Mp.F32(0.6f)))
        connect()
        eq.outputs(Equalizer.Outputs.LEFT)
        eq.reference(2); eq.mark(1, true); eq.mark(2, true)
        val docs = documents()
        measure()
        assertEquals(2, plays)
        assertEquals(R.string.eq_stays_joined, now.results.rows.single { it.slot == 2 }.alone!!.id)
        assertEquals(listOf(1), now.results.plans.map { it.slot })
        write()
        assertArrayEquals(docs[2], unit.stored[2])
    }

    @Test fun `a chosen side that gives no sound leaves the preset, and a reference silent there gives way to the safe level`() {
        unit.store(1, "No right", preset(0f, -60f))
        connect()
        eq.outputs(Equalizer.Outputs.RIGHT)
        measure(0, 1)
        assertEquals(R.string.eq_side_silent, now.results.rows.first { it.slot == 1 }.alone?.id)
        assertTrue(now.results.plans.none { it.slot == 1 })
        eq.cancel()
        eq.reference(1); eq.mark(0, true); eq.mark(1, true)
        measure()
        assertTrue("${now.results.notes}", now.results.notes.any { it.id == R.string.eq_reference_silent })
        assertTrue(now.results.rows.filter { it.slot == 0 }.all { it.goalRight <= Equalize.SAFE_LOUDNESS })
    }

    @Test fun `a solo rises on the one output asked for, and the safe level counts that side alone`() {
        connect()
        eq.outputs(Equalizer.Outputs.RIGHT)
        eq.safe(true)
        eq.mark(3, true)
        until("told") { now.choice.marks[3]!!.solos.isNotEmpty() }
        val before = (0..2).map { heard(3, it) }
        measure(); write()
        val after = (0..2).map { heard(3, it) }
        assertEquals(after[0].right.loudness + 3, after[2].right.loudness, 0.2)
        assertTrue(after.all { it.right.peak <= -5.8 })
        for (n in 0..2) assertEquals(before[n].left.loudness, after[n].left.loudness, 0.01)
    }

    @Test fun `a rise that would distort is held at the ceiling and said`() {
        // the one followed is loud, 2 dB under full scale: a solo 3 dB above it has no room
        var loud = preset()
        unit.store(0, Demo.NAME, loud)
        val level = (loud.endValues(9)[1] as Mp.F32).value
        val peak = heard(0).let { maxOf(it.left.peak, it.right.peak) }
        loud = loud.withPathValue(9, 1, Mp.F32(level + (-2.0 - peak).toFloat()))
        unit.store(0, Demo.NAME, loud)
        var three = loud
        listOf("Acoustic", "Electric", "Solo").forEachIndexed { n, name -> three = three.withSnapshotVisited(n).withSnapshotName(n, name) }
        unit.store(3, "Acoustic+Electric", three)
        unit.buffer = loud
        connect(outputs = Equalizer.Outputs.LEFT)
        eq.mark(0, true); eq.mark(3, true)
        until("told") { now.choice.marks[3]!!.solos.isNotEmpty() }
        val room = Equalize.CEILING - heard(3, 2).left.peak
        measure()
        val row = now.results.rows.first { it.slot == 3 && it.boost == 3 }
        assertEquals("$row", Equalize.Limit.CLIP, row.left!!.change.limit)
        assertEquals(3.0, row.left!!.change.wanted, 0.3)
        assertEquals(room, row.left!!.change.db, 0.15)
        write()
        val out = heard(3, 2)
        assertTrue("${out.left.peak} ${out.right.peak}", out.left.peak <= -0.9 && out.right.peak <= -0.9)
        assertTrue(out.left.peak > -1.5 || out.right.peak > -1.5)
    }

    @Test fun `a preset that distorts is heard turned down and comes into the headroom`() {
        unit.store(2, "Too loud", preset().withPathValue(9, 1, Mp.F32(20f)))
        connect(outputs = Equalizer.Outputs.LEFT)
        measure(0, 2)
        val row = now.results.rows.first { it.slot == 2 }
        assertEquals("${now.results.notes}", -26.0, row.left!!.change.db, 0.3)
        write()
        assertEquals(heard(0).left.loudness, heard(2).left.loudness, 0.3)
    }

    @Test fun `the safe level leaves headroom`() {
        connect(outputs = Equalizer.Outputs.LEFT)
        eq.safe(true)
        measure(0, 1, 2)
        write()
        val all = (0..2).map { heard(it) }
        assertTrue(all.all { it.left.peak <= -5.8 && it.right.peak <= -5.8 })
        for (h in all) { assertEquals(all[0].left.loudness, h.left.loudness, 0.2) }
    }

    @Test fun `a volume the pedal holds is left alone and said`() {
        val held = stored(1).let { p -> p.withController(Preset.MERGE, 0, 1, Mp.F32(-20f), Mp.F32(0f), p.routing(Preset.MERGE)!!.values[0], "Level") }
        unit.store(1, "Pedal", held)
        connect(outputs = Equalizer.Outputs.LEFT)
        val before = documents()
        measure(0, 1, 2)
        assertTrue("${now.results.notes}", now.results.notes.any { it.id == R.string.eq_held_pedal })
        assertEquals(listOf(2), now.results.plans.map { it.slot })
        write()
        assertArrayEquals(before[1], unit.stored[1])
    }

    @Test fun `stopped in the middle, everything is as it was`() {
        connect()
        val before = documents()
        onPlay = { if (it == 2) eq.stop() }
        eq.mark(0, true); eq.mark(1, true); eq.mark(2, true)
        rest(); eq.measure()
        until("stopped") { !now.busy && now.said != null }
        assertEquals(Equalizer.Phase.SETUP, now.phase)
        assertEquals(R.string.eq_stopped, now.said!!.id)
        assertEquals(2, plays)
        before.forEachIndexed { i, b -> assertArrayEquals(b, unit.stored[i]) }
        openAgain()
    }

    @Test fun `the cable pulled in the middle, the input is put back when the unit returns`() {
        connect()
        val was = inputs
        onPlay = { if (it == 2) { unit.pulled = true } }
        eq.mark(0, true); eq.mark(1, true)
        rest(); eq.measure()
        until("failed") { !now.busy && now.said != null }
        assertEquals(Equalizer.Phase.SETUP, now.phase)
        assertEquals("the unit still holds the input of the measurement", 6, unit.buffer.inputSource)
        assertNotNull(vm.measure.owed.read())
        onPlay = {}
        until("lost") { st.link != Link.Connected }
        unit.pulled = false
        connect()
        until("put back") { unit.buffer.inputSource == was[unit.current] && vm.measure.owed.read() == null }
    }

    @Test fun `the app killed in the middle, the next one puts the input back`() {
        connect()
        val was = inputs
        val reached = java.util.concurrent.CountDownLatch(1)
        onPlay = { if (it == 2) { reached.countDown(); held.await() } }
        eq.mark(0, true); eq.mark(1, true)
        rest(); eq.measure()
        assertTrue(reached.await(30, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(6, unit.buffer.inputSource)
        // as if the program had ended: the session is gone and nothing of it runs on
        vm.lend()
        UnitWork.end()
        val next = HxViewModel(app).quick().also { others += it }
        connect(next)
        until("put back") { unit.buffer.inputSource == was[unit.current] && next.measure.owed.read() == null }
    }

    @Test fun `a save refused stops there, and says which were saved and which not`() {
        connect()
        measure(0, 1, 2)
        val before = documents()
        unit.after = { service, command -> if (service == 6 && command == 0x47) unit.refuse[6 to 0x47] = 2L to -3L }
        write()
        assertEquals("${now.said}", R.string.eq_write_stopped, now.said!!.id)
        assertEquals(listOf("001", "002"), now.said!!.args.drop(1))
        assertFalse(before[1].contentEquals(unit.stored[1]))
        assertArrayEquals(before[2], unit.stored[2])
        openAgain()
    }

    @Test fun `every copy is made before the first preset is written`() {
        connect()
        measure(0, 1, 2)
        val before = documents()
        unit.refuse[6 to 0x47] = 2L to -3L
        write()
        assertEquals("${now.said}", R.string.eq_write_stopped, now.said!!.id)
        before.forEachIndexed { i, b -> assertArrayEquals(b, unit.stored[i]) }
        val copies = vm.keptCopies().filter { it.group?.startsWith("v") == true }
        assertEquals("that of the one never reached too", setOf(1, 2), copies.map { it.at }.toSet())
        openAgain()
    }

    @Test fun `a preset changed since it was measured is not written over`() {
        connect()
        measure(0, 1, 2)
        unit.store(2, "Changed", preset().withPathValue(9, 1, Mp.F32(-3f)))
        val before = documents()
        write()
        assertEquals(R.string.eq_write_stopped, now.said!!.id)
        before.forEachIndexed { i, b -> assertArrayEquals("nothing was written: the copies are made first", b, unit.stored[i]) }
    }

    @Test fun `edits not saved are asked about before the preset is left`() {
        connect()
        vm.setEndValue(HxViewModel.OUT, 1, Mp.F32(-4f))
        until("edited") { st.modified && (unit.buffer.endValues(9)[1] as Mp.F32).value == -4f }
        eq.mark(0, true); eq.mark(1, true)
        rest(); eq.measure()
        until("asked") { now.asking }
        assertEquals(0, unit.current)
        assertEquals(-4f, (unit.buffer.endValues(9)[1] as Mp.F32).value)
        assertEquals(0, plays)
        rest(); eq.answer(null)
        assertEquals(Equalizer.Phase.SETUP, now.phase)
        rest(); eq.measure(); until("asked again") { now.asking }
        rest(); eq.answer(false)
        until("measured") { now.phase == Equalizer.Phase.RESULTS }
        assertTrue(vm.keptCopies().any { it.kind == Kept.EDITS })
    }

    @Test fun `edits saved at the question are in the preset that is measured`() {
        connect()
        vm.setEndValue(HxViewModel.OUT, 1, Mp.F32(-4f))
        until("edited") { st.modified && (unit.buffer.endValues(9)[1] as Mp.F32).value == -4f }
        eq.mark(0, true); eq.mark(1, true)
        rest(); eq.measure(); until("asked") { now.asking }
        rest(); eq.answer(true)
        until("measured") { now.phase == Equalizer.Phase.RESULTS }
        assertEquals(-4f, (stored(0).endValues(9)[1] as Mp.F32).value)
        openAgain()
    }

    @Test fun `an instrument is read from the person's playing, kept, and its presets are played that`() {
        connect()
        eq.add("Strong"); eq.add("Soft")
        val (a, b) = now.instruments.map { it.id }
        eq.read(a)
        until("read") { now.reading == null && now.instruments.first().strength != null }
        assertEquals(Profile.loudness(Audio(listOf(DrySignal.make()))), now.instruments.first().strength!!, 1.0)
        // a second app finds it
        val other = HxViewModel(app).also { others += it }
        other.equalizer.open()
        assertEquals(listOf("Strong", "Soft"), other.equalizer.state.value.instruments.map { it.name })
        assertNotNull(other.equalizer.state.value.instruments.first().strength)
        eq.mark(0, true); eq.mark(1, true); eq.instrument(1, b)
        measure()
        assertEquals(listOf(a, b), now.results.rows.map { it.instrument })
    }

    @Test fun `the demonstration runs whole, with its made-up sound`() {
        vm.equalizer.settleMs = 0
        vm.connectDemo()
        until("connected") { st.link == Link.Connected && st.names.isNotEmpty() && idle(vm) }
        eq.open()
        assertEquals(2, now.instruments.size)
        eq.read(now.instruments[0].id)
        until("read") { now.reading == null && now.instruments[0].strength != null }
        measure(0, 1, 2, 3)
        assertTrue(now.results.plans.isNotEmpty())
        write()
        assertEquals("${now.said}", R.string.eq_written, now.said!!.id)
        vm.leaveDemo()
    }

    @Test fun `through a bridge nothing sounds, and the screen says what to do`() {
        connect()
        eq.add("Mine"); eq.mark(0, true); eq.mark(1, true)
        measure()
        eq.cancel()
        eq.mark(0, true); eq.mark(1, true)
        vm.measure.away = { true }
        assertTrue(eq.elsewhere)
        assertEquals(R.string.eq_elsewhere, eq.barred()!!.id)
        eq.viaBoard = { true }
        assertEquals(R.string.eq_bridge, eq.barred()!!.id)
        plays = 0
        eq.read(now.instruments[0].id)
        assertEquals(null, now.reading)
        rest(); eq.measure()
        assertEquals(Equalizer.Phase.SETUP, now.phase)
        eq.open()
        assertEquals(listOf("Mine"), now.instruments.map { it.name })
        assertFalse("still offered", eq.never)
        assertEquals(0, plays)
        vm.measure.away = { false }
    }

    @Test fun `what cannot measure says why`() {
        connect()
        eq.notHere = { R.string.measure_no_windows }
        assertEquals(R.string.measure_no_windows, eq.barred()!!.id)
        assertTrue(eq.never)
        eq.mark(0, true); rest(); eq.measure()
        assertEquals(Equalizer.Phase.SETUP, now.phase)
        assertEquals(0, plays)
        eq.notHere = { null }
    }
}
