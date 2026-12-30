package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The questions the assistant is given for the person, and what comes back: a yes is for the one question it answers, and for nothing else. */
@RunWith(SystemRunner::class)
class AssistantQuestionTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 300 }
    private val st get() = vm.state.value
    private val unit: FakeUnit by lazy { Demo.unit(vm.catalog, vm.settingDefs) }
    private val assistant by lazy { Assistant(app.kept("assistant"), { _, _ -> error("no door here") }, listOf(0)).also { it.set(true) } }

    @After fun end() {
        assistant.close(); vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${st.message} ${st.notice})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() } }
    private fun ok(tool: String, vararg args: Pair<String, Any>, who: String = "test"): JSONObject =
        AssistantTools(vm, { assistant }, "test", 10_000, who = who).call(tool, JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } })
    private fun refused(tool: String, vararg args: Pair<String, Any>, who: String = "test"): String =
        try { fail("$tool was not refused: ${ok(tool, *args, who = who)}"); "" } catch (e: Refused) { e.message.orEmpty() }
    private fun JSONObject.answer(yes: Boolean, vararg more: Pair<String, Any>) = ok("answer_question", "job" to getString("job"), "question_id" to getString("question_id"), "yes" to yes, *more)
    /** the open preset 0 with a change, asked to be saved */
    private fun edited() { val b = st.blocks.first(); ok("set_block_on", "preset" to st.preset, "block" to AssistantStore.place(b.cell), "on" to !b.on) }

    @Test fun `the question comes back at once, whole, and nothing is written or shown before its answer`() {
        connect(); edited()
        val q = ok("save_preset", "preset" to 0)
        assertEquals("waiting_for_person", q.getString("state"))
        val asked = q.getJSONObject("question")
        assertEquals(0, asked.getInt("into_slot")); assertEquals(Demo.NAME, asked.getString("under_the_name"))
        assertTrue("$asked", "A1" in asked.getString("lost"))
        assertTrue(q.getString("note"), "in the conversation" in q.getString("note") && "never answer for them" in q.getString("note"))
        assertNull("the app's screen asks nothing", assistant.state.value.asks)
        assertEquals("asked again it is the same question", q.getString("question_id"), ok("save_preset", "preset" to 0).getString("question_id"))
        assertTrue(unit.saves.isEmpty())
        assertTrue(q.answer(true).getBoolean("saved"))
        assertEquals(1, unit.saves.size)
    }

    @Test fun `a no writes nothing, and is told as one`() {
        connect(); edited()
        val out = ok("save_preset", "preset" to 0).answer(false)
        assertEquals("not_done", out.getString("state")); assertTrue(out.getString("message"), "did not say yes" in out.getString("message"))
        assertTrue(unit.saves.isEmpty()); assertTrue(st.modified)
    }

    @Test fun `only the program that asked can answer, by the id of this question, with a plain yes or no`() {
        connect(); edited()
        val q = ok("save_preset", "preset" to 0)
        val job = "job" to q.getString("job"); val id = "question_id" to q.getString("question_id")
        assertTrue("no such job" in refused("answer_question", job, id, "yes" to true, who = "another"))
        for (bad in listOf("", "0000", q.getString("job"))) assertTrue("question is over" in refused("answer_question", job, "question_id" to bad, "yes" to true))
        assertTrue("question is over" in refused("answer_question", job, "yes" to true))
        for (word in listOf<Any>("true", "yes", 1)) assertTrue("true or false" in refused("answer_question", job, id, "yes" to word))
        assertTrue("true or false" in refused("answer_question", job, id))
        assertTrue(unit.saves.isEmpty()); assertEquals("it still waits", q.getString("question_id"), ok("job_status").getString("question_id"))
        q.answer(false)
        assertTrue("an answered one takes no other answer", refused("answer_question", job, id, "yes" to true).isNotEmpty())
        assertTrue(unit.saves.isEmpty())
    }

    @Test fun `another place said with the yes that holds something is a question of its own`() {
        unit.store(7, "Solo", FakeUnit.sample())
        val solo = unit.stored[7]!!.copyOf()
        connect(); edited()
        val first = ok("save_preset", "preset" to 0)
        assertTrue("numbered" in refused("answer_question", "job" to first.getString("job"), "question_id" to first.getString("question_id"), "yes" to true, "slot" to 999))
        val second = first.answer(true, "slot" to 7, "name" to "Mine")
        assertEquals("waiting_for_person", second.getString("state"))
        assertFalse("a new question", first.getString("question_id") == second.getString("question_id"))
        val asked = second.getJSONObject("question")
        assertEquals(7, asked.getInt("into_slot")); assertTrue("Solo" in asked.getString("lost")); assertEquals("HXpad's kept copies, from where restore_kept_copy puts it back", asked.getString("copy_kept_first_in"))      // never the path: it has the account's name
        assertTrue("the first yes is not for it", "question is over" in refused("answer_question", "job" to first.getString("job"), "question_id" to first.getString("question_id"), "yes" to true))
        assertTrue("only a yes or a no" in refused("answer_question", "job" to second.getString("job"), "question_id" to second.getString("question_id"), "yes" to true, "slot" to 8))
        assertArrayEquals(solo, unit.stored[7]); assertTrue(unit.saves.isEmpty())
        val out = second.answer(true)
        assertEquals(listOf(7 to "Mine"), unit.saves.map { it.first to it.second }); assertEquals("Solo", out.getJSONObject("replaced").getString("name"))
    }

    @Test fun `back to its own place from another, the preset there is told before it is written over`() {
        connect(); edited()
        val empty = ok("find_empty_slots").getJSONArray("empty_preset_slots").getJSONObject(0).getInt("number")
        val first = ok("save_preset", "preset" to 0, "slot" to empty)
        assertEquals("is empty", first.getJSONObject("question").getString("that_slot"))
        val second = first.answer(true, "slot" to 0)
        assertEquals("waiting_for_person", second.getString("state")); assertTrue(Demo.NAME in second.getJSONObject("question").getString("lost"))
        second.answer(false); assertTrue(unit.saves.isEmpty())
    }

    @Test fun `while a question waits nothing else is done, and the assistant is told how to go on`() {
        connect(); edited()
        val q = ok("save_preset", "preset" to 0)
        for (said in listOf(refused("save_preset", "preset" to 0, "name" to "Other"), refused("open_preset", "number" to 1), refused("set_volume", "level" to 10))) {
            assertTrue(said, "answer_question" in said && "job_cancel" in said)
        }
        assertEquals(0, st.preset)
        assertTrue(ok("job_cancel").getBoolean("cancelled"))
        assertTrue(refused("answer_question", "job" to q.getString("job"), "question_id" to q.getString("question_id"), "yes" to true).isNotEmpty())
        assertEquals("Other", ok("save_preset", "preset" to 0, "name" to "Other").getJSONObject("question").getString("under_the_name"))
        assertTrue(unit.saves.isEmpty())
    }

    @Test fun `the assistant turned off, or its programs removed, takes the question with it`() {
        connect(); edited()
        for (take in listOf<() -> Unit>({ assistant.forget() }, { assistant.set(false); assistant.set(true) })) {
            val q = ok("save_preset", "preset" to 0)
            take()
            until("ended") { assistant.running == null }
            refused("answer_question", "job" to q.getString("job"), "question_id" to q.getString("question_id"), "yes" to true)
            assertTrue(unit.saves.isEmpty())
        }
    }

    @Test fun `what is lost is told whole in each kind of question`() {
        connect()
        val places = List(3) { Ask.Choice(it, "P$it", it == 2) }
        val cut = Ask.Save(1, "Old", "Erupcao do Van H", places, 1, emptyList(), 2, asked = "Erupção do Van Halen").told(vm)
        assertEquals("Erupção do Van Halen", cut.getString("name_shortened_from")); assertTrue("2 Command Center" in cut.getString("lost"))
        val ir = Ask.Import("Greenback", "someone", "cab", "t3k", "57 blend", false, places, 2, "Greenback")
        val over = Ask.Replace(true, 4, "Twin", emptyList(), "Greenback", true, from = ir).told(vm)
        assertEquals(5, over.getInt("into_ir_slot")); assertEquals("t3k", over.getString("licence")); assertTrue("Other presets may use" in over.getString("lost"))
        val l = vm.labels
        val hold = Ask.Settings(listOf(Holds.Change(210, 4, "FS1 Hold Function", "Off", "FS6"), Holds.Change(218, 2, "FS6 Function", "Stomp 6", "Bank Up")),
            Ask.Hold(1, "Off", "Bank Up", 6, false, listOf(2), listOf(Preset.cell(0, 0))), listOf(6)).told(vm)
        assertTrue("ALL presets" in hold.getString("do")); assertEquals(l("Bank Up"), hold.getString("will_do"))
        assertTrue("$hold", "FS2" in hold.getJSONArray("also").getString(0) && "A1" in hold.getJSONArray("also").getString(1) && "FS6" in hold.getString("other_presets"))
        val plan = Ask.Plan("Rearrange", listOf("Delete 003"), listOf("The preset 003"), true).told(vm)
        assertEquals("Delete 003", plan.getJSONArray("steps").getString(0)); assertEquals("The preset 003", plan.getJSONArray("lost").getString(0)); assertEquals("HXpad's kept copies, from where restore_kept_copy puts it back", plan.getString("copy_kept_first_in"))
        assertEquals("/Users/me/IRs", Ask.Folder("/Users/me/IRs").told(vm).getString("folder"))
    }
}
