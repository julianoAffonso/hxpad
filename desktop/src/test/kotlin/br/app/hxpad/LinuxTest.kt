package br.app.hxpad

import br.app.hxpad.platform.Linux
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxTest {
    @get:Rule val folder = TemporaryFolder()
    /** Windows writes a path its own way, and these are never asked for there */
    private fun pathsAsLinux() = assumeFalse(System.getProperty("os.name").startsWith("Windows"))

    @Test fun `a link reaches a copy only by the menu entry that starts it and declares the scheme`() {
        val mine = File(folder.root, "mine.desktop"); val all = File(folder.root, "all.desktop")
        val launcher = "/opt/hxpad/bin/HXpad"
        fun takes() = Linux.takesLinks(launcher, listOf(mine, all))
        assertFalse(takes())
        all.writeText("[Desktop Entry]\nTryExec=$launcher\nMimeType=x-scheme-handler/hxpad;\n")
        assertTrue(takes())
        assertFalse("a build that is no package", Linux.takesLinks(null, listOf(all)))
        mine.writeText("[Desktop Entry]\nTryExec=/home/a/hxpad/bin/HXpad\nMimeType=x-scheme-handler/hxpad;\n")
        assertFalse("the user's own entry is the one the system takes, and it starts another copy", takes())
        mine.writeText("[Desktop Entry]\nTryExec=$launcher\n")
        assertFalse(takes())
    }

    @Test fun `the user's menu entries are under XDG_DATA_HOME, and under the home where that is not a whole path`() {
        pathsAsLinux()
        fun first(data: String?) = Linux.entries({ data }, "/home/a").first().path
        assertEquals("/d/applications/hxpad.desktop", first("/d"))
        assertEquals("/home/a/.local/share/applications/hxpad.desktop", first(null))
        assertEquals("/home/a/.local/share/applications/hxpad.desktop", first("relative"))
    }

    @Test fun `a refused unit says what to do, with a command that takes any folder's name`() {
        pathsAsLinux()
        assertFalse("sudo" in Linux.refused(false, installed = true, rule = null))
        val command = Linux.refused(false, installed = false, rule = File("/home/a/it's \$here/60-hxpad-bridge.rules")).lines().last()
        assertTrue(command, command.startsWith("sudo cp '/home/a/it'\\''s \$here/60-hxpad-bridge.rules' /etc/udev/rules.d/ && "))
        assertTrue(Linux.refused(true, installed = false, rule = null).lines().first().startsWith("O seu usuário"))
    }

    @Test fun `the rule is found beside the program's folder`() {
        val launcher = File(folder.root, "hxpad/bin/HXpad").apply { parentFile.mkdirs(); writeText("") }
        assertNull(Linux.ruleBeside(launcher.path))
        File(folder.root, "60-hxpad-bridge.rules").writeText("")
        assertNotNull(Linux.ruleBeside(launcher.path))
        assertNull(Linux.ruleBeside(null))
    }

    @Test fun `with no libusb the cable says so`() {
        val cable = ComputerCable(load = { throw UnsatisfiedLinkError("none") }, linux = true)
        assertNull(cable.find())
        assertTrue("libusb" in cable.trouble!!)
        assertNull("a Mac says nothing new", ComputerCable(load = { throw UnsatisfiedLinkError("none") }, linux = false).trouble)
    }
}
