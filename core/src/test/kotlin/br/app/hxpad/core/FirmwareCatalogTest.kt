package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The catalog read out of a firmware file, on made-up ones: no firmware is needed (FirmwareCatalogRealFilesTest takes real ones). */
class FirmwareCatalogTest {
    private fun param(key: String, type: Long, lo: Int = 0, hi: Int = 0, default: Int = 0, meta: Map<String, Any> = emptyMap(), slot: Long = 0) =
        FirmwareCatalog.Param(key, type, slot, lo, hi, default, meta)

    private fun f(v: Float) = v.toRawBits()

    @Test fun movwIsDecoded() {
        // movw r0, #0; movw r3, #0x337; movw r12, #0xffff
        assertEquals(0, FirmwareCatalog.movw(0x0000F240L))
        assertEquals(0x337, FirmwareCatalog.movw(0x3337F240L))
        assertEquals(0xFFFF, FirmwareCatalog.movw(0x7CFFF64FL))
        assertEquals(0x800, FirmwareCatalog.movw(0x0000F640L))     // the i bit alone
        assertThrows(CatalogException::class.java) { FirmwareCatalog.movw(0x0000F2C0L) }   // movt
        assertThrows(CatalogException::class.java) { FirmwareCatalog.movw(0x8000F240L) }
    }

    @Test fun aKnobsName() {
        fun name(key: String, display: String = "", short: String = "") =
            FirmwareCatalog.knobName(key, mapOf("displayName" to display, "displayNameShort" to short))
        assertEquals("Low Freq", name("LowFreq", "Low Freq", "LoFreq"))
        assertEquals("Grit", name("Grit"))
        assertEquals("Octave -1", name("Octave-1", short = "Octave -1"))
        assertEquals("Position", name("Position", short = "Psition"))
        assertEquals("SlowSpeed", name("SlowSpeed", short = "Slow"))
        assertEquals("BBD Size", name("BBD Size", short = "BBDSize"))
        assertEquals("Grit", FirmwareCatalog.knobName("Grit", emptyMap()))
    }

    @Test fun aChoicesValuesHaveNames() {
        val fuzz = FirmwareCatalog.knob(param("FuzzType", 2, 0, 1, meta = mapOf("displayType" to "List", "0" to "Fuzz 1", "1" to "Fuzz 2", "displayNameShort" to "FzType")))
        assertEquals(mapOf("0" to "Fuzz 1", "1" to "Fuzz 2"), fuzz["labels"])
        val eq = mapOf<String, Any>("0" to "Off", "1" to "1/4\"", "2" to "Send", "3" to "Both", "1_short" to "x", "-" to "y", "4" to 9L)
        assertEquals(mapOf("1" to "1/4\"", "2" to "Send", "3" to "Both"), FirmwareCatalog.knob(param("applyEQ", 2, 1, 3, meta = eq))["labels"])
        val dir = mapOf("-1" to "Down", "0" to "None", "1" to "Up")
        assertEquals(dir, FirmwareCatalog.knob(param("Dir", 2, -1, 1, meta = dir))["labels"])
        assertEquals(mapOf("0" to "Slow", "1" to "Fast"), FirmwareCatalog.knob(param("Speed", 1, meta = mapOf("false" to "Slow", "true" to "Fast")))["labels"])
        assertFalse("labels" in FirmwareCatalog.knob(param("Drive", 3, f(0f), f(1f), f(.5f), mapOf("displayType" to "knob", "0" to "x"))))
        assertFalse("labels" in FirmwareCatalog.knob(param("Voices", 2, 1, 4, 2)))
        assertFalse("labels" in FirmwareCatalog.knob(param("Cut", 1, meta = mapOf("0" to "off"))))
        assertFalse("labels" in FirmwareCatalog.knob(param("Cut", 1, meta = mapOf("false" to "off"))))
    }

    @Test fun valuesAreOfTheKnobsType() {
        fun values(p: FirmwareCatalog.Param) = FirmwareCatalog.knob(p).let { listOf(it["type"], it["min"], it["max"], it["default"]) }
        assertEquals(listOf("int", -12, 12, -1), values(param("Semi", 2, -12, 12, -1)))
        assertEquals(listOf("bool", 0, 1, true), values(param("On", 1, default = 1)))
        assertEquals(listOf("bool", 0, 1, true), values(param("On", 1, default = f(1f))))
        assertEquals(listOf("bool", 0, 1, false), values(param("On", 1, default = f(-0f))))
        assertEquals(listOf("float", -60f, 12.5f, 0.1f), values(param("Level", 3, f(-60f), f(12.5f), f(0.1f))))
        assertEquals("float", FirmwareCatalog.knob(param("Other", 0))["type"])
    }

    // --- a whole made-up firmware, through the file

    private fun words(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)

    /** Entry 3: the strings, one model of two knobs (the second record first in slot order), its meta. */
    internal fun database(): ByteArray {
        val strings = listOf("HD2_Test", "displayName", "Test Fuzz", "category", "distortion", "Level", "Type", "displayType", "list", "0", "A", "1", "B")
        val text = ByteArrayOutputStream()
        val records = words(12 * strings.size)
        for (s in strings) { records.putInt(text.size()).putInt(0).putInt(s.length); text.write(s.toByteArray()) }
        val strAt = 0x40
        val dataAt = strAt + 8 + records.capacity()
        val modelAt = (dataAt + text.size() + 3) and 3.inv()
        val metaAt = modelAt + 56
        val paramAt = metaAt + 24
        val pmetaAt = paramAt + 64
        val b = words(pmetaAt + 36)
        listOf(0x4023245e, 2, b.capacity(), strAt, 0, text.size(), modelAt, 1, 0, 0).forEach { b.putInt(it) }
        b.position(strAt); b.putInt(strings.size).putInt(text.size()).put(records.array()).put(text.toByteArray())
        b.position(modelAt); listOf(2, metaAt, 0, 9, 0, 0, 0, 2, 0, 0, 0, paramAt, 0, 0).forEach { b.putInt(it) }
        listOf(1, 7, 2, 3, 7, 4).forEach { b.putInt(it) }                             // displayName, category
        b.putInt(0).putInt(0).putInt(5).putInt(3).putInt(1).putFloat(0f).putFloat(10f).putFloat(2.5f)   // Level, slot 1
        b.putInt(3).putInt(pmetaAt).putInt(6).putInt(2).putInt(0).putInt(0).putInt(1).putInt(1)          // Type, slot 0
        listOf(7, 7, 8, 9, 7, 10, 11, 7, 12).forEach { b.putInt(it) }                 // displayType, "0", "1"
        return b.array()
    }

    /** Entry 0: seven segments as the Stomp's application has them placed, small, with a table of two rows (the second names no model). */
    private fun application(last: Long = 0x28d8fa80L, holds: ByteArray = ByteArray(0)): ByteArray {
        val code = ByteArray(0x72400)                       // from the last segment's address past the movw
        val b = ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN)
        val table = 0x28d8fa80L + 0x100
        b.putInt((0x28e01c08L - 0x28d8fa80L).toInt(), table.toInt())
        b.putInt((0x28e01c74L - 0x28d8fa80L).toInt(), 0x0302F240)        // movw r3, #2
        b.position(0x100)
        b.putInt(0).putShort(555).putShort(0).putInt(1234)
        b.putInt(99).putShort(556).putShort(0).putInt(1)
        holds.copyInto(code, 0x2001)                        // at no even place, as a module's data may be
        val body = ByteArrayOutputStream()
        for (i in 0 until 6) body.write(RamFixtures.le(4, 0x10000000L + 16 * i, 0, 0))
        body.write(RamFixtures.le(code.size.toLong(), last, 0)); body.write(code)
        val size = 0x34L + body.size()
        return RamFixtures.le(0x230B0C5E, size, RamImage.crc32(body.toByteArray()), 2, 7, last + 1, 0, 0, 0, 0, 0, 0, 0) + body.toByteArray()
    }

    private fun firmware(app: ByteArray = application(), database: ByteArray = database()) =
        RamFixtures.hxf(RamFixtures.entries(app).also { it[3] = database })

    @Test fun aFirmwareFileGivesItsCatalog() {
        val expected = """{"555":{"category":"distortion","cost":1234,"knobs":[
            {"default":1,"display":"list","id":"Type","labels":{"0":"A","1":"B"},"max":1,"min":0,"name":"Type","type":"int"},
            {"default":2.5,"display":"","id":"Level","max":10,"min":0,"name":"Level","type":"float"}],
            "name":"Test Fuzz","sub":"","symbol":"HD2_Test"}}"""
        assertEquals(Json.parse(expected), Json.parse(FirmwareCatalog.json(firmware())))
    }

    // --- what the build says it has

    private fun str(s: String) = (s + "\u0000").toByteArray().let { (if (it.size < 32) byteArrayOf((0xa0 or it.size).toByte()) else byteArrayOf(0xd9.toByte(), it.size.toByte())) + it }
    private fun count(n: Int, fix: Int, x16: Int) = if (n < 16) byteArrayOf((fix or n).toByte()) else byteArrayOf(x16.toByte(), (n shr 8).toByte(), n.toByte())
    /** As HXtra's tools/features/build_info.py packs it. */
    private fun reply(features: List<String>, slots: Int = 0, settings: List<String> = emptyList()): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x84.toByte(), 0, 1, 1)); out.write(count(features.size, 0x90, 0xdc)); features.forEach { out.write(str(it)) }
        out.write(byteArrayOf(2, slots.toByte(), 3)); out.write(count(settings.size, 0x80, 0xde))
        settings.forEach { out.write(str(it)); out.write(byteArrayOf(0xce.toByte(), 0, 0, 0, 0)) }
        return out.toByteArray()
    }

    @Test fun aBuildsOwnListIsReadOutOfItsFile() {
        fun found(holds: ByteArray) = FirmwareCatalog.read(firmware(application(holds = holds)).inputStream()).build
        val few = listOf("build_info", "real_costs"); val many = (1..40).map { "feature_of_a_longer_name_than_31_$it" }
        val one = found(reply(few, 2, listOf("setlists.enabled")))!!
        assertEquals(few, one.features); assertEquals(2, one.namSlots); assertEquals(1, one.settings.size)
        val more = found(reply(many, 0, (1..20).map { "f.setting_$it" }))!!
        assertEquals(many, more.features); assertEquals(20, more.settings.size)
        assertEquals(null, found(ByteArray(0)))
        // what only begins like it, before the real one
        val head = byteArrayOf(0x84.toByte(), 0, 1, 1)
        val decoys = listOf(head + byteArrayOf(0x92.toByte(), 1, 2), head + byteArrayOf(0xdc.toByte(), -1, -1), head + byteArrayOf(0x91.toByte(), 0xdd.toByte(), 0x7f, -1, -1, -1),
            head + byteArrayOf(0x91.toByte(), 0xc1.toByte()), reply(emptyList()), reply(listOf("Not A Name")), reply(few, 0x7f), reply(few).copyOf(12))
        for (d in decoys) { assertEquals(null, found(d)); assertEquals(few, found(d + ByteArray(9) + reply(few))?.features) }
        // two that both read: the file does not say which
        assertEquals(null, found(reply(few) + reply(listOf("build_info"))))
        // cut by the end of the application
        for (n in 1 until reply(few).size) assertEquals(null, FirmwareCatalog.buildInfo(reply(few).copyOf(n)))
        // lists in lists, all through an application's size
        val nest = ByteArray(4_000_000) { i -> when (i % 8) { 0 -> 0x84.toByte(); 1 -> 0; 2, 3 -> 1; 4 -> 0xdc.toByte(); 5 -> 0x20; else -> 0x91.toByte() } }
        val from = System.nanoTime()
        assertEquals(null, FirmwareCatalog.buildInfo(nest))
        assertTrue("bounded", System.nanoTime() - from < 5_000_000_000)
    }

    @Test fun whatIsNoFirmwareItKnowsIsRefused() {
        fun refused(file: ByteArray) = assertThrows(CatalogException::class.java) { FirmwareCatalog.json(file) }.message!!
        refused(ByteArray(100))
        refused(firmware().copyOf(200))
        refused(firmware(application(last = 0x28d00000L)))
        refused(firmware(database = ByteArray(64)))
        refused(firmware(database = database().copyOf(0x60)))
    }

    private fun ByteArray.word(at: Int, to: Int) = copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(at, to) }
    private fun ByteArray.word(at: Int) = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).getInt(at)

    /** Damage, or a file made for it: what does not fit where it is, or says one record thousands of times over, is refused before it is held. */
    @Test fun whatIsTooMuchIsRefusedBeforeItIsHeld() {
        fun why(file: ByteArray) = assertThrows(CatalogException::class.java) { FirmwareCatalog.json(file) }.message!!
        val tooLong = why(firmware(database = database().copyOf(0x809 * 512)))        // one sector more than entry 3's partition holds
        assertTrue(tooLong, "partition" in tooLong)
        val d = database(); val model = d.word(24)
        // the same two knobs' records and the same named values, by thousands of models
        val many = ByteArray(56 * 9000).also { m -> for (i in 0 until 9000) d.copyInto(m, 56 * i, model, model + 56) }
        val flood = (d + many).word(24, d.size).word(28, 9000).word(d.size + 28, 2)
        assertEquals("9,000 models of two knobs are no flood", 1, (Json.parse(FirmwareCatalog.json(firmware(database = flood))) as Map<*, *>).size)
        val knobs = d.word(model + 44)
        val wide = d + ByteArray(32 * 9000) { d[knobs + it % 64] }
        val models = ByteArray(56 * 9000).also { m -> for (i in 0 until 9000) wide.copyInto(m, 56 * i, model, model + 56) }
        var big = wide + models
        big = big.word(24, wide.size).word(28, 9000)
        val b = ByteBuffer.wrap(big).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 9000) { b.putInt(wide.size + 56 * i + 28, 9000); b.putInt(wide.size + 56 * i + 44, d.size) }
        val said = why(firmware(database = big))
        assertTrue(said, "too many" in said)
        // strings laid over one another
        val at = d.word(12)
        val over = d + ByteArray(4000)
        val long = (0 until 13).fold(over) { x, i -> x.word(at + 8 + 12 * i, 0).word(at + 8 + 12 * i + 8, 3000) }
        assertTrue(why(firmware(database = long)), "too long" in why(firmware(database = long)))
    }
}
