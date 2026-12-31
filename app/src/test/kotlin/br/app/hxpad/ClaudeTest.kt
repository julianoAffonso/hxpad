@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val STANDING = "w360dp-h740dp-xhdpi"
private const val LYING = "w961dp-h528dp-land-xhdpi"

/** The Claude window on a phone standing and a tablet lying down, its state by state, and the service; with a relay played here. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = STANDING, application = android.app.Application::class)
class ClaudeTest {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val app = testApp()
    private val relay = FakeRelay()
    private val model = HxViewModel(app).quick()
    private val claude by lazy {
        app.kept("relay").edit().clear().commit()
        PhoneClaude.put(PhoneClaude(app, model, relay.url, vault = PlainVault, retryMs = 100))
    }

    @After fun end() { PhoneClaude.forget(); relay.close() }

    private fun text(id: Int, vararg with: Any) = app.getString(id, *with)
    private fun shows(id: Int) = compose.onNodeWithText(text(id)).assertIsDisplayed()
    private fun said(line: String) = compose.onNodeWithText(line, substring = true).assertIsDisplayed()

    /** Every line of what it does and does not, whole. */
    private fun limitsShow() {
        for (id in listOf(R.string.claude_limit_only, R.string.claude_limit_needs, R.string.claude_limit_quota, R.string.claude_limit_loop, R.string.claude_limit_not,
            R.string.claude_limit_computer, R.string.claude_limit_plan)) said(text(id))
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            if (System.currentTimeMillis() > end) fail("never happened: $what; ${claude.relay.state.value}")
            shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
        compose.waitForIdle()
    }

    private fun open() = compose.setContent {
        MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { ClaudeDialog(claude) {}; ClaudeAsks(claude) } }
    }

    private fun connect() {
        claude.turn(true)
        until("hello") { relay.said("hello").isNotEmpty() && claude.relay.state.value.connected }
        relay.say("linked") { put("linked", false) }
    }

    /** Each state of the window, pictured, with everything of it in sight. */
    private fun states(name: String) {
        open()
        shows(R.string.claude_what); limitsShow()
        captureScreenRoboImage("$dir/claude-$name-1-off.png")

        compose.onNode(isToggleable()).performClick()
        until("hello") { relay.said("hello").isNotEmpty() && claude.relay.state.value.connected }
        relay.say("linked") { put("linked", false) }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.claude_get_code)).assertIsDisplayed().performClick()
        until("asked") { relay.said("code").isNotEmpty() }
        shows(R.string.claude_asking_code)
        relay.say("code") { put("code", "7K3QF-9XMT2"); put("seconds", 300) }
        until("code") { claude.relay.state.value.code != null }
        compose.onNodeWithText("7K3QF-9XMT2").assertIsDisplayed()
        compose.onNodeWithText(Relay.ADDRESS + "/mcp").assertIsDisplayed()
        for (id in listOf(R.string.claude_ready, R.string.claude_copy_code, R.string.claude_steps, R.string.claude_copy_address)) shows(id)
        captureScreenRoboImage("$dir/claude-$name-2-code.png")

        relay.say("pair") { put("id", "p1"); put("number", "4821") }
        until("asked") { claude.relay.state.value.asks != null }
        for (id in listOf(R.string.claude_ask_title, R.string.claude_ask, R.string.claude_ask_only, R.string.claude_ask_same, R.string.assistant_deny, R.string.assistant_let_in)) shows(id)
        compose.onNodeWithText("4821").assertIsDisplayed()
        captureScreenRoboImage("$dir/claude-$name-3-ask.png")

        compose.onNodeWithText(text(R.string.assistant_let_in)).performClick()
        until("answered") { relay.said("pair").isNotEmpty() }
        assertEquals(true, relay.said("pair").single().getBoolean("yes"))
        shows(R.string.claude_pairing)
        relay.say("linked") { put("linked", true) }
        until("linked") { claude.relay.state.value.linked }
        shows(R.string.claude_paired); shows(R.string.claude_try_asking); shows(R.string.claude_pair_again); shows(R.string.claude_again_ends)
        shows(R.string.claude_end); limitsShow()
        captureScreenRoboImage("$dir/claude-$name-4-paired.png")

        relay.say("paused") { put("count", 500) }
        until("paused") { claude.relay.state.value.paused == 500 }
        // in the question, and on the window under it
        assertEquals(2, compose.onAllNodesWithText(text(R.string.claude_paused, 500)).fetchSemanticsNodes().size)
        shows(R.string.claude_paused_title); assertEquals(2, compose.onAllNodesWithText(text(R.string.claude_go_on)).fetchSemanticsNodes().size)
        shows(R.string.claude_disconnect)
        captureScreenRoboImage("$dir/claude-$name-5-paused.png")
        // back puts the question aside: the window says it is paused, and goes on from there
        compose.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.claude_paused_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.claude_paused, 500)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.claude_paired)).assertDoesNotExist()
        limitsShow()
        captureScreenRoboImage("$dir/claude-$name-5b-paused-window.png")
        compose.onNodeWithText(text(R.string.claude_go_on)).performClick()
        until("told to go on") { relay.said("continue").isNotEmpty() }
        assertTrue(claude.relay.state.value.paused == null)

        relay.say("quota") { put("seconds", 86_400 - System.currentTimeMillis() / 1000 % 86_400) }
        until("spent") { claude.relay.state.value.spentUntil > 0 }
        assertEquals(0L, claude.relay.state.value.spentUntil % 86_400_000)
        val at = clockAt(claude.relay.state.value.spentUntil)
        assertEquals("21:00", clockAt(claude.relay.state.value.spentUntil, java.util.TimeZone.getDefault(), java.util.Locale("pt", "BR")))
        compose.onNodeWithText(text(R.string.claude_spent, at)).assertIsDisplayed()
        shows(R.string.claude_try_again); limitsShow()
        captureScreenRoboImage("$dir/claude-$name-6-spent.png")
        compose.onNodeWithText(text(R.string.claude_try_again)).performClick()
        until("cleared") { claude.relay.state.value.spentUntil == 0L }

        compose.onNodeWithText(text(R.string.claude_end)).performClick()
        until("revoke") { relay.said("revoke").isNotEmpty() }
        shows(R.string.claude_ending)
        relay.say("linked") { put("linked", false) }
        until("ended") { !claude.relay.state.value.revoking }
    }

    private val zone = java.util.TimeZone.getDefault()

    @org.junit.Before fun saoPaulo() = java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Sao_Paulo"))

    @org.junit.After fun ownZone() = java.util.TimeZone.setDefault(zone)

    @Test fun standing() = states("phone-en")
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun standingPt() = states("phone-pt")
    @Config(qualifiers = LYING) @Test fun lying() = states("tablet-en")
    @Config(qualifiers = "pt-rBR-$LYING") @Test fun lyingPt() = states("tablet-pt")

    private fun away(name: String) {
        open(); connect(); relay.say("linked") { put("linked", true) }
        until("linked") { claude.relay.state.value.linked }
        UnitWork.away.value = true
        try {
            compose.waitForIdle()
            shows(R.string.claude_elsewhere); limitsShow()
            compose.onNodeWithText(text(R.string.claude_try_asking)).assertDoesNotExist()
            captureScreenRoboImage("$dir/claude-$name-7-elsewhere.png")
        } finally { UnitWork.away.value = false }
    }

    @Test fun `standing, the unit edited from another device is said`() = away("phone-en")
    @Test @Config(qualifiers = "pt-rBR-$LYING") fun `lying, the unit edited from another device is said`() = away("tablet-pt")

    /** The first try once the network is back waits for nothing, whatever the wait between tries had grown to. */
    @Test fun `the connection is made at once when the network is back`() {
        app.kept("relay").edit().clear().commit()
        val one = Relay(app.kept("relay"), claude.assistant, { by, id -> AssistantTools(model, { claude.assistant }, by, who = id) }, relay.url, retryMs = 600_000, vault = PlainVault)
        one.set(true)
        until("connected") { one.state.value.connected }
        one.network(false)
        assertEquals(Trouble.NO_INTERNET, one.state.value.trouble)
        val before = relay.tried
        val from = System.currentTimeMillis()
        one.network(true)
        until("back") { one.state.value.connected }
        assertTrue("${System.currentTimeMillis() - from} ms", System.currentTimeMillis() - from < 3000 && relay.tried == before + 1)
        one.close()
    }

    /** A 429 with "1027" only in some identifier, and Cloudflare's words with another status, are no spent quota. */
    @Test fun `only Cloudflare's own answer is taken for a spent quota`() {
        for ((status, body) in listOf(429 to "Too many requests. Ray ID: 9a1027bc41f0", 403 to "error code: 1027", 429 to "error code: 10270")) {
            val other = FakeRelay().apply { refuses = status; page = body }
            app.kept("relay").edit().clear().commit()
            val one = Relay(app.kept("relay"), claude.assistant, { by, id -> AssistantTools(model, { claude.assistant }, by, who = id) }, other.url, retryMs = 60_000, vault = PlainVault)
            one.set(true)
            until("said") { one.state.value.trouble != null }
            assertTrue("$status $body", one.state.value.trouble != Trouble.SPENT && one.state.value.spentUntil == 0L)
            one.close(); other.close()
        }
    }

    /** A try that was already on its way while the app was closing opens nothing. */
    @Test fun `once closed it connects no more`() {
        app.kept("relay").edit().clear().commit()
        val one = Relay(app.kept("relay"), claude.assistant, { by, id -> AssistantTools(model, { claude.assistant }, by, who = id) }, relay.url, vault = PlainVault)
        one.set(true)
        until("connected") { one.state.value.connected }
        one.close()
        val before = relay.tried
        one.connect()
        Thread.sleep(500)
        assertEquals(before, relay.tried)
    }

    @Test fun `the renewal is the next 00 00 UTC, read on the device's clock`() {
        // 30/12/2026 10:05 and 23:59 UTC, and midnight itself
        val midnight = java.time.Instant.parse("2026-12-31T00:00:00Z").toEpochMilli()
        for (now in listOf("2026-12-30T10:05:00Z", "2026-12-30T23:59:59Z", "2026-12-30T00:00:00Z"))
            assertEquals(midnight, nextRenewal(java.time.Instant.parse(now).toEpochMilli()))
        for ((zone, reads) in listOf("America/Sao_Paulo" to "21:00", "Asia/Tokyo" to "09:00", "Asia/Kolkata" to "05:30"))
            assertEquals(zone, reads, clockAt(midnight, java.util.TimeZone.getTimeZone(zone), java.util.Locale("pt", "BR")))
    }

    @Test fun `a spent quota is told from no internet, and not tried again by itself`() {
        for ((header, body) in listOf("x-hxpad-quota: spent\r\n" to "", "" to "error code: 1027")) {
            val spent = FakeRelay().apply { refuses = if (header.isEmpty()) 429 else 503; says = header; page = body }
            app.kept("relay").edit().clear().commit()
            val one = Relay(app.kept("relay"), claude.assistant, { by, id -> AssistantTools(model, { claude.assistant }, by, who = id) }, spent.url, retryMs = 50, vault = PlainVault)
            one.set(true)
            until("spent") { one.state.value.trouble == Trouble.SPENT }
            assertTrue(one.state.value.spentUntil > System.currentTimeMillis())
            assertEquals(0L, one.state.value.spentUntil % 86_400_000)
            // no hammering: neither with time nor with another network
            Thread.sleep(400); one.network(true); Thread.sleep(200)
            assertEquals(1, spent.tried)
            spent.refuses = null
            one.tryAgain()
            until("back") { one.state.value.connected && one.state.value.spentUntil == 0L }
            one.close(); spent.close()
        }
    }

    /** A sleeping device's timers stand still: what tells that the quota renewed is the time of day, looked at when the app is seen or the network changes. */
    @Test fun `a quota that renewed while the device slept is tried as the app is seen, or on another network, and not before`() {
        for (seen in listOf(true, false)) FakeRelay().use { spent ->
            spent.refuses = 503; spent.says = "x-hxpad-quota: spent\r\n"
            app.kept("relay").edit().clear().commit()
            var now = java.time.Instant.parse("2026-12-30T10:05:00Z").toEpochMilli()
            val phone = PhoneClaude.put(PhoneClaude(app, model, spent.url, vault = PlainVault, retryMs = 50, now = { now }))
            val one = phone.relay
            fun again() = if (seen) phone.keepUp() else one.network(true)
            one.set(true)
            until("spent") { one.state.value.trouble == Trouble.SPENT }
            val renews = one.state.value.spentUntil
            assertEquals(java.time.Instant.parse("2026-12-31T00:00:00Z").toEpochMilli(), renews)
            spent.refuses = null
            now = renews - 1
            again(); one.network(false); Thread.sleep(300)
            assertEquals(1, spent.tried)
            assertEquals(Trouble.SPENT to renews, one.state.value.let { it.trouble to it.spentUntil })
            now = renews
            again()
            until("back, seen $seen") { one.state.value.connected }
            assertEquals(2, spent.tried)
            assertEquals(0L, one.state.value.spentUntil)
        }
    }

    /** What [PlainVault] does, once [fails] has been thrown. */
    private class FailsOnce(private var fails: Exception?) : Vault {
        override fun seal(text: String) = PlainVault.seal(text)
        override fun open(sealed: String): String { fails?.let { fails = null; throw it }; return PlainVault.open(sealed) }
    }
    /** The secret kept before and after a start whose vault fails once with [e], and those the relay was shown. */
    private fun afterFailing(e: Exception): Triple<String, String?, List<String>> {
        val was = PlainVault.seal("ab".repeat(32))
        app.kept("relay").edit().clear().putString("secret", was).commit()
        Relay(app.kept("relay"), claude.assistant, { by, id -> AssistantTools(model, { claude.assistant }, by, who = id) }, relay.url, retryMs = 50, vault = FailsOnce(e)).use { one ->
            one.set(true)
            until("connected") { one.state.value.connected }
        }
        return Triple(was, app.kept("relay").getString("secret", null), relay.secrets.toList())
    }

    @Test fun `a secret that could not be opened just now is kept, and opened at the next try`() {
        claude
        val (was, kept, shown) = afterFailing(java.security.ProviderException("Keystore operation failed"))
        assertEquals(was, kept)
        assertEquals(listOf("ab".repeat(32)), shown)
    }

    @Test fun `a secret that is lost for good is replaced`() {
        claude
        val (was, kept, shown) = afterFailing(javax.crypto.AEADBadTagException())
        assertTrue(kept != null && kept != was)
        assertEquals(listOf(PlainVault.open(kept!!)), shown)
    }

    @Test fun `only what says that the key is gone is a loss for good`() {
        val gone = listOf(KeyGoneException("no key"), javax.crypto.AEADBadTagException(), android.security.keystore.KeyPermanentlyInvalidatedException())
        for (e in gone) { assertTrue("$e", lostForGood(e)); assertTrue("$e inside", lostForGood(RuntimeException(e))) }
        for (e in listOf(java.security.ProviderException(), java.security.KeyStoreException(), java.security.UnrecoverableKeyException(), javax.crypto.IllegalBlockSizeException(), IllegalStateException()))
            assertFalse("$e", lostForGood(e))
    }

    /** The relay does not list to Claude what the app refuses, and the other way round: the list is written in both. */
    @Test fun `the relay and the app leave out the same tools`() {
        val source = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.map { java.io.File(it, "relay/src/app-relay.ts") }.first { it.isFile }.readText()
        val list = Regex("export const NOT_HERE = new Set\\(\\[(.*?)]\\)", RegexOption.DOT_MATCHES_ALL).find(source)!!.groupValues[1]
        val names = Regex("\"(\\w+)\"").findAll(list).map { it.groupValues[1] }.toList()
        assertTrue(names.isNotEmpty())
        assertEquals(names.toSortedSet(), Relay.NOT_HERE.toSortedSet())
    }

    @Test fun `no internet, a relay that refuses and no relay are each said`() {
        open()
        relay.refuses = 503
        claude.turn(true)
        until("unreachable") { claude.relay.state.value.trouble == Trouble.UNREACHABLE }
        relay.refuses = 429
        claude.relay.network(true)
        until("refused") { claude.relay.state.value.trouble == Trouble.REFUSED }
        shows(R.string.claude_busy)
        relay.refuses = 500
        claude.relay.network(true)
        until("unreachable") { claude.relay.state.value.trouble == Trouble.UNREACHABLE }
        shows(R.string.claude_unreachable)
        claude.relay.network(false)
        compose.waitForIdle()
        shows(R.string.claude_no_internet)
        relay.refuses = null
        claude.relay.network(true)
        until("back") { claude.relay.state.value.connected && claude.relay.state.value.trouble == null }
    }

    @Test fun `the secret is not kept as it is, and is the same after a restart`() {
        connect()
        val kept = app.kept("relay").getString("secret", null)!!
        assertTrue(kept.startsWith("sealed:"))
        assertEquals(64, PlainVault.open(kept).length)
        claude.close()
        val again = Relay(app.kept("relay"), claude.assistant, { by, id -> AssistantTools(model, { claude.assistant }, by, who = id) }, relay.url, vault = PlainVault)
        until("back") { again.state.value.connected }
        assertEquals(kept, app.kept("relay").getString("secret", null))
        again.close()
    }

    @Test fun `the service says how it goes, that something waits, and ends with the switch`() {
        connect()
        val manager = shadowOf(app.getSystemService(NotificationManager::class.java))
        val service = Robolectric.buildService(ClaudeService::class.java).create().startCommand(0, 1)
        fun line() = (manager.getNotification(4) ?: shadowOf(service.get()).lastForegroundNotification).extras.getString(Notification.EXTRA_TEXT)
        until("its line") { line() == text(R.string.claude_ready) }
        relay.say("pair") { put("id", "p1"); put("number", "0001") }
        until("waiting said") { manager.getNotification(ClaudeService.WAITS) != null }
        relay.say("pair_over") { put("id", "p1") }
        until("waiting gone") { manager.getNotification(ClaudeService.WAITS) == null }
        claude.turn(false)
        until("ended") { shadowOf(service.get()).isStoppedBySelf }
        assertFalse(ClaudeService.runs)
    }
}
