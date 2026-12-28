package br.app.hxpad

import java.util.concurrent.atomic.AtomicInteger

/** Whether a hand is on a knob now: what it does until it lets go is one step to undo, also when it rests halfway. */
internal object Grip {
    private val hands = AtomicInteger()
    val on get() = hands.get() > 0
    /** two hands on two knobs, until the last lets go: their values come one between the other, and are one turn */
    @Volatile var many = false
        private set
    fun hold() { if (hands.incrementAndGet() > 1) many = true }
    fun letGo() { if (hands.decrementAndGet() == 0) many = false }
}
