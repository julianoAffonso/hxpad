package br.app.hxpad

import android.app.Application
import android.net.Uri
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * What a firmware file's names ([Learned]) do in a session: which unit they are used for, that no preset loses a value over
 * them, and what becomes of a reading when the unit goes away meanwhile. The files kept are made here, from the app's own
 * catalogs, as version 0.1.261 kept them; the units are core's fake one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LearnedUseTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val unit = FakeUnit()
    private val vm by lazy { HxViewModel(app).also { it.newSession = { link -> Session(link, 3000, 20) } } }
    private val st get() = vm.state.value
    private val stock = Catalog.load(app, Catalog.STOCK)
    private val gate = stock.id("HD2_GateNoiseGateMono")!!
    private val metronome = 181

    @After fun end() { vm.lend(); assertEquals(emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what ($st)".take(600)); Thread.sleep(5) }
    }
    private fun asset(name: String) = app.assets.open(name).bufferedReader().use { it.readText() }
    private fun connect(to: FakeUnit = unit) { to.again(); vm.connectTo { to }; until("connected") { st.link == Link.Connected } }
    private fun FakeUnit.tells(vararg features: String, slots: Long = 0) = apply {
        buildInfo = Mp.map(0L to Mp.Int(1), 1L to Mp.Arr(features.map { Mp.Str("$it\u0000") }), 2L to Mp.Int(slots), 3L to Mp.map()) }

    /** The files as 0.1.261 left them. */
    private fun kept(catalog: String = asset(Catalog.STOCK), settings: String? = asset(Settings.STOCK), file: String = "mine.hxf") {
        val dir = File(app.filesDir, "learned").apply { mkdirs() }
        File(dir, "catalog.json").writeText(catalog)
        if (settings != null) File(dir, "settings.json").writeText(settings)
        File(dir, "what.json").writeText(JSONObject().put("file", file).put("models", JSONObject(catalog).length()).put("settings", settings?.let { JSONArray(it).length() } ?: 0).put("leftOut", 0).put("at", 1L).toString())
    }
    /** Line 6's catalog with knobs put after a model's own. */
    private fun build(vararg knobs: Pair<Int, List<String>>, change: (JSONObject) -> Unit = {}): String {
        val root = JSONObject(asset(Catalog.STOCK))
        for ((id, names) in knobs) for (n in names) root.getJSONObject("$id").getJSONArray("knobs")
            .put(JSONObject().put("id", n).put("name", n).put("type", if (n == "InputSidechain") "bool" else "float").put("min", 0).put("max", 1).put("default", 0).put("display", ""))
        change(root)
        return root.toString()
    }
    private fun setting(id: Int, name: String) = JSONObject().put("id", id).put("page", "Footswitches").put("name", name).put("type", "enum").put("min", 0).put("max", 1).put("default", 0)
        .put("options", JSONArray().put(JSONObject().put("value", 0).put("label", "Off")).put(JSONObject().put("value", 1).put("label", "On"))).put("readonly", true)

    private fun values(id: Int) = stock[id]!!.knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
    /** The unit gives its gate these values after Line 6's; a preset with that gate, as it saves it. */
    private fun gated(vararg more: Mp): Preset {
        unit.models[gate] = values(gate) + more
        val other = FakeUnit().also { it.models[gate] = values(gate) + more }
        val s = Session(other, 3000, 20)
        try { s.setModel(1, gate); return s.preset() } finally { s.close() }
    }
    private fun storedGate(slot: Int) = Preset.decode(unit.stored[slot]!!).blocks.single().values
    private fun move(from: Int, to: Int) {
        vm.carryPreset(from); vm.movePreset(to, true)
        until("moved", 60000) { !st.reordering && st.carried < 0 && st.backup == null && unit.saves.size >= 2 }
    }

    // --- a reading while the unit comes and goes

    /** A file that is being read until [gate] opens, and how often it was opened. */
    private inner class Slow(name: String, private val then: () -> Int = { -1 }) {
        val uri: Uri = Uri.parse("content://test/$name")
        val go = CountDownLatch(1); val opens = AtomicInteger()
        init { shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { opens.incrementAndGet(); object : InputStream() { override fun read(): Int { go.await(); return then() } } } }
    }

    @Test fun `the names in use and a reading under way outlive the session`() {
        kept(); connect()
        until("what is kept is shown") { st.learned != null }
        val slow = Slow("slow.hxf")
        vm.learn(slow.uri)
        until("reading") { st.learning && slow.opens.get() == 1 }
        vm.lend()
        assertEquals("mine.hxf", st.learned?.file); assertTrue(st.learning)
        vm.takeBack()
        // one at a time, and nothing is forgotten under it
        val second = Slow("second.hxf"); second.go.countDown()
        vm.learn(second.uri); vm.forgetLearned()
        Thread.sleep(200)
        assertEquals(0, second.opens.get()); assertEquals("mine.hxf", Learned(app).what?.file)
        slow.go.countDown()
        until("refused") { !st.learning && st.learnError.isNotEmpty() }
        val why = st.learnError
        connect(); vm.lend()
        assertEquals(why, st.learnError); assertEquals("mine.hxf", st.learned?.file)
        // and the next is taken
        vm.takeBack(); vm.learn(second.uri)
        until("read") { second.opens.get() == 1 && !st.learning }
    }

    @Test fun `a file too big for the memory is said, and the app goes on`() {
        kept()
        val big = Slow("big.hxf") { throw OutOfMemoryError("test") }; big.go.countDown()
        vm.learn(big.uri)
        until("said") { !st.learning && st.learnError.isNotEmpty() }
        assertEquals(app.getString(R.string.learn_no_memory), st.learnError)
        assertEquals("mine.hxf", Learned(app).what?.file)
    }

    @Test fun `whatever is read or forgotten meanwhile, the firmware of the last session holds`() {
        val told = Firmware(Firmware.Kind.HXTRA, setOf(Firmware.METRONOME), version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE)
        val plain = Firmware(Firmware.Kind.STOCK, version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE)
        vm.use(plain)
        repeat(300) {
            val go = CountDownLatch(1)
            val other = thread { go.await(); vm.forgetLearned() }
            // at another moment of the other's each round
            val session = thread { go.await(); val from = System.nanoTime(); while (System.nanoTime() - from < it % 60 * 20_000L) Unit; vm.use(told) }
            go.countDown(); other.join(); session.join()
            until("nothing under way") { !st.learning }
            assertEquals("round $it", told, st.runs)
            assertNotNull("round $it: the catalog is that firmware's", vm.catalog[metronome])
            vm.use(plain)
        }
    }

    // --- a build's own settings

    @Test fun `a setting of the build's own that the app does not know is shown, and only shown`() {
        val s = JSONArray(asset(Settings.STOCK)).put(setting(230, "Snapshot BankSel"))
        kept(build(gate to listOf("Bite")), s.toString())
        unit.tells("more_snapshots"); unit.globals[230] = Mp.Int(1)
        connect()
        val d = vm.settingDefs.firstOrNull { it.id == 230 }
        assertEquals("Snapshot BankSel", d?.name)
        assertTrue(d!!.readonly)
        // also where the unit takes its own settings over USB: the app writes only the ones it knows
        assertTrue(Settings.locked(d, takesOwn = true)); assertTrue(Settings.locked(d.copy(id = 245), takesOwn = false)); assertFalse(Settings.locked(d.copy(id = 245), takesOwn = true))
    }
}
