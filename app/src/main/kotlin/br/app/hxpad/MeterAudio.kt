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

/** Records from the unit's USB audio while it is [wanted], and tells the peaks it [heard]. Returns when there is no such device or it stops. */
@SuppressLint("MissingPermission")
internal fun listen(context: Context, wanted: () -> Boolean, heard: (Meter.Levels) -> Unit) {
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
