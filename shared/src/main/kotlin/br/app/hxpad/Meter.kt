package br.app.hxpad

import br.app.hxpad.platform.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.max

import br.app.hxpad.platform.warn

/**
 * The unit's input and output levels, heard on its USB audio: of the eight channels it sends, 1/2 are the main output (before
 * the Global EQ and the VOLUME knob) and 5/6 the dry input. Android's own USB audio driver holds those interfaces, so this is
 * a plain recording from that device: it needs the microphone permission, and nothing recorded is kept or leaves the app.
 * A device that hands over two channels only gives the output alone.
 */
class Meter(private val context: Context) {
    /** Peaks in dBFS, FLOOR and below as silence; input is null when the device gives no dry channels. */
    data class Levels(val input: Float?, val output: Float)

    /** null while not running */
    val levels = MutableStateFlow<Levels?>(null)
    /** the recording that is wanted, told from one that is still ending: each has a mark of its own */
    @Volatile private var wanted: Any? = null

    val allowed get() = mayListen(context)

    /** the unit itself tells its levels (a customised firmware's): nothing is recorded */
    @Volatile var fed = false
        private set

    /** Peaks as the unit's firmware gives them, linear; null when a reading is missing. */
    fun feed(input: Float?, output: Float?) {
        if (!fed) { fed = true; stop() }
        if (output == null) { levels.value = null; return }
        val was = levels.value
        fun bar(peak: Float?, before: Float?) = peak?.let { max(if (it <= 0f) FLOOR else max(FLOOR, 20f * log10(it)), (before ?: FLOOR) - 4f) }
        levels.value = Levels(bar(input, was?.input), bar(output, was?.output) ?: FLOOR)
    }

    /** Another unit: whether it tells its levels is not known yet. */
    fun reset() { fed = false }

    fun start() {
        if (wanted != null || !allowed || fed) return
        val mine = Any()
        wanted = mine
        thread(name = "hx-meter") {
            try { listen(context, wanted = { wanted === mine }) { if (wanted === mine) levels.value = it } } catch (e: Exception) { warn("meter: $e") } finally { if (wanted === mine) stop() }
        }
    }

    fun stop() { wanted = null; levels.value = null }

    companion object { const val FLOOR = -60f }
}
