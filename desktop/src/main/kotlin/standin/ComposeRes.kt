package androidx.compose.ui.res

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toComposeImageBitmap

@Composable fun stringResource(id: Int, vararg args: Any?): String = Resources.getString(id, *args)

/** the only picture the shared screens show: TONE3000's name */
@Composable fun painterResource(id: Int): androidx.compose.ui.graphics.painter.Painter = androidx.compose.runtime.remember(id) {
    androidx.compose.ui.graphics.painter.BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Resources::class.java.getResourceAsStream("/tone3000_logo.png")!!.readBytes()).toComposeImageBitmap())
}
