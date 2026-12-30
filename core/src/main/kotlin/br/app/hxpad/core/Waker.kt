package br.app.hxpad.core

import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The unit's USB can stop, both ways, and stay stopped until a control request reaches it, not always the first one (measured
 * on an HX Stomp, firmware 1.3, on a Mac, 29/12/2026). Each request has a small chance of being what stops it, so one goes out
 * only while the unit owes something: an answer, or the end of a write.
 */
internal class Waker(private val link: Link) {
    private val running = AtomicBoolean()
    @Volatile private var ended: Long? = null
    private val now get() = System.nanoTime() / 1_000_000

    /** Wakes the unit, in a thread of its own; not sooner than [Wire.WAKE_AGAIN_MS] after the last time. */
    fun poke() {
        if (ended?.let { now - it < Wire.WAKE_AGAIN_MS } == true || !running.compareAndSet(false, true)) return
        thread(name = "hx-wake", isDaemon = true) {
            try {
                val end = now + Wire.WAKE_FOR_MS
                while (!link.wake() && now < end) Thread.sleep(10)
            } catch (e: Exception) {
                // the transfer that waits says what is wrong with the link
            } finally { ended = now; running.set(false) }
        }
    }

    /** [write], done once; while it does not return the unit is woken. */
    fun <T> watching(write: () -> T): T {
        val watch = timer.scheduleWithFixedDelay(::poke, Wire.WAKE_STUCK_MS, 100, TimeUnit.MILLISECONDS)
        try { return write() } finally { watch.cancel(false) }
    }

    private companion object {
        val timer = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "hx-wake-watch").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
    }
}
