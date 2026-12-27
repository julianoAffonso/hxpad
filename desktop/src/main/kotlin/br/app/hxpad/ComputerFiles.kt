package br.app.hxpad

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap

fun Context.nameOf(uri: Uri): String = uri.file.name
/** Only what this program made: the caller asks it of a file it had just written, or of one still empty. */
internal fun Context.throwAway(uri: Uri) { runCatching { uri.file.delete() } }
internal fun pictureOf(bytes: ByteArray, side: Int): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
