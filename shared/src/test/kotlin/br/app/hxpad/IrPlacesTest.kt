package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import br.app.hxpad.core.irClash
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.readsOnce
import br.app.hxpad.platform.testApp
import br.app.hxpad.platform.writes
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The two places a preset has for IRs, which the newer cabs take too: a unit refuses one too many with its "no DSP", with DSP to spare. */
@RunWith(SystemRunner::class)
class IrPlacesTest {
    private val app = testApp()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val unit: FakeUnit = Demo.unit(vm.catalog, vm.settingDefs)
    private val limit = app.getString(R.string.why_ir_limit)
    private val noDsp = app.getString(R.string.why_no_dsp)

    /**
     * What an HX Stomp said on 28/12/2026 (HXtra 1.3 on 3.80), each row in an empty preset, a block after the other: a model, or
     * an amp or a cab with its second one; "!" is a refusal, always -306. 149, 150 and 708 are the IRs (1024, 2048, dual), 719 a newer cab and
     * 740 the same as one of two, 50 a classic cab, 6 an amp.
     */
    private val said = """
        150 | 150 !150 | 149 149 | 149 149 !149 | 150 !149 | 149 !150 | 708 | 708 !149 | 708 !150 | 708 !708
        719 | 719 719 | 719 719 !719 | 740/740 | 740/740 !719 | 740/740 !740/740
        719 !150 | 150 !719 | 719 149 | 719 149 !149 | 719 719 !149 | 740/740 !149 | 740/740 !150 | 719 !708
        50 150 | 50 150 !149 | 6/719 | 6/719 149 | 6/719 !150 | 150 !6/719 | 6/50 150 | 150 6/50
    """.trim().lines().flatMap { it.split('|') }.map { row -> row.trim().split(' ') }

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20000; while (!done()) { assertTrue("$what (${st.message} ${st.notice})", System.currentTimeMillis() < end); Thread.sleep(10) } }
    private fun onAnEmptyPreset() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected }; empty(1) }
    private fun empty(n: Int) { vm.selectPreset(n); until("an empty preset") { st.preset == n && st.blocks.isEmpty() && !st.busy } }
    private fun put(cell: Int, model: Int) { vm.setModel(cell, model); until("model $model") { st.blocks.any { it.cell == cell && it.model == model } } }
    private fun ampWith(cab: Int) { put(1, AMP); vm.setCab(1, cab); until("its cab") { st.blocks.any { it.secondModel == cab } } }
    private fun held(cell: Int) = unit.buffer.blocks.any { it.cell == cell }

    @Test fun `the rule and the made-up unit say what a unit said, in every combination tried on it`() {
        assertEquals(32, said.size)
        val s = Session(unit, settleMs = 1)
        for (row in said) {
            s.select(1)
            for ((i, b) in row.withIndex()) {
                val (model, second) = b.removePrefix("!").split('/').map(String::toInt).let { it[0] to (it.getOrNull(1) ?: -1) }
                val refused = b.startsWith("!")
                assertEquals("the rule, $row at $b", refused, s.preset().irClash(i + 1, model, second) { vm.catalog.named(it)?.symbol })
                val answer = try { s.setModel(i + 1, model, second); null } catch (e: RefusedException) { e }
                assertEquals("the unit, $row at $b", refused, answer != null)
                if (refused) assertTrue(answer!!.noDsp)
            }
        }
        s.close()
    }

    @Test fun `an IR of 2048 beside an amp with a newer cab is refused for the IRs, and goes in with a classic cab`() {
        onAnEmptyPreset()
        ampWith(NEWER)
        vm.setModel(2, IR_2048); until("said") { st.message.isNotEmpty() }
        assertEquals(limit, st.message); assertTrue(!held(2)); vm.clearMessage()
        put(2, IR_1024)
        empty(2)
        ampWith(CLASSIC); put(2, IR_2048)
        assertEquals("", st.message)
    }

    @Test fun `a cab that finds no place is told so, and the block stays as it was`() {
        onAnEmptyPreset()
        put(2, IR_2048); put(1, AMP)
        vm.setCab(1, NEWER); until("said") { st.message.isNotEmpty() }
        assertEquals(limit, st.message); assertTrue(unit.buffer.blocks.first { it.cell == 1 }.let { it.model == AMP && it.secondModel < 0 }); vm.clearMessage()
        vm.setCab(1, CLASSIC); until("the classic one") { st.blocks.any { it.secondModel == CLASSIC } }
        // the second cab of a pair is one more
        empty(2); put(1, NEWER); put(2, IR_1024)
        vm.setCab(1, NEWER); until("said") { st.message.isNotEmpty() }
        assertEquals(limit, st.message); assertEquals(NEWER, unit.buffer.blocks.first { it.cell == 1 }.model)
    }

    @Test fun `a real lack of DSP keeps its own words, for an IR too`() {
        onAnEmptyPreset()
        val was = unit.cost
        unit.cost = { p -> unit.dspLimit + (if (p.blocks.isEmpty()) 0 else 1) }
        for (m in listOf(IR_2048, NEWER, AMP)) { vm.setModel(1, m); until("said") { st.message.isNotEmpty() }; assertEquals(noDsp, st.message); vm.clearMessage() }
        unit.cost = was; ampWith(NEWER)
        unit.cost = { p -> unit.dspLimit + (if (p.blocks.size == 1) 0 else 1) }
        vm.setModel(2, IR_1024); until("said") { st.message.isNotEmpty() }
        assertEquals("there is a place for it, so it is the DSP", noDsp, st.message)
    }

    @Test fun `a pasted IR that finds no place says why`() {
        onAnEmptyPreset()
        put(1, IR_2048); vm.copyBlock(1); until("copied") { vm.clip.value != null }
        empty(2); ampWith(NEWER)
        vm.pasteBlock(3); until("said") { st.notice.isNotEmpty() }
        assertEquals(app.getString(R.string.block_paste_ir, vm.catalog[IR_2048]!!.name), st.notice)
        assertTrue(limit in st.notice); assertTrue(!held(3))
    }

    @Test fun `a file of HX Edit with one IR too many says which block and why`() {
        onAnEmptyPreset()
        val rule = unit.irTakes
        unit.irTakes = null
        ampWith(NEWER); put(2, IR_2048); vm.save(1, "Irs"); until("saved") { unit.saves.isNotEmpty() && !st.busy }
        val uri = Uri.parse("content://test/irs.hlx"); val out = ByteArrayOutputStream()
        app.writes(uri, out)
        vm.exportPreset(1, hlx = true); vm.exportTo(uri); until("exported") { out.size() > 0 && st.notice.isNotEmpty() }; vm.clearNotice()
        unit.irTakes = rule
        empty(3)
        app.readsOnce(uri, out.toByteArray().inputStream())
        vm.importPreset(uri); until("told") { limit in st.notice }
        assertTrue(held(1)); assertTrue(!held(2))
    }

    @Test fun `an assistant is told it is the IRs`() {
        onAnEmptyPreset(); ampWith(NEWER)
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, _ -> AssistantTools(vm, { made }, by, 5000) }, listOf(0))
        try {
            AssistantTools(vm, { made }, "test", 5000).call("add_block", JSONObject().put("preset", 1).put("block", "A2").put("model_id", IR_2048))
            fail("not refused")
        } catch (e: Refused) { assertTrue(e.message, limit in e.message.orEmpty()) } finally { made.close() }
        assertNotEquals(limit, noDsp)
    }

    private companion object {
        const val AMP = 6; const val CLASSIC = 50; const val NEWER = 719; const val IR_1024 = 149; const val IR_2048 = 150
    }
}
