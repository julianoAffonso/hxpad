@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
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
