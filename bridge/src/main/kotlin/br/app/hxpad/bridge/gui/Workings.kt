package br.app.hxpad.bridge.gui

/** What a screen is drawn from: a change that changes nothing draws nothing, so whoever is at the window keeps their place in it. */
internal class Shown<T>(first: T, private val draw: () -> Unit) {
    var now = first
        private set

    fun change(to: (T) -> T) {
        val next = to(now)
        if (next == now) return
        now = next
        draw()
    }
}

/**
 * The end of the program, asked for by a person or by the system: never over a firmware being installed. It is looked at
 * twice, for one may begin while a question is on the screen; the second look is [hold], which lets none begin after it.
 */
internal class Leaving(
    private val installing: () -> Boolean,
    /** runs something where the bridge is started and stopped */
    private val worker: (() -> Unit) -> Unit,
    /** lets no install begin from here on; false when one is running */
    private val hold: () -> Boolean,
    /** takes the program off the screen, stops the bridge and ends; on the worker */
    private val leave: () -> Unit,
) {
    /** [sure] asks the person first; [refused] says that an install is running, and nothing has changed. */
    fun ask(sure: () -> Boolean = { true }, refused: () -> Unit) {
        if (installing()) return refused()
        if (!sure()) return
        worker { if (hold()) leave() else refused() }
    }
}

/**
 * One try at putting an icon in the bar, with a menu made for it: Java gives a menu to one icon only, and one that was refused
 * by the bar has it all the same, so a menu used again would fail every try after the first.
 */
internal fun <M, I> tryIcon(menu: () -> M, icon: (M) -> I, add: (I) -> Unit): Pair<M, I> {
    val m = menu()
    return m to icon(m).also(add)
}
