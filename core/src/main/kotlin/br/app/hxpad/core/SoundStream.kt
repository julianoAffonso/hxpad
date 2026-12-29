package br.app.hxpad.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * A stretch of a sound taken as it is decoded, piece by piece, so that a long file never has to be in memory: at most [most]
 * seconds, from [from] seconds into it, or with no [from] from where the sound begins. Whoever decodes calls [format] once,
 * then [add] until [full].
 */
class Cut(private val from: Double?, private val most: Double, private val stopped: () -> Boolean = { false }) {
    class Unreadable(why: String) : Exception(why)

    private var rate = 0
    private var channels = 0
    private var kept = emptyList<FloatArray>()
    private var size = 0
    private var room = 0
    private var skip = 0L
    private var sounding = from != null
    /** frames passed over before the first one kept */
    private var before = 0L
    /** the file goes on after what was kept */
    var more = false
        private set
    /** there is nothing further to decode for: enough was taken, or it was called off */
    val full get() = more || stopped()
    /** seconds into the file at which what was kept begins */
    val start get() = if (rate == 0) 0.0 else before.toDouble() / rate

    fun format(rate: Int, channels: Int) {
        if (this.rate == rate && this.channels == channels) return
        if (size > 0) throw Unreadable("the sound changes format half way")
        if (rate !in 8000..384000 || channels !in 1..32) throw Unreadable("a sound of $rate Hz and $channels channels is not understood")
        this.rate = rate; this.channels = channels
        room = (most * rate).toInt()
        skip = ((from ?: 0.0) * rate).toLong()
        kept = List(minOf(2, channels)) { FloatArray(minOf(room, rate)) }
    }

    /** [count] samples of [interleaved], whole frames of the channels told. */
    fun add(interleaved: FloatArray, count: Int = interleaved.size) {
        check(rate > 0) { "format first" }
        var i = 0
        while (i + channels <= count && !more) {
            if (skip > 0) { skip--; before++ }
            else {
                // silence before the music is not worth its place among the seconds read (as in Audio.wav)
                if (!sounding) sounding = (0 until kept.size).any { abs(interleaved[i + it]) >= 0.001f }
                if (!sounding) before++
                else if (size == room) more = true
                else {
                    if (size == kept[0].size) kept = kept.map { it.copyOf(minOf(room, it.size * 2)) }
                    for (c in kept.indices) kept[c][size] = interleaved[i + c].also { if (!it.isFinite()) throw Unreadable("the file has samples that are not numbers") }
                    size++
                }
            }
            i += channels
        }
    }

    /** What was taken, at [Audio.RATE]; null: nothing (a [from] past the end, or silence all through). */
    fun audio(): Audio? = if (size == 0) null else Audio(kept.map { Audio.resample(it.copyOf(size), rate) }).takeIf { it.frames > 0 }

    companion object {
        /** Whether [head], a file's first twelve bytes, are a .wav's: those are read by [wav]. */
        fun isWav(head: ByteArray) = head.size >= 12 && String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WAVE"
    }

    /** A .wav read from the stream, in the formats [Wav] reads; anything else is refused with [Wav.Refused]. */
    fun wav(input: InputStream) {
        fun take(into: ByteArray, n: Int): Int { var got = 0; while (got < n) { val r = input.read(into, got, n - got); if (r < 0) break; got += r }; return got }
        val head = ByteArray(12)
        if (take(head, 12) < 12 || !isWav(head)) throw Wav.Refused("not a .wav file")
        val part = ByteArray(1 shl 16)
        fun pass(n: Long) { var left = n; while (left > 0) { val r = take(part, minOf(left, part.size.toLong()).toInt()); if (r == 0) return; left -= r } }
        var format = 0; var channels = 0; var rate = 0; var bits = 0
        while (true) {
            if (take(head, 8) < 8) throw Wav.Refused("the .wav has no audio")
            val tag = String(head, 0, 4, Charsets.ISO_8859_1)
            val length = ByteBuffer.wrap(head, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
            if (tag == "data") {
                if (channels < 1 || channels > 32 || rate < 8000) throw Wav.Refused("the .wav's format is not understood")
                val width = bits / 8
                val frame = width * channels
                if (frame < 1) throw Wav.Refused("the .wav's format is not understood")
                val block = ByteArray(maxOf(1, part.size / frame) * frame)
                val read = Wav.sample(format, bits, block)
                val samples = FloatArray(block.size / width)
                format(rate, channels)
                var left = length
                while (left >= frame && !full) {
                    val got = take(block, minOf(left, block.size.toLong()).toInt())
                    val n = got / frame * channels
                    for (i in 0 until n) samples[i] = read(i * width)
                    add(samples, n)
                    if (got < frame) break
                    left -= got
                }
                return
            }
            if (tag == "fmt ") {
                if (length !in 16..1024) throw Wav.Refused("the .wav's format is not understood")
                val f = ByteArray(length.toInt())
                if (take(f, f.size) < f.size) throw Wav.Refused("the .wav is cut short")
                val b = ByteBuffer.wrap(f).order(ByteOrder.LITTLE_ENDIAN)
                format = b.getShort(0).toInt() and 0xffff; channels = b.getShort(2).toInt(); rate = b.getInt(4); bits = b.getShort(14).toInt()
                if (format == 0xfffe && f.size >= 26) format = b.getShort(24).toInt() and 0xffff      // WAVE_FORMAT_EXTENSIBLE: the real one
                pass(length and 1)
            } else pass(length + (length and 1))
        }
    }
}
