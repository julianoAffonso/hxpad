package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.stringResource

/**
 * The measurement on the screen (Measure.kt): what it does, and a button to stop it at any time.
 * Over the whole app while it runs, so nothing else is changed meanwhile.
 */
@Composable
internal fun MeasureDialog(measure: Measure) {
    val st by measure.state.collectAsState()
    if (st.phase == Measure.Phase.IDLE || st.seen) return
    AppDialog(onDismissRequest = {}, dismissOnClickOutside = false, title = { Text(stringResource(R.string.measure_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (st.phase) {
                    Measure.Phase.RUNNING -> {
                        Text(stringResource(R.string.measure_running, st.tries, st.of))
                        Text(stringResource(R.string.measure_wait))
                        Text(stringResource(R.string.measure_how), style = MaterialTheme.typography.bodySmall)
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
        confirmButton = {
            when (st.phase) {
                Measure.Phase.RUNNING -> Button(measure::halt) { Text(stringResource(R.string.measure_stop)) }
                else -> TextButton(measure::dismiss) { Text(stringResource(R.string.close)) }
            }
        })
}
