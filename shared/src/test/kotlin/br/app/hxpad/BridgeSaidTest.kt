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
}
