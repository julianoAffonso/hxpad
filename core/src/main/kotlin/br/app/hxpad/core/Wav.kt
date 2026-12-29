package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A .wav file as a User IR of the unit: its first channel, at 48 kHz (resampled when the file has another rate), its first
 * 2,048 samples as little-endian float32, the last ones faded out when the file went on. PCM of 16, 24 or 32 bits and float32.
 */
object Wav {
    const val SAMPLES = 2048
    private const val RATE = 48000

    class Refused(why: String) : Exception(why)

    /** An IR as the unit keeps it (little-endian float32, mono) as a .wav file of 32-bit float at 48 kHz: [ir] reads it back the same. */
    fun file(samples: ByteArray): ByteArray = ByteBuffer.allocate(44 + samples.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + samples.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(3).putShort(1).putInt(RATE).putInt(RATE * 4).putShort(4).putShort(32)
        .put("data".toByteArray()).putInt(samples.size).put(samples).array()

    /** What a .wav says of itself: the audio's place in [file] and how to read one sample of it. Shared with [Audio.wav]. */
    internal class Opened(val channels: Int, val rate: Int, val width: Int, val data: IntRange, val read: (Int) -> Float)

    internal fun open(file: ByteArray): Opened {
        val b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at: Int) = if (at + 4 <= file.size) String(file, at, 4, Charsets.ISO_8859_1) else ""
        if (tag(0) != "RIFF" || tag(8) != "WAVE") throw Refused("not a .wav file")
        var at = 12L        // a size the file gives may be anything: counted so that it cannot wrap round
        var format = 0; var channels = 0; var rate = 0; var bits = 0
        var data: IntRange? = null
        while (at + 8 <= file.size) {
            val o = at.toInt()
            val size = b.getInt(o + 4)
            when (tag(o)) {
                "fmt " -> {
                    if (o + 24 > file.size) throw Refused("the .wav is cut short")
                    format = b.getShort(o + 8).toInt() and 0xffff; channels = b.getShort(o + 10).toInt(); rate = b.getInt(o + 12); bits = b.getShort(o + 22).toInt()
                    if (format == 0xfffe && size >= 26 && o + 34 <= file.size) format = b.getShort(o + 32).toInt() and 0xffff      // WAVE_FORMAT_EXTENSIBLE: the real one
                }
                "data" -> data = (o + 8) until minOf(file.size.toLong(), at + 8 + size.coerceAtLeast(0)).toInt()
            }
            if (size < 0) break
            at += 8L + size + (size and 1)
        }
        val d = data ?: throw Refused("the .wav has no audio")
        if (channels < 1 || rate < 8000) throw Refused("the .wav's format is not understood")
        val width = bits / 8
        val read = sample(format, bits, file)
        return Opened(channels, rate, width, d, read)
    }

    /** How the sample at an offset of [file] is read, in the formats this app reads. */
    internal fun sample(format: Int, bits: Int, file: ByteArray): (Int) -> Float {
        val b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        return when {
            format == 3 && bits == 32 -> { o -> b.getFloat(o) }
            format == 1 && bits == 16 -> { o -> b.getShort(o) / 32768f }
            format == 1 && bits == 24 -> { o -> (((file[o].toInt() and 0xff) or ((file[o + 1].toInt() and 0xff) shl 8) or (file[o + 2].toInt() shl 16))) / 8388608f }
            format == 1 && bits == 32 -> { o -> b.getInt(o) / 2147483648f }
            else -> throw Refused("a .wav of $bits bits (format $format): 16, 24 or 32-bit PCM or 32-bit float is read")
        }
    }

    /** How long a .wav plays. */
    fun seconds(file: ByteArray): Double = open(file).let { w -> (w.data.last + 1 - w.data.first) / (w.width.toDouble() * w.channels) / w.rate }

    fun ir(file: ByteArray): ByteArray {
        val w = open(file)
        val channels = w.channels; val rate = w.rate; val width = w.width; val d = w.data; val read = w.read
        val frame = width * channels
        // enough of the file for 2,048 samples at 48 kHz, and a little more to tell whether it went on
        val frames = minOf(((d.last + 1 - d.first) / frame).toLong(), (SAMPLES + 2L) * rate / RATE + 4).toInt()
        if (frames < 1) throw Refused("the .wav is empty")
        val src = FloatArray(frames) { read(d.first + it * frame) }
        val out = FloatArray(SAMPLES)
        val step = rate.toDouble() / RATE
        for (i in 0 until SAMPLES) {
            val x = i * step
            val k = x.toInt()
            if (k >= frames) break
            val f = (x - k).toFloat()
            out[i] = src[k] + (if (k + 1 < frames) (src[k + 1] - src[k]) * f else 0f)
        }
        if (frames * RATE.toLong() / rate > SAMPLES) for (i in 0 until 120) out[SAMPLES - 1 - i] *= i / 120f       // it went on: no click at the cut
        if (out.any { !it.isFinite() }) throw Refused("the .wav has samples that are not numbers")
        return ByteBuffer.allocate(4 * SAMPLES).order(ByteOrder.LITTLE_ENDIAN).also { for (x in out) it.putFloat(x) }.array()
    }
}
