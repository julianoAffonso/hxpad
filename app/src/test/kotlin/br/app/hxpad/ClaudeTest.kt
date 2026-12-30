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
    private fun number(n: Int) = java.text.NumberFormat.getIntegerInstance().format(n)
    private fun said(line: String) = compose.onNodeWithText(line, substring = true).assertIsDisplayed()

    /** Every line of what it does and does not, whole. */
    private fun limitsShow() {
        for (id in listOf(R.string.claude_limit_only, R.string.claude_limit_needs, R.string.claude_limit_not, R.string.claude_limit_computer, R.string.claude_limit_plan)) said(text(id))
        said(text(R.string.claude_limit_day, number(BuildConfig.RELAY_DAILY_CALLS)))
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
        relay.say("usage") { put("used", 1600); put("most", 2000); put("seconds", 3600) }
        until("linked") { claude.relay.state.value.linked && claude.relay.state.value.used == 1600 }
        shows(R.string.claude_paired); shows(R.string.claude_end); limitsShow()
        compose.onNodeWithText(text(R.string.claude_day_left, number(400), number(2000))).assertIsDisplayed()
        captureScreenRoboImage("$dir/claude-$name-4-paired.png")
        relay.say("usage") { put("used", 2000); put("most", 2000); put("seconds", 3600) }
        until("at the limit") { claude.relay.state.value.used == 2000 }
        val at = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(claude.relay.state.value.limitUntil))
        compose.onNodeWithText(text(R.string.claude_day_limit, number(2000), at)).assertIsDisplayed()
        limitsShow()
        captureScreenRoboImage("$dir/claude-$name-5-limit.png")
        relay.say("usage") { put("used", 10); put("most", 100); put("all", true); put("seconds", 3600) }
        until("everybody's") { claude.relay.state.value.allUsed }
        val renews = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(claude.relay.state.value.limitUntil))
        compose.onNodeWithText(text(R.string.claude_all_limit, renews)).assertIsDisplayed()
        limitsShow()
        captureScreenRoboImage("$dir/claude-$name-6-all.png")

        compose.onNodeWithText(text(R.string.claude_end)).performClick()
        until("revoke") { relay.said("revoke").isNotEmpty() }
        shows(R.string.claude_ending)
        relay.say("linked") { put("linked", false) }
        until("ended") { !claude.relay.state.value.revoking }
    }

    @Test fun standing() = states("phone-en")
    @Config(qualifiers = "pt-rBR-$STANDING") @Test fun standingPt() = states("phone-pt")
    @Config(qualifiers = LYING) @Test fun lying() = states("tablet-en")
    @Config(qualifiers = "pt-rBR-$LYING") @Test fun lyingPt() = states("tablet-pt")

    @Test fun `no internet, a full relay and no relay are each said`() {
        open()
        relay.refuses = 503
        claude.turn(true)
        until("full") { claude.relay.state.value.trouble == Trouble.FULL }
        shows(R.string.claude_full)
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
