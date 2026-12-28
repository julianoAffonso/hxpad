package br.app.hxpad.bridge

import br.app.hxpad.bridge.gui.Action
import br.app.hxpad.bridge.gui.Pill
import br.app.hxpad.bridge.gui.Texts
import br.app.hxpad.bridge.gui.Theme
import br.app.hxpad.bridge.gui.View
import br.app.hxpad.bridge.gui.ViewActions
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.bridge.gui.Words
import br.app.hxpad.bridge.gui.menuOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** The last version of this program says what took its place, once in each place, and goes on working. */
class EndedTest {
    @Test fun theMenuAndTheWindowSayItAndOpenThePage() {
        for (pt in listOf(false, true)) {
            val texts = Texts(pt)
            assertEquals(1, menuOf(ViewState(), texts, Os.LINUX, false).count { it.action == Action.SUCCESSOR })
            var opened = 0
            val view = View(texts, Os.LINUX, true, object : ViewActions { override fun successor() { opened++ } })
            view.show(ViewState(), Theme.LIGHT, false)
            assertEquals(1, view.components.filterIsInstance<Words>().count { it.text == texts.ended })
            val see = view.components.filterIsInstance<Pill>().single { it.text == texts.endedOpen }
            see.doClick()
            assertEquals(1, opened)
        }
    }

    @Test fun theTerminalSaysItOnceAndTheBridgeServesAndKeepsItsCode() {
        assumeFalse(Os.current() == Os.WINDOWS)
        val dir = Files.createTempDirectory("ended").toFile()
        try {
            val moments = listOf("unit: simulated", "Address", "Pairing code", "Ctrl-C stops", "SIMULATED UNIT")      // the first when it serves, the others while it still starts
            val codes = List(moments.size) {
                val log = File(dir, "log$it")
                val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "br.app.hxpad.bridge.MainKt",
                    "--terminal", "--fake", "--bind", "127.0.0.1", "--port", "0", "--no-announce", "--no-update-check", "--config", File(dir, "cfg").path).redirectErrorStream(true).redirectOutput(log).start()
                try {
                    val end = System.nanoTime() + 60_000_000_000
                    while (moments[it] !in log.readText()) { assertTrue("it serves", p.isAlive && System.nanoTime() < end); Thread.sleep(5) }
                } finally { p.destroy(); if (!p.waitFor(20, TimeUnit.SECONDS)) p.destroyForcibly() }
                if (it == 0) assertEquals(1, Regex.fromLiteral(Ended.PAGE).findAll(log.readText()).count())
                assertTrue("stopped at \"${moments[it]}\" it ends as it should: ${log.readText()}", log.readText().trimEnd().endsWith("stopped"))
                File(dir, "cfg/bridge-code").readText()
            }
            assertEquals("the pairing is kept", 1, codes.toSet().size)
        } finally { dir.deleteRecursively() }
    }
}
