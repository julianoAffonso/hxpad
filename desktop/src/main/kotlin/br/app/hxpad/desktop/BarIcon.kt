package br.app.hxpad.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import br.app.hxpad.RemoteControl
import br.app.hxpad.Words
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.gui.Mark
import br.app.hxpad.bridge.gui.tryIcon
import br.app.hxpad.platform.warn
import java.awt.BasicStroke
import java.awt.CheckboxMenuItem
import java.awt.Color
import java.awt.Graphics2D
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage

/** The window's icon; the Dock's too, when the program is not from a package that carries it. */
internal fun windowIcon(): Painter {
    runCatching {
        if (java.awt.Taskbar.isTaskbarSupported()) java.awt.Taskbar.getTaskbar().iconImage = Logo.image(256, if (Os.current() == Os.MAC) Logo.MAC_MARGIN else 0.0)
    }
    return BitmapPainter(Logo.image(256).toComposeImageBitmap())
}

/**
 * The icon by the clock: the launcher's chain, four blocks on a line. A Mac's bar takes a wide picture, so there it is the whole
 * chain, pick and arrow too, black for the system to paint ([template]) with the state told by shape alone. A tray elsewhere takes a
 * square: the four blocks on the launcher's dark tile, in its colours.
 */
internal object BarPicture {
    const val MAC_WIDTH = 38; const val MAC_HEIGHT = 18; const val SQUARE = 24
    private val COLOURS = listOf(0xFFB829, 0xF23B4E, 0x2F7BF5, 0x1FC16B).map(::Color)
    private val LINE = Color(0xCDBDFF)

    fun image(mark: Mark, scale: Double, template: Boolean): BufferedImage {
        val w = if (template) MAC_WIDTH else SQUARE; val h = if (template) MAC_HEIGHT else SQUARE
        val img = BufferedImage(Math.round(w * scale).toInt(), Math.round(h * scale).toInt(), BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.scale(img.width.toDouble() / w, img.height.toDouble() / h)
        if (template) chain(g, mark) else tile(g, mark)
        g.dispose()
        return img
    }

    private fun chain(g: Graphics2D, mark: Mark) {
        g.color = Color.BLACK
        g.fill(Path2D.Double().apply { moveTo(2.0, 5.5); curveTo(3.5, 5.5, 5.0, 8.0, 5.0, 9.0); curveTo(5.0, 10.0, 3.5, 12.5, 2.0, 12.5); curveTo(0.0, 12.5, 0.0, 5.5, 2.0, 5.5); closePath() })
        g.fill(Path2D.Double().apply { moveTo(34.0, 5.5); lineTo(38.0, 9.0); lineTo(34.0, 12.5); closePath() })
        g.stroke = BasicStroke(1f)
        // the line between the blocks, which are then read one by one
        for (x in listOf(4.0, 12.0, 19.0, 26.0, 33.0)) g.fill(Rectangle2D.Double(x, 8.5, if (x == 4.0) 2.0 else 1.0, 1.0))
        for (i in 0..3) {
            val x = 6.0 + 7 * i
            if (mark == Mark.CONNECTED) g.fill(Rectangle2D.Double(x, 4.0, 6.0, 10.0)) else g.draw(Rectangle2D.Double(x + 0.5, 4.5, 5.0, 9.0))
        }
        when (mark) {
            Mark.NO_UNIT -> slash(g, 10.0, 17.0, 28.0, 1.0)
            Mark.PROBLEM -> {
                // a warning triangle over the middle of the chain, its mark cut out of it
                g.composite = java.awt.AlphaComposite.Clear
                g.fill(triangle(19.0, -1.0, 12.0, 19.0))
                g.composite = java.awt.AlphaComposite.SrcOver
                val t = java.awt.geom.Area(triangle(19.0, 1.0, 10.0, 17.0))
                t.subtract(java.awt.geom.Area(Rectangle2D.Double(18.0, 6.0, 2.0, 6.0)))
                t.subtract(java.awt.geom.Area(Rectangle2D.Double(18.0, 13.5, 2.0, 2.0)))
                g.fill(t)
            }
            else -> {}
        }
    }

    private fun triangle(x: Double, top: Double, half: Double, bottom: Double) = Path2D.Double().apply { moveTo(x, top); lineTo(x + half, bottom); lineTo(x - half, bottom); closePath() }

    private fun slash(g: Graphics2D, x0: Double, y0: Double, x1: Double, y1: Double) {
        g.composite = java.awt.AlphaComposite.Clear
        g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Line2D.Double(x0, y0, x1, y1))
        g.composite = java.awt.AlphaComposite.SrcOver
        g.stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Line2D.Double(x0, y0, x1, y1))
    }

    private fun tile(g: Graphics2D, mark: Mark) {
        g.color = Color(0x1B1530)
        g.fill(java.awt.geom.RoundRectangle2D.Double(0.0, 0.0, 24.0, 24.0, 10.0, 10.0))
        g.color = LINE
        g.fill(Rectangle2D.Double(0.0, 11.5, 24.0, 1.0))
        for (i in 0..3) {
            val x = 1.0 + 6 * i
            g.color = if (mark == Mark.NO_UNIT || mark == Mark.PROBLEM) Color(0x8A8499) else COLOURS[i]
            if (mark == Mark.CONNECTED) g.fill(Rectangle2D.Double(x, 6.0, 4.0, 12.0))
            else {
                val inner = Rectangle2D.Double(x + 0.75, 6.75, 2.5, 10.5)
                val was = g.color
                g.color = Color(0x1B1530); g.fill(inner)
                g.color = was; g.stroke = BasicStroke(1.5f); g.draw(inner)
            }
        }
        if (mark == Mark.NO_UNIT) { g.color = Color(0xFFB829); g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Line2D.Double(4.0, 21.0, 20.0, 3.0)) }
        if (mark == Mark.PROBLEM) {
            g.color = Color(0xF23B4E); g.fill(java.awt.geom.Ellipse2D.Double(4.0, 4.0, 16.0, 16.0))
            g.color = Color.WHITE; g.fill(Rectangle2D.Double(10.75, 7.0, 2.5, 6.5)); g.fill(Rectangle2D.Double(10.75, 15.0, 2.5, 2.5))
        }
    }
}

/**
 * The icon by the clock and its menu, for as long as this is in the composition: the remote control on. [there] is told whether the
 * system took it; where it has no tray, nothing is shown and the window stays as it was.
 */
@Composable
internal fun BarIcon(remote: RemoteControl, words: Words, there: (Boolean) -> Unit, open: () -> Unit, quit: () -> Unit) {
    val view by remote.view.collectAsState()
    val away by remote.away.collectAsState()
    val bar = remember { Bar(Os.current(), words, choose = { when (it) {
        Choice.OPEN -> open()
        Choice.REMOTE -> { open(); remote.set(false) }        // the window is there before the icon goes
        Choice.TAKE_BACK -> remote.useHere()
        Choice.QUIT -> quit()
    } }) }
    DisposableEffect(bar) {
        there(bar.put())
        onDispose { bar.remove(); there(false) }
    }
    SideEffect { bar.show(barMenu(view, away, words, Os.current()), barMark(view, away)) }
}

/** The AWT side, on the screen's thread. */
private class Bar(private val os: Os, private val words: Words, private val choose: (Choice) -> Unit) {
    private var icon: TrayIcon? = null
    private var menu = PopupMenu()
    private var items: List<Item> = emptyList()
    private var mark: Mark? = null

    private fun picture(mark: Mark): java.awt.Image {
        if (os == Os.MAC) return BaseMultiResolutionImage(BarPicture.image(mark, 1.0, true), BarPicture.image(mark, 2.0, true))
        val scale = SystemTray.getSystemTray().trayIconSize.height.toDouble() / BarPicture.SQUARE
        return BaseMultiResolutionImage(BarPicture.image(mark, scale, false), BarPicture.image(mark, scale * 2, false))
    }

    fun put(): Boolean {
        try {
            if (!SystemTray.isSupported()) return false
            val (made, added) = tryIcon({ PopupMenu() }, { TrayIcon(picture(Mark.READY), "HXpad", it).also(::listen) }, SystemTray.getSystemTray()::add)
            menu = made; icon = added; items = emptyList(); mark = null
            return true
        } catch (e: Exception) {
            warn("no icon by the clock: ${e.message}")
            return false
        }
    }

    private fun listen(icon: TrayIcon) {
        // a Mac's keeps its own width, and opens the menu on a click; elsewhere a click opens the window
        icon.isImageAutoSize = os != Os.MAC
        if (os != Os.MAC) {
            icon.addActionListener { choose(Choice.OPEN) }
            icon.addMouseListener(object : MouseAdapter() { override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1) choose(Choice.OPEN) } })
        }
    }

    fun show(now: List<Item>, state: Mark) {
        val icon = icon ?: return
        if (state != mark) { mark = state; icon.image = picture(state) }
        icon.toolTip = "HXpad, ${words.remote}: ${now.first().text}"
        if (now == items) return
        items = now
        menu.removeAll()
        for (i in now) when {
            i.text == null -> menu.addSeparator()
            i.ticked != null -> menu.add(CheckboxMenuItem(i.text, i.ticked).also { m -> m.isEnabled = i.enabled; m.addItemListener { i.choice?.let(choose) } })
            else -> menu.add(MenuItem(i.text).also { m -> m.isEnabled = i.enabled; m.addActionListener { i.choice?.let(choose) } })
        }
    }

    fun remove() {
        icon?.let { SystemTray.getSystemTray().remove(it) }
        icon = null
    }
}
