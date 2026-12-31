package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.readsOnce
import br.app.hxpad.platform.testApp
import br.app.hxpad.platform.writes
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** What the unit did not tell is never taken for "nothing there", and a preset is never saved where another was meant to go: from the screens' side. */
@RunWith(SystemRunner::class)
class DataSafetyTest {
    private val app: Application = testApp()
    private val unit = FakeUnit()
    private val vm = HxViewModel(app).quick()
    private val st get() = vm.state.value
    private val sample = FakeUnit.sample()
    private val other = sample.withoutBlock(sample.blocks.first().cell)
    private val list = FakeUnit.LIBRARIAN to 0x0d

    init {
        for ((_, shelf) in vm.catalog.browser) for ((id, m) in shelf) unit.models[id] = m.knobs.map { k ->
            when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        File(app.filesDir, "replaced").deleteRecursively()
    }
    @After fun end() { vm.lend(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\", error \"${st.error}\")"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit }; until("connected") { st.link == Link.Connected } }
    private fun done() { val mark = "done-${System.nanoTime()}".take(16); val at = unit.names.lastIndex; vm.renamePresetAt(at, mark); until("the jobs before $mark") { st.names.getOrNull(at) == mark } }
    private fun ir(n: Int) = ByteArray(8192) { i -> if (i % 4 == 3) 0x3c else if (i % 4 == 2) n.toByte() else 0 }
    private fun sent() = unit.commands(FakeUnit.LIBRARIAN).count { it == 0x09 }
    private fun wav() = br.app.hxpad.core.Wav.file(ir(1))

    // --- an IR list that does not come

    @Test fun `no IR goes into a slot while the unit has not said which are taken, one file or several`() {
        unit.irs[0] = "Mine" to ir(5)
        connect()
        val (id, m) = vm.catalog.browser.flatMap { it.second }.first { (_, m) -> m.knobs.any { it.display == "dynamicList" } }
        val index = m.knobs.indexOfFirst { it.display == "dynamicList" }
        vm.setModel(1, id); done()
        val uris = listOf("a.wav", "b.wav").map { Uri.parse("content://test/$it") }
        unit.unended[list] = Int.MAX_VALUE
        app.readsOnce(uris[0], wav().inputStream())
        vm.importInto(1, index, "ir"); vm.importPicked(uris[0])
        until("told") { st.message.isNotEmpty() && st.importing.isEmpty() }
        assertEquals(app.getString(R.string.why_not_ended), st.message); assertEquals(0, sent())
        for (u in uris) app.readsOnce(u, wav().inputStream())
        vm.importInto(1, index, "ir"); vm.importPicked(uris)
        until("told of both") { st.notice.isNotEmpty() && st.importing.isEmpty() }
        assertTrue(st.notice, "a.wav" in st.notice && "b.wav" in st.notice); assertEquals(0, sent())
        assertArrayEquals(ir(5), unit.irs[0]!!.second)
        done(); assertEquals("the session goes on", Link.Connected, st.link)
    }

    @Test fun `an IR is not copied, moved or removed then, and the list on the screen stays`() {
        unit.irs[0] = "One" to ir(1); unit.irs[1] = "Two" to ir(2)
        connect(); vm.loadIrs(); until("listed") { st.irs.size == 2 }
        unit.unended[list] = Int.MAX_VALUE
        vm.copyIr(0, 1, move = true); until("told") { st.notice.isNotEmpty() }
        vm.deleteIr(0); until("told of the other") { st.message.isNotEmpty() }
        done()
        assertEquals(0, sent()); assertEquals(listOf("One", "Two"), unit.irs.values.map { it.first })
        assertEquals(2, st.irs.size); assertEquals(Link.Connected, st.link)
    }

    // --- a backup

    private fun backUp(): ByteArray {
        val uri = Uri.parse("content://test/backup.zip"); val out = ByteArrayOutputStream(); app.writes(uri, out)
        vm.clearBackupResult(); vm.backup(uri); until("backed up", 60000) { st.backupResult.isNotEmpty() && st.backup == null }
        return out.toByteArray()
    }
    private fun entry(zip: ByteArray, name: String): String? = ZipInputStream(zip.inputStream()).use { z -> generateSequence { z.nextEntry }.firstOrNull { it.name == name }?.let { String(z.readBytes()) } }

    @Test fun `a backup without the IR list is no backup`() {
        unit.irs[0] = "One" to ir(1); connect()
        unit.unended[list] = Int.MAX_VALUE
        backUp()
        assertFalse(st.backupResult, st.backupResult.startsWith("ok")); assertEquals(Link.Connected, st.link)
    }

    @Test fun `one preset that cannot be read does not take the others with it, is named and never taken for an empty one`() {
        unit.store(5, "Five", sample); unit.store(6, "Six", other); unit.unreadable += 5
        unit.irs[2] = "Shy" to ir(1); unit.refuse[FakeUnit.LIBRARIAN to 0x0b] = 3L to 7L
        connect()
        val zip = backUp()
        assertEquals("ok presets\npreset 005 Five\nIR 003 Shy", st.backupResult)
        val at = JSONArray(entry(zip, "presets.json")!!).getJSONObject(5)
        assertFalse("never empty", at.getBoolean("empty")); assertTrue(at.getBoolean("unread"))
        val opened = Backup.open(zip).presets.map { it.slot }
        assertTrue(5 !in opened && 6 in opened)
        // put back, what is at 5 by then is not touched, and that it was not in the backup is told
        unit.unreadable.clear(); unit.refuse.clear(); unit.store(5, "Since", other); unit.store(6, "Changed", sample); vm.clearBackupResult()
        val uri = Uri.parse("content://test/in.zip"); app.readsOnce(uri, zip.inputStream())
        vm.importPreset(uri); until("listed") { st.restore.isNotEmpty() }
        vm.restoreAll(); until("restored", 60000) { st.notice.isNotEmpty() && !st.restoring }
        assertEquals("Since", unit.names[5]); assertArrayEquals(other.encode(), unit.stored[5]); assertEquals("Six", unit.names[6])
        assertTrue(st.notice, "005 Five" in st.notice)
    }

    @Test fun `one whose document does not come is missed the same way`() {
        unit.store(0, "First", sample); connect()
        unit.unended[FakeUnit.LIBRARIAN to 0x04] = 1
        val zip = backUp()
        assertEquals("ok presets\npreset 000 First", st.backupResult)
        assertTrue(JSONArray(entry(zip, "presets.json")!!).getJSONObject(0).let { !it.getBoolean("empty") && it.getBoolean("unread") })
    }

    // --- a footswitch in the middle

    @Test fun `a foot in the middle of a paste or an erase writes nothing over any position`() {
        unit.store(3, "Three", sample); unit.store(4, "Four", other); unit.store(5, "Five", other)
        val was = unit.stored.map { it?.toList() }
        connect()
        fun footAt(command: Int) { unit.after = { s, c -> if (s == FakeUnit.LIBRARIAN && c == command && unit.current == 3) { unit.after = null; unit.foot(5) } } }
        // the paste has loaded 3, and looks at what 4 holds
        footAt(0x04); vm.copyPreset(3); vm.pastePreset(4); until("told") { st.message.isNotEmpty() }
        assertEquals(app.getString(R.string.why_left), st.message)
        done(); assertTrue(unit.saves.isEmpty()); assertEquals(was, unit.stored.map { it?.toList() })
        assertEquals(5, st.preset); assertEquals(Link.Connected, st.link)
        // the erase has put an empty preset in the edit buffer, and is about to save it
        vm.clearMessage(); unit.after = { s, c -> if (s == FakeUnit.EDITOR && c == 0x15) { unit.after = null; unit.foot(5) } }
        vm.erasePreset(3); until("told again") { st.message.isNotEmpty() }
        assertEquals(app.getString(R.string.why_left), st.message)
        done(); assertTrue(unit.saves.isEmpty()); assertEquals(was, unit.stored.map { it?.toList() })
    }

    @Test fun `a foot in the middle of a save of the open preset saves nothing and says so`() {
        unit.store(0, "Zero", sample); unit.store(5, "Five", other); unit.foot(0)
        connect(); vm.remove(st.blocks.first().cell); until("edited") { st.modified }; done()
        unit.after = { s, c -> if (s == FakeUnit.LIBRARIAN && c == 0x04) { unit.after = null; unit.foot(5) } }
        vm.save(0, "Zero"); until("told") { st.notice.isNotEmpty() }; done()
        assertEquals(app.getString(R.string.preset_changed), st.notice)
        assertArrayEquals(sample.encode(), unit.stored[0]); assertTrue(unit.saves.isEmpty())
    }
}
