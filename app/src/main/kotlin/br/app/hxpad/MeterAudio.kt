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
import kotlin.math.log10
import kotlin.math.max

internal fun mayListen(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/**
 * Records from the unit's USB audio while it is [wanted], and tells the peaks it [heard]. Returns when there is no such device
 * or it stops; while the app itself has the unit's audio (a measurement, UsbReamp) it waits, and begins again after.
 */
internal fun listen(context: Context, wanted: () -> Boolean, heard: (Meter.Levels) -> Unit) {
    // an app killed while it measured left the unit's audio with no driver
    runCatching { UsbSound.giveBackLeft(context) }
    while (wanted()) {
        while (UsbSound.busy && wanted()) Thread.sleep(50)
        val times = UsbSound.times
        // Android takes a moment to list the device again, after it was given back
        var waits = BACK_WAITS
        while (waits > 0 && wanted() && input(context) == null) { waits--; Thread.sleep(100) }
        record(context, { wanted() && !UsbSound.busy }, heard)
        if (!UsbSound.busy && UsbSound.times == times) return
    }
}

private fun input(context: Context) = context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
    .firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }

@SuppressLint("MissingPermission")
private fun record(context: Context, wanted: () -> Boolean, heard: (Meter.Levels) -> Unit) {
    val audio = context.getSystemService(AudioManager::class.java)
    val device = input(context) ?: return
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
        var inDb = Meter.FLOOR
        var outDb = Meter.FLOOR
        while (wanted()) {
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
            heard(Meter.Levels(if (channels >= 6) inDb else null, outDb))
        }
    } finally {
        runCatching { r.stop() }
        r.release()
    }
}

private fun db(peak: Int) = if (peak <= 0) Meter.FLOOR else max(Meter.FLOOR, 20f * log10(peak / 32768f))
private const val RATE = 48000
private const val FRAMES = 1200       // 25 ms
private const val BACK_WAITS = 30     // of 100 ms
