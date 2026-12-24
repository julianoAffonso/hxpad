package br.app.hxpad

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** The most a file the user picks may hold here: a whole backup is a few MB, a capture or an IR less. */
private const val FILE_MAX = 32 * 1024 * 1024

/** A file larger than anything this app reads: read whole it could end the app for want of memory. */
class TooBig : IOException("more than ${FILE_MAX / (1024 * 1024)} MB")

/** What a file is called where it is kept, or the end of its address when that place does not say. Asks another app: not on the main thread. */
fun Context.nameOf(uri: Uri): String = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull() ?: uri.lastPathSegment.orEmpty()

/** A file the user picked, whole. */
fun Context.readWhole(uri: Uri): ByteArray = contentResolver.openInputStream(uri)?.use { it.readUpTo(FILE_MAX) } ?: throw IOException(getString(R.string.why_file))

/** What is left of the stream, refused as soon as it proves larger than [max]: its size is not known before, nor is what a zip says of its entries to be believed. */
fun InputStream.readUpTo(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val part = ByteArray(1 shl 16)
    while (true) {
        val n = read(part)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > max) throw TooBig()
        out.write(part, 0, n)
    }
}
