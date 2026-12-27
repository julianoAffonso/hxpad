package br.app.hxpad.desktop

import br.app.hxpad.Words
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.gui.Mark
import br.app.hxpad.bridge.gui.Serving
import br.app.hxpad.bridge.gui.ViewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** When the program stays by the clock, what its icon and menu say, and the icons themselves (pictures to be looked at). */
class StayTest {
    private val ready = ViewState(serving = Serving("192.168.0.10", 4246, true, "code", "link"), unit = UnitPresence.PRESENT)
    private val words = Words(portuguese = false)

    @Test fun `closing quits unless the remote control is on and there is an icon to come back by`() {
        for (told in listOf(false, true)) {
            assertEquals(Closing.QUIT, closing(on = false, iconThere = true, told))
            assertEquals(Closing.QUIT, closing(on = true, iconThere = false, told))
            assertEquals(Closing.QUIT, closing(on = false, iconThere = false, told))
        }
        assertEquals(Closing.TELL, closing(on = true, iconThere = true, told = false))
        assertEquals(Closing.HIDE, closing(on = true, iconThere = true, told = true))
    }

    @Test fun `the window is never out of sight without the icon`() {
        for (putAway in listOf(false, true)) for (on in listOf(false, true)) for (icon in listOf(false, true))
            assertEquals(putAway && on && icon, hidden(putAway, on, icon))
    }

    private fun choices(view: ViewState, away: Boolean) = barMenu(view, away, words, Os.MAC).mapNotNull { it.choice }

    @Test fun `the menu takes the unit back only while a device has it, and not over an install`() {
        assertEquals(listOf(Choice.OPEN, Choice.REMOTE, Choice.QUIT), choices(ready, false))
        assertEquals(listOf(Choice.OPEN, Choice.REMOTE, Choice.TAKE_BACK, Choice.QUIT), choices(ready.device("Tablet"), true))
        val installing = ready.device("Tablet").copy(installing = true)
        assertEquals(listOf(Choice.OPEN, Choice.REMOTE, Choice.QUIT), choices(installing, true))
        assertFalse(barMenu(installing, true, words, Os.MAC).first { it.choice == Choice.REMOTE }.enabled)
        val menu = barMenu(ready.device("Tablet"), true, words, Os.MAC)
        assertEquals("Ready", ready.let { barMenu(it, false, words, Os.MAC).first().text })
        assertEquals("Connected: Tablet", menu.first().text)
        assertTrue(menu.any { it.text == "Take back the HX Stomp" })
        assertEquals("Retomar o HX Stomp", Words(portuguese = true).takeBack)
    }

    @Test fun `the icon tells waiting, a device and a problem apart`() {
        assertEquals(Mark.READY, barMark(ready, false))
        assertEquals(Mark.CONNECTED, barMark(ready.device("Tablet"), true))
        assertEquals(Mark.CONNECTED, barMark(ready, true))
        assertEquals(Mark.NO_UNIT, barMark(ready.presence(UnitPresence.ABSENT), false))
        assertEquals(Mark.PROBLEM, barMark(ready.failed(StartProblem.NoNetwork), false))
        for (template in listOf(false, true)) {
            val all = Mark.entries.map { m -> BarPicture.image(m, 2.0, template).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width).toList() } }
            assertEquals(Mark.entries.size, all.toSet().size)
        }
        // a Mac's is for the system to paint: black and nothing else
        for (m in Mark.entries) BarPicture.image(m, 2.0, true).let { i -> for (p in i.getRGB(0, 0, i.width, i.height, null, 0, i.width)) assertEquals(0, p and 0xFFFFFF) }
    }

    @Test fun `the launcher's drawing is the program's icon`() {
        val icon = Logo.image(108)
        assertEquals("the tile", Color(0x1B1530), Color(icon.getRGB(54, 20), true))
        // the four blocks, at their places in the drawing's 108, seen in the 72 the tile shows
        for ((x, colour) in listOf(40 to 0xFFB829, 50 to 0xF23B4E, 61 to 0x2F7BF5, 71 to 0x1FC16B))
            assertEquals(Color(colour), Color(icon.getRGB((x - 18) * 108 / 72, (51 - 18) * 108 / 72), true))
        assertEquals("round corners", 0, icon.getRGB(1, 1) ushr 24)
        val icns = Logo.icns()
        assertEquals("icns", String(icns, 0, 4))
        assertEquals(icns.size, java.nio.ByteBuffer.wrap(icns, 4, 4).int)
        assertNotEquals(0, icns.size)
    }

    @Test fun pictures() {
        val out = File(System.getProperty("pictures.dir")).apply { mkdirs() }
        fun white(i: BufferedImage) = BufferedImage(i.width, i.height, BufferedImage.TYPE_INT_ARGB).also { o ->
            for (y in 0 until i.height) for (x in 0 until i.width) o.setRGB(x, y, (i.getRGB(x, y) and 0xFF000000.toInt()) or 0xFFFFFF)
        }
        fun sheet(scale: Int, name: String) {
            val s = BufferedImage(4 * 56 * scale, 3 * 30 * scale, BufferedImage.TYPE_INT_RGB)
            val g = s.createGraphics()
            listOf(0xECECEC, 0x262626, 0x808080).forEachIndexed { row, c -> g.color = Color(c); g.fillRect(0, row * 30 * scale, s.width, 30 * scale) }
            Mark.entries.forEachIndexed { n, m ->
                val x = (n * 56 + 8) * scale
                val mac = BarPicture.image(m, scale.toDouble(), true)
                g.drawImage(mac, x, 6 * scale, null)
                g.drawImage(white(mac), x, 36 * scale, null)
                g.drawImage(BarPicture.image(m, scale.toDouble(), false), x + 7 * scale, 63 * scale, null)
            }
            g.dispose()
            ImageIO.write(s, "png", File(out, "$name.png"))
        }
        sheet(1, "bar-icons-1x"); sheet(2, "bar-icons-2x"); sheet(8, "bar-icons-large")
        ImageIO.write(Logo.image(512, Logo.MAC_MARGIN), "png", File(out, "dock-icon.png"))
    }
}
