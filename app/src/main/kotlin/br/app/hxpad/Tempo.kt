package br.app.hxpad

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * The tempo of taps: the average of the last beats, so one tap a little early does not throw it. A pause, or a beat far from the
 * ones before it, starts a new count.
 */
class TapTempo {
    private val taps = ArrayDeque<Long>()

    /** One tap at that time, in milliseconds: the tempo so far, or null while there is only one. */
    fun tap(at: Long): Float? {
        val last = taps.lastOrNull()
        if (last != null) {
            val beat = at - last
            val mean = if (taps.size > 1) (last - taps.first()) / (taps.size - 1f) else null
            if (beat > LONGEST || (mean != null && (beat < mean * 0.6f || beat > mean * 1.6f))) {
                // the tap before may be the first of the new tempo
                taps.clear()
                if (beat <= LONGEST) taps += last
            }
        }
        taps += at
        while (taps.size > KEPT) taps.removeFirst()
        if (taps.size < 2 || taps.last() == taps.first()) return null
        val bpm = 60000f * (taps.size - 1) / (taps.last() - taps.first())
        return (Math.round(bpm * 10) / 10f).coerceIn(LOW, HIGH)
    }

    companion object {
        const val LOW = 20f
        const val HIGH = 240f
        /** a beat at the slowest tempo the unit takes, and a little over */
        private const val LONGEST = 3200L
        private const val KEPT = 6
    }
}

/** The tempo now in use: tapped, stepped or typed. Each change goes to the unit at once, as its own TAP does. */
@Composable
fun TempoDialog(bpm: Float?, everywhere: Boolean, onBpm: (Float) -> Unit, onDismiss: () -> Unit) {
    val taps = remember { TapTempo() }
    var typing by remember { mutableStateOf(false) }
    val put by rememberUpdatedState(onBpm)
    fun text(x: Float) = String.format(Locale.ROOT, "%.1f", x)
    val tapText = stringResource(R.string.tempo_tap)
    if (typing) {
        var field by remember { mutableStateOf(bpm?.let(::text).orEmpty()) }
        val typed = field.replace(',', '.').toFloatOrNull()
        AppDialog(onDismissRequest = { typing = false }, title = { Text(stringResource(R.string.tempo_title)) },
            text = { SelectedField(field, { field = it.take(6) }, supportingText = { Text("${TapTempo.LOW.toInt()} – ${TapTempo.HIGH.toInt()} BPM") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                onDone = { if (typed != null) { put(typed.coerceIn(TapTempo.LOW, TapTempo.HIGH)); typing = false } }) },
            confirmButton = { TextButton(enabled = typed != null, onClick = { put(typed!!.coerceIn(TapTempo.LOW, TapTempo.HIGH)); typing = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { typing = false }) { Text(stringResource(R.string.cancel)) } })
        return
    }
    AppDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.tempo_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    OutlinedButton(enabled = bpm != null, onClick = { put((Math.round(bpm!!) - 1f).coerceAtLeast(TapTempo.LOW)) }) { Text("−1") }
                    TextButton(enabled = bpm != null, onClick = { typing = true }) {
                        Text(bpm?.let(::text) ?: "…", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("  BPM", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(enabled = bpm != null, onClick = { put((Math.round(bpm!!) + 1f).coerceAtMost(TapTempo.HIGH)) }) { Text("+1") }
                }
                // counted when the finger lands, not when it leaves: that is where the beat is
                Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                    .semantics { role = Role.Button; contentDescription = tapText; onClick { taps.tap(System.currentTimeMillis())?.let(put); true } }
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().let { d -> d.consume(); taps.tap(d.uptimeMillis)?.let { put(it) } } } }, contentAlignment = Alignment.Center) {
                    Text("TAP", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text(stringResource(R.string.tempo_how) + "\n\n" + stringResource(if (everywhere) R.string.tempo_all else R.string.tempo_preset), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } })
}
