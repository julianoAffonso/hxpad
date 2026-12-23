package br.app.hxpad.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Bridge's program is for people: nothing in it runs a firmware, installs one or writes to the unit's flash. Those stay in :desk. */
class OnlyTheBridgeTest {
    @Test fun theModuleHoldsNoDangerousCommand() {
        val files = File(System.getProperty("hxpad.bridge.src")).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(files.isNotEmpty())
        val banned = listOf("RamRun", "RamImage", "Installer", "InstallCommand", "ramrun", "dfu", "StockRun", "restore(", "sendIr", "setGlobal")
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
