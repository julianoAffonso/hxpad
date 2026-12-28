package br.app.hxpad.desktop

import br.app.hxpad.Words
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.gui.Mark
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.bridge.gui.markOf
import br.app.hxpad.bridge.gui.statusOf

// What the remote control asks of the window and of the icon by the clock, as plain decisions.

/** What closing the window does. */
internal enum class Closing { QUIT, TELL, HIDE }

/**
 * The program stays only with the remote control on and an icon to come back by ([iconThere]: many Linux desktops have no tray);
 * the first time, it says so before the window goes.
 */
internal fun closing(on: Boolean, iconThere: Boolean, told: Boolean) = when {
    !on || !iconThere -> Closing.QUIT
    !told -> Closing.TELL
    else -> Closing.HIDE
}

/** Whether the window is out of sight: asked to be, and only while the icon is there to bring it back. */
internal fun hidden(putAway: Boolean, on: Boolean, iconThere: Boolean) = putAway && on && iconThere

internal enum class Choice { OPEN, REMOTE, TAKE_BACK, QUIT }

/** A line of the icon's menu: one that only says something has no [choice], and a null [text] is a separator. */
internal data class Item(val text: String?, val choice: Choice? = null, val ticked: Boolean? = null, val enabled: Boolean = choice != null)

/** The menu of the icon. It is only there with the remote control on, so its tick is how that is turned off. */
internal fun barMenu(view: ViewState, away: Boolean, words: Words, os: Os): List<Item> = listOf(
    Item(statusOf(view, words.status, os).line),
) + listOfNotNull(view.device?.let { Item(words.status.connected(it)) }) + listOf(
    Item(null),
    Item(words.openHxpad, Choice.OPEN),
    Item(words.remote, Choice.REMOTE, ticked = true, enabled = !view.installing),
) + listOfNotNull(Item(words.takeBack, Choice.TAKE_BACK).takeIf { away && !view.installing }) + listOf(
    Item(null),
    Item(words.status.quit, Choice.QUIT),
)

/** What the icon shows. A unit lent to a device counts as in use before the device has said its name. */
internal fun barMark(view: ViewState, away: Boolean): Mark = markOf(view).let { if (away && it != Mark.PROBLEM) Mark.CONNECTED else it }
