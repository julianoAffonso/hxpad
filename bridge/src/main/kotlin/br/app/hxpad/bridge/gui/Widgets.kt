package br.app.hxpad.bridge.gui

import java.awt.BasicStroke
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.plaf.basic.BasicButtonUI
import javax.swing.plaf.basic.BasicCheckBoxUI

internal fun Graphics.smooth(): Graphics2D = (this as Graphics2D).apply {
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
}

/** Text that wraps at a width, and knows its height before it is shown. */
internal class Words(val text: String, font: Font, color: java.awt.Color, width: Int, private val centred: Boolean = false) : JComponent() {
    private val lines: List<String>
    private val step: Int

    init {
        this.font = font
        foreground = color
        val m = getFontMetrics(font)
        step = m.height + 1
        val out = ArrayList<String>()
        var line = ""
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            var w = word
            val longer = if (line.isEmpty()) w else "$line $w"
            if (m.stringWidth(longer) <= width) { line = longer; continue }
            if (line.isNotEmpty()) out += line
            while (m.stringWidth(w) > width && w.length > 1) {      // one word longer than the line is cut
                var n = w.length - 1
                while (n > 1 && m.stringWidth(w.substring(0, n)) > width) n--
                out += w.substring(0, n); w = w.substring(n)
            }
            line = w
        }
        if (line.isNotEmpty()) out += line
        lines = out
        setSize(width, lines.size * step)
        preferredSize = Dimension(width, lines.size * step)
    }

    private fun accessibleContextName(s: String) { toolTipText = null; name = s }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create().smooth()
        g2.font = font
        g2.color = foreground
        val m = g2.fontMetrics
        lines.forEachIndexed { i, s -> g2.drawString(s, if (centred) (width - m.stringWidth(s)) / 2 else 0, i * step + m.ascent) }
        g2.dispose()
    }
}

/** A rounded button in the theme's colours; [primary] is the one of the accent. */
internal class Pill(text: String, private val theme: Theme, private val primary: Boolean = false, act: () -> Unit) : JButton(text) {
    init {
        setUI(BasicButtonUI())
        font = Theme.font(13, bold = true)
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isOpaque = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        setSize(getFontMetrics(font).stringWidth(text) + 32, 32)
        preferredSize = size
        addActionListener { act() }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create().smooth()
        val base = if (primary) theme.accent else theme.raised
        g2.color = if (model.isPressed || model.isRollover) (if (theme.dark) base.brighter() else base.darker()) else base
        g2.fillRoundRect(1, 1, width - 2, height - 2, height - 2, height - 2)
        if (isFocusOwner) { g2.color = theme.accent; g2.stroke = BasicStroke(2f); g2.drawRoundRect(1, 1, width - 3, height - 3, height - 2, height - 2) }
        g2.color = if (primary) theme.onAccent else theme.text
        g2.font = font
        val m = g2.fontMetrics
        g2.drawString(text, (width - m.stringWidth(text)) / 2, (height - m.height) / 2 + m.ascent)
        g2.dispose()
    }
}

/** A checkbox drawn in the theme's colours, the same on every system. */
internal class Tick(text: String, on: Boolean, private val theme: Theme, act: (Boolean) -> Unit) : JCheckBox(text, on) {
    init {
        setUI(BasicCheckBoxUI())
        font = Theme.font(13)
        foreground = theme.text
        isOpaque = false
        isFocusPainted = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        icon = box
        iconTextGap = 8
        setSize(getFontMetrics(font).stringWidth(text) + 34, 32)
        preferredSize = size
        addActionListener { act(isSelected) }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create().smooth()
        box.paintIcon(this, g2, 0, (height - box.iconHeight) / 2)
        g2.color = theme.text
        g2.font = font
        val m = g2.fontMetrics
        g2.drawString(text, box.iconWidth + 8, (height - m.height) / 2 + m.ascent)
        g2.dispose()
    }

    private val box: Icon get() = object : Icon {
        override fun getIconWidth() = 18
        override fun getIconHeight() = 18
        override fun paintIcon(c: java.awt.Component?, g: Graphics, x: Int, y: Int) {
            val g2 = g.create().smooth()
            g2.stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            if (isSelected) {
                g2.color = theme.accent
                g2.fillRoundRect(x + 1, y + 1, 16, 16, 6, 6)
                g2.color = theme.onAccent
                g2.drawPolyline(intArrayOf(x + 5, x + 8, x + 13), intArrayOf(y + 9, y + 12, y + 6), 3)
            } else {
                g2.color = theme.muted
                g2.drawRoundRect(x + 1, y + 1, 15, 15, 6, 6)
            }
            if (isFocusOwner) { g2.color = theme.accent; g2.drawRoundRect(x, y, 17, 17, 8, 8) }
            g2.dispose()
        }
    }
}
