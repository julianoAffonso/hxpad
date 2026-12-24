package br.app.hxpad.bridge.gui

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/**
 * The program's icons, drawn here so they are sharp at every size: the app's icon (docs/logo.svg: a cable with four blocks),
 * and the icon of the bar, one block on the cable whose shape says the state.
 */
object Icons {
    private fun image(size: Int, draw: (Graphics2D) -> Unit): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        draw(g)
        g.dispose()
        return img
    }

    /** The app's icon. [margin] is the empty rim a Mac's Dock and Finder expect, as a part of the size. */
    fun logo(size: Int, margin: Double = 0.0): BufferedImage = image(size) { g ->
        val side = size * (1 - 2 * margin)
        g.translate(size * margin, size * margin)
        g.scale(side / 72.0, side / 72.0)
        g.translate(-18.0, -18.0)
        g.color = Color(0x1B1530)
        g.fill(RoundRectangle2D.Double(18.0, 18.0, 72.0, 72.0, 32.0, 32.0))
        g.color = Color(0xCDBDFF)
        g.stroke = BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Line2D.Double(27.0, 54.0, 78.0, 54.0))
        g.fill(Path2D.Double().apply { moveTo(24.5, 48.8); curveTo(27.8, 48.8, 33.0, 52.2, 33.0, 54.0); curveTo(33.0, 55.8, 27.8, 59.2, 24.5, 59.2); curveTo(22.6, 59.2, 22.0, 57.0, 22.0, 54.0); curveTo(22.0, 51.0, 22.6, 48.8, 24.5, 48.8); closePath() })
        g.fill(Path2D.Double().apply { moveTo(77.0, 49.2); lineTo(86.0, 54.0); lineTo(77.0, 58.8); closePath() })
        listOf(0xFFB829, 0xF23B4E, 0x2F7BF5, 0x1FC16B).forEachIndexed { i, rgb ->
            g.color = Color(rgb)
            g.fill(RoundRectangle2D.Double(34.5 + 10.5 * i, 48.5, 11.0 - 2.0, 11.0, 4.0, 4.0))
        }
    }

    /**
     * The icon of the bar. [template] is a Mac's: black with transparency, which the system paints for a light or a dark bar,
     * so only the shape tells the state. Elsewhere it is a dark tile, readable on any bar, and the colour tells it too.
     */
    fun tray(mark: Mark, size: Int, template: Boolean): BufferedImage = image(size) { g ->
        g.scale(size / 22.0, size / 22.0)
        val cable = if (template) Color.BLACK else Color(0xCDBDFF)
        val block = if (template) Color.BLACK else when (mark) {
            Mark.READY -> Color(0xCDBDFF)
            Mark.CONNECTED -> Color(0x1FC16B)
            Mark.NO_UNIT -> Color(0xFFB829)
            Mark.PROBLEM -> Color(0xF23B4E)
        }
        if (!template) {
            g.color = Color(0x1B1530)
            g.fill(RoundRectangle2D.Double(0.0, 0.0, 22.0, 22.0, 9.0, 9.0))
        }
        g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = cable
        g.draw(Line2D.Double(2.0, 11.0, 4.5, 11.0))
        g.draw(Line2D.Double(17.5, 11.0, 20.0, 11.0))
        g.color = block
        val box = RoundRectangle2D.Double(5.5, 5.5, 11.0, 11.0, 5.0, 5.0)
        when (mark) {
            Mark.READY -> g.draw(box)
            Mark.CONNECTED -> { g.fill(box); g.draw(box) }
            Mark.NO_UNIT -> {
                g.stroke = BasicStroke(1.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(3f, 2.2f), 1.5f)
                g.draw(box)
                g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.draw(Line2D.Double(4.5, 17.5, 17.5, 4.5))
            }
            Mark.PROBLEM -> {
                val full = RoundRectangle2D.Double(4.5, 3.5, 13.0, 15.0, 6.0, 6.0)
                val mask = java.awt.geom.Area(full)
                mask.subtract(java.awt.geom.Area(RoundRectangle2D.Double(9.8, 6.0, 2.4, 6.4, 2.0, 2.0)))
                mask.subtract(java.awt.geom.Area(java.awt.geom.Ellipse2D.Double(9.6, 13.6, 2.8, 2.8)))
                g.fill(mask)
            }
        }
    }
}
