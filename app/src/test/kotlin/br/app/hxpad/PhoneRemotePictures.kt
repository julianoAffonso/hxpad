@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.Manifest
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.PairingCode
import br.app.hxpad.platform.testApp
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetAddress

/** The remote control's window on a phone and on a tablet, what it asks of Android and what a refusal does; drawn with no device. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class PhoneRemotePictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val app = testApp()
    private val unit = FakeUnit()
    @Volatile private var plugged = true
    /** a code of nobody's, so that a picture shows none that was ever used */
    private val folder = File(app.noBackupFilesDir, "remote").also { it.mkdirs(); File(it, "bridge-code").writeText(CODE) }
    private val remote = PhoneRemote.put(PhoneRemote(app, object : ServedUnit { override fun present() = plugged; override fun open() = unit.also { it.again() } },
        { listOf(InetAddress.getByName("127.0.0.1")) }, { _, _, _ -> null }, BridgeOptions(port = 0, updates = false, install = false, config = folder), 300))
    private val asked = ArrayList<String>()
    private var answer = true

    @After fun end() { PhoneRemote.forget() }

    /** Android's own windows, answered at once. */
    private val answers = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked += "$input"
                @Suppress("UNCHECKED_CAST") dispatchResult(requestCode, answer as O)
            }
        }
    }

    @Composable private fun Shown(content: @Composable () -> Unit) = CompositionLocalProvider(LocalActivityResultRegistryOwner provides answers) {
        MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { content() } }
    }
    private fun open() = compose.setContent { Shown { PhoneRemoteDialog(remote) {} } }
    private fun text(id: Int) = app.getString(id)
    private fun shoot(name: String) { compose.waitForIdle(); captureScreenRoboImage("$dir/$name.png"); assertTrue(File("$dir/$name.png").length() > 0) }
    private fun switch() { compose.onNode(isToggleable()).performClick(); compose.waitForIdle() }
    private fun serving() = compose.waitUntil(20_000) { remote.control.view.value.serving != null && remote.control.view.value.unit != null }

    private fun wholeWindow(size: String) {
        shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(true)
        open()
        shoot("remote-off-$size")
        switch(); serving()
        compose.waitForIdle()
        compose.onNodeWithText(CODE).assertDoesNotExist()
        shoot("remote-on-$size")
        compose.onNodeWithText(text(R.string.remote_limits)).performScrollTo()
        shoot("remote-on-end-$size")
        compose.onNodeWithText("Show code").performScrollTo().performClick()
        compose.onNodeWithText(CODE).performScrollTo()
        shoot("remote-code-$size")
    }

    @Test fun `the window on a phone, its code hidden until it is asked for`() = wholeWindow("phone")
    @Test @Config(qualifiers = "w740dp-h360dp-xhdpi") fun `the window on a phone lying down`() = wholeWindow("phone-lying")
    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi") fun `the window on a tablet`() = wholeWindow("tablet")
    @Test @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") fun `the window in Portuguese`() {
        open(); switch(); serving()
        compose.onNodeWithText("Mostrar código").performScrollTo().performClick()
        shoot("remote-code-pt")
    }

    @Test fun `with no unit the switch cannot be turned on, says why, and can by itself when there is one`() = noUnit("en")
    @Test @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") fun `with no unit, in Portuguese`() = noUnit("pt")
    @Test fun `while it is served, going to another device is not offered, and why is said`() {
        compose.setContent { Shown { Waiting(UiState(link = Link.NoUnit), {}, {}, {}, {}, serving = true) } }
        compose.onNodeWithText(text(R.string.net_connect)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.net_serving)).assertExists()
        shoot("remote-serving-first-screen")
    }

    private fun noUnit(name: String) {
        plugged = false
        open()
        compose.waitUntil(10_000) { remote.control.blocked.value == Blocked.NO_UNIT }
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.onNodeWithText(phoneWords(app).why(Blocked.NO_UNIT)).assertExists()
        shoot("remote-no-unit-$name")
        plugged = true
        compose.waitUntil(10_000) { remote.control.blocked.value == null }; compose.waitForIdle()
        compose.onNode(isToggleable()).assertIsEnabled()
    }

    @Test fun `who has the unit, with the way to have it back`() {
        remote.turn(true); serving()
        val s = remote.control.view.value.serving!!
        val tablet = br.app.hxpad.core.NetLink("127.0.0.1", s.port, PairingCode.parse(s.code)!!, "Tab S9")
        compose.waitUntil(10_000) { remote.control.view.value.device != null }
        compose.setContent { Shown { Away(remote.control, phoneWords(app)) } }
        shoot("remote-away-phone")
        compose.onNodeWithText("Take back the HX Stomp").performClick()
        compose.waitUntil(10_000) { !remote.control.away.value }
        tablet.close()
    }

    @Test fun `the window sends the device away`() {
        remote.turn(true); serving()
        val s = remote.control.view.value.serving!!
        val tablet = br.app.hxpad.core.NetLink("127.0.0.1", s.port, PairingCode.parse(s.code)!!, "Tab S9")
        compose.waitUntil(10_000) { remote.control.view.value.device != null }
        open()
        shoot("remote-connected-phone")
        compose.onNodeWithText("Disconnect").performClick()
        compose.waitUntil(10_000) { remote.control.view.value.device == null && !remote.control.away.value }
        tablet.close()
    }

    @Test fun `the notification is asked for when it is turned on, and refused it goes on all the same`() {
        shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(false)
        answer = false
        open()
        assertEquals("nothing before it is turned on", emptyList<String>(), asked)
        switch(); serving()
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked)
        assertTrue(remote.control.on.value)
        compose.onNodeWithText(text(R.string.remote_quiet)).assertExists()
    }

    @Test fun `the microphone is asked for with its reason, and only by whoever wants the unit back by itself`() {
        shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(true)
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        answer = false
        open(); switch(); serving()
        assertEquals("turning it on asks for no microphone", emptyList<String>(), asked)
        compose.onNodeWithText(text(R.string.remote_always_ask)).assertExists()
        compose.onNodeWithText(text(R.string.remote_always_allow)).performScrollTo().performClick()
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), asked)
        // refused: the app's own page is what is left, and it goes on all the same
        compose.onNodeWithText(text(R.string.remote_permissions)).assertExists()
        assertTrue(remote.control.on.value)
    }

    @Test fun `with the microphone allowed the window says what to choose when the cable goes back in`() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        remote.turn(true); serving(); open()
        compose.onNodeWithText(text(R.string.remote_always)).assertExists()
        compose.onNodeWithText(text(R.string.remote_always_allow)).assertDoesNotExist()
    }

    @Test fun `with the local network refused it is not turned on, says why, and can be tried again`() {
        shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(true)
        answer = false
        // Android 17's own question, which Robolectric's Androids here do not have
        var allowed = false; var times = 0
        compose.setContent { Shown { PhoneRemoteDialog(remote, access = { told -> br.app.hxpad.platform.NetworkAccess({ allowed }, { times++; allowed = answer; told(answer) }) }) {} } }
        assertEquals("nothing before it is turned on", 0, times)
        switch(); assertEquals(1, times)
        Thread.sleep(300); assertFalse(remote.control.on.value)
        compose.onNode(isToggleable()).assertIsOff()
        compose.onNodeWithText(text(R.string.remote_no_network)).assertExists()
        shoot("remote-no-network-phone")
        compose.onNodeWithText(text(R.string.remote_permissions)).performScrollTo().performClick()
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity?.action)
        answer = true
        switch(); serving()
        compose.onNodeWithText(text(R.string.remote_no_network)).assertDoesNotExist()
    }

    @Test fun `the battery's own screen is offered and never opened by itself`() {
        shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(true)
        open(); switch(); serving()
        assertEquals(emptyList<String>(), asked)
        generateSequence { shadowOf(app).nextStartedActivity }.toList().let { assertEquals(emptyList<Any>(), it) }
        compose.onNodeWithText(text(R.string.remote_battery_open)).performScrollTo().performClick()
        assertEquals(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, shadowOf(app).nextStartedActivity?.action)
    }

    @Test fun `the menu's place opens it`() {
        var opened = 0
        val model = HxViewModel(RuntimeEnvironment.getApplication())
        compose.setContent { Shown { App(model, {}, {}, {}, {}, onRemote = { opened++ }) } }
        compose.onNodeWithText(text(R.string.remote_control)).performScrollToOrStay().performClick()
        assertEquals(1, opened)
    }
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performScrollToOrStay() = also { if (compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty()) runCatching { it.performScrollTo() } }

    private companion object { const val CODE = "0123A-BCDEF-GHJKM-NPQRS-TVWXY" }
}
