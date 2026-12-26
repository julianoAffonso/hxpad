package br.app.hxpad

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.Closeable
import java.util.UUID

/**
 * Reads the Control Change messages out of a MIDI stream, which may come cut anywhere and with the status byte left out.
 * Every value counts: some pedals have two buttons on one CC, one of them sending only 0. [other] tells of a note or a
 * program, which a pedal set up for something else sends and which moves nothing here.
 */
class CcReader(private val other: () -> Unit = {}, private val heard: (channel: Int, cc: Int, value: Int) -> Unit) {
    private var status = 0
    private var first = -1

    fun read(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size) {
        for (i in offset until offset + count) {
            val b = bytes[i].toInt() and 0xff
            when {
                b >= 0xf8 -> {}                                    // clock and the like may fall inside any message
                b >= 0xf0 -> { status = 0; first = -1 }
                b >= 0x80 -> { status = b; first = -1; if (b and 0xf0 == 0x90 || b and 0xf0 == 0xc0) other() }
                status and 0xf0 != 0xb0 -> {}
                first < 0 -> first = b
                else -> { heard((status and 0x0f) + 1, first, b); first = -1 }
            }
        }
    }
}

/**
 * A pedal that is listened to. Android does not close a USB device's ports with the device: one left open goes on being read,
 * on a thread of its own, for as long as the app lives. The ports go first, then the device.
 */
internal class OpenPedal(val id: Int, val name: String, private val ports: List<Closeable>, private val device: Closeable) : Closeable {
    override fun close() = (ports + device).forEach { runCatching { it.close() } }
}

/**
 * The MIDI pedals of this device, by USB or Bluetooth, listened to while a CC is being learned and let go after. A pedal may
 * come through a USB MIDI interface, a sound card with MIDI too; only the unit's own port is left alone, for the app is using
 * that device. From real pedals, by way of the Stagebook app: a Bluetooth one may come with no name. All on the main thread.
 */
class MidiEars(private val context: Context) {
    data class Heard(val channel: Int, val cc: Int, val from: String)

    private val midi = if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_MIDI)) context.getSystemService(MidiManager::class.java) else null
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())
    private val open = ArrayList<OpenPedal>()
    private var listening = false
    private var chosen = ""
    /** the names of the pedals listened to */
    var names by mutableStateOf(emptyList<String>()); private set
    var heard by mutableStateOf<Heard?>(null); private set
    /** a note or a program came, and no CC yet */
    var otherKind by mutableStateOf(false); private set
    /** the Bluetooth pedals in sight, and whether they are being looked for */
    var found by mutableStateOf(emptyList<BluetoothDevice>()); private set
    var scanning by mutableStateOf(false); private set
    var bluetoothOff by mutableStateOf(false); private set
    val hasBluetooth get() = midi != null && bluetooth != null

    private val coming = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) { listen(device) }
        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            open.filter { it.id == device.id }.forEach { it.close(); open -= it }
            told()
        }
    }
    private val seen = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) { if (found.none { it.address == result.device.address }) found = found + result.device }
        override fun onScanFailed(error: Int) { scanning = false }
    }
    private val enough = Runnable { stopScan() }

    @Suppress("DEPRECATION") // the calls by transport are of Android 13 on; the list without it is the same devices
    fun start() {
        val midi = midi ?: return
        if (listening) return
        listening = true
        heard = null
        otherKind = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) midi.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, { main.post(it) }, coming)
        else midi.registerDeviceCallback(coming, main)
        midi.devices.forEach(::listen)
    }

    fun stop() {
        stopScan()
        if (!listening) return
        listening = false
        midi?.unregisterDeviceCallback(coming)
        open.forEach { it.close() }
        open.clear()
        found = emptyList()
        told()
    }

    /** What Android asks the user before Bluetooth is searched: from 12 on its own permissions, before that the location's. */
    val permissions: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    fun allowed() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Looks for Bluetooth MIDI pedals for some seconds. */
    @SuppressLint("MissingPermission") // allowed() is asked first
    fun scan() {
        if (!listening || scanning || !allowed()) return
        bluetoothOff = bluetooth?.isEnabled != true
        val scanner = bluetooth?.takeIf { !bluetoothOff }?.bluetoothLeScanner ?: return
        found = emptyList()
        scanning = runCatching {
            scanner.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(BLE_MIDI)).build()), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), seen)
        }.isSuccess
        if (scanning) main.postDelayed(enough, SCAN_MS)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        main.removeCallbacks(enough)
        if (scanning) runCatching { bluetooth?.bluetoothLeScanner?.stopScan(seen) }
        scanning = false
    }

    @SuppressLint("MissingPermission")
    fun nameOf(d: BluetoothDevice): String = runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: d.address

    @SuppressLint("MissingPermission")
    fun connect(d: BluetoothDevice) {
        stopScan()
        chosen = nameOf(d)
        runCatching { midi?.openBluetoothDevice(d, { it?.let(::attach) }, main) }
    }

    private fun name(i: MidiDeviceInfo) = i.properties.getString(MidiDeviceInfo.PROPERTY_NAME)?.takeIf { it.isNotBlank() }
        ?: chosen.takeIf { it.isNotEmpty() && i.type == MidiDeviceInfo.TYPE_BLUETOOTH } ?: "MIDI"
    private fun told() { names = open.map { it.name }.distinct() }

    /** A USB pedal is opened as it is found; a Bluetooth one comes by [connect], and other apps' own devices are none. */
    private fun listen(info: MidiDeviceInfo) {
        if (info.type != MidiDeviceInfo.TYPE_USB || info.outputPortCount == 0 || open.any { it.id == info.id }) return
        @Suppress("DEPRECATION")
        val usb = info.properties.getParcelable<UsbDevice>(MidiDeviceInfo.PROPERTY_USB_DEVICE)
        if (usb != null && isUnit(usb.vendorId)) return
        midi?.openDevice(info, { it?.let(::attach) }, main)
    }

    private fun attach(device: MidiDevice) {
        val info = device.info
        if (!listening || open.any { it.id == info.id }) { runCatching { device.close() }; return }
        val ports = info.ports.filter { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }.mapNotNull { port ->
            val reader = CcReader({ main.post { if (listening) otherKind = true } }) { channel, cc, _ -> main.post { if (listening && cc in 1..127) heard = Heard(channel, cc, name(info)) } }
            device.openOutputPort(port.portNumber)?.also { it.connect(object : MidiReceiver() {
                override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) = reader.read(msg, offset, count)
            }) }
        }
        open += OpenPedal(info.id, name(info), ports, device)
        told()
    }

    companion object {
        private val BLE_MIDI: UUID = UUID.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700")
        private const val SCAN_MS = 15_000L
        /** Line 6's own USB devices, the HX Stomp among them. */
        internal fun isUnit(vendor: Int) = vendor == 0x0e41
    }
}

/** What is seen while it listens: how to plug a pedal in, the Bluetooth ones in sight, waiting for a move, what was heard. */
@Composable
internal fun LearnPanel(ears: MidiEars) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ears.scan() }
    val heard = ears.heard
    Column(Modifier.padding(top = 8.dp)) {
        Text(when {
            heard != null -> stringResource(R.string.learn_heard, heard.cc, heard.channel, heard.from)
            ears.otherKind -> stringResource(R.string.learn_other)
            ears.names.isEmpty() -> stringResource(R.string.learn_none)
            else -> stringResource(R.string.learn_move, ears.names.joinToString())
        }, style = MaterialTheme.typography.bodyMedium)
        if (ears.names.isEmpty() && ears.hasBluetooth) {
            for (d in ears.found) TextButton(onClick = { ears.connect(d) }) { Text(ears.nameOf(d)) }
            if (ears.bluetoothOff) Text(stringResource(R.string.learn_bt_off), style = MaterialTheme.typography.bodyMedium)
            TextButton(enabled = !ears.scanning, onClick = { if (ears.allowed()) ears.scan() else ask.launch(ears.permissions) }) {
                Text(stringResource(if (ears.scanning) R.string.learn_bt_looking else R.string.learn_bt))
            }
        }
    }
}

/** The controllers' ears while [on], closed when it is not or when the window goes. */
@Composable
internal fun rememberMidiEars(on: Boolean): MidiEars {
    val context = LocalContext.current
    val ears = remember { MidiEars(context.applicationContext) }
    DisposableEffect(on) { if (on) ears.start(); onDispose { ears.stop() } }
    return ears
}
