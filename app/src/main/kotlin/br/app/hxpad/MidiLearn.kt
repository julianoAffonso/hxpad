package br.app.hxpad

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/** Reads the Control Change messages out of a MIDI stream, which may come cut anywhere and with the status byte left out. */
class CcReader(private val heard: (channel: Int, cc: Int, value: Int) -> Unit) {
    private var status = 0
    private var first = -1

    fun read(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size) {
        for (i in offset until offset + count) {
            val b = bytes[i].toInt() and 0xff
            when {
                b >= 0xf8 -> {}                                    // clock and the like may fall inside any message
                b >= 0xf0 -> { status = 0; first = -1 }
                b >= 0x80 -> { status = b; first = -1 }
                status and 0xf0 != 0xb0 -> {}
                first < 0 -> first = b
                else -> { heard((status and 0x0f) + 1, first, b); first = -1 }
            }
        }
    }
}

/** The MIDI controllers plugged into this device, listened to while a CC is being learned. Everything is told on the main thread. */
class MidiEars(context: Context) {
    data class Heard(val channel: Int, val cc: Int, val from: String)

    private val midi = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val main = Handler(Looper.getMainLooper())
    private val open = ArrayList<MidiDevice>()
    private var listening = false
    /** the names of the controllers there are */
    var names by mutableStateOf(emptyList<String>()); private set
    var heard by mutableStateOf<Heard?>(null); private set

    private val coming = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) { listen(device) }
        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            open.filter { it.info.id == device.id }.forEach { runCatching { it.close() }; open -= it }
            told()
        }
    }

    @Suppress("DEPRECATION") // the list by transport is of Android 13 on
    fun start() {
        val midi = midi ?: return
        if (listening) return
        listening = true
        heard = null
        midi.registerDeviceCallback(coming, main)
        midi.devices.forEach(::listen)
    }

    fun stop() {
        if (!listening) return
        listening = false
        midi?.unregisterDeviceCallback(coming)
        open.forEach { runCatching { it.close() } }
        open.clear()
        told()
    }

    private fun name(i: MidiDeviceInfo) = i.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: i.properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT) ?: "MIDI"
    private fun told() { names = open.map { name(it.info) }.distinct() }

    private fun listen(info: MidiDeviceInfo) {
        if (info.outputPortCount == 0 || open.any { it.info.id == info.id }) return
        midi?.openDevice(info, { device ->
            if (device == null) return@openDevice
            if (!listening || open.any { it.info.id == info.id }) { runCatching { device.close() }; return@openDevice }
            open += device
            told()
            for (port in 0 until info.outputPortCount) {
                val reader = CcReader { channel, cc, _ -> main.post { if (listening && cc in 1..127) heard = Heard(channel, cc, name(info)) } }
                device.openOutputPort(port)?.connect(object : MidiReceiver() {
                    override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) = reader.read(msg, offset, count)
                })
            }
        }, main)
    }
}

/** What the window says while it listens: nothing plugged in, waiting for a move, or what was heard. */
@Composable
internal fun learnSaid(names: List<String>, heard: MidiEars.Heard?): String = when {
    heard != null -> stringResource(R.string.learn_heard, heard.cc, heard.channel, heard.from)
    names.isEmpty() -> stringResource(R.string.learn_none)
    else -> stringResource(R.string.learn_move, names.joinToString())
}

/** The controllers' ears while [on], closed when it is not or when the window goes. */
@Composable
internal fun rememberMidiEars(on: Boolean): MidiEars {
    val context = LocalContext.current
    val ears = remember { MidiEars(context) }
    DisposableEffect(on) { if (on) ears.start(); onDispose { ears.stop() } }
    return ears
}
