package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.BridgeListener
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Config
import br.app.hxpad.bridge.Running
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.Starter
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.PairingCode
import java.io.OutputStream
import java.io.PrintStream
import java.net.NetworkInterface

/**
 * Keeps a bridge up for a program that stays: the HXpad Bridge's window (BridgeApp) and HXpad's remote control, in its window and in
 * a terminal. How one is started is the system's part ([starter]); nothing here asks anything of a computer's own.
 * One that could not start is tried again at each [look], and one whose address the computer lost is started anew. What happens
 * comes as changes of the [ViewState] the window is drawn from. Everything here but [running] is called from one thread, the
 * program's own for this.
 */
class BridgeKeeper(
    private val options: BridgeOptions,
    private val starter: Starter,
    /** hands a change on to the screen's thread, and returns */
    private val tell: ((ViewState) -> ViewState) -> Unit,
    /** the program's name, in what it prints */
    private val title: String = "HXpad Bridge",
    /** where there is no window: how to reach it, with the code, is printed here at each start, and why it could not start only once */
    private val terminal: PrintStream? = null,
    /**
     * the addresses to serve at now, where a device goes from one network to another through the day (a phone): once they are others,
     * and nobody is connected, it starts anew. Null where only the loss of every address asks for that.
     */
    private val addresses: (() -> List<java.net.InetAddress>)? = null,
    /**
     * true while there is no unit to give: nothing is served until there is, and once it has been so for [awayMs], with nobody connected,
     * what was served ends. Null on the Bridge's own program, which serves with a unit or without.
     */
    private val held: (() -> Boolean)? = null,
    private val awayMs: Long = 0,
) {
    @Volatile var running: Running? = null
        private set
    private var renew = options.newCode
    /** since when there is no unit under what is served; 0: there is one */
    private var goneSince = 0L
    /** the last start failed: the next tries say nothing on the output, which would fill a log with one line every few seconds */
    private var failing = false
    private val order = Any()
    private var generation = 0

    /** Whether it waits for a unit; said when that changes. */
    private fun waits(): Boolean = (held?.invoke() == true).also { w -> tell { if (it.waiting == w) it else if (w) it.copy(waiting = true, start = null) else it.copy(waiting = false) } }

    fun serve() {
        if (held != null && waits()) return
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
            val out = if (terminal != null) Held(terminal, failing) else if (failing) PrintStream(Nowhere) else System.out
            val started = starter.start(options.copy(newCode = false, hideCode = terminal == null || options.hideCode), out, listener)
            if (started != null) (out as? Held)?.letGo()
            if (failing && started != null && terminal == null) println("$title: serving on ${started.address} port ${started.port}")
            failing = started == null
            if (started == null) return
            running = started
            val serving = Serving(started.address, started.port, started.port == BridgeWire.PORT, started.code.text, started.link)
            tell { it.copy(serving = serving, start = null) }
        } catch (e: Exception) {
            if (!failing) say("could not start: $e")
            failing = true
            tell { it.failed(StartProblem.Other(e.message ?: e.toString())) }
        }
    }

    private fun say(what: String) { if (terminal != null) terminal.println(what) else println("$title: $what") }

    fun stop() {
        val was = running ?: return
        running = null
        goneSince = 0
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
            if (held != null) {
                // a device that asks again and again meanwhile does not begin the wait anew: it only is not cut in the middle of asking
                if (now.installing || !held.invoke()) goneSince = 0
                else if (goneSince == 0L) goneSince = System.nanoTime()
                if (goneSince != 0L && now.connected == null && System.nanoTime() - goneSince > awayMs * 1_000_000) {
                    stop()
                    synchronized(order) { generation++; tell { ViewState(hidden = it.hidden, newer = it.newer, prepare = it.prepare) } }
                    waits()
                    return
                }
            }
            if (options.bind != null) return
            val new = addresses?.invoke()
            if (if (new != null) new.toSet() == now.addresses.toSet() else now.addresses.any { NetworkInterface.getByInetAddress(it) != null }) return
            if (now.connected != null || now.installing) return
            say(if (new == null) "this computer no longer has ${now.address}; starting again" else "the network is another; starting again")
            restart()
        } catch (e: Exception) {
            say("$e")     // the next look tries again
        }
    }
}

/** What a start prints, kept back while it is not known to be more than one more failure. */
private class Held(private val to: PrintStream, held: Boolean) : PrintStream(Nowhere) {
    private var kept: ArrayList<String>? = if (held) ArrayList() else null
    @Synchronized override fun println(x: String?) { kept?.add("$x") ?: to.println(x) }
    @Synchronized override fun println() = println("")
    @Synchronized fun letGo() { kept?.forEach(to::println); kept = null }
}

/** what is written there is gone; Java's own nullOutputStream is not on the older Androids */
private object Nowhere : OutputStream() { override fun write(b: Int) {}; override fun write(b: ByteArray, off: Int, len: Int) {} }
