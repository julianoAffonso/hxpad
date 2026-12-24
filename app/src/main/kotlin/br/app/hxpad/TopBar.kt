package br.app.hxpad

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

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
fun LevelStrip(st: UiState, /** read only where they are drawn: they change up to forty times a second */ levels: State<Meter.Levels?>, onVolume: (Float) -> Unit, onControls: (Int) -> Unit, onMeters: () -> Unit, modifier: Modifier = Modifier,
               /** in a line with little room (a phone standing): the meters take what the line leaves, down to a short bar */
               tight: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    // the meters of a unit that does not tell its levels are heard on its USB audio: said before Android asks for the microphone
    var hearing by remember { mutableStateOf(false) }
    val running by remember(levels) { derivedStateOf { levels.value != null } }
    val off = st.volumeControls == 2
    fun text(level: Float) = when {
        level < 0f -> "…"
        level <= 0.001f -> "−∞ dB"
        else -> String.format(Locale.ROOT, "%.1f dB", volumeDb(level))
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tight) 4.dp else 10.dp)) {
        // the level as a text: a tap opens its small window
        Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable { open = true }.heightIn(min = 44.dp).padding(horizontal = if (tight) 6.dp else 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("VOL", fontSize = 9.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp, modifier = Modifier.alpha(0.7f))
            Text(if (off) stringResource(R.string.volume_off_short) else text(st.volume), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
        // the two meters, the input over the output
        Column(if (tight) Modifier.weight(1f) else Modifier.width(132.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MeterBar("IN", { levels.value?.input }, running) { hearing = true }
            MeterBar("OUT", { levels.value?.output }, running) { hearing = true }
        }
    }
    if (hearing) AppDialog(onDismissRequest = { hearing = false },
        title = { Text(stringResource(R.string.meters_title)) },
        text = { Text(stringResource(R.string.meters_text)) },
        confirmButton = { TextButton(onClick = { hearing = false; onMeters() }) { Text(stringResource(R.string.meters_hear)) } },
        dismissButton = { TextButton(onClick = { hearing = false }) { Text(stringResource(R.string.cancel)) } })
    if (open) AppDialog(onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.volume_title)) },
        text = {
            Column(Modifier.rolling()) {
                Row { Text(stringResource(R.string.volume_level), Modifier.weight(1f)); Text(if (off) stringResource(R.string.volume_off_short) else text(st.volume)) }
                Slider(value = st.volume.coerceIn(0f, 1f), enabled = !off && st.volume >= 0f, onValueChange = onVolume)
                Text(stringResource(R.string.volume_knob_what), Modifier.padding(top = 12.dp, bottom = 4.dp).alpha(0.8f))
                // Off is a customised firmware's choice: a unit without it is not offered it
                val choices = listOf(R.string.volume_phones, R.string.volume_main, R.string.volume_off).take(if (st.runs.has(br.app.hxpad.core.Firmware.VOLUME_OFF) || off) 3 else 2)
                for ((i, label) in choices.withIndex()) {
                    // Off is a customised firmware's choice: the unit takes it from its own menu only
                    val enabled = i < 2 || st.writesOwnSettings
                    Row(Modifier.fillMaxWidth().selectable(selected = st.volumeControls == i, enabled = enabled) { onControls(i) }
                        .alpha(if (enabled || st.volumeControls == i) 1f else 0.45f), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = st.volumeControls == i, onClick = null, enabled = enabled, modifier = Modifier.padding(10.dp))
                        Column {
                            Text(stringResource(label))
                            if (i == 2 && !st.writesOwnSettings) Text(stringResource(R.string.volume_off_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.7f))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.ok)) } })
}

/** A peak meter from -60 to 0 dBFS: green, yellow from -18, red from -3. Dim, and a tap away from being on, while nothing is heard. */
@Composable
private fun MeterBar(label: String, db: () -> Float?, running: Boolean, onEnable: () -> Unit) {
    val now by rememberUpdatedState(db)
    val heard by remember { derivedStateOf { now() != null } }
    Row(Modifier.fillMaxWidth().clickable(enabled = !running, onClick = onEnable).alpha(if (running && heard) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(30.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
        Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).drawBehind {
            val v = now() ?: Meter.FLOOR
            val f = ((v - Meter.FLOOR) / -Meter.FLOOR).coerceIn(0f, 1f)
            drawRect(when { v >= -3f -> Color(0xFFFF3B30); v >= -18f -> Color(0xFFF0C000); else -> Color(0xFF2EBD59) }, size = Size((size.width * f).roundToInt().toFloat(), size.height))
        })
    }
}
