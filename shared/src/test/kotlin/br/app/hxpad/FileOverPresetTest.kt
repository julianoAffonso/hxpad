package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Hlx
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.readsOnce
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** A file of HX Edit opened over a preset: what the file is silent about comes out as on an empty position, nothing of the preset before. */
@RunWith(SystemRunner::class)
class FileOverPresetTest {
    private val app = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val sample = FakeUnit.snapshotSample()
    private val first = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }

    init {
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) unit.models[id] = m.knobs.map { k ->
            when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
    }

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(10) }
    }

    /** A file with one block and no word of anything else; [tone] adds to it. */
    private fun file(tone: String = ""): ByteArray {
        val symbol = Hlx.family(vm.catalog.browser.first { it.first == "delay" }.second.first().second.symbol).first
        return """{"version":6,"schema":"L6Preset","data":{"meta":{"name":"Silent"},"tone":{$tone"dsp0":{"block0":{"@model":"$symbol","@path":0,"@position":0,"@enabled":true}}}}}""".toByteArray()
    }

    /** A preset with something of everything a file can be silent about. */
    private fun former(): Preset {
        var p = sample.withCommand(0, 18, listOf(1, 64, 127, 0)).withCommand(1, 18, listOf(1, 65, 127, 0))
        p = p.withSnapshotColour(0, 3).withSnapshotColour(1, 4).withSnapshotValid(1, true)
        p = p.withTempo(150f, p.snapshots.map { 151f }).withInput(1, true).withInputSource(2)
        p = p.withEndValues(0, listOf(Mp.Bool(true), Mp.F32(-30f), Mp.F32(0.9f))).withEndValues(9, listOf(Mp.F32(0.1f), Mp.F32(-6f)))
        p = p.withSplit(256, listOf(Mp.F32(0.9f), Mp.F32(0.1f), Mp.Bool(false)))
        p = p.withRouting(Preset.MERGE, 151, p.routing(Preset.MERGE)!!.values.map { if (it is Mp.F32) Mp.F32(0.7f) else it })
        p = p.withController(Preset.SPLIT, 0, 1, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.9f), "Route")
        p = p.withBypass(first.cell, 1, "Drive", 1 to 2).withSwitchLook(1, "MINE", 3)
        return p
    }

    private fun said(p: Preset) = linkedMapOf<String, Any?>(
        "commands" to p.commands, "switches" to p.switches, "controllers" to p.controllers, "tempo" to p.tempo, "snapshots" to p.snapshots,
        "input" to listOf(p.inputSource, p.inputImpedance, p.inputPad, p.endValues(0)), "output" to p.endValues(9),
        "split" to p.routing(Preset.SPLIT), "mixer" to p.routing(Preset.MERGE), "snapshot" to p.snapshot)

    private fun open(bytes: ByteArray) {
        val uri = Uri.parse("content://test/${System.nanoTime()}.hlx")
        app.readsOnce(uri, bytes.inputStream())
        vm.clearNotice(); vm.importPreset(uri); until("opened") { st.notice.isNotEmpty() && !st.busy }
        assertTrue(st.notice, st.notice.startsWith("✓"))
    }
    private fun on(slot: Int) { vm.selectPreset(slot); until("preset $slot") { st.preset == slot && !st.busy } }

    /** What the file gives on an empty position, then over a preset full of its own things (with a command on a footswitch made on the unit). */
    private fun both(bytes: ByteArray): Pair<Preset, Preset> {
        unit.store(7, "Full", former())
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
        on(20); open(bytes); val empty = unit.buffer
        on(7)
        vm.setCommand(6, 18, listOf(1, 66, 127, 0)); until("a footswitch's command") { unit.buffer.switches.any { it.kind == 3 } }
        vm.renameSnapshot(1, "CHORUS"); until("a snapshot's name") { unit.buffer.snapshots[1].name == "CHORUS" }
        vm.setBypassCc(sample.blocks.last().cell, 30); until("a block on a CC") { unit.buffer.controllers.any { it.bypass } }
        open(bytes)
        return empty to unit.buffer
    }

    @Test fun `nothing of the preset before is left where the file says nothing`() {
        val (empty, over) = both(file())
        assertEquals(said(empty).entries.joinToString("\n"), said(over).entries.joinToString("\n"))
        assertEquals("no command is left", emptyList<Int>(), over.commands.filter { it.type != 0 }.map { it.slot })
        assertTrue(over.switches.isEmpty() && over.controllers.isEmpty())
        assertEquals("SNAPSHOT 2", over.snapshots[1].name)
    }

    @Test fun `what the file says is what comes out, the name of a snapshot never visited too`() {
        val (empty, over) = both(file(""""global":{"@tempo":90},"snapshot0":{"@name":"INTRO","@valid":true},"snapshot1":{"@name":"BRIDGE","@valid":false},"commandInst1":{"@command":18,"Channel":2,"CC":7,"Value":100,"Toggle":0},"""))
        assertEquals(said(empty).entries.joinToString("\n"), said(over).entries.joinToString("\n"))
        assertEquals(90f, over.tempo); assertEquals("BRIDGE", over.snapshots[1].name); assertEquals(listOf(0), over.commands.filter { it.type != 0 }.map { it.slot })
    }
}
