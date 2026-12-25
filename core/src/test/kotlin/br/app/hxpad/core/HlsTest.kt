package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsTest {
    private val models = HlxFixtures.models
    private val sample = FakeUnit.sample()

    @Suppress("UNCHECKED_CAST")
    private fun data(name: String) = (Json.parse(Hlx.write(sample, name, models)) as Map<String, Any?>)["data"] as Map<String, Any?>

    @Test fun `a setlist written is read back with each preset at its position, the unit's own preset again`() {
        val text = Hls.write("My list", listOf(data("One"), null, data("Three")))
        val got = Hls.open(text)!!
        assertEquals(1, got.setlists)
        assertEquals("My list", got.backup.setlist)
        assertEquals(listOf(0 to "One", 2 to "Three"), got.backup.presets.map { it.slot to it.name })
        val doc = sample.encode()
        val names = listOf("One", "x", "Three")
        for (e in got.backup.presets) assertEquals(HxbRestore.Need.NOTHING, HxbRestore.item(e, { doc }, names, models).need)
    }

    @Test fun `a packed file with a wrong checksum, a cut one and an unknown packing are refused`() {
        val text = Hls.write("L", listOf(data("One")))
        val crc = Regex("\"crc32\":(\\d+)").find(text)!!.groupValues[1]
        assertTrue(runCatching { Hls.open(text.replace("\"crc32\":$crc", "\"crc32\":${crc.toLong() xor 1}")) }.exceptionOrNull() is Hls.Refused)
        assertTrue(runCatching { Hls.open(text.replace("\"encoded_data\":\"", "\"encoded_data\":\"eNo=")) }.exceptionOrNull() is Hls.Refused)
        assertTrue(runCatching { Hls.open(text.replace("\"zlib\"", "\"lzma\"")) }.exceptionOrNull() is Hls.Refused)
    }

    @Test fun `a bundle gives the presets of its setlists, and says how many there are`() {
        val one = mapOf("meta" to mapOf("name" to "A"), "presets" to listOf(data("In A")))
        val two = mapOf("meta" to mapOf("name" to "B"), "presets" to listOf(mapOf<String, Any?>(), data("In B")))
        val got = Hls.open(Json.write(mapOf("version" to 1, "schema" to "L6PresetBundle", "data" to mapOf("setlists" to listOf(one, two)))))!!
        assertEquals(2, got.setlists)
        assertEquals(listOf(0 to "In A", 1 to "In B"), got.backup.presets.map { it.slot to it.name })
    }

    @Test fun `a bundle written holds the one setlist, each preset at its position`() {
        val text = Hls.write("My list", listOf(data("One"), null, data("Three")), bundle = true)
        assertTrue("\"L6PresetBundle\"" in text && Regex("\"version\":\\s*1\\b").containsMatchIn(text))
        val got = Hls.open(text)!!
        assertEquals(1, got.setlists)
        assertEquals("My list", got.backup.setlist)
        assertEquals(listOf(0 to "One", 2 to "Three"), got.backup.presets.map { it.slot to it.name })
    }

    @Test fun `a preset file is not a setlist`() {
        assertNull(Hls.open(Hlx.write(sample, "P", models)))
        assertNull(Hls.open("not JSON"))
    }

    @Test fun `what would not come back the same is told, Snapshot Bypass too`() {
        val apart = sample.withSnapshotFollows(sample.blocks.first().cell, false)
        val file = Hlx.read(Hlx.write(sample, "P", models))
        assertTrue(HxbRestore.differences(apart, file, models).isNotEmpty())
    }
}
