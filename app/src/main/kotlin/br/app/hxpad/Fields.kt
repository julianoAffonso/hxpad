package br.app.hxpad

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.delay

/**
 * A one-line field that opens with its text selected and the keyboard up: typing replaces what was there, a tap
 * places the cursor to mend it. For the small windows that ask for a name or a value.
 */
@Composable
fun SelectedField(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null, supportingText: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, onDone: (() -> Unit)? = null,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(0, value.length))) }
    // the caller may clip what was typed (a name's longest size): the field follows it
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    val focus = remember { FocusRequester() }
    OutlinedTextField(field, { field = it; onChange(it.text) }, modifier.focusRequester(focus), singleLine = true,
        label = label, supportingText = supportingText, keyboardOptions = if (onDone == null) keyboardOptions else keyboardOptions.copy(imeAction = ImeAction.Done),
        keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { onDone() }))
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
}
