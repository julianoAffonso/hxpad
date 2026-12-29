package br.app.hxpad.desktop

import br.app.hxpad.ErrorReports
import br.app.hxpad.platform.testApp
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.jetbrains.skia.Bitmap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The computer's error reports, against a made-up relay on this computer: nothing goes anywhere else. */
class ErrorWindowTest {
    private val app = testApp()
    private val handler = Thread.getDefaultUncaughtExceptionHandler()
    private val shot = ErrorWindow.shot
    private val capture = ErrorReports.capture
    private val device = ErrorReports.device
    private val clean = ErrorReports.clean
    private val got = LinkedBlockingQueue<String>()
    private val relay = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/report") { x -> got.add(x.requestBody.readBytes().decodeToString()); x.sendResponseHeaders(200, -1); x.close() }
        start()
    }

    @After fun back() {
        relay.stop(0)
        Thread.setDefaultUncaughtExceptionHandler(handler)
        ErrorWindow.shot = shot; ErrorReports.capture = capture; ErrorReports.device = device; ErrorReports.clean = clean; ErrorReports.dialogs = 0
        ErrorReports.setUp(File(app.noBackupFilesDir, "error-reports"), "", "", { false }) { false }
    }

    private fun picture() = Bitmap().apply { allocN32Pixels(1280, 800); erase(0xff336699.toInt()) }

    @Test fun `an error reaches the relay with the computer's system, a picture and no folder`() {
        ErrorWindow.shot = ::picture
        ErrorWindow.start(app, "http://127.0.0.1:${relay.address.port}/report", "0.1.9")
        val home = System.getProperty("user.home")
        ErrorReports.background(IllegalStateException("$home/My Songs/a preset.hlx (No such file or directory)"))
        val report = org.json.JSONObject(got.poll(20, TimeUnit.SECONDS)!!)
        val text = report.getString("text")
        assertTrue(text, "Aparelho: Computador, " in text && "Versão: 0.1.9" in text)
        assertTrue(text, "<path> (No such file or directory)" in text && "ErrorWindowTest" in text)
        assertFalse(text, home in text || "preset.hlx" in text)
        val jpeg = java.util.Base64.getDecoder().decode(report.getString("image"))
        val image = org.jetbrains.skia.Image.makeFromEncoded(jpeg)
        assertEquals(640 to 400, image.width to image.height)
    }

    /** Dictation or another program writing into a field with nothing selected: Compose 1.13 throws, and nothing closes (a Mac, 28/12/2026). */
    @Test fun `an error in an event of the window's thread is not told as the program closed, for it goes on`() {
        ErrorWindow.start(app, "http://127.0.0.1:${relay.address.port}/report", "0.1.9")
        java.awt.EventQueue.invokeLater { throw IllegalArgumentException("start (0) should be less or equal to end (-1)") }
        val text = org.json.JSONObject(got.poll(20, TimeUnit.SECONDS)!!).getString("text")
        assertTrue(text, text.startsWith("Erro em segundo plano") && "end (-1)" in text)
        var went = false
        java.awt.EventQueue.invokeAndWait { went = true }
        assertTrue("the next event", went)
        Thread({ throw IllegalStateException("first") }, "main").start()
        val kept = File(app.noBackupFilesDir, "error-reports"); val end = System.currentTimeMillis() + 20_000
        // written for the next time, or sent already by the sending of the one before
        fun closed() = got.any { org.json.JSONObject(it).getString("text").startsWith("O app fechou") } ||
            kept.listFiles().orEmpty().any { f -> f.name.endsWith(".txt") && runCatching { f.readText() }.getOrDefault("").startsWith("O app fechou") }
        while (!closed() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("the first thread's does end it", closed())
    }

    @Test fun `with a window open over the screen there is no picture`() {
        ErrorWindow.shot = ::picture
        val to = File(app.noBackupFilesDir, "a.jpg")
        ErrorReports.dialogs = 1
        ErrorWindow.capture(File(app.noBackupFilesDir, "a.part"), to)
        assertFalse(to.exists())
    }

    @Test fun `a build without the relay's address takes no errors`() {
        ErrorWindow.start(app, "", "0.1.9")
        assertEquals(handler, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test fun `folders and names are taken out of an error, on every system`() {
        fun clean(s: String) = ErrorWindow.clean(s, "maria", "Marias-Mac")
        for (path in listOf("/Users" + "/maria/Desktop/a b.hlx", "/home/maria/x", "C:\\Users\\Maria Silva\\AppData\\y", "file:/Users" + "/maria/z", "\\\\server\\share\\maria", "~/Music/w", "/Volumes/Stick/v"))
            assertEquals("java.io.IOException: cannot read <path>", clean("java.io.IOException: cannot read $path"))
        assertEquals("<name> at <name> and <computer>", clean("Maria at marias-mac and joaos-pc.local"))
        assertEquals("open <path> (Permission denied)", clean("open /tmp/maria (1)/f (Permission denied)"))
        // the program's own lines stay as they are, and so does an address on the web
        val frame = "\tat java.base/java.io.FileInputStream.open(FileInputStream.java:1)\n\tat app//br.app.hxpad.Maria.local(Maria.kt:2)"
        assertEquals(frame, clean(frame))
        assertEquals("GET https://api.tone3000.com/v1/tones failed", clean("GET https://api.tone3000.com/v1/tones failed"))
    }

    @Test fun `the system is named with no name of anyone's`() {
        assertEquals("Computador, macOS 15.1, aarch64", ErrorWindow.system("Mac OS X", "15.1", "aarch64"))
        assertEquals("Computador, Linux 6.8.0, amd64", ErrorWindow.system("Linux", "6.8.0-joao", "amd64"))
        assertEquals("Computador, Windows 11 10.0, amd64", ErrorWindow.system("Windows 11", "10.0", "amd64"))
    }
}
