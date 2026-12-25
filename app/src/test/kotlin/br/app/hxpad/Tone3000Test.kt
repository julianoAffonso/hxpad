package br.app.hxpad

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The sign-in at TONE3000 against a server of the test's own: what ends it, and what does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class Tone3000Test {
    private val app = RuntimeEnvironment.getApplication()
    /** the only token taken now, and what the token's address answers */
    @Volatile private var good = "new"
    @Volatile private var status = 200
    private val refreshed = AtomicInteger()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { x ->
            val (code, body) = if (x.requestURI.path == "/oauth/token") {
                // good for one use, as the real one: asked with the old one again it says no
                val sent = x.requestBody.readBytes().decodeToString()
                Thread.sleep(100)
                if (status != 200) status to "{}" else if ("refresh_token=one" in sent && refreshed.incrementAndGet() == 1) 200 to """{"access_token": "new", "refresh_token": "two"}""" else 400 to """{"error": "invalid_grant"}"""
            } else if (x.requestHeaders.getFirst("Authorization") == "Bearer $good") 200 to """{"data": []}""" else 401 to "{}"
            val b = body.toByteArray(); x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        start()
    }
    private val tones = Tone3000(app, "http://127.0.0.1:${server.address.port}")

    init { app.getSharedPreferences("tone3000", 0).edit().putString("access", "old").putString("refresh", "one").commit() }
    @After fun end() { server.stop(0); (server.executor as java.util.concurrent.ExecutorService).shutdownNow() }

    @Test fun `a server with a fault does not sign the user out`() {
        status = 503
        assertThrows(Tone3000.Failed::class.java) { tones.trending("ir") }
        assertTrue(tones.signedIn)
        status = 200
        tones.trending("ir")
        assertEquals(1, refreshed.get())
    }

    @Test fun `TONE3000's own page is asked for the tones a block plays, and a pick given up is told from a fault`() {
        val u = tones.selectUri("nam")
        assertEquals(listOf("select_tone", "nam", "2", Tone3000.REDIRECT, "S256"), listOf("prompt", "format", "architecture", "redirect_uri", "code_challenge_method").map { u.getQueryParameter(it) })
        assertEquals(null, tones.selectUri("ir").getQueryParameter("architecture"))
        assertThrows(Tone3000.Canceled::class.java) { tones.finish(android.net.Uri.parse("${Tone3000.REDIRECT}?canceled=true")) }
        assertThrows(Tone3000.Failed::class.java) { tones.finish(android.net.Uri.parse("${Tone3000.REDIRECT}?code=a&tone_id=1&state=other")) }
    }

    @Test fun `of a capture only the Lite models are offered, or the ones whose size is not told`() {
        fun tone(vararg sizes: String) = Tone3000.Tone("1", "T", "", "", sizes.map { Tone3000.Model(it, it, it, "") })
        assertEquals(listOf("lite"), tone("standard", "lite").playable("nam").models.map { it.size })
        assertEquals(listOf(""), tone("standard", "").playable("nam").models.map { it.size })
        assertEquals(emptyList<Tone3000.Model>(), tone("standard").playable("nam").models)
        assertEquals(2, tone("standard", "lite").playable("ir").models.size)
    }

    @Test fun `the server's no to the sign-in ends it`() {
        status = 400
        assertThrows(Tone3000.Failed::class.java) { tones.trending("ir") }
        assertFalse(tones.signedIn)
    }

    @Test fun `two calls whose token ran out share the new one`() {
        val failed = java.util.concurrent.CopyOnWriteArrayList<Exception>()
        List(4) { thread { try { tones.trending("ir") } catch (e: Exception) { failed += e } } }.forEach { it.join() }
        assertEquals(emptyList<Exception>(), failed)
        assertEquals(1, refreshed.get())
        assertTrue(tones.signedIn)
    }
}
