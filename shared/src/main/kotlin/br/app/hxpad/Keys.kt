package br.app.hxpad

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/** A key that is only a drawing says its [name] when a mouse rests on it, or a finger is held on it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Named(name: String, content: @Composable () -> Unit) = TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
    tooltip = { PlainTooltip { Text(name) } }, state = rememberTooltipState()) { Box { content() } }

/** The mouse's right button does what a finger held does; the left one and the finger go on to what is under. */
internal fun Modifier.rightClick(enabled: Boolean = true, does: () -> Unit): Modifier = composed {
    val now by rememberUpdatedState(does)
    if (!enabled) this else pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; now() }
            }
        }
    }
}

/**
 * What a keyboard's own keys for saving, undoing and doing again reach: the preset on the screen, while nothing stands over it.
 * Each is null when its button on the screen is off.
 */
internal object Shortcuts {
    class Set(val save: (() -> Unit)?, val undo: (() -> Unit)?, val redo: (() -> Unit)?)
    private var now: (() -> Set)? = null

    /** a key with the system's own modifier held (Cmd on a Mac, Ctrl elsewhere); whether it was one of these */
    fun pressed(key: Char, shift: Boolean): Boolean {
        val set = now?.takeIf { ErrorReports.dialogs == 0 }?.invoke() ?: return false
        val does = when (key.lowercaseChar()) { 's' -> if (shift) return false else set.save; 'z' -> if (shift) set.redo else set.undo; 'y' -> set.redo; else -> return false }
        does?.invoke()
        return true
    }

    @Composable
    fun Here(active: Boolean, set: () -> Set) {
        val latest by rememberUpdatedState(set)
        DisposableEffect(active) {
            val mine = { latest() }
            if (active) now = mine
            onDispose { if (now === mine) now = null }
        }
    }
}
