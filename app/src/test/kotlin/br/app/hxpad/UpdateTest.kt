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

    /** A session through a bridge that says this version of itself; the published one is 0.1.350. */
    private fun through(says: String, work: (HxViewModel) -> Unit) {
        server.createContext("/b.json") { x -> val b = """{"versionCode": 350, "versionName": "0.1.350", "notes": []}""".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        val vm = HxViewModel(app).quick()           // each is another start of the app
        vm.updater.versionUrl = "http://127.0.0.1:1/v.json"; vm.updater.bridgeUrl = "http://127.0.0.1:${server.address.port}/b.json"
        val unit = br.app.hxpad.core.FakeUnit()
        val code = br.app.hxpad.core.PairingCode.random()
        val bridge = br.app.hxpad.core.BridgeServer(code, { unit.again(); unit }, { }, version = says)
        try {
            vm.connectBridge(Bridges.Bridge("made up", "127.0.0.1", bridge.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text))
            until("connected") { vm.state.value.link == Link.Connected }
            work(vm)
        } finally { vm.lend(); bridge.close(); server.removeContext("/b.json") }
    }

    @Test fun `an older bridge is told of once a day, one that never told its version too, and a current one never`() {
        through("0.1.343") { vm ->
            until("told") { vm.state.value.bridgeUpdate?.let { it.running to it.published } == "0.1.343" to "0.1.350" }
            vm.closeBridgeUpdate()
        }
        through("0.1.343") { vm -> Thread.sleep(700); assertNull("already said today", vm.state.value.bridgeUpdate) }
        app.getSharedPreferences("update", 0).edit().clear().commit()
        through("0.1.350") { vm -> Thread.sleep(700); assertNull(vm.state.value.bridgeUpdate) }
        through("development") { vm -> Thread.sleep(700); assertNull(vm.state.value.bridgeUpdate) }
        through("") { vm -> until("an old one, by its silence") { vm.state.value.bridgeUpdate?.let { it.running to it.published } == "" to "0.1.350" } }
    }

    /** The app meets a bridge of another protocol. */
    private fun apart(speaks: Int): HxViewModel {
        val vm = HxViewModel(app)
        vm.updater.versionUrl = "http://127.0.0.1:${server.address.port}/v.json"
        val code = br.app.hxpad.core.PairingCode.random()
        val bridge = br.app.hxpad.core.BridgeServer(code, { error("no unit is opened") }, { }, speaks = speaks)
        try {
            vm.connectBridge(Bridges.Bridge("made up", "127.0.0.1", bridge.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text))
            until("refused") { vm.state.value.link == Link.Failed }
        } finally { bridge.close() }
        return vm
    }

    @Test fun `a bridge too old for the app says so as it connects, each time, and how to update it`() {
        repeat(2) {
            val vm = apart(0)
            assertEquals(app.getString(R.string.net_err_bridge_old), vm.state.value.error)
            until("the window") { vm.state.value.bridgeUpdate?.needed == true }
            assertNull("the app is not the old one", vm.state.value.update)
            vm.closeBridgeUpdate(); assertNull(vm.state.value.bridgeUpdate)
        }
    }

    @Test fun `an app too old for the bridge says so as it connects, and offers its update though it was put off`() {
        AppUpdater(app).decline(999999)
        val vm = apart(4)
        assertEquals(app.getString(R.string.net_err_app_old), vm.state.value.error)
        until("offered") { vm.state.value.update is UpdateOffer.Available }
        assertNull(vm.state.value.bridgeUpdate)
    }

    /** A bridge that can be updated from the app: `new` is served on the same port once the old one is gone. */
    private fun updating(fails: String?, /** the link drops before it is told how it ended */ drops: Boolean = false): HxViewModel {
        server.createContext("/b.json") { x -> val b = """{"versionCode": 350, "versionName": "0.1.350", "notes": []}""".toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        val vm = HxViewModel(app).quick()
        vm.updater.versionUrl = "http://127.0.0.1:1/v.json"; vm.updater.bridgeUrl = "http://127.0.0.1:${server.address.port}/b.json"
        val unit = br.app.hxpad.core.FakeUnit(); val code = br.app.hxpad.core.PairingCode.random(); val here = listOf(InetAddress.getLoopbackAddress())
        val all = java.util.concurrent.CopyOnWriteArrayList<br.app.hxpad.core.BridgeServer>()
        var port = 0; var tries = 0
        val old = br.app.hxpad.core.BridgeServer(code, { unit.again(); unit }, { }, version = "0.1.343", updater = br.app.hxpad.core.BridgeUpdater({ assertTrue("the session is over first", unit.closed); if (drops) { all[0].cut(); Thread.sleep(500) }; if (tries++ == 0) fails else null }) {
            kotlin.concurrent.thread { all[0].close(); Thread.sleep(700); all += br.app.hxpad.core.BridgeServer(code, { unit.again(); unit }, { }, version = "0.1.350").also { it.listen(here, port) } }
        })
        all += old; port = old.listen(here, 0); ends += { all.forEach { it.close() } }
        vm.connectBridge(Bridges.Bridge("made up", "127.0.0.1", port, code.text))
        until("offered") { vm.state.value.bridgeUpdate?.able == true }
        vm.updateBridge()
        assertEquals(BridgeUpdate.Step.WORKING, vm.state.value.bridgeUpdate?.step)
        vm.closeBridgeUpdate(); assertEquals("not closed while it works", BridgeUpdate.Step.WORKING, vm.state.value.bridgeUpdate?.step)
        return vm
    }
    private val ends = ArrayList<() -> Unit>()
    @After fun endBridges() { ends.forEach { it() } }

    @Test fun `the bridge is updated from the app, which connects again by itself`() {
        val vm = updating(null)
        until("back on the new one") { vm.state.value.bridgeUpdate == null }
        assertEquals(Link.Connected, vm.state.value.link)
        Thread.sleep(1200); assertNull("the new one is current", vm.state.value.bridgeUpdate)
        vm.lend()
    }

    @Test fun `a bridge that could not update goes on as it was, and the app says so`() {
        val vm = updating("no internet")
        until("told") { vm.state.value.bridgeUpdate?.step == BridgeUpdate.Step.FAILED }
        until("connected again") { vm.state.value.link == Link.Connected }
        Thread.sleep(1200); assertEquals(BridgeUpdate.Step.FAILED, vm.state.value.bridgeUpdate?.step)
        vm.updateBridge()
        until("the second try") { vm.state.value.bridgeUpdate == null }
        assertEquals(Link.Connected, vm.state.value.link)
        vm.lend()
    }

    @Test fun `a link lost during the update is no failure when the bridge comes back newer`() {
        val vm = updating(null, drops = true)
        until("back on the new one") { vm.state.value.bridgeUpdate?.step != BridgeUpdate.Step.WORKING }
        assertNull(vm.state.value.bridgeUpdate); assertEquals(Link.Connected, vm.state.value.link)
        vm.lend()
    }

    @Test fun `a bridge too old that cannot update itself leaves the steps on the screen`() {
        val code = br.app.hxpad.core.PairingCode.random()
        val bridge = br.app.hxpad.core.BridgeServer(code, { error("no unit is opened") }, { }, speaks = 0); ends += { bridge.close() }
        vm.connectBridge(Bridges.Bridge("made up", "127.0.0.1", bridge.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text))
        until("asked") { vm.state.value.bridgeUpdate?.needed == true && vm.state.value.link == Link.Failed }
        vm.updateBridge()
        until("told") { vm.state.value.bridgeUpdate?.step == BridgeUpdate.Step.FAILED }
        Thread.sleep(2500)
        val u = vm.state.value.bridgeUpdate!!
        assertEquals(BridgeUpdate.Step.FAILED, u.step); assertEquals(R.string.bridge_update_cannot, u.why); assertFalse(u.able)
    }

    @Test fun `the window about a bridge does not follow into another session`() {
        through("0.1.343") { vm ->
            until("told") { vm.state.value.bridgeUpdate != null }
            // another bridge, which is up to date
            val code = br.app.hxpad.core.PairingCode.random(); val unit = br.app.hxpad.core.FakeUnit()
            val other = br.app.hxpad.core.BridgeServer(code, { unit.again(); unit }, { }, version = "0.1.350"); ends += { other.close() }
            vm.connectOffered(Bridges.Bridge("another", "127.0.0.1", other.listen(listOf(InetAddress.getLoopbackAddress()), 0), code.text))
            until("on the other") { vm.state.value.link == Link.Connected && vm.bridge?.name == "another" }
            Thread.sleep(1000); assertNull(vm.state.value.bridgeUpdate)
        }
    }

    @Test fun `the window about the bridge says what to do with each`() {
        val did = ArrayList<String>()
        val shown = androidx.compose.runtime.mutableStateOf(BridgeUpdate("0.1.343", "0.1.350", able = true))
        compose.setContent { BridgeUpdateDialog(shown.value, { did += "update" }, { did += "how" }, { did += "close" }) }
        compose.onNodeWithText("Atualizar").performClick()
        captureScreenRoboImage("build/pictures/bridge-update-here.png")
        shown.value = BridgeUpdate("", "0.1.350")
        compose.onNodeWithText("Ver passo a passo").performClick()
        captureScreenRoboImage("build/pictures/bridge-update.png")
        shown.value = BridgeUpdate("", "", needed = true)
        compose.onNodeWithText("não funciona com esta versão", substring = true).assertExists()
        compose.onNodeWithText("Atualizar").performClick()
        captureScreenRoboImage("build/pictures/bridge-update-needed.png")
        shown.value = shown.value.copy(step = BridgeUpdate.Step.FAILED)
        compose.onNodeWithText("Ver passo a passo").performClick()
        compose.onNodeWithText("Tentar de novo").performClick()
        captureScreenRoboImage("build/pictures/bridge-update-failed.png")
        shown.value = shown.value.copy(step = BridgeUpdate.Step.WORKING)
        compose.onNodeWithText("Agora não").assertDoesNotExist()
        assertEquals(listOf("update", "how", "update", "how", "update"), did)
    }
}
