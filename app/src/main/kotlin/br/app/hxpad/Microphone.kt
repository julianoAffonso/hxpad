package br.app.hxpad

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import br.app.hxpad.platform.kept

private const val TOLD = "microphone"

/**
 * The first time the app opens: the microphone's permission, with its reason before Android's own question. Without it Android
 * does not offer to always open HXpad with the unit, which is a sound card too, and asks for the USB at each plugging in. Said
 * once, whatever the answer; the level meters and the remote control ask again where it is missed.
 */
@Composable
internal fun FirstMicrophone(ask: () -> Unit) {
    val context = LocalContext.current
    val kept = context.kept("asked")
    var shown by rememberSaveable { mutableStateOf(!mayListen(context) && !kept.getBoolean(TOLD, false)) }
    if (!shown) return
    fun answered() { shown = false; kept.edit().putBoolean(TOLD, true).apply() }
    // a touch beside it is no answer, and Back is "not now"
    AppDialog(onDismissRequest = { answered() }, dismissOnClickOutside = false, title = { Text(stringResource(R.string.mic_title)) }, text = { Text(stringResource(R.string.mic_text)) },
        confirmButton = { TextButton(onClick = { answered(); ask() }) { Text(stringResource(R.string.mic_go)) } },
        dismissButton = { TextButton(onClick = { answered() }) { Text(stringResource(R.string.mic_later)) } })
}
