package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Instrument
import br.app.hxpad.platform.stringResource

/** While the person's playing is recorded: what to play, how loud it comes in and how much is left. It closes by itself when it is done. */
@Composable
internal fun OwnPlayingDialog(recorder: Recorder) {
    val st by recorder.state.collectAsState()
    if (st.phase == Recorder.Phase.IDLE || st.phase == Recorder.Phase.CANCELLED || st.seen) return
    val failed = st.phase == Recorder.Phase.FAILED
    AppDialog(onDismissRequest = {}, dismissOnClickOutside = false,
        title = { Text(stringResource(when (st.instrument) { Instrument.BASS -> R.string.own_bass; Instrument.ACOUSTIC_GUITAR -> R.string.own_acoustic; else -> R.string.own_guitar })) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (failed) Text(stringResource(st.said), color = MaterialTheme.colorScheme.error)
                else {
                    if (st.phase == Recorder.Phase.PLAYING) {
                        Text(stringResource(R.string.own_left, st.left), style = MaterialTheme.typography.headlineMedium)
                        LinearProgressIndicator(progress = { 1 - st.left / Recorder.SECONDS.toFloat() }, modifier = Modifier.fillMaxWidth())
                    } else Text(stringResource(R.string.own_waiting), style = MaterialTheme.typography.titleMedium)
                    Level(st.level)
                    if (st.phase == Recorder.Phase.PLAYING) Text(stringResource(if (st.level > HIGH) R.string.own_level_high else if (st.level < LOW) R.string.own_level_low else R.string.own_level_ok))
                    else {
                        if (st.dead) Text(stringResource(R.string.own_dead), color = MaterialTheme.colorScheme.error)
                        Text(stringResource(R.string.own_part, st.part))
                        Text(stringResource(R.string.own_keep))
                        Text(stringResource(R.string.own_here), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { if (failed) TextButton(recorder::dismiss) { Text(stringResource(R.string.close)) } else TextButton(recorder::cancel) { Text(stringResource(R.string.cancel)) } })
}

/** -60 to 0 dBFS */
private const val HIGH = 0.95f
private const val LOW = 0.25f

@Composable
private fun Level(level: Float) = Row(Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
    val off = MaterialTheme.colorScheme.surfaceVariant
    for (i in 0 until 30) Box(Modifier.weight(1f).fillMaxHeight().background(if (i >= level * 30) off else if (i < 25) Color(0xFF5FCB7A) else if (i < 28) Color(0xFFE8C24A) else Color(0xFFE5605A), RoundedCornerShape(2.dp)))
}
