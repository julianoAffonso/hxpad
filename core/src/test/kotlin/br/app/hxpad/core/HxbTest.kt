package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

/** A backup of HX Edit put together here, laid out as a real one is (no one's presets): the mark, the sections, the index at the end. */
class HxbTest {
    private fun deflate(bytes: ByteArray): ByteArray {
        val d = Deflater(Deflater.BEST_COMPRESSION)
        d.setInput(bytes); d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    /** `sections`: a name of four letters, its bytes, and whether they go deflated. */
    private fun hxb(sections: List<Triple<String, ByteArray, Boolean>>): ByteArray {
        val body = ByteArrayOutputStream()
        val rows = ByteBuffer.allocate(36 * sections.size).order(ByteOrder.LITTLE_ENDIAN)
        for ((tag, bytes, deflated) in sections) {
            val stored = if (deflated) deflate(bytes) else bytes
            rows.put(tag.reversed().toByteArray(Charsets.ISO_8859_1)).putLong(24L + body.size()).putLong(stored.size.toLong()).putInt(if (deflated) 1 else 0).putLong(bytes.size.toLong()).putInt(0)
            body.write(stored)
        }
        val head = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).put("AF6L".toByteArray()).putInt(1).putLong(24L + body.size()).putLong(sections.size.toLong())
        return head.array() + body.toByteArray() + rows.array()
    }

    private val info = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putInt(2162694).putInt(0x03800000).putLong(0).putInt(1700000000).putInt(0).array()

    private fun preset(name: String, drive: Double) = """{"meta": {"name": "$name", "build_sha": "v3.80"}, "device": 2162694, "device_version": 58720256, "tone": {
        "dsp0": {"block0": {"@model": "HD2_DistHorizonDrive", "@path": 0, "@position": 3, "@enabled": true, "@stereo": false, "@type": 0, "Drive": $drive, "Level": 0.6},
                 "inputA": {"@model": "HelixStomp_AppDSPFlowInput", "@input": 1, "noiseGate": false, "threshold": -48, "decay": 0.5},
                 "outputA": {"@model": "HelixStomp_AppDSPFlowOutputMain", "@output": 1, "pan": 0.5, "gain": 0}},
        "dsp1": {}, "snapshot0": {"@name": "SNAPSHOT 1", "@valid": true, "@ledcolor": 0, "@tempo": 120, "blocks": {"dsp0": {"block0": true}}},
        "global": {"@model": "@global_params", "@current_snapshot": 0, "@tempo": 92, "@topology0": "A"}}}"""

    private val setlist = """{"data": {"meta": {"name": "HX Stomp"}, "presets": [${preset("Limpo", 0.25)}, {}, ${preset("Solo é aqui", 0.75)}]},
        "meta": {"name": "HX Stomp", "application": "HX Edit"}, "schema": "L6Setlist", "version": 2}"""

    private fun whole(list: String = setlist) = hxb(listOf(Triple("HXDI", info, false), Triple("GLOB", """{"EQ": {"Bypass": true}, "System": {"TempoSelect": 2}}""".toByteArray(), true),
        Triple("UMDS", """{"version": 1, "data": {"umds": []}, "schema": "L6UMDArchive"}""".toByteArray(), true), Triple("SLNM", "PRESETS\u0000".toByteArray(), false),
        Triple("SL00", list.toByteArray(Charsets.UTF_8), true)))

    @Test fun `the Global Settings of an HX Stomp's backup are the unit's own by number and type, and nothing else is taken`() {
        fun of(device: ByteArray, glob: String) = Hxb.open(hxb(listOf(Triple("HXDI", device, false), Triple("GLOB", glob.toByteArray(), true), Triple("SL00", setlist.toByteArray(Charsets.UTF_8), true)))).settings
        val glob = """{"EQ": {"LowGain": 3}, "Tuner": {"RefFreq": 442}, "DSP": {"MasterVolState": 0.66, "UsbIn12Trim": -6, "HeadphoneMonitor": 1},
            "System": {"TempoSelect": 2, "TempoGlobal": 98.5, "MIDIThru": true, "LastActivePreset": 121, "GuitarPad": 1, "MIDIBaseChannel": 4.5}}"""
        assertEquals(mapOf<Int, Mp>(10 to Mp.Bool(true), 14 to Mp.Int(2), 15 to Mp.F32(98.5f), 153 to Mp.F32(-6f), 158 to Mp.Int(1)), of(info, glob))
        assertEquals("another device's are not this one's", emptyMap<Int, Mp>(), of(info.copyOf().also { it[0] = 7 }, glob))
    }

    @Test fun `the index names the sections, where each is and whether it is deflated`() {
        val file = whole()
        assertTrue(Hxb.isOne(file))
        val s = Hxb.sections(file)
        assertEquals(listOf("HXDI", "GLOB", "UMDS", "SLNM", "SL00"), s.map { it.tag })
        assertEquals(listOf(false, true, true, false, true), s.map { it.deflated })
        assertEquals(Hxb.Section("HXDI", 24, 24, false, 24), s[0])
        assertEquals(48L, s[1].offset)
        assertEquals("PRESETS\u0000", String(Hxb.bytes(file, s[3])))
        assertEquals(true, (Json.parse(String(Hxb.bytes(file, s[1]))) as Map<*, *>).containsKey("EQ"))
    }

    @Test fun `the presets are listed by position and name, an empty position left out, and each reads as a preset file does`() {
        val b = Hxb.open(whole())
        assertEquals(listOf<Any>(2162694L, 0x03800000L, 1700000000L, "PRESETS"), listOf(b.device, b.firmware, b.made, b.setlist))
        assertEquals(listOf(0 to "Limpo", 2 to "Solo é aqui"), b.presets.map { it.slot to it.name })
        val p = Hlx.of(b.presets[1].data)
        assertEquals("Solo é aqui", p.name)
        assertEquals(listOf(Hlx.Block(0, 3, "HD2_DistHorizonDrive", false, true, mapOf("Drive" to 0.75, "Level" to 0.6))), p.blocks)
        assertEquals(92.0, p.tempo)
        // the same preset as a file of its own
        assertEquals(p, Hlx.read("""{"version": 6, "schema": "L6Preset", "data": ${preset("Solo é aqui", 0.75)}}"""))
        // and it goes into a unit the way a file does
        assertEquals(emptyList<Hlx.Left>(), Hlx.plan(p, HlxFixtures.models).left)
    }

    @Test fun `what is not a backup, or is one cut short or damaged, is refused with the reason`() {
        val file = whole()
        assertFalse(Hxb.isOne("PK\u0003\u0004".toByteArray()))
        assertFalse(Hxb.isOne(ByteArray(2)))
        fun refused(bytes: ByteArray) = assertThrows(Hxb.Refused::class.java) { Hxb.open(bytes) }.message!!
        assertTrue(refused("{\"data\": {}}".toByteArray()), "not a backup" in refused("{\"data\": {}}".toByteArray()))
        // a download that stopped: the index is not where the head says
        assertTrue("index" in refused(file.copyOf(file.size - 40)))
        assertTrue("index" in refused(file.copyOf(30)))
        // a section said to lie past the end of the file
        val far = file.clone().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(it.size - 36 + 4, it.size.toLong()) }
        assertTrue(refused(far), "SL00" in refused(far))
        // deflated bytes that are not: the presets' own section, overwritten
        val at = Hxb.sections(file).last()
        val broken = file.clone().also { for (i in 0 until 16) it[at.offset.toInt() + i] = 0x55 }
        assertTrue(refused(broken), "SL00" in refused(broken))
        // a section that inflates to less than the index says
        val short = file.clone().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(it.size - 36 + 24, at.inflated + 100) }
        assertTrue(refused(short), "cut short" in refused(short))
        // no setlist in it, or a setlist that is not one
        assertTrue("no presets" in refused(hxb(listOf(Triple("HXDI", info, false), Triple("GLOB", "{}".toByteArray(), true)))))
        assertTrue("holds no presets" in refused(whole("""{"data": {"meta": {}}}""")))
        assertTrue("damaged" in refused(whole("""{"data": {"presets": [""")))
    }

    /** A backup HX Edit made of someone's unit is theirs and stays outside the repository: read where there is one, skipped otherwise. */
    @Test fun `a real backup of HX Edit opens, and every preset in it reads as a preset file`() {
        val real = java.io.File(System.getProperty("hxpad.presets") ?: "").listFiles { f -> f.extension == "hxb" }?.firstOrNull()
        org.junit.Assume.assumeTrue("no .hxb at hxpad.presets", real != null)
        val file = real!!.readBytes()
        val sections = Hxb.sections(file)
        // the sections lie one after the other from the head to the index, with nothing between them
        assertEquals(24L, sections.minOf { it.offset })
        assertEquals(sections.sortedBy { it.offset }.zipWithNext().map { (a, _) -> a.offset + a.size }, sections.sortedBy { it.offset }.drop(1).map { it.offset })
        assertEquals(file.size.toLong(), sections.maxOf { it.offset + it.size } + 36 * sections.size)
        for (s in sections) assertEquals(s.tag, s.inflated, Hxb.bytes(file, s).size.toLong())
        val b = Hxb.open(file)
        assertTrue(b.presets.isNotEmpty())
        for (p in b.presets) assertEquals(p.name.take(16), Hlx.of(p.data).name)
    }

    @Test fun `a backup with nothing in its positions opens with no preset to pick`() {
        assertEquals(emptyList<Hxb.Entry>(), Hxb.open(whole("""{"data": {"presets": [{}, {}]}, "schema": "L6Setlist"}""")).presets)
    }
}
