package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** The VOLUME knob's curve as the unit has it: -120, -48, -24, -18, -12, -9, -6, -3 and 0 dB at each eighth of the turn. */
private val CURVE = floatArrayOf(-120f, -48f, -24f, -18f, -12f, -9f, -6f, -3f, 0f)

fun volumeDb(level: Float): Float {
    val x = level.coerceIn(0f, 1f) * 8
    val i = x.toInt().coerceAtMost(7)
    return CURVE[i] + (CURVE[i + 1] - CURVE[i]) * (x - i)
}

/**
 * The unit's general level at a glance: the input's meter, the VOLUME knob as a bar to drag, the output's meter. Held down, the
 * bar opens what the physical knob controls.
 */
@Composable
fun LevelStrip(st: UiState, levels: Meter.Levels?, onVolume: (Float) -> Unit, onControls: (Int) -> Unit, onMeters: () -> Unit, modifier: Modifier = Modifier) {
    var choosing by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        VolumeBar(st.volume, st.volumeControls, onVolume, onHold = { choosing = true }, Modifier.weight(1f))
        // the two meters to the right of the knob, the input over the output
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MeterBar("IN", levels?.input, levels != null, onMeters)
            MeterBar("OUT", levels?.output, levels != null, onMeters)
        }
    }
    if (choosing) AlertDialog(onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.volume_knob)) },
        text = {
            Column {
                Text(stringResource(R.string.volume_knob_what), Modifier.padding(bottom = 8.dp).alpha(0.8f))
                for ((i, label) in listOf(R.string.volume_phones, R.string.volume_main, R.string.volume_off).withIndex()) {
                    // Off is a customised firmware's choice: the unit takes it from its own menu only
                    val enabled = i < 2
                    Row(Modifier.fillMaxWidth().selectable(selected = st.volumeControls == i, enabled = enabled) { onControls(i); choosing = false }
                        .alpha(if (enabled || st.volumeControls == i) 1f else 0.45f), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = st.volumeControls == i, onClick = null, enabled = enabled, modifier = Modifier.padding(12.dp))
                        Column {
                            Text(stringResource(label))
                            if (i == 2) Text(stringResource(R.string.volume_off_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.7f))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.ok)) } })
}

@Composable
private fun VolumeBar(level: Float, controls: Int, onVolume: (Float) -> Unit, onHold: () -> Unit, modifier: Modifier) {
    val set by rememberUpdatedState(onVolume)
    val hold by rememberUpdatedState(onHold)
    val off = controls == 2
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.height(34.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
        .pointerInput(Unit) { detectTapGestures(onLongPress = { hold() }) }
        .pointerInput(off) { if (!off) detectHorizontalDragGestures { change, _ -> set((change.position.x / size.width).coerceIn(0f, 1f)) } },
        contentAlignment = Alignment.CenterStart) {
        if (level >= 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(if (off) 1f else level.coerceIn(0f, 1f))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (off) 0.15f else 0.55f)))
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("VOL", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(when {
                off -> stringResource(R.string.volume_off_short)
                level < 0f -> "…"
                level <= 0.001f -> "−∞"
                else -> String.format(Locale.ROOT, "%.1f dB", volumeDb(level))
            }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A peak meter from -60 to 0 dBFS: green, yellow from -18, red from -3. Dim, and a tap away from being on, while nothing is heard. */
@Composable
private fun MeterBar(label: String, db: Float?, running: Boolean, onEnable: () -> Unit) {
    Row(Modifier.width(132.dp).clickable(enabled = !running, onClick = onEnable).alpha(if (running && db != null) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(30.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
        Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            val v = db ?: Meter.FLOOR
            val f = ((v - Meter.FLOOR) / -Meter.FLOOR).coerceIn(0f, 1f)
            Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(when { v >= -3f -> Color(0xFFFF3B30); v >= -18f -> Color(0xFFF0C000); else -> Color(0xFF2EBD59) }))
        }
    }
}
