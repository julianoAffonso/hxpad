package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.net.Socket
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The AI assistant's door (Assistant.kt) and what it may ask through it (AssistantTools.kt), over HTTP, with a made-up unit. */
@RunWith(SystemRunner::class)
class AssistantTest {
    private val app: Application = testApp()
    private val vm = HxViewModel(app).quick().also { it.stepPauseMs = 300 }
    private val st get() = vm.state.value
    private val unit: FakeUnit by lazy { Demo.unit(vm.catalog, vm.settingDefs) }
    private var personMs = 5000L
    private var askMs = 20_000L
    private var pairMs = 5000L
    private var quietMs = 0L
    private val assistant: Assistant by lazy {
        lateinit var made: Assistant
        made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { made }, by, personMs, askMs = askMs, who = id) }, listOf(0), pairMs, quietMs)
        made.set(true)
        made
    }
    private val port get() = assistant.state.value.port!!

    @After fun end() {
        assistant.set(false)
        vm.lend()
        assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
    }

    private fun until(what: String, ms: Long = 20000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what (message \"${st.message}\", notice \"${st.notice}\")"); Thread.sleep(10) }
    }

    private fun connect() { vm.connectTo { unit.also { it.again() } }; until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() } }

    private class Answer(val status: Int, val body: JSONObject)

    /** A request written as it goes on the wire: [headers] may leave out or forge what a real client sends. */
    private fun raw(text: String): Answer = Socket("127.0.0.1", port).use { s ->
        s.soTimeout = 60_000
        s.getOutputStream().write(text.toByteArray()); s.getOutputStream().flush()
        val all = s.getInputStream().readBytes().toString(Charsets.UTF_8)
        Answer(all.substringAfter(' ').substringBefore(' ').toInt(), JSONObject(all.substringAfter("\r\n\r\n").ifEmpty { "{}" }))
    }

    private fun request(method: String, path: String, body: String? = null, key: String? = null, host: String = "127.0.0.1:$port", extra: String = "", mine: Boolean = true): Answer {
        val head = StringBuilder("$method $path HTTP/1.1\r\nHost: $host\r\n$extra")
        if (mine) head.append("X-HXpad: 1\r\n")
        if (key != null) head.append("Authorization: Bearer $key\r\n")
        if (body != null) head.append("Content-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n")
        return raw("$head\r\n${body.orEmpty()}")
    }

    /** Answers what the app's screen asks next, and gives what it asked. */
    private fun person(yes: Boolean): () -> Ask {
        var asked: Ask? = null
        val t = thread {
            val end = System.currentTimeMillis() + 20_000
            while (assistant.asked == null && System.currentTimeMillis() < end) Thread.sleep(10)
            asked = assistant.asked
            asked?.let { assistant.reply(vm, it, yes) }
        }
        return { t.join(); checkNotNull(asked) { "nothing was asked" } }
    }

    private var key = ""

    /** A program let in: what it sends as its key. */
    private fun pair(name: String = "test"): String {
        val asked = request("POST", "/api/pair", JSONObject().put("name", name).toString())
        assertEquals(asked.body.toString(), 200, asked.status)
        val ask = assistant.state.value.asks as Ask.Pair
        assertEquals("the screen shows the code the program was told", asked.body.getString("code"), ask.code)
        assistant.answer(ask, true)
        val got = request("GET", "/api/pair?id=${asked.body.getString("id")}")
        assertEquals(200, got.status)
        key = got.body.getString("client") + "." + got.body.getString("key")
        return key
    }

    private fun call(tool: String, args: JSONObject = JSONObject()): Answer {
        Thread.sleep(100)        // under the rate the door takes
        var got = request("POST", "/api/tool/$tool", args.toString(), key)
        // followed to its end, as an assistant does
        val end = System.currentTimeMillis() + 40_000
        fun out() = got.body.optJSONObject("result")?.takeIf { got.status == 200 && it.has("job") && tool != "job_status" }
        while (out()?.optString("state") in listOf(Job.WAITING, Job.WORKING, Job.WRITING) && System.currentTimeMillis() < end) {
            Thread.sleep(100)
            got = request("POST", "/api/tool/job_status", json("job" to out()!!.getString("job")).toString(), key)
        }
        return out()?.takeIf { it.optString("state") == Job.NOT_DONE }?.let { Answer(409, json("error" to it.getString("message"))) } ?: got
    }

    private fun json(vararg pairs: Pair<String, Any>) = JSONObject().also { o -> pairs.forEach { o.put(it.first, it.second) } }
    private fun ok(tool: String, vararg args: Pair<String, Any>): JSONObject =
        call(tool, json(*args)).let { assertEquals("$tool: ${it.body}", 200, it.status); it.body.getJSONObject("result") }
    private fun refused(tool: String, vararg args: Pair<String, Any>): String =
        call(tool, json(*args)).let { assertEquals("$tool: ${it.body}", 409, it.status); it.body.getString("error") }

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
    private fun blocks(path: String = "path_a") = ok("get_preset").getJSONArray(path).objects()
    private fun models(category: String) = ok("search_models", "category" to category, "limit" to 500).getJSONArray("models").objects().map { it.getInt("model_id") }

    /** The empty preset in slot 1, open. */
    private fun empty() { ok("open_preset", "number" to 1); assertEquals(1, st.preset) }

    // ---- the door

    @Test fun `a package older than the app needs still comes in, and status tells it how to update`() {
        pair()
        fun says(version: String?, tool: String = "status") = request("POST", "/api/tool/$tool", "{}", key, extra = version?.let { "X-HXpad-Package: $it\r\n" }.orEmpty())
            .let { assertEquals("$version: ${it.body}", 200, it.status); Thread.sleep(100); it.body.getJSONObject("result") }
        fun told(version: String?) = says(version).optString("update_your_connection")
        for (old in listOf(null, "0.3.0", "0.4.0", "0.0.999", "", "latest", "9", "9.9", "9.9.9-beta", "9.9.99999", "99999999999.0.0", "-1.9.9", "9.9.9; rm", "9".repeat(2000))) {
            val note = told(old)
            assertTrue("$old: $note", "Install in Claude" in note && "npx" in note)
            assertTrue("$old", assistant.state.value.outdated)
            assertFalse("what it said is not passed on", "rm" in note.split(' ') || "9999" in note)
        }
        for (new in listOf(Assistant.PACKAGE, "0.4.2", "0.5.0", "0.10.0", "1.0.0")) {
            assertEquals(new, "", told(new))
            assertFalse(new, assistant.state.value.outdated)
        }
        assertFalse("status alone says it", says("0.3.0", "tools").has("update_your_connection"))
        assertTrue(assistant.state.value.outdated)
        // a program not let in cannot put the line on the screen, nor take it off
        assertEquals(401, request("POST", "/api/tool/status", "{}", "no.key", extra = "X-HXpad-Package: 9.0.0\r\n").status)
        assertTrue(assistant.state.value.outdated)
        assistant.forget()
        assertFalse(assistant.state.value.outdated)
    }

    @Test fun `the version the app needs is one the package has reached`() {
        // both builds run their tests from a folder of the repository's own
        val has = JSONObject(java.io.File("../mcp/package.json").readText()).getString("version")
        assertTrue("Assistant.PACKAGE ${Assistant.PACKAGE} is past mcp/package.json's $has: nobody could be up to date", Assistant.current(has))
    }

    @Test fun `it is off until turned on, listens on this computer alone, and closes when turned off`() {
        val off = Assistant(app.kept("assistant"), { _, _ -> error("nobody") }, listOf(0))
        assertFalse(off.state.value.on)
        assertTrue(off.state.value.port == null)
        val at = port
        val elsewhere = java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }
        if (elsewhere != null) assertTrue("nothing answers on the network's address", runCatching { Socket().use { it.connect(java.net.InetSocketAddress(elsewhere, at), 500) } }.isFailure)
        assistant.set(false)
        // Linux lets go of the port only once the thread that waited on it has woken
        until("nobody answers any more", 3000) { runCatching { Socket("127.0.0.1", at).use { } }.isFailure }
        assertEquals("what was chosen is kept", false, app.kept("assistant").getBoolean("on", true))
    }

    @Test fun `a program comes in only when the person allows it, and only a digest of its key is kept`() {
        assertEquals(401, call("status").status)
        pair("Claude")
        assertEquals(200, call("status").status)
        val secret = key.substringAfter('.')
        assertFalse(app.kept("assistant").all.values.any { secret in it.toString() })
        assertEquals(listOf("Claude"), assistant.state.value.programs)
        assertEquals(401, request("POST", "/api/tool/status", "{}", key.substringBefore('.') + "." + "0".repeat(64)).status)
        assistant.forget()
        assertEquals(401, call("status").status)
    }

    @Test fun `hello proves the app to a program it knows, over what that program sent and this port`() {
        pair()
        val (client, secret) = key.split('.')
        val nonce = "a".repeat(32)
        assertEquals(Assistant.proof(Assistant.digest(secret), "$nonce:$port"), request("GET", "/api/hello?client=$client&nonce=$nonce").body.getString("proof"))
        assertFalse(request("GET", "/api/hello?client=nobody&nonce=$nonce").body.has("proof"))
    }

    @Test fun `denied, left unanswered, or asked twice at once, a request does not get in`() {
        quietMs = 60_000; pairMs = 300
        val first = request("POST", "/api/pair", """{"name":"one"}""")
        assertEquals(429, request("POST", "/api/pair", """{"name":"two"}""").status)
        assistant.answer(assistant.state.value.asks!!, false)
        assertEquals(403, request("GET", "/api/pair?id=${first.body.getString("id")}").status)
        assertEquals("a quiet minute after a Deny", 429, request("POST", "/api/pair", """{"name":"three"}""").status)
        assertTrue(assistant.state.value.programs.isEmpty())
    }

    @Test fun `a request nobody answers leaves the screen`() {
        pairMs = 200
        val asked = request("POST", "/api/pair", """{"name":"slow"}""")
        until("the question gone") { assistant.state.value.asks == null }
        assertEquals(404, request("GET", "/api/pair?id=${asked.body.getString("id")}").status)
    }

    @Test fun `a web page, another host and what is too large or too often are refused`() {
        pair()
        assertEquals(403, request("POST", "/api/tool/status", "{}", key, extra = "Origin: http://127.0.0.1:$port\r\n").status)
        assertEquals(403, request("GET", "/api/hello", host = "evil.example:$port").status)
        assertEquals(403, request("GET", "/api/hello", host = "127.0.0.1.evil.example").status)
        assertEquals(200, request("GET", "/api/hello", host = "localhost:$port").status)
        assertEquals(403, request("GET", "/api/hello", mine = false).status)
        assertEquals(403, request("POST", "/api/pair", """{"name":"page"}""", mine = false).status)
        assertEquals(415, raw("POST /api/pair HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nX-HXpad: 1\r\nContent-Type: text/plain\r\nContent-Length: 2\r\n\r\n{}").status)
        assertEquals(413, raw("POST /api/pair HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nX-HXpad: 1\r\nContent-Length: 1000000\r\n\r\n").status)
        assertEquals(431, request("GET", "/api/hello", extra = "X-Long: ${"a".repeat(9000)}\r\n").status)
        assertEquals(400, request("GET", "/api/hello", extra = "Host: evil.example\r\n").status)
        assertEquals(404, request("GET", "/api/nothing").status)
        Thread.sleep(2000)
        val many = (1..80).map { request("GET", "/api/hello").status }
        assertTrue("$many", many.count { it == 429 } > 0 && many.count { it == 200 } >= 30)
    }

    // ---- the tools

    @Test fun `with no unit nothing is done, and the demonstration says what it is`() {
        pair()
        assertEquals("NoUnit", ok("status").getString("connection"))
        assertTrue("no HX Stomp" in refused("get_preset"))
        vm.connectDemo()
        until("connected") { st.link == Link.Connected && st.blocks.isNotEmpty() }
        val s = ok("status")
        assertTrue("told to ask first where every assistant looks", s.getString("asked_for_a_tone").let { "wait for the answer" in it && "make and model" in it && "IRs or NAM captures of their own" in it })
        assertTrue(s.getBoolean("demo"))
        assertTrue("demonstration" in s.getString("note"))
        assertTrue(ok("get_preset").getBoolean("demo"))
        assertTrue(ok("list_presets").getBoolean("demo"))
    }

    @Test fun `the open preset is read with its blocks, values, routing, snapshots and switches`() {
        connect(); pair()
        val p = ok("get_preset")
        assertEquals(Demo.NAME, p.getJSONObject("preset").getString("name"))
        assertEquals(st.blocks.count { it.row == 0 }, p.getJSONArray("path_a").length())
        assertEquals(st.blocks.count { it.row == 1 }, p.getJSONArray("path_b").length())
        assertTrue(p.getJSONObject("routing").has("split") && p.getJSONObject("routing").has("mixer"))
        assertEquals(st.snapshots.size, p.getJSONObject("snapshot").getJSONArray("list").length())
        assertTrue(p.getJSONObject("dsp").getDouble("used_percent") > 0)
        assertTrue(p.getJSONArray("footswitches").length() > 0)
        val value = p.getJSONArray("path_a").getJSONObject(0).getJSONArray("values").getJSONObject(0)
        assertTrue("$value", value.has("shown") && value.has("name"))
        val found = ok("search_models", "category" to "amp", "limit" to 2)
        assertEquals(2, found.getJSONArray("models").length())
        assertTrue(found.getInt("found") > 2)
        val knobs = ok("get_model", "model_id" to found.getJSONArray("models").getJSONObject(0).getInt("model_id")).getJSONArray("knobs")
        assertTrue(knobs.length() > 0)
        assertTrue("categories" in refused("search_models", "category" to "nothing"))
        assertTrue("no model" in refused("get_model", "model_id" to 99999))
    }

    @Test fun `blocks are added, changed, moved, switched and removed, each one step of the app's own undo`() {
        connect(); pair(); empty()
        val (amp, other) = models("amp")
        val cab = models("cab_ir_interp").first()
        ok("add_block", "preset" to 1, "block" to "A1", "model_id" to amp, "cab_model_id" to cab)
        assertTrue(blocks().single().has("cab"))
        val delay = models("delay")
        ok("add_block", "preset" to 1, "block" to "A3", "model_id" to delay[0])
        assertTrue("already holds" in refused("add_block", "preset" to 1, "block" to "A3", "model_id" to delay[1]))
        ok("replace_block", "preset" to 1, "block" to "A3", "model_id" to delay[1])
        assertEquals(delay[1], blocks()[1].getInt("model_id"))
        ok("move_block", "preset" to 1, "from" to "A3", "to" to "A5")
        assertTrue("already holds" in refused("move_block", "preset" to 1, "from" to "A5", "to" to "A1"))
        ok("set_block_on", "preset" to 1, "block" to "A5", "on" to false)
        assertFalse(blocks()[1].getBoolean("on"))
        ok("undo", "preset" to 1)
        assertTrue(blocks()[1].getBoolean("on"))
        ok("undo", "preset" to 1)
        assertEquals("the move was one step", "A3", blocks()[1].getString("block"))
        ok("redo", "preset" to 1)
        assertEquals("A5", blocks()[1].getString("block"))
        ok("remove_block", "preset" to 1, "block" to "A5")
        assertEquals(1, blocks().size)
        assertTrue("no block" in refused("remove_block", "preset" to 1, "block" to "A5"))
        ok("add_block", "preset" to 1, "block" to "B2", "model_id" to delay[0])
        assertEquals("B2", blocks("path_b").single().getString("block"))
        assertTrue("takes no cab" in refused("add_block", "preset" to 1, "block" to "A7", "model_id" to delay[0], "cab_model_id" to cab))
        assertTrue("nothing was stored", unit.saves.isEmpty())
    }

    @Test fun `values are set as the screen writes them, all or none, the ends and the split too`() {
        connect(); pair(); empty()
        ok("add_block", "preset" to 1, "block" to "A1", "model_id" to models("amp").first(), "cab_model_id" to models("cab_ir_interp").first())
        ok("add_block", "preset" to 1, "block" to "B1", "model_id" to models("delay").first())
        fun turnable(a: JSONArray) = a.objects().first { it.has("min") && !it.has("options") }
        fun set(block: String, knob: String, v: Any, vararg more: Pair<String, Any>) = ok("set_values", "preset" to 1, "block" to block, "values" to json(knob to v), *more)
        val amp = turnable(blocks()[0].getJSONArray("values"))
        set("A1", amp.getString("name"), amp.getDouble("max"))
        assertEquals(amp.getDouble("max"), turnable(blocks()[0].getJSONArray("values")).getDouble("value"), 0.02)
        val two = blocks()[0].getJSONArray("values").objects().filter { it.has("min") && !it.has("options") }.take(2)
        val before = two[0].getDouble("value")
        val bad = refused("set_values", "preset" to 1, "block" to "A1", "values" to json(two[0].getString("knob") to two[0].getDouble("min"), two[1].getString("knob") to 100000))
        assertTrue(bad, "goes from" in bad)
        assertEquals("one that does not fit: none is set", before, blocks()[0].getJSONArray("values").objects().first { it.getString("knob") == two[0].getString("knob") }.getDouble("value"), 0.001)
        assertTrue("no knob" in refused("set_values", "preset" to 1, "block" to "A1", "values" to json("Not a knob" to 1)))
        val cab = turnable(blocks()[0].getJSONObject("cab").getJSONArray("values"))
        set("A1", cab.getString("knob"), cab.getDouble("min"), "part" to "cab")
        assertEquals(cab.getDouble("min"), turnable(blocks()[0].getJSONObject("cab").getJSONArray("values")).getDouble("value"), 0.02)
        for ((end, at) in listOf("output" to listOf("output"), "split" to listOf("routing", "split"), "mixer" to listOf("routing", "mixer"))) {
            fun values() = at.fold(ok("get_preset")) { o, k -> o.getJSONObject(k) }.getJSONArray("values")
            val k = turnable(values())
            set(end, k.getString("knob"), k.getDouble("min"))
            assertEquals(end, k.getDouble("min"), turnable(values()).getDouble("value"), 0.02)
        }
        assertTrue(st.modified && st.canUndo)
        assertTrue(unit.saves.isEmpty())
    }

    /** The unit lists its IRs from 0 and a block's value counts them from 1: the name told is the one the app's own screen shows. */
    @Test fun `a block's IR is told by the name of the slot it plays`() {
        for ((n, name) in listOf(3 to "Before", 4 to "Greenback", 5 to "After")) unit.irs[n] = name to ByteArray(4096)
        connect(); pair(); empty();
        fun set(block: String, knob: String, v: Any) = ok("set_values", "preset" to 1, "block" to block, "values" to json(knob to v))
        ok("add_block", "preset" to 1, "block" to "A1", "model_id" to vm.catalog.id("HD2_ImpulseResponse2048Mono")!!)
        fun slot() = blocks()[0].getJSONArray("values").objects().first { it.getString("name") == "IR Select" }
        set("A1", slot().getString("knob"), 5)
        assertEquals("Greenback", slot().getString("ir"))
        set("A1", slot().getString("knob"), 7); assertFalse(slot().has("ir"))
    }

    @Test fun `a snapshot is chosen`() {
        connect(); pair()
        ok("choose_snapshot", "preset" to 0, "snapshot" to 2)
        assertEquals(1, st.snapshot)
        assertEquals(2, ok("get_preset").getJSONObject("snapshot").getInt("current"))
        assertTrue("1 to 3" in refused("choose_snapshot", "preset" to 0, "snapshot" to 4))
    }

    @Test fun `an edit meant for another preset is refused`() {
        connect(); pair()
        val before = st.blocks
        assertTrue("open preset is now" in refused("set_block_on", "preset" to 7, "block" to "A1", "on" to false))
        assertEquals(before, st.blocks)
        assertTrue("missing" in refused("set_block_on", "block" to "A1", "on" to false))
    }

    @Test fun `what the unit refuses comes back in words and stops there`() {
        connect(); pair(); empty()
        val amp = models("amp").first()
        unit.cost = { p -> 1800 + p.blocks.size * 9000 }
        val said = refused("add_block", "preset" to 1, "block" to "A1", "model_id" to amp)
        assertTrue(said, said.startsWith("The unit refused it:"))
        assertTrue(st.blocks.isEmpty())
    }

    @Test fun `a save is asked of the person every time, and only theirs saves`() {
        connect(); pair(); empty()
        ok("add_block", "preset" to 1, "block" to "A1", "model_id" to models("amp").first())
        val no = person(false)
        assertTrue("did not say yes" in refused("save_preset", "preset" to 1))
        val asked = no() as Ask.Save
        assertEquals(1, asked.number)
        assertTrue(unit.saves.isEmpty())
        askMs = 300
        assertTrue("did not say yes" in refused("save_preset", "preset" to 1))
        assertTrue("the question is withdrawn", assistant.asked == null)
        assertTrue(unit.saves.isEmpty())
        askMs = 20_000
        val yes = person(true)
        assertTrue(ok("save_preset", "preset" to 1, "name" to "From the AI").getBoolean("saved"))
        assertEquals("From the AI", (yes() as Ask.Save).name)
        assertEquals(1, unit.saves.single().first)
        assertEquals("From the AI", unit.saves.single().second)
        assertFalse(st.modified)
        assertTrue("characters" in refused("save_preset", "preset" to 1, "name" to "\u00e7\u00e7\u00e7".replace('\u00e7', '\u2603')))
    }

    @Test fun `another preset is opened at once, and edits not saved are kept in a file`() {
        connect(); pair(); empty()
        ok("add_block", "preset" to 1, "block" to "A1", "model_id" to models("amp").first())
        assertTrue("already open" in ok("open_preset", "number" to 1).getString("note"))
        assertEquals("and was not loaded again", 1, st.blocks.size)
        val edited = unit.buffer.encode()
        val out = ok("open_preset", "number" to 2)
        assertEquals(2, st.preset); assertEquals("nobody was asked", -1, st.pendingPreset); assertNull(assistant.asked)
        val copy = java.io.File(app.filesDir, "replaced/" + out.getJSONObject("unsaved_edits_kept").getString("copy"))
        assertTrue("the edits are in it", edited.contentEquals(copy.readBytes()))
        assertTrue(out.getString("note"), "tell the person" in out.getString("note"))
        assertTrue(unit.saves.isEmpty())
        // all undone again there is nothing to keep, and nothing is said of it
        ok("add_block", "preset" to 2, "block" to "A1", "model_id" to models("amp").first())
        ok("undo", "preset" to 2)
        assertFalse(ok("open_preset", "number" to 1).has("unsaved_edits_kept"))
        assertEquals(listOf(copy.name), copy.parentFile!!.list()!!.toList())
    }

    @Test fun `nothing is edited on a firmware the app does not know, or while the unit is at work`() {
        connect(); pair()
        UnitWork.begin(app)
        try { assertTrue("at work" in refused("set_block_on", "preset" to 0, "block" to "A1", "on" to false)) } finally { UnitWork.end() }
        vm.use(br.app.hxpad.core.Firmware(br.app.hxpad.core.Firmware.Kind.STOCK, version = 0x03900000, device = "HX Stomp"))
        assertFalse(ok("status").getBoolean("can_edit"))
        assertTrue("does not know" in refused("set_block_on", "preset" to 0, "block" to "A1", "on" to false))
    }

    @Test fun `there is nothing for firmware, settings, backups, presets' places or deleting IRs`() {
        connect(); pair()
        for (no in listOf("install_firmware", "set_setting", "backup", "restore", "erase_preset", "move_preset", "rename_preset", "import_ir", "delete_ir", "pairing_code")) {
            assertTrue(no, "no tool" in refused(no))
        }
    }

    @Test fun `the app tells what there is to ask for, and takes nothing else`() {
        connect(); pair()
        val told = ok("tools").getJSONArray("tools").let { l -> (0 until l.length()).map { l.getJSONObject(it) } }
        assertEquals(told.size, told.map { it.getString("name") }.toSet().size)
        for (t in told) {
            assertTrue(t.getString("name"), t.getString("name").matches(Regex("[a-z][a-z0-9_]{1,63}")) && t.getString("description").length in 20..1200)
            assertEquals("object", t.getJSONObject("inputSchema").getString("type"))
            // one that changes something is not told as one that only reads
            assertTrue(t.getJSONObject("annotations").has("destructiveHint"))
        }
        assertTrue("missing" in refused("set_tempo", "preset" to 0))
        assertTrue("is a number" in refused("set_tempo", "preset" to 0, "bpm" to "fast"))
        assertTrue("no \"speed\"" in refused("set_tempo", "preset" to 0, "bpm" to 100, "speed" to 1))
        assertEquals(97.5, ok("set_tempo", "preset" to 0, "bpm" to 97.5).getDouble("bpm"), 0.0)
        assertEquals(97.5f, st.tempo!!, 0.01f)
        assertTrue("goes from" in refused("set_tempo", "preset" to 0, "bpm" to 5000))
    }
}
