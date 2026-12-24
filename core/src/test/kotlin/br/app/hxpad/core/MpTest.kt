package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MpTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun `a value is written back in the width it came in`() {
        // 1 as a fixint, as a uint8, as a uint16 and as an int32: four spellings the unit tells apart
        for (bytes in listOf("01", "cc 01", "cd 00 01", "d2 00 00 00 01", "ca 3f 80 00 00", "c3", "c0", "a2 68 69", "d9 02 68 69", "92 01 02", "dc 00 02 01 02",
            "81 01 02", "de 00 01 01 02", "e0", "d0 e0")) {
            val b = hex(bytes)
            assertArrayEquals(bytes, b, Mp.encode(Mp.decode(b)))
        }
    }

    @Test fun `a number that outgrows its width is still written right`() {
        val wide = Mp.encode(Mp.Int(300, 0xcc))                    // asked for one byte, it needs two
        assertEquals(300L, Mp.decode(wide).long)
        assertEquals(-5L, Mp.decode(Mp.encode(Mp.Int(-5))).long)
        assertEquals(70000L, Mp.decode(Mp.encode(Mp.Int(70000))).long)
    }

    @Test fun `a map keeps its order, and with() replaces in place or adds at the end`() {
        val m = Mp.map(7L to Mp.Int(1), 0L to Mp.Int(2), 3L to Mp.Int(3))
        assertEquals(listOf(7L, 0L, 3L), m.with(0, Mp.Bool(true)).entries.map { it.first.long })
        assertEquals(Mp.Bool(true), m.with(0, Mp.Bool(true))[0])
        assertEquals(listOf(7L, 0L, 3L, 9L), m.with(9, Mp.Nil).entries.map { it.first.long })
    }

    @Test fun `bytes after the value, or a value cut short, are refused`() {
        assertTrue(runCatching { Mp.decode(hex("01 02")) }.isFailure)
        assertTrue(runCatching { Mp.decode(hex("92 01")) }.isFailure)
        assertTrue(runCatching { Mp.decode(hex("a5 68 69")) }.isFailure)
    }

    @Test fun `a size no value can have is refused as the protocol's error, before room is made for it`() {
        // lengths near 2^31 and over it, as a string, bytes, a list and a map; and lists that claim more than what follows
        for (bytes in listOf("db 7f ff ff ff 00", "db 80 00 00 00", "c6 7f ff ff ff", "c6 ff ff ff ff", "dd 7f ff ff ff 01", "dd 80 00 00 00", "df 7f ff ff ff 01 02", "df ff ff ff ff",
            "dc ff ff 01 02", "de 00 02 01 02 03", "93 01 02")) {
            val e = runCatching { Mp.decode(hex(bytes)) }.exceptionOrNull()
            assertTrue("$bytes: $e", e is ProtocolException)
        }
        assertTrue(runCatching { Mp.decode(ByteArray(200_000) { 0x91.toByte() }) }.exceptionOrNull() is ProtocolException)
        assertEquals(12, generateSequence(Mp.decode(ByteArray(12) { 0x91.toByte() } + 1) as Mp?) { it.list?.first() }.count() - 1)
    }

    @Test fun `names keep their bytes, the closing NUL included`() {
        val s = Mp.decode(Mp.encode(Mp.Str("LTD 12\u0000"))) as Mp.Str
        assertEquals(7, s.bytes.size)
        assertEquals("LTD 12", s.text.substringBefore('\u0000'))
    }
}
