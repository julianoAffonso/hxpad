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

class BridgeFinder(context: Context) {
    data class Found(val name: String, val host: String, val port: Int, val id: String) { val address get() = if (port == br.app.hxpad.core.BridgeWire.PORT) host else "$host:$port" }
    val found = MutableStateFlow<List<Found>>(emptyList())
    fun start() {}
    fun stop() {}
}

/** The levels come from a customised firmware, over USB; the unit's sound is not listened to here. */
internal fun mayListen(context: Context) = false
internal fun listen(context: Context, wanted: () -> Boolean, heard: (Meter.Levels) -> Unit) {}
object AutoBlocker { fun available(c: Context) = false; fun open(c: Context) {} }

@Composable private fun Later(what: String, onClose: () -> Unit) = Column(Modifier.padding(24.dp)) {
    Text(what); TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
}
@Composable fun InstallScreen(bridge: Bridges.Bridge?, lend: () -> Unit, takeBack: () -> Unit, onClose: () -> Unit, onInstalled: (br.app.hxpad.platform.Uri) -> Unit) = Later("Not in this prototype.", onClose)
@Composable fun RamTrialScreen(lend: () -> Unit, takeBack: () -> Unit, onClose: () -> Unit) = Later("Not in this prototype.", onClose)
@Composable fun QrScan(onFound: (Bridges.Bridge) -> Unit, onClose: () -> Unit) = Later("Not in this prototype.", onClose)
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
