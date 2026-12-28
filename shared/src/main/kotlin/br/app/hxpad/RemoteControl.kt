package br.app.hxpad

import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Starter
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import br.app.hxpad.bridge.gui.BridgeKeeper
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.platform.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Why the remote control cannot be turned on now. */
enum class Blocked {
    /** nothing on this device's own USB */
    NO_UNIT,
    /** the unit here is reached through another device: two that point at each other would never end */
    ELSEWHERE,
    /** "Try without a unit" */
    DEMO,
}

/** What a device sees it as, in the window and in a terminal alike: HXpad, and no version of the Bridge. */
internal fun BridgeOptions.named() = copy(title = "HXpad", says = "HXpad.${BuildConfig.VERSION_NAME}")

/**
 * The unit on this device's USB, edited from another one: what the HXpad Bridge does, inside HXpad, on a computer (with the Bridge's own
 * code, port and pairing: a device paired with that computer's Bridge goes on as it was) and on a phone or tablet. Off until the user
 * turns it on, and then as they left it.
 *
 * One editor has the unit at a time. This app lets it go when a device asks for it ([lend]) and has it back when the device leaves
 * ([takeBack]), or when the user takes it. A device is refused while this app is at work on the unit ([busy]): that is not cut short.
 *
 * It gives what is on this device's own USB and nothing else, so it is turned on only with an HX Stomp there. Left on, it waits for one:
 * nobody is listened to until it is there, nor once it has been gone for some time.
 */
class RemoteControl(
    private val kept: Store,
    private val busy: () -> Boolean,
    private val lend: () -> Unit,
    private val takeBack: () -> Unit,
    options: BridgeOptions,
    /** whether an HX Stomp is on this device's own USB; null when the system does not tell */
    private val unitHere: () -> Boolean?,
    /** what else keeps it from being turned on: the unit edited here is another device's, or a demonstration's */
    private val barred: () -> Blocked? = { null },
    /** how long a unit that left the USB is waited for before nobody is listened to any more: a stage's power that blinked is back by then */
    awayMs: Long = AWAY_MS,
    addresses: (() -> List<java.net.InetAddress>)? = null,
    /** a device whose Wi-Fi failed for a moment comes back to the unit as it left it: this app waits so long before it takes it */
    private val graceMs: Long = 4000,
    /** whether what is there is a unit a firmware can be sent to and no more: in its updater, or in the processor's own loader. It is served, so that an install cut half way can be done again */
    private val recovering: () -> Boolean = { false },
    /** the system's own way to serve; what it is given is called before the unit is opened, or, with true, before a firmware's install */
    starter: (lend: (install: Boolean) -> Unit) -> Starter,
) : AutoCloseable {
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-remote").apply { isDaemon = true } }
    private val _on = MutableStateFlow(kept.getBoolean(ON, false))
    val on = _on.asStateFlow()
    private val _view = MutableStateFlow(ViewState())
    val view: StateFlow<ViewState> = _view.asStateFlow()
    private val _away = MutableStateFlow(false)
    /** the unit is with a device, or a firmware one sent is being installed: this app has nothing to edit */
    val away = _away.asStateFlow()

    private val _blocked = MutableStateFlow<Blocked?>(null)
    /** why it cannot be turned on; followed while it is on, or somebody looks */
    val blocked = _blocked.asStateFlow()
    @Volatile private var lastId = ""
    /** what this device is, or was a moment ago, on the network: never a place for itself to go to */
    val id: String get() { keeper.running?.let { lastId = it.code.id }; return lastId }

    private val keeper = BridgeKeeper(options.named(), starter(::lendNow), { change -> _view.update(change) }, title = "HXpad, remote control", addresses = addresses, held = ::held, awayMs = awayMs)
    private val gate = Any()
    private var freeSince = 0L      // under the gate; 0: somebody has it
    private var hurry = false       // under the gate: the user asked for it back

    init {
        worker.execute { look() }
        if (_on.value) worker.execute(keeper::serve)
        worker.scheduleWithFixedDelay({ if (_on.value) keeper.look() }, 5, 5, TimeUnit.SECONDS)
        worker.scheduleWithFixedDelay({ watch(); if (_on.value || _blocked.subscriptionCount.value > 0) look() }, WATCH_MS, WATCH_MS, TimeUnit.MILLISECONDS)
    }

    private fun blockedNow(): Blocked? = barred() ?: Blocked.NO_UNIT.takeIf { unitHere() == false }

    /** nothing here to serve; a demonstration does not count: it is left when a device asks for the unit */
    private fun held() = unitHere() == false && !recovering() || barred() == Blocked.ELSEWHERE

    /** Whether it can be on now; one that waits begins as soon as the unit is there. */
    private fun look() {
        _blocked.value = blockedNow()
        if (_on.value && _view.value.waiting && !held()) keeper.look()
    }

    /** On the thread of the device that asks for the unit, or of the install. */
    private fun lendNow(install: Boolean) = synchronized(gate) {
        // asked again and again while the cable is out, this app is left in peace
        // (a firmware's install begins with a unit in its updater too, which is none to talk to: the installer looks for itself)
        if (!install && unitHere() == false) throw UsbFailure(UnitProblem.ABSENT, NONE)
        if (_away.value) { freeSince = 0; hurry = false; return }
        if (busy()) throw ProtocolException(AT_WORK)
        // the unit is not let go in time; this app has it again then
        try { lend() } catch (e: Exception) { throw ProtocolException(AT_WORK).initCause(e) }
        freeSince = 0; hurry = false
        _away.value = true
        UnitWork.away.value = true
    }

    private val used get() = keeper.running?.let { it.connected != null || it.installing } == true

    /** The unit comes back here when nobody has it. It looks, rather than wait to be told: whatever way a device went, this sees it. */
    private fun watch() = synchronized(gate) {
        if (!_away.value) return
        if (used) { freeSince = 0; return }
        val now = System.nanoTime() / 1_000_000
        if (freeSince == 0L) freeSince = now
        if (!hurry && _on.value && now - freeSince < graceMs) return
        hurry = false; freeSince = 0
        _away.value = false
        UnitWork.away.value = false
        takeBack()
    }

    fun set(on: Boolean) {
        worker.execute {
            if (on == _on.value) return@execute
            if (on) { _blocked.value = blockedNow(); if (_blocked.value != null) return@execute }
            if (!on && keeper.running?.holdInstalls() == false) return@execute        // a firmware on its way is seen to its end
            // kept first: the program may be ended as soon as it is off. On a computer a full disk throws here, and it is on or off all the same
            runCatching { kept.edit().putBoolean(ON, on).apply() }
            _on.value = on
            if (on) { _view.value = ViewState(); keeper.serve() } else { keeper.stop(); _view.value = ViewState() }
        }
    }

    /** Another code: every device paired with this computer needs it then. */
    fun newCode() { worker.execute { if (_on.value) keeper.newCode() } }

    /** "Take back the HX Stomp": the device is sent away. Nothing happens over a firmware's install. */
    fun useHere() { worker.execute { if (keeper.running?.installing != true) { synchronized(gate) { hurry = true }; keeper.running?.disconnect() } } }

    val installing get() = keeper.running?.installing == true

    /** The end of the program; false, and nothing changes, over a firmware's install. */
    fun end(): Boolean { if (keeper.running?.holdInstalls() == false) return false; close(); return true }

    override fun close() {
        worker.shutdownNow()
        worker.awaitTermination(5, TimeUnit.SECONDS)
        keeper.stop()
        if (_away.value) UnitWork.away.value = false
    }

    internal companion object {
        /** where it is kept whether it is on */
        const val ON = "on"
        private const val WATCH_MS = 500L
        const val AWAY_MS = 120_000L
        const val AT_WORK = "HXpad there is at work on the unit: try again when it ends"        // known by its words: core's NoUnit
        const val NONE = "no HX Stomp on USB"
    }
}
