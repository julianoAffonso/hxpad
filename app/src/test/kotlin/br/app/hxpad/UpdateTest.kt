@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** The app's own update: when it is looked for, when its window waits, and what the window says while Android installs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pt-rBR-w360dp-h740dp-xhdpi", application = android.app.Application::class)
class UpdateTest {
    @get:Rule val compose = createComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val asked = AtomicInteger()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/v.json") { x -> asked.incrementAndGet(); val b = """{"versionCode": 999999, "versionName": "0.1.999999", "notes": []}""".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        start()
    }
    private val vm = HxViewModel(app).also { it.updater.versionUrl = "http://127.0.0.1:${server.address.port}/v.json" }
    private val offer get() = vm.state.value.update

    @After fun end() { server.stop(0); while (UnitWork.running.value > 0) UnitWork.end(); InstallResults.onEnded = {} }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10000
        while (!condition()) { if (System.currentTimeMillis() > end) fail("never happened: $what"); Thread.sleep(10) }
    }
    private fun settle() { Thread.sleep(400) }

    @Test fun `an app signed by another key is told apart, and its window says what to do`() {
        assertFalse(sameSigner(setOf("a"), setOf("b")))
        assertTrue(sameSigner(setOf("a", "b"), setOf("b")))
        assertTrue("what cannot be read is left to Android", sameSigner(emptySet(), setOf("b")) && sameSigner(setOf("a"), emptySet()))
        compose.setContent { UpdateDialog(UpdateOffer.OtherSigner, {}, {}, {}, {}) }
        compose.onNodeWithText("Desinstale-o", substring = true).assertExists()
    }

    @Test fun `coming back to the app looks for a new version`() {
        vm.cameToFront()
        until("offered") { offer is UpdateOffer.Available }
        assertEquals(1, asked.get())
    }

    @Test fun `a window closed is not back at every return, and still answers when asked for`() {
        vm.cameToFront(); until("offered") { offer is UpdateOffer.Available }
        vm.closeUpdate(); vm.leftFront(); vm.cameToFront(); settle()
        assertNull(offer)
        vm.checkUpdate(byHand = true); until("offered by hand") { offer is UpdateOffer.Available }
    }

    @Test fun `a download moves its own bar and not the whole screen's state`() {
        server.createContext("/a.apk") { x -> x.sendResponseHeaders(200, 8L shl 20); x.responseBody.use { o -> repeat(128) { o.write(ByteArray(64 * 1024)); o.flush() } } }
        vm.updater.apkUrl = "http://127.0.0.1:${server.address.port}/a.apk"
        val states = java.util.Collections.synchronizedList(mutableListOf<UiState>())
        val watch = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        watch.launch { vm.state.collect { states += it } }
        vm.acceptUpdate()
        val going = offer as UpdateOffer.Downloading
        until("ended") { offer is UpdateOffer.Failed }        // it is no APK
        watch.cancel()
        assertEquals("the bar went to its end", 100, going.percent.value)
        assertTrue("${states.size} states for one download", states.size <= 3)
    }

    @Test fun `long work on the unit holds the update`() {
        assertFalse(UiState().working)
        assertTrue(UiState(backup = 0 to 126).working)
        assertTrue(UiState(backup = 0 to 126, restoring = true).working)
        assertTrue(UiState(reordering = true).working)
        assertTrue(UiState(importing = "4x12").working)
        UnitWork.begin(); UnitWork.begin(); UnitWork.end()
        assertEquals("one of the two still runs", 1, UnitWork.running.value)
        UnitWork.end(); UnitWork.end()
        assertEquals(0, UnitWork.running.value)
    }

    @Test fun `Android's no is told, and only about this session`() {
        val told = mutableListOf<Boolean>(); InstallResults.onEnded = { told += it }
        fun answer(status: Int, session: Int) = InstallResultReceiver().onReceive(app, Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(PackageInstaller.EXTRA_SESSION_ID, session))
        InstallResults.session = 7
        answer(PackageInstaller.STATUS_FAILURE_ABORTED, 6); assertEquals(emptyList<Boolean>(), told)
        answer(PackageInstaller.STATUS_FAILURE_ABORTED, 7); assertEquals(listOf(false), told)
        answer(PackageInstaller.STATUS_FAILURE_BLOCKED, 7); assertEquals(listOf(false, true), told)
        InstallResults.session = InstallResults.NO_SESSION
    }

    @Test fun `only a Samsung has Auto Blocker's screen`() {
        assertFalse(AutoBlocker.available(app))
        val screen = ComponentName("com.samsung.android.rampart", "Screen")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(screen)
            addIntentFilterForActivity(screen, IntentFilter(AutoBlocker.screen.action).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
        assertTrue(AutoBlocker.available(app))
    }

    private fun shot(name: String) = captureScreenRoboImage((System.getProperty("pictures.dir") ?: "build/outputs/pictures") + "/$name.png")
    private val apk = File("hxpad.apk")

    @Test fun `the downloaded update offers the Samsung screen`() {
        var opened = false
        compose.setContent { Themed { UpdateDialog(UpdateOffer.Ready(apk), {}, {}, {}, {}, onAutoBlocker = { opened = true }) } }
        shot("update-ready-samsung")
        compose.onNodeWithText("Abrir o Bloqueador automático").performClick()
        assertTrue(opened)
    }

    @Test fun `without Auto Blocker nothing is said of it`() {
        compose.setContent { Themed { UpdateDialog(UpdateOffer.Ready(apk), {}, {}, {}, {}) } }
        compose.onNodeWithText("Abrir o Bloqueador automático").assertDoesNotExist()
    }

    @Test fun `installing says so and has nothing to tap`() {
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { UpdateDialog(UpdateOffer.Installing(apk), {}, {}, {}, {}) } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Instalar").assertDoesNotExist()
        compose.onNodeWithText("Instalando a atualização", substring = true).assertExists()
        shot("update-installing")
    }

    @Test fun `an install Android says nothing of can be asked for again`() {
        var again = false
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { UpdateDialog(UpdateOffer.Installing(apk), {}, {}, {}, {}, onQuiet = { again = true }) } }
        compose.mainClock.advanceTimeBy(INSTALL_QUIET_MS - 1000)
        compose.onNodeWithText("Tentar de novo").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(2000)
        shot("update-installing-quiet")
        compose.onNodeWithText("Tentar de novo").performClick()
        assertTrue(again)
    }
}
