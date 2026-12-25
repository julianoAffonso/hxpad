package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The settings catalog read out of a made-up firmware, whose menu functions are a few instructions each at the real ones'
 * addresses (FirmwareSettingsRealFilesTest takes real ones).
 */
class FirmwareSettingsTest {
    // (view, slot) -> the ID in a table of two pages of three: 1,2,3 and 4, 0x96, 0xcc
    private val lookup = "837ac27a03235a430a4402a333f81200704700bf01000200030004009600cc00"
    // "Level\nInput" for every ID but 3, which fails
    private val label = "032808d005a31a7801330a700131002af9d1002070470120704700bf4c6576656c0a496e70757400"
    // 1: a list 0..2; 2: a float; 3: its maximum is whatever RAM holds; 4: an on/off
    private val limitsInit = "43689b2b022101220172c260022100224261c161022b0ed1032101724cf6cd41c3f6cc51c1600021ccf2702141610021c4f24811c161" +
        "032b05d140f20001c2f600010968c161042b04bf0121017208bfc16100207047"
    private val limitsGet = "02220a720322ca6100207047"      // an int 0..3
    // "Off", "Mid", "Max"; a digit for 0xcc; for ID 4 an instruction the interpreter does not know
    private val text = "4968042801d130ee000acc2806d005a303eb8103196811600020704730311180002070474f6666004d6964004d617800"

    private fun application(base: Long = FirmwareSettings.CODE_BASE, menu: Boolean = true): ByteArray {
        val code = ByteArray((FirmwareSettings.IO_KEYS - FirmwareSettings.CODE_BASE).toInt() + 64)
        val b = ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN)
        fun put(at: Int, hex: String) = hex.chunked(2).forEachIndexed { i, x -> b.put((at - base.toInt()) + i, x.toInt(16).toByte()) }
        fun word(at: Int, v: Int) = b.putInt(at - base.toInt(), v)
        if (menu) {
            put(FirmwareSettings.LOOKUP, lookup)
            put(FirmwareSettings.LABEL, label)
            put(FirmwareSettings.LIMITS_INIT, limitsInit)
            put(FirmwareSettings.LIMITS_GET, limitsGet)
            put(FirmwareSettings.TEXT, text)
            put(FirmwareSettings.NAV_CMP, "002b")            // one category
            word(FirmwareSettings.PAGES_POINTER, 0x28e00020)
            word(FirmwareSettings.NAMES_POINTER, 0x28e00000)
            word(0x28e00000, 0x28e00010)
            put(0x28e00010, "4d656e7500")                    // "Menu"
            word(0x28e00020, 2)
            word(FirmwareSettings.IO_KEYS, 5)                // 0x96 takes its limits from the parameter "Level"
        }
        val body = ByteArrayOutputStream()
        for (i in 0 until 6) body.write(RamFixtures.le(4, 0x10000000L + 16 * i, 0, 0))
        body.write(RamFixtures.le(code.size.toLong(), base, 0)); body.write(code)
        val size = 0x34L + body.size()
        return RamFixtures.le(0x230B0C5E, size, RamImage.crc32(body.toByteArray()), 2, 7, base + 1, 0, 0, 0, 0, 0, 0, 0) + body.toByteArray()
    }

    private fun firmware(app: ByteArray) = RamFixtures.hxf(RamFixtures.entries(app).also { it[3] = FirmwareCatalogTest().database() })

    @Test fun aFirmwareFileGivesItsSettings() {
        val expected = """[
            {"id":1,"page":"Menu","name":"Input Level","type":"enum","min":0,"max":2,"default":1,
             "options":[{"value":0,"label":"Off"},{"value":1,"label":"Mid"},{"value":2,"label":"Max"}]},
            {"id":2,"page":"Menu","name":"Input Level","type":"float","min":-60,"max":12.5,"default":0.1},
            {"id":3,"page":"Menu","name":"Setting 3","type":"int"},
            {"id":150,"page":"Menu","name":"Input Level","type":"float","min":0,"max":10,"default":2.5},
            {"id":204,"page":"Menu","name":"Input Level","type":"int","min":0,"max":3,"default":0,"readonly":true}]"""
        val result = FirmwareSettings.read(firmware(application()).inputStream())
        assertEquals(Json.parse(expected), Json.parse(result.json))
        assertEquals(listOf(4), result.leftOut.map { it.first })
        assertEquals(result.json, FirmwareSettings.json(firmware(application())))
    }

    @Test fun aNameReadsTopLineFirst() {
        assertEquals("Input Level", FirmwareSettings.name("Level\nInput"))
        assertEquals("In/Out", FirmwareSettings.name("Out\n In/ "))
        assertEquals("Tempo", FirmwareSettings.name("Tempo"))
        assertEquals("", FirmwareSettings.name(" \n"))
    }

    @Test fun aFloatIsRoundedAsPythonRoundsIt() {
        assertEquals(0.1, FirmwareSettings.rounded(0.1f.toRawBits()), 0.0)
        assertEquals(0.0312, FirmwareSettings.rounded(0.03125f.toRawBits()), 0.0)     // a tie: to even
        assertEquals(-60.0, FirmwareSettings.rounded((-60f).toRawBits()), 0.0)
    }

    @Test fun anotherFirmwareIsRefused() {
        for (app in listOf(application(base = 0x28d92230L), application(menu = false)))
            assertThrows(CatalogException::class.java) { FirmwareSettings.json(firmware(app)) }
        assertThrows(CatalogException::class.java) { FirmwareSettings.json(ByteArray(64)) }
    }
}
