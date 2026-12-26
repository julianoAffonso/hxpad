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
