package br.app.hxpad

import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Reamp
import br.app.hxpad.platform.Context
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

/** Why the sound is not measured on this computer at all; null: it can be tried. */
internal fun noReamp(context: Context): Int? = if (System.getProperty("os.name").startsWith("Windows")) R.string.measure_no_windows else null

internal fun reampOf(context: Context): Reamp? = if (noReamp(context) == null) JavaSoundReamp() else null

/**
 * The unit's USB audio through Java's own sound system (javax.sound.sampled): eight channels at 48 kHz, the signal on 5/6 of
 * the playback and nothing on the others, 1/2 of the recording kept. The routing is that of HXtra's tools/hx_reamp.py and
 * tools/mac (GPL-3.0); the code is this file's.
 *
 * By the sources of the JDK, a Mac lists a device with its own number of channels and a Linux (ALSA) takes what the card
 * takes; Windows' DirectSound path lists one and two only, so it is not offered there rather than guessed at. On a
 * Mac it was run against a real HX Stomp on 28 December 2026; on Linux it has not been yet (`./gradlew :desktop:reampCheck`).
 */
internal class JavaSoundReamp(private val name: String = "HX Stomp") : Reamp {
    private fun mixers(): List<Mixer> {
        // the tests set this: no real device is opened by them
        if (System.getProperty("hxpad.nousb") != null) throw Reamp.Failed(Reamp.Problem.NO_DEVICE, "sound devices are off in this run")
        return AudioSystem.getMixerInfo().filter { named(it.name, it.description, name) }.map { AudioSystem.getMixer(it) }.ifEmpty { throw Reamp.Failed(Reamp.Problem.NO_DEVICE) }
    }

    override fun listen(heard: (FloatArray, FloatArray) -> Boolean) {
        val (record, format) = open<TargetDataLine>(mixers(), TargetDataLine::class.java) { line, f -> line.open(f, f.frameSize * BUFFER * 4) }
        try {
            val bytes = ByteArray(format.frameSize * CHUNK)
            var kept = 0
            record.start()
            var last = System.nanoTime()
            while (true) {
                // no more is asked for than is there: a unit unplugged in the middle would keep the read waiting for good
                val there = minOf(record.available(), bytes.size - kept) / format.frameSize * format.frameSize
                if (there <= 0) { if (System.nanoTime() - last > 2_000_000_000) throw Reamp.Failed(Reamp.Problem.LOST); Thread.sleep(2); continue }
                kept += record.read(bytes, kept, there); last = System.nanoTime()
                if (kept < bytes.size) continue
                kept = 0
                if (!heard(decode(bytes, CHUNK, format, CHANNELS_PLAYED[0]), decode(bytes, CHUNK, format, CHANNELS_PLAYED[1]))) return
            }
        } finally { record.stop(); record.close() }
    }

    override fun reamp(dry: FloatArray, tailSeconds: Double, stopped: () -> Boolean): Audio {
        val mixers = mixers()
        val (play, playFormat) = open<SourceDataLine>(mixers, SourceDataLine::class.java) { line, f -> line.open(f, f.frameSize * BUFFER) }
        try {
            val (record, recordFormat) = open<TargetDataLine>(mixers, TargetDataLine::class.java) { line, f -> line.open(f, f.frameSize * BUFFER * 4) }
            try {
                return run(play, playFormat, record, recordFormat, dry, tailSeconds, stopped)
            } finally { record.stop(); record.close() }
        } finally { play.stop(); play.close() }
    }

    /** The first of the formats that one of the mixers opens. */
    private fun <T : DataLine> open(mixers: List<Mixer>, kind: Class<*>, how: (T, AudioFormat) -> Unit): Pair<T, AudioFormat> {
        var busy: Exception? = null
        for (format in FORMATS) for (mixer in mixers) {
            val info = DataLine.Info(kind, format)
            if (!mixer.isLineSupported(info)) continue
            try {
                @Suppress("UNCHECKED_CAST") val line = mixer.getLine(info) as T
                how(line, format)
                if (Math.round(line.format.sampleRate) != Audio.RATE) { line.close(); throw Reamp.Failed(Reamp.Problem.RATE, "${line.format.sampleRate} Hz") }
                return line to format
            } catch (e: LineUnavailableException) { busy = e } catch (e: SecurityException) { busy = e } catch (e: IllegalArgumentException) { }
        }
        throw busy?.let { Reamp.Failed(Reamp.Problem.BUSY_OR_DENIED, it.message.orEmpty()) }
            ?: Reamp.Failed(Reamp.Problem.FORMAT, "no ${if (kind == SourceDataLine::class.java) "playback" else "recording"} with 6 or 8 channels")
    }

    private fun run(play: SourceDataLine, out: AudioFormat, record: TargetDataLine, into: AudioFormat, dry: FloatArray, tail: Double, stopped: () -> Boolean): Audio {
        val wanted = dry.size + (tail * Audio.RATE).toInt()
        val left = FloatArray(wanted); val right = FloatArray(wanted)
        val inBytes = ByteArray(into.frameSize * CHUNK)
        var got = 0; var sent = 0
        record.start()
        play.start()
        val began = System.nanoTime()
        var last = began
        var stopping = false
        while (got < wanted) {
            if (!stopping && stopped()) stopping = true
            // no more is written than goes without waiting: the recording is read in the same turn
            while (sent < dry.size && play.available() >= out.frameSize * CHUNK) {
                val n = minOf(CHUNK, dry.size - sent)
                val part = FloatArray(n) { dry[sent + it].coerceIn(-DrySignal.PEAK, DrySignal.PEAK) }
                if (stopping) for (i in 0 until n) part[i] *= 1f - i.toFloat() / n      // down to nothing, not cut
                play.write(encode(part, out, CHANNELS_PLAYED), 0, n * out.frameSize)
                sent = if (stopping) dry.size else sent + n
            }
            if (stopping && sent >= dry.size) { play.drain(); throw Reamp.Failed(Reamp.Problem.STOPPED) }
            val there = minOf(record.available(), inBytes.size) / into.frameSize * into.frameSize
            if (there > 0) {
                val n = record.read(inBytes, 0, there) / into.frameSize
                val l = decode(inBytes, n, into, 0); val r = decode(inBytes, n, into, 1)
                val take = minOf(n, wanted - got)
                l.copyInto(left, got, 0, take); r.copyInto(right, got, 0, take)
                got += take
                last = System.nanoTime()
            } else {
                if (System.nanoTime() - last > 2_000_000_000) throw Reamp.Failed(Reamp.Problem.LOST)
                Thread.sleep(2)
            }
        }
        // a device that in fact runs at another rate takes another time over the same frames
        val took = (System.nanoTime() - began) / 1e9
        if (took < wanted * 0.93 / Audio.RATE - 0.2) throw Reamp.Failed(Reamp.Problem.RATE, "the recording came faster than 48 kHz")
        if (took > wanted * 1.08 / Audio.RATE + 1.0) throw Reamp.Failed(Reamp.Problem.RATE, "the recording came slower than 48 kHz")
        return Audio(listOf(left, right))
    }

    companion object {
        private const val CHUNK = 480       // 10 ms
        private const val BUFFER = 4800
        /** 5 and 6, counted from 0: to the unit its USB input, from it the dry signal of its own */
        private val CHANNELS_PLAYED = intArrayOf(4, 5)

        /** 24 bits in three or four bytes, 32 and 16, on eight channels, then six: what the card and the system agree on is taken. */
        val FORMATS: List<AudioFormat> = listOf(8, 6).flatMap { ch ->
            listOf(24 to 3, 24 to 4, 32 to 4, 16 to 2).map { (bits, bytes) ->
                AudioFormat(AudioFormat.Encoding.PCM_SIGNED, Audio.RATE.toFloat(), bits, ch, ch * bytes, Audio.RATE.toFloat(), false) }
        }

        fun named(name: String, description: String, wanted: String) = name.contains(wanted, true) || description.contains(wanted, true)

        /** [mono] on the channels [on], silence on the rest; little-endian, the sample in the low bytes of its place. */
        fun encode(mono: FloatArray, f: AudioFormat, on: IntArray): ByteArray {
            val width = f.frameSize / f.channels
            val out = ByteArray(mono.size * f.frameSize)
            val full = (1L shl (f.sampleSizeInBits - 1)) - 1
            for (i in mono.indices) {
                val v = Math.round(mono[i].coerceIn(-1f, 1f).toDouble() * full)
                for (c in on) for (b in 0 until width) out[i * f.frameSize + c * width + b] = (v shr (8 * b)).toByte()
            }
            return out
        }

        fun decode(bytes: ByteArray, frames: Int, f: AudioFormat, channel: Int): FloatArray {
            val width = f.frameSize / f.channels
            val used = f.sampleSizeInBits / 8
            val full = (1L shl (f.sampleSizeInBits - 1)).toFloat()
            return FloatArray(frames) { i ->
                val at = i * f.frameSize + channel * width
                var v = 0L
                for (b in 0 until used) v = v or ((bytes[at + b].toLong() and 0xff) shl (8 * b))
                val shift = 64 - f.sampleSizeInBits
                ((v shl shift) shr shift) / full
            }
        }
    }
}
