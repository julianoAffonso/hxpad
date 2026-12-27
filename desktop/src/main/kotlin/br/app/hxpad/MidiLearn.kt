package br.app.hxpad

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.onMain
import br.app.hxpad.platform.stringResource
import javax.sound.midi.MidiDevice
import javax.sound.midi.MidiMessage
import javax.sound.midi.MidiSystem
import javax.sound.midi.Receiver
import javax.sound.midi.Sequencer
import javax.sound.midi.Synthesizer

/**
 * The MIDI pedals of this computer, listened to while a CC is being learned and let go after: by USB, or by Bluetooth once the system
 * has them paired. Only the unit's own port is left alone. What is seen of it changes on the screens' thread alone.
 */
internal class MidiEars(private val devices: () -> List<MidiDevice> = ::system, private val everyMs: Long = 1000) {
    data class Heard(val channel: Int, val cc: Int, val from: String)
    /** the names of the pedals listened to */
    var names by mutableStateOf(emptyList<String>()); private set
    var heard by mutableStateOf<Heard?>(null); private set
    /** a note or a program came, and no CC yet */
    var otherKind by mutableStateOf(false); private set
    @Volatile private var turn: Any? = null

    fun start() {
        if (turn != null) return
        val mine = Any().also { turn = it }
        heard = null; otherKind = false
        looks.execute {
            val open = HashMap<String, MidiDevice>()
            try {
                // pedals come and go, and nobody tells of it: looked at once a second
                while (turn === mine) {
                    val now = runCatching(devices).getOrDefault(emptyList()).filter { hears(it) && !isUnit(it.deviceInfo) }.associateBy { key(it.deviceInfo) }
                    (open.keys - now.keys).forEach { k -> open.remove(k)?.let { runCatching(it::close) } }
                    // one that does not open (another program has it to itself) is tried again at the next look
                    for ((k, d) in now) if (k !in open) runCatching { listen(d, mine) }.onSuccess { open[k] = d }.onFailure { runCatching(d::close) }
                    val names = open.values.map { name(it.deviceInfo) }.distinct().sorted()
                    onMain { if (turn === mine) this.names = names }
                    pause(everyMs)
                }
            } finally { open.values.forEach { runCatching(it::close) } }
        }
    }

    fun stop() { turn = null; names = emptyList() }

    private fun listen(d: MidiDevice, mine: Any) {
        val from = name(d.deviceInfo)
        val reader = CcReader({ onMain { if (turn === mine) otherKind = true } }) { channel, cc, _ -> onMain { if (turn === mine && cc in 1..127) heard = Heard(channel, cc, from) } }
        d.open()
        d.transmitter.receiver = object : Receiver {
            override fun send(message: MidiMessage, timeStamp: Long) = reader.read(message.message, 0, message.length)
            override fun close() {}
        }
    }

    companion object {
        // one thread for all the looks, ever: a Mac tells what was plugged in to the one that first asked, and Java's list is only that
        private val looks = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "midi-ears").apply { isDaemon = true } }
        /** Waits, taking in what a Mac has to tell meanwhile: without that a pedal plugged in later is never in the list (seen on one, 27/12/2026). */
        private fun pause(ms: Long) {
            val news = news ?: return Thread.sleep(ms)
            val end = System.nanoTime() + ms * 1_000_000
            while (true) {
                val left = end - System.nanoTime()
                if (left <= 0) return
                if (runCatching { news(minOf(left / 1e9, 0.2)) }.getOrDefault(false)) Thread.sleep(minOf(left / 1_000_000, 200))      // nothing to wait on yet
            }
        }
        /** a turn of the system's own loop of this thread; true: it has nothing to listen to */
        private val news: ((Double) -> Boolean)? = if ("mac" !in System.getProperty("os.name").lowercase()) null else runCatching {
            val cf = com.sun.jna.NativeLibrary.getInstance("CoreFoundation")
            val run = cf.getFunction("CFRunLoopRunInMode"); val mode = cf.getGlobalVariableAddress("kCFRunLoopDefaultMode").getPointer(0)
            fun(s: Double) = run.invokeInt(arrayOf(mode, s, 0.toByte())) == 1
        }.getOrNull()
        private fun system() = MidiSystem.getMidiDeviceInfo().mapNotNull { runCatching { MidiSystem.getMidiDevice(it) }.getOrNull() }
        private fun key(i: MidiDevice.Info) = "${i.name}|${i.vendor}|${i.description}"
        private fun name(i: MidiDevice.Info) = i.name.ifBlank { "MIDI" }
        /** what sends, and is no part of Java itself */
        private fun hears(d: MidiDevice) = d.maxTransmitters != 0 && d !is Sequencer && d !is Synthesizer
        /** Line 6's own devices, the HX Stomp among them, as each system names them */
        internal fun isUnit(i: MidiDevice.Info) = "${i.name} ${i.vendor} ${i.description}".let { "line 6" in it.lowercase() || "line6" in it.lowercase() || "hx stomp" in it.lowercase() }
    }
}

/** What is seen while it listens: how to plug a pedal in, waiting for a move, what was heard. */
@Composable
internal fun LearnPanel(ears: MidiEars) {
    val heard = ears.heard
    Text(when {
        heard != null -> stringResource(R.string.learn_heard, heard.cc, heard.channel, heard.from)
        ears.otherKind -> stringResource(R.string.learn_other)
        ears.names.isEmpty() -> if (!br.app.hxpad.desktop.onWindows) stringResource(R.string.learn_none) else if (br.app.hxpad.platform.Resources.portuguese)
            "Ligue seu pedal ou interface MIDI neste computador por USB. No Windows este programa não enxerga um pedal Bluetooth."
            else "Plug your MIDI pedal or MIDI interface into this computer by USB. A Bluetooth pedal is not seen by this program on Windows."
        else -> stringResource(R.string.learn_move, ears.names.joinToString())
    }, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
}

/** The controllers' ears while [on], closed when it is not or when the window goes. */
@Composable
internal fun rememberMidiEars(on: Boolean): MidiEars {
    val ears = remember { MidiEars() }
    DisposableEffect(on) { if (on) ears.start(); onDispose { ears.stop() } }
    return ears
}
