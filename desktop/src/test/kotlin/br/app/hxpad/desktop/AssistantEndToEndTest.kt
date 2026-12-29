package br.app.hxpad.desktop

import br.app.hxpad.Ask
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.Tone3000
import br.app.hxpad.core.Wav
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The package as npm ships it (mcp/dist, over stdio), started by node, against the computer's version in its demonstration:
 * mcp/test/e2e.mjs asks, and this test answers on the app's screen as a person would. Skipped where the package is not built
 * (`npm ci && npm run build` in mcp/), unless HXPAD_E2E says it must run.
 */
class AssistantEndToEndTest {
    /** TONE3000 as the scenario meets it: one IR, found by its speaker and not by a song. */
    private fun tones() = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { x ->
            val tone = """{"id": "35894", "title": "Greenback blend", "format": "ir", "gear": "cab", "license": "t3k", "user": {"username": "someone"}}"""
            val body = when (x.requestURI.path) {
                "/tones/search" -> """{"data": [${if ("Greenback" in x.requestURI.query) tone else ""}]}""".toByteArray()
                "/tones/35894" -> tone.toByteArray()
                "/models" -> """{"data": [{"id": "1", "name": "57 blend", "size": null, "model_url": "http://127.0.0.1:${x.localAddress.port}/file"}]}""".toByteArray()
                else -> Wav.file(ByteArray(8192).also { it[3] = 0x3f })
            }
            x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        start()
    }

    @Test fun `the npm server builds a tone in the demonstration, and stores only what was allowed`() {
        val mcp = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "mcp") }.first { File(it, "package.json").isFile }
        val built = File(mcp, "dist/index.js").isFile && File(mcp, "node_modules").isDirectory
        if (System.getenv("HXPAD_E2E") == null) assumeTrue("mcp/ is not built", built)
        val app = testApp()
        val vm = HxViewModel(app)
        val server = tones()
        app.kept("tone3000").edit().putString("access", "t").commit()
        vm.tone3000 = Tone3000(app, "http://127.0.0.1:${server.address.port}", "test-client")
        val assistant = assistantOf(app, vm, listOf(0))
        val config = File.createTempFile("hxpad-mcp", ".json").apply { delete(); deleteOnExit() }
        val log = File.createTempFile("hxpad-e2e", ".log").apply { deleteOnExit() }
        try {
            vm.connectDemo()
            val until = System.currentTimeMillis() + 30_000
            while (vm.state.value.link != Link.Connected && System.currentTimeMillis() < until) Thread.sleep(20)
            assistant.set(true)
            val node = ProcessBuilder("node", "test/e2e.mjs").directory(mcp).redirectErrorStream(true).redirectOutput(log)
                .apply { environment()["HXPAD_URL"] = "http://127.0.0.1:${assistant.state.value.port}"; environment()["HXPAD_CONFIG"] = config.path; environment()["HXPAD_E2E_TONES"] = "1" }.start()
            var saves = 0; var imports = 0; var replaces = 0
            val end = System.currentTimeMillis() + 90_000
            while (!node.waitFor(20, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < end) {
                val ask = assistant.state.value.asks ?: continue
                when (ask) {
                    is Ask.Pair -> assistant.answer(ask, true)
                    // the first save is allowed, the second denied, the one that ends the scenario allowed
                    is Ask.Save -> assistant.answer(ask, ++saves != 2)
                    is Ask.Folder -> assistant.answer(ask, true)
                    is Ask.Pick -> assistant.answer(ask, false)
                    is Ask.Import -> assistant.answer(ask, true).also { imports++ }
                    else -> assistant.answer(ask, false).also { replaces++ }
                }
            }
            node.destroy()
            assertEquals(log.readText(), 0, node.waitFor())
            assertEquals("the person was asked for each save", 3, saves)
            assertEquals("and for each import; nothing that holds something was to be replaced", listOf(2, 0), listOf(imports, replaces))
        } finally {
            assistant.close()
            vm.lend()
            server.stop(0)
        }
    }
}
