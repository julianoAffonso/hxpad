package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The unit's Global Settings and the app's demonstration and connection, by an assistant (AssistantUnit.kt). */
@RunWith(SystemRunner::class)
class AssistantUnitTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val custom = Settings.load(app, Settings.CUSTOM)
    private var takes = true
    private var used = false
    private val unit: FakeUnit by lazy { used = true; Demo.unit(vm.catalog, custom).also { it.hxtra(); it.globals[157] = Mp.F32(1f); if (!takes) it.extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(1), 2L to Mp.Int(40), 5L to Mp.Int(0)) } }
    private var askMs = 20_000L
    private val assistant: Assistant by lazy {
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { made }, by, 5000, askMs = askMs, who = id) }, listOf(0))
        made.set(true)
        made
    }

    init { app.kept("assistant").edit().clear().commit() }

    @After fun end() {
        assistant.close(); vm.lend()
        if (used) assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${st.message} ${st.notice})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }; until("its own settings") { st.writesOwnSettings == takes }; unit.globalWrites.clear() }
    private fun ok(tool: String, vararg args: Pair<String, Any>): JSONObject = AssistantTools(vm, { assistant }, "Claude", 5000, askMs = askMs).through(tool, JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } })
    private fun refused(tool: String, vararg args: Pair<String, Any>): String = try { fail("$tool was not refused: ${ok(tool, *args)}"); "" } catch (e: Refused) { e.message.orEmpty() }
    private fun settings(vararg s: Pair<String, Any>) = "settings" to JSONArray(s.map { JSONObject().put("name", it.first).put("value", it.second) })
    private fun person(yes: Boolean = true, before: (Ask.Settings) -> Unit = {}): () -> Ask.Settings {
        var seen: Ask.Settings? = null
        val t = thread {
            val end = System.currentTimeMillis() + 20_000
            while (assistant.asked !is Ask.Settings && System.currentTimeMillis() < end) Thread.sleep(5)
            (assistant.asked as? Ask.Settings)?.let { seen = it; before(it); assistant.reply(vm, it, yes) }
        }
        return { t.join(); checkNotNull(seen) { "nothing was asked" } }
    }
    private fun nothingWritten() = assertEquals("written", emptyList<Any>(), unit.globalWrites.toList())
    private fun values(vararg ids: Int) = ids.map { unit.globals.getValue(it) }
    private fun prepare() { unit.globals[94] = Mp.Bool(false); unit.globals[192] = Mp.F32(0f); unit.globals[157] = Mp.F32(1f) }

    @Test fun `settings are told by page, with what each takes`() {
        connect()
        val pages = ok("get_global_settings").getJSONObject("pages")
        assertTrue(pages.keys().asSequence().toSet().containsAll(listOf("Ins/Outs", "Footswitches", "MIDI/Tempo", "Displays", "Global EQ")))
        val one = ok("get_global_settings", "page" to "ins/outs").getJSONObject("pages")
        assertEquals(1, one.length())
        val rows = one.getJSONArray("Ins/Outs").let { a -> List(a.length()) { a.getJSONObject(it) } }
        assertEquals("[\"Inst\",\"Line\"]", rows.first { it.getString("name") == "Output Level" }.getJSONArray("options").toString())
        assertTrue(rows.any { it.getString("name") == "VOLUME level" })
        assertTrue("Ins/Outs" in refused("get_global_settings", "page" to "Nowhere"))
        nothingWritten()
    }

    @Test fun `several settings are one question, written in the unit's own types and read back`() {
        connect(); prepare()
        val asked = person { nothingWritten() }
        val o = ok("set_global_settings", settings("Output Level" to "Line", "Low Gain" to -3.5, "VOLUME level" to 40))
        val q = asked()
        assertEquals(listOf("Output Level", "Low Gain", "VOLUME level"), q.changes.map { it.name })
        assertEquals(listOf("Inst" to "Line", "100%" to "40%"), listOf(q.changes[0], q.changes[2]).map { it.before to it.after })
        assertEquals(listOf<Mp>(Mp.Bool(true), Mp.F32(-3.5f), Mp.F32(0.4f)), values(94, 192, 157))
        assertEquals(3, o.getJSONArray("settings").length())
        assertEquals(0.4f, st.volume)
    }

    @Test fun `a no, no answer, or a setting changed meanwhile, and nothing is written`() {
        connect(); prepare()
        var asked = person(false)
        assertTrue("did not say yes" in refused("set_global_settings", settings("Output Level" to "Line"))); asked()
        askMs = 300
        assertTrue("did not answer" in refused("set_global_settings", settings("Low Gain" to 1)))
        askMs = 20_000
        asked = person { unit.globals[94] = Mp.Bool(true) }
        val said = refused("set_global_settings", settings("Output Level" to "Line", "Low Gain" to 2)); asked()
        assertTrue(said, "changed while" in said && "Output Level" in said)
        nothingWritten()
    }

    @Test fun `one the unit does not take puts those before it back`() {
        connect(); prepare(); unit.keeps += 192
        val asked = person(); val said = refused("set_global_settings", settings("Output Level" to "Line", "Low Gain" to 3)); asked()
        assertTrue(said, "did not take \"Low Gain\"" in said && "every setting is as it was" in said)
        assertEquals(listOf<Mp>(Mp.Bool(false), Mp.F32(0f)), values(94, 192))
    }

    @Test fun `only a setting the app knows and a value it offers, and never a hold or USB MIDI this way`() {
        connect(); prepare()
        for ((s, word) in listOf(settings("#94" to 1) to "no setting", settings("94" to 1) to "no setting", settings("Output Level" to "Loud") to "Inst, Line", settings("Low Gain" to 13) to "-12.0 to 12.0",
            settings("FS1 Hold Function" to "Tuner") to "set_footswitch_hold", settings("USB MIDI" to "Off") to "USB cable", settings("Output Level" to "Line", "Mid Gain" to "much") to "takes a number",
            settings("Low Gain" to 1, "Low Gain" to 2) to "twice"))
            refused("set_global_settings", s).let { assertTrue("$word in $it", word in it) }
        assertEquals("nothing was asked", null, assistant.asked); nothingWritten()
        assertFalse(ok("set_global_settings", settings("Output Level" to "Inst")).getBoolean("changed"))
    }

    @Test fun `a unit's own setting is not written where it takes none over USB`() {
        takes = false; connect()
        assertTrue("on the unit itself" in refused("set_global_settings", settings("I/O Meters" to "Home")))
        nothingWritten()
    }

    @Test fun `a preset gone to while the question was up takes it back`() {
        connect(); prepare()
        val t = thread { until("asked") { assistant.asked is Ask.Settings }; vm.selectPreset(1) }
        val said = refused("set_global_settings", settings("Output Level" to "Line")); t.join()
        assertTrue(said, "Nothing was written" in said); nothingWritten()
    }

    @Test fun `the demonstration is entered with no unit and left again`() {
        assertTrue("not in the demonstration" in refused("app_control", "action" to "leave_demo"))
        assertTrue(ok("app_control", "action" to "try_demo").getBoolean("demo"))
        assertTrue("already" in refused("app_control", "action" to "try_demo"))
        assertTrue("connected already" in refused("app_control", "action" to "reconnect"))
        assertFalse(ok("app_control", "action" to "leave_demo").getBoolean("demo"))
        assertEquals("NoUnit", ok("app_control", "action" to "reconnect").getString("connection"))
    }

    @Test fun `the demonstration is not entered over a unit`() {
        connect()
        assertTrue("is connected" in refused("app_control", "action" to "try_demo"))
        assertEquals(Link.Connected, st.link)
    }
}
