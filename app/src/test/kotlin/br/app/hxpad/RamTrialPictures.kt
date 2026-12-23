@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The screen that tries a firmware without installing it, drawn with no device: before a run, half way and stopped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-mdpi", application = android.app.Application::class)
class RamTrialPictures {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"

    private val files = mapOf(
        TrialFile.Image to (Uri.EMPTY to "my-build.hxf"), TrialFile.Stock to (Uri.EMPTY to "HX_Stomp_v3.80.0.hxf"),
        TrialFile.Loader to (Uri.EMPTY to "firmware-ramboot.dfu"), TrialFile.Hook to (Uri.EMPTY to "ramboot-hook.bin"),
    )

    private fun shoot(name: String, st: TrialState) {
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { TrialBody(st, onPick = {}, onClear = {}, onStart = {}, onCancel = {}) }
                }
            }
        }
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }

    @Test fun before() = shoot("ram-trial-tablet", TrialState(files = files))
    @Test fun sending() = shoot("ram-trial-tablet-sending", TrialState(files = files, busy = true, step = 3, progress = 0.4f, log = listOf("RAM loader v1: core 204 MHz, EMC 102 MHz")))
    @Test fun stopped() = shoot("ram-trial-tablet-stopped", TrialState(files = files, step = 1, end = TrialEnd.Failed, error = "the unit refused update mode (-3)"))
    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun phone() = shoot("ram-trial-phone-standing", TrialState(files = files - TrialFile.Hook))

    private fun install(name: String, st: InstallState, proven: Boolean, bridge: String? = null) {
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { InstallBody(st, {}, {}, {}, {}, proven, bridge) } } } }
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }
    private val hxf = Uri.EMPTY to "HX_Stomp_v3.80.0.hxf"
    @Config(qualifiers = "pt-rBR-w1280dp-h800dp-mdpi") @Test fun installChecked() = install("install-tablet-checked", InstallState(file = hxf, step = 3, end = InstallEnd.Checked), false)
    @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") @Test fun installHalf() = install("install-phone-half", InstallState(file = hxf, writing = true, step = 3, end = InstallEnd.Failed, error = "o aparelho parou de responder no USB", wrote = true), true)

    @Config(qualifiers = "pt-rBR-w1280dp-h800dp-mdpi") @Test fun installBridge() = install("install-tablet-bridge", InstallState(file = hxf, busy = true, writing = true, step = 3, progress = 0.4f), true, "192.0.2.10")
    @Config(qualifiers = "en-w360dp-h740dp-xhdpi") @Test fun installBridgeLost() = install("install-phone-bridge-lost", InstallState(file = hxf, writing = true, step = 3, end = InstallEnd.Failed, lost = true), true, "192.0.2.10")
    @Config(qualifiers = "pt-rBR-w1280dp-h800dp-mdpi") @Test fun installWarning() = install("install-tablet-warning", InstallState(file = hxf), true, "192.0.2.10")
    @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") @Test fun installWarningPhone() = install("install-phone-warning", InstallState(), true)
    @Config(qualifiers = "en-w360dp-h740dp-xhdpi") @Test fun installWarningEnglish() = install("install-phone-warning-en", InstallState(), true)
    @Test fun `the install is open, proven on a unit on 2026-12-23`() = org.junit.Assert.assertTrue(INSTALL_PROVEN)
}
