package br.app.hxpad.bridge

import br.app.hxpad.bridge.gui.BridgeKeeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What keeps a remote control up is for a program on any system: it reaches no screen, no libusb and nothing only a computer has. */
class SharedPartTest {
    @Test fun nothingOfAComputerIsReachedFromTheKeeper() {
        val here = File(BridgeKeeper::class.java.protectionDomain.codeSource.location.toURI())
        val seen = LinkedHashMap<String, String>()      // the class, and what named it
        val left = ArrayDeque(listOf("br/app/hxpad/bridge/gui/BridgeKeeper" to ""))
        val named = Regex("[A-Za-z_$][\\w$]*(?:/[\\w$]+)+")
        // and the rest of the folder the Android app compiles: its screen names these
        left += listOf("Qr", "gui/Texts", "gui/ViewStateKt").map { "br/app/hxpad/bridge/$it" to "" }
        while (left.isNotEmpty()) {
            val (name, by) = left.removeLast()
            if (seen.putIfAbsent(name, by) != null) continue
            val file = File(here, "$name.class").takeIf { it.isFile } ?: continue
            // every name in the class's constants, in signatures too
            named.findAll(file.readBytes().toString(Charsets.ISO_8859_1)).forEach { m -> left += m.value.removePrefix("L").let { if (File(here, "$it.class").isFile) it else m.value } to name }
        }
        for (c in listOf("Qr", "gui/Texts", "gui/ViewStateKt")) assertTrue(c, File(here, "br/app/hxpad/bridge/$c.class").isFile)
        assertTrue("the search goes on into this module", listOf("Running", "Config", "BridgeOptions", "UsbFailure", "Qr", "gui/ViewState", "gui/Texts").all { "br/app/hxpad/bridge/$it" in seen })
        val computers = listOf("java/awt", "javax/swing", "com/sun/jna", "java/lang/ProcessBuilder", "java/lang/ProcessHandle", "br/app/hxpad/bridge/windows", "br/app/hxpad/bridge/BridgeCommand", "br/app/hxpad/bridge/UsbLink")
        assertEquals(emptyList<String>(), seen.filter { (c, _) -> computers.any { it in c } }.map { (c, by) -> "$c, named by $by" })
    }
}
