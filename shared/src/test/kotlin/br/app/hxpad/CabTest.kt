package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cabs as an HX Stomp's own presets have them (read from a unit's 126, 27/12/2026): one alone or behind an amp is the plain model,
 * and two in a block are both the one with Pan and Delay ("WithPan").
 */
@RunWith(SystemRunner::class)
class CabTest {
    private val vm = HxViewModel(testApp()).quick()
    private val st get() = vm.state.value
    private val unit: FakeUnit = Demo.unit(vm.catalog, vm.settingDefs)
    private fun id(symbol: String) = vm.catalog.id(symbol)!!
    private val cali = id("HD2_CabMicIr_4x12CaliV30"); private val green = id("HD2_CabMicIr_4x12Greenback25")

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20000; while (!done()) { assertTrue("$what (${st.message} ${st.notice})", System.currentTimeMillis() < end); Thread.sleep(10) } }
    private fun onAnEmptyPreset() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected }; vm.selectPreset(1); until("an empty preset") { st.preset == 1 && st.blocks.isEmpty() } }
    private fun held() = unit.buffer.blocks.firstOrNull { it.cell == 1 }
    private fun value(name: String) = held()!!.values[vm.catalog[held()!!.model]!!.knobs.indexOfFirst { it.name == name }]

    @Test fun `each cab has one line in the list, by a name of its own`() {
        for (c in listOf(vm.catalog, Catalog.load(testApp(), Catalog.CUSTOM))) for (shelf in listOf("cab", "cab_ir_interp")) {
            val names = c.browser.first { it.first == shelf }.second.map { it.second.name }
            assertEquals(shelf, emptyMap<String, Int>(), names.groupingBy { it }.eachCount().filter { it.value > 1 })
        }
        val old = vm.catalog.browser.first { it.first == "cab" }.second.associate { it.second.symbol to it.second.name }
        assertEquals(listOf("1x18 Del Sol", "4x12 SoloLead EM"), listOf("HD2_Cab1x18DelSol", "HD2_Cab4x12SoloLeadEM").map { old[it] })
    }

    @Test fun `a second cab makes the pair, the first keeps its values, and without it the first is alone again`() {
        onAnEmptyPreset()
        vm.setModel(1, cali); until("the cab") { held()?.model == cali && st.blocks.any { it.cell == 1 && it.model == cali } }
        val cut = vm.catalog[cali]!!.knobs.indexOfFirst { it.name == "Low Cut" }; val level = vm.catalog[cali]!!.knobs.indexOfFirst { it.name == "Level" }
        vm.setValue(1, cut, Mp.F32(123f)); vm.setValue(1, level, Mp.F32(-4f)); until("turned") { value("Level") == Mp.F32(-4f) && value("Low Cut") == Mp.F32(123f) }
        vm.setCab(1, green)
        until("the pair") { held()!!.let { it.model == vm.catalog.paired(cali) && it.secondModel == vm.catalog.paired(green) } && value("Level") == Mp.F32(-4f) }
        assertNotEquals("the pair is made of other models", cali, held()!!.model)
        assertEquals(Mp.F32(123f), value("Low Cut"))
        assertTrue("and has a Pan", vm.catalog[held()!!.model]!!.knobs.any { it.name == "Pan" } && vm.catalog[held()!!.secondModel]!!.knobs.any { it.name == "Pan" })
        until("the screen too") { st.blocks.first { it.cell == 1 }.secondModel == vm.catalog.paired(green) }
        vm.setCab(1, -1)
        until("alone") { held()!!.let { it.model == cali && it.secondModel < 0 } && value("Level") == Mp.F32(-4f) }
        assertEquals(Mp.F32(123f), value("Low Cut"))
    }

    @Test fun `an amp takes the plain cab, and an old cab another old one as it is`() {
        val amp = id("HD2_AmpBrit2204"); val old = id("HD2_Cab4x12Greenback25")
        assertEquals(listOf(amp, old), listOf(amp, old).map(vm.catalog::paired))
        onAnEmptyPreset()
        vm.setModel(1, amp); until("the amp") { st.blocks.any { it.cell == 1 && it.model == amp } }
        vm.setCab(1, green); until("its cab") { held()!!.let { it.model == amp && it.secondModel == green } }
        vm.setModel(1, old); until("an old cab") { st.blocks.any { it.cell == 1 && it.model == old } }
        vm.setCab(1, old); until("two of them") { held()!!.let { it.model == old && it.secondModel == old } }
    }
}
