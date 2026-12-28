package br.app.hxpad

import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.NoUnit
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** What a person reads when the way through a computer ends: the app's own words, and none of the computer's. */
@RunWith(SystemRunner::class)
class BridgeSaidTest {
    private val bridges = Bridges(testApp())
    private fun said(reason: BridgeException.Reason, message: String) = bridges.said(BridgeException(reason, message), null)!!

    @Test fun `each cause has a sentence of its own, with nothing of what the computer wrote`() {
        val wrote = listOf("no HX Stomp on USB", "HXpad on the computer is at work on the unit: try again when it ends", "Windows has no driver for it",
            "USB access refused: this user may not open the HX Stomp", "Android is asking for the USB access on that device: unlock it, allow it and connect again", "interface 0 is taken: quit HX Edit", "libusb could not open the HX Stomp (error -99)")
        assertEquals(NoUnit.entries.toSet(), wrote.map(NoUnit::of).toSet())
        val read = wrote.map { said(BridgeException.Reason.NO_UNIT, it) }
        assertEquals(read.toString(), wrote.size, read.toSet().size)
        for ((w, r) in wrote.zip(read)) { assertFalse(r, w in r); assertFalse(r, "libusb" in r) }
    }

    @Test fun `no reason is told with the old name`() {
        // an old program on the computer is the one case that names it, for who still has it
        for (reason in BridgeException.Reason.entries - BridgeException.Reason.BRIDGE_OLD) assertFalse("$reason", Regex("\\bbridge\\b", RegexOption.IGNORE_CASE).containsMatchIn(said(reason, "the bridge said something")))
    }

    private val tablet = Bridges.Bridge("Tablet", "192.168.0.9", 4246, br.app.hxpad.core.PairingCode.random().text)
    private val gone = { BridgeException(BridgeException.Reason.UNREACHABLE, "no bridge answered at 192.168.0.9:4246 (No route to host)") }
    private fun opened(): BridgeException = org.junit.Assert.assertThrows(BridgeException::class.java) { bridges.open(tablet, "here") }

    @Test fun `on a Mac the first connection waits for the person's answer to the system`() {
        var tries = 0
        bridges.mac = true
        // refused at once while the question is on the screen, then through
        bridges.link = { _, _, _, _ -> if (++tries < 3) throw gone() else throw BridgeException(BridgeException.Reason.BUSY, "in use") }
        assertEquals(BridgeException.Reason.BUSY, opened().reason); assertEquals(3, tries)
        // never allowed: it ends, and says where it is allowed
        tries = 0; bridges.askedMs = 900; bridges.link = { _, _, _, _ -> tries++; throw gone() }
        val e = opened(); assertEquals(3, tries)
        org.junit.Assert.assertTrue(bridges.said(e, tablet), "Local Network" in bridges.said(e, tablet)!!)
        // let go of meanwhile: it does not go on asking
        tries = 0; bridges.askedMs = 30_000; org.junit.Assert.assertThrows(BridgeException::class.java) { bridges.open(tablet, "here") { tries < 2 } }; assertEquals(2, tries)
        // nobody at the address: the system looked for it, and there is nothing to wait for
        tries = 0; bridges.askedMs = 30_000; bridges.link = { _, _, _, _ -> tries++; Thread.sleep(300); throw gone() }
        opened(); assertEquals(1, tries)
        // and no other system is told of a Mac's settings
        tries = 0; bridges.mac = false; bridges.link = { _, _, _, _ -> tries++; throw gone() }
        val other = opened(); assertEquals(1, tries); assertFalse(bridges.said(other, tablet)!!, "Local Network" in bridges.said(other, tablet)!!)
    }
}
