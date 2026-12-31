package br.app.hxpad.core

/**
 * The unit's USB audio used to hear a preset: a mono signal played into its USB 5/6 (the input block set to them) while its
 * main output, USB 1/2, is recorded. Each system does this its own way; the tests have one made up.
 */
interface Reamp {
    /**
     * Plays [dry] (48 kHz, at most [DrySignal.PEAK]) and gives what came out, both channels, for that long and [tailSeconds]
     * more. It asks [stopped] as it goes and throws [Failed] with [Problem.STOPPED] after fading out.
     */
    fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio

    /**
     * Listens to what is played into the unit's own input, before any block: USB 5/6 to the computer. [heard] is given both
     * channels a little at a time (48 kHz) until it says false. Nothing is played. With nothing plugged into the input the unit
     * sends exact zeros there, as a system does that does not let the program listen: neither can be told from the other here.
     */
    fun listen(heard: (left: FloatArray, right: FloatArray) -> Boolean): Unit = throw Failed(Problem.FORMAT, "this device only plays")

    enum class Problem {
        /** no HX Stomp among the system's sound devices */
        NO_DEVICE,
        /** another program has it, or the system did not allow it (the microphone permission) */
        BUSY_OR_DENIED,
        /** it cannot be opened with the channels needed, by this system's Java sound */
        FORMAT,
        /** not at 48 kHz */
        RATE,
        /** nothing came back */
        SILENT,
        /** every sample exactly zero, which is not a quiet unit: it is what a system gives a program it does not let listen */
        MUTED,
        /** what came back hits full scale */
        CLIPPED,
        /** the sound stopped coming: unplugged, or the system gave up on it */
        LOST,
        /** this device's USB drops too much of the sound, or stopped taking it out: plugging in again may help */
        USB,
        STOPPED,
    }

    class Failed(val problem: Problem, detail: String = "") : Exception("$problem${if (detail.isEmpty()) "" else ": $detail"}")
}
