package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.UsbFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** The state the screen is drawn from: which icon, which menu, which words. */
class ViewStateTest {
    private val en = Texts(false)
    private val pt = Texts(true)
    private val serving = Serving("192.168.1.20", 4246, true, "AAAAA-BBBBB-CCCCC-DDDDD-EEEEE", "hxpad://bridge?a=192.168.1.20:4246&c=x")
    private val ready = ViewState(serving = serving, unit = UnitPresence.PRESENT)
    private val busy = UsbFailure(UnitProblem.BUSY, "interface 0 is taken")

    @Test fun theIconSaysTheState() {
        assertEquals(Mark.READY, markOf(ViewState()))
        assertEquals(Mark.READY, markOf(ready))
        assertEquals(Mark.READY, markOf(ready.presence(UnitPresence.SIMULATED)))
        assertEquals(Mark.CONNECTED, markOf(ready.device("tablet")))
        assertEquals(Mark.CONNECTED, markOf(ready.copy(installing = true, unit = UnitPresence.ABSENT)))
        for (p in listOf(UnitPresence.ABSENT, UnitPresence.NONE, UnitPresence.UNKNOWN)) assertEquals(p.name, Mark.NO_UNIT, markOf(ready.presence(p)))
        assertEquals(Mark.PROBLEM, markOf(ready.presence(UnitPresence.NO_LIBUSB)))
        assertEquals(Mark.PROBLEM, markOf(ready.opened(busy)))
        assertEquals(Mark.PROBLEM, markOf(ready.failed(StartProblem.NoNetwork)))
    }

    @Test fun aFailureToOpenLastsUntilSomethingChanges() {
        val failed = ready.opened(busy)
        assertEquals(UnitProblem.BUSY, failed.failure!!.problem)
        assertEquals(failed, failed.presence(UnitPresence.PRESENT))      // the same unit still there
        assertNull(failed.presence(UnitPresence.ABSENT).failure)         // unplugged
        assertNull(failed.opened(null).failure)
        assertNull(failed.device("tablet").failure)
        assertEquals(UnitProblem.BUSY, failed.device(null).failure!!.problem)
        assertEquals(UnitProblem.OTHER, ready.opened(Exception("odd")).failure!!.problem)
        assertNull(ready.presence(UnitPresence.NONE).opened(Exception("--no-usb")).failure)
    }

    @Test fun aBridgeThatStoppedForgetsItsDeviceAndAddress() {
        val s = ready.device("tablet").failed(StartProblem.PortBusy(4246))
        assertNull(s.serving); assertNull(s.device)
        assertEquals("Port 4246 is in use", statusOf(s, en, Os.MAC).line)
        assertEquals(Tone.ERROR, statusOf(s, en, Os.MAC).tone)
    }

    private fun labels(s: ViewState, t: Texts = en, starts: Boolean = false) = menuOf(s, t, Os.LINUX, starts).map { if (it.separator) "-" else it.text }

    @Test fun theMenuIsTheStateAndWhatCanBeDone() {
        assertEquals(listOf("Ready", "-", "Show code", "Start with the computer", "New code…", "-", "The Bridge became Remote control in HXpad…", "Quit"), labels(ready))
        assertNull(menuOf(ready, en, Os.LINUX, false).first().action)
        assertEquals(listOf("Ready", "Connected: tablet (10.0.0.2)", "Disconnect", "-", "Show code", "Start with the computer", "New code…", "-", "The Bridge became Remote control in HXpad…", "Quit"),
            labels(ready.device("tablet (10.0.0.2)")))
        assertEquals(true, menuOf(ready, en, Os.LINUX, true).first { it.action == Action.START_WITH_COMPUTER }.checked)
        assertEquals(listOf("Pronta", "-", "Mostrar código", "Abrir junto com o computador", "Novo código…", "-", "O Bridge virou o Controle remoto do HXpad…", "Sair"), labels(ready, pt))
    }

    @Test fun aBridgeThatIsNotRunningMakesNoNewCode() {
        assertFalse(menuOf(ready.failed(StartProblem.PortBusy(4246)), en, Os.MAC, false).any { it.action == Action.NEW_CODE })
    }

    @Test fun whileAFirmwareIsInstalledNobodyIsSentAwayAndNoCodeIsMade() {
        val entries = menuOf(ready.device("tablet").copy(installing = true), en, Os.MAC, false)
        assertFalse(entries.any { it.action == Action.DISCONNECT || it.action == Action.NEW_CODE })
        assertEquals("Installing firmware", entries.first().text)
    }

    private val states = listOf(
        ViewState(), ready, ready.presence(UnitPresence.SIMULATED), ready.presence(UnitPresence.ABSENT), ready.presence(UnitPresence.NONE),
        ready.presence(UnitPresence.UNKNOWN), ready.presence(UnitPresence.NO_LIBUSB), ready.device("tablet"), ready.copy(installing = true),
        ready.failed(StartProblem.NoNetwork), ready.failed(StartProblem.PortBusy(5)), ready.failed(StartProblem.NoAddress("10.9.9.9")), ready.failed(StartProblem.Other("x")),
    ) + UnitProblem.entries.map { ready.opened(UsbFailure(it, "detail")) }

    @Test fun everyStateHasWordsInBothLanguagesOnEverySystem() {
        for (s in states) for (os in Os.entries) {
            val a = statusOf(s, en, os)
            val b = statusOf(s, pt, os)
            assertTrue(a.line.isNotBlank() && b.line.isNotBlank())
            assertNotEquals(a.line, b.line)
            if (a.help.isNotEmpty() && a.help !in listOf("x", "detail")) assertNotEquals("${a.line} on $os", a.help, b.help)
        }
    }

    @Test fun everyTextIsInBothLanguages() {
        val same = setOf("getTitle")      // the program's name
        val texts = Texts::class.java.methods.filter { it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == String::class.java && it.name != "getClass" }
        assertTrue(texts.size > 30)
        for (m in texts) {
            val a = m.invoke(en) as String
            val b = m.invoke(pt) as String
            assertTrue(m.name, a.isNotBlank() && b.isNotBlank())
            if (m.name !in same) assertNotEquals(m.name, a, b)
        }
    }

    @Test fun theLanguageIsTheSystems() {
        assertTrue(Texts.system(Locale.forLanguageTag("pt-BR")).portuguese)
        assertTrue(Texts.system(Locale.forLanguageTag("pt-PT")).portuguese)
        assertFalse(Texts.system(Locale.forLanguageTag("es-ES")).portuguese)
        assertFalse(Texts.system(Locale.US).portuguese)
    }

    @Test fun aScreenIsUsedUnlessThereIsNoneOrTheMacIsReachedOverSsh() {
        val none = { _: String -> null as String? }
        assertTrue(Screen.there(Os.LINUX, none) { false })
        assertFalse(Screen.there(Os.LINUX, none) { true })
        assertFalse(Screen.there(Os.MAC, { if (it == "SSH_CONNECTION") "x" else null }) { false })
        // opened as a program from there, it is on the screen
        assertTrue(Screen.there(Os.MAC, { mapOf("SSH_CONNECTION" to "x", "XPC_SERVICE_NAME" to "application.br.app.hxpad.bridge.1.2")[it] }) { false })
        assertFalse(Screen.there(Os.MAC, { mapOf("SSH_CONNECTION" to "x", "XPC_SERVICE_NAME" to "0")[it] }) { false })
        assertFalse(Screen.there(Os.WINDOWS, { if (it == "SSH_CONNECTION") "x" else null }) { false })
        assertTrue(Screen.there(Os.LINUX, { if (it == "SSH_CONNECTION") "x" else null }) { false })     // X forwarded: there is a screen
    }

    @Test fun theSystemsDarkSettingIsRead() {
        assertTrue(Theme.systemIsDark(Os.MAC) { "Dark\n" })
        assertFalse(Theme.systemIsDark(Os.MAC) { null })
        assertTrue(Theme.systemIsDark(Os.WINDOWS) { "    AppsUseLightTheme    REG_DWORD    0x0\r\n\r\n" })
        assertFalse(Theme.systemIsDark(Os.WINDOWS) { "    AppsUseLightTheme    REG_DWORD    0x1\r\n" })
        assertTrue(Theme.systemIsDark(Os.LINUX) { "'prefer-dark'\n" })
        assertFalse(Theme.systemIsDark(Os.LINUX) { "'default'\n" })
    }

    @Test fun aNewerVersionIsOfferedButNeverOverAnInstall() {
        val newer = ready.copy(newer = "0.1.350")
        assertTrue("Update to 0.1.350…" in labels(newer))
        assertEquals(Action.UPDATE, menuOf(newer, en, Os.MAC, false).first { it.text == "Update to 0.1.350…" }.action)
        for (s in listOf(ready, newer.copy(installing = true), newer.copy(updating = true))) assertFalse(labels(s).any { it.startsWith("Update") })
        assertEquals("Installing firmware", statusOf(newer.copy(installing = true, updating = true), en, Os.MAC).line)
        assertEquals("Updating the bridge", statusOf(newer.copy(updating = true), en, Os.MAC).line)
    }
}
