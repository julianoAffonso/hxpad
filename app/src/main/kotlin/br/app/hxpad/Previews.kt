package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Mp

/*
 * The knob and a block's panel as Android Studio draws them, with no unit and no device: the knob in each of its states, the
 * panel at the three widths the app lays itself out for. They are alive in the interactive preview: the knobs turn.
 */

/** A model made up for the previews, with one value of each kind a real one has. */
internal val PREVIEW_KNOBS = listOf(
    Catalog.Knob("Drive", "float", 0f, 1f, "knob", 0.62f), Catalog.Knob("Bass", "float", 0f, 1f, "knob", 0.5f),
    Catalog.Knob("Mid", "float", 0f, 1f, "knob", 0.56f), Catalog.Knob("Treble", "float", 0f, 1f, "knob", 0.64f),
    Catalog.Knob("Presence", "float", 0f, 1f, "knob", 0.4f), Catalog.Knob("Ch Vol", "float", 0f, 1f, "knob", 0.74f),
    Catalog.Knob("Level", "float", -60f, 6f, "db", 0f), Catalog.Knob("High Cut", "float", 500f, 20100f, "hz", 8000f),
    Catalog.Knob("Pan", "float", 0f, 1f, "pan", 0.5f), Catalog.Knob("Pitch", "float", -12f, 12f, "", 0f),
    Catalog.Knob("Voice", "int", 0f, 4f, "list", 3f, labels = mapOf(0 to "Sine", 1 to "Triangle", 2 to "Melodic Minor", 3 to "Saw Up", 4 to "Distortion")), Catalog.Knob("Interval", "int", -24f, 24f, "", 12f),
    Catalog.Knob("Fuzz Type", "int", 0f, 1f, "list", 0f, labels = mapOf(0 to "Fuzz 1", 1 to "Fuzz 2")), Catalog.Knob("Bright", "bool", 0f, 1f, "knob", 1f),
    Catalog.Knob("IR Select", "int", 1f, 128f, "dynamicList", 1f), Catalog.Knob("Wow Fluttr", "float", 0f, 1f, "knob", 0.36f),
)
internal val PREVIEW_VALUES: List<Mp> = listOf(Mp.F32(0.62f), Mp.F32(0.3f), Mp.F32(0.56f), Mp.F32(0.81f), Mp.F32(0f), Mp.F32(1f),
    Mp.F32(-12.5f), Mp.F32(20100f), Mp.F32(0.25f), Mp.F32(7f), Mp.Int(2), Mp.Int(-5), Mp.Int(1), Mp.Bool(true), Mp.Int(3), Mp.F32(0.36f))

/** The panel of the made-up model, its values alive: what the previews and the pictures made from them show. */
@Composable
internal fun PreviewPanel(locked: Boolean = false, lead: (@Composable () -> Unit)? = null) {
    var values by remember { mutableStateOf(PREVIEW_VALUES) }
    var on by remember { mutableStateOf(true) }
    var lock by remember { mutableStateOf(locked) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Knobs("Cali 400 Ch1", on, values, PREVIEW_KNOBS, { on = it }, { i, v -> values = values.toMutableList().also { it[i] = v } },
                locked = lock, onLock = { lock = it }, slots = mapOf(14 to "wav"), irs = listOf(br.app.hxpad.core.Session.Ir(2, "Mesa 4x12 SM57")),
                controls = mapOf(0 to "EXP 1", 6 to "SNAP"), onControl = {}, tint = colour("amp"), lead = lead,
                actions = listOf(PanelAction("+ Cab", keep = 1) {}, PanelAction("FS1", keep = 3) {}, PanelAction("Model", keep = 5) {}, PanelAction("Move", keep = 4) {}, PanelAction("Remove", keep = 2) {}),
                more = listOf(PanelAction("Copy this block") {}))
        }
    }
}

/** The knob's states side by side: continuous, at its ends, from the middle, with steps, with many steps, and locked. */
@Composable
internal fun PreviewKnobs() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (size in listOf(60.dp, 88.dp)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    var a by remember { mutableStateOf(0.62f) }
                    Knob(a, 0f..1f, { a = it }, "Drive", shown(a, 0f, 1f), default = 0.5f, tint = colour("amp"), size = size)
                    Knob(0f, 0f..1f, {}, "Low end", "0.0", default = 0.3f, tint = colour("distortion"), size = size)
                    Knob(20100f, 500f..20100f, {}, "High Cut", "20100", default = 8000f, tint = colour("eq"), size = size)
                    Knob(-12.5f, -60f..6f, {}, "Level", "-12.5", default = 0f, tint = colour("delay"), size = size)
                    Knob(0.25f, 0f..1f, {}, "Pan", "2.5", default = 0.5f, fromCentre = true, tint = colour("modulation"), size = size)
                    var steps by remember { mutableStateOf(2f) }
                    Knob(steps, 0f..4f, { steps = it }, "Voice", steps.toInt().toString(), steps = 4, default = 3f, tint = colour("reverb"), size = size)
                    Knob(-5f, -24f..24f, {}, "Interval", "-5", steps = 48, default = 12f, fromCentre = true, tint = colour("pitch"), size = size)
                    Knob(0.62f, 0f..1f, {}, "Locked", "6.2", enabled = false, default = 0.5f, tint = colour("amp"), size = size)
                }
            }
        }
    }
}

@Preview(name = "Knob")
@Composable
private fun KnobPreview() = PreviewKnobs()

@Preview(name = "Panel, phone standing", widthDp = 360, heightDp = 420)
@Composable
private fun PanelPhonePortraitPreview() = PreviewPanel()

@Preview(name = "Panel, phone lying down", widthDp = 760, heightDp = 290)
@Composable
private fun PanelPhoneLandscapePreview() = PreviewPanel()

@Preview(name = "Panel, tablet", widthDp = 1280, heightDp = 420)
@Composable
private fun PanelTabletPreview() = PreviewPanel()

@Preview(name = "Panel, locked", widthDp = 360, heightDp = 420)
@Composable
private fun PanelLockedPreview() = PreviewPanel(locked = true)
