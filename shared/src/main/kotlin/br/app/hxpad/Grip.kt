package br.app.hxpad

import java.util.concurrent.atomic.AtomicInteger

/** Whether a hand is on a knob now: what it does until it lets go is one step to undo, also when it rests halfway. */
internal object Grip {
    private val hands = AtomicInteger()
    val on get() = hands.get() > 0
    fun hold() { hands.incrementAndGet() }
    fun letGo() { hands.decrementAndGet() }
}
