package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.io.File
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** What an assistant may read and rearrange of the stored presets and User IRs, over the tools themselves, the made-up unit and a person who answers. */
@RunWith(SystemRunner::class)
class AssistantStoredTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val sample = FakeUnit.snapshotSample()
    private val knob = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }.cell
    private val unit: FakeUnit by lazy {
        Demo.unit(vm.catalog, vm.settingDefs).also { u ->
            // a unit with all nine snapshots, so that what is moved is compared with every one of them
            u.hxtra(); u.moreSnapshots = true; u.nineSnapshots = true
            u.store(1, "Six", u.nine(sample, emptyMap(), mapOf(Triple(1, knob, 0) to Mp.F32(0.25f), Triple(4, knob, 0) to Mp.F32(0.75f)), listOf("", "Solo", "", "", "Lead", "")))
            u.store(2, "Two", sample.withoutBlock(sample.blocks.first().cell))
            u.store(3, "Three", sample.withoutBlock(sample.blocks.last().cell))
            for (n in 0..2) u.irs[n] = "Ir ${n + 1}" to samples(n + 1)
        }
    }
    private var askMs = 20_000L
    private val assistant: Assistant by lazy {
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { made }, by, 5000, askMs = askMs, who = id) }, listOf(0))
        made.set(true)
        made
    }

    init { app.kept("assistant").edit().clear().commit(); folder().deleteRecursively() }

    @After fun end() {
        assistant.close(); vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun samples(n: Int) = ByteArray(8192) { i -> if (i % 4 == 3) 0x3c else if (i % 4 == 2) n.toByte() else 0 }
    private fun folder() = File(app.filesDir, "replaced")
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${st.message} ${st.notice})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() && !st.busy }; unit.calls.clear() }
    private fun ok(tool: String, vararg args: Pair<String, Any>): JSONObject {
        val out = AssistantTools(vm, { assistant }, "Claude", 30_000, askMs = askMs).through(tool, JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } })
        assertTrue("$out", out.optString("state", Job.DONE) == Job.DONE)
        return out
    }
    private fun refused(tool: String, vararg args: Pair<String, Any>): String = try { fail("$tool was not refused: ${ok(tool, *args)}"); "" } catch (e: Refused) { e.message.orEmpty() }
    private fun steps(vararg s: String): Pair<String, Any> = "steps" to JSONArray(s.map { line ->
        // "move 1 3", "rename 2 New name", "delete 4"
        val w = line.split(' ', limit = 3)
        JSONObject().put("op", w[0]).put(if (ir) "slot" else "preset", w[1].toInt()).also { o ->
            if (w[0] == "rename") o.put("name", w[2]) else if (w.size > 2) o.put("to", w[2].toInt())
        }
    })
    private var ir = false
    private fun irSteps(vararg s: String): Pair<String, Any> { ir = true; return steps(*s) }

    private fun person(yes: Boolean = true, before: (Ask.Plan) -> Unit = {}): () -> Ask.Plan {
        var seen: Ask.Plan? = null
        val t = thread {
            val end = System.currentTimeMillis() + 20_000
            while (assistant.asked !is Ask.Plan && System.currentTimeMillis() < end) Thread.sleep(5)
            (assistant.asked as? Ask.Plan)?.let { seen = it; before(it); assistant.reply(vm, it, yes) }
        }
        return { t.join(); checkNotNull(seen) { "nothing was asked" } }
    }
    private fun writes() = unit.calls.filter { it.service == FakeUnit.EDITOR && it.command in listOf(0x14, 0x15, 0x47) ||
        it.service == FakeUnit.LIBRARIAN && it.command in listOf(0x06, 0x09, 0x0a, 0x0f) }
    private fun nothingWritten() = assertEquals("written", emptyList<FakeUnit.Call>(), writes())
    private fun kept(named: String) = folder().listFiles().orEmpty().filter { it.name.startsWith(named) }.also { assertEquals("$named in ${folder().list()?.toList()}", 1, it.size) }[0].readBytes()
    private class Was(val names: List<String>, val docs: List<ByteArray>)
    private fun was() = Was(unit.names.toList(), unit.stored.map { it!! })
    private fun holds(at: Int, was: Was, from: Int) {
        assertEquals("name at $at", was.names[from], unit.names[at])
        assertArrayEquals("the whole preset at $at, its nine snapshots included", was.docs[from], unit.stored[at])
    }
    private fun empty(at: Int) { assertEquals("New Preset", unit.names[at]); assertTrue(Preset.decode(unit.stored[at]!!).blocks.isEmpty()) }

    // ---- reading

    @Test fun `a stored preset is read without being opened`() {
        connect()
        val o = ok("read_preset", "number" to 1)
        assertEquals("Six", o.getString("name"))
        assertFalse(o.getBoolean("open")); assertFalse(o.getBoolean("empty")); assertTrue(o.getBoolean("has_snapshots_from_4_up"))
        assertEquals(sample.blocks.size, o.getJSONArray("blocks").length())
        assertTrue(o.getJSONArray("blocks").getJSONObject(0).getJSONArray("values").length() > 0)
        assertTrue(ok("read_preset", "number" to 9).getBoolean("empty"))
        assertEquals(0, st.preset)
        nothingWritten()
    }

    // ---- presets

    @Test fun `several steps are one question, done in order and read back, with what is replaced kept`() {
        connect(); val was = was()
        val asked = person { nothingWritten() }
        val o = ok("arrange_presets", steps("rename 3 Drei", "copy 2 8", "move 1 3", "swap 0 9", "delete 2"))
        val q = asked()
        assertEquals(5, q.steps.size)
        assertTrue(q.steps.toString(), "Drei" in q.steps[0] && "Six" in q.steps[2])
        // 1 Six moved to 3: Two came to 1, Drei to 2, and was then deleted
        assertTrue(q.loses.toString(), q.loses.size == 1 && "Three" in q.loses[0])
        assertTrue(q.copy)
        holds(8, was, 2); holds(3, was, 1); holds(1, was, 2); holds(9, was, 0); empty(0); empty(2)
        // what was deleted, under the name it had by then; Six only moved, so it is lost by nothing and copied by nothing
        assertArrayEquals(was.docs[3], kept("preset-002-Drei"))
        assertEquals(listOf("preset-002-Drei.hxp"), folder().list()!!.filter { !it.startsWith(".") })
        assertEquals("the open preset is followed", 9, o.getJSONObject("open_preset").getInt("number"))
        assertEquals(5, o.getJSONArray("done").length())
        assertTrue(o.getJSONArray("copies").length() > 0)
    }

    @Test fun `a long name is shortened and said`() {
        connect()
        val asked = person(); val o = ok("arrange_presets", steps("rename 2 Ação com um nome enorme")); asked()
        assertEquals("Acao com um nome", unit.names[2])
        assertTrue(o.getString("name_note").contains("Acao com um nome"))
    }

    @Test fun `edits not saved are in the question and kept`() {
        connect()
        vm.setOn(st.blocks.first().cell, !st.blocks.first().on); until("edited") { st.modified && !st.busy }
        val asked = person(); ok("arrange_presets", steps("copy 2 8")); val q = asked()
        assertTrue(q.loses.toString(), q.loses.any { "not saved" in it })
        assertTrue(Preset.decode(kept("edits-000")).blocks.isNotEmpty())
        assertEquals(0, st.preset)
    }

    @Test fun `a no, no answer and a change during the question write nothing`() {
        connect(); val was = was()
        val no = person(false); assertTrue("did not say yes" in refused("arrange_presets", steps("delete 2"))); no()
        nothingWritten()
        val meanwhile = person { unit.store(2, "Changed", sample) }
        val said = refused("arrange_presets", steps("delete 2", "swap 1 3")); meanwhile()
        assertTrue(said, "changed while" in said)
        nothingWritten(); holds(1, was, 1); holds(3, was, 3)
        askMs = 300
        assertTrue("did not answer" in refused("arrange_presets", steps("swap 1 3")))
        nothingWritten(); assertEquals(null, assistant.asked)
    }

    @Test fun `what cannot be done is said before anything is asked`() {
        connect()
        for ((step, says) in listOf("delete 9" to "empty already", "swap 2 2" to "same place", "copy 9 2" to "use delete", "delete 500" to "from 0 to"))
            assertTrue(step, says in refused("arrange_presets", steps("rename 2 Fine", step)))
        assertTrue("needs \"to\"" in refused("arrange_presets", steps("move 2")))
        // one that cannot be read counts as taken
        unit.stored[5] = ByteArray(100)
        assertTrue("could not be read" in refused("arrange_presets", steps("copy 2 5")))
        assertTrue("could not be read" in refused("read_preset", "number" to 5))
        assertEquals(null, assistant.asked); nothingWritten()
    }

    @Test fun `a position the unit does not let be read counts as taken, for the steps that touch it alone`() {
        connect(); unit.unreadable += 5
        assertEquals("Position 005 could not be read.", refused("read_preset", "number" to 5))
        for (step in listOf("copy 2 5", "delete 5", "move 2 6")) assertTrue(step, "005 could not be read, so it counts as taken" in refused("arrange_presets", steps(step)))
        nothingWritten()
        // its name is changed, as the screen allows, and checked by the name; what does not touch it goes on
        val asked = person(); ok("arrange_presets", steps("rename 5 Mine", "copy 2 8")); asked()
        assertEquals("Mine", unit.names[5]); assertEquals("Two", unit.names[8])
        assertEquals(Link.Connected, st.link)
    }

    @Test fun `a position with no document is renamed, and not written over`() {
        connect(); unit.stored[6] = null
        assertTrue("gave no preset" in refused("read_preset", "number" to 6))
        assertTrue("gave no preset" in refused("arrange_presets", steps("copy 2 6")))
        nothingWritten()
        val asked = person(); ok("arrange_presets", steps("rename 6 Mine")); asked()
        assertEquals("Mine", unit.names[6])
    }

    @Test fun `it stops at the first step that fails, and says what was done`() {
        connect(); val was = was()
        unit.savesKept = 1
        val asked = person(); val said = refused("arrange_presets", steps("copy 2 8", "copy 3 9", "rename 2 Never")); asked()
        assertTrue(said, "Stopped at step 2 of 3" in said && "Done: copy 002 to 008" in said && "Not done: rename 002" in said && "kept by HXpad" !in said)
        holds(8, was, 2); assertEquals("New Preset", unit.names[9]); assertEquals("Two", unit.names[2])
        assertTrue(said, "Open now: 000" in said); assertEquals(0, st.preset); assertEquals(0, unit.current)
    }

    @Test fun `a preset this unit cannot open is not an empty one, and a copy of it that does not take is stopped`() {
        connect(); val was = was()
        unit.takes = { p -> p.blocks.size != Preset.decode(was.docs[2]).blocks.size }
        val asked = person(); val said = refused("arrange_presets", steps("copy 2 8")); asked()
        assertTrue(said, "Stopped at step 1" in said)
        assertEquals("New Preset", unit.names[8]); holds(2, was, 2)
        assertTrue(said, "Open now: 000" in said); assertEquals(0, unit.current)
    }

    @Test fun `snapshots this firmware does not keep are said to be lost by a move, and the move goes on`() {
        unit.moreSnapshots = false; unit.nineSnapshots = false
        connect(); val was = was()
        val asked = person(); ok("arrange_presets", steps("swap 1 8")); val q = asked()
        assertTrue(q.loses.toString(), q.loses.any { "snapshots from 4 up" in it && "Six" in it })
        assertEquals("Six", unit.names[8])
        assertArrayEquals("the file has them all", was.docs[1], kept("preset-001-Six"))
        assertEquals(null, st.moveLoses)
    }

    @Test fun `a preset with a block this firmware does not have is not moved or copied`() {
        val own = br.app.hxpad.core.Firmware.OWN_BLOCKS.first()
        unit.models[own.id] = listOf(Mp.F32(0f))
        unit.buffer = sample.withoutBlock(sample.blocks.first().cell)
        unit.cost = null; unit.irTakes = null
        unit.edited { setModel(sample.blocks.first().cell, own.id) }
        unit.store(4, "Own", unit.buffer); unit.buffer = sample
        connect()
        assertTrue(ok("read_preset", "number" to 4).has("blocks_this_firmware_lacks"))
        for (step in listOf("copy 4 8", "move 4 8", "swap 8 4")) assertTrue(step, "does not have" in refused("arrange_presets", steps(step)))
        assertEquals(null, assistant.asked); nothingWritten()
        // deleting it is allowed, and the question says what it is
        val asked = person(); ok("arrange_presets", steps("delete 4")); val q = asked()
        assertTrue(q.loses.toString(), q.loses.any { own.name in it })
        empty(4); kept("preset-004-Own")
    }

    // ---- User IRs

    private fun ir(slot: Int) = unit.irs[slot]?.let { it.first to it.second.toList() }

    @Test fun `IR steps are one question, with who may play them, and copies of what goes`() {
        connect()
        val was = (0..2).map { ir(it) }
        val asked = person { nothingWritten() }
        val o = ok("arrange_irs", irSteps("rename 1 Uno", "copy 1 10", "move 2 3", "delete 1"))
        val q = asked()
        assertEquals(4, q.steps.size)
        assertTrue(q.loses.toString(), q.loses.any { "Ir 3" in it && "slot 3" in it })
        assertTrue(q.loses.toString(), q.loses.any { "does not know which presets" in it && "1, 2, 3, 10" in it })
        assertEquals(listOf(null, null), listOf(ir(0), ir(1)))
        assertEquals(was[1], ir(2)); assertEquals("Uno" to was[0]!!.second, ir(9))
        // the one written over and the one deleted; the one moved is in its new slot
        assertArrayEquals(br.app.hxpad.core.Wav.file(samples(3)), kept("ir-003-Ir 3"))
        assertArrayEquals(br.app.hxpad.core.Wav.file(samples(1)), kept("ir-001-Uno"))
        assertEquals(2, o.getJSONArray("copies").length())
        assertEquals(listOf(9, 2), st.irs.map { it.slot }.sortedDescending())
    }

    @Test fun `an edit made during the first steps stops the one that would load another preset over it`() {
        connect()
        val was = unit.stored[3]!!.copyOf()
        // turned on the unit itself, as soon as the name was written
        unit.after = { service, command -> if (service == FakeUnit.LIBRARIAN && command == 0x06) { unit.buffer = unit.buffer.withoutBlock(unit.buffer.blocks.first().cell); unit.modified = true } }
        val asked = person()
        val said = refused("arrange_presets", steps("rename 1 Seven", "delete 3")); asked(); unit.after = null
        assertTrue(said, "edited meanwhile" in said)
        assertEquals("Seven", unit.names[1]); assertArrayEquals(was, unit.stored[3]); assertTrue(unit.modified); assertEquals(0, unit.current)
    }

    @Test fun `IRs are left as they were on a no, a change meanwhile or what cannot be done`() {
        connect()
        val no = person(false); refused("arrange_irs", irSteps("delete 1")); no()
        assertTrue("is empty" in refused("arrange_irs", irSteps("delete 1", "copy 1 5")))
        val meanwhile = person { unit.irs[0] = "Other" to samples(9) }
        val said = refused("arrange_irs", irSteps("delete 1")); meanwhile()
        assertTrue(said, "changed while" in said)
        askMs = 300
        assertTrue("did not answer" in refused("arrange_irs", irSteps("delete 2")))
        nothingWritten()
    }

    @Test fun `an IR the unit does not let go stops the list, with the copy named`() {
        connect(); unit.keepsIrs = true
        val asked = person(); val said = refused("arrange_irs", irSteps("delete 1", "rename 2 Never")); asked()
        assertTrue(said, "Stopped at step 1 of 2" in said && "kept by HXpad as \"ir-001-Ir 1.wav\"" in said)
        assertEquals("Ir 2", unit.irs[1]!!.first)
    }
}
