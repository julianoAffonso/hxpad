package br.app.hxpad

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** "Try without a unit": the app with its own made-up unit (Demo.kt), from the waiting screen and back to it. */
@RunWith(SystemRunner::class)
class DemoTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value

    @After fun end() { vm.lend() }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(10) }
    }

    @Test fun `the demonstration opens the sample, takes edits, and is left`() {
        vm.connectDemo()
        until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }
        assertTrue(st.demo)
        assertEquals(Demo.NAME, st.names[0])
        assertEquals(Demo.NAME, st.name)
        assertTrue("the DSP count is the blocks' own", st.dsp > 1800)

        // an empty slot, and a block of the catalog put into it
        vm.changePreset(10)
        until("the empty preset") { st.preset == 10 && st.blocks.isEmpty() }
        assertEquals(1800, st.dsp)
        val model = vm.catalog.browser.first().second.first().first
        vm.setModel(Preset.ROW_A.first(), model)
        until("the block") { st.blocks.any { it.model == model } }
        until("its cost counted") { st.dsp == 1800 + (vm.catalog[model]?.cost ?: 0) }

        // the Global Settings are all there, at the catalog's values
        vm.loadSettings()
        until("the settings") { !st.settingsLoading && st.settings.size == vm.settingDefs.size }

        vm.leaveDemo()
        until("left") { st.link == Link.NoUnit }
        assertFalse(st.demo)
    }

    @Test fun `every cab and looper of the demonstration has its knobs' names`() {
        val unit = Demo.unit(vm.catalog, vm.settingDefs)
        val cabs = vm.catalog.blocks.filter { it.second.category in setOf("cab", "cab_ir_interp", "looper") }
        assertTrue(cabs.isNotEmpty())
        val nameless = cabs.filter { (id, _) -> vm.catalog.knobs(id, 0, unit.models.getValue(id)).isEmpty() }
        assertEquals(emptyList<String>(), nameless.map { it.second.name })
    }

    @Test fun `a demonstration begun again starts from the sample as it was`() {
        vm.connectDemo()
        until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }
        val blocks = st.blocks.size
        val b = st.blocks.first { it.values.any { v -> v is Mp.F32 } }
        vm.setValue(b.cell, b.values.indexOfFirst { it is Mp.F32 }, Mp.F32(0.123f))
        until("the edit") { st.modified }
        vm.leaveDemo()
        until("left") { st.link == Link.NoUnit }
        vm.connectDemo()
        until("connected again") { st.link == Link.Connected && st.blocks.size == blocks }
        assertTrue(st.demo)
        assertFalse("nothing of the first visit is left", st.modified)
    }

    @Test fun `a bridge's link accepted in the demonstration leaves it and connects`() {
        val code = br.app.hxpad.core.PairingCode.random()
        val unit = br.app.hxpad.core.FakeUnit()
        val server = br.app.hxpad.core.BridgeServer(code, { unit.again(); unit }, { })
        try {
            val port = server.listen(listOf(java.net.InetAddress.getLoopbackAddress()), 0)
            vm.connectDemo()
            until("the demonstration") { st.link == Link.Connected && st.demo && !st.busy }
            assertTrue(vm.connectOffered(Bridges.Bridge("made up", "127.0.0.1", port, code.text)))
            until("the unit") { st.link == Link.Connected && !st.demo && st.names[0] != Demo.NAME }
            vm.lend()
        } finally { server.close() }
    }
}
