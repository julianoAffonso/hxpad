package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A Claude played here, the relay of relay/ run by wrangler on 127.0.0.1, the app's own client ([Relay]) and the simulated unit.
 * Skipped where the relay's packages are not there (`npm ci` in mcp/ and in relay/), unless HXPAD_RELAY_E2E says it must run.
 */
@RunWith(SystemRunner::class)
class RelayEndToEndTest {
    private class Answer(val status: Int, val text: String, val headers: Map<String, List<String>>) {
        val json get() = JSONObject(text)
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty()
    }

    private lateinit var base: String
    private val callback = "https://claude.ai/api/mcp/auth_callback"

    private fun http(method: String, path: String, body: String? = null, headers: Map<String, String> = emptyMap()): Answer {
        val c = URI(base + path).toURL().openConnection() as HttpURLConnection
        c.requestMethod = method; c.instanceFollowRedirects = false; c.connectTimeout = 5000; c.readTimeout = 100_000
        headers.forEach(c::setRequestProperty)
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        return Answer(status, text, c.headerFields.filterKeys { it != null })
    }

    private fun form(vararg fields: Pair<String, String>) = fields.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
    private fun url64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private class Token(val access: String, val refresh: String, val client: String)

    /** As Claude and the person's browser do it; [person] answers on the app's screen while the page waits. */
    private fun pair(code: String, person: (String) -> Unit): Token {
        val client = http("POST", "/register", JSONObject().put("client_name", "Claude").put("redirect_uris", JSONArray(listOf(callback))).put("token_endpoint_auth_method", "none").toString(),
            mapOf("Content-Type" to "application/json")).json.getString("client_id")
        val verifier = url64(ByteArray(32) { it.toByte() })
        val challenge = url64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val page = http("GET", "/authorize?" + form("response_type" to "code", "client_id" to client, "redirect_uri" to callback, "state" to "s", "code_challenge" to challenge,
            "code_challenge_method" to "S256", "resource" to "$base/mcp"))
        assertEquals(page.text, 200, page.status)
        fun field(name: String) = Regex("name=\"$name\" value=\"([^\"]*)\"").find(page.text)!!.groupValues[1]
        var sent: Answer? = null
        val waiting = thread {
            sent = http("POST", "/authorize", form("handle" to field("handle"), "number" to field("number"), "code" to code, "decision" to "approve"),
                mapOf("Content-Type" to "application/x-www-form-urlencoded", "Cookie" to page.header("Set-Cookie").joinToString("; ") { it.substringBefore(';') }))
        }
        person(field("number"))
        waiting.join(100_000)
        val back = sent!!
        assertEquals(back.text, 302, back.status)
        val given = URLDecoder.decode(back.header("Location").single().substringAfter("code=").substringBefore('&'), "UTF-8")
        return token(client, "grant_type" to "authorization_code", "code" to given, "redirect_uri" to callback, "code_verifier" to verifier, "resource" to "$base/mcp")
    }

    private fun token(client: String, vararg fields: Pair<String, String>): Token {
        val t = http("POST", "/token", form(*fields, "client_id" to client), mapOf("Content-Type" to "application/x-www-form-urlencoded"))
        assertEquals(t.text, 200, t.status)
        return Token(t.json.getString("access_token"), t.json.getString("refresh_token"), client)
    }

    private var ids = 0
    private var requests = 0
    private fun mcp(t: Token, method: String, params: JSONObject = JSONObject()): Answer {
        requests++
        return http("POST", "/mcp", JSONObject().put("jsonrpc", "2.0").put("id", ++ids).put("method", method).put("params", params).toString(),
            mapOf("Authorization" to "Bearer ${t.access}", "Content-Type" to "application/json", "Accept" to "application/json, text/event-stream", "MCP-Protocol-Version" to "2025-11-25"))
    }
    private fun call(t: Token, tool: String, vararg args: Pair<String, Any>): Pair<Boolean, String> {
        val a = mcp(t, "tools/call", JSONObject().put("name", tool).put("arguments", JSONObject().also { o -> args.forEach { o.put(it.first, it.second) } }))
        assertEquals(a.text, 200, a.status)
        val result = a.json.getJSONObject("result")
        return result.optBoolean("isError") to result.getJSONArray("content").getJSONObject(0).getString("text")
    }
    private fun ok(t: Token, tool: String, vararg args: Pair<String, Any>) = call(t, tool, *args).let { assertFalse(it.second, it.first); JSONObject(it.second) }

    private fun until(what: String, seconds: Int = 30, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what"); Thread.sleep(20) }
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    @Test fun `Claude reads and edits the unit through the relay, and is put out again`() {
        val relayDir = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "relay") }.first { File(it, "wrangler.jsonc").isFile }
        val wrangler = File(relayDir, "node_modules/.bin/wrangler")
        val built = wrangler.isFile && File(relayDir, "../mcp/node_modules").isDirectory
        if (System.getenv("HXPAD_RELAY_E2E") == null) assumeTrue("relay/ is not installed", built)

        val port = freePort()
        base = "http://127.0.0.1:$port"
        val state = File.createTempFile("hxpad-relay", "").apply { delete(); mkdirs() }
        val log = File(state, "wrangler.log")
        val server = ProcessBuilder(wrangler.path, "dev", "--ip", "127.0.0.1", "--port", "$port", "--inspector-port", "${freePort()}", "--local-upstream", "127.0.0.1:$port",
            "--upstream-protocol", "http", "--var", "RELAY_URL:$base", "--persist-to", state.path).directory(relayDir).redirectErrorStream(true).redirectOutput(log).start()

        val app = testApp()
        val vm = HxViewModel(app).quick()
        val unit: FakeUnit by lazy { Demo.unit(vm.catalog, Settings.load(app, Settings.CUSTOM)).also { it.hxtra() } }
        lateinit var assistant: Assistant
        assistant = Assistant(app.kept("relay-assistant").also { it.edit().clear().commit() }, { by, id -> AssistantTools(vm, { assistant }, by, 5000, who = id) }, listOf(0), listens = false)
        val kept = app.kept("relay").also { it.edit().clear().commit() }
        val relay = Relay(kept, assistant, { by, id -> AssistantTools(vm, { assistant }, by, 5000, who = id) }, base, retryMs = 100, vault = PlainVault)
        try {
            until("wrangler is up: ${log.takeIf { it.isFile }?.readText()}", 60) { runCatching { http("GET", "/.well-known/oauth-authorization-server").status == 200 }.getOrDefault(false) }
            vm.connectTo { unit.also { it.again() } }
            until("the unit") { vm.state.value.link == Link.Connected && vm.state.value.blocks.isNotEmpty() }

            relay.set(true)
            until("connected") { relay.state.value.connected }
            assertEquals("no port is opened", null, assistant.state.value.port)
            relay.newCode()
            until("a code") { relay.state.value.code != null }
            var t = pair(relay.state.value.code!!) { number ->
                until("asked on the app") { relay.state.value.asks != null }
                val ask: RelayAsk = relay.state.value.asks!!
                assertEquals("the number of the page", number, ask.number)
                relay.answer(ask, true)
            }
            until("linked") { relay.state.value.linked }

            assertEquals(200, mcp(t, "initialize", JSONObject().put("protocolVersion", "2025-11-25").put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "claude").put("version", "1"))).status)
            val listed = mcp(t, "tools/list")
            val names = listed.json.getJSONObject("result").getJSONArray("tools").let { a -> List(a.length()) { a.getJSONObject(it).getString("name") } }
            assertTrue(names.toString(), names.containsAll(listOf("get_preset", "set_block_on", "answer_question", "set_tempo", "get_global_settings")))
            assertTrue(names.toString(), names.none { it in Relay.NOT_HERE })
            println("tools listed: ${names.size}, ${listed.text.length} bytes")

            val status = ok(t, "hxpad_status")
            val preset = ok(t, "get_preset")
            val block = preset.getJSONArray("path_a").getJSONObject(0)
            val was = block.getBoolean("on")
            val edit = ok(t, "set_block_on", "preset" to status.getJSONObject("open_preset").getInt("number"), "block" to block.getString("block"), "on" to !was)
            assertEquals(!was, edit.getBoolean("on"))
            assertEquals(!was, ok(t, "get_preset").getJSONArray("path_a").getJSONObject(0).getBoolean("on"))
            assertTrue(vm.state.value.modified)

            // the same confirmation in the conversation: nothing is stored until the person's answer is brought back
            var saved = ok(t, "save_preset", "preset" to vm.state.value.preset)
            assertEquals(saved.toString(), "waiting_for_person", saved.getString("state"))
            assertTrue(vm.state.value.modified)
            saved = ok(t, "answer_question", "job" to saved.getString("job"), "question_id" to saved.getString("question_id"), "yes" to true)
            until("saved") { !vm.state.value.modified }

            // the same refusals
            call(t, "set_block_on", "preset" to 999, "block" to "A1", "on" to true).let { assertTrue(it.second, it.first && "Nothing was done" in it.second) }
            assertTrue(call(t, "import_file", "path" to "/etc/passwd").first)

            t = token(t.client, "grant_type" to "refresh_token", "refresh_token" to t.refresh)
            ok(t, "hxpad_status")

            // the switch off: Claude is told so; on again, it goes on without pairing anew
            relay.set(false)
            until("off") { call(t, "get_preset").let { it.first && "isn't connected" in it.second } }
            relay.set(true)
            until("back") { relay.state.value.connected }
            ok(t, "get_preset")

            // revoked with no connection: said as soon as there is one, and nothing is answered before
            relay.set(false)
            relay.revoke()
            relay.set(true)
            until("revoked") { mcp(t, "tools/list").status == 401 }
            val again = http("POST", "/token", form("grant_type" to "refresh_token", "refresh_token" to t.refresh, "client_id" to t.client), mapOf("Content-Type" to "application/x-www-form-urlencoded"))
            assertEquals(again.text, "invalid_grant", again.json.getString("error"))
            assertFalse(relay.state.value.linked)
            println("MCP requests made: $requests")
            assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList())
        } finally {
            relay.close()
            assistant.close()
            vm.lend()
            server.destroy()
            if (!server.waitFor(10, TimeUnit.SECONDS)) server.destroyForcibly()
            state.deleteRecursively()
        }
    }
}

/** Robolectric has no key store: kept as it is, turned around so that a test can tell it was closed. */
internal object PlainVault : Vault {
    override fun seal(text: String) = "sealed:" + text.reversed()
    override fun open(sealed: String) = sealed.removePrefix("sealed:").also { require(it != sealed) }.reversed()
}
