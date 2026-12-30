package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The tools of AssistantPlaying.kt and AssistantShaping.kt, with a made-up unit that has HXtra's holds and, where asked, nine snapshots. */
@RunWith(SystemRunner::class)
class AssistantPlayingTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 50 }
    private val st get() = vm.state.value
    private val custom = Settings.load(app, Settings.CUSTOM)
    private val unit: FakeUnit by lazy {
        Demo.unit(vm.catalog, custom).also { u ->
            u.hxtra(); u.globals[157] = Mp.F32(0.5f); u.globals[156] = Mp.Int(2); u.globals[244] = Mp.Int(1)
            for (n in 1..5) u.globals[Holds.holdId(n)] = Mp.Int(option(Holds.holdId(n), "Off"))
            for (k in 6..10) Holds.functionId(k)!!.let { u.globals[it] = Mp.Int(option(it, "Stomp $k")) }
        }
    }
    private var askMs = 20_000L
    private val assistant: Assistant by lazy {
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { made }, by, 5000, askMs = askMs, who = id) }, listOf(0))
        made.set(true)
        made
    }
    private val sample get() = FakeUnit.sample()

    init { app.kept("assistant").edit().clear().commit(); app.kept("blocks").edit().clear().commit() }

    @After fun end() {
        assistant.close(); vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun option(id: Int, text: String) = custom.first { it.id == id }.options.first { it.second == text }.first.toLong()
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${st.message} ${st.notice})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }; until("own settings") { st.writesOwnSettings }; rest() }
    private fun rest() {
        val done = java.util.concurrent.CountDownLatch(1)
        assertTrue(vm.afterAsked(true) { done.countDown() })
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS))
    }
    private fun call(tool: String, vararg args: Pair<String, Any>): JSONObject = AssistantTools(vm, { assistant }, "Claude", 5000, askMs = askMs)
        .through(tool, JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } })
    private fun ok(tool: String, vararg args: Pair<String, Any>) = call(tool, "preset" to st.preset, *args)
    private fun refused(tool: String, vararg args: Pair<String, Any>): String = try { fail("$tool was not refused: ${ok(tool, *args)}"); "" } catch (e: Refused) { e.message.orEmpty() }
    private fun obj(vararg args: Pair<String, Any>) = JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } }
    private fun list(vararg o: Any) = JSONArray(o.toList())
    private fun preset() = call("get_preset")
    private fun at(cell: Int) = AssistantStore.place(cell)
    private fun block(cell: Int) = st.blocks.first { it.cell == cell }

    /** A block of the sample with a value that runs first, and another one. */
    private val knobbed get() = sample.blocks.first { it.values.firstOrNull() is Mp.F32 && vm.catalog[it.model]?.knobs?.firstOrNull()?.hidden == false }
    private val other get() = sample.blocks.first { it.cell != knobbed.cell }
    private fun knob() = vm.catalog[knobbed.model]!!.knobs[0].name

    /** Preset 1 with nine snapshots, the first knob of [knobbed] the snapshots' own, each with another value and [other] off in some. */
    private fun nine() {
        unit.moreSnapshots = true; unit.nineSnapshots = true
        val base = sample.withController(knobbed.cell, 0, 9, Mp.F32(0f), Mp.F32(1f), knobbed.values[0], "Knob")
        unit.store(1, "Nine", unit.nine(base, mapOf((1 to other.cell) to false, (4 to other.cell) to false),
            (0 until 6).associate { Triple(it, knobbed.cell, 0) to Mp.F32(0.1f * (it + 1)) }, listOf("", "Solo", "", "", "Outro", "")))
        connect(); vm.selectPreset(1); until("preset 1") { st.preset == 1 && st.thirdBank != null }; rest()
    }

    private data class Played(val blocks: List<Preset.Block>, val input: List<Mp>, val output: List<Mp>, val split: Any?, val merge: Any?)
    /** What each of the nine snapshots plays, ending in the first. */
    private fun all(): List<Played> = (0 until 9).map { n -> vm.recallSnapshot(n); rest(); assertEquals(n, st.snapshot); Played(st.blocks, st.input, st.output, st.split?.values, st.merge?.values) }
        .also { vm.recallSnapshot(0); rest() }
    private fun List<Played>.but(cell: Int) = map { p -> p.copy(blocks = p.blocks.filter { it.cell != cell }) }

    private fun person(yes: Boolean = true, before: () -> Unit = {}): () -> Ask.Plan {
        var seen: Ask.Plan? = null
        val t = thread {
            val end = System.currentTimeMillis() + 20_000
            while (assistant.asked !is Ask.Plan && System.currentTimeMillis() < end) Thread.sleep(5)
            (assistant.asked as? Ask.Plan)?.let { seen = it; before(); assistant.reply(vm, it, yes) }
        }
        return { t.join(); checkNotNull(seen) { "nothing was asked" } }
    }

    @Test fun `a block is given to a footswitch, named, coloured, shown and taken away, in all nine snapshots alike`() {
        nine()
        val cell = other.cell
        val before = all()
        val o = ok("set_footswitch", "block" to at(cell), "footswitch" to 2, "momentary" to true, "label" to "Solo Boost", "color" to "Red")
        assertEquals(2, o.getInt("footswitch"))
        val s = st.switches.first { it.kind == 1 && it.cell == cell }
        assertEquals(listOf(1, true, "Solo Boost", 2), listOf(s.switch, s.momentary, s.custom.trim(), s.colour))
        val feet = preset().getJSONArray("footswitches")
        val fs2 = (0 until feet.length()).map(feet::getJSONObject).first { it.getString("footswitch") == "FS2" }
        assertEquals(listOf("Solo Boost", "Red", "[\"${at(cell)}\"]"), listOf(fs2.getString("label"), fs2.getString("color"), fs2.getJSONArray("momentary").toString()))
        assertEquals(before, all())
        assertTrue("like that already" in refused("set_footswitch", "block" to at(cell), "footswitch" to 2))
        val moved = ok("set_footswitch", "block" to at(cell), "footswitch" to 3)
        assertEquals(2, moved.getInt("was_on_footswitch"))
        assertTrue("one of" in refused("set_footswitch", "block" to at(cell)))
        assertTrue("nothing to name" in refused("set_footswitch", "block" to at(cell), "footswitch" to 0, "label" to "x"))
        assertTrue("no block" in refused("set_footswitch", "block" to "B8", "footswitch" to 1))
        ok("set_footswitch", "block" to at(cell), "footswitch" to 0)
        assertTrue(st.switches.none { it.kind == 1 && it.cell == cell })
        assertEquals(before, all())
    }

    @Test fun `a held footswitch takes a block only once the hold leaves it to each preset`() {
        connect()
        val cell = other.cell
        assertTrue("set_footswitch_hold" in refused("set_footswitch", "block" to at(cell), "held_footswitch" to 1))
        assertTrue(unit.globalWrites.isEmpty())
        unit.globals[Holds.holdId(1)] = Mp.Int(option(Holds.holdId(1), "FS6"))
        ok("set_footswitch", "block" to at(cell), "held_footswitch" to 1)
        assertEquals(listOf(20), unit.buffer.controllers.filter { it.bypass && it.cell == cell }.map { it.number })
        val midi = preset().getJSONArray("midi_cc").getJSONObject(0)
        assertEquals(listOf(20, "FS1"), listOf(midi.getInt("cc"), midi.getString("by_holding")))
        assertEquals("held FS1", ok("set_footswitch", "block" to at(cell), "held_footswitch" to 0).getString("replaced"))
        assertTrue(unit.buffer.controllers.none { it.bypass && it.cell == cell })
        assertTrue("like that already" in refused("set_footswitch", "block" to at(cell), "held_footswitch" to 0))
        assertTrue(unit.globalWrites.isEmpty())
    }

    @Test fun `what moves a value is set, replaced and taken away, and only that value changes in the nine snapshots`() {
        nine()
        val cell = other.cell
        val values = block(cell).values
        val i = values.indices.first { values[it] is Mp.F32 && vm.catalog[block(cell).model]!!.knobs[it].hidden == false }
        val name = vm.catalog[block(cell).model]!!.knobs[i].name
        fun now() = st.controllers.firstOrNull { it.cell == cell && it.param == i && !it.bypass }
        val before = all()
        ok("set_controller", "block" to at(cell), "knob" to name, "source" to "exp1")
        assertEquals(1, now()!!.source)
        val o = ok("set_controller", "block" to at(cell), "knob" to name, "source" to "fs3", "label" to "Wah", "color" to "Green")
        assertEquals("exp1", o.getString("replaced"))
        assertEquals(5, now()!!.source)
        assertEquals("Wah", st.switches.first { it.switch == 2 }.custom.trim())
        ok("set_controller", "block" to at(cell), "knob" to name, "source" to "midi_cc", "cc" to 30)
        assertEquals(listOf(Preset.MIDI_CC, 30), listOf(now()!!.source, now()!!.number))
        ok("set_controller", "block" to at(cell), "knob" to name, "source" to "none")
        assertNull(now())
        assertEquals(before, all())
        assertTrue("Nothing moves" in refused("set_controller", "block" to at(cell), "knob" to name, "source" to "none"))
        assertTrue("cc" in refused("set_controller", "block" to at(cell), "knob" to name, "source" to "midi_cc"))
        assertTrue("min and max" in refused("set_controller", "block" to at(cell), "knob" to name, "source" to "midi_cc", "cc" to 4, "min" to 0))
        for (n in listOf(49, 81)) assertTrue("keeps CC 49 to 81" in refused("set_controller", "block" to at(cell), "knob" to name, "source" to "midi_cc", "cc" to n))
        assertTrue("label and color" in refused("set_controller", "block" to at(cell), "knob" to name, "source" to "exp2", "label" to "x"))
        assertTrue("no knob" in refused("set_controller", "block" to at(cell), "knob" to "Nothing Of The Sort", "source" to "exp2"))
        // the snapshots' own value given to a pedal: said, and what the other blocks play is as it was
        assertEquals("snapshot", ok("set_controller", "block" to at(knobbed.cell), "knob" to knob(), "source" to "exp2").getString("replaced"))
        assertEquals(before.but(knobbed.cell), all().but(knobbed.cell))
    }

    @Test fun `the ends of a pedal are typed as set_values takes them, also on the mixer and by a held footswitch`() {
        connect()
        val mixer = preset().getJSONObject("routing").getJSONObject("mixer").getJSONArray("values").getJSONObject(0)
        ok("set_controller", "block" to "mixer", "knob" to mixer.getString("name"), "source" to "exp2", "min" to mixer.get("min"), "max" to mixer.get("value"))
        val c = st.controllers.single { it.cell == Preset.MERGE && it.param == 0 }
        assertEquals(2, c.source)
        assertNotEquals(c.min, c.max)
        unit.globals[Holds.holdId(2)] = Mp.Int(option(Holds.holdId(2), "FS7"))
        val o = ok("set_controller", "block" to at(knobbed.cell), "knob" to knob(), "source" to "held_fs2", "min" to preset().let { p ->
            val a = p.getJSONArray("path_a"); val b = p.getJSONArray("path_b")
            (0 until a.length()).map(a::getJSONObject).plus((0 until b.length()).map(b::getJSONObject)).first { it.getString("block") == at(knobbed.cell) }.getJSONArray("values").getJSONObject(0).get("min")
        })
        assertEquals("held_fs2", o.getString("source"))
        val h = st.controllers.single { it.cell == knobbed.cell && it.param == 0 && !it.bypass }
        assertEquals(listOf(Preset.MIDI_CC, 21), listOf(h.source, h.number))
        assertEquals(Mp.F32(vm.catalog[knobbed.model]!!.knobs[0].min), h.min)
    }

    @Test fun `commands are set by name and value, copied, pasted and cleared`() {
        connect()
        fun values(vararg v: Pair<String, Any>) = JSONArray(v.map { obj("field" to it.first, "value" to it.second) })
        ok("set_commands", "commands" to list(
            obj("slot" to "fs1", "command" to "cc toggle", "values" to values("CC #" to 64, "MIDI Channel" to "Base", "Type" to "Momentary")),
            obj("slot" to "instant_1", "command" to "Bank/Prog", "values" to values("MIDI Channel" to 2, "Program" to 11, "Bank CC00" to "Off", "Wait Time" to 100)),
            obj("slot" to "fs2", "command" to "Preset", "values" to values("Preset" to 7)),
            obj("slot" to "exp1", "command" to "MIDI CC", "values" to values("CC #" to 11))))
        assertEquals(listOf(2, 19, 14, 3), listOf(6, 0, 7, 11).map { st.commands[it].type })
        assertEquals(listOf(0, 64, 0, 127, 1), Commands.values(st.commands[6]))
        assertEquals(listOf(2, 0, 0, 12, 2), Commands.values(st.commands[0]))
        assertEquals(9, st.commands[7].values[0])
        val p = preset()
        assertEquals("100 ms", p.getJSONArray("sent_when_the_preset_loads").getJSONObject(0).getJSONObject("values").getString("Wait Time"))
        // the same kind keeps what is not given
        ok("set_commands", "commands" to list(obj("slot" to "fs1", "command" to "CC Toggle", "values" to values("CC #" to 65))))
        assertEquals(listOf(0, 65, 0, 127, 1), Commands.values(st.commands[6]))
        val copied = ok("set_commands", "commands" to list(obj("slot" to "fs3", "copy_from" to "fs1")))
        assertFalse(copied.has("replaced"))
        assertEquals(st.commands[6].values, st.commands[8].values)
        assertTrue("takes: " in refused("set_commands", "commands" to list(obj("slot" to "exp1", "command" to "Note On"))))
        assertTrue("these values" in refused("set_commands", "commands" to list(obj("slot" to "fs1", "command" to "Note On", "values" to values("CC #" to 1)))))
        assertTrue("from 0 to 127" in refused("set_commands", "commands" to list(obj("slot" to "fs4", "command" to "MIDI CC", "values" to values("CC #" to 1)),
            obj("slot" to "fs5", "command" to "MIDI CC", "values" to values("CC #" to 200)))))
        assertEquals("one wrong value and none is sent", 0, st.commands[9].type)
        assertTrue("holds no command" in refused("set_commands", "commands" to list(obj("slot" to "fs1", "copy_from" to "fs5"))))
        assertTrue("one of commands" in refused("set_commands"))
        val all = st.commands
        ok("set_commands", "every_slot" to "copy")
        assertTrue(preset().getBoolean("command_center_copied"))
        assertEquals(5, ok("set_commands", "every_slot" to "clear").getJSONArray("replaced").length())
        assertTrue(st.commands.all { it.type == 0 })
        assertTrue("empty already" in refused("set_commands", "every_slot" to "clear"))
        ok("set_commands", "every_slot" to "paste")
        assertEquals(all.map { it.type to Commands.values(it) }, st.commands.map { it.type to Commands.values(it) })
        ok("undo")
        assertTrue(st.commands.all { it.type == 0 })
    }

    @Test fun `a snapshot is copied over another of its bank, coloured and renamed, and the other seven stay`() {
        nine()
        val before = all()
        val o = ok("edit_snapshot", "action" to "copy", "from" to 5, "to" to 6)
        assertEquals(6, o.getInt("now_playing"))
        val after = all()
        assertEquals(before[4].blocks, after[5].blocks)
        assertEquals(before.filterIndexed { i, _ -> i != 5 }, after.filterIndexed { i, _ -> i != 5 })
        rest(); ok("edit_snapshot", "action" to "copy", "from" to 1, "to" to 3)
        rest(); ok("undo")
        assertEquals("undo gives the one pasted over back", after[2].blocks, st.blocks)
        rest(); ok("edit_snapshot", "action" to "copy", "from" to 1, "to" to 3)
        val then = all()
        assertEquals(after[0], then[2])
        // (in the made-up unit a later bank's block with no state of its own follows the first bank's, so only the first is compared here)
        assertEquals(after.take(2), then.take(2))
        assertTrue("one bank" in refused("edit_snapshot", "action" to "copy", "from" to 1, "to" to 4))
        assertTrue("same snapshot" in refused("edit_snapshot", "action" to "copy", "from" to 2, "to" to 2))
        assertTrue("does not go" in refused("edit_snapshot", "action" to "copy", "from" to 1, "to" to 2, "color" to "Red"))
        ok("rename_snapshot", "snapshot" to 8, "name" to "Chorus")
        assertEquals("Chorus", st.snapshotName(7))
        ok("rename_snapshot", "snapshot" to 2, "name" to "Verse")
        assertEquals("Verse", st.snapshotName(1))
        assertEquals("Solo", ok("edit_snapshot", "action" to "name", "snapshot" to 5, "name" to "Ending").getString("before"))
        assertEquals("Ending", st.snapshotName(4))
        // this unit's banks give no colours to the ones after the third
        assertTrue("colour" in refused("edit_snapshot", "action" to "color", "snapshot" to 5, "color" to "Blue"))
        ok("edit_snapshot", "action" to "color", "snapshot" to 2, "color" to "Blue")
        assertEquals(Preset.COLOURS.indexOf("Blue"), st.snapshotColour(1))
        assertEquals("Blue", preset().getJSONObject("snapshot").getJSONArray("list").getJSONObject(1).getString("color"))
    }

    @Test fun `a block is copied with what hangs on it, over another or into a free place, and undo takes it back`() {
        nine()
        val from = knobbed.cell
        // the sample is full: one out, to have a free position
        ok("remove_block", "block" to at(sample.blocks.last { it.cell != from && it.cell != other.cell }.cell))
        val free = (Preset.ROW_A + Preset.ROW_B).first { c -> st.blocks.none { it.cell == c } }
        ok("set_footswitch", "block" to at(from), "footswitch" to 4)
        val before = all(); val blocks = st.blocks
        val copy = ok("edit_blocks", "action" to "copy", "from" to at(from), "to" to at(free))
        assertEquals(block(from).values, block(free).values)
        // as the screen's paste does: a footswitch that holds the original already is not taken for the copy, and that is said
        assertTrue("FS4" in copy.getString("warning"))
        assertTrue(st.switches.none { it.kind == 1 && it.cell == free })
        // what the snapshots keep of the block came along, in the bank the copy is read from
        assertEquals(1, st.controllers.count { it.cell == free && it.source == Preset.SNAPSHOT_SOURCE })
        assertEquals("the others in all nine", before.but(free).map { p -> p.blocks }, all().but(free).map { p -> p.blocks })
        rest(); ok("undo")
        assertEquals(blocks.map { it.cell }, st.blocks.map { it.cell })
        val o = ok("edit_blocks", "action" to "copy", "from" to at(from), "to" to at(other.cell))
        assertTrue(o.has("replaced"))
        assertEquals(block(from).model, block(other.cell).model)
        assertTrue("same position" in refused("edit_blocks", "action" to "copy", "from" to at(from), "to" to at(from)))
        assertTrue("missing" in refused("edit_blocks", "action" to "copy", "from" to at(from)))
    }

    @Test fun `every block out in one step, the snapshots left alone, the defaults and the cab`() {
        connect()
        val cell = other.cell
        ok("edit_blocks", "action" to "ignore_snapshots", "block" to at(cell))
        assertTrue(cell in st.apart)
        assertTrue("like that already" in refused("edit_blocks", "action" to "ignore_snapshots", "block" to at(cell)))
        ok("edit_blocks", "action" to "follow_snapshots", "block" to at(cell))
        assertFalse(cell in st.apart)

        ok("edit_blocks", "action" to "save_default", "block" to at(cell))
        assertTrue(vm.catalog[block(cell).model]!!.symbol in vm.blockPrefs.defaults.value)
        assertTrue((0 until preset().getJSONArray("path_a").length()).any { preset().getJSONArray("path_a").getJSONObject(it).optBoolean("model_has_saved_default") })
        ok("edit_blocks", "action" to "clear_default", "block" to at(cell))
        assertTrue("no saved default" in refused("edit_blocks", "action" to "clear_default", "block" to at(cell)))

        val had = st.blocks
        assertEquals(had.size, ok("edit_blocks", "action" to "clear_all").getInt("removed"))
        assertTrue(st.blocks.isEmpty())
        ok("undo")
        assertEquals(had, st.blocks)

        ok("edit_blocks", "action" to "clear_all")
        val shelves = vm.catalog.browser
        val amp = shelves.first { it.first == "amp" }.second.first().first
        val cabs = shelves.first { it.first == "cab_ir_interp" }.second.map { it.first }
        ok("add_block", "block" to "A1", "model_id" to amp)
        assertTrue("no cab to take off" in refused("edit_blocks", "action" to "set_cab", "block" to "A1"))
        ok("edit_blocks", "action" to "set_cab", "block" to "A1", "cab_model_id" to cabs[0])
        assertTrue(block(1).secondModel >= 0)
        assertTrue("there already" in refused("edit_blocks", "action" to "set_cab", "block" to "A1", "cab_model_id" to cabs[0]))
        assertTrue(ok("edit_blocks", "action" to "set_cab", "block" to "A1", "cab_model_id" to cabs[1]).has("cab_before"))
        ok("edit_blocks", "action" to "set_cab", "block" to "A1")
        assertTrue(block(1).secondModel < 0)
        unit.irs[0] = "One" to ByteArray(4096)
        assertTrue("takes no User IR" in refused("edit_blocks", "action" to "use_ir", "block" to "A1", "ir_slot" to 1))
    }

    @Test fun `an IR block is pointed at a slot that holds one, and at no other`() {
        unit.irs[4] = "Greenback" to ByteArray(4096)
        connect()
        ok("edit_blocks", "action" to "clear_all")
        val ir = vm.catalog.browser.first { it.first == "ir" }.second.first().first
        ok("add_block", "block" to "A1", "model_id" to ir)
        assertTrue("empty" in refused("edit_blocks", "action" to "use_ir", "block" to "A1", "ir_slot" to 9))
        val o = ok("edit_blocks", "action" to "use_ir", "block" to "A1", "ir_slot" to 5)
        assertEquals("Greenback", o.getString("ir"))
        assertEquals(5L, block(1).values.let { v -> vm.catalog[ir]!!.knobs.indexOfFirst { it.display == "dynamicList" }.let { i -> (v[i] as? Mp.Int)?.value ?: (v[i] as Mp.F32).value.toLong() } })
        assertTrue("already" in refused("edit_blocks", "action" to "use_ir", "block" to "A1", "ir_slot" to 5))
    }

    @Test fun `the split and the mixer are moved within what the blocks leave, and the ends go to another preset`() {
        connect()
        assertTrue("its own end" in refused("set_paths", "mixer_before" to 5))
        call("set_routing", "preset" to st.preset, "path_b_to" to "mixer"); rest()
        assertNotNull(st.split)
        val range = junctionRange(st, HxViewModel.SPLIT)
        assertTrue("there already" in refused("set_paths", "split_before" to st.splitAt.coerceIn(1, 8)))
        val to = range.firstOrNull { it != st.splitAt.coerceIn(1, 8) }
        if (to != null) { ok("set_paths", "split_before" to to); assertEquals(to, st.splitAt) }
        val merge = junctionRange(st, HxViewModel.MERGE).first { it != st.mergeAt }
        ok("set_paths", "mixer_before" to merge)
        assertEquals(merge, st.mergeAt)
        assertTrue("one of" in refused("set_paths"))
        assertTrue("Nothing was copied" in refused("set_paths", "paste" to "all"))
        ok("set_paths", "copy" to "mixer")
        assertEquals("mixer", preset().getJSONArray("copied_ends").getString(0))
        val mixer = st.merge!!.values
        ok("set_values", "block" to "mixer", "values" to obj("#1" to preset().getJSONObject("routing").getJSONObject("mixer").getJSONArray("values").getJSONObject(0).get("min")))
        assertNotEquals(mixer, st.merge!!.values)
        ok("set_paths", "paste" to "mixer")
        assertEquals(mixer, st.merge!!.values)
        assertTrue("differs" in refused("set_paths", "paste" to "mixer"))
    }

    @Test fun `the rows are run another way and path B given the Send`() {
        unit.hxtra(moreBlocks = true)
        connect()
        until("rows offered") { st.rowChoices.isNotEmpty() }
        if (st.route?.wiring == null) { ok("set_paths", "path_b_out" to "send"); assertTrue(st.ownSend); ok("set_paths", "path_b_out" to "mixer"); assertFalse(st.ownSend) }
        else assertTrue("set_routing" in refused("set_paths", "path_b_out" to "send"))
        ok("set_paths", "rows" to "series")
        assertEquals(Preset.SERIAL, st.rows)
        assertTrue("already" in refused("set_paths", "rows" to "series"))
        assertTrue("no split or mixer" in refused("set_paths", "mixer_before" to 5))
    }

    @Test fun `the volume is asked about, set on a yes and told with what it was`() {
        connect(); until("volume") { st.volume >= 0f }; unit.globalWrites.clear()
        val asked = person { assertTrue(unit.globalWrites.isEmpty()) }
        val o = call("set_volume", "level" to 75, "controls" to "phones")
        val q = asked()
        assertEquals(2, q.steps.size)
        assertEquals(0.75f, (unit.globals[157] as Mp.F32).value, 0.001f)
        assertEquals(listOf(75, "phones", 50, "main"), listOf(o.getInt("level"), o.getString("controls"), o.getJSONObject("before").getInt("level"), o.getJSONObject("before").getString("controls")))
        assertEquals(75, preset().getJSONObject("unit_volume").getInt("level"))
        assertFalse(call("set_volume", "level" to 75).getBoolean("changed"))
    }

    @Test fun `no to the volume, no answer, or a change meanwhile writes nothing`() {
        connect(); until("volume") { st.volume >= 0f }; unit.globalWrites.clear()
        fun refusedVolume() = try { fail("${call("set_volume", "level" to 90)}"); "" } catch (e: Refused) { e.message.orEmpty() }
        var asked = person(false); assertTrue("did not say yes" in refusedVolume()); asked()
        askMs = 300; assertTrue("did not say yes" in refusedVolume()); askMs = 20_000
        asked = person { unit.globals[157] = Mp.F32(0.2f) }; assertTrue("changed while" in refusedVolume()); asked()
        assertTrue(unit.globalWrites.isEmpty())
        assertTrue("level, controls" in try { call("set_volume"); "" } catch (e: Refused) { e.message.orEmpty() })
    }
}
