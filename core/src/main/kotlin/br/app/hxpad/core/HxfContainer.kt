package br.app.hxpad.core

import java.io.EOFException
import java.io.InputStream
import java.util.zip.DataFormatException
import java.util.zip.ZipException

/** What a reader of an .hxf says when it is not right: running from RAM and installing each have their own errors. */
internal interface HxfErrors {
    fun notAnHxf(): Nothing
    fun endsTooSoon(): Nothing
    fun damaged(e: Exception): Nothing
    fun noProduct(): Nothing
}

/**
 * The outside of an .hxf, read front to back up to its data: an IFF file (FORM, L6FF) of chunks, of which HEAD names the product
 * and `data` is a zlib stream of the image archive. After the constructor [raw] stands at that stream's first byte.
 */
internal class HxfContainer(input: InputStream, private val errors: HxfErrors, /** the most a chunk before the data may hold */ chunkMax: Int, /** the least a HEAD holds */ headMin: Int) {
    val raw: InputStream = input.buffered(1 shl 16)
    val head: ByteArray
    /** the four words of each `dinf` chunk */
    val dinf = ArrayList<LongArray>()
    /** what the file says is the size of its data */
    val dataSize: Long

    init {
        val form = exactly(raw, 12)
        if (String(form, 0, 4, Charsets.ISO_8859_1) != "FORM" || String(form, 8, 4, Charsets.ISO_8859_1) != "L6FF") errors.notAnHxf()
        var found: ByteArray? = null
        while (true) {
            val h = exactly(raw, 8)
            val id = String(h, 0, 4, Charsets.ISO_8859_1)
            val size = be32(h, 4)
            if (id == "data") { dataSize = size; break }
            if (size > chunkMax) errors.notAnHxf()
            val body = exactly(raw, size.toInt() + (size.toInt() and 1))
            if (id == "HEAD") found = body.copyOf(size.toInt())
            if (id == "dinf" && size >= 16) dinf += longArrayOf(be32(body, 0), be32(body, 4), be32(body, 8), be32(body, 12))
        }
        head = found?.takeIf { it.size >= headMin } ?: errors.noProduct()
    }

    /** the word at 0x0A of the HEAD (see [RamImage.PRODUCTS]) */
    val product: Int get() = ((head[0x0A].toInt() and 0xFF) shl 8) or (head[0x0B].toInt() and 0xFF)

    fun exactly(from: InputStream, n: Int): ByteArray = exactly(from, n, errors)

    companion object {
        fun be32(b: ByteArray, at: Int): Long =
            ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

        /** The next n bytes of the file or of its data, all of them. */
        fun exactly(from: InputStream, n: Int, errors: HxfErrors): ByteArray {
            val b = ByteArray(n)
            var at = 0
            try {
                while (at < n) {
                    val k = from.read(b, at, n - at)
                    if (k < 0) break
                    at += k
                }
            } catch (e: EOFException) {
                // the compressed stream stops short
            } catch (e: ZipException) {
                errors.damaged(e)
            } catch (e: DataFormatException) {
                errors.damaged(e)
            }
            if (at != n) errors.endsTooSoon()
            return b
        }
    }
}
