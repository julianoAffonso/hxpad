package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.BackHandler

/** a preset's number and its name, 16 letters at most */
internal val PRESETS_WIDE = 340.dp
/** the shelves and one column of models */
internal val MODELS_WIDE = 560.dp

/**
 * What is chosen from a list without leaving the screen it is for: [behind] stays where it was, dimmed, and [list] stands over
 * its left edge, no wider than its lines need (on a phone standing, over all of it) ([behind] is laid out in a column, as a screen is). A touch outside the list, or back, closes it. Null [list]: [behind] alone.
 */
@Composable
internal fun SideList(wide: Dp, onClose: () -> Unit, list: (@Composable () -> Unit)?, behind: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    // while the list is open what is behind is only seen: a screen reader does not go there either
    // nor does a keyboard: from there its focus goes to the list
    val inList = remember { FocusRequester() }
    Column(if (list == null) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}.focusProperties { onEnter = { inList.requestFocus() } }.focusGroup()) { behind() }
    if (list != null) {
        val focus = LocalFocusManager.current
        LaunchedEffect(Unit) { focus.clearFocus() }
        BackHandler(onBack = onClose)      // after the screen behind, whose own way back waits
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(onClose) { detectTapGestures { onClose() } })
        // on a phone standing what is left beside the list would be a strip of cut things: there it takes the width
        val whole = windowClass().compactWidth
        Surface((if (whole) Modifier else Modifier.widthIn(max = wide)).focusRequester(inList).focusGroup().fillMaxWidth().fillMaxHeight(), shape = if (whole) RectangleShape else RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 12.dp) { list() }
    }
}
