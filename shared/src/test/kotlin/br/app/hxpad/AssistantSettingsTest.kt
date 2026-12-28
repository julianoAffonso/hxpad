package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** What an assistant may read and ask to change of the whole unit's settings, over the tools themselves, the made-up unit and a person who answers. */
@RunWith(SystemRunner::class)
class AssistantSettingsTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val custom = Settings.load(app, Settings.CUSTOM)
    private var stock = false
    private var takes = true
    private val unit: FakeUnit by lazy { Demo.unit(vm.catalog, if (stock) vm.settingDefs else custom).also { if (!stock) { it.hxtra(); it.globals[157] = Mp.F32(1f); if (!takes) it.extras = Mp.map(0L to Mp.Int(1), 1L to Mp.Int(1), 2L to Mp.Int(40), 5L to Mp.Int(0)); for (n in 1..5) hold(it, n, "Off"); for (k in 6..10) function(it, k, "Stomp $k") } } }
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
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun option(id: Int, text: String) = custom.first { it.id == id }.options.first { it.second == text }.first
    private fun hold(u: FakeUnit, n: Int, text: String) { u.globals[Holds.holdId(n)] = Mp.Int(option(Holds.holdId(n), text).toLong()) }
    private fun function(u: FakeUnit, k: Int, text: String) = Holds.functionId(k)!!.let { u.globals[it] = Mp.Int(option(it, text).toLong()) }
    private fun says(id: Int) = number(unit.globals[id]).let { v -> custom.first { it.id == id }.options.first { it.first == v }.second }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${st.message} ${st.notice})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }; until("its own settings") { stock || st.writesOwnSettings == takes }; unit.globalWrites.clear() }
    private fun ok(tool: String, vararg args: Pair<String, Any>): JSONObject = AssistantTools(vm, { assistant }, "Claude", 5000, askMs = askMs).call(tool, JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } })
    private fun refused(tool: String, vararg args: Pair<String, Any>): String = try { fail("$tool was not refused: ${ok(tool, *args)}"); "" } catch (e: Refused) { e.message.orEmpty() }
    private fun hold(n: Int, f: String) = arrayOf<Pair<String, Any>>("footswitch" to n, "function" to f)
    private fun settings(vararg s: Pair<String, Any>) = "settings" to JSONObject().also { o -> s.forEach { o.put(it.first, it.second) } }
    private fun person(yes: Boolean = true, before: (Ask.Settings) -> Unit = {}): () -> Ask.Settings {
        var seen: Ask.Settings? = null
        val t = thread {
            val end = System.currentTimeMillis() + 20_000
            while (assistant.state.value.asks !is Ask.Settings && System.currentTimeMillis() < end) Thread.sleep(5)
            (assistant.state.value.asks as? Ask.Settings)?.let { seen = it; before(it); assistant.answer(it, yes) }
        }
        return { t.join(); checkNotNull(seen) { "nothing was asked" } }
    }
    private fun nothingWritten() = assertEquals("written", emptyList<Any>(), unit.globalWrites.toList())
    private fun foot(o: JSONObject, n: Int) = o.getJSONArray("footswitches").getJSONObject(n - 1)

    @Test fun `holds are read from the unit as it is now, with their scope, what is offered and the time`() {
        connect()
        hold(unit, 1, "PresetDn"); hold(unit, 2, "FS7"); hold(unit, 3, "FS8"); function(unit, 8, "Bank Up")
        val o = ok("get_footswitch_holds")
        assertEquals(listOf("PresetDn", "all_presets"), foot(o, 1).let { listOf(it.getString("hold"), it.getString("scope")) })
        assertEquals(vm.labels("PresetDn"), foot(o, 1).getString("shown"))
        assertEquals(listOf("per preset", "per_preset", "FS7"), foot(o, 2).let { listOf(it.getString("hold"), it.getString("scope"), it.getString("acts_as")) })
        assertEquals(listOf("Bank Up", "all_presets", "FS8"), foot(o, 3).let { listOf(it.getString("hold"), it.getString("scope"), it.getString("acts_as")) })
        assertEquals("nothing", foot(o, 4).getString("hold"))
        val offers = foot(o, 5).getJSONArray("offers").let { a -> List(a.length()) { a.getJSONObject(it).getString("name") } }
        assertTrue("$offers", offers.containsAll(listOf("nothing", "Tuner", "PresetUp", "PresetDn", "Bank Up", "per preset")))
        assertTrue(o.getString("hold_time").endsWith(" s"))
        nothingWritten()
    }

    @Test fun `a hold is asked about with before and after, written on a yes and read back`() {
        connect(); hold(unit, 2, "FS7")
        val asked = person { nothingWritten() }
        val o = ok("set_footswitch_hold", *hold(2, "Preset down"))
        val q = asked()
        assertEquals(listOf("Claude", 2, "FS7", "PresetDn"), listOf(q.by, q.hold.n, q.hold.before, q.hold.after))
        assertEquals(listOf(211), unit.globalWrites.map { it.first })
        assertEquals("PresetDn", says(211))
        assertEquals(listOf("PresetDn", "per preset"), listOf(o.getString("hold"), o.getJSONObject("before").getString("hold")))
        assertTrue(o.getBoolean("changed"))
    }

    @Test fun `the unit's names, the screen's in either language and nothing are all taken`() {
        connect()
        for ((said, there) in listOf("PresetUp" to "PresetUp", "preset DOWN" to "PresetDn", "Preset acima" to "PresetUp", "nothing" to "Off", "Tuner" to "Tuner")) {
            val asked = person(); ok("set_footswitch_hold", *hold(1, said)); asked()
            assertEquals(said, there, says(210))
        }
        val no = refused("set_footswitch_hold", *hold(1, "Warp"))
        assertTrue(no, "PresetDn" in no && "nothing" in no)
        assertTrue("1 to 5" in refused("set_footswitch_hold", *hold(6, "Tuner")))
    }

    @Test fun `a no writes nothing, and it is said`() {
        connect()
        val asked = person(false); val said = refused("set_footswitch_hold", *hold(1, "PresetDn")); asked()
        assertTrue(said, "did not allow" in said && "Nothing was written" in said)
        nothingWritten()
    }

    @Test fun `no answer writes nothing, and the question goes`() {
        askMs = 300; connect()
        val said = refused("set_footswitch_hold", *hold(1, "PresetDn"))
        assertTrue(said, "did not answer" in said)
        assertEquals(null, assistant.state.value.asks); nothingWritten()
    }

    @Test fun `what it does already is neither asked nor written, also when it does it as another footswitch`() {
        connect(); hold(unit, 1, "PresetDn"); hold(unit, 2, "FS8"); function(unit, 8, "PresetDn"); hold(unit, 3, "FS9")
        for ((n, f) in listOf(1 to "PresetDn", 2 to "Preset down", 3 to "per preset", 4 to "nothing")) assertFalse("$n", ok("set_footswitch_hold", *hold(n, f)).getBoolean("changed"))
        assertEquals(null, assistant.state.value.asks); nothingWritten()
    }

    @Test fun `changed while the question was up, it is not written over`() {
        connect()
        val asked = person { hold(unit, 1, "Tuner") }
        val said = refused("set_footswitch_hold", *hold(1, "PresetDn")); asked()
        assertTrue(said, "changed while" in said && "FS1 Hold Function" in said)
        assertEquals("Tuner", says(210)); nothingWritten()
    }

    @Test fun `what else a change reaches is in the question`() {
        // every footswitch it could act as is another's already, so a shared one is what is left
        connect(); hold(unit, 1, "FS6"); hold(unit, 2, "FS6")
        vm.setBypassCc(st.blocks.first().cell, 20)
        until("the block answers to FS6") { st.controllers.any { it.bypass && it.number == 20 } }
        val asked = person(false); refused("set_footswitch_hold", *hold(1, "Bank Up")); val q = asked()
        assertEquals(listOf(6, listOf(2), listOf(st.blocks.first().cell), listOf(6)), listOf(q.hold.via, q.hold.shared, q.hold.stops, q.functions))
        nothingWritten()
    }

    @Test fun `back to what each preset says, by a footswitch the question names`() {
        connect(); hold(unit, 2, "PresetDn")
        val asked = person(); val o = ok("set_footswitch_hold", *hold(2, "per preset")); val q = asked()
        assertTrue(q.hold.perPreset); assertEquals("FS${q.hold.via}", says(211)); assertEquals("per_preset", o.getString("scope"))
    }

    @Test fun `of two settings the second refused, the first is put back`() {
        connect(); unit.keeps += (218..222)
        val asked = person(); val said = refused("set_footswitch_hold", *hold(1, "Bank Up")); assertEquals(2, asked().changes.size)
        assertTrue(said, "did not take" in said && "every setting is as it was" in said)
        assertEquals("Off", says(210)); assertEquals("written, then put back", listOf(210, 210), unit.globalWrites.map { it.first })
    }

    @Test fun `one that cannot be put back is told`() {
        connect(); unit.keeps += (218..222)
        val watch = thread { until("the first is written") { unit.globalWrites.isNotEmpty() }; unit.keeps += 210 }
        val asked = person(); val said = refused("set_footswitch_hold", *hold(1, "Bank Up")); asked(); watch.join()
        // the race is the point: either it was put back in time, or it is said that it was not
        assertTrue(said, if (says(210) == "Off") "every setting is as it was" in said else "not as they were: FS1 Hold Function" in said)
    }

    @Test fun `a write the unit refuses is said`() {
        connect(); unit.keeps += 210
        val asked = person(); val said = refused("set_footswitch_hold", *hold(1, "Tuner")); asked()
        assertTrue(said, "did not take \"FS1 Hold Function\"" in said); assertEquals("Off", says(210))
    }

    @Test fun `Line 6's firmware has no holds, and says so`() {
        stock = true; connect()
        for (said in listOf(refused("get_footswitch_holds"), refused("set_footswitch_hold", *hold(1, "Tuner")))) assertTrue(said, "no hold functions" in said)
        nothingWritten()
    }

    @Test fun `a preset gone to while the question was up takes it back`() {
        connect()
        val t = thread { until("asked") { assistant.state.value.asks is Ask.Settings }; vm.selectPreset(1) }
        val said = refused("set_footswitch_hold", *hold(1, "Tuner")); t.join()
        assertTrue(said, "Nothing was written" in said); nothingWritten()
    }
}
