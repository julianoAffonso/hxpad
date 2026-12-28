package br.app.hxpad

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.deviceName
import br.app.hxpad.platform.kept
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.InetAddress
import kotlin.concurrent.thread

/**
 * The remote control of a phone or tablet: the unit on its USB, edited from another device. It belongs to the app and not to its screen,
 * which may be gone, or made again, while a device is connected: [RemoteService] keeps the app alive meanwhile. There is none until the
 * user opens its window, or left it on ([wanted]).
 */
internal class PhoneRemote(
    val app: Application,
    unit: ServedUnit = UsbUnit(app),
    addresses: () -> List<InetAddress> = { PhoneNetwork.addresses(app) },
    announcer: Announcer = NsdAnnouncer(app),
    options: BridgeOptions = BridgeOptions(updates = false, install = false, config = File(app.noBackupFilesDir, "remote")),
    graceMs: Long = 4000,
    awayMs: Long = RemoteControl.AWAY_MS,
) : AutoCloseable {
    private val prefs = app.kept(KEPT)
    /** the screen's model; null while there is no screen, and nothing here has the unit then */
    @Volatile private var model: HxViewModel? = null
    private val _refused = MutableStateFlow(prefs.getBoolean(REFUSED, false))
    /** Android did not let it go on without the app's screen, and it was turned off: said in its window until it is turned on again */
    val refused = _refused.asStateFlow()

    val control = RemoteControl(prefs, busy = { model?.occupied ?: (UnitWork.running.value > 0) }, lend = { model?.lendAway() }, takeBack = { model?.takeBack() },
        options = options, unitHere = unit::present, barred = { model?.barsRemote }, awayMs = awayMs, addresses = addresses, graceMs = graceMs) { letGo -> PhoneServer(unit, addresses, deviceName, announcer) { letGo(false) } }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    init { scope.launch { control.on.collect { if (it) keepUp() } } }

    fun turn(on: Boolean) { if (on) say(false); control.set(on) }

    /** The service, asked for while the app is seen: Android starts none for an app that is not. */
    fun keepUp() {
        if (!control.on.value) return
        runCatching { ContextCompat.startForegroundService(app, Intent(app, RemoteService::class.java)) }.onFailure { Log.w("hxpad", "the remote control's service did not start", it); if (!RemoteService.runs) refuse() }
    }

    /** With no service Android may end the app with a device connected: off, and said so, rather than there one moment and gone the next. */
    fun refuse() { say(true); control.set(false); RemoteService.tellStopped(app) }
    private fun say(refused: Boolean) { _refused.value = refused; prefs.edit().putBoolean(REFUSED, refused).apply() }

    /** The screen's model from now on: its session is the one that lets the unit go. */
    fun attach(m: HxViewModel) {
        model = m
        // this very device is not a place to go to
        m.bridgeFinder.own = { control.id }
        m.serves = { control.view.value.serving != null }
        // made in the very moment a device took the unit
        if (control.away.value && m.state.value.link != br.app.hxpad.Link.NoUnit) thread(name = "hx-lend") { runCatching { m.lend(); m.takeBack() } }
    }

    /** The screen is gone for good: its session may still be letting the unit go, and until it has it is asked for it. */
    fun detach(m: HxViewModel) { thread(name = "hx-detach") { m.awaitEnd(); synchronized(this) { if (model === m) model = null } } }

    override fun close() { scope.cancel(); control.close() }

    companion object {
        private const val KEPT = "remote"
        private const val REFUSED = "refused"
        private var made: PhoneRemote? = null

        /** Whether the user left it on. */
        fun wanted(app: Context) = app.kept(KEPT).getBoolean(RemoteControl.ON, false)

        @Synchronized fun of(app: Application): PhoneRemote = made?.takeIf { it.app === app } ?: put(PhoneRemote(app))
        /** This one from now on, in the last one's place. */
        @Synchronized internal fun put(remote: PhoneRemote): PhoneRemote { made?.takeIf { it !== remote }?.close(); made = remote; return remote }
        @Synchronized internal fun forget() { made?.close(); made = null }
    }
}
