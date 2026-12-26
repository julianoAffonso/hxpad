package br.app.hxpad

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.RamImage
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
import org.junit.Rule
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
    @get:Rule val compose = createComposeRule()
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

    // --- no preset loses a value over a file that is another build's

    /** A move on a unit whose build has the gate's sidechain: the value set there is in the preset at its new place. */
    private fun movesWhole() {
        val p = gated(Mp.Bool(false))
        val on = p.withValue(p.blocks.single().row, p.blocks.single().column, p.blocks.single().values.lastIndex, Mp.Bool(true))
        unit.store(10, "Gated", on); unit.store(11, "Other", FakeUnit.sample())
        unit.tells(Firmware.GATE_SIDECHAIN)
        connect()
        move(10, 11)
        assertEquals("the sidechain is still on", Mp.Bool(true), storedGate(11).last())
        assertEquals(values(gate).size + 1, storedGate(11).size)
    }

    @Test fun `Line 6's own file read, a preset moved on an HXtra unit keeps HXtra's values`() { kept(); movesWhole() }

    @Test fun `the file of a build without a knob the unit's build has takes nothing from a preset`() {
        val loop = stock.browser.first { it.first == "fxloop" }.second.first().first
        kept(build(loop to listOf("NoiseGate", "GateThreshold", "GateDecay")))
        movesWhole()
    }

    @Test fun `on a build that does not say what it has, no value is taken over the file`() {
        val p = gated(Mp.Bool(true))
        kept(build { r -> r.put("$metronome", JSONObject().put("symbol", "HD2_ClickMetronomeMono").put("name", "Metronome").put("category", "synth").put("cost", 1).put("knobs", JSONArray())) })
        unit.hxtra(); connect()
        assertEquals(Firmware.Kind.HXTRA_UNTOLD, st.runs.kind)
        assertTrue(p === vm.catalog.fit(p))
    }

    @Test fun `a unit that names no features is offered no block of HXtra's own, whatever file was read`() {
        val block = JSONObject().put("symbol", "HD2_ClickMetronomeMono").put("name", "Metronome").put("category", "synth").put("cost", 1).put("knobs", JSONArray())
        kept(build { r -> r.put("$metronome", block) })
        unit.hxtra(); connect()
        assertEquals("the file is in use", Learned.Place.PERHAPS, st.learnedUse?.place)
        assertNull(vm.catalog[metronome])
        assertTrue(vm.catalog.browser.none { (_, l) -> l.any { it.first == metronome } })
        assertEquals("one the unit holds all the same is still named", "Metronome", vm.catalog.named(metronome)?.name)
    }

    @Test fun `on an HXtra unit Line 6's file hides none of HXtra's blocks and settings`() {
        kept(); unit.tells(Firmware.METRONOME, Firmware.MORE_BLOCKS); unit.globals[245] = Mp.Int(0)
        connect()
        assertEquals("Metronome", vm.catalog[metronome]?.name)
        assertTrue(vm.settingDefs.any { it.id == 245 })
    }

    @Test fun `a fork's own knob keeps its name, whether or not the build says what it has`() {
        kept(build(gate to listOf("Bite")), file = "fork.hxf")
        val p = gated(Mp.F32(0.5f))
        for (say in listOf<FakeUnit.() -> Unit>({ hxtra() }, { tells() }, { tells("edit_keep", "bite") })) {
            unit.extras = null; unit.buildInfo = null; unit.say()
            connect()
            val b = p.blocks.single()
            assertEquals("Bite", vm.catalog.knobs(gate, b.kind, b.values).last().name)
            assertTrue(p === vm.catalog.fit(p))
            vm.lend(); vm.takeBack()
        }
    }

    @Test fun `a firmware run from RAM is judged by itself, not by the file of the one installed`() {
        kept(); connect()
        assertEquals(Firmware.Kind.STOCK, st.runs.kind); assertEquals(Learned.Place.LINE_6, st.learnedUse?.place)
        vm.lend()                                                   // as the RAM trial does
        vm.takeBack()
        connect(unit.tells(Firmware.METRONOME))
        assertEquals("Metronome", vm.catalog[metronome]?.name); assertEquals(Learned.Place.PLAIN, st.learnedUse?.place)
    }

    @Test fun `the file of the unit's own build is in use, and what the build lacks is still cut from another's preset`() {
        val p = gated(Mp.Bool(true))
        val drive = stock.browser.first { it.first == "distortion" }.second.first().first
        kept(build(drive to listOf("Bite")))
        unit.tells("edit_keep"); connect()
        assertEquals(Learned.Place.OURS, st.learnedUse?.place)
        assertEquals("Bite", vm.catalog[drive]!!.knobs.last().name)
        assertEquals(values(gate).size, vm.catalog.fit(p).blocks.single().values.size)
    }

    private fun file(catalog: String, settings: List<Settings.Def>? = Settings.load(app), product: Int = RamImage.HX_STOMP) =
        Learned.Kept(Learned.What("a.hxf", 1, 1, 0, 1L, product), Catalog.parse(catalog), settings)
    private fun runs(vararg features: String, nam: Int = 0, kind: Firmware.Kind = Firmware.Kind.HXTRA, device: String = Firmware.KNOWN_DEVICE) =
        Firmware(kind, features.toSet(), nam, Firmware.KNOWN_VERSION, device)

    @Test fun `for which unit a file is used`() {
        val custom = Catalog.load(app, Catalog.CUSTOM); val ownSettings = Settings.load(app, Settings.CUSTOM)
        fun place(f: Learned.Kept, unit: Firmware) = f.place(unit, stock, custom, Settings.load(app), ownSettings)
        val line6 = file(asset(Catalog.STOCK))
        assertEquals(Learned.Place.LINE_6, place(line6, runs(kind = Firmware.Kind.STOCK)))
        // it does not say whose it is: a build that changes no name has the same ones
        assertEquals(Learned.Place.PLAIN, place(line6, runs(Firmware.REAL_COSTS)))
        assertEquals(Learned.Place.PLAIN, place(line6, runs(kind = Firmware.Kind.HXTRA_UNTOLD)))
        // HXtra with everything, and that build less one thing
        val all = file(asset(Catalog.CUSTOM), ownSettings)
        val has = arrayOf(Firmware.FX_GATE, Firmware.GATE_SIDECHAIN, Firmware.DIST_XOVER, Firmware.GR, Firmware.DI_BLEND, Firmware.BASSIST, Firmware.METRONOME, Firmware.MIDI_BLOCK,
            Firmware.PHONES_BLOCK, Firmware.HOLD_SUSTAIN, Firmware.LONG_PRESS, Firmware.IO_METER, Firmware.MORE_BLOCKS, Firmware.VOLUME_OFF, "dsp_meter")
        assertEquals(Learned.Place.OURS, place(all, runs(*has, "splash", "a feature of tomorrow", nam = 2)))
        assertEquals("no captures on the unit", Learned.Place.OTHER_BUILD, place(all, runs(*has)))
        for (f in has) assertEquals(f, if (f == Firmware.BASSIST) Learned.Place.OURS else Learned.Place.OTHER_BUILD, place(all, runs(*(has.toList() - f).toTypedArray(), nam = 2)))
        // the unit has what the file has nothing of
        val plain = file(build(gate to listOf("Bite")))
        assertEquals(Learned.Place.OURS, place(plain, runs("splash")))
        for (f in has.toList() - Firmware.GATE_SIDECHAIN) assertEquals(f, Learned.Place.OTHER_BUILD, place(plain, runs(f)))
        assertEquals("the gate has a knob the app does not know: it may be the feature's", Learned.Place.OURS, place(plain, runs(Firmware.GATE_SIDECHAIN)))
        assertEquals("no settings could be read: they say nothing", Learned.Place.OURS, place(file(build(gate to listOf("Bite")), null), runs(Firmware.MORE_BLOCKS)))
        // a unit that does not say
        assertEquals(Learned.Place.PERHAPS, place(plain, runs())); assertEquals(Learned.Place.PERHAPS, place(plain, runs(kind = Firmware.Kind.HXTRA_UNTOLD)))
        // the bigger unit's file, and this one's there; one kept before that was told goes by the rest
        val xl = file(build(gate to listOf("Bite")), null, RamImage.HX_STOMP_XL)
        assertEquals(Learned.Place.OTHER_UNIT, place(xl, runs("splash"))); assertEquals(Learned.Place.OTHER_UNIT, place(xl, runs(kind = Firmware.Kind.STOCK)))
        assertEquals(Learned.Place.OURS, place(xl, runs("splash", device = "P34"))); assertEquals(Learned.Place.OTHER_UNIT, place(plain, runs("splash", device = "P34")))
        assertEquals(Learned.Place.OURS, place(file(build(gate to listOf("Bite")), null, 0), runs("splash")))
    }

    @Test fun `a file that names its build's features is told by them alone`() {
        val custom = Catalog.load(app, Catalog.CUSTOM); val ownSettings = Settings.load(app, Settings.CUSTOM)
        fun Learned.Kept.says(vararg features: String, nam: Int = 0) = Learned.Kept(what.copy(features = features.toSet(), namSlots = nam), catalog, settings)
        fun place(f: Learned.Kept, unit: Firmware) = f.place(unit, stock, custom, Settings.load(app), ownSettings)
        val line6 = file(asset(Catalog.STOCK)); val all = file(asset(Catalog.CUSTOM), ownSettings)
        for (f in listOf(line6, all)) {         // whatever its knobs and settings would say
            assertEquals(Learned.Place.OURS, place(f.says("build_info", "real_costs"), runs("real_costs", "build_info")))
            assertEquals("one more", Learned.Place.OTHER_BUILD, place(f.says("build_info", "real_costs", "splash"), runs("build_info", "real_costs")))
            assertEquals("one less", Learned.Place.OTHER_BUILD, place(f.says("build_info"), runs("build_info", "real_costs")))
            assertEquals(Learned.Place.OURS, place(f.says("build_info", nam = 2), runs("build_info", nam = 2)))
            assertEquals("other slots", Learned.Place.OTHER_BUILD, place(f.says("build_info", nam = 1), runs("build_info", nam = 2)))
            assertEquals(Learned.Place.LINE_6, place(f.says("build_info"), runs(kind = Firmware.Kind.STOCK)))
            assertEquals(Learned.Place.OTHER_UNIT, place(f.says("build_info"), runs("build_info", device = "P34")))
        }
        // the unit was asked for the same reply and has none: it does not run a build that holds one
        for (f in listOf(line6, all)) assertEquals(Learned.Place.OTHER_BUILD, place(f.says("build_info"), runs(kind = Firmware.Kind.HXTRA_UNTOLD)))
    }

    @Test fun `the file of a build that changes no name is in use on it`() {
        val f = Learned.Kept(Learned.What("costs.hxf", 823, 37, 0, 1L, RamImage.HX_STOMP, setOf("build_info", Firmware.REAL_COSTS)), stock, Settings.load(app))
        Learned(app).keep(Learned.Fresh(f, asset(Catalog.STOCK), asset(Settings.STOCK)))
        unit.tells("build_info", Firmware.REAL_COSTS); connect()
        assertEquals(Learned.Place.OURS, st.learnedUse?.place)
        compose.setContent { LearnDialog(st, vm) {} }
        compose.onNodeWithText(text(R.string.learn_done, "costs.hxf", 823, 37)).assertExists()
    }

    @Test fun `the window says whether the file is in use, with what is shown from it, and why not`() {
        val own = JSONArray(asset(Settings.STOCK)).put(setting(230, "Snapshot BankSel"))
        kept(build(gate to listOf("Bite")), own.toString())
        unit.tells("more_snapshots"); connect()
        val shown = mutableStateOf(st)
        compose.setContent { LearnDialog(shown.value, vm) {} }
        val eq = Settings.learned("[]").size
        assertEquals(vm.settingDefs.size - eq, st.learnedUse!!.settings); assertEquals(38, st.learnedUse!!.settings)
        compose.onNodeWithText(text(R.string.learn_done, "mine.hxf", vm.catalog.size, 38)).assertExists()
        for ((place, id) in listOf(Learned.Place.LINE_6 to R.string.learn_kept_line6, Learned.Place.OTHER_BUILD to R.string.learn_kept_build, Learned.Place.OTHER_UNIT to R.string.learn_kept_unit,
            Learned.Place.PLAIN to R.string.learn_kept_plain)) {
            shown.value = st.copy(learnedUse = Learned.Use(place, 823, 0))
            compose.onNodeWithText(text(id, "mine.hxf")).assertExists()
            compose.onNodeWithText(text(R.string.learn_no_settings)).assertDoesNotExist()
        }
        shown.value = st.copy(learnedUse = null)        // no unit there yet
        compose.onNodeWithText(text(R.string.learn_kept, "mine.hxf")).assertExists()
    }
    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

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
