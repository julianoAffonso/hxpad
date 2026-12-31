package br.app.hxpad

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import br.app.hxpad.core.BridgeServer
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.Preset
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetAddress

/**
 * What happens while something of the app is open or on its way: the unit goes to another preset under a window, it refuses what
 * was asked, Android ends the app behind the file picker, a reading is owed. Core's fake unit, and the real screens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-mdpi", application = Application::class)
class MeanwhileTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = RuntimeEnvironment.getApplication()
    private val unit = FakeUnit()
    private val sample = FakeUnit.sample()
    private val vm = made()
    private val st get() = vm.state.value

    private fun made(saved: SavedStateHandle = SavedStateHandle()) = HxViewModel(app, saved).quick()

    init { stock(unit) }
    private fun stock(u: FakeUnit) {
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) u.models[id] = m.knobs.map { k ->
            when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        for (b in sample.blocks) {
            u.models[b.model] = b.values.map { if (it is Mp.F32) Mp.F32(0f) else it }
            if (b.secondModel >= 0) u.models[b.secondModel] = b.second.map { if (it is Mp.F32) Mp.F32(0f) else it }
        }
        u.store(7, "Sample", sample); u.store(20, "Other", sample)
    }

    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, of: HxViewModel = vm, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${of.state.value.let { "link ${it.link}, message \"${it.message}\", notice \"${it.notice}\", error \"${it.error}\", target ${it.target}" }})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected } }
    private fun done() { val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex; vm.renamePresetAt(at, mark); until("the jobs before $mark") { st.names.getOrNull(at) == mark } }
    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun count(command: Int) = unit.commands().count { it == command }
    /** The unit's own footswitches took it to another preset. */
    private fun unitGoesTo(n: Int, tell: Boolean = true) {
        unit.current = n; unit.buffer = Preset.decode(unit.stored[n]!!); unit.modified = false
        if (tell) unit.tell()
    }
    private fun into(uri: Uri) = ByteArrayOutputStream().also { shadowOf(app.contentResolver).registerOutputStream(uri, it) }
    private fun from(uri: Uri, bytes: ByteArray) = shadowOf(app.contentResolver).registerInputStream(uri, bytes.inputStream())

    // --- what is open is about the preset it was opened on

    @Test fun `no edit of one preset is made to the one the unit went to`() {
        connect(); vm.selectPreset(7); done()
        val cell = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }.cell
        val free = (Preset.ROW_A + Preset.ROW_B).first { c -> sample.blocks.none { it.cell == c } }
        val model = vm.catalog.browser.first { it.first == "delay" }.second.first().first
        vm.copyBlock(cell); done()
        val edits = listOf<Pair<String, () -> Unit>>(
            "a model" to { vm.setModel(free, model) },
            "a cab" to { vm.setCab(cell, -1) },
            "a held footswitch" to { vm.setHeldController(cell, 0, 20, Mp.F32(0f) to Mp.F32(1f)) },
            "a MIDI controller" to { vm.setMidiController(cell, 0, 30) },
            "a bypass by MIDI" to { vm.setBypassCc(cell, 21) },
            "a command" to { vm.setCommand(6, 3, listOf(1, 2)) },
            "all the commands" to { vm.clearCommands() },
            "a move" to { vm.startMove(cell); vm.moveTo(free) },
            "a drag" to { vm.drop(cell, free) },
            "a paste" to { vm.pasteBlock(free) },
            "an IR" to { vm.pickIr(cell, 0, 3) },
            "a snapshot's name" to { vm.renameSnapshot(1, "Solo") },
            "a snapshot copied" to { vm.copySnapshot() },
            "a snapshot pasted" to { vm.pasteSnapshot() })
        val writes = setOf(0x15, 0x1e, 0x28, 0x29, 0x2b, 0x47, 0x59, 0x5a, 0x5b)
        for ((what, edit) in edits) {
            vm.selectPreset(7); done(); vm.clearNotice(); unit.calls.clear()
            unitGoesTo(20, tell = false); val held = unit.buffer.encode()
            edit(); done()
            assertArrayEquals(what, held, unit.buffer.encode())
            assertEquals(what, emptyList<Int>(), unit.commands().filter { it in writes })
            assertEquals(what, text(R.string.edit_elsewhere), st.notice)
            assertEquals(what, 20, st.preset); assertEquals(what, "", st.message)
        }
        assertFalse(st.modified)
    }

    @Test fun `a block copied as the unit left is the one the screen had, not the other preset's`() {
        connect(); vm.selectPreset(7); done()
        val b = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }
        unit.store(20, "Other", sample.withValue(b.row, b.column, 0, Mp.F32(0.123f)))
        unitGoesTo(20, tell = false)
        vm.copyBlock(b.cell); done()
        assertEquals(b.values[0], vm.clip.value!!.values[0])
    }

    private fun openModels() {
        compose.waitForIdle()
        if (st.selected == 0) vm.select(sample.blocks.first().cell)
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.model)).performClick(); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.pick_model), substring = true).assertExists()
    }

    @Test fun `the list of models closes when the unit goes to another preset, and says why`() {
        connect(); vm.selectPreset(7); done()
        compose.setContent { MaterialTheme(darkColorScheme()) { App(vm, {}, {}, {}, {}) } }
        openModels()
        unitGoesTo(20); until("there") { st.preset == 20 }; compose.waitForIdle()
        compose.onNodeWithText(text(R.string.pick_model), substring = true).assertDoesNotExist()
        assertEquals(text(R.string.edit_elsewhere), st.notice)
        vm.clearNotice(); compose.waitForIdle()
        openModels()       // and one opened on this preset stays
        assertEquals("", st.notice)
    }

    @Test fun `a list of models that Android brings back over another preset does not stay`() {
        connect(); vm.selectPreset(7); done()
        val late = made()
        var here = vm
        try {
            val tester = StateRestorationTester(compose)
            tester.setContent { MaterialTheme(darkColorScheme()) { App(here, {}, {}, {}, {}) } }
            openModels()
            vm.lend(); unit.again(); unitGoesTo(20, tell = false)
            late.connectTo { unit }; until("connected again", of = late) { late.state.value.link == Link.Connected }
            here = late
            tester.emulateSavedInstanceStateRestore(); compose.waitForIdle()
            compose.onNodeWithText(text(R.string.pick_model), substring = true).assertDoesNotExist()
            assertEquals(text(R.string.edit_elsewhere), late.state.value.notice)
        } finally { late.lend() }
    }

    private fun blank(preset: Int) = UiState(link = Link.Connected, runs = HXTRA, preset = preset, writesOwnSettings = true, commands = List(13) { Preset.Command(it, 0, emptyList()) })

    @Test fun `a command not sent yet is not carried to another preset`() {
        vm.use(HXTRA)
        var shown by mutableStateOf(blank(1))
        compose.setContent { MaterialTheme(darkColorScheme()) { CommandCenter(shown, vm.labels, vm.settingDefs, Refs(), FsActions({ _, _, _ -> }, { _, _ -> }, { _, _ -> }), {}, start = 1) } }
        val kinds = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        compose.onAllNodes(kinds and hasContentDescription(vm.labels(Commands.name(Commands.offered(1).first { it != 0 })))).onFirst().performClick()
        compose.onNodeWithText(text(R.string.cmd_apply)).assertExists()
        shown = shown.copy(name = "the same one"); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.cmd_apply)).assertExists()
        shown = shown.copy(preset = 2); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.cmd_apply)).assertDoesNotExist()
    }

    @Test fun `the question about a held footswitch goes away with the preset it was asked on`() {
        vm.use(HXTRA)
        fun off(id: Int) = id to Mp.Int(vm.settingDefs.first { it.id == id }.options.first { it.second == "Off" }.first.toLong())
        val settings = vm.settingDefs.associate { d -> d.id to when { d.options.isNotEmpty() -> Mp.Int(d.options.first().first.toLong()); d.type == "bool" -> Mp.Bool(true); d.type == "float" -> Mp.F32(d.min ?: 0f); else -> Mp.Int((d.min ?: 0f).toLong()) } } +
            (210..214).associate { off(it) }
        var shown by mutableStateOf(blank(1).copy(settings = settings, end = HxViewModel.OUT, output = listOf(Mp.F32(0.5f), Mp.F32(0f)), blocks = sample.blocks))
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        fun ask() {
            compose.onNodeWithText(text(R.string.fs_none_short)).performClick()
            val knob = vm.catalog[OUTPUT_MODEL]!!.knobs.first().name
            compose.onAllNodes(hasText(knob)).let { all -> all[all.fetchSemanticsNodes().lastIndex] }.performClick()
            compose.onNodeWithContentDescription(text(R.string.held_tag, 1)).performScrollTo().performClick()
            compose.onNodeWithText(text(R.string.ok)).performClick()
            compose.onNodeWithText(text(R.string.hold_confirm_title)).assertExists()
        }
        ask()
        shown = shown.copy(preset = 2); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.hold_confirm_title)).assertDoesNotExist()
    }

    @Test fun `a block under the finger is let go when the unit goes to another preset`() {
        connect(); vm.selectPreset(7); done()
        compose.setContent { MaterialTheme(darkColorScheme()) { Box(Modifier.size(400.dp).testTag("block").let { m ->
            val s by vm.state.collectAsState(); val carry = remember(s.preset) { Carry() }
            m.carries(sample.blocks.first().cell, carry, { 18 }, { _, _ -> dropped++ }) }) } }
        fun drag(meanwhile: () -> Unit) {
            compose.onNodeWithTag("block").performTouchInput { down(center); advanceEventTime(1000); moveBy(androidx.compose.ui.geometry.Offset(30f, 0f)) }
            compose.waitForIdle(); meanwhile(); compose.waitForIdle()
            compose.onNodeWithTag("block").performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(30f, 0f)); up() }; compose.waitForIdle()
        }
        drag { }; assertEquals("on the same preset it is put down", 1, dropped)
        drag { unitGoesTo(20); until("there") { st.preset == 20 } }
        assertEquals("and not on another", 1, dropped)
    }
    private var dropped = 0

    // --- a save the unit refuses on the way to another preset

    @Test fun `a refused save on the way to another preset leaves the unit there, says so, and the screen is usable`() {
        connect(); vm.selectPreset(7); done()
        vm.setSnapshotColour(0, 3); until("edited") { st.modified }
        unit.refuse[FakeUnit.EDITOR to 0x47] = 2L to -3L
        vm.changePreset(30); until("asked") { st.pendingPreset == 30 }; vm.answerPending(true)
        until("said") { st.message.isNotEmpty() && st.target < 0 }; done()
        assertEquals(7, unit.current); assertEquals(7, st.preset); assertTrue("still to be saved", st.modified); assertTrue(unit.saves.isEmpty())
        unit.refuse.clear(); vm.clearMessage()
        vm.changePreset(30); until("asked again") { st.pendingPreset == 30 }; vm.answerPending(true)
        until("saved and left") { st.preset == 30 && st.target < 0 }
        assertEquals(1, unit.saves.size)
    }

    @Test fun `a reading refused before a change of preset does not leave the screen waiting for it`() {
        vm.stepPauseMs = 60_000; connect(); vm.selectPreset(7); done()
        val cell = sample.blocks.first { it.values.firstOrNull() is Mp.F32 }.cell
        vm.setValue(cell, 0, Mp.F32(0.3f)); done()          // a step is still to be read
        unit.refuse[FakeUnit.EDITOR to 0x16] = 2L to -3L
        vm.selectPreset(30)
        until("said") { st.message.isNotEmpty() }; unit.refuse.clear()
        until("usable") { st.target < 0 }; done()
        assertEquals(Link.Connected, st.link)
    }

    // --- Android ended the app behind the file picker

    /** Something asked for in a first life of the app, on the unit; what Android kept of it. */
    private fun asked(what: (HxViewModel) -> Unit): SavedStateHandle {
        val saved = SavedStateHandle()
        val first = made(saved); unit.again()
        first.connectTo { unit }; until("connected", of = first) { first.state.value.link == Link.Connected }
        what(first); first.lend(); unit.again()
        return SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })
    }
    private fun late(saved: SavedStateHandle, work: (HxViewModel) -> Unit) { val it = made(saved); try { it.connectTo { Thread.sleep(300); unit }; work(it) } finally { it.lend() } }

    @Test fun `an export whose place comes back after Android ended the app is made once the unit is there`() {
        val uri = Uri.parse("content://test/out.hxp"); val out = into(uri)
        late(asked { it.exportPreset(7) }) { vm2 ->
            vm2.exportTo(uri)
            until("made", of = vm2) { vm2.state.value.notice == text(R.string.export_done, 7) }
            assertArrayEquals(unit.stored[7], out.toByteArray())
        }
        val list = Uri.parse("content://test/list.hls"); val text = into(list); from(list, ByteArray(0))
        late(asked { it.exportSetlist() }) { vm2 -> vm2.exportTo(list); until("the setlist", 60000, vm2) { vm2.state.value.notice.isNotEmpty() }; assertTrue(vm2.state.value.notice, text.size() > 0) }
    }

    @Test fun `a backup and a file to open wait for the unit too`() {
        val uri = Uri.parse("content://test/all.zip"); val out = into(uri)
        late(SavedStateHandle()) { vm2 -> vm2.backup(uri); until("made", 60000, vm2) { vm2.state.value.backupResult.isNotEmpty() }; assertTrue(vm2.state.value.backupResult.startsWith("ok")); assertTrue(out.size() > 0) }
        unit.again()
        val file = Uri.parse("content://test/in.hxp"); from(file, unit.stored[7]!!)
        late(SavedStateHandle()) { vm2 -> vm2.importPreset(file); until("there", of = vm2) { vm2.state.value.notice == text(R.string.import_done) }; assertEquals(sample.blocks.size, unit.buffer.blocks.size) }
    }

    @Test fun `a file nobody can fill is said and not left behind empty, and one that had something stays`() {
        Robolectric.buildContentProvider(br.app.hxpad.platform.Documents::class.java).create("docs.test")
        fun gone(name: String, held: ByteArray, work: (Uri) -> Unit): Boolean {
            br.app.hxpad.platform.Documents.asked.clear(); vm.clearNotice()
            val uri = Uri.parse("content://docs.test/document/$name"); from(uri, held); into(uri)
            work(uri); until("told $name") { st.notice.startsWith("!") }; Thread.sleep(500)      // the file goes on a thread of its own
            return br.app.hxpad.platform.Documents.asked.any { "delete" in it }
        }
        assertTrue("the choice is not known any more", gone("a", ByteArray(0)) { vm.exportTo(it) })
        assertEquals(text(R.string.export_again), st.notice)
        assertTrue("no unit", gone("b", ByteArray(0)) { vm.exportPreset(7); vm.exportTo(it) })
        assertTrue("no unit for a backup", gone("c", ByteArray(0)) { vm.backup(it) })
        assertFalse("it was the user's", gone("d", "mine".toByteArray()) { vm.backup(it) })
    }

    @Test fun `an export asked in the demonstration is not made from a unit`() {
        val saved = SavedStateHandle(); val first = made(saved)
        first.connectDemo(); until("the demonstration", of = first) { first.state.value.link == Link.Connected }
        first.exportPreset(7); first.lend()
        val uri = Uri.parse("content://test/demo.hxp"); val out = into(uri)
        late(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })) { vm2 -> vm2.exportTo(uri); until("told", of = vm2) { vm2.state.value.notice == text(R.string.export_again) }; assertEquals(0, out.size()) }
    }

    @Test fun `the bridge that was in use is found again, and its code is not among what Android keeps`() {
        val code = PairingCode.random()
        val server = BridgeServer(code, { unit.again(); unit }, { })
        val saved = SavedStateHandle()
        val first = made(saved)
        try {
            val b = Bridges.Bridge("made up", "127.0.0.1", server.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text)
            first.connectBridge(b); until("connected", of = first) { first.state.value.link == Link.Connected }
            first.lend()
            val kept = saved.keys().associateWith { saved.get<Any>(it) }
            assertFalse("$kept", code.text in kept.toString())
            val second = made(SavedStateHandle(kept))
            try { until("back through the bridge", of = second) { second.state.value.link == Link.Connected && second.bridge == b } } finally { second.lend() }
            // one the user left, or forgot, is not looked for
            first.takeBack(); until("again", of = first) { if (first.state.value.link == Link.Failed) first.retry(); first.state.value.link == Link.Connected }
            first.leaveBridge()
            val third = made(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
            try { assertEquals(null, third.bridge); assertEquals(Link.NoUnit, third.state.value.link) } finally { third.lend() }
        } finally { first.lend(); server.close() }
    }

    // --- a bridge's code read while the app is at something small

    @Test fun `a bridge's link is followed while the settings are read, and after an install that stopped`() {
        val code = PairingCode.random()
        val there = FakeUnit().also { stock(it); it.globals[14] = Mp.Int(2) }
        val server = BridgeServer(code, { there.again(); there }, { })
        try {
            val b = Bridges.Bridge("made up", "127.0.0.1", server.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text)
            unit.globals[14] = Mp.Int(1); connect(); done()
            unit.slow[FakeUnit.EDITOR to 0x18] = 60
            vm.loadSettings(); until("being read") { st.settings.isNotEmpty() }
            assertTrue(st.settingsLoading)
            assertTrue(vm.connectOffered(b))
            until("connected through the bridge", 5000) { st.link == Link.Connected && vm.bridge == b }
            assertEquals("nothing of the unit before", emptyMap<Int, Mp>(), st.settings)
            vm.lend()          // as an install does, which then stopped: the unit is nobody's
            assertTrue(vm.connectOffered(b))
            until("connected again") { if (st.link == Link.Failed) vm.connectOffered(b)      // the bridge may not have let the last session go yet
                st.link == Link.Connected && vm.bridge == b }
            vm.lend()
        } finally { server.close() }
    }

    // --- the levels while a reading is owed

    @Test fun `the levels and the volume go on while a reading is owed, and the unit is not asked where it is again and again`() {
        unit.hxtra(); unit.globals[157] = Mp.F32(0.5f); unit.globals[156] = Mp.Int(1)
        connect(); done()
        val end = System.currentTimeMillis() + 4500        // into the wait of four seconds, after those of a half, one and two (Calm)
        while (System.currentTimeMillis() < end) { unit.tell(); Thread.sleep(100) }      // it says something over and over, and nothing changed
        unit.globals[157] = Mp.F32(0.8f)
        Thread.sleep(300)
        val levels = count(0x36); val where = count(0x17)
        Thread.sleep(1500)
        assertTrue("the levels: ${count(0x36) - levels}", count(0x36) - levels >= 3)
        assertEquals(0.8f, st.volume)
        assertTrue("where it is: ${count(0x17) - where}", count(0x17) - where <= 2)
        unitGoesTo(20); until("another preset is seen at once", 1000) { st.preset == 20 }
    }

    // --- the snapshots' bar, the lists of one choice, the list of a slot opened again

    private fun nine(n: Int) = UiState(link = Link.Connected, preset = 7, name = "Sample", snapshots = sample.snapshots, snapshot = n, secondBank = List(3) { "" }, thirdBank = List(3) { "" })

    @Test @Config(qualifiers = "w411dp-h891dp-mdpi") @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `snapshots that do not fit a phone are dragged, and the one that plays is whole in sight`() {
        var shown by mutableStateOf(nine(8))
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        fun node(n: Int) = compose.onNode(hasContentDescription(text(R.string.snapshot_n, n)) and hasClickAction())
        fun left(n: Int) = node(n).fetchSemanticsNode().positionInRoot.x
        fun whole(n: Int) { compose.waitForIdle(); val at = left(n); val wide = node(n).fetchSemanticsNode().size.width; assertTrue("$n at $at, $wide wide", at >= 0f && at + wide <= 411f) }
        whole(9)
        for (n in listOf(1, 8, 3, 9, 2, 7)) { shown = shown.copy(snapshot = n - 1); whole(n) }
        // one already in sight moves nothing
        val was = left(7); shown = shown.copy(snapshot = 5); compose.waitForIdle(); assertEquals(was, left(7), 1f)
        // dragged by hand it stays, until another plays
        node(6).performTouchInput { swipeRight(startX = left, endX = left + 200f) }
        compose.waitForIdle(); val left = left(6); assertTrue("dragged: $left", left(7) > was + 20f)
        shown = shown.copy(modified = true, name = "Edited"); compose.waitForIdle(); assertEquals(left, left(6), 1f)
        shown = shown.copy(snapshot = 8); whole(9)
    }

    /** A name is measured as it is written: what stops fitting is dragged, what fits again rests, and the one that plays is whole whatever it is called. */
    @Test @Config(qualifiers = "w411dp-h891dp-mdpi") @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `a renamed snapshot is still whole in sight`() {
        val three = nine(2).copy(secondBank = null, thirdBank = null)
        var shown by mutableStateOf(three)
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        fun chip(name: String) = compose.onNode(hasText(name) and hasClickAction()).fetchSemanticsNode().let { it.positionInRoot.x to it.positionInRoot.x + it.size.width }
        fun whole(name: String) { compose.waitForIdle(); val (from, to) = chip(name); assertTrue("$name from $from to $to", from >= 0f && to <= 411f) }
        fun named(vararg names: String) { shown = three.copy(snapshots = names.map { Preset.Snapshot(it, true) }) }
        named("Base", "Solo", "Final"); for (n in listOf("Base", "Solo", "Final")) whole(n)
        named("WWWWWWWWWWWWWWWW", "MMMMMMMMMMMMMMMM", "WMWMWMWMWMWMWMWM"); whole("WMWMWMWMWMWMWMWM")
        named("Base", "Solo", "Final"); for (n in listOf("Base", "Solo", "Final")) whole(n)
        // nine of them, the one that plays renamed at the edge
        shown = nine(6); compose.waitForIdle()
        for (name in listOf("Refrao final alto", "MMMMMMMMMMMMMMMM", "Solo")) { shown = nine(6).copy(thirdBank = listOf(name, "", "")); whole(name) }
    }

    /** The Chuwi standing up is 600 dp wide: 8 and 9 were out of sight there (30/12/2026). */
    @Test @Config(qualifiers = "w600dp-h912dp-mdpi") @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) fun `the snapshots are written shorter before any of them is out of sight`() {
        var shown by mutableStateOf(nine(0).copy(thirdBank = null))
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithText(text(R.string.snapshot_short, 6)).assertIsDisplayed()
        shown = nine(0); compose.waitForIdle()
        val right = compose.onRoot().fetchSemanticsNode().boundsInRoot.right
        for (n in 1..9) compose.onNodeWithContentDescription(text(R.string.snapshot_n, n)).fetchSemanticsNode().let { assertTrue("$n is whole", it.boundsInRoot.right <= right && it.boundsInRoot.width > 40f) }
        compose.onNodeWithText(text(R.string.snapshot_short, 9)).assertDoesNotExist()
        // one with a name keeps it
        shown = nine(0).copy(thirdBank = listOf("Solo", "", "")); compose.waitForIdle()
        compose.onNodeWithText("Solo").assertIsDisplayed()
    }

    @Test fun `three more snapshots are offered at the end of the line, and asked about before they are made`() {
        var shown by mutableStateOf(nine(0).copy(secondBank = null, thirdBank = null))
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        val what = text(R.string.snapshots_make, 4, 6)
        compose.onNodeWithContentDescription(what).assertDoesNotExist()
        shown = shown.copy(snapsToMake = 3); compose.waitForIdle()
        compose.onNodeWithContentDescription(what).performClick()
        compose.onNodeWithText(text(R.string.snapshots_make_text, 4, 6)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.cancel)).performClick()
        compose.onNodeWithText(text(R.string.snapshots_make_text, 4, 6)).assertDoesNotExist()
    }

    @Test fun `a list of one choice tells which one it is`() {
        val more = br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.HXTRA, setOf(br.app.hxpad.core.Firmware.MORE_BLOCKS))
        vm.use(more)
        val one = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        val split = Preset.Routing(257, listOf(Mp.F32(0.5f), Mp.Bool(false)))
        var shown by mutableStateOf(UiState(link = Link.Connected, runs = more, preset = 7, end = HxViewModel.OUT, output = listOf(Mp.F32(0f), Mp.F32(0f)), input = List(3) { Mp.F32(0f) }, inputSource = 1, split = split, merge = Preset.Routing(151, emptyList())))
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithText(text(R.string.rows_now, text(R.string.rows_parallel).replaceFirstChar { it.lowercase() })).performClick()
        compose.onNode(one and hasText(text(R.string.rows_parallel))).assertIsSelected()
        compose.onNode(one and hasText(text(R.string.rows_serial))).assertIsNotSelected()
        compose.onNodeWithText(text(R.string.cancel)).performClick()
        shown = shown.copy(end = HxViewModel.IN); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.input_from, Preset.INPUTS[1]!!)).performClick()
        compose.onNode(one and hasText(Preset.INPUTS[1]!!)).assertIsSelected()
        compose.onNodeWithText(text(R.string.cancel)).performClick()
        shown = shown.copy(end = HxViewModel.SPLIT); compose.waitForIdle()
        compose.onNodeWithText(text(R.string.split_mode)).performClick()
        compose.onNode(one and hasText(vm.catalog[257]!!.name)).assertIsSelected()
        compose.onNode(one and hasText(vm.catalog[256]!!.name)).assertIsNotSelected()
    }

    @Test fun `a slot's list opened again for a file knows who is signed in to TONE3000`() {
        app.getSharedPreferences("tone3000", 0).edit().putString("access", "a").putString("refresh", "b").commit()
        vm.tone3000 = Tone3000(app, "http://127.0.0.1:1")
        var shown by mutableStateOf(UiState(link = Link.Connected, preset = 7, blocks = sample.blocks, pickAgain = PickAgain(sample.blocks.first().cell, 0, "ir", false)))
        compose.setContent { MaterialTheme(darkColorScheme()) { Editor(shown, vm, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}) } }
        shown = shown.copy(pickAgain = null); compose.waitForIdle()
        assertTrue(st.toneSigned)
    }
}
