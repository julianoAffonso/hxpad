package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Files
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.stringResource
import kotlin.concurrent.thread

/**
 * The measurement on the screen (Measure.kt): the person is asked, chooses the recording, starts, and can stop it at any time.
 * Over the whole app while it asks or runs, so nothing else is changed meanwhile.
 */
@Composable
internal fun MeasureDialog(measure: Measure, pick: () -> Uri? = Files::open) {
    val st by measure.state.collectAsState()
    if (st.phase == Measure.Phase.IDLE || st.seen) return
    val context = LocalContext.current
    AppDialog(onDismissRequest = {}, dismissOnClickOutside = false, title = { Text(stringResource(R.string.measure_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (st.phase) {
                    Measure.Phase.ASKING -> {
                        Text(stringResource(R.string.measure_ask, st.by, "%03d".format(st.preset)))
                        Text(stringResource(R.string.measure_volume), style = MaterialTheme.typography.titleMedium)
                        if (st.refine) Text(stringResource(R.string.measure_knobs, st.knobs.joinToString(", "), st.of, (st.of * st.trySeconds + 59) / 60))
                        Text(stringResource(R.string.measure_how))
                        Button({ pick()?.let { send(measure, context, it, dry = false) } }) { Text(stringResource(R.string.measure_reference)) }
                        if (st.reference.isNotEmpty()) Text(st.reference)
                        OutlinedButton({ pick()?.let { send(measure, context, it, dry = true) } }) { Text(stringResource(R.string.measure_own_di)) }
                        if (st.di.isNotEmpty()) Text(st.di)
                        Text(stringResource(R.string.measure_private), style = MaterialTheme.typography.bodySmall)
                    }
                    Measure.Phase.RUNNING -> {
                        Text(stringResource(R.string.measure_running, st.tries, st.of))
                        Text(stringResource(R.string.measure_wait))
                    }
                    Measure.Phase.DONE -> {
                        Text(stringResource(if (!st.refine) R.string.measure_checked else if (st.changed) R.string.measure_changed_knobs else R.string.measure_no_gain))
                        if (st.refine && st.changed) Text(stringResource(R.string.measure_score, st.before ?: 0.0, st.after ?: 0.0))
                        Text(stringResource(R.string.measure_listen))
                    }
                    else -> {}
                }
                if (st.said != 0) Text(stringResource(st.said), color = MaterialTheme.colorScheme.error)
                if (st.left != 0) Text(stringResource(st.left), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { if (st.phase == Measure.Phase.ASKING) TextButton(measure::stop) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            when (st.phase) {
                Measure.Phase.ASKING -> TextButton(measure::start, enabled = st.reference.isNotEmpty()) { Text(stringResource(R.string.measure_start)) }
                Measure.Phase.RUNNING -> Button(measure::stop) { Text(stringResource(R.string.measure_stop)) }
                else -> TextButton(measure::dismiss) { Text(stringResource(R.string.close)) }
            }
        })
}

/** Read away from the window's thread: a long recording takes a moment. */
private fun send(measure: Measure, context: Context, uri: Uri, dry: Boolean) {
    thread(name = "hx-measure-file") {
        val file = runCatching { context.readWhole(uri) }.getOrNull() ?: return@thread measure.unread()
        measure.choose(uri.lastPathSegment.orEmpty().substringAfterLast('/'), file, dry)
    }
}
