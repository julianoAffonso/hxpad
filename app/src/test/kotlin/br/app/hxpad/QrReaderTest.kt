package br.app.hxpad

import android.net.Uri
import br.app.hxpad.core.PairingCode
import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A bridge's QR code, read out of a picture. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class QrReaderTest {
    private fun picture(text: String, dark: Int, light: Int): RGBLuminanceSource {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 400, 400)
        return RGBLuminanceSource(640, 480, IntArray(640 * 480) { i -> val x = i % 640 - 120; val y = i / 640 - 40; if (x in 0..399 && y in 0..399 && m[x, y]) dark else light })
    }

    @Test fun `a bridge's code is read dark on light and light on dark`() {
        val code = PairingCode.random()
        val link = "hxpad://bridge?a=192.168.1.9:4246&c=${code.text}"
        for ((dark, light) in listOf(0x000000 to 0xffffff, 0xe0e0e0 to 0x202020)) {
            val b = Bridges.fromLink(Uri.parse(QrReader().read(picture(link, dark, light))!!))!!
            assertEquals("192.168.1.9", b.host); assertEquals(4246, b.port); assertEquals(code.text, b.code)
        }
    }

    @Test fun `no code is nothing, and another's code is no bridge`() {
        assertNull(QrReader().read(RGBLuminanceSource(640, 480, IntArray(640 * 480) { 0x808080 })))
        assertNull(Bridges.fromLink(Uri.parse(QrReader().read(picture("https://example.com", 0, 0xffffff))!!)))
        assertNull(Bridges.fromLink(Uri.parse("just some text")))
    }

    @Test fun `a picture the reader trips over is one with no code in it`() {
        class Bad : com.google.zxing.LuminanceSource(64, 64) {
            override fun getRow(y: Int, row: ByteArray?) = throw ArrayIndexOutOfBoundsException(y)
            override fun getMatrix(): ByteArray = throw IllegalArgumentException("dimensions")
        }
        assertNull(QrReader().read(Bad()))
    }
}
