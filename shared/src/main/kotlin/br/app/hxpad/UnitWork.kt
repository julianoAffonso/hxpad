package br.app.hxpad

import br.app.hxpad.platform.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

import br.app.hxpad.platform.keepAlive

/**
 * Work on the unit that must not be cut short: a firmware's install or its run from RAM, and the editor's own long work (a backup,
 * a restore, presets changing places, an IR on its way). While any of it runs the app is not replaced by its update, and the
 * system is asked (keepAlive) to leave the program alive and the device awake, though its screen is gone.
 */
object UnitWork {
    private val count = MutableStateFlow(0)
    val running: StateFlow<Int> = count.asStateFlow()
    private val installs = MutableStateFlow(0)
    /** a firmware is on its way into the unit, or running from its RAM: nothing else in the app may open the unit's USB */
    val firmware: StateFlow<Int> = installs.asStateFlow()

    /** the unit is with another device, through the remote control: a screen made meanwhile does not open it either */
    internal val away = MutableStateFlow(false)

    /** With a [context] the system is asked to keep the app alive; without that the work goes on all the same, as long as the system lets it. */
    fun begin(context: Context? = null, firmware: Boolean = false) {
        count.update { it + 1 }
        if (firmware) installs.update { it + 1 }
        if (context != null) runCatching { context.keepAlive() }
    }

    fun end(firmware: Boolean = false) {
        if (firmware) installs.update { (it - 1).coerceAtLeast(0) }
        count.update { (it - 1).coerceAtLeast(0) }
    }
}

/** The editor is reading or writing something long on the unit: the app's own update waits for its end. */
val UiState.working: Boolean get() = backup != null || reordering || importing.isNotEmpty()
