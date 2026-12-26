package br.app.hxpad

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

/** Reads a QR code out of a picture, on the device and with nothing sent anywhere. One at a time: an instance is one thread's. */
class QrReader {
    private val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }

    /** The text of the code in the picture, drawn dark on light or light on dark (a terminal's window); null when none is seen. */
    fun read(picture: LuminanceSource): String? = one(picture) ?: one(picture.invert())

    private fun one(picture: LuminanceSource) = try { reader.decodeWithState(BinaryBitmap(HybridBinarizer(picture))).text }
        // besides saying it found none, the reader trips over some pictures (an index out of bounds): one of the camera's many, and the next may do
        catch (e: ReaderException) { null } catch (e: RuntimeException) { null } finally { reader.reset() }
}

/**
 * The camera looking for a bridge's QR code (the one its window shows). [onFound] gets the bridge, once; nothing is connected
 * here. The picture is looked at and thrown away.
 */
@Composable
fun QrScan(onFound: (Bridges.Bridge) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refused by remember { mutableStateOf(false) }
    var broken by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; refused = !it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (granted && !broken) Camera({ text -> Bridges.fromLink(Uri.parse(text)).also { other = it == null }?.let { onFound(it); true } == true }, { broken = true })
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                Text(stringResource(when { refused -> R.string.qr_refused; broken -> R.string.qr_broken; other -> R.string.qr_other; else -> R.string.qr_how }),
                    Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(12.dp), color = Color.White, textAlign = TextAlign.Center)
                if (granted && !broken) Box(Modifier.weight(1f, fill = false).padding(16.dp).sizeIn(maxWidth = 360.dp, maxHeight = 360.dp).fillMaxWidth().aspectRatio(1f).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
                Button(onClick = onClose) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

/** The back camera's picture (or the only camera's), each frame looked at by [read] until it says it has what it wants. */
@Composable
private fun Camera(read: (String) -> Boolean, onBroken: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context) }
    DisposableEffect(owner) {
        val thread = Executors.newSingleThreadExecutor()
        val main = context.mainExecutor
        val qr = QrReader()
        var over = false                    // the main thread's
        var provider: ProcessCameraProvider? = null
        val preview = Preview.Builder().build()
        val frames = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        frames.setAnalyzer(thread) { image ->
            val text = image.use {
                val y = it.planes[0]                    // the brightness: all a code needs
                val bytes = ByteArray(y.buffer.remaining()).also(y.buffer::get)
                // the last row may come without its padding
                val whole = if (bytes.size < y.rowStride * it.height) bytes.copyOf(y.rowStride * it.height) else bytes
                qr.read(PlanarYUVLuminanceSource(whole, y.rowStride, it.height, 0, 0, it.width, it.height, false))
            }
            if (text != null) main.execute { if (!over && read(text)) over = true }
        }
        val coming = ProcessCameraProvider.getInstance(context)
        coming.addListener({
            if (!over) try {
                val p = coming.get().also { provider = it }
                preview.surfaceProvider = view.surfaceProvider
                val which = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).firstOrNull(p::hasCamera) ?: p.availableCameraInfos.first().cameraSelector
                p.bindToLifecycle(owner, which, preview, frames)
            } catch (e: Exception) {
                android.util.Log.w("hxpad", "the camera did not open", e)
                onBroken()
            }
        }, main)
        onDispose { over = true; provider?.unbind(preview, frames); frames.clearAnalyzer(); thread.shutdown() }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}
