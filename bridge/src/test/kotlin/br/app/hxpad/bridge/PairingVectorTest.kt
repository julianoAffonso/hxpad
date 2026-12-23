package br.app.hxpad.bridge

import br.app.hxpad.core.PairingCode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The proofs for a fixed code and fixed nonces. The ESP32 firmware (esp32-bridge/firmware/main/pairing.c, `pairing_selftest`)
 * checks the same bytes at every start, so the board and the app cannot drift apart without one of the two saying so. The
 * expected values were made with Python's hmac, not with this code.
 */
class PairingVectorTest {
    private val code = PairingCode.parse("0123456789ABCDEFGHJKMNPQR")!!
    private val cn = ByteArray(32) { it.toByte() }
    private val sn = ByteArray(32) { (32 + it).toByte() }
    private val fp = ByteArray(32) { (64 + it).toByte() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun theProofsAreTheOnesTheBoardChecks() {
        assertEquals("8611e1b71d5c41fd474c88090f0c2fc37fa98c1e978b52ccc73fc7176a84eb65", hex(code.proof(true, cn, sn, fp)))
        assertEquals("ea3f2a8705609749eb049b534993e6e8606f5cf714638d13756a34459bc52eee", hex(code.proof(false, cn, sn, fp)))
        assertEquals("d4238bd431ef", code.id)
    }
}
