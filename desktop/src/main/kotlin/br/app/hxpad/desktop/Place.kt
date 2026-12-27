package br.app.hxpad.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import br.app.hxpad.platform.Store
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

/** Where the window was and how large, over all the computer's screens, and whether it filled one. */
internal data class Place(val x: Int, val y: Int, val width: Int, val height: Int, val fills: WindowPlacement = WindowPlacement.Floating) {
    override fun toString() = "$x,$y,$width,$height,$fills"

    /** This place on the screens there are now: on its own screen while that is there, no larger than it; null when it is gone. */
    fun on(screens: List<Rectangle>): Place? {
        val s = screens.maxByOrNull { shared(it) }?.takeIf { shared(it) > 0 } ?: return null
        val w = width.coerceIn(minOf(LEAST_WIDTH, s.width), s.width); val h = height.coerceIn(minOf(LEAST_HEIGHT, s.height), s.height)
        // the title stays within reach: the window is brought whole into its screen
        return copy(x = x.coerceIn(s.x, s.x + s.width - w), y = y.coerceIn(s.y, s.y + s.height - h), width = w, height = h)
    }
    private fun shared(s: Rectangle) = s.intersection(Rectangle(x, y, width, height)).let { if (it.isEmpty) 0L else it.width.toLong() * it.height }

    companion object {
        private const val LEAST_WIDTH = 480; private const val LEAST_HEIGHT = 400
        private const val KEY = "place"
        fun parse(text: String?): Place? = runCatching {
            val p = text!!.split(","); Place(p[0].toInt(), p[1].toInt(), p[2].toInt(), p[3].toInt(), WindowPlacement.valueOf(p[4])).takeIf { it.width > 0 && it.height > 0 }
        }.getOrNull()
        fun screens(): List<Rectangle> = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds } }.getOrDefault(emptyList())

        /** Windows: what is free of the main screen, which a laptop's scale can make smaller than the window */
        private fun usable(): Rectangle? = if (!onWindows) null else runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()

        fun state(kept: Store, screens: List<Rectangle> = screens(), usable: Rectangle? = usable()): WindowState = parse(kept.getString(KEY, null))?.on(screens)
            ?.let { WindowState(it.fills, position = WindowPosition(it.x.dp, it.y.dp), size = DpSize(it.width.dp, it.height.dp)) }
            ?: WindowState(size = DpSize(minOf(1180, usable?.width ?: 1180).dp, minOf(780, usable?.height ?: 780).dp))

        /**
         * What to keep of the window as it is now, [before] being what was kept. One that fills a screen keeps the size it goes back to,
         * and which screen it is on; one put away, or not placed yet, says nothing.
         */
        fun of(now: WindowState, before: Place?, screens: List<Rectangle>): Place? {
            val at = now.position as? WindowPosition.Absolute ?: return before
            if (now.isMinimized) return before
            val here = Place(at.x.value.toInt(), at.y.value.toInt(), now.size.width.value.toInt(), now.size.height.value.toInt(), now.placement)
            if (now.placement == WindowPlacement.Floating) return here
            val size = before ?: Place(0, 0, 1180, 780)
            val s = screens.maxByOrNull { here.shared(it) }?.takeIf { here.shared(it) > 0 } ?: return size.copy(fills = now.placement)
            return if (size.shared(s) > 0 && size.on(screens)?.let { it.x + it.width / 2 in s.x until s.x + s.width } == true) size.copy(fills = now.placement)
                else size.copy(x = s.x + (s.width - size.width).coerceAtLeast(0) / 2, y = s.y + (s.height - size.height).coerceAtLeast(0) / 2, fills = now.placement)
        }
        fun keep(kept: Store, now: WindowState) { val was = parse(kept.getString(KEY, null)); val p = of(now, was, screens()); if (p != null && p != was) kept.edit().putString(KEY, "$p").apply() }
    }
}
