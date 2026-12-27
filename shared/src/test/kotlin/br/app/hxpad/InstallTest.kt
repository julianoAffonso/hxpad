package br.app.hxpad

import br.app.hxpad.core.InstallerFixtures
import br.app.hxpad.core.RamRunException
import br.app.hxpad.core.SimulatedUnit
import br.app.hxpad.core.SimulatedUpdater
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.reads
import br.app.hxpad.platform.testApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** An install as the app does it, from the picked file to the unit back, on a unit made up of its three USB devices and Line 6's updater (core's stand-ins). */
@RunWith(SystemRunner::class)
class InstallTest {
    private val app = testApp()
    private val uri = Uri.parse("content://test/mine.hxf")
    private var lent = 0
    private var back = 0
    /** what the app says of itself while the unit is written */
    private var working = 0

    private fun run(unit: SimulatedUnit, write: Boolean, lend: () -> Unit = { lent++ }, during: (InstallModel) -> Unit = {}): InstallState {
        app.reads(uri) { InstallerFixtures.hxf().inputStream() }
        val model = InstallModel(app) { _, gaveUp -> object : br.app.hxpad.core.Installer.Host by unit { override fun cancelled() = gaveUp() } }
        model.pick(uri); model.start(write, lend, { back++ })
        during(model)
        val until = System.currentTimeMillis() + 60_000
        while (model.state.value.busy && System.currentTimeMillis() < until) Thread.sleep(5)
        // the work is told as ended after the state is
        while (UnitWork.running.value > 0 && System.currentTimeMillis() < until) Thread.sleep(5)
        assertEquals(0, UnitWork.firmware.value)
        assertEquals("no copy is left", emptyList<String>(), File(app.noBackupFilesDir, "install").list().orEmpty().toList())
        return model.state.value
    }

    @Test fun `a firmware goes in whole, but for the bootloader, and the app takes the unit back`() {
        val unit = SimulatedUnit { if (it == "updater") working = UnitWork.firmware.value }
        val st = run(unit, write = true)
        assertEquals("", st.error); assertEquals(InstallEnd.Installed, st.end); assertEquals(4, st.step)
        assertEquals(listOf(0) + (2 until 15), unit.sim.begun)
        assertFalse(unit.sim.bootloaderCopied); assertFalse(unit.sim.unmodelled)
        val images = InstallerFixtures.images()
        for (i in unit.sim.begun) assertTrue("image $i", unit.sim.store[i].copyOfRange(512, unit.sim.store[i].size).let { it.copyOf(images[i].payload.size).contentEquals(images[i].payload) })
        assertEquals("nothing else opened the unit meanwhile", 1, working)
        assertEquals(1, lent); assertEquals(1, back)
    }

    @Test fun `a check writes nothing, and leaves the unit in its updater for the user to turn off`() {
        val unit = SimulatedUnit()
        val st = run(unit, write = false)
        assertEquals(InstallEnd.Checked, st.end)
        assertEquals(0, unit.sim.writes); assertEquals(emptyList<Int>(), unit.sim.begun)
        assertEquals(1, lent); assertEquals(0, back)
    }

    @Test fun `giving up before the first image writes nothing`() {
        lateinit var model: InstallModel
        val held = java.util.concurrent.CountDownLatch(1)
        val unit = SimulatedUnit { if (it == "control") { held.await(); model.cancel() } }
        val st = run(unit, write = true) { model = it; held.countDown() }
        assertEquals(InstallEnd.Failed, st.end); assertFalse(st.wrote); assertFalse(st.untouched)
        assertEquals(app.getString(R.string.ram_trial_cancelled), st.error)
        assertEquals(0, unit.sim.writes); assertEquals(0, back)
    }

    @Test fun `once the unit is being written no wish to stop is heard`() {
        val unit = SimulatedUnit()
        val st = run(unit, write = true) { m -> while (m.state.value.busy && m.state.value.step < 3) Thread.yield(); m.cancel() }
        assertEquals("", st.error); assertEquals(InstallEnd.Installed, st.end)
    }

    @Test fun `a cable that drops while an image goes is told as half written`() {
        val unit = SimulatedUnit(SimulatedUpdater(dropAfter = 9 to 0))
        val st = run(unit, write = true)
        assertEquals(InstallEnd.Failed, st.end); assertTrue(st.wrote); assertFalse(st.untouched)
        assertEquals(app.getString(R.string.install_dropped), st.error)
        assertEquals("the unit is not looked for: it has to be turned off", 0, back)
    }

    @Test fun `a unit the app does not let go in time is not touched`() {
        val unit = SimulatedUnit()
        val st = run(unit, write = true, lend = { throw RamRunException("busy") })
        assertEquals(InstallEnd.Failed, st.end); assertTrue(st.untouched); assertFalse(st.wrote); assertEquals("busy", st.error)
        assertEquals(1, unit.stage); assertEquals(0, unit.sim.writes)
    }
}
