package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure

/** Where the bridge is reached, once it listens. */
data class Serving(val address: String, val port: Int, val defaultPort: Boolean, val code: String, val link: String) {
    val shown: String get() = if (defaultPort) address else "$address:$port"
}

/** Why the unit did not open the last time an app asked for it. */
data class Failure(val problem: UnitProblem, val detail: String)

/** Everything the window and the icon are drawn from. Each thing the bridge tells makes the next one. */
data class ViewState(
    val serving: Serving? = null,
    val start: StartProblem? = null,
    val unit: UnitPresence? = null,
    val failure: Failure? = null,
    val device: String? = null,
    val installing: Boolean = false,
    /** `--hide-code`, until the person asks to see it */
    val hidden: Boolean = false,
    /** a newer version that is out */
    val newer: String? = null,
    /** it is being put in this one's place */
    val updating: Boolean = false,
    /** Windows gave the unit's interface 0 no driver: "Prepare Windows" is offered */
    val prepare: Boolean = false,
) {
    /** A unit plugged in or pulled out: what failed before is no longer known. */
    fun presence(p: UnitPresence) = copy(unit = p, failure = if (p == unit) failure else null)

    fun device(who: String?) = copy(device = who, failure = if (who != null) null else failure)

    fun opened(e: Exception?) = copy(
        failure = when {
            e == null -> null
            unit == UnitPresence.NONE -> null           // --no-usb: there is nothing to be wrong with
            else -> Failure((e as? UsbFailure)?.problem ?: UnitProblem.OTHER, e.message ?: e.toString())
        },
    )

    fun failed(p: StartProblem) = copy(start = p, serving = null, device = null, installing = false, unit = null, failure = null)
}

/** What the icon in the bar shows. */
enum class Mark { READY, CONNECTED, NO_UNIT, PROBLEM }

fun markOf(s: ViewState): Mark = when {
    s.start != null -> Mark.PROBLEM
    s.installing || s.device != null -> Mark.CONNECTED
    s.prepare -> Mark.PROBLEM
    s.failure != null || s.unit == UnitPresence.NO_LIBUSB -> Mark.PROBLEM
    s.unit == UnitPresence.ABSENT || s.unit == UnitPresence.NONE || s.unit == UnitPresence.UNKNOWN -> Mark.NO_UNIT
    else -> Mark.READY
}

enum class Tone { PLAIN, GOOD, BUSY, WARNING, ERROR }

/** The state in one line, and one sentence of what to do about it. */
data class Status(val line: String, val help: String, val tone: Tone)

fun statusOf(s: ViewState, t: Texts, os: Os): Status {
    when (val p = s.start) {
        StartProblem.NoNetwork -> return Status(t.noNetwork, t.noNetworkHelp, Tone.ERROR)
        is StartProblem.PortBusy -> return Status(t.portBusy(p.port), t.portBusyHelp, Tone.ERROR)
        is StartProblem.NoAddress -> return Status(t.noAddress(p.address), t.noAddressHelp, Tone.ERROR)
        is StartProblem.Other -> return Status(t.failed, p.message, Tone.ERROR)
        null -> {}
    }
    if (s.installing) return Status(t.installing, t.installingHelp, Tone.BUSY)
    if (s.updating) return Status(t.updating, t.updatingHelp, Tone.BUSY)
    s.device?.let { return Status(t.connected(it), t.connectedHelp, Tone.GOOD) }
    if (s.prepare) return Status(t.problem(UnitProblem.DRIVER), t.problemHelp(UnitProblem.DRIVER, os, ""), Tone.ERROR)
    s.failure?.let { return Status(t.problem(it.problem), t.problemHelp(it.problem, os, it.detail), if (it.problem == UnitProblem.ABSENT) Tone.WARNING else Tone.ERROR) }
    if (s.serving == null) return Status(t.starting, "", Tone.PLAIN)
    return when (s.unit) {
        null -> Status(t.starting, "", Tone.PLAIN)
        UnitPresence.PRESENT -> Status(t.ready, t.readyHelp, Tone.GOOD)
        UnitPresence.SIMULATED -> Status(t.readySimulated, t.readyHelp, Tone.GOOD)
        UnitPresence.ABSENT -> Status(t.noUnit, t.noUnitHelp, Tone.WARNING)
        UnitPresence.NONE -> Status(t.noUsbFlag, t.noUsbFlagHelp, Tone.WARNING)
        UnitPresence.NO_LIBUSB -> Status(t.problem(UnitProblem.NO_LIBUSB), t.problemHelp(UnitProblem.NO_LIBUSB, os, ""), Tone.ERROR)
        UnitPresence.UNKNOWN -> Status(t.unknown, t.unknownHelp, Tone.WARNING)
    }
}

/** What choosing an entry of the menu does. */
enum class Action { DISCONNECT, SHOW_CODE, START_WITH_COMPUTER, NEW_CODE, UPDATE, QUIT, PREPARE, SUCCESSOR }

/** The menu of the icon in the bar, as data: a line that only says something has no [action]. */
data class Entry(val text: String, val action: Action? = null, val checked: Boolean? = null, val separator: Boolean = false)

private val SEPARATOR = Entry("", separator = true)

/** Whether the person may ask for the newer version now: not over a firmware being installed. */
val ViewState.canUpdate get() = newer != null && !installing && !updating

fun menuOf(s: ViewState, t: Texts, os: Os, startsWithComputer: Boolean): List<Entry> = buildList {
    add(Entry(if (s.device != null && !s.installing) t.ready else statusOf(s, t, os).line))
    s.device?.let {
        add(Entry(t.connected(it)))
        if (!s.installing) add(Entry(t.disconnect, Action.DISCONNECT))
    }
    add(SEPARATOR)
    if (s.prepare) add(Entry(t.prepare.title + "…", Action.PREPARE))
    add(Entry(t.showCode, Action.SHOW_CODE))
    add(Entry(t.startWithComputer, Action.START_WITH_COMPUTER, checked = startsWithComputer))
    if (!s.installing && !s.updating && s.serving != null) add(Entry(t.newCode, Action.NEW_CODE))
    if (s.canUpdate) add(Entry(t.updateTo(s.newer!!), Action.UPDATE))
    add(SEPARATOR)
    add(Entry(t.endedMenu, Action.SUCCESSOR))
    add(Entry(t.quit, Action.QUIT))
}
