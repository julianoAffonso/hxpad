package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.util.concurrent.TimeUnit

/** HXpad's colours (the site's), light and dark, and the fonts of the system. */
class Theme(
    val dark: Boolean, val background: Color, val surface: Color, val raised: Color, val text: Color, val muted: Color,
    val accent: Color, val onAccent: Color, val line: Color, val good: Color, val warning: Color, val error: Color,
) {
    fun tone(t: Tone): Color = when (t) {
        Tone.PLAIN -> muted
        Tone.GOOD -> good
        Tone.BUSY -> accent
        Tone.WARNING -> warning
        Tone.ERROR -> error
    }

    companion object {
        private fun c(rgb: Int) = Color(rgb)
        val DARK = Theme(true, c(0x100E14), c(0x1B1822), c(0x292532), c(0xEFEAF4), c(0xACA5B8), c(0xD0BCFF), c(0x2E1766), c(0x332E3D), c(0x1FC16B), c(0xFFB829), c(0xFF6B78))
        val LIGHT = Theme(false, c(0xF6F4FA), c(0xFFFFFF), c(0xEAE6F3), c(0x1B1822), c(0x5E576B), c(0x5F3DBE), c(0xFFFFFF), c(0xDCD6E8), c(0x0B7A41), c(0x8A5A00), c(0xB3261E))

        fun of(dark: Boolean) = if (dark) DARK else LIGHT

        /** Whether the system is set to dark, asked of the system's own tool; light when it cannot be told. */
        fun systemIsDark(os: Os, ask: (List<String>) -> String? = ::ask): Boolean = when (os) {
            Os.MAC -> ask(listOf("defaults", "read", "-g", "AppleInterfaceStyle"))?.contains("Dark") == true
            Os.WINDOWS -> ask(listOf("reg", "query", """HKCU\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize""", "/v", "AppsUseLightTheme"))?.trim()?.endsWith("0x0") == true
            Os.LINUX -> ask(listOf("gsettings", "get", "org.gnome.desktop.interface", "color-scheme"))?.contains("dark") == true ||
                ask(listOf("gsettings", "get", "org.gnome.desktop.interface", "gtk-theme"))?.lowercase()?.contains("dark") == true
        }

        private fun ask(command: List<String>): String? = runCatching {
            val p = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(2, TimeUnit.SECONDS)) { p.destroy(); null } else p.inputStream.bufferedReader().readText().takeIf { p.exitValue() == 0 }
        }.getOrNull()

        private val families by lazy { GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet() }
        private fun family(vararg wanted: String, otherwise: String) = wanted.firstOrNull { it in families } ?: otherwise
        /** set by the tests alone: a system with wider letters */
        internal var letters: String? = null
        private val sans by lazy { family("Helvetica Neue", "Segoe UI", "Inter", "Ubuntu", "Noto Sans", "DejaVu Sans", otherwise = Font.SANS_SERIF) }
        private val mono by lazy { family("Menlo", "Consolas", "Ubuntu Mono", "DejaVu Sans Mono", otherwise = Font.MONOSPACED) }

        fun font(size: Int, bold: Boolean = false) = Font(letters ?: sans, if (bold) Font.BOLD else Font.PLAIN, size)
        fun mono(size: Int) = Font(mono, Font.BOLD, size)
    }
}
