package br.app.hxpad

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Process
import android.util.Log
import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.kept
import kotlin.math.abs
import kotlin.math.max

/**
 * The unit's audio read and written by the app itself (src/main/cpp/uac.h), for Android's own USB audio does not record all
 * eight channels on every device (the Chuwi of 31 December 2026 only plays to the unit). Meanwhile the three audio
 * interfaces are taken from Android's driver, and given back on every way out; an app killed in between gives them back when
 * it is opened again ([giveBackLeft]). The editor's interface, 0, is another one and goes on as it is.
 *
 * The recording interface is set before the playback one, as was needed on the unit.
 */
internal class UsbReamp(private val open: () -> UsbPort, private val allowed: () -> Boolean, private val taken: (Boolean) -> Unit) : Reamp {
    /**
     * Some devices' USB drops part of the sound now and then, and no packet says so. A take that lost more than [BEARABLE] of
     * it is played again, and after [TAKES] this device is said not to carry it: a wrong number is never given.
     */
    override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio = withUnit { port ->
        repeat(TAKES) { take(port, dry, tailSeconds, stopped)?.let { return@withUnit it } }
        throw Reamp.Failed(Reamp.Problem.USB, "$TAKES takes with holes")
    }

    /** null: it came with too many holes */
    private fun take(port: UsbPort, dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio? {
        val wanted = dry.size + (tailSeconds * Audio.RATE).toInt()
        val left = FloatArray(wanted); val right = FloatArray(wanted)
        val told = IntArray(STATS)
        val safe = FloatArray(dry.size) { dry[it].coerceIn(-DrySignal.PEAK, DrySignal.PEAK) }
        val sink = object : UacSink {
            override fun stopped() = stopped()
            override fun heard(left: FloatArray, right: FloatArray) = false
        }
        val result = port.stream(safe, left, right, sink, told)
        said(port, result, told, left, right)
        fail(port, result, told)
        // what was missing from the playback is not known in length, so not even one is let through
        return if (told[GAPS_OUT] > 0 || lossy(told)) null else Audio(listOf(left, right))
    }

    /** A packet is 6 samples; what the system had no room for is in what was lost by the clock. */
    private fun lossy(told: IntArray) = told[LOST] + 6 * (told[BAD_IN] + told[BAD_OUT]) > told[FRAMES_IN] * BEARABLE

    override fun listen(heard: (FloatArray, FloatArray) -> Boolean) = withUnit { port ->
        val told = IntArray(STATS)
        val sink = object : UacSink {
            override fun stopped() = false
            // each piece is the listener's own to keep
            override fun heard(left: FloatArray, right: FloatArray) = heard(left.copyOf(), right.copyOf())
        }
        val result = port.stream(FloatArray(0), null, null, sink, told)
        said(port, result, told, null, null)
        fail(port, result, told)
        if (lossy(told)) throw Reamp.Failed(Reamp.Problem.USB, "${told[LOST]} samples lost")
    }

    /** Holes and lengths, numbers only: what a measurement that came out otherwise is looked into by. */
    private fun said(port: UsbPort, result: Int, told: IntArray, left: FloatArray?, right: FloatArray?) {
        var peak = 0f
        var first = -1
        if (left != null && right != null) for (i in left.indices) { val x = max(abs(left[i]), abs(right[i])); if (x > peak) peak = x; if (first < 0 && x > AUDIBLE) first = i }
        Log.i("hxpad", "usb audio on ${port.name}: result $result, packets in ${told[PACKETS_IN]} bad ${told[BAD_IN]} empty ${told[EMPTY_IN]}, samples in ${told[FRAMES_IN]} out ${told[FRAMES_OUT]}, " +
            "out bad ${told[BAD_OUT]}, gaps ${told[GAPS_IN]}/${told[GAPS_OUT]}, lost ${told[LOST]}, peak $peak, first sound at $first")
    }

    private fun fail(port: UsbPort, result: Int, told: IntArray) {
        when (result) {
            0 -> return
            -ECANCELED -> throw Reamp.Failed(Reamp.Problem.STOPPED)
            -ENOMEM -> throw OutOfMemoryError()
            -ENODEV -> throw Reamp.Failed(Reamp.Problem.LOST, "unplugged")
        }
        // this device's USB does not take the sound out any more; seen to last until the unit is plugged in again
        if (result == OUTPUT_STUCK) { UsbCheck.refused(port.name); throw Reamp.Failed(Reamp.Problem.USB, "nothing played leaves") }
        // nothing ever came: it is this device's USB that does not carry it, as far as can be told
        if (told[FRAMES_IN] == 0) UsbCheck.refused(port.name)
        throw Reamp.Failed(Reamp.Problem.LOST, "errno ${-result}")
    }

    private fun <T> withUnit(what: (UsbPort) -> T): T = synchronized(UsbSound) {
        if (!allowed()) throw Reamp.Failed(Reamp.Problem.BUSY_OR_DENIED, "no microphone permission")
        UsbSound.take()
        try {
            val port = open()
            val claimed = mutableListOf<Int>()
            try {
                // said before it is done: killed in the middle, the next start knows
                taken(true)
                for (i in INTERFACES) { if (!port.claim(i)) throw Reamp.Failed(Reamp.Problem.BUSY_OR_DENIED, "interface $i"); claimed += i }
                port.rate()?.let { if (it != Audio.RATE) throw Reamp.Failed(Reamp.Problem.RATE, "$it") }
                for ((i, alt) in listOf(PLAY to 0, RECORD to 0, RECORD to 1, PLAY to 1)) if (!port.select(i, alt)) {
                    UsbCheck.refused(port.name)
                    throw Reamp.Failed(Reamp.Problem.FORMAT, "interface $i/$alt")
                }
                return what(port)
            } finally {
                if (PLAY in claimed) runCatching { port.select(PLAY, 0) }
                if (RECORD in claimed) runCatching { port.select(RECORD, 0) }
                for (i in claimed.reversed()) runCatching { port.release(i) }
                // by the control interface the system's driver takes all three again
                if (claimed.isEmpty() || runCatching { port.giveBack() }.getOrDefault(false)) taken(false)
                runCatching { port.close() }
            }
        } finally { UsbSound.done() }
    }

    private companion object {
        const val PLAY = 2
        const val RECORD = 3
        val INTERFACES = listOf(1, PLAY, RECORD)
        const val AUDIBLE = 0.001f
        const val ENOMEM = 12
        const val ENODEV = 19
        const val ECANCELED = 125
        /** uac.h's UAC_OUTPUT_STUCK */
        const val OUTPUT_STUCK = -10001
        const val TAKES = 3
        /** On the Chuwi takes that lost up to 3 % gave the volumes within 0.2 dB of the right ones, and those that lost 4 to 11 % were up to 0.5 dB off. */
        const val BEARABLE = 0.03
        const val STATS = 9
        const val PACKETS_IN = 0
        const val BAD_IN = 1
        const val EMPTY_IN = 2
        const val FRAMES_IN = 3
        const val FRAMES_OUT = 4
        const val BAD_OUT = 5
        const val GAPS_IN = 6
        const val GAPS_OUT = 7
        const val LOST = 8
    }
}

/** What [UsbReamp] does with the unit, so that a test can stand in for it. */
internal interface UsbPort : AutoCloseable {
    /** the unit's address on this device's USB: another one each time it is plugged in */
    val name: String
    fun claim(iface: Int): Boolean
    fun select(iface: Int, alt: Int): Boolean
    fun release(iface: Int)
    /** what the unit says its clock runs at; null where it does not say */
    fun rate(): Int?
    fun stream(dry: FloatArray, left: FloatArray?, right: FloatArray?, sink: UacSink, told: IntArray): Int
    /** hands the audio back to the system's driver; false: it did not take it */
    fun giveBack(): Boolean
}

/** Called by the native code as it goes, on the thread that called it. */
internal interface UacSink {
    fun stopped(): Boolean
    fun heard(left: FloatArray, right: FloatArray): Boolean
}

internal object Uac {
    /** whether this copy of the app has the native part for this processor */
    val loads by lazy { runCatching { System.loadLibrary("hxuac") }.isSuccess }
    external fun stream(fd: Int, dry: FloatArray, left: FloatArray?, right: FloatArray?, sink: UacSink, told: IntArray): Int
    external fun reattach(fd: Int, iface: Int): Int
}

/** That the unit's sound is taken from Android just now: the level meters let go of it and come back after. */
internal object UsbSound {
    @Volatile var busy = false
        private set
    @Volatile var times = 0
        private set
    /** the meters read 25 ms at a time: this long and they have let go */
    private const val LET_GO_MS = 100L
    fun take() { busy = true; times++; Thread.sleep(LET_GO_MS) }
    fun done() { busy = false }

    private const val KEPT = "usb-audio"
    private const val TAKEN = "taken"
    // written at once: what it is for is an app that dies the moment after
    @android.annotation.SuppressLint("ApplySharedPref")
    fun mark(context: Context, taken: Boolean) { context.kept(KEPT).edit().putBoolean(TAKEN, taken).commit() }

    /** An app killed while it held the unit's audio left it with no driver: given back now. True when it was. */
    fun giveBackLeft(context: Context, open: () -> UsbPort = { AndroidPort.open(context) }): Boolean {
        // asked without waiting for a measurement, which holds the lock as long as it lasts and gives back itself
        if (busy) return false
        synchronized(this) {
            if (!context.kept(KEPT).getBoolean(TAKEN, false)) return false
            val port = runCatching(open).getOrNull() ?: return false
            // already bound (the unit was plugged in again meanwhile) is as good
            try { port.giveBack() } finally { port.close() }
            mark(context, false)
            return true
        }
    }
}

internal class AndroidPort private constructor(private val device: UsbDevice, private val connection: UsbDeviceConnection) : UsbPort {
    override val name: String = device.deviceName
    private val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
    private fun at(id: Int, alt: Int = 0): UsbInterface? = interfaces.firstOrNull { it.id == id && it.alternateSetting == alt }

    override fun claim(iface: Int) = at(iface)?.let { connection.claimInterface(it, true) } == true
    override fun select(iface: Int, alt: Int) = at(iface, alt)?.let { connection.setInterface(it) } == true
    override fun release(iface: Int) { at(iface)?.let { connection.releaseInterface(it) } }

    override fun rate(): Int? {
        val id = clockSource(connection.rawDescriptors ?: return null) ?: return null
        val b = ByteArray(4)
        // GET CUR of the sampling frequency, of the audio control interface
        if (connection.controlTransfer(UsbConstants.USB_DIR_IN or 0x21, 1, 0x0100, (id shl 8) or 1, b, 4, 500) != 4) return null
        return b.foldRight(0) { x, a -> (a shl 8) or (x.toInt() and 255) }
    }

    override fun stream(dry: FloatArray, left: FloatArray?, right: FloatArray?, sink: UacSink, told: IntArray): Int {
        if (!Uac.loads) throw Reamp.Failed(Reamp.Problem.FORMAT, "no native part for this processor")
        val was = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        return try { Uac.stream(connection.fileDescriptor, dry, left, right, sink, told) } finally { Process.setThreadPriority(was) }
    }

    override fun giveBack() = Uac.loads && Uac.reattach(connection.fileDescriptor, 1) >= 0

    override fun close() = connection.close()

    companion object {
        fun open(context: Context): AndroidPort {
            val usb = context.getSystemService(UsbManager::class.java)
            val device = stomp(usb) ?: throw Reamp.Failed(Reamp.Problem.NO_DEVICE)
            if (!usb.hasPermission(device)) throw Reamp.Failed(Reamp.Problem.BUSY_OR_DENIED, "no USB permission")
            return AndroidPort(device, usb.openDevice(device) ?: throw Reamp.Failed(Reamp.Problem.BUSY_OR_DENIED))
        }

        fun stomp(usb: UsbManager): UsbDevice? = usb.deviceList.values.firstOrNull { it.vendorId == AndroidLink.LINE6 && it.productId == UsbCheck.HX_STOMP }

        /** The id of the first clock source among the descriptors (CS_INTERFACE 0x24, CLOCK_SOURCE 0x0A). */
        fun clockSource(d: ByteArray): Int? {
            var i = 0
            while (i + 3 < d.size) {
                val length = d[i].toInt() and 255
                if (length == 0) return null
                if (d[i + 1].toInt() == 0x24 && d[i + 2].toInt() == 0x0a) return d[i + 3].toInt() and 255
                i += length
            }
            return null
        }
    }
}
