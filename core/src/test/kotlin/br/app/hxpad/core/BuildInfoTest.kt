package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildInfoTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** The bytes HXtra's tools/features/build_info.py reply() packs for three features, two NAM slots and two settings. */
    private val reply = hex(
        "8400010193ab6275696c645f696e666f00ae656469746f725f65787472617300ab7265616c5f636f7374730002020382" +
            "b17365746c697374732e656e61626c656400ce00000001ab766f6c756d652e6f666600ce00000002",
    )

    @Test fun readsWhatTheFirmwarePacks() {
        val info = BuildInfo.parse(Mp.decode(reply))!!
        assertEquals(1, info.version)
        assertEquals(listOf("build_info", "editor_extras", "real_costs"), info.features)
        assertEquals(2, info.namSlots)
        assertEquals(mapOf("setlists.enabled" to 1L, "volume.off" to 2L), info.settings)
        assertTrue(info.has("real_costs"))
    }

    @Test fun anotherAnswerIsNoBuildInfo() {
        assertNull(BuildInfo.parse(null))
        assertNull(BuildInfo.parse(Mp.Int(0)))
        assertNull(BuildInfo.parse(Mp.map(5L to Mp.Int(1))))
    }
}
