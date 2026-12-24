package br.app.hxpad.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * MessagePack values that remember how they were written. The unit keeps a value's type (a float knob given an integer drops
 * the whole preset) and writes some integers wider than they need, so a preset read and written back must come out byte for
 * byte: each node keeps its format and is written in it again while its value still fits.
 */
sealed class Mp {
    object Nil : Mp()
    data class Bool(val value: Boolean) : Mp()
    /** format: 0 a positive fixint, 0xe0 a negative fixint, or 0xcc..0xd3 */
    data class Int(val value: Long, val format: kotlin.Int = 0) : Mp()
    data class F32(val value: Float) : Mp()
    data class F64(val value: Double) : Mp()
    /** format: 0xa0 a fixstr, or 0xd9, 0xda, 0xdb. Bytes, not text: names end in NULs and blobs travel as strings. */
    class Str(val bytes: ByteArray, val format: kotlin.Int = 0xa0) : Mp() {
        constructor(text: String) : this(text.toByteArray(Charsets.ISO_8859_1))
        val text get() = String(bytes, Charsets.ISO_8859_1)
        override fun equals(other: Any?) = other is Str && bytes.contentEquals(other.bytes) && format == other.format
        override fun hashCode() = bytes.contentHashCode()
        override fun toString() = "Str(${text.trimEnd('\u0000')})"
    }
    class Bin(val bytes: ByteArray, val format: kotlin.Int = 0xc4) : Mp() {
        override fun equals(other: Any?) = other is Bin && bytes.contentEquals(other.bytes) && format == other.format
        override fun hashCode() = bytes.contentHashCode()
    }
    /** format: 0x90 a fixarray, or 0xdc, 0xdd */
    data class Arr(val items: List<Mp>, val format: kotlin.Int = 0x90) : Mp()
    /** format: 0x80 a fixmap, or 0xde, 0xdf. Entries keep their order. */
    data class Map(val entries: List<Pair<Mp, Mp>>, val format: kotlin.Int = 0x80) : Mp() {
        operator fun get(key: Long): Mp? = entries.firstOrNull { (k, _) -> k is Int && k.value == key }?.second
        fun with(key: Long, value: Mp): Map {
            val at = entries.indexOfFirst { (k, _) -> k is Int && k.value == key }
            return if (at < 0) copy(entries = entries + (Int(key) to value))
            else copy(entries = entries.toMutableList().also { it[at] = it[at].first to value })
        }
    }

    val long get() = (this as? Int)?.value
    val map get() = this as? Map
    val list get() = (this as? Arr)?.items

    companion object {
        /** what the unit sends is a dozen deep at most; a damaged file could ask for as many as it has bytes */
        private const val DEPTH = 100

        fun map(vararg entries: Pair<Long, Mp>) = Map(entries.map { (k, v) -> Int(k) to v })

        /** The value at the start of bytes[from..] and where the next one begins. */
        fun read(bytes: ByteArray, from: kotlin.Int = 0): Pair<Mp, kotlin.Int> = Reader(bytes, from).let { it.value() to it.at }

        fun decode(bytes: ByteArray): Mp {
            val (v, end) = read(bytes)
            if (end != bytes.size) throw ProtocolException("${bytes.size - end} bytes after the value")
            return v
        }

        fun encode(value: Mp): ByteArray = ByteArrayOutputStream().also { write(value, it) }.toByteArray()

        private fun fits(v: Long, format: kotlin.Int) = when (format) {
            0 -> v in 0..0x7f
            0xe0 -> v in -32..-1
            0xcc -> v in 0..0xff
            0xcd -> v in 0..0xffff
            0xce -> v in 0..0xffffffffL
            0xcf -> v >= 0
            0xd0 -> v in -128..127
            0xd1 -> v in -32768..32767
            0xd2 -> v in kotlin.Int.MIN_VALUE..kotlin.Int.MAX_VALUE
            0xd3 -> true
            else -> false
        }

        private fun smallest(v: Long) = when {
            v in 0..0x7f -> 0
            v in -32..-1 -> 0xe0
            v in 0..0xff -> 0xcc
            v in 0..0xffff -> 0xcd
            v in 0..0xffffffffL -> 0xce
            v >= 0 -> 0xcf
            v >= -128 -> 0xd0
            v >= -32768 -> 0xd1
            v >= kotlin.Int.MIN_VALUE -> 0xd2
            else -> 0xd3
        }

        private fun ByteArrayOutputStream.be(v: Long, n: kotlin.Int) { for (k in n - 1 downTo 0) write((v shr (8 * k)).toInt() and 0xff) }

        private fun ByteArrayOutputStream.sized(n: kotlin.Int, want: kotlin.Int, fix: kotlin.Int, fixMax: kotlin.Int, b8: kotlin.Int?, b16: kotlin.Int, b32: kotlin.Int) {
            val f = when {
                want == fix && n <= fixMax -> fix
                b8 != null && want == b8 && n <= 0xff -> b8
                want == b16 && n <= 0xffff -> b16
                want == b32 -> b32
                n <= fixMax && fix != 0 -> fix
                b8 != null && n <= 0xff -> b8
                n <= 0xffff -> b16
                else -> b32
            }
            when (f) {
                fix -> write(fix or n)
                b8 -> { write(f); be(n.toLong(), 1) }
                b16 -> { write(f); be(n.toLong(), 2) }
                else -> { write(f); be(n.toLong(), 4) }
            }
        }

        fun write(v: Mp, out: ByteArrayOutputStream) {
            when (v) {
                Nil -> out.write(0xc0)
                is Bool -> out.write(if (v.value) 0xc3 else 0xc2)
                is Int -> when (val f = if (fits(v.value, v.format)) v.format else smallest(v.value)) {
                    0, 0xe0 -> out.write(v.value.toInt() and 0xff)
                    else -> { out.write(f); out.be(v.value, when (f) { 0xcc, 0xd0 -> 1; 0xcd, 0xd1 -> 2; 0xce, 0xd2 -> 4; else -> 8 }) }
                }
                is F32 -> { out.write(0xca); out.be(v.value.toRawBits().toLong(), 4) }
                is F64 -> { out.write(0xcb); out.be(v.value.toRawBits(), 8) }
                is Str -> { out.sized(v.bytes.size, v.format, 0xa0, 31, 0xd9, 0xda, 0xdb); out.write(v.bytes) }
                is Bin -> { out.sized(v.bytes.size, v.format, 0, -1, 0xc4, 0xc5, 0xc6); out.write(v.bytes) }
                is Arr -> { out.sized(v.items.size, v.format, 0x90, 15, null, 0xdc, 0xdd); v.items.forEach { write(it, out) } }
                is Map -> {
                    out.sized(v.entries.size, v.format, 0x80, 15, null, 0xde, 0xdf)
                    v.entries.forEach { (k, x) -> write(k, out); write(x, out) }
                }
            }
        }
    }

    private class Reader(val b: ByteArray, var at: kotlin.Int) {
        private var depth = 0

        /** How many follow, when so many can: each takes a byte at least. Said before anything is made to hold them. */
        private fun count(n: kotlin.Int, each: kotlin.Int): kotlin.Int {
            if (n < 0 || n > (b.size - at) / each) throw ProtocolException("the value runs past the end")
            return n
        }

        private fun <T> inside(block: () -> T): T {
            if (++depth > DEPTH) throw ProtocolException("values inside values, more than $DEPTH deep")
            return block().also { depth-- }
        }

        fun u(n: kotlin.Int): Long {
            if (n > b.size - at) throw ProtocolException("the value runs past the end")
            var v = 0L
            repeat(n) { v = (v shl 8) or (b[at++].toLong() and 0xff) }
            return v
        }

        fun take(n: kotlin.Int): ByteArray {
            count(n, 1)
            return b.copyOfRange(at, at + n).also { at += n }
        }

        fun arr(n: kotlin.Int, f: kotlin.Int) = inside { Arr(List(count(n, 1)) { value() }, f) }
        fun map(n: kotlin.Int, f: kotlin.Int) = inside { Map(List(count(n, 2)) { value() to value() }, f) }

        fun value(): Mp {
            val t = u(1).toInt()
            return when {
                t <= 0x7f -> Int(t.toLong(), 0)
                t >= 0xe0 -> Int((t - 0x100).toLong(), 0xe0)
                t and 0xe0 == 0xa0 -> Str(take(t and 0x1f), 0xa0)
                t and 0xf0 == 0x90 -> arr(t and 0x0f, 0x90)
                t and 0xf0 == 0x80 -> map(t and 0x0f, 0x80)
                else -> when (t) {
                    0xc0 -> Nil
                    0xc2 -> Bool(false)
                    0xc3 -> Bool(true)
                    0xc4 -> Bin(take(u(1).toInt()), t)
                    0xc5 -> Bin(take(u(2).toInt()), t)
                    0xc6 -> Bin(take(u(4).toInt()), t)
                    0xca -> F32(Float.fromBits(u(4).toInt()))
                    0xcb -> F64(Double.fromBits(u(8)))
                    0xcc -> Int(u(1), t)
                    0xcd -> Int(u(2), t)
                    0xce -> Int(u(4), t)
                    0xcf -> Int(u(8), t)
                    0xd0 -> Int(u(1).toByte().toLong(), t)
                    0xd1 -> Int(u(2).toShort().toLong(), t)
                    0xd2 -> Int(u(4).toInt().toLong(), t)
                    0xd3 -> Int(u(8), t)
                    0xd9 -> Str(take(u(1).toInt()), t)
                    0xda -> Str(take(u(2).toInt()), t)
                    0xdb -> Str(take(u(4).toInt()), t)
                    0xdc -> arr(u(2).toInt(), t)
                    0xdd -> arr(u(4).toInt(), t)
                    0xde -> map(u(2).toInt(), t)
                    0xdf -> map(u(4).toInt(), t)
                    else -> throw ProtocolException("MessagePack type 0x%02x is not one the unit uses".format(t))
                }
            }
        }
    }
}
