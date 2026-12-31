package br.app.hxpad.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import java.awt.EventQueue

/**
 * A screen drawn to a picture, all of it on the window's own thread, as the program's window is. A scene left to itself takes what
 * the model says on the thread that says it, while the test draws on another; Compose refuses that ("multithreaded access"), and on
 * a slow machine it was seen to happen (GitHub's Linux ARM and Windows, 27/12/2026).
 */
class Drawn(width: Int, height: Int, density: Density, content: @Composable () -> Unit) {
    private val scene = there { ImageComposeScene(width, height, density, Dispatchers.Main, content) }

    private var last: org.jetbrains.skia.Image? = null
    /**
     * The screen at this moment, good until the next one is asked for. Each picture is megabytes outside Java's own memory, which Java is in no
     * hurry to give back: thousands of them left GitHub's machine with none (31/12/2026).
     */
    fun render(nanos: Long): org.jetbrains.skia.Image = there { last?.close(); scene.render(nanos).also { last = it } }
    fun sendPointerEvent(type: PointerEventType, at: Offset) { there { scene.sendPointerEvent(type, at) } }
    fun sendPointerEvent(type: PointerEventType, at: Offset, scroll: Offset = Offset.Zero, buttons: androidx.compose.ui.input.pointer.PointerButtons?, button: androidx.compose.ui.input.pointer.PointerButton? = null) {
        there { scene.sendPointerEvent(type, at, scrollDelta = scroll, buttons = buttons, button = button) }
    }
    /** a key pressed and let go */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun key(key: androidx.compose.ui.input.key.Key) { there { for (t in listOf(androidx.compose.ui.input.key.KeyEventType.KeyDown, androidx.compose.ui.input.key.KeyEventType.KeyUp)) scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, t)) } }
    /** what is on the screen, looked at and acted on where it is drawn */
    @OptIn(ExperimentalComposeUiApi::class)
    fun <T> looked(look: (Collection<SemanticsOwner>) -> T): T = there { look(scene.semanticsOwners) }
    fun close() = there { last?.close(); last = null; scene.close() }

    private fun <T> there(work: () -> T): T {
        if (EventQueue.isDispatchThread()) return work()
        var done: Result<T>? = null
        EventQueue.invokeAndWait { done = runCatching(work) }
        return done!!.getOrThrow()
    }
}
