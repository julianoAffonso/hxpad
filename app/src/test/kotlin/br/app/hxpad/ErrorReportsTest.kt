package br.app.hxpad

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** The app's own error reports: what one says, that it is said once, and that nothing leaves without a topic or offline. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ErrorReportsTest {
    private val dir: File = Files.createTempDirectory("reports").toFile()
    private val sent = CopyOnWriteArrayList<String>()
    @Volatile private var online = true
    @Volatile private var accepts = true

    @Before fun start() {
        ErrorReports.post = { text, _ -> if (accepts) sent += text; accepts }
        ErrorReports.setUp(dir, "a-topic", "0.1.7 (abc)", { true }) { online }
        ErrorReports.screen = "editor"; ErrorReports.unit = "HXtra editor extras 1"
    }

    // no topic again, so nothing a later test does goes anywhere
    @After fun end() {
        ErrorReports.setUp(dir, "", "", { false }) { false }
        ErrorReports.post = { _, _ -> false }
        dir.deleteRecursively()
    }

    private fun waiting() = dir.listFiles { f -> f.name.endsWith(".txt") }.orEmpty().size
    private fun until(condition: () -> Boolean) { val end = System.currentTimeMillis() + 5000; while (!condition() && System.currentTimeMillis() < end) Thread.sleep(10) }

    @Test fun aReportSaysTheErrorTheScreenTheVersionAndTheFirmware() {
        ErrorReports.background(IllegalStateException("boom"))
        until { sent.isNotEmpty() }
        val text = sent.single()
        for (part in listOf("Tela: editor", "Versão: 0.1.7 (abc)", "HX Stomp: HXtra editor extras 1", "java.lang.IllegalStateException: boom")) assertTrue(part, text.contains(part))
        assertTrue(text.length <= 3000)
        until { waiting() == 0 }
        assertEquals("sent, it is deleted", 0, waiting())
    }

    @Test fun theSameErrorIsReportedOnceASession() {
        val e = IllegalStateException("again")
        repeat(5) { ErrorReports.background(e) }
        until { sent.isNotEmpty() }
        Thread.sleep(200)
        assertEquals(1, sent.size)
    }

    @Test fun offlineAReportWaitsAndGoesLater() {
        online = false
        ErrorReports.background(IllegalStateException("offline"))
        Thread.sleep(200)
        assertTrue(sent.isEmpty())
        assertEquals(1, waiting())
        online = true
        ErrorReports.flush()
        assertEquals(1, sent.size)
        assertEquals(0, waiting())
    }

    @Test fun aReportTheServiceRefusesStaysInTheQueue() {
        accepts = false
        ErrorReports.background(IllegalStateException("refused"))
        Thread.sleep(200)
        assertEquals(1, waiting())
    }

    @Test fun onlyTheNewestAreKept() {
        online = false
        repeat(ErrorReports.MAX_KEPT + 4) { i -> ErrorReports.background(Exception("number $i").also { it.stackTrace = arrayOf(StackTraceElement("C$i", "m", "f", i)) }); Thread.sleep(3) }
        assertEquals(ErrorReports.MAX_KEPT, waiting())
    }

    @Test fun withoutATopicNothingIsSent() {
        ErrorReports.setUp(dir, "", "0.1.7", { true }) { true }
        ErrorReports.background(IllegalStateException("no topic"))
        Thread.sleep(200)
        assertTrue(sent.isEmpty())
    }

    @Test fun aHeaderIsPlainAsciiOrEncoded() {
        assertEquals("HXpad: plain", ErrorReports.header("HXpad: plain"))
        assertFalse(ErrorReports.header("Versão").any { it.code !in 32..126 })
    }
}
