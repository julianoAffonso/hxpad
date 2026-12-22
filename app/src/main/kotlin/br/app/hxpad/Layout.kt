package br.app.hxpad

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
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

/**
 * A window's list that rolls when it is taller than the window lets it be (a phone lying down), and shows that it does: its
 * last lines fade into the window's colour for as long as there is more below.
 */
@Composable
fun Modifier.rolling(shade: Color = AlertDialogDefaults.containerColor): Modifier {
    val state = rememberScrollState()
    return drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        if (state.canScrollForward) drawRect(Brush.verticalGradient(listOf(Color.Transparent, shade), startY = size.height - fade, endY = size.height),
            topLeft = Offset(0f, size.height - fade), size = Size(size.width, fade))
    }.verticalScroll(state)
}

/** The name of a screen that is not the editor, the whole line the way back to it. Lower where the window is short. */
@Composable
fun ScreenTitle(text: String, onClose: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    val short = windowClass().compactHeight
    Row(Modifier.fillMaxWidth().clickable(onClick = onClose).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = if (short) 8.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹  $text", Modifier.weight(1f), style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}
