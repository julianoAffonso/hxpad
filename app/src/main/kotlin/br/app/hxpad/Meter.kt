package br.app.hxpad

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.max

/**
 * The unit's input and output levels, heard on its USB audio: of the eight channels it sends, 1/2 are the main output (before
 * the Global EQ and the VOLUME knob) and 5/6 the dry input. Android's own USB audio driver holds those interfaces, so this is
 * a plain recording from that device: it needs the microphone permission, and nothing recorded is kept or leaves the app.
 * A device that hands over two channels only gives the output alone.
 */
class Meter(private val context: Context) {
    /** Peaks in dBFS, FLOOR and below as silence; input is null when the device gives no dry channels. */
    data class Levels(val input: Float?, val output: Float)

    /** null while not running */
    val levels = MutableStateFlow<Levels?>(null)
    /** the recording that is wanted, told from one that is still ending: each has a mark of its own */
    @Volatile private var wanted: Any? = null

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** the unit itself tells its levels (a customised firmware's): nothing is recorded */
    @Volatile var fed = false
        private set

    /** Peaks as the unit's firmware gives them, linear; null when a reading is missing. */
    fun feed(input: Float?, output: Float?) {
        if (!fed) { fed = true; stop() }
        if (output == null) { levels.value = null; return }
        val was = levels.value
        fun bar(peak: Float?, before: Float?) = peak?.let { max(if (it <= 0f) FLOOR else max(FLOOR, 20f * log10(it)), (before ?: FLOOR) - 4f) }
        levels.value = Levels(bar(input, was?.input), bar(output, was?.output) ?: FLOOR)
    }

    /** Another unit: whether it tells its levels is not known yet. */
    fun reset() { fed = false }

    fun start() {
        if (wanted != null || !allowed || fed) return
        val mine = Any()
        wanted = mine
        thread(name = "hx-meter") {
            try { record(mine) } catch (e: Exception) { android.util.Log.w("hxpad", "meter: $e") } finally { if (wanted === mine) stop() }
        }
    }

    fun stop() { wanted = null; levels.value = null }

    @SuppressLint("MissingPermission")
    private fun record(mine: Any) {
        val audio = context.getSystemService(AudioManager::class.java)
        val device = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET } ?: return
        var recorder: AudioRecord? = null
        var channels = 0
        for (n in listOf(8, 6, 2)) {
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                .apply { if (n == 2) setChannelMask(AudioFormat.CHANNEL_IN_STEREO) else setChannelIndexMask((1 shl n) - 1) }.build()
            val r = runCatching {
                AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.UNPROCESSED).setAudioFormat(format)
                    .setBufferSizeInBytes(n * 2 * FRAMES * 4).build()
            }.getOrNull() ?: continue
            if (r.state != AudioRecord.STATE_INITIALIZED || !r.setPreferredDevice(device)) { r.release(); continue }
            recorder = r
            channels = n
            break
        }
        val r = recorder ?: return
        android.util.Log.i("hxpad", "meter: $channels channels from ${device.productName}")
        try {
            r.startRecording()
            val buf = ShortArray(channels * FRAMES)
            var inDb = FLOOR
            var outDb = FLOOR
            while (wanted === mine) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) break
                var out = 0
                var inp = 0
                var i = 0
                while (i + channels <= n) {
                    out = max(out, max(kotlin.math.abs(buf[i].toInt()), kotlin.math.abs(buf[i + 1].toInt())))
                    if (channels >= 6) inp = max(inp, max(kotlin.math.abs(buf[i + 4].toInt()), kotlin.math.abs(buf[i + 5].toInt())))
                    i += channels
                }
                // a bar rises at once and falls at 30 dB a second
                val fall = 30f * (n / channels) / RATE
                outDb = max(db(out), outDb - fall)
                inDb = max(db(inp), inDb - fall)
                if (wanted === mine) levels.value = Levels(if (channels >= 6) inDb else null, outDb)
            }
        } finally {
            runCatching { r.stop() }
            r.release()
        }
    }

    private fun db(peak: Int) = if (peak <= 0) FLOOR else max(FLOOR, 20f * log10(peak / 32768f))

    companion object {
        const val FLOOR = -60f
        private const val RATE = 48000
        private const val FRAMES = 1200       // 25 ms
    }
}
