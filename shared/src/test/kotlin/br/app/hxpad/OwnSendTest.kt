package br.app.hxpad

import br.app.hxpad.core.FakeUnit

import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Path B as a chain of its own, out by the Send jacks. The fields and numbers are those a unit's edit buffer gave back (HXtra 3.80, 27/12/2026). */
@RunWith(SystemRunner::class)
class OwnSendTest {
    private val vm = HxViewModel(testApp()).quick()
    private val st get() = vm.state.value
    private val unit: FakeUnit = Demo.unit(vm.catalog, vm.settingDefs)
    private val volume = 250

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun until(what: String, done: () -> Boolean) { val end = System.currentTimeMillis() + 20000; while (!done()) { assertTrue("$what (${st.message} ${st.notice})", System.currentTimeMillis() < end); Thread.sleep(10) } }
    /** the merge's cell: its flag, path B's output and that output's values */
    private fun merge() = unit.buffer.sections[0]!!.map!![22]!!.list!![19].map!![20]!!.map!!.let { b -> Triple((b[18] as Mp.Bool).value, b[16]!!.map!![6]!!.long, b[16]!!.map!![7]!!.map!![4]!!.list) }
    private fun blockOnB() {
        vm.connectTo { unit }; until("connected") { st.link == Link.Connected }
        vm.selectPreset(1); until("an empty preset") { st.preset == 1 && st.blocks.isEmpty() }
        vm.setModel(13, volume); until("a block on B") { st.blocks.any { it.cell == 13 } }
        assertFalse(st.ownSend)
    }
    private fun send() { vm.setOwnSend(true); until("out by the Send") { st.ownSend } }

    private fun goesAndComesBack() {
        blockOnB(); send()
        assertEquals(Triple(false, 6L, listOf(Mp.F32(0.5f), Mp.F32(0f), Mp.Bool(true))), merge())
        assertEquals("its block stays", listOf(13), unit.buffer.blocks.map { it.cell })
        vm.undo(); until("undone") { !st.ownSend }; assertEquals(0L, merge().second)
        vm.redo(); until("again") { st.ownSend }
        vm.setOwnSend(false); until("back at the mixer") { !st.ownSend }
        assertEquals(Triple(true, 0L, emptyList<Mp>()), merge()); assertTrue(st.mergeAt > 3)
    }
    @Test fun `on Line 6's firmware`() = goesAndComesBack()
    @Test fun `on HXtra`() { unit.hxtra(); goesAndComesBack() }
    @Test fun `on HXtra with More Blocks`() { unit.hxtra(moreBlocks = true); goesAndComesBack() }

    @Test fun `the split moves and path B still goes out by itself`() {
        blockOnB(); send()
        val to = if (st.splitAt == 2) 3 else 2
        vm.setRoutingPosition(HxViewModel.SPLIT, to); until("moved") { st.splitAt == to && unit.buffer.routingPosition(Preset.SPLIT) == to }
        until("still") { st.ownSend && merge().first.not() }
    }

    @Test fun `the last block of path B taken out leaves no output behind`() {
        blockOnB(); send()
        vm.remove(13); until("gone") { st.blocks.isEmpty() && !st.ownSend }
        assertEquals(0L, merge().second)
        vm.setModel(13, volume); until("another") { st.blocks.any { it.cell == 13 } }
        assertFalse("a new path B comes back at the mixer", st.ownSend)
    }

    @Test fun `the rows in series have no output of path B's own`() {
        val p = FakeUnit.snapshotSample().let { p -> if (p.blocks.any { it.row == 1 }) p else return }
        assertTrue(p.withOwnSend(true).ownSend)
        val s = p.withOwnSend(true).runningRows(Preset.SERIAL)
        assertEquals(Preset.SERIAL, s.rows); assertFalse(s.ownSend)
    }
}
