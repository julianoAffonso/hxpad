package br.app.hxpad

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import br.app.hxpad.platform.stringResource

/**
 * How much room the app's window has, by the size classes Android names: a width under 600 dp is compact (a phone standing),
 * from 840 dp expanded (a tablet lying down); a height under 480 dp is compact (a phone lying down). The screens choose their
 * layout by these, never by the device: a tablet's split window is laid out as the phone it is as wide as.
 */
data class WindowClass(val width: Dp, val height: Dp) {
    /** a phone standing: the top bar takes two lines, the chain rolls sideways, a block's actions get a line of their own */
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
 * A window over the screen that asks or tells something: Material's alert dialog, with a width the app gives it from the
 * window it is drawn in, not the platform's default for dialogs. In a window as narrow as a phone standing it is as wide as
 * the window less a margin either side; in a wider one, as wide as what it holds, within Material's 280 to 560 dp.
 *
 * Why not the platform's width: a dialog of the default width is measured by the platform at more than one width (first at
 * the width it prefers for a dialog, then at the window's own when the two differ), and what it holds must come out the same
 * each time. A text field does not: it keeps its text's layout in state, a new width writes it, and the write asks for
 * another measure. Where the two widths differ in every pass (seen at a phone's sizes under Robolectric, which gives a
 * dialog the whole display: 544 px, 624 px, 544 px… for ever) the window never comes to rest. With a width of its own the
 * dialog is measured the same in every pass, whatever the platform does with its window.
 *
 * Every window of the app is made through here (a test keeps it so), with a field in it or not: they are all one width.
 */
@Composable
fun AppDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: (@Composable () -> Unit)? = null,
              title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null, dismissOnClickOutside: Boolean = true,
              /** how wide it gets in a wide window */ widest: Dp = 560.dp) {
    val window = windowClass()
    val width = if (window.compactWidth) Modifier.width((window.width - DIALOG_MARGIN * 2).coerceAtLeast(240.dp)) else if (widest <= 560.dp) Modifier.widthIn(max = (window.width - DIALOG_MARGIN * 2).coerceAtMost(widest))
        // past the dialog's own 560 dp only a width that is set takes it there
        else Modifier.width((window.width - DIALOG_MARGIN * 2).coerceAtMost(widest))
    CoversScreen()
    AlertDialog(onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier.then(width), dismissButton = dismissButton, title = title, text = text,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = dismissOnClickOutside))
}

/** Counted while a window is open over the screen, for the picture of an error report. */
@Composable
internal fun CoversScreen() = androidx.compose.runtime.DisposableEffect(Unit) { ErrorReports.dialogs++; onDispose { ErrorReports.dialogs-- } }

/** What a window over the screen leaves free either side of it. */
private val DIALOG_MARGIN = 24.dp

/**
 * A window's list that rolls when it is taller than the window lets it be (a phone lying down), and shows that it does: its
 * last lines fade into the window's colour for as long as there is more below.
 */
@Composable
fun Modifier.rolling(shade: Color = AlertDialogDefaults.containerColor): Modifier {
    val state = rememberScrollState()
    return fadesBelow(shade) { state.canScrollForward }.verticalScroll(state)
}

/** Its last lines fade into [shade] for as long as there is [more] below. */
internal fun Modifier.fadesBelow(shade: Color, more: () -> Boolean): Modifier = drawWithContent {
    drawContent()
    val fade = 28.dp.toPx()
    if (more()) drawRect(Brush.verticalGradient(listOf(Color.Transparent, shade), startY = size.height - fade, endY = size.height),
        topLeft = Offset(0f, size.height - fade), size = Size(size.width, fade))
}

/** The name of a screen that is not the editor, the way back to it up to what stands beside it ([trailing]: a key typed in a field there is not a tap on the name). Lower where the window is short. */
@Composable
fun ScreenTitle(text: String, onClose: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    val close = stringResource(R.string.close)
    val short = windowClass().compactHeight
    val above = if (short) 8.dp else 16.dp
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 48.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹  $text", Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = close, onClick = onClose).padding(start = 16.dp, top = above, bottom = above).wrapContentHeight(Alignment.CenterVertically), style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

/** The title of a window that is a place to be in, not a question: the way out of it is where a screen has it, on the title itself. */
@Composable
internal fun DialogTitle(text: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val close = stringResource(R.string.close)
    Row(modifier.clickable(onClickLabel = close, onClick = onClose).heightIn(min = 48.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // a title longer than the window is written smaller, never cut
        Text(if (text.isEmpty()) "‹" else "‹  $text", Modifier.padding(start = if (text.isEmpty()) 12.dp else 0.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = LocalTextStyle.current.fontSize, stepSize = 1.sp))
    }
}
