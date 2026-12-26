package br.app.hxpad

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * "Names from your firmware file", for someone who never opened a firmware file: what it is for in two sentences, one button
 * that opens the file chooser, and what came of it in plain words. A file that is not the right one says so and the button
 * stays. See [Learned].
 */
@Composable
fun LearnDialog(st: UiState, model: HxViewModel, onClose: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::learn) }
    val had = st.learned
    AppDialog(onDismissRequest = { if (!st.learning) onClose() }, dismissOnClickOutside = !st.learning,
        title = { Text(stringResource(R.string.learn_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.learn_why))
                Text(stringResource(R.string.learn_how))
                if (st.learning) { Text(stringResource(R.string.learn_reading)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else {
                    if (st.learnError.isNotEmpty()) Text(stringResource(R.string.learn_failed, st.learnError), color = MaterialTheme.colorScheme.error)
                    if (had != null) {
                        val use = st.learnedUse
                        when (use?.place) {
                            Learned.Place.OURS, Learned.Place.PERHAPS -> {
                                Text(stringResource(R.string.learn_done, had.file, use.models, use.settings), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                if (use.settings == 0) Text(stringResource(R.string.learn_no_settings))
                                else if (had.leftOut > 0) Text(stringResource(R.string.learn_left_out, had.leftOut))
                            }
                            Learned.Place.LINE_6 -> Text(stringResource(R.string.learn_kept_line6, had.file))
                            Learned.Place.OTHER_BUILD -> Text(stringResource(R.string.learn_kept_build, had.file))
                            Learned.Place.PLAIN -> Text(stringResource(R.string.learn_kept_plain, had.file))
                            Learned.Place.OTHER_UNIT -> Text(stringResource(R.string.learn_kept_unit, had.file))
                            null -> Text(stringResource(R.string.learn_kept, had.file))
                        }
                    }
                    Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (had == null) R.string.learn_choose else R.string.learn_choose_other))
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !st.learning, onClick = onClose) { Text(stringResource(R.string.ok)) } },
        dismissButton = if (had != null && !st.learning) { { TextButton(onClick = model::forgetLearned) { Text(stringResource(R.string.learn_forget)) } } } else null)
}
