package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Ended
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.Updates
import br.app.hxpad.bridge.windows.Prepare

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

// what only the Bridge's own program says: the pages it sends to, and what it does to Windows

val Texts.prepare get() = Prepare.Words(portuguese)
val Texts.updatePage get() = if (portuguese) Updates.PAGE_PT else Updates.PAGE_EN
val Texts.updateByHand get() = if (portuguese) "Veja como atualizar em:\n$updatePage" else "See how to update at:\n$updatePage"
val Texts.endedByHand get() = "$ended\n${Ended.PAGE}"
