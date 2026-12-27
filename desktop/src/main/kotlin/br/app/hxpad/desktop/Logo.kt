package br.app.hxpad.desktop

import org.w3c.dom.Element
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The program's icon on a computer, drawn from the Android launcher's own two drawings (app/src/main/res/drawable), which are in
 * the program as they are: the window's, the Dock's, and the files the packages take (`./gradlew :desktop:icons`).
 */
internal object Logo {
    /** what a launcher shows of the drawing's 108: from 18, 72 across, with its corners rounded */
    private const val FROM = 18.0; private const val ACROSS = 72.0; private const val CORNER = 32.0

    private fun drawing(name: String): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(Logo::class.java.getResourceAsStream("/ic_launcher_$name.xml")!!.use { java.io.ByteArrayInputStream(it.readBytes()) }).documentElement

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { n -> (0 until n.length).map { n.item(it) as Element } }
    private fun Element.android(name: String) = getAttribute("android:$name")

    /** [margin] is the empty rim around the tile, as a part of the size: a Mac's Dock and Finder expect one. */
    fun image(size: Int, margin: Double = 0.0): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.translate(size * margin, size * margin)
        g.scale(size * (1 - 2 * margin) / ACROSS, size * (1 - 2 * margin) / ACROSS)
        g.translate(-FROM, -FROM)
        g.color = Color.decode(drawing("background").all("solid").single().android("color"))
        g.fill(RoundRectangle2D.Double(FROM, FROM, ACROSS, ACROSS, CORNER, CORNER))
        for (p in drawing("foreground").all("path")) {
            val shape = path(p.android("pathData"))
            p.android("fillColor").takeIf { it.isNotEmpty() }?.let { g.color = Color.decode(it); g.fill(shape) }
            p.android("strokeColor").takeIf { it.isNotEmpty() }?.let {
                g.color = Color.decode(it)
                g.stroke = BasicStroke(p.android("strokeWidth").toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.draw(shape)
            }
        }
        g.dispose()
        return img
    }

    /** A path as the drawing writes it: move, line, across, down, curve, arc and close. Anything else is refused, not left out. */
    fun path(data: String): Path2D.Double {
        val words = Regex("[A-Za-z]|-?(\\d+\\.?\\d*|\\.\\d+)").findAll(data).map { it.value }.toList()
        val out = Path2D.Double()
        var i = 0; var command = ' '; var x = 0.0; var y = 0.0
        fun next() = words[i++].toDouble()
        while (i < words.size) {
            if (words[i][0].isLetter()) command = words[i++][0]
            val dx = if (command.isLowerCase()) x else 0.0; val dy = if (command.isLowerCase()) y else 0.0
            when (command.uppercaseChar()) {
                'M' -> { x = next() + dx; y = next() + dy; out.moveTo(x, y); command = if (command == 'm') 'l' else 'L' }
                'L' -> { x = next() + dx; y = next() + dy; out.lineTo(x, y) }
                'H' -> { x = next() + dx; out.lineTo(x, y) }
                'V' -> { y = next() + dy; out.lineTo(x, y) }
                'C' -> { val c = DoubleArray(6) { next() + if (it % 2 == 0) dx else dy }; out.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]); x = c[4]; y = c[5] }
                'A' -> {
                    val r = next(); require(next() == r && next() == 0.0) { "only arcs of a circle: $data" }
                    val large = next() != 0.0; val sweep = next() != 0.0
                    val toX = next() + dx; val toY = next() + dy
                    arc(out, x, y, toX, toY, r, large, sweep); x = toX; y = toY
                }
                'Z' -> { out.closePath(); out.currentPoint?.let { x = it.x; y = it.y } }
                else -> error("a path command this does not draw: $command in $data")
            }
        }
        return out
    }

    /** An arc of a circle from one point to another, as curves (SVG's own way of finding its centre). */
    private fun arc(out: Path2D, x0: Double, y0: Double, x1: Double, y1: Double, radius: Double, large: Boolean, sweep: Boolean) {
        val mx = (x0 - x1) / 2; val my = (y0 - y1) / 2
        val half = sqrt(mx * mx + my * my)
        if (half == 0.0) return
        val r = maxOf(radius, half)
        val k = sqrt(maxOf(0.0, r * r - half * half)) / half * if (large != sweep) 1 else -1
        val cx = k * my + (x0 + x1) / 2; val cy = -k * mx + (y0 + y1) / 2
        val from = atan2(y0 - cy, x0 - cx)
        var turn = atan2(y1 - cy, x1 - cx) - from
        if (sweep && turn < 0) turn += 2 * PI
        if (!sweep && turn > 0) turn -= 2 * PI
        val parts = kotlin.math.ceil(kotlin.math.abs(turn) / (PI / 2) - 1e-9).toInt().coerceAtLeast(1)
        val step = turn / parts
        val h = 4.0 / 3 * tan(step / 4)
        repeat(parts) {
            val a = from + it * step; val b = a + step
            out.curveTo(cx + r * (cos(a) - h * sin(a)), cy + r * (sin(a) + h * cos(a)), cx + r * (cos(b) + h * sin(b)), cy + r * (sin(b) - h * cos(b)),
                cx + r * cos(b), cy + r * sin(b))
        }
    }

    /** The rim of a Mac's icon: its tile is 824 across in 1024. */
    const val MAC_MARGIN = 100.0 / 1024

    private fun png(image: BufferedImage) = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()

    /** A Mac's .icns: each size as a PNG under its own four letters, from 16 to 1024. */
    fun icns(): ByteArray {
        val parts = listOf("icp4" to 16, "icp5" to 32, "icp6" to 64, "ic07" to 128, "ic08" to 256, "ic09" to 512, "ic10" to 1024,
            "ic11" to 32, "ic12" to 64, "ic13" to 256, "ic14" to 512).map { (type, size) -> type to png(image(size, MAC_MARGIN)) }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeBytes("icns"); writeInt(8 + parts.sumOf { 8 + it.second.size })
            for ((type, data) in parts) { writeBytes(type); writeInt(8 + data.size); write(data) }
        }
        return bytes.toByteArray()
    }

    /** Windows' .ico: each size as a PNG, after a table of them; 256 is written as 0. */
    fun ico(): ByteArray {
        val parts = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256).map { it to png(image(it)) }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            fun le16(n: Int) { write(n); write(n shr 8) }
            fun le32(n: Int) { le16(n); le16(n shr 16) }
            le16(0); le16(1); le16(parts.size)
            var at = 6 + 16 * parts.size
            for ((size, data) in parts) { write(size % 256); write(size % 256); write(0); write(0); le16(1); le16(32); le32(data.size); le32(at); at += data.size }
            parts.forEach { write(it.second) }
        }
        return bytes.toByteArray()
    }

    fun write(folder: File) {
        folder.mkdirs()
        File(folder, "hxpad.icns").writeBytes(icns())
        File(folder, "hxpad.png").writeBytes(png(image(512)))
        File(folder, "hxpad.ico").writeBytes(ico())
    }
}

fun main(args: Array<String>) = Logo.write(File(args[0]))
