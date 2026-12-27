package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.BridgeListener
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Config
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.core.BridgeUpdater
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.PairingCode
import java.io.OutputStream
import java.io.PrintStream
import java.net.NetworkInterface

/**
 * Keeps a bridge up for a program with a window: the HXpad Bridge's (BridgeApp) and the remote control of HXpad on a computer.
 * One that could not start is tried again at each [look], and one whose address the computer lost is started anew. What happens
 * comes as changes of the [ViewState] the window is drawn from. Everything here but [running] is called from one thread, the
 * program's own for this.
 */
class BridgeKeeper(
    private val options: BridgeOptions,
    /** hands a change on to the screen's thread, and returns */
    private val tell: ((ViewState) -> ViewState) -> Unit,
    private val updater: BridgeUpdater? = null,
    /** called before the unit is opened for a device or an install: whatever else in this program has it lets it go, or throws why not */
    private val lend: () -> Unit = {},
    /** the program's name, in what it prints */
    private val title: String = "HXpad Bridge",
    private val presence: (() -> Boolean?)? = null,
) {
    @Volatile var running: BridgeCommand.Running? = null
        private set
    private var renew = options.newCode
    /** the last start failed: the next tries say nothing on the output, which would fill a log with one line every few seconds */
    private var failing = false
    private val order = Any()
    private var generation = 0

    fun serve() {
        // what the bridge before this one still had to say is not this one's: it is dropped, under the lock that keeps the order
        val mine = synchronized(order) { ++generation }
        val listener = object : BridgeListener {
            private fun say(change: (ViewState) -> ViewState) = synchronized(order) { if (mine == generation) tell(change) }
            override fun device(who: String?) = say { it.device(who) }
            override fun unit(failure: Exception?) = say { it.opened(failure) }
            override fun presence(unit: UnitPresence) = say { it.presence(unit) }
            override fun installing(on: Boolean) = say { it.copy(installing = on) }
            override fun failed(problem: StartProblem) = say { it.failed(problem) }
        }
        try {
            if (renew) { Config.save(Config.codeFile(options.config), PairingCode.random()); renew = false }      // once, however many tries
            val out = if (failing) PrintStream(OutputStream.nullOutputStream()) else System.out
            val started = BridgeCommand.start(options.copy(newCode = false, hideCode = true), out, presence, listener, updater, lend)
            if (failing && started != null) println("$title: serving on ${started.address} port ${started.port}")
            failing = started == null
            if (started == null) return
            running = started
            val serving = Serving(started.address, started.port, started.port == BridgeWire.PORT, started.code.text, started.link)
            tell { it.copy(serving = serving, start = null) }
        } catch (e: Exception) {
            if (!failing) println("$title: could not start: $e")
            failing = true
            tell { it.failed(StartProblem.Other(e.message ?: e.toString())) }
        }
    }

    fun stop() {
        val was = running ?: return
        running = null
        was.close()
    }

    fun restart() {
        stop()
        synchronized(order) { generation++; tell { ViewState(hidden = it.hidden, newer = it.newer, prepare = it.prepare) } }
        serve()
    }

    /** Another code, which turns away every device that had this one. False, and nothing changes, over a firmware's install. */
    fun newCode(): Boolean {
        if (running?.holdInstalls() == false) return false
        renew = true
        restart()
        return true
    }

    fun look() {
        try {
            val now = running
            if (now == null) { serve(); return }
            if (options.bind != null) return
            if (now.addresses.any { NetworkInterface.getByInetAddress(it) != null }) return
            if (now.connected != null || now.installing) return
            println("$title: this computer no longer has ${now.address}; starting again")
            restart()
        } catch (e: Exception) {
            println("$title: $e")     // the next look tries again
        }
    }
}
