package br.app.hxpad

import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** The most a file the user picks may hold here: a whole backup is a few MB, a capture or an IR less. */
internal const val FILE_MAX = 32 * 1024 * 1024

/** A file larger than anything this app reads: read whole it could end the app for want of memory. */
open class TooBig : IOException("more than ${FILE_MAX / (1024 * 1024)} MB")

/** A firmware (.hxf), opened where presets are: it is always too big for that, and what the person wants is another screen. */
class FirmwareFile : TooBig()

/** An .hxf starts as a FORM of kind L6FF. */
internal fun isFirmware(b: ByteArray) = b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "FORM" && String(b, 8, 4, Charsets.ISO_8859_1) == "L6FF"

/** A file the user picked, whole. */
fun Context.readWhole(uri: Uri): ByteArray = contentResolver.openInputStream(uri)?.use { it.readUpTo(FILE_MAX) } ?: throw IOException(getString(R.string.why_file))

/** What is left of the stream, refused as soon as it proves larger than [max]: its size is not known before, nor is what a zip says of its entries to be believed. */
fun InputStream.readUpTo(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val part = ByteArray(1 shl 16)
    while (true) {
        val n = read(part)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > max) throw if (isFirmware(out.toByteArray())) FirmwareFile() else TooBig()
        out.write(part, 0, n)
    }
}
