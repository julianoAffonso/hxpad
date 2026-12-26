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
    private val files = AtomicInteger()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { x ->
            val (code, body) = if (x.requestURI.path == "/oauth/token") {
                // good for one use, as the real one: asked with the old one again it says no
                val sent = x.requestBody.readBytes().decodeToString()
                Thread.sleep(100)
                if (status != 200) status to "{}" else if ("grant_type=authorization_code" in sent) 200 to """{"access_token": "new"}""" else if ("refresh_token=one" in sent && refreshed.incrementAndGet() == 1) 200 to """{"access_token": "new", "refresh_token": "two"}""" else 400 to """{"error": "invalid_grant"}"""
            } else if (x.requestURI.path == "/tones/search") {
                val text = x.requestURI.query.substringAfter("query=").substringBefore('&')
                if (text.startsWith("slow")) Thread.sleep(700)
                if (text == "slow fault") 500 to "{}" else 200 to """{"data": [{"id": "$text", "title": "$text", "format": "ir"}]}"""
            } else if (x.requestURI.path.startsWith("/tones/t-")) {          // a tone of the page's or of a list, which takes its time
                Thread.sleep(500); 200 to """{"id": "${x.requestURI.path.substringAfterLast('/')}", "title": "T", "format": "ir"}"""
            } else if ("tone_id=t-" in x.requestURI.query.orEmpty()) 200 to """{"data": [${(1..x.requestURI.query.substringAfter("t-").take(1).toInt()).joinToString { """{"id": "$it", "name": "M$it", "model_url": "http://127.0.0.1:${x.localAddress.port}/file"}""" }}]}"""
            else if (x.requestURI.path == "/file") { files.incrementAndGet(); Thread.sleep(500); 200 to "not a wav" }
            else if (x.requestHeaders.getFirst("Authorization") == "Bearer $good") 200 to """{"data": []}""" else 401 to "{}"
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

    private fun back(what: String) = android.net.Uri.parse("${Tone3000.REDIRECT}?$what")
    private fun asked() = tones.selectUri("ir").getQueryParameter("state")!!
    private fun saved() = app.getSharedPreferences("tone3000", 0).all.toMap()

    @Test fun `an answer nobody asked for is refused before anything else in it is read`() {
        val was = saved()
        for (link in listOf("code=a&tone_id=1", "code=a&tone_id=1&state=", "error=Your account is blocked, call 555", "canceled=true"))
            assertEquals(link, "the answer is not to this app's request", assertThrows(Tone3000.Failed::class.java) { tones.finish(back(link)) }.message)
        assertEquals("nobody was signed in to another's account", was, saved())
    }

    @Test fun `while an answer is waited for, one without its number does not take its place`() {
        val state = asked()
        for (link in listOf("code=a&tone_id=1", "error=x", "error=x&state=other", "canceled=true&state=other")) assertThrows(Tone3000.Failed::class.java) { tones.finish(back(link)) }
        assertThrows(Tone3000.Canceled::class.java) { tones.finish(back("canceled=true")) }
        assertTrue(tones.awaiting)
        good = "new"
        assertEquals("the real one is taken after them", emptyList<Any>(), tones.finish(back("code=a&tone_id=1&state=$state")).models)
        assertFalse(tones.awaiting)
        assertThrows("and only once", Tone3000.Failed::class.java) { tones.finish(back("code=a&tone_id=1&state=$state")) }
    }

    @Test fun `the page's own words for what went wrong are not the app's`() {
        val state = asked()
        assertEquals(null, assertThrows(Tone3000.Declined::class.java) { tones.finish(back("error=Call 555&error_description=now&state=$state")) }.message)
        val again = asked()
        assertThrows(Tone3000.Canceled::class.java) { tones.finish(back("canceled=true&state=$again")) }
        assertFalse(tones.awaiting)
    }

    private val vm by lazy { HxViewModel(app).also { it.tone3000 = tones } }
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) { if (System.currentTimeMillis() > end) org.junit.Assert.fail("never happened: $what (${vm.state.value.message})"); Thread.sleep(10) }
    }

    @Test fun `a link nobody waits for changes nothing on the screen`() {
        val was = vm.state.value
        vm.toneCallback(back("error=Call 555")); vm.toneCallback(back("code=a&tone_id=1"))
        Thread.sleep(300)
        assertEquals(was, vm.state.value)
        val state = asked()
        vm.toneCallback(back("error=Call 555&state=$state"))
        until("said in the app's words") { vm.state.value.message == app.getString(R.string.tone_declined) }
    }

    @Test fun `of two searches the last one asked is shown, whichever answers first`() {
        vm.toneSearch("slow one", "ir"); vm.toneSearch("quick", "ir")
        until("the last") { vm.state.value.toneMine.map { it.id } == listOf("quick") }
        Thread.sleep(1000)
        assertEquals("quick" to listOf("quick"), vm.state.value.let { it.toneFound to it.toneMine.map { t -> t.id } })
        // nor does an earlier one's failure, or the answer to a list that was closed
        vm.toneSearch("slow fault", "ir"); vm.toneSearch("quick", "ir")
        until("the last") { !vm.state.value.toneSearching }
        vm.toneSearch("slow two", "ir"); vm.clearTone()
        assertFalse(vm.state.value.toneSearching)
        Thread.sleep(1000)
        assertEquals("" to listOf("quick"), vm.state.value.let { it.message to it.toneMine.map { t -> t.id } })
    }

    @Test fun `a sign-in that ran out does not take with it the pick that is waited for`() {
        val state = asked()
        status = 400
        assertThrows(Tone3000.Failed::class.java) { tones.trending("ir") }
        assertFalse(tones.signedIn)
        assertTrue("the page is still open", tones.awaiting)
        status = 200
        assertEquals(emptyList<Any>(), tones.finish(back("code=a&tone_id=1&state=$state")).models)
        assertTrue("and it signs in", tones.signedIn)
    }

    /** A unit connected, and a slot whose list is open. */
    private fun withSlot(work: (br.app.hxpad.core.FakeUnit) -> Unit) {
        good = "old"
        val unit = br.app.hxpad.core.FakeUnit().also { it.buffer = br.app.hxpad.core.FakeUnit.sample() }
        vm.newSession = { link -> br.app.hxpad.core.Session(link, 3000, 20) }
        vm.connectTo { unit }; until("connected") { vm.state.value.link == Link.Connected }
        vm.importInto(vm.state.value.blocks.first().cell, 0, "ir"); vm.toneOpen("ir")
        try { work(unit) } finally { vm.lend() }
    }
    private fun tone(id: String) = Tone3000.Tone(id, id, "", "", emptyList(), "ir")

    @Test fun `closing the list gives up the tone that was being fetched`() = withSlot {
        for (id in listOf("t-1", "t-2")) {
            vm.tonePick(tone(id)); assertEquals(id, vm.state.value.importing)
            vm.clearTone(); assertEquals("", vm.state.value.importing)
            Thread.sleep(1500)
            assertEquals(null, vm.state.value.tone); assertEquals("", vm.state.value.message); assertEquals(0, files.get())
        }
        // nor does a file go on once it was given up
        vm.importInto(vm.state.value.blocks.first().cell, 0, "ir")
        vm.tonePick(tone("t-1")); until("the file asked for") { files.get() == 1 }
        vm.clearTone(); Thread.sleep(900)
        assertEquals("" to "", vm.state.value.let { it.message to it.importing })
    }

    @Test fun `a list opens with no tone of the one before`() = withSlot {
        vm.tonePick(tone("t-2")); until("its models") { vm.state.value.tone?.models?.size == 2 }
        vm.importInto(vm.state.value.blocks.first().cell, 0, "nam")
        assertEquals(null, vm.state.value.tone)
    }
}
