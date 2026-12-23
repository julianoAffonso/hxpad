package br.app.hxpad

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Work on the unit that must not be cut short by the app being replaced and is run by a screen of its own: a firmware's install
 * or a run from RAM. The editor's own (a backup, a restore, presets changing places, an IR on its way) is in UiState.
 */
object UnitWork {
    private val count = MutableStateFlow(0)
    val running: StateFlow<Int> = count.asStateFlow()

    fun begin() = count.update { it + 1 }
    fun end() = count.update { (it - 1).coerceAtLeast(0) }
}

/** The editor is reading or writing something long on the unit: the app's own update waits for its end. */
val UiState.working: Boolean get() = backup != null || reordering || importing.isNotEmpty()
