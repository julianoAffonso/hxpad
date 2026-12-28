package br.app.hxpad.desktop

import br.app.hxpad.ErrorReports
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.deviceName
import br.app.hxpad.platform.kept
import java.awt.Component
import java.awt.Container
import java.io.File
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skiko.SkiaLayer

/**
 * A computer's side of [ErrorReports], as Android's ErrorWindow: the relay's address from the build, the errors nobody caught, and
 * the picture of the program's own window. What an error says of this computer (folders, the user's and the computer's names) is
 * taken out before it is written.
 */
internal object ErrorWindow {
    fun start(app: Application, relay: String = System.getProperty("hxpad.errorRelay").orEmpty(), version: String = br.app.hxpad.BuildConfig.VERSION_NAME) {
        ErrorReports.choice(app.kept(ErrorReports.KEPT))
        if (relay.isEmpty()) return
        ErrorReports.device = system()
        ErrorReports.capture = ::capture
        val user = System.getProperty("user.name").orEmpty()
        ErrorReports.clean = { clean(it, user, deviceName) }
        ErrorReports.setUp(File(app.noBackupFilesDir, DIR), relay, version, { true }) { true }      // offline, the send fails and the report waits
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // an error of the first thread ends the program. The window's thread goes on to its next event, as Java has it, and so does
            // any other: what does end the window, an error of its drawing, comes by Compose's own way (Main.kt, `reporting`)
            runCatching { if (thread.name == "main") ErrorReports.record(error, crash = true) else ErrorReports.background(error) }
            if (before != null) before.uncaughtException(thread, error) else { System.err.print("Exception in thread \"${thread.name}\" "); error.printStackTrace() }
        }
        kotlin.concurrent.thread(name = "error-report") { ErrorReports.flush() }      // what an earlier crash left waiting
    }

    /** The computer's system as a report names it: no name of the computer's or of its user's. */
    internal fun system(os: String = System.getProperty("os.name"), version: String = System.getProperty("os.version"), arch: String = System.getProperty("os.arch")): String {
        val name = when { os.startsWith("Mac") -> "macOS"; os.startsWith("Windows") -> os; else -> os.substringBefore(' ') }
        // a Linux kernel's version may carry whatever who built it wrote after the numbers
        return "Computador, $name ${version.takeWhile { it.isDigit() || it == '.' }}, $arch"
    }

    /** An error's text without this computer in it. The lines of the trace's frames are the program's own code and stay. */
    internal fun clean(trace: String, user: String, host: String): String {
        val names = listOf(user, host).filter { it.length >= 3 && !it.equals("HXpad", ignoreCase = true) }
            .map { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) }
        return trace.lines().joinToString("\n") { line ->
            if (line.startsWith("\tat ")) line
            else names.fold(line.replace(PATH, "<path>").replace(LOCAL_NAME, "<computer>")) { text, name -> text.replace(name, "<name>") }
        }
    }

    // from where a path begins to the end of its line (a name may have spaces), leaving the reason Java puts in parentheses after it
    private val PATH = Regex("""(?:file:/*|(?<![\p{L}\p{N}_./~-])(?:~?/(?=[^\s/])|[A-Za-z]:[\\/]|\\\\)).*?(?= \([^()]*\)$|$)""")
    private val LOCAL_NAME = Regex("""[\p{L}\p{N}_-]+\.(?:local|lan|home)(?![\p{L}\p{N}_.])""", RegexOption.IGNORE_CASE)

    // the program's own window, small, in a JPEG: what the window itself drew, not the computer's screen (no permission, and nothing
    // over it). With a window of the program's open over the screen there is none, as on Android, where that one is not in the
    // picture: here it would be, and it may show a pairing code
    internal fun capture(part: File, to: File) {
        if (ErrorReports.dialogs > 0) return
        val bitmap = shot() ?: return
        if (bitmap.width <= 0 || bitmap.height <= 0) return
        val scale = minOf(1f, IMAGE_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height))
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1); val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val small = Surface.makeRasterN32Premul(width, height)
        small.canvas.drawImageRect(Image.makeFromBitmap(bitmap), Rect.makeWH(width.toFloat(), height.toFloat()))
        val jpeg = small.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, IMAGE_QUALITY) ?: return
        part.writeBytes(jpeg.bytes)
        part.renameTo(to)
    }

    /** what the program's window last drew; the tests take its place */
    internal var shot: () -> Bitmap? = { java.awt.Window.getWindows().filter { it.isShowing }.firstNotNullOfOrNull(::layer)?.screenshot() }

    private fun layer(c: Component): SkiaLayer? = c as? SkiaLayer ?: (c as? Container)?.components?.firstNotNullOfOrNull(::layer)

    private const val DIR = "error-reports"
    private const val IMAGE_SIDE = 640      // as Android's
    private const val IMAGE_QUALITY = 55
}
