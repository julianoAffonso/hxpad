package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import br.app.hxpad.core.PairingCode
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO

/**
 * Pictures of the window in each state, in both languages, light and dark, and of the icons: build/pictures, to be looked at.
 * Drawn off screen, so no window opens. It also checks that nothing is placed outside the window or over something else.
 */
class PicturesTest {
    private val out = File("build/pictures").apply { mkdirs() }
    // a made-up code, the same each run: never anybody's own
    private val code = PairingCode.random(object : java.security.SecureRandom() {
        private val r = Random(7)
        override fun nextInt(bound: Int) = r.nextInt(bound)
    }).text
    private val serving = Serving("192.168.0.10", 4246, true, code, "hxpad://bridge?a=192.168.0.10:4246&c=$code")
    private val ready = ViewState(serving = serving, unit = UnitPresence.PRESENT)

    private val states = linkedMapOf(
        "starting" to ViewState(),
        "ready" to ready,
        "connected" to ready.device("Tablet (192.168.0.20)"),
        "installing" to ready.device("Tablet (192.168.0.20)").copy(installing = true),
        "no-unit" to ready.presence(UnitPresence.ABSENT),
        "busy" to ready.opened(UsbFailure(UnitProblem.BUSY, "")),
        "access" to ready.opened(UsbFailure(UnitProblem.ACCESS, "")),
        "no-libusb" to ready.presence(UnitPresence.NO_LIBUSB),
        "port-busy" to ready.failed(StartProblem.PortBusy(4246)),
        "no-network" to ready.failed(StartProblem.NoNetwork),
        "hidden" to ready.copy(hidden = true),
        "newer" to ready.copy(newer = "0.1.1234"),
        "newer-connected" to ready.device("Tablet (192.168.0.20)").copy(newer = "0.1.1234"),
        "updating" to ready.copy(newer = "0.1.1234", updating = true),
    )

    private fun save(image: BufferedImage, name: String) = ImageIO.write(image, "png", File(out, "$name.png").also { it.parentFile.mkdirs() })

    /** Linux's usual letters (DejaVu Sans) are as wide as Verdana's: what fits here must fit there. */
    @Test fun theWindowWithWideLetters() {
        Theme.letters = "Verdana"
        try { everyState("wide/") } finally { Theme.letters = null }
    }

    @Test fun theWindowInEveryState() = everyState("")

    private fun everyState(folder: String) {
        for (pt in listOf(false, true)) for (dark in listOf(false, true)) for ((name, state) in states) {
            val view = View(Texts(pt), when (name) { "access" -> Os.LINUX; "busy" -> Os.WINDOWS; else -> Os.MAC }, tray = name != "no-network", object : ViewActions {})
            view.show(state, Theme.of(dark), startsWithComputer = name == "connected")
            val inside = Rectangle(0, 0, View.WIDTH, View.HEIGHT)
            val parts = view.components.toList()
            for (c in parts) assertTrue("$name $pt: ${c.javaClass.simpleName} ${c.name} at ${c.bounds} is outside", inside.contains(c.bounds))
            for (i in parts.indices) for (j in i + 1 until parts.size)
                assertTrue("$name $pt: ${parts[i].javaClass.simpleName} ${parts[i].name} ${parts[i].bounds} over ${parts[j].javaClass.simpleName} ${parts[j].name} ${parts[j].bounds}",
                    !parts[i].bounds.intersects(parts[j].bounds))
            val image = BufferedImage(View.WIDTH * 2, View.HEIGHT * 2, BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.scale(2.0, 2.0)
            view.print(g)
            g.dispose()
            save(image, "${folder}window-$name-${if (pt) "pt" else "en"}-${if (dark) "dark" else "light"}")
        }
    }

    @Test fun theIcons() {
        for (size in listOf(16, 22, 44, 128)) for (mark in Mark.entries) {
            save(Icons.tray(mark, size, template = false), "tray-${mark.name.lowercase()}-$size")
            save(Icons.tray(mark, size, template = true), "tray-${mark.name.lowercase()}-template-$size")
        }
        save(Icons.logo(256), "logo")
        // one sheet: a Mac's light and dark bar, and the tiles of Windows and Linux, at their real sizes and large
        val sheet = BufferedImage(560, 330, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.color = Color(0x808080); g.fillRect(0, 0, sheet.width, sheet.height)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
        Mark.entries.forEachIndexed { i, mark ->
            val x = 20 + i * 135
            g.color = Color(0xECECEC); g.fillRect(x, 10, 120, 100)
            g.drawImage(Icons.tray(mark, 22, true), x + 8, 18, null)
            g.drawImage(Icons.tray(mark, 66, true), x + 40, 30, null)
            g.color = Color(0x262626); g.fillRect(x, 115, 120, 100)
            val white = Icons.tray(mark, 66, true).also { img -> for (yy in 0 until img.height) for (xx in 0 until img.width) img.setRGB(xx, yy, (img.getRGB(xx, yy) and 0xFF000000.toInt()) or 0xFFFFFF) }
            g.drawImage(white, x + 40, 135, null)
            g.drawImage(white, x + 8, 123, 22, 22, null)
            g.color = Color(0x202020); g.fillRect(x, 220, 120, 100)
            g.drawImage(Icons.tray(mark, 16, false), x + 8, 228, null)
            g.drawImage(Icons.tray(mark, 24, false), x + 8, 252, null)
            g.drawImage(Icons.tray(mark, 66, false), x + 40, 236, null)
            g.color = Color.WHITE; g.drawString(mark.name, x + 6, 314)
        }
        g.dispose()
        save(sheet, "icons-sheet")
    }
}
