package br.app.hxpad.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrTest {
    @Test fun aBridgeLinkFitsAndIsDrawnAsASquare() {
        val link = "hxpad://bridge?a=192.168.100.200:4246&c=ABCDE-FGHJK-MNPQR-STVWX-YZ012"
        val q = Qr.encode(link)
        assertNotNull(q)
        assertEquals(q!!.size, q[0].size)
        // the three finder patterns' corners are dark
        assertTrue(q[0][0] && q[0][q.size - 1] && q[q.size - 1][0])
        assertTrue(Qr.terminal(q).isNotEmpty())
    }

    @Test fun aTextTooLongIsLeftOut() {
        assertNull(Qr.encode("x".repeat(200)))
    }
}
