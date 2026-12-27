// What the app does with Android's own services and the computer's version does not do yet. Every one says so on its screen, or is not offered.
@file:Suppress("unused", "UNUSED_PARAMETER")

package br.app.hxpad

import br.app.hxpad.platform.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import br.app.hxpad.platform.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

object BuildConfig { const val TONE3000_CLIENT_ID = ""; val VERSION_NAME: String = System.getProperty("hxpad.version") ?: "0" }

/** The levels come from a customised firmware, over USB; the unit's sound is not listened to here. */
internal fun mayListen(context: Context) = false
internal fun listen(context: Context, wanted: () -> Boolean, heard: (Meter.Levels) -> Unit) {}
object AutoBlocker { fun available(c: Context) = false; fun open(c: Context) {} }

/** A computer reads no QR code: the code is typed. */
@Composable fun QrScan(onFound: (Bridges.Bridge) -> Unit, onClose: () -> Unit) {}
@Composable internal fun rememberOnline(): State<Boolean> = remember { mutableStateOf(true) }

/** Learning a pedal by moving it: no MIDI is listened to here yet. */
internal class MidiEars { data class Heard(val channel: Int, val cc: Int, val from: String); val heard: Heard? = null }
@Composable internal fun rememberMidiEars(on: Boolean) = remember { MidiEars() }
@Composable internal fun LearnPanel(ears: MidiEars) = Text(stringResource(R.string.learn_none))

/** The program does not update itself yet: it neither asks for a new version nor offers one. */
class AppUpdater(context: Context) {
    val installedCode = 0L
    fun published(maxAgeMs: Long = 0): br.app.hxpad.core.PublishedVersion? = null
    fun publishedBridge(): String? = null
    fun download(progress: (Int) -> Unit): File = throw java.io.IOException("not here")
    fun install(context: Context, apk: File, free: () -> Unit, going: () -> Unit, stopped: () -> Unit, ended: (Boolean) -> Unit) { free(); stopped() }
    fun forget(ended: (Boolean) -> Unit) {}
    fun clean() {}
    fun declinedToday(code: Long) = true
    fun decline(code: Long) {}
    fun bridgeDeclinedToday(version: String) = true
    fun declineBridge(version: String) {}
}
