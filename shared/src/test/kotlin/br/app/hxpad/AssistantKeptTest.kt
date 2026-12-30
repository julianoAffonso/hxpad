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

/** The copies kept of what an assistant replaced or erased: listed, and put back by name, over the tools, the made-up unit and a person who answers. */
@RunWith(SystemRunner::class)
class AssistantKeptTest {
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

    private fun list() = ok("list_kept_copies").getJSONArray("copies").let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun copy(of: String) = list().single { it.getString("name") == of }.getString("copy")
    /** what nobody can do on a phone, and no answer may send them to */
    private fun noFiles(said: String) { for (no in listOf("replaced/", "data folder", "Import preset", "this computer")) assertFalse("$no in $said", no in said) }

    @Test fun `a deleted preset is listed, and put back where it was with its name`() {
        connect(); val was = was()
        val gone = person(); val done = ok("arrange_presets", steps("delete 3")); gone()
        noFiles("$done")
        val kept = list().single()
        assertEquals("preset", kept.getString("kind")); assertEquals(3, kept.getInt("preset")); assertEquals("Three", kept.getString("name"))
        assertTrue("$kept", kept.getString("kept").matches(Regex("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d")))
        unit.calls.clear()
        val asked = person { nothingWritten() }
        val o = ok("restore_kept_copy", "copy" to kept.getString("copy"))
        val q = asked()
        assertTrue(q.steps.toString(), "Three" in q.steps[0] && "003" in q.steps[0])
        holds(3, was, 3)
        assertTrue("$o", o.getBoolean("restored") && o.getInt("preset") == 3)
        noFiles("$o")
    }

    @Test fun `over a position that holds something, that is said, asked and kept first`() {
        connect(); val was = was()
        val gone = person(); ok("arrange_presets", steps("delete 3")); gone()
        val asked = person()
        val o = ok("restore_kept_copy", "copy" to copy("Three"), "to" to 2, "name" to "Back")
        val q = asked()
        assertTrue(q.loses.toString(), q.loses.any { "002" in it && "Two" in it })
        assertTrue(q.copy)
        assertEquals("Back", unit.names[2]); assertArrayEquals(was.docs[3], unit.stored[2])
        assertArrayEquals(was.docs[2], kept("preset-002-Two"))
        assertEquals(copy("Two"), o.getJSONObject("replaced").getString("copy"))
        noFiles("$o")
        // and that one comes back too
        val again = person(); ok("restore_kept_copy", "copy" to copy("Two")); again()
        holds(2, was, 2)
    }

    @Test fun `a no writes nothing, and what is no kept copy is not read`() {
        connect()
        val gone = person(); ok("arrange_presets", steps("delete 3")); gone()
        val name = copy("Three")
        File(app.filesDir, "outside.hxp").writeBytes(folder().resolve(name).readBytes())
        unit.calls.clear()
        val no = person(false); refused("restore_kept_copy", "copy" to name); no()
        for (other in listOf("../outside.hxp", File(app.filesDir, "outside.hxp").absolutePath, "replaced/$name", "preset-001-None.hxp", ""))
            refused("restore_kept_copy", "copy" to other).let { assertTrue("$other: $it", "list_kept_copies" in it || "\"copy\"" in it) }
        assertTrue("numbered" in refused("restore_kept_copy", "copy" to name, "to" to 500))
        nothingWritten()
    }

    @Test fun `a name a file cannot have comes back as it was`() {
        unit.names[3] = "A+B (2).x/y"
        connect()
        val gone = person(); ok("arrange_presets", steps("delete 3")); gone()
        assertEquals("A+B (2).x/y", list().single().getString("name"))
        val back = person(); ok("restore_kept_copy", "copy" to list().single().getString("copy")); back()
        assertEquals("A+B (2).x/y", unit.names[3])
    }

    @Test fun `the edits of a preset left are listed and put into a position`() {
        connect()
        unit.buffer = unit.buffer.withoutBlock(unit.buffer.blocks.first().cell); unit.modified = true
        val edited = unit.buffer.encode()
        val o = ok("open_preset", "number" to 1)
        noFiles("$o")
        val kept = list().single()
        assertEquals("unsaved_edits", kept.getString("kind")); assertEquals(0, kept.getInt("preset"))
        assertEquals(kept.getString("copy"), o.getJSONObject("unsaved_edits_kept").getString("copy"))
        val asked = person(); ok("restore_kept_copy", "copy" to kept.getString("copy"), "to" to 8); asked()
        assertEquals(Preset.decode(edited).blocks.size, Preset.decode(unit.stored[8]!!).blocks.size)
    }

    @Test fun `a deleted IR is put back bit for bit, and what its slot holds by then is kept`() {
        connect()
        val was = unit.irs[0]!!.second.copyOf()
        val gone = person(); val done = ok("arrange_irs", irSteps("delete 1")); gone()
        noFiles("$done")
        val kept = list().single()
        assertEquals("ir", kept.getString("kind")); assertEquals(1, kept.getInt("slot")); assertEquals("Ir 1", kept.getString("name"))
        val back = person { nothingWritten(); }
        unit.calls.clear()
        val o = ok("restore_kept_copy", "copy" to kept.getString("copy")); back()
        assertEquals("Ir 1", unit.irs[0]!!.first); assertArrayEquals(was, unit.irs[0]!!.second)
        noFiles("$o")
        val over = person()
        ok("restore_kept_copy", "copy" to kept.getString("copy"), "to" to 2)
        val q = over()
        assertTrue(q.loses.toString(), q.loses.any { "Ir 2" in it } && q.copy)
        assertArrayEquals(was, unit.irs[1]!!.second)
        assertArrayEquals(br.app.hxpad.core.Wav.file(samples(2)), kept("ir-002-Ir 2"))
        assertTrue("already" in refused("restore_kept_copy", "copy" to kept.getString("copy")))
        assertTrue(st.irs.map { it.slot }.containsAll(listOf(0, 1, 2)))
    }

    @Test fun `the demonstration keeps its own copies, and puts them back`() {
        app.cacheDir.resolve("replaced").deleteRecursively()
        vm.connectDemo(); until("demo") { st.link == Link.Connected && st.blocks.isNotEmpty() && !st.busy }
        assertEquals(0, list().size)
        val number = st.names.indices.first { it != st.preset && st.names[it] == "New Preset" }
        val name = st.names[st.preset]
        val copied = person(); ok("arrange_presets", "steps" to JSONArray().put(JSONObject().put("op", "copy").put("preset", st.preset).put("to", number))); copied()
        folder().deleteRecursively(); app.cacheDir.resolve("replaced").deleteRecursively()
        val gone = person(); ok("arrange_presets", "steps" to JSONArray().put(JSONObject().put("op", "delete").put("preset", number))); gone()
        assertEquals(name, list().single().getString("name"))
        val back = person(); val o = ok("restore_kept_copy", "copy" to list().single().getString("copy")); back()
        assertTrue(o.getBoolean("demo"))
        assertEquals(name, st.names[number])
    }
}
