package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** "Start with the computer", in a temporary folder: nothing of the computer's own is written, and no system command runs. */
class AutostartTest {
    private val home = Files.createTempDirectory("hxpad-autostart").toFile()
    private val none = { _: String -> null as String? }

    @After fun clean() { home.deleteRecursively() }

    private fun autostart(os: Os, command: List<String>, env: (String) -> String? = none, run: (List<String>) -> Boolean = { error("no command here") }) =
        Autostart(os, home, command, env, run)

    @Test fun aMacGetsALaunchAgent() {
        val a = autostart(Os.MAC, listOf("/Users/x/Applications/HXpad Bridge.app/Contents/MacOS/HXpad Bridge", "--name", "a&b <c>"))
        assertEquals(File(home, "Library/LaunchAgents/br.app.hxpad.bridge.plist"), a.file)
        assertFalse(a.enabled())
        assertTrue(a.set(true))
        assertTrue(a.enabled())
        val text = a.file!!.readText()
        assertTrue(text.contains("<key>Label</key>\n  <string>br.app.hxpad.bridge</string>"))
        assertTrue(text.contains("    <string>/Users/x/Applications/HXpad Bridge.app/Contents/MacOS/HXpad Bridge</string>\n    <string>--name</string>\n    <string>a&amp;b &lt;c&gt;</string>"))
        assertTrue(text.contains("<key>RunAtLoad</key>\n  <true/>"))
        assertTrue(a.set(false))
        assertFalse(a.enabled())
        assertTrue(a.set(false))
    }

    @Test fun aMacsTemporaryCopyIsRecognised() {
        assertTrue(autostart(Os.MAC, listOf("/private/var/folders/x/AppTranslocation/y/d/HXpad Bridge.app/Contents/MacOS/HXpad Bridge")).translocated())
        assertFalse(autostart(Os.MAC, listOf("/Applications/HXpad Bridge.app/Contents/MacOS/HXpad Bridge")).translocated())
    }

    @Test fun linuxGetsADesktopEntry() {
        val a = autostart(Os.LINUX, listOf("/opt/hxpad-bridge/bin/hxpad-bridge", "--name", "my stage", "--config", "/h/a \"b\" \$c 100%"))
        assertEquals(File(home, ".config/autostart/hxpad-bridge.desktop"), a.file)
        assertTrue(a.set(true))
        assertEquals("[Desktop Entry]\nType=Application\nName=HXpad Bridge\n" +
            "Exec=/opt/hxpad-bridge/bin/hxpad-bridge --name \"my stage\" --config \"/h/a \\\\\"b\\\\\" \\\\\$c 100%%\"\n" +
            "Terminal=false\nX-GNOME-Autostart-enabled=true\n", a.file!!.readText())
        assertEquals(File("/x/autostart/hxpad-bridge.desktop"), autostart(Os.LINUX, listOf("a"), { "/x" }).file)
    }

    @Test fun windowsGetsAValueUnderTheUsersRunKey() {
        val ran = ArrayList<List<String>>()
        var imported = ""
        val a = autostart(Os.WINDOWS, listOf("""C:\Program Files\hxpad-bridge\hxpad-bridge.exe""", "--name", "stage")) { c ->
            ran += c
            if (c[1] == "import") imported = File(c[2]).readBytes().also { assertEquals(listOf(0xFF.toByte(), 0xFE.toByte()), it.take(2)) }.let { String(it, 2, it.size - 2, Charsets.UTF_16LE) }
            true
        }
        assertNull(a.file)
        assertTrue(a.set(true))
        assertEquals("Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run]\r\n" +
            "\"HXpad Bridge\"=\"\\\"C:\\\\Program Files\\\\hxpad-bridge\\\\hxpad-bridge.exe\\\" \\\"--name\\\" \\\"stage\\\"\"\r\n", imported)
        assertTrue(a.set(false))
        assertEquals(listOf("reg", "delete", """HKCU\Software\Microsoft\Windows\CurrentVersion\Run""", "/v", "HXpad Bridge", "/f"), ran.last())
    }

    @Test fun whatIsStartedIsThisProgramWithItsOptions() {
        val packaged = { k: String -> if (k == "jpackage.app-path") "/opt/b/bin/hxpad-bridge" else null }
        assertEquals(listOf("/opt/b/bin/hxpad-bridge", "--port", "5000", "--in-bar"), Autostart.command(listOf("--in-bar", "--port", "5000", "--new-code"), packaged, Os.LINUX))
        assertEquals(File("here").absolutePath, Autostart.command(listOf("--config", "here"), packaged, Os.LINUX)[2])
        val plain = mapOf("java.home" to "/j", "java.class.path" to "a.jar:b.jar")
        assertEquals(listOf(File("/j", "bin/java").path, "--enable-native-access=ALL-UNNAMED", "-cp", "a.jar:b.jar", "br.app.hxpad.bridge.MainKt", "--in-bar"),
            Autostart.command(emptyList(), plain::get, Os.LINUX))
    }
}
