package br.app.hxpad.desktop

import br.app.hxpad.BridgeFinder
import br.app.hxpad.bridge.Mdns
import br.app.hxpad.bridge.windows.Registry
import br.app.hxpad.platform.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.Rectangle
import java.io.ByteArrayInputStream
import java.net.InetAddress
import javax.imageio.ImageIO

/** What Windows needs of the program, as far as it can be tried with no Windows. */
class OnWindowsTest {
    @Test fun aLinksKeyStartsTheProgramWithTheLinkAsOneArgument() {
        val body = WindowsLinks.body("C:\\Users\\João Silva\\HXpad\\HXpad.exe")
        assertEquals("@=\"\\\"C:\\\\Users\\\\João Silva\\\\HXpad\\\\HXpad.exe\\\" \\\"%1\\\"\"", body.trim().lines().last())
        assertEquals(true, "\"URL Protocol\"=\"\"" in body)
        val ran = ArrayList<String>()
        WindowsLinks.unregister(Registry { ran += it[1]; it[1] == "export" })
        assertEquals(listOf("export", "delete"), ran)
    }

    @Test fun nothingAfterALinkIsListenedTo() {
        assertArrayEquals(arrayOf("hxpad://tone3000?a"), WindowsLinks.arguments(arrayOf("hxpad://tone3000?a", "--undo-windows", "--swap")))
        assertArrayEquals(arrayOf("--swap", "1", "hxpad:x"), WindowsLinks.arguments(arrayOf("--swap", "1", "hxpad:x")))
        assertArrayEquals(emptyArray<String>(), WindowsLinks.arguments(emptyArray()))
    }

    @Test fun theIconFileHoldsEachSizeAsAPicture() {
        val b = Logo.ico()
        fun le(at: Int, n: Int) = (0 until n).sumOf { (b[at + it].toInt() and 0xFF) shl 8 * it }
        assertEquals(1, le(2, 2))
        val sizes = (0 until le(4, 2)).map { i ->
            val e = 6 + 16 * i
            val picture = ImageIO.read(ByteArrayInputStream(b, le(e + 12, 4), le(e + 8, 4)))
            assertEquals(le(e, 1).takeIf { it != 0 } ?: 256, picture.width)
            picture.width
        }
        assertEquals(listOf(16, 20, 24, 32, 40, 48, 64, 128, 256), sizes)
    }

    @Test fun aSuggestedNameIsOneWindowsTakes() {
        assertEquals("AC_DC_ clean_.hlx", Files.fileName("AC/DC: clean?.hlx", "Windows 11"))
        assertEquals("HXpad", Files.fileName(" . ", "Windows 11"))
        assertEquals("AC/DC: clean?.hlx", Files.fileName("AC/DC: clean?.hlx", "Linux"))
    }

    @Test fun aFirstWindowFitsASmallScreen() {
        val kept = br.app.hxpad.platform.Store(java.io.File.createTempFile("place", ".properties").apply { delete(); deleteOnExit() })
        assertEquals(700f, Place.state(kept, emptyList(), Rectangle(0, 0, 1093, 700)).size.height.value)
        assertEquals(1093f, Place.state(kept, emptyList(), Rectangle(0, 0, 1093, 700)).size.width.value)
        assertEquals(780f, Place.state(kept, emptyList(), null).size.height.value)
    }

    @Test fun whatTheProgramsOwnAskingHearsIsListedAsTheToolsIs() {
        val f = BridgeFinder.found(Mdns.Seen("HXpad bridge (x)", 4246, InetAddress.getByName("192.168.1.9"), mapOf("v" to "1", "id" to "ABC", "a" to "192.168.1.20")))
        assertEquals(BridgeFinder.Found("HXpad bridge (x)", "192.168.1.20", 4246, "ABC"), f)
    }
}
