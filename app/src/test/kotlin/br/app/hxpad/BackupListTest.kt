package br.app.hxpad

import android.app.Application
import br.app.hxpad.core.FakeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What was opened to be put back, and what is kept on this device, when the session or the queue is somewhere else by then. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackupListTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private var unit = FakeUnit()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 50 }
    private val st get() = vm.state.value

    @After fun end() { vm.keptCopies().let(vm::deleteKept); vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, condition: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!condition()) { assertTrue("$what: ${st.link} ${st.message} ${st.notice}", System.currentTimeMillis() < end); Thread.sleep(5) } }
    private fun connected() { vm.takeBack(); vm.connectTo { unit }; until("connected") { st.link == Link.Connected && !st.busy && st.names.isNotEmpty() } }
    private fun done() { val at = unit.names.lastIndex; val mark = "done-${System.nanoTime()}".take(16); vm.renamePresetAt(at, mark); until("the jobs before") { st.names.getOrNull(at) == mark } }

    @Test fun `an opened backup goes with its session and is not written into the next one's unit`() {
        connected()
        val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("presets/005.hxp")); z.write(FakeUnit.sample().encode()); z.closeEntry() } }.toByteArray()
        val uri = android.net.Uri.parse("content://test/all.zip")
        org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStream(uri, zip.inputStream())
        vm.importPreset(uri); until("its list") { st.restore.size == 1 }
        vm.lend(); unit = FakeUnit(); connected()
        assertEquals(0, st.restore.size)
        unit.saves.clear(); vm.restoreAll(); done()
        assertTrue("${unit.saves}", unit.saves.isEmpty())
    }

    @Test fun `no kept copy is deleted while one is on its way back`() {
        connected()
        vm.kept.beginGroup(); vm.kept.write(Kept.PRESET, 5, "Before", "hxp", FakeUnit.sample().encode()); vm.kept.group = null
        val copy = vm.keptCopies().single()
        vm.putBack(copy, 6); vm.deleteKept(listOf(copy)); assertTrue(copy.file.exists())
        until("back") { !st.puttingBack }; assertEquals(app.getString(R.string.kept_done, "Before", "006"), st.notice)
        vm.deleteKept(listOf(copy)); assertTrue(!copy.file.exists())
    }
}
