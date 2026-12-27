package br.app.hxpad

import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap

fun Context.nameOf(uri: Uri): String = uri.lastPathSegment.orEmpty()
/** Only what this program made: the caller asks it of a file it had just written, or of one still empty. */
internal fun Context.throwAway(uri: Uri) { runCatching { contentResolver.delete(uri) } }
internal fun pictureOf(bytes: ByteArray, side: Int): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
