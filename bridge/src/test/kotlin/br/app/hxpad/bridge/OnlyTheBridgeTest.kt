package br.app.hxpad.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Bridge's program is for people: its command line runs and installs no firmware. What it installs is what a paired app sends and
 * asks for, through core's Installer, which cannot send the bootloader; a firmware run from RAM stays in :desk.
 */
class OnlyTheBridgeTest {
    @Test fun theModuleHoldsNoDangerousCommand() {
        val files = System.getProperty("hxpad.bridge.src").split(File.pathSeparator).flatMap { File(it).walkTopDown() }.filter { it.isFile && it.extension == "kt" }
        assertTrue(files.isNotEmpty())
        val banned = listOf("RamRun.run", "RamRun.load", "RamImage", "InstallCommand", "ramrun", "StockRun", "restore(", "sendIr", "setGlobal", "force = true")
        for (f in files) for (word in banned) assertEquals("${f.name} mentions $word", false, f.readText().contains(word))
    }

    @Test fun theProgramTakesNoCommandButItsOwn() {
        // anything but a bridge option, `code`, --check-libusb, --version or --help is "what is ...?"
        for (word in listOf("install", "ramrun", "ramplan", "firmware", "restore", "irput", "setglobal")) {
            val p = BridgeCommand.parse(listOf(word))
            assertEquals(word, null, p.options)
            assertEquals(2, p.exit)
        }
    }
}
