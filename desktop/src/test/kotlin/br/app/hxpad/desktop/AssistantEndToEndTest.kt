package br.app.hxpad.desktop

import br.app.hxpad.Ask
import br.app.hxpad.HxViewModel
import br.app.hxpad.Link
import br.app.hxpad.platform.testApp
import java.io.File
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
    @Test fun `the npm server reads and edits the demonstration, and saves only when allowed`() {
        val mcp = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "mcp") }.first { File(it, "package.json").isFile }
        val built = File(mcp, "dist/index.js").isFile && File(mcp, "node_modules").isDirectory
        if (System.getenv("HXPAD_E2E") == null) assumeTrue("mcp/ is not built", built)
        val app = testApp()
        val vm = HxViewModel(app)
        val assistant = assistantOf(app, vm, listOf(0))
        val config = File.createTempFile("hxpad-mcp", ".json").apply { delete(); deleteOnExit() }
        val log = File.createTempFile("hxpad-e2e", ".log").apply { deleteOnExit() }
        try {
            vm.connectDemo()
            val until = System.currentTimeMillis() + 30_000
            while (vm.state.value.link != Link.Connected && System.currentTimeMillis() < until) Thread.sleep(20)
            assistant.set(true)
            val node = ProcessBuilder("node", "test/e2e.mjs").directory(mcp).redirectErrorStream(true).redirectOutput(log)
                .apply { environment()["HXPAD_URL"] = "http://127.0.0.1:${assistant.state.value.port}"; environment()["HXPAD_CONFIG"] = config.path }.start()
            var saves = 0
            val end = System.currentTimeMillis() + 90_000
            while (!node.waitFor(20, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < end) {
                val ask = assistant.state.value.asks ?: continue
                assistant.answer(ask, ask is Ask.Pair || ++saves == 1)
            }
            node.destroy()
            assertEquals(log.readText(), 0, node.waitFor())
            assertEquals("the person was asked for each save", 2, saves)
        } finally {
            assistant.close()
            vm.lend()
        }
    }
}
