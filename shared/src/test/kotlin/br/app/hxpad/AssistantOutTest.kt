package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Preset
import br.app.hxpad.core.secondBank
import br.app.hxpad.core.thirdBank
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.io.File
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Files in and out by an assistant (AssistantOut.kt), over the tools themselves, with the made-up unit and a person who answers. */
@RunWith(SystemRunner::class)
class AssistantOutTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 300 }
    private val st get() = vm.state.value
    private val unit: FakeUnit by lazy {
        Demo.unit(vm.catalog, vm.settingDefs).also {
            it.store(3, "Stored Three", FakeUnit.sample())
            it.irs[4] = "My Cab" to ByteArray(8192) { n -> (n % 7).toByte() }
        }
    }
    private var askMs = 20_000L
    private val assistant: Assistant by lazy {
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { made }, by, 10_000, askMs = askMs, who = id) }, listOf(0))
        // no folder of these tests is in it: on Windows the temporary folder is inside the person's own, and would be told as ~
        made.home = File("nobody").absoluteFile
        made.set(true)
        made
    }
    private val dir = java.nio.file.Files.createTempDirectory("hx-out").toFile().canonicalFile

    private val downloads = java.nio.file.Files.createTempDirectory("hx-downloads").toFile().canonicalFile
    private val real = AssistantOut.downloads

    init {
        AssistantOut.downloads = { downloads }
        app.kept("assistant").edit().clear().commit()
        File(app.filesDir, "replaced").deleteRecursively()
    }

    @After fun end() {
        assistant.close(); vm.lend(); dir.deleteRecursively(); downloads.deleteRecursively(); AssistantOut.downloads = real
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (${st.message} ${st.notice} ${assistant.asked})"); Thread.sleep(10) }
    }
    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() && st.names.size > 3 } }
    private fun ok(tool: String, vararg args: Pair<String, Any>): JSONObject = AssistantTools(vm, { assistant }, "Claude", 10_000, askMs = askMs).through(tool, JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } })
    private fun refused(tool: String, vararg args: Pair<String, Any>): String = try { fail("$tool was not refused: ${ok(tool, *args)}"); "" } catch (e: Refused) { e.message.orEmpty() }
    private inline fun <reified A : Ask> person(yes: Boolean = true, crossinline before: (A) -> Unit = {}): () -> A {
        var seen: A? = null
        val t = thread {
            val end = System.currentTimeMillis() + 20_000
            while (assistant.asked !is A && System.currentTimeMillis() < end) Thread.sleep(5)
            (assistant.asked as? A)?.let { seen = it; before(it); assistant.reply(vm, it, yes) }
        }
        return { t.join(); checkNotNull(seen) { "nothing was asked" } }
    }
    private fun made(at: File = dir) = at.listFiles().orEmpty().map { it.name }.sorted()
    private fun export(what: String, vararg more: Pair<String, Any>): JSONObject = ok("export_file", "what" to what, "folder" to dir.path, *more).also { assertNull(assistant.asked) }
    private fun given(vararg more: Pair<String, Any>) = arrayOf<Pair<String, Any>>("what" to "preset", "number" to 3, *more)
    private fun presetFile(name: String = "007 A Tone.hxp", preset: Preset = FakeUnit.sample()) = File(dir, name).also { it.writeBytes(preset.encode()) }
    private fun same(a: Preset, b: Preset) {
        assertEquals(a.blocks, b.blocks); assertEquals(a.controllers, b.controllers); assertEquals(a.snapshots, b.snapshots)
        assertArrayEquals(a.secondBank, b.secondBank); assertArrayEquals(a.thirdBank, b.thirdBank)
    }

    @Test fun `a preset, the setlist, an IR and a backup are each written to a new file, with no question`() {
        connect()
        val o = export("preset", "number" to 3)
        assertEquals(File(dir, "003 Stored Three.hxp").path, o.getString("file"))
        assertArrayEquals(unit.stored[3], File(o.getString("file")).readBytes())
        export("preset", "number" to 3, "format" to "hlx", "name" to "for edit")
        export("setlist")
        export("ir", "number" to 5)
        export("backup", "name" to "all")
        assertEquals(listOf("003 Stored Three.hxp", "HXpad.hls", "My Cab.wav", "all.zip", "for edit.hlx"), made())
        assertEquals(unit.stored.count { it != null }, Backup.open(File(dir, "all.zip").readBytes()).presets.size)
    }

    @Test fun `with no folder it goes to Downloads, numbered rather than written over`() {
        connect()
        File(downloads, "003 Stored Three.hxp").writeText("mine")
        val o = ok("export_file", *given())
        assertEquals(File(downloads, "003 Stored Three (2).hxp").path, o.getString("file"))
        assertEquals("mine", File(downloads, "003 Stored Three.hxp").readText())
        assertNull(assistant.asked)
    }

    @Test fun `a file that is there is never written over`() {
        connect()
        val there = File(dir, "mine.hxp").also { it.writeText("mine") }
        val said = refused("export_file", *given("name" to "mine", "folder" to dir.path))
        assertTrue(said, "no file is overwritten" in said)
        // nor through a link that leads nowhere yet
        java.nio.file.Files.createSymbolicLink(File(dir, "way.hxp").toPath(), File(downloads, "far.hxp").toPath())
        assertTrue("overwritten" in refused("export_file", *given("name" to "way", "folder" to dir.path)))
        assertEquals("mine", there.readText()); assertEquals(emptyList<String>(), made(downloads))
    }

    @Test fun `what cannot be exported is said, and no file is made`() {
        connect()
        for ((args, word) in listOf(arrayOf<Pair<String, Any>>("what" to "preset") to "missing", arrayOf<Pair<String, Any>>("what" to "ir", "number" to 9) to "empty",
            given("format" to "hls") to "hxp or hlx", given("name" to "../up") to "letters", arrayOf<Pair<String, Any>>("what" to "preset", "number" to 500) to "numbered",
            given("folder" to "relative") to "whole path", given("folder" to "${dir.path}/none") to "nothing there"))
            refused("export_file", *args).let { assertTrue("$word in $it", word in it) }
        assertEquals(emptyList<String>(), made()); assertEquals(emptyList<String>(), made(downloads))
    }

    @Test fun `a preset file goes into the open preset, one step of undo, with no question`() {
        connect()
        val file = presetFile(preset = FakeUnit.sample())
        vm.remove(st.blocks.first().cell); until("a block is gone") { unit.buffer.blocks.size < FakeUnit.sample().blocks.size }
        val before = unit.buffer
        val o = ok("import_preset", "preset" to 0, "path" to file.path)
        assertTrue(o.toString(), o.getBoolean("can_undo"))
        same(FakeUnit.sample(), unit.buffer)
        assertNull(assistant.asked)
        ok("undo", "preset" to 0)
        same(before, unit.buffer)
    }

    @Test fun `what is no preset file is refused`() {
        connect()
        val junk = File(dir, "junk.hxp").also { it.writeText("PK not a preset") }
        assertTrue("not a preset" in refused("import_preset", "preset" to 0, "path" to junk.path))
        assertTrue("not a preset file" in refused("import_preset", "preset" to 0, "path" to File(dir, "a.wav").path))
        val hlx = File(dir, "x.hlx").also { it.writeText("{}") }
        assertTrue("not a preset" in refused("import_preset", "preset" to 0, "path" to hlx.path))
        val link = File(dir, "link.hxp").also { java.nio.file.Files.createSymbolicLink(it.toPath(), presetFile().toPath()) }
        assertTrue("is a link" in refused("import_preset", "preset" to 0, "path" to link.path))
    }

    @Test fun `into a position, what was there is shown, asked, copied and then replaced`() {
        connect()
        val file = presetFile(preset = FakeUnit.sample())
        unit.store(3, "Old One", FakeUnit.sample().let { it.withoutBlock(it.blocks.first().cell) })
        val was = unit.stored[3]!!.copyOf()
        val asked = person<Ask.Plan>()
        val o = ok("import_preset", "preset" to 0, "path" to file.path, "slot" to 3)
        val q = asked()
        assertTrue(q.loses.toString(), q.loses.any { "Old One" in it })
        assertEquals("A Tone", unit.names[3]); same(FakeUnit.sample(), Preset.decode(unit.stored[3]!!))
        assertEquals(3, o.getInt("open_preset"))
        assertArrayEquals(was, File(app.filesDir, "replaced/" + o.getJSONObject("replaced").getString("copy")).readBytes())
    }

    @Test fun `the open preset's edits, dropped by an import into a position, are in the question and kept`() {
        connect()
        vm.remove(st.blocks.first().cell); until("edited") { st.modified && !st.busy }
        val edits = unit.buffer
        val asked = person<Ask.Plan>()
        val o = ok("import_preset", "preset" to 0, "path" to presetFile().path, "slot" to 9)
        val q = asked()
        assertTrue(q.loses.toString(), q.loses.single().contains("unsaved")); assertTrue(q.copy)
        same(edits, Preset.decode(File(app.filesDir, "replaced/" + o.getString("edits_kept")).readBytes()))
    }

    @Test fun `edits made while the question waits are not written over`() {
        connect()
        val was = unit.stored[3]!!.copyOf()
        val asked = person<Ask.Plan> { vm.remove(st.blocks.first().cell); until("edited") { st.modified && !st.busy } }
        refused("import_preset", "preset" to 0, "path" to presetFile().path, "slot" to 3)
        assertEquals("nothing was lost when it was asked but the position", 1, asked().loses.size)
        assertArrayEquals(was, unit.stored[3]); assertTrue(st.modified)
        assertEquals(FakeUnit.sample().blocks.size - 1, unit.buffer.blocks.size)
    }

    @Test fun `edits that a file has no place for are not dropped`() {
        unit.moreSnapshots = true; unit.secondBank = true
        connect()
        vm.remove(st.blocks.first().cell); until("edited") { st.modified && !st.busy }
        val was = unit.stored[3]!!.copyOf()
        val said = refused("import_preset", "preset" to 0, "path" to presetFile().path, "slot" to 3)
        assertTrue(said, "snapshots after the third" in said)
        assertArrayEquals(was, unit.stored[3]); assertNull(assistant.asked)
    }

    @Test fun `nor by a file going into the open preset`() {
        unit.moreSnapshots = true; unit.secondBank = true
        connect()
        vm.remove(st.blocks.first().cell); until("edited") { st.modified && !st.busy }
        val was = unit.buffer
        val said = refused("import_preset", "preset" to 0, "path" to presetFile().path)
        assertTrue(said, "snapshots after the third" in said)
        same(was, unit.buffer); assertTrue(st.modified); assertNull(assistant.asked)
        assertEquals(emptyList<String>(), File(app.filesDir, "replaced").list().orEmpty().toList())
    }

    @Test fun `a write that the unit does not take tells where the copy is`() {
        connect()
        unit.store(3, "Stored Three", FakeUnit.sample().let { it.withoutBlock(it.blocks.first().cell) })
        // the cable goes as soon as the copy is there
        unit.after = { _, _ -> if (File(app.filesDir, "replaced").list().orEmpty().isNotEmpty()) unit.pulled = true }
        val asked = person<Ask.Plan>()
        val said = refused("import_preset", "preset" to 0, "path" to presetFile().path, "slot" to 3); asked()
        unit.after = null; unit.pulled = false
        assertTrue(said, "kept by HXpad as \"preset-003-Stored Three.hxp\"" in said)
    }

    @Test fun `the person's own folder is told as ~, and taken so`() {
        connect()
        assistant.home = dir
        assertEquals("~${File.separator}003 Stored Three.hxp", export("preset", "number" to 3).getString("file"))
    }

    @Test fun `into an empty position nothing is lost and nothing copied`() {
        connect()
        val asked = person<Ask.Plan>()
        val o = ok("import_preset", "preset" to 0, "path" to presetFile().path, "slot" to 9, "name" to "Novo")
        assertEquals(emptyList<String>(), asked().loses)
        assertEquals("Novo", unit.names[9]); assertTrue(!o.has("replaced"))
    }

    @Test fun `a no, no answer, or a position changed meanwhile, and nothing is stored`() {
        connect()
        val file = presetFile()
        val was = unit.stored[3]!!.copyOf()
        var asked = person<Ask.Plan>(false)
        assertTrue("did not say yes" in refused("import_preset", "preset" to 0, "path" to file.path, "slot" to 3)); asked()
        askMs = 300
        assertTrue("did not answer" in refused("import_preset", "preset" to 0, "path" to file.path, "slot" to 3, "name" to "b"))
        askMs = 20_000
        assertArrayEquals(was, unit.stored[3]); assertEquals("Stored Three", unit.names[3])
        asked = person<Ask.Plan> { unit.store(3, "Changed", FakeUnit.empty()) }
        val said = refused("import_preset", "preset" to 0, "path" to file.path, "slot" to 3, "name" to "c"); asked()
        assertTrue(said, "changed while" in said); assertEquals("Changed", unit.names[3])
        assertTrue(File(app.filesDir, "replaced").list().orEmpty().isEmpty())
    }

    @Test fun `an hlx is not stored straight into a position`() {
        connect()
        export("preset", "number" to 3, "format" to "hlx", "name" to "t")
        assertTrue("save_preset" in refused("import_preset", "preset" to 0, "path" to File(dir, "t.hlx").path, "slot" to 9))
        val o = ok("import_preset", "preset" to 0, "path" to File(dir, "t.hlx").path)
        // what did not come is told (here a block the made-up unit has no DSP for); the rest is there, in its order
        val came = unit.buffer.blocks.map { it.model }
        val all = FakeUnit.sample().blocks.map { it.model }
        assertEquals(all.filter { it in came }, came)
        for (model in all - came.toSet()) assertTrue(o.getString("app_says"), vm.catalog.named(model)!!.name in o.getString("app_says"))
    }
}
