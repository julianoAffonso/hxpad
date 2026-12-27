package br.app.hxpad.core

/** The stand-ins' own reading of bytes: what they are to judge does not lend them its. */
object Bytes {
    fun u32(b: ByteArray, at: Int): Long = (0..3).fold(0L) { v, i -> v or ((b[at + i].toLong() and 0xFF) shl (8 * i)) }
    /** each word of four bytes the other way round */
    fun swap(b: ByteArray) = ByteArray(b.size) { b[(it and 3.inv()) + 3 - (it and 3)] }
}
