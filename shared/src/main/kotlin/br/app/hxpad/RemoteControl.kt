package br.app.hxpad

import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Starter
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

/** What a device sees it as, in the window and in a terminal alike: HXpad, and no version of the Bridge. */
internal fun BridgeOptions.named() = copy(title = "HXpad", says = "HXpad.${BuildConfig.VERSION_NAME}")

/**
 * The unit on this device's USB, edited from another one: what the HXpad Bridge does, inside HXpad, on a computer (with the Bridge's own
 * code, port and pairing: a device paired with that computer's Bridge goes on as it was) and on a phone or tablet. Off until the user
 * turns it on, and then as they left it.
 *
 * One editor has the unit at a time. This app lets it go when a device asks for it ([lend]) and has it back when the device leaves
 * ([takeBack]), or when the user takes it. A device is refused while this app is at work on the unit ([busy]): that is not cut short.
 */
class RemoteControl(
    private val kept: Store,
    private val busy: () -> Boolean,
    private val lend: () -> Unit,
    private val takeBack: () -> Unit,
    options: BridgeOptions,
    /** what a device refused over work here is told this one is */
    private val here: String = "the computer",
    addresses: (() -> List<java.net.InetAddress>)? = null,
    /** a device whose Wi-Fi failed for a moment comes back to the unit as it left it: this app waits so long before it takes it */
    private val graceMs: Long = 4000,
    /** the system's own way to serve; what it is given is called before the unit is opened */
    starter: (lend: () -> Unit) -> Starter,
) : AutoCloseable {
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-remote").apply { isDaemon = true } }
    private val _on = MutableStateFlow(kept.getBoolean(ON, false))
    val on = _on.asStateFlow()
    private val _view = MutableStateFlow(ViewState())
    val view: StateFlow<ViewState> = _view.asStateFlow()
    private val _away = MutableStateFlow(false)
    /** the unit is with a device, or a firmware one sent is being installed: this app has nothing to edit */
    val away = _away.asStateFlow()

    private val keeper = BridgeKeeper(options.named(), starter(::lendNow), { change -> _view.update(change) }, title = "HXpad, remote control", addresses = addresses)
    private val gate = Any()
    private var freeSince = 0L      // under the gate; 0: somebody has it
    private var hurry = false       // under the gate: the user asked for it back

    init {
        if (_on.value) worker.execute(keeper::serve)
        worker.scheduleWithFixedDelay({ if (_on.value) keeper.look() }, 5, 5, TimeUnit.SECONDS)
        worker.scheduleWithFixedDelay(::watch, WATCH_MS, WATCH_MS, TimeUnit.MILLISECONDS)
    }

    /** On the thread of the device that asks for the unit, or of the install. */
    private fun lendNow() = synchronized(gate) {
        if (_away.value) { freeSince = 0; hurry = false; return }
        if (busy()) throw ProtocolException("HXpad on $here is at work on the unit: try again when it ends")
        lend()          // throws when the unit is not let go in time; this app has it again then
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
            if (!on && keeper.running?.holdInstalls() == false) return@execute        // a firmware on its way is seen to its end
            _on.value = on
            kept.edit().putBoolean(ON, on).apply()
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

    internal companion object { /** where it is kept whether it is on */ const val ON = "on"; private const val WATCH_MS = 500L }
}
