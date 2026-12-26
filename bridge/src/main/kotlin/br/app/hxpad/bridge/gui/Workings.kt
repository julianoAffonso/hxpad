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
 * One try at putting an icon in the bar, with a menu made for it: Java gives a menu to one icon only, and one that was refused
 * by the bar has it all the same, so a menu used again would fail every try after the first.
 */
internal fun <M, I> tryIcon(menu: () -> M, icon: (M) -> I, add: (I) -> Unit): Pair<M, I> {
    val m = menu()
    return m to icon(m).also(add)
}
