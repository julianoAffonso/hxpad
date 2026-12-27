// What the app does with Android's own services and the computer's version does not do yet. Every one says so on its screen, or is not offered.
@file:Suppress("unused", "UNUSED_PARAMETER")

package br.app.hxpad

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.app.hxpad.core.Session
import br.app.hxpad.core.VersionNotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

object BuildConfig { const val TONE3000_CLIENT_ID = ""; val VERSION_NAME: String = System.getProperty("hxpad.version") ?: "0" }

/** The levels a customised firmware tells over USB; the computer's own sound input is not read. */
class Meter(context: Context) {
    data class Levels(val input: Float?, val output: Float)
    val levels = MutableStateFlow<Levels?>(null)
    val allowed get() = true
    @Volatile var fed = false
    fun feed(input: Float?, output: Float?) {
        fed = true
        if (output == null) { levels.value = null; return }
        val was = levels.value
        fun bar(peak: Float?, before: Float?) = peak?.let { maxOf(if (it <= 0f) FLOOR else maxOf(FLOOR, 20f * kotlin.math.log10(it)), (before ?: FLOOR) - FALL) }
        levels.value = Levels(bar(input, was?.input), bar(output, was?.output) ?: FLOOR)
    }
    fun reset() { fed = false }
    fun start() {}
    fun stop() { levels.value = null }
    companion object { const val FLOOR = -60f; private const val FALL = 4f }
}

object UnitWork {
    private val count = MutableStateFlow(0)
    val running: StateFlow<Int> = count
    private val installs = MutableStateFlow(0)
    val firmware: StateFlow<Int> = installs
    fun begin(context: Context? = null, firmware: Boolean = false) { synchronized(this) { count.value++; if (firmware) installs.value++ } }
    fun end(firmware: Boolean = false) { synchronized(this) { if (firmware) installs.value = (installs.value - 1).coerceAtLeast(0); count.value = (count.value - 1).coerceAtLeast(0) } }
}
val UiState.working: Boolean get() = backup != null || reordering || importing.isNotEmpty()

class BridgeFinder(context: Context) {
    data class Found(val name: String, val host: String, val port: Int, val id: String) { val address get() = if (port == br.app.hxpad.core.BridgeWire.PORT) host else "$host:$port" }
    val found = MutableStateFlow<List<Found>>(emptyList())
    fun start() {}
    fun stop() {}
}

object ErrorReports { @Volatile var screen = ""; @Volatile var unit = ""; fun background(error: Throwable) { error.printStackTrace() } }
object AutoBlocker { fun available(c: Context) = false; fun open(c: Context) {} }

@Composable private fun Later(what: String, onClose: () -> Unit) = Column(Modifier.padding(24.dp)) {
    Text(what); TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
}
@Composable fun InstallScreen(bridge: Bridges.Bridge?, lend: () -> Unit, takeBack: () -> Unit, onClose: () -> Unit, onInstalled: (android.net.Uri) -> Unit) = Later("Not in this prototype.", onClose)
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
