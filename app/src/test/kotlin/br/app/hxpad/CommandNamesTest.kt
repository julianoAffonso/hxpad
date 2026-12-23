@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package br.app.hxpad

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A command's values by the names the unit's screen and HX Edit give them, where they showed as bare numbers: the MMC message,
 * a Hotkey's modifiers and key, latching or momentary, the Preset, Snapshot and Looper commands' values, the wait in
 * milliseconds, a note by its name, and a bank or a program as MIDI counts it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w1280dp-h800dp-mdpi", application = android.app.Application::class)
class CommandNamesTest {
    @get:Rule val compose = createComposeRule()
    private val dir = System.getProperty("pictures.dir") ?: "build/outputs/pictures"
    private val app get() = RuntimeEnvironment.getApplication()
    private val labels by lazy { Labels.load(app) }
    private fun field(type: Int, name: String) = Commands.fields(type).first { it.name == name }
    private fun short(type: Int, vararg values: Int) = Commands.short(app.resources, labels, Preset.Command(6, type, values.toList()))

    /** A choice has a name for every value of the firmware's range for it, no more and no fewer. */
    @Test fun everyChoiceIsNamedOverItsWholeRange() {
        var choices = 0
        for ((type, kind) in Commands.TYPES) for (f in kind.second) {
            assertTrue("$type ${f.name} has a range", f.max >= f.min)
            if (f.names.isEmpty()) continue
            choices++
            assertEquals("$type ${f.name}", f.max + 1, f.names.size)
            assertTrue("$type ${f.name}: the names differ", f.names.toSet().size == f.names.size)
        }
        assertTrue(choices >= 20)
    }

    @Test fun theNamesAreTheUnitsOwnInItsOrder() {
        assertEquals(listOf("Stop", "Play", "Forward", "Rewind", "Pause", "Record", "Punch In", "Punch Out"), field(6, "Message").names)
        assertEquals(field(6, "Message").names, field(20, "Message").names)
        assertEquals(listOf("None", "Shift", "Alt", "Ctrl", "Cmd/Win"), field(12, "Modifier 2").names)
        val key = field(12, "Key-stroke")
        assertEquals(listOf("None", "A", "Z", "1", "0", "Enter", "Space", "\\", "Caps Lock", "F1", "F12", "Right Arrow", "Up Arrow", "Kpd 1", "Kpd 0", "Power"),
            listOf(0, 1, 26, 27, 36, 37, 41, 46, 54, 55, 66, 76, 79, 86, 95, 99).map { key.text(it) })
        assertEquals(listOf("Latching", "Momentary"), field(12, "Type").names)
        assertEquals(listOf("Latching", "Momentary"), field(2, "Type").names)
        assertEquals(listOf("Latching", "Momentary"), field(5, "Note Off").names)
        assertEquals(listOf("Press/Release", "Press/Hold"), field(15, "Behavior").names)
        assertEquals(listOf("None", "Next", "Previous", "Snapshot 1", "Snapshot 2", "Snapshot 3"), field(15, "Press").names)
        assertEquals("Play/Stop", field(16, "Press").text(3))
        assertEquals("Undo", field(17, "Function").text(14))
        assertEquals(1, field(17, "Function").min)
    }

    @Test fun aNumberReadAsTheUnitReadsIt() {
        val program = field(4, "Program")
        assertEquals(listOf("Off", "0", "11", "127"), listOf(0, 1, 12, 128).map { program.text(it) })
        val note = field(5, "Note")
        assertEquals(listOf("C-1", "C#-1", "C3", "C4", "C#4", "F#9", "G9"), listOf(0, 1, 48, 60, 61, 126, 127).map { note.text(it) })
        val preset = field(14, "Preset")
        assertEquals(listOf("Next", "Previous", "000", "003", "125"), listOf(0, 1, 2, 5, 127).map { preset.text(it) })
        assertEquals(127, preset.max)
        val wait = field(17, "Wait Time")
        assertEquals(listOf("0 ms", "150 ms", "1000 ms"), listOf(0, 3, 20).map { wait.text(it) })
        assertEquals(20, wait.max)
        assertEquals("Base", field(1, "MIDI Channel").text(0))
        assertEquals("64", field(1, "CC #").text(64))
    }

    @Test fun aCommandInAFewLetters() {
        assertEquals("MMC Play", short(6, 1))
        assertEquals("Ctrl+Shift+A", short(12, 3, 1, 0, 1, 1))
        assertEquals("F5", short(12, 0, 0, 0, 59, 0))
        assertEquals("None", short(12, 0, 0, 0, 0, 1))
        assertEquals("Preset 003", short(14, 5))
        assertEquals("Preset Next", short(14, 0))
        assertEquals("Snapshot Next", short(15, 0, 1, 0))
        assertEquals("Snapshot Snapshot 2 · Previous", short(15, 1, 4, 2))
        assertEquals("Looper Play/Stop", short(16, 0, 3, 0))
        assertEquals("Looper Record", short(17, 4, 0))
        assertEquals("PC 11 · bank 0/1 · ch Base", short(4, 0, 1, 2, 12))
        assertEquals("Note C4 · vel 100 · ch 1", short(5, 1, 60, 100, 1))
        val said = Commands.sentence(app.resources, labels, 2, 20, listOf(5, 3), false)
        assertTrue(said, "“Record”" in said && "150 ms" in said)
        assertTrue(Commands.sentence(app.resources, labels, 6, 12, listOf(3, 0, 0, 1, 1), false).contains("(Ctrl+A)"))
    }

    @Config(qualifiers = "pt-rBR-w1280dp-h800dp-mdpi")
    @Test fun inPortugueseTheWordsAreAndAKeysCapIsNot() {
        assertEquals("MMC Tocar", short(6, 1))
        assertEquals("Preset Próximo", short(14, 0))
        assertEquals("Looper Tocar/Parar", short(16, 0, 3, 0))
        assertEquals("Momentâneo", field(12, "Type").text(1) { labels(it) })
        // the key called Pause is the key, not the word; no key at all is "none"
        assertEquals("Pause", field(12, "Key-stroke").text(69) { labels(it) })
        assertEquals("Nenhuma", field(12, "Key-stroke").text(0) { labels(it) })
        assertEquals("Pausar", field(6, "Message").text(4) { labels(it) })
    }

    /** The editor of a command says the names: on its knobs and its two keys, to the eye and to the accessibility services. */
    private fun editors(size: String) {
        var shot by mutableStateOf(0)
        val kinds = listOf("hotkey" to Preset.Command(7, 12, listOf(3, 1, 0, 19, 1)), "mmc" to Preset.Command(2, 20, listOf(5, 3)), "snapshot" to Preset.Command(8, 15, listOf(1, 4, 2)),
            "looper" to Preset.Command(9, 16, listOf(0, 6, 0)), "preset" to Preset.Command(6, 14, listOf(5)), "note" to Preset.Command(6, 5, listOf(1, 61, 100, 1)))
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) {
                androidx.compose.runtime.key(shot) { CommandEditor(kinds[shot].second, labels, false, Modifier.padding(16.dp)) { _, _ -> } }
            } } }
        }
        for (i in kinds.indices) {
            shot = i
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$dir/command-names-${kinds[i].first}-$size.png")
        }
    }
    @Test fun editorsTablet() {
        editors("tablet")
        // the last one drawn is the Note On: its note by name
        assertEquals("C#4", compose.onNodeWithContentDescription("Note").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }
    @Config(qualifiers = "en-rUS-w360dp-h740dp-xhdpi") @Test fun editorsPhone() = editors("phone-standing")
    @Config(qualifiers = "pt-rBR-w360dp-h740dp-xhdpi") @Test fun editorsPhonePt() = editors("phone-standing-pt")
    @Config(qualifiers = "pt-rBR-w1280dp-h800dp-mdpi") @Test fun editorsTabletPt() = editors("tablet-pt")
}
