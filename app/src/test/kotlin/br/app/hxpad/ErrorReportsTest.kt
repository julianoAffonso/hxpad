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

/** The app's own error reports: what one says, that it is said once, and that nothing leaves without the relay's address or offline. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ErrorReportsTest {
    private val dir: File = Files.createTempDirectory("reports").toFile()
    private val sent = CopyOnWriteArrayList<String>()
    @Volatile private var online = true
    @Volatile private var accepts = true

    private val send = ErrorReports.post

    @Before fun start() {
        ErrorReports.post = { text, _ -> if (accepts) sent += text; accepts }
        ErrorReports.setUp(dir, "an-address", "0.1.7 (abc)", { true }) { online }
        ErrorReports.screen = "editor"; ErrorReports.unit = "HXtra editor extras 1"
    }

    // no address again, so nothing a later test does goes anywhere
    @After fun end() {
        ErrorReports.setUp(dir, "", "", { false }) { false }
        ErrorReports.post = send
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

    @Test fun anErrorOffTheScreensThreadCarriesThePictureOfTheScreen() {
        val a = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().visible().get()
        a.window.decorView.layout(0, 0, 1000, 2000)
        val images = CopyOnWriteArrayList<ByteArray?>(); val copy = ErrorWindow.copy
        ErrorReports.post = { text, image -> images += image?.readBytes(); sent += text; true }
        ErrorWindow.inFront(a); ErrorReports.capture = ErrorWindow::capture
        try {
            ErrorWindow.copy = { _, b, _, done -> assertEquals(640, b.height); done(true) }
            kotlin.concurrent.thread { ErrorReports.background(IllegalStateException("with")) }.join()
            until { images.size == 1 }
            assertTrue("a picture", (images[0]?.size ?: 0) > 0)
            // one that cannot be had never holds the text
            ErrorWindow.copy = { _, _, _, _ -> error("no surface") }
            kotlin.concurrent.thread { ErrorReports.background(IllegalStateException("without")) }.join()
            until { images.size == 2 }
            assertEquals(null, images[1]); until { waiting() == 0 }; assertEquals(0, dir.listFiles().orEmpty().size)
        } finally { ErrorWindow.copy = copy; ErrorWindow.inFront(null); ErrorReports.capture = { _, _ -> } }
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

    @Test fun withoutTheAddressNothingIsSent() {
        ErrorReports.setUp(dir, "", "0.1.7", { true }) { true }
        ErrorReports.background(IllegalStateException("no address"))
        Thread.sleep(200)
        assertTrue(sent.isEmpty())
    }


    @Test fun aReportGoesInTheFormTheRelayTakesAndOneItNeverTakesHoldsNoOther() {
        val got = CopyOnWriteArrayList<org.json.JSONObject>(); var answer = 429
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/report") { x ->
            assertTrue("the relay wants the length", x.requestHeaders.getFirst("Content-Length").toInt() > 0)
            got += org.json.JSONObject(x.requestBody.readBytes().decodeToString()); x.sendResponseHeaders(answer, -1); x.close()
        }
        server.start()
        try {
            ErrorReports.setUp(dir, "http://127.0.0.1:${server.address.port}/report", "1", { true }) { true }
            ErrorReports.post = send
            File(dir, "1.txt").writeText("ação"); File(dir, "1.jpg").writeBytes(byteArrayOf(-1, -40, -1))
            File(dir, "2.txt").writeText("two")
            ErrorReports.flush(); assertEquals("enough for today: all wait", 2, waiting()); assertEquals(1, got.size)
            assertEquals("ação", got[0].getString("text")); assertEquals("/9j/", got[0].getString("image"))
            answer = 503; ErrorReports.flush(); assertEquals(2, waiting())
            answer = 400; ErrorReports.flush(); assertEquals(0, dir.listFiles().orEmpty().size)
            assertFalse("no picture, no field", got.last().has("image"))
        } finally { server.stop(0) }
    }

    @Test fun whatAnAppClosedInTheMiddleOfAReportLeftIsPutRight() {
        dir.mkdirs(); File(dir, "1.new").writeText("whole"); File(dir, "1.part").writeText("half"); File(dir, "2.jpg").writeText("alone")
        File(dir, "3.txt").writeText("three"); File(dir, "3.jpg").writeText("its own")
        ErrorReports.setUp(dir, "an-address", "1", { true }) { true }
        assertEquals(listOf("1.txt", "3.jpg", "3.txt"), dir.list().orEmpty().sorted())
    }

    @Test fun anErrorThatComesWhileAnotherIsOnItsWayGoesRightAfterIt() {
        dir.mkdirs(); File(dir, "1.txt").writeText("one")
        ErrorReports.post = { text, _ -> if (text == "one") File(dir, "2.txt").writeText("two"); sent += text; true }
        ErrorReports.flush()
        assertEquals(listOf("one", "two"), sent.toList()); assertEquals(0, waiting())
    }

    /** Turned off in About: nothing is written or sent, what waited is gone, and it stays so the next time the app opens (issue 33). */
    @Test fun turnedOffNothingIsKeptOrSentAndItStaysSo() {
        val kept = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences(ErrorReports.KEPT, 0)
        try {
            ErrorReports.choice(kept); assertTrue("on until the user says otherwise", ErrorReports.on.value)
            online = false; ErrorReports.background(IllegalStateException("before")); until { waiting() == 1 }
            File(dir, "9.jpg").writeText("x"); File(dir, "8.new").writeText("x"); File(dir, "7.part").writeText("x")
            ErrorReports.turn(false, kept); assertEquals(0, dir.listFiles().orEmpty().size)
            online = true
            ErrorReports.background(IllegalStateException("off")); assertFalse(ErrorReports.record(IllegalStateException("crash"), crash = true))
            File(dir, "1.txt").writeText("left"); ErrorReports.flush(); Thread.sleep(200); assertTrue(sent.isEmpty())
            // the app opened again: the choice is read before anything can fail, and what was left goes
            ErrorReports.choice(kept); assertFalse(ErrorReports.on.value)
            ErrorReports.setUp(dir, "an-address", "1", { true }) { true }; assertEquals(0, waiting())
            ErrorReports.turn(true, kept); ErrorReports.background(IllegalStateException("on again")); until { sent.size == 1 }
            assertTrue(sent.single().contains("on again"))
        } finally { kept.edit().clear().commit(); ErrorReports.choice(kept) }
    }

    /** Turned off while a report was being sent: what had not left does not leave. */
    @Test fun turnedOffWhileTheRelayIsReachedNothingLeaves() {
        val kept = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences(ErrorReports.KEPT, 0)
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val got = java.util.concurrent.LinkedBlockingQueue<String>()
            Thread { runCatching { server.accept().use { s -> s.soTimeout = 1500; val b = ByteArray(4096); val n = runCatching { s.getInputStream().read(b) }.getOrDefault(0); got += String(b, 0, maxOf(n, 0)) } } }.start()
            try {
                ErrorReports.setUp(dir, "http://127.0.0.1:${server.localPort}/report", "1", { true }) { true }; ErrorReports.post = send
                File(dir, "1.txt").writeText("secret")
                ErrorReports.reached = { ErrorReports.turn(false, kept) }
                ErrorReports.flush()
                assertEquals("", got.poll(5, java.util.concurrent.TimeUnit.SECONDS)); assertEquals(0, waiting())
            } finally { ErrorReports.reached = {}; kept.edit().clear().commit(); ErrorReports.choice(kept) }
        }
    }

    /** A computer's disk that takes nothing: the choice holds all the same. */
    @Test fun aChoiceThatCannotBeKeptHoldsUntilTheProgramEnds() {
        val kept = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences(ErrorReports.KEPT, 0)
        val full = object : android.content.SharedPreferences by kept { override fun edit(): android.content.SharedPreferences.Editor = throw java.io.IOException("No space left on device") }
        try { ErrorReports.turn(false, full); assertFalse(ErrorReports.on.value) } finally { ErrorReports.choice(kept) }
    }
}
