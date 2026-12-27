package br.app.hxpad.bridge

import br.app.hxpad.bridge.gui.prepare
import br.app.hxpad.bridge.windows.Prepare
import br.app.hxpad.bridge.windows.Prepare.Node
import br.app.hxpad.bridge.windows.Prepare.Outcome
import br.app.hxpad.bridge.windows.SetupApi
import br.app.hxpad.bridge.windows.WindowsCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files

/** What is decided about a Windows PC, with no Windows: the devices are made up, and nothing native is called. */
class WindowsTest {
    private val zero = listOf("USB\\VID_0E41&PID_4246&REV_0100&MI_00", "USB\\VID_0E41&PID_4246&MI_00")
    private val bare = Node(zero)
    private val line6 = Node(zero, "WinUSB", "oem12.inf", listOf("{FD7BDAAB-7D76-B4C8-B9BE-209C747294D0}"))
    private val ours = Node(zero, "WINUSB", "winusb.inf", listOf(Prepare.GUID.lowercase()))
    private val others = listOf(
        Node(listOf("USB\\VID_0E41&PID_4246&MI_01")), Node(listOf("USB\\VID_0E41&PID_4246&REV_0100", "USB\\VID_0E41&PID_4246")),
        Node(listOf("USB\\VID_0E41&PID_4253&MI_00")), Node(listOf("USB\\VID_1234&PID_4246&MI_00")),
    )

    private class Fake(var nodes: List<Node>, val failAt: String = "") : Prepare.Devices {
        val done = ArrayList<String>()
        private fun step(s: String) { if (s == failAt) throw java.io.IOException(s); done += s }
        override fun present() = nodes
        override fun bind(node: Node): Boolean { step("bind"); return false }
        override fun mark(node: Node, guids: List<String>) { assertEquals(listOf(Prepare.GUID), guids); step("mark") }
        override fun restart(node: Node) = step("restart")
        override fun remove(node: Node): Boolean { step("remove"); return false }
    }

    @Test fun onlyInterfaceZeroWithNoDriverIsPrepared() {
        assertTrue(Prepare.needs(bare))
        for (n in others + line6 + ours + Node(zero, "usbccgp") + Node(zero, inf = "oem3.inf")) assertFalse("$n", Prepare.needs(n))
        assertEquals(Prepare.State.NEEDED, Prepare.state(others + bare))
        assertEquals(Prepare.State.HAS_DRIVER, Prepare.state(others + line6))
        assertEquals(Prepare.State.ABSENT, Prepare.state(others))
        val w = Fake(others + bare)
        assertEquals(Outcome.DONE, Prepare.prepare(w))
        assertEquals(listOf("bind", "mark", "restart"), w.done)
        for (there in listOf(others, others + line6, listOf(ours))) Fake(there).let { assertEquals(Outcome.NOTHING, Prepare.prepare(it)); assertTrue(it.done.isEmpty()) }
    }

    @Test fun whatFailsHalfWayIsTakenBack() {
        assertEquals(Outcome.FAILED, Prepare.prepare(Fake(listOf(bare), "bind")))
        Fake(listOf(bare), "mark").let { assertEquals(Outcome.FAILED, Prepare.prepare(it)); assertEquals(listOf("bind", "remove"), it.done) }
        Fake(listOf(bare), "restart").let { assertEquals("unplugging does the same", Outcome.DONE, Prepare.prepare(it)) }
    }

    @Test fun undoRemovesOnlyWhatCarriesOurMark() {
        Fake(others + ours).let { assertEquals(Outcome.DONE, Prepare.undo(it)); assertEquals(listOf("remove"), it.done) }
        // Line 6's package took over: its INF, though our mark may still be in the device's key
        for (n in listOf(line6, line6.copy(guids = line6.guids + Prepare.GUID), bare, ours.copy(guids = emptyList()), ours.copy(service = "usbccgp")))
            Fake(others + n).let { assertEquals("$n", Outcome.NOTHING, Prepare.undo(it)); assertTrue(it.done.isEmpty()) }
    }

    @Test fun theNoteSaysWhatWasDoneAndGoesWithTheUndo() {
        val dir = Files.createTempDirectory("hx note").toFile()
        try {
            val note = File(dir, "windows-driver-note.txt")
            assertEquals(Outcome.REFUSED, Prepare.ask(false, dir, "x.exe") { _, _ -> null })
            assertEquals(Outcome.FAILED, Prepare.ask(false, dir, "x.exe") { _, _ -> Outcome.FAILED.code })
            assertFalse(note.exists())
            val asked = ArrayList<String>()
            assertEquals(Outcome.DONE, Prepare.ask(false, dir, "x.exe") { e, a -> asked += "$e $a"; 0 })
            assertEquals(listOf("x.exe --prepare-windows-elevated"), asked)
            assertTrue("--undo-windows" in note.readText() && Prepare.GUID in note.readText())
            assertEquals(Outcome.NOTHING, Prepare.ask(true, dir, "x.exe") { _, _ -> Outcome.NOTHING.code })
            assertTrue(note.exists())
            assertEquals(Outcome.DONE, Prepare.ask(true, dir, "x.exe") { _, _ -> 0 })
            assertFalse(note.exists())
            assertEquals("not from a package", Outcome.FAILED, Prepare.ask(false, dir, null) { _, _ -> 0 })
            assertEquals(Outcome.FAILED, Outcome.of(99))
        } finally { dir.deleteRecursively() }
    }

    @Test fun theTerminalSaysWhatItWillDoBeforeAsking() {
        fun run(undo: Boolean, state: Prepare.State, answer: String): Pair<String, Boolean> {
            val out = ByteArrayOutputStream(); var worked = false
            Prepare.command(undo, File("x"), PrintStream(out, true, "UTF-8"), { answer }, Os.WINDOWS, { state }) { worked = true; Outcome.DONE }
            return out.toString("UTF-8") to worked
        }
        val (said, worked) = run(false, Prepare.State.NEEDED, "n")
        assertFalse(worked)
        assertTrue(said.indexOf("WinUSB") in 0 until said.indexOf("Go on?"))
        assertTrue(run(false, Prepare.State.NEEDED, "y").second)
        assertFalse(run(false, Prepare.State.HAS_DRIVER, "y").second)
        assertFalse(run(false, Prepare.State.ABSENT, "y").second)
        assertTrue(run(true, Prepare.State.ABSENT, "y").second)
        assertEquals(2, Prepare.command(false, File("x"), PrintStream(ByteArrayOutputStream()), { "y" }, Os.LINUX))
    }

    /** the sizes and places Windows' headers give these structures on 64 bits, counted again here */
    @Test fun theStructuresAreAsLongAsWindowsSaysTheyAre() {
        fun up(n: Int) = (n + 7) / 8 * 8
        assertEquals(4 + 16 + 4 + 8, SetupApi.Layout.DEVINFO)
        assertEquals(up(up(3 * 4) + 5 * 8 + 4 + 260 * 2), SetupApi.Layout.INSTALL_PARAMS)
        assertEquals(up(3 * 4) + 5 * 8 + 4, SetupApi.Layout.DRIVER_PATH)
        assertEquals(4 + 4 + 8 + 3 * 256 * 2 + 8 + 8, SetupApi.Layout.DRVINFO)
        assertEquals(up(4 + 8 + 4 + 4) + 8 + 256 * 2 + 260 * 2 + 256 * 2, SetupApi.Layout.DETAIL_HARDWARE_ID)
        assertEquals(up(SetupApi.Layout.DETAIL_HARDWARE_ID + 2), SetupApi.Layout.DETAIL)
        assertEquals(listOf<Byte>(65, 0, 0, 0), SetupApi.wide("A").getByteArray(0, 4).toList())
        assertEquals(listOf<Byte>(0, 0), SetupApi.wide("").getByteArray(0, 2).toList())
    }

    // --- the check a person pastes ---

    private val output = """
        HX|MI_00|WinUSB|Microsoft|10.0.19041.1|OK|0
        HX|device|usbccgp|Microsoft|10.0.19041.1|OK|
        HX|MI_01|L6TARGET|Line 6|1.82|OK|0
        HX|MI_02|C:\Users\maria|Maria's PC 0004123|x.y|Fine|a
        HX|USB\VID_0E41&PID_4246\0004123|usbccgp|Microsoft|1|OK|0
        something else S-1-5-21 maria
        HX-END
    """.trimIndent()

    @Test fun nothingOfThePersonsGetsIntoTheReport() {
        val parts = WindowsCheck.parse(output)!!
        assertEquals(listOf("device", "MI_00", "MI_01", "MI_02"), parts.map { it.part })
        assertEquals(WindowsCheck.Part("MI_02", "?", "?", "?", "?", "?"), parts.last())
        val report = WindowsCheck.report(WindowsCheck.Facts("Windows 11 10.0, amd64", "1.0.30", true, parts, null, true, emptyList())).joinToString("\n")
        for (word in listOf("maria", "Maria", "0004123", "Users", "S-1-5")) assertFalse(word, word in report)
        assertTrue("MI_00: WinUSB, Microsoft" in report)
        assertNull("a script that did not end tells nothing", WindowsCheck.parse("HX|MI_00|WinUSB|Microsoft|1|OK|0"))
        // the script itself asks for no instance id in what it prints, and has nothing a command line would break
        assertFalse('"' in WindowsCheck.SCRIPT)
        assertTrue("-f \$p, " in WindowsCheck.SCRIPT)
    }

    @Test fun theReportSaysWhatToDo() {
        fun advice(parts: List<WindowsCheck.Part>?, problem: UnitProblem?, present: Boolean = true) =
            WindowsCheck.advice(WindowsCheck.Facts("w", "1.0.30", present, parts, problem, present, emptyList()))
        val bare = listOf(WindowsCheck.Part("MI_00", "-", "-", "-", "Error", "28"))
        assertTrue("--prepare-windows" in advice(bare, UnitProblem.DRIVER))
        assertTrue("quit HX Edit" in advice(null, UnitProblem.BUSY))
        assertTrue("can open" in advice(bare, null))
        assertTrue("data cable" in advice(emptyList(), null, present = false))
        assertTrue("left as it is" in advice(listOf(WindowsCheck.Part("MI_00", "libusbK", "libusb", "3", "OK", "0")), UnitProblem.OTHER))
    }
}

/** Where the Bridge's own window, menu and command line lead there. */
class WindowsWiringTest {
    @Test fun theMenuOffersItOnlyWhenTheInterfaceHasNoDriver() {
        val t = br.app.hxpad.bridge.gui.Texts(false)
        fun menu(s: br.app.hxpad.bridge.gui.ViewState) = br.app.hxpad.bridge.gui.menuOf(s, t, Os.WINDOWS, false).map { it.action }
        val without = br.app.hxpad.bridge.gui.ViewState()
        val with = br.app.hxpad.bridge.gui.ViewState(prepare = true)
        assertFalse(br.app.hxpad.bridge.gui.Action.PREPARE in menu(without))
        assertTrue(br.app.hxpad.bridge.gui.Action.PREPARE in menu(with))
        assertEquals(br.app.hxpad.bridge.gui.Mark.PROBLEM, br.app.hxpad.bridge.gui.markOf(with))
        assertTrue("Prepare Windows" in br.app.hxpad.bridge.gui.statusOf(with, t, Os.WINDOWS).help)
    }

    @Test fun theCommandLineKnowsTheThreeWords() {
        for (word in listOf("--windows-check", "--prepare-windows", "--undo-windows")) assertEquals(word, BridgeCommand.parse(listOf(word)).windows)
        assertNull(BridgeCommand.parse(listOf("--port", "5000")).windows)
    }
}
