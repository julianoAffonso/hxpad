@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createComposeRule
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.PairingCode
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Connect over the network" drawn with no device, and what the app reads of an address and of a bridge's link. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-mdpi", application = android.app.Application::class)
class BridgePictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val code = "0123A-BCDEF-GHJKM-NPQRS-TVWXY"

    /** At a tablet's size, with a bridge the network announces; at a phone's sizes it is drawn with the other windows that have a field (DialogPictures). */
    @Test fun connectTablet() {
        val model = HxViewModel(RuntimeEnvironment.getApplication())
        model.bridges.remember(Bridges.Bridge("HXpad bridge (studio)", "192.168.0.10", BridgeWire.PORT, code))
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { NetConnect(model) {} } } }
        // Robolectric's device declares no camera, as some tablets that have one: the button is there all the same
        assertFalse(RuntimeEnvironment.getApplication().packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY))
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.qr_scan)).assertIsDisplayed()
        compose.waitForIdle()
        model.bridgeFinder.found.value = listOf(BridgeFinder.Found("HXpad bridge (pedalboard)", "192.168.0.31", 4300, "0a1b2c3d4e5f"))      // as the network would
        compose.waitForIdle()
        captureScreenRoboImage("$dir/net-connect-tablet.png")
    }

    @Test fun aCodePrintedOnABoardFindsItOnTheHouseNetwork() {
        val printed = Bridges.fromLink(Uri.parse("hxpad://bridge?a=192.168.4.1&c=$code"))!!
        val other = BridgeFinder.Found("another", "192.168.0.8", 4246, "0a1b2c3d4e5f"); val nameless = BridgeFinder.Found("no id", "192.168.0.9", 4246, "")
        assertEquals("not here: its own network", printed, whereItIs(printed, listOf(other, nameless)))
        val here = BridgeFinder.Found("HXpad bridge (ESP32)", "192.168.0.31", 4300, PairingCode.parse(code)!!.id)
        assertEquals(Bridges.Bridge("HXpad bridge (ESP32)", "192.168.0.31", 4300, code), whereItIs(printed, listOf(other, nameless, here)))
    }

    /** A paired device is one tap away on the first screen, at the address the network says now; with none paired there is no such button. */
    @Test fun theLastPairedIsOneTapAway() {
        val model = HxViewModel(RuntimeEnvironment.getApplication())
        val asked = mutableListOf<Bridges.Bridge>()
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Waiting(UiState(link = Link.NoUnit), {}, {}, {}, onRemote = {}, onDemo = {}, last = lastPaired(model), onLast = { asked += it }) } } }
        fun button(name: String) = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.net_connect_last, name))
        button("HXpad Bridge").assertDoesNotExist()
        model.bridges.remember(Bridges.Bridge("the studio", "192.168.0.10", BridgeWire.PORT, "1123A-BCDEF-GHJKM-NPQRS-TVWXY"))
        model.bridges.remember(Bridges.Bridge("HXpad Bridge", "192.168.4.1", BridgeWire.PORT, code))
        compose.waitForIdle()
        button("the studio").assertDoesNotExist()
        model.bridgeFinder.found.value = listOf(BridgeFinder.Found("HXpad Bridge", "192.168.0.31", 4300, PairingCode.parse(code)!!.id))
        compose.waitForIdle()
        button("HXpad Bridge").performClick()
        assertEquals(listOf(Bridges.Bridge("HXpad Bridge", "192.168.0.31", 4300, code)), asked)
        captureScreenRoboImage("$dir/first-screen-paired.png")
    }

    /** It fits the lowest screens with every button in sight. */
    @Config(qualifiers = "w961dp-h480dp-mdpi") @Test fun theFirstScreenFitsLyingDown() {
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Waiting(UiState(link = Link.NoUnit), {}, {}, {}, onRemote = {}, onDemo = {}, last = Bridges.Bridge("HXpad Bridge", "h", 1, code)) } } }
        for (id in listOf(R.string.no_unit, R.string.retry, R.string.net_connect, R.string.remote_control, R.string.demo_try, R.string.about)) compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(id)).assertIsDisplayed()
        captureScreenRoboImage("$dir/first-screen-low.png")
    }

    /** The board is a project apart: said in one line, whose link opens its page. */
    @Config(qualifiers = "pt-rBR-w961dp-h528dp-mdpi") @Test fun theBoardIsSaidToBeAProjectApart() {
        val app = RuntimeEnvironment.getApplication()
        val model = HxViewModel(app)
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { NetConnect(model) {} } } }
        val line = compose.onNodeWithText(app.getString(R.string.net_board), substring = true)
        line.assertIsDisplayed()
        captureScreenRoboImage("$dir/connect-low.png")
        line.performFirstLinkClick()
        compose.waitForIdle()
        assertEquals(BOARD_PAGE, org.robolectric.Shadows.shadowOf(app).nextStartedActivity?.dataString)
    }

    /** The ESP32 board carries no sound and no firmware: the two are off, and why is said; a computer's bridge installs. */
    @Test fun whatTheBoardCannotDoIsOff() {
        assertEquals(listOf(true, false, false, false), listOf("ESP32.1", "0.1.660", "", null).map(::isBoard))
        var board by androidx.compose.runtime.mutableStateOf(true)
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { About(bridge = "192.168.0.31", board = board, onClose = {}) } } }
        fun said(id: Int) = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(id))
        said(R.string.about_board).performScrollTo().assertIsDisplayed()
        said(R.string.install_title).assertIsNotEnabled(); said(R.string.ram_trial).assertIsNotEnabled()
        board = false
        compose.waitForIdle()
        said(R.string.about_board).assertDoesNotExist(); said(R.string.install_title).assertIsEnabled()
    }

    /** The keyboard covers the button on a tablet lying down: its own key connects, and only with a whole code. */
    @Test fun theKeyboardConnects() {
        val model = HxViewModel(RuntimeEnvironment.getApplication())
        var closed = 0
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { NetConnect(model) { closed++ } } } }
        fun field(label: Int) = compose.onNode(androidx.compose.ui.test.hasSetTextAction() and hasText(RuntimeEnvironment.getApplication().getString(label)))
        field(R.string.net_address).performTextInput("127.0.0.1:1")
        field(R.string.net_code).performTextInput(code.dropLast(1)); field(R.string.net_code).performImeAction()
        compose.waitForIdle(); assertEquals("a code cut short goes nowhere", 0, closed)
        field(R.string.net_code).performTextInput("Y"); field(R.string.net_code).performImeAction()
        compose.waitForIdle(); assertEquals(1, closed)
    }

    @Test fun anAddressAsTyped() {
        assertEquals("192.168.0.10" to 4246, Bridges.address(" 192.168.0.10 "))
        assertEquals("192.168.0.10" to 4300, Bridges.address("192.168.0.10:4300"))
        assertEquals("macmini.local" to 4246, Bridges.address("macmini.local"))
        for (bad in listOf("", "192.168.0.10:", "192.168.0.10:0", "192.168.0.10:70000", "two words", "a/b", ":4246")) assertNull(bad, Bridges.address(bad))
    }

    @Test fun aBridgesLink() {
        val b = Bridges.fromLink(Uri.parse("hxpad://bridge?a=192.168.0.10:4300&c=$code"))!!
        assertEquals(Bridges.Bridge("192.168.0.10", "192.168.0.10", 4300, code), b)
        assertEquals("192.168.0.10:4300", b.address)
        assertEquals(PairingCode.parse(code)!!.id, b.id)
        assertEquals("192.168.0.10", Bridges.fromLink(Uri.parse("hxpad://bridge?a=192.168.0.10&c=${code.lowercase()}"))!!.address)
        for (bad in listOf("hxpad://tone3000?a=192.168.0.10&c=$code", "https://bridge?a=192.168.0.10&c=$code", "hxpad://bridge?a=192.168.0.10&c=SHORT", "hxpad://bridge?c=$code"))
            assertNull(bad, Bridges.fromLink(Uri.parse(bad)))
    }
}
