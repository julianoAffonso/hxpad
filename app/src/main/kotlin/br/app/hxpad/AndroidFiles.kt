package br.app.hxpad

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** What a file is called where it is kept, or the end of its address when that place does not say. Asks another app: not on the main thread. */
fun Context.nameOf(uri: Uri): String = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull() ?: uri.lastPathSegment.orEmpty()

/** A file this app made and has nothing for: gone, where the place it is in lets it. */
internal fun Context.throwAway(uri: Uri) { runCatching { DocumentsContract.deleteDocument(contentResolver, uri) } }

/** A picture no smaller than [side] on its shorter side, and not much larger: read at a fraction of its size when it is a big one. */
internal fun pictureOf(bytes: ByteArray, side: Int): ImageBitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var by = 1
    while (minOf(size.outWidth, size.outHeight) / (by * 2) >= side) by *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = by })?.asImageBitmap()
}
