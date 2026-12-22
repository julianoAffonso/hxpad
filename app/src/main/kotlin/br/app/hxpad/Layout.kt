package br.app.hxpad

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How much room the app's window has, by the size classes Android names: a width under 600 dp is compact (a phone standing),
 * from 840 dp expanded (a tablet lying down); a height under 480 dp is compact (a phone lying down). The screens choose their
 * layout by these, never by the device: a tablet's split window is laid out as the phone it is as wide as.
 */
data class WindowClass(val width: Dp, val height: Dp) {
    /** a phone standing: the top bar takes two lines, the chain wraps, a block's actions get a line of their own */
    val compactWidth get() = width < COMPACT_WIDTH
    /** a tablet lying down: everything on one line, as the app was first drawn */
    val expandedWidth get() = width >= EXPANDED_WIDTH
    /** a phone lying down: an open block takes the chain's place */
    val compactHeight get() = height < COMPACT_HEIGHT

    companion object {
        val COMPACT_WIDTH = 600.dp
        val EXPANDED_WIDTH = 840.dp
        val COMPACT_HEIGHT = 480.dp
    }
}

/** The size class of the window the app is drawn in (not of the screen: the two differ in a split or a floating window). */
@Composable
fun windowClass(): WindowClass {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { WindowClass(size.width.toDp(), size.height.toDp()) }
}
