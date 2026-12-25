package br.app.hxpad

/**
 * A stop to reading the edit buffer over and over. The app reads it whenever the unit says something changed. A read that the
 * unit itself answers with such a message, while nothing changed, would be asked again at once and for ever: HXtra's More
 * Snapshots does that while a snapshot of its second bank plays, each read a recall that is heard, on a build that cannot
 * say which bank plays (one that can is not read at all then). So when readings the unit asked for bring the same document
 * twice running, the next waits: half a second, then twice that each time, thirty seconds at most. A reading that brings
 * something new, or anything the user does, ends the wait.
 */
class Calm(private val now: () -> Long = System::currentTimeMillis) {
    private var same = 0
    private var until = 0L
    /** the unit said something while a wait was on: a reading is owed when it ends */
    @Volatile var owed = false

    fun waits() = now() < until

    /** A reading the unit asked for was made; [changed]: it brought another document than the one before. */
    fun read(changed: Boolean) {
        owed = false
        same = if (changed) 0 else same + 1
        until = if (same < 2) 0L else now() + minOf(FIRST_MS shl minOf(same - 2, 10), MOST_MS)
    }

    /** The user did something: what the unit says next is news. */
    fun asked() { same = 0; until = 0L }

    companion object {
        const val FIRST_MS = 500L
        const val MOST_MS = 30_000L
    }
}
