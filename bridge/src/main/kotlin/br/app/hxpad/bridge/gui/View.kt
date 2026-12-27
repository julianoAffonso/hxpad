package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.Qr
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.border.EmptyBorder

/** What the window's buttons do. */
interface ViewActions {
    fun copy(code: String) {}
    fun disconnect() {}
    fun reveal() {}
    fun startWithComputer(on: Boolean) {}
    fun newCode() {}
    fun update() {}
    fun quit() {}
    /** the page of what took this program's place */
    fun successor() {}
}

/** The window's content, drawn anew from the state each time it changes. A fixed size, the same in every state, so nothing jumps. */
class View(private val texts: Texts, private val os: Os, private val tray: Boolean, private val actions: ViewActions) : JPanel(null) {
    var theme = Theme.LIGHT
        private set
    private var cards: List<IntArray> = emptyList()

    init {
        preferredSize = Dimension(WIDTH, HEIGHT)
        setSize(WIDTH, HEIGHT)
        isOpaque = true
    }

    fun show(state: ViewState, theme: Theme, startsWithComputer: Boolean, copied: Boolean = false) {
        this.theme = theme
        background = theme.background
        removeAll()
        val cards = ArrayList<IntArray>()

        // the header
        place(Picture(Icons.logo(96), 36, 36), MARGIN, 16)
        place(Words(texts.title, Theme.font(21, bold = true), theme.text, 300), MARGIN + 48, 21)

        if (state.canUpdate) {
            val fresh = Pill(texts.update, theme, primary = true) { actions.update() }
            place(fresh, WIDTH - MARGIN - fresh.width, 17)
            val font = Theme.font(13); val words = texts.newVersion(state.newer!!)
            val said = Words(words, font, theme.muted, minOf(230, getFontMetrics(font).stringWidth(words) + 4))
            place(said, WIDTH - MARGIN - fresh.width - 12 - said.width, 17 + (fresh.height - said.height) / 2)
        }

        // the state
        val status = statusOf(state, texts, os)
        val canDisconnect = state.device != null && !state.installing
        val button = if (canDisconnect) Pill(texts.disconnect, theme) { actions.disconnect() } else null
        val room = WIDTH - 2 * MARGIN - 56 - (button?.width?.plus(20) ?: 16)
        val line = Words(status.line, Theme.font(17, bold = true), theme.text, room)
        val help = Words(status.help, Theme.font(13), theme.muted, room)
        val top = 66
        val textHeight = line.height + if (status.help.isEmpty()) 0 else help.height + 3
        val cardHeight = maxOf(78, textHeight + 28)
        cards += intArrayOf(MARGIN, top, WIDTH - 2 * MARGIN, cardHeight)
        val textTop = top + (cardHeight - textHeight) / 2
        place(Dot(theme.tone(status.tone)), MARGIN + 20, textTop + (line.height - 12) / 2)
        place(line, MARGIN + 46, textTop)
        if (status.help.isNotEmpty()) place(help, MARGIN + 46, textTop + line.height + 3)
        button?.let { place(it, WIDTH - MARGIN - 16 - it.width, top + (cardHeight - it.height) / 2) }

        // the pairing
        val body = top + cardHeight + 14
        val serving = state.serving
        if (serving != null) {
            val side = BODY_BOTTOM - body
            cards += intArrayOf(MARGIN, body, LEFT, side)
            cards += intArrayOf(MARGIN + LEFT + 14, body, WIDTH - 2 * MARGIN - LEFT - 14, side)
            val camera = Words(texts.camera, Theme.font(12), theme.muted, LEFT - 32, centred = true)
            val qr = minOf(LEFT - 20, side - camera.height - 30)
            val x = MARGIN + (LEFT - qr) / 2
            if (state.hidden) {
                place(Words(texts.hidden, Theme.font(13), theme.muted, qr, centred = true), x, body + qr / 2 - 30)
                val reveal = Pill(texts.showCode, theme, primary = true) { actions.reveal() }
                place(reveal, MARGIN + (LEFT - reveal.width) / 2, body + qr / 2)
            } else {
                Qr.encode(serving.link)?.let { place(Code(it, qr), x, body + 10) }
                place(camera, MARGIN + 16, body + 10 + qr + 6)
            }

            val right = MARGIN + LEFT + 14 + 22
            val wide = WIDTH - MARGIN - 22 - right
            var y = body + 20
            y += place(Words(texts.code, Theme.font(12, bold = true), theme.muted, wide), right, y) + 6
            val groups = if (state.hidden) List(5) { "•••••" } else serving.code.split('-')
            val big = Theme.mono(27)
            for (row in listOf(groups.take(3).joinToString("-") + "-", groups.drop(3).joinToString("-")))
                y += place(selectable(row, big, theme.text, wide), right, y) + 2
            y += 10
            if (!state.hidden) {
                val copy = Pill(if (copied) texts.copied else texts.copy, theme, primary = true) { actions.copy(serving.code) }
                y += place(copy, right, y)
            }
            y += 20
            y += place(Words(texts.address, Theme.font(12, bold = true), theme.muted, wide), right, y) + 4
            y += place(selectable(serving.shown, Theme.mono(17), theme.text, wide), right, y)
            val keep = Words(texts.keep, Theme.font(12), theme.muted, wide)
            place(keep, right, BODY_BOTTOM - keep.height - 16)
        }

        // the foot
        val tick = Tick(texts.startWithComputer, startsWithComputer, theme) { actions.startWithComputer(it) }
        place(tick, MARGIN, FOOT)
        val quit = Pill(texts.quit, theme) { actions.quit() }
        place(quit, WIDTH - MARGIN - quit.width, FOOT)
        if (!state.installing && !state.updating && serving != null) {
            val fresh = Pill(texts.newCode, theme) { actions.newCode() }
            place(fresh, quit.x - 10 - fresh.width, FOOT)
        }
        place(Words(if (!tray) texts.closeStops else if (os == Os.WINDOWS) texts.closeKeepsWindows else texts.closeKeeps, Theme.font(11), theme.muted, WIDTH - 2 * MARGIN), MARGIN, FOOT + 38)

        // what took this program's place
        val rest = HEIGHT - ENDED - 14
        cards += intArrayOf(MARGIN, ENDED, WIDTH - 2 * MARGIN, rest)
        val see = Pill(texts.endedOpen, theme) { actions.successor() }
        val ended = Words(texts.ended, Theme.font(13), theme.text, WIDTH - 2 * MARGIN - see.width - 52)
        place(ended, MARGIN + 20, ENDED + (rest - ended.height) / 2)
        place(see, WIDTH - MARGIN - 16 - see.width, ENDED + (rest - see.height) / 2)

        this.cards = cards
        revalidate()
        repaint()
    }

    private fun place(c: JComponent, x: Int, y: Int): Int {
        c.setLocation(x, y)
        add(c)
        return c.height
    }

    private fun selectable(text: String, font: java.awt.Font, color: Color, width: Int) = JTextField(text).apply {
        this.font = font
        foreground = color
        isEditable = false
        isOpaque = false
        border = EmptyBorder(0, 0, 0, 0)
        selectionColor = theme.accent
        selectedTextColor = theme.onAccent
        setSize(width, getFontMetrics(font).height)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create().smooth()
        g2.color = theme.background
        g2.fillRect(0, 0, width, height)
        for ((x, y, w, h) in cards) {
            g2.color = theme.surface
            g2.fillRoundRect(x, y, w, h, 22, 22)
            g2.color = theme.line
            g2.drawRoundRect(x, y, w - 1, h - 1, 22, 22)
        }
        g2.dispose()
    }

    private class Dot(private val color: Color) : JComponent() {
        init { setSize(12, 12) }
        override fun paintComponent(g: Graphics) { g.create().smooth().apply { this.color = this@Dot.color; fillOval(0, 0, 12, 12); dispose() } }
    }

    private class Picture(private val image: java.awt.Image, w: Int, h: Int) : JComponent() {
        init { setSize(w, h) }
        override fun paintComponent(g: Graphics) {
            val g2 = g.create().smooth()
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g2.drawImage(image, 0, 0, width, height, null)
            g2.dispose()
        }
    }

    /** The QR code: black on white in either theme, with the white rim a camera needs. */
    private class Code(private val modules: Array<BooleanArray>, side: Int) : JComponent() {
        private val cell = side / (modules.size + 2 * QUIET)

        init { setSize(side, side); name = "qr" }

        override fun paintComponent(g: Graphics) {
            val g2 = g.create().smooth()
            g2.color = Color.WHITE
            g2.fillRoundRect(0, 0, width, height, 14, 14)
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_OFF)
            g2.color = Color.BLACK
            val start = (width - cell * modules.size) / 2
            for (y in modules.indices) for (x in modules.indices) if (modules[y][x]) g2.fillRect(start + x * cell, start + y * cell, cell, cell)
            g2.dispose()
        }

        private companion object { const val QUIET = 3 }
    }

    companion object {
        const val WIDTH = 760
        /** room for two lines under the buttons: some systems' letters are wide */
        const val HEIGHT = 694
        private const val MARGIN = 24
        private const val LEFT = 340
        private const val BODY_BOTTOM = 532
        private const val FOOT = 544
        private const val ENDED = 622
    }
}
