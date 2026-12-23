package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The plan of a run from RAM, on made-up firmware files in the real ones' form. */
class RamImageTest {
    private val f = RamFixtures
    private val stockEntries = f.entries()
    private val stock = f.hxf(stockEntries)
    private val apps = mapOf(RamImage.crc32(stockEntries[0], 0x34, stockEntries[0].size) to f.testApp)

    private fun plan(image: ByteArray, stock: ByteArray = this.stock, installed: ByteArray? = null, hook: ByteArray = f.hook, pool: Int? = null, apps: Map<Long, RamImage.App> = this.apps) =
        RamImage.plan({ image.inputStream() }, { stock.inputStream() }, installed?.let { i -> { i.inputStream() } }, hook, pool, apps)

    private fun refused(why: String, block: () -> Any?) {
        try { block() } catch (e: RamRunException) { assertTrue("${e.message} should say: $why", e.message!!.contains(why)); return }
        fail("not refused: $why")
    }

    /** entry 2 with its second sector changed and a fourth, shorter one in place of its last; entry 5 with its first two changed */
    private fun changed(): MutableList<ByteArray> = f.entries().also { e ->
        e[2] = e[2].copyOf(3 * 512 + 100).also { it[512 + 9] = 0x55; for (i in 3 * 512 until it.size) it[i] = 0x77 }
        e[5] = e[5].copyOf().also { it[0] = 1; it[1023] = 2 }
    }

    @Test fun theSameFirmwareNeedsNoOverlay() {
        val p = plan(stock)
        assertEquals(0, p.overlaySectors)
        assertEquals(emptyList<RamImage.Check>(), p.checks)
        assertEquals(RamImage.POOL_MAX, p.poolSectors)
        assertEquals(listOf("segment 0x10000000 (staged)", "segment 0x28000000", "hook, overlay table and sectors", "boot descriptor"), p.regions.map { it.label })
        assertEquals(listOf(RamImage.STAGE_BASE, 0x28000000, RamImage.HOOK_BASE, RamImage.DESC), p.regions.map { it.addr })
        assertEquals("Test Stomp", p.unit)
        assertEquals(RamImage.HX_STOMP, p.product)
    }

    @Test fun theApplicationJumpsToTheHook() {
        val p = plan(stock)
        val app = p.regions[1].bytes
        val read = f.READ - 0x28000000
        val write = f.WRITE - 0x28000000
        for ((at, target) in listOf(read to f.HOOK_READ, write to f.HOOK_WRITE))
            assertArrayEquals(byteArrayOf(0xDF.toByte(), 0xF8.toByte(), 0x00, 0xF0.toByte()) + f.le(target), app.copyOfRange(at, at + 8))
        // nothing else of the segment moved
        val before = f.application().let { it.copyOfRange(0x34 + 12 + 0x40 + 12, 0x34 + 12 + 0x40 + 12 + 0x400) }
        assertTrue(app.indices.filter { app[it] != before[it] }.all { it in read until read + 8 || it in write until write + 8 })
        val hook = p.regions[2].bytes
        assertEquals(f.CARD, RamImage.u32(hook, 0x10))
        assertEquals(f.READ + 11L, RamImage.u32(hook, 0x14))
        assertEquals(f.WRITE + 11L, RamImage.u32(hook, 0x18))
        assertEquals(p.table.toLong(), RamImage.u32(hook, 0x1C))
        assertEquals("the application's writes stay in SDRAM", 0L, RamImage.u32(hook, 0x20))
        assertEquals(listOf(p.poolSlots.toLong(), p.poolData.toLong(), p.poolSectors.toLong()), listOf(0x24, 0x28, 0x2C).map { RamImage.u32(hook, it) })
    }

    @Test fun theBootDescriptorCopiesTheSramSegment() {
        val app = f.application(odd = 2)
        val file = f.hxf(f.entries(app))
        val p = plan(file, stock = file, apps = mapOf(RamImage.crc32(app, 0x34, 0x34 + 24 + 0x42 + 0x400) to f.testApp))
        assertEquals("a segment is sent in whole words", 0x44, p.regions[0].bytes.size)
        assertEquals(listOf(0x10000000L to 0x42, 0x28000000L to 0x400), p.segments)
        assertArrayEquals(f.le(0x47425852, 0x28000011, 1, 0xCAFE0001, 0x10000000, RamImage.STAGE_BASE.toLong(), 0x44), p.regions.last().bytes)
    }

    @Test fun onlyTheSectorsThatDifferGoToTheOverlay() {
        val entries = changed()
        val p = plan(f.hxf(entries))
        val first2 = RamImage.payload(2)
        val first5 = RamImage.payload(5)
        assertEquals(listOf(RamImage.Changed(2, 2048, 1636, 2), RamImage.Changed(5, 2048, 2048, 2)), p.changed)
        assertEquals(4, p.overlaySectors)
        assertEquals(3, p.runs)
        val hook = p.regions[2].bytes
        val table = p.table - RamImage.HOOK_BASE
        assertEquals(f.hook.size, table)
        assertEquals(3L, RamImage.u32(hook, table))
        val data = RamImage.HOOK_BASE + table + 0x30L
        assertEquals(listOf(first2 + 1L, 1L, data, first2 + 3L, 1L, data + 512, first5.toLong(), 2L, data + 1024), (0 until 9).map { RamImage.u32(hook, table + 4 + 4 * it) })
        val at = table + 0x30
        assertArrayEquals(entries[2].copyOfRange(512, 1024), hook.copyOfRange(at, at + 512))
        assertArrayEquals("a short last sector is filled with zeros", entries[2].copyOfRange(1536, 1636) + ByteArray(412), hook.copyOfRange(at + 512, at + 1024))
        assertArrayEquals(entries[5].copyOfRange(0, 1024), hook.copyOfRange(at + 1024, at + 2048))
        assertEquals(RamImage.HOOK_BASE + at + 2048, p.poolSlots)
        assertEquals("the pool's keys are sent at zero, its sectors are not", p.poolData - RamImage.HOOK_BASE, hook.size)
        assertTrue(hook.copyOfRange(at + 2048, hook.size).all { it == 0.toByte() })
        assertEquals(p.poolData + 512 * p.poolSectors, p.end)
        // what the overlay leaves to the internal memory must be what the plan was made against: every whole sector of the entry
        assertEquals(listOf(RamImage.Check(first2, 4, RamImage.crc32(stockEntries[2]), 2), RamImage.Check(first5, 4, RamImage.crc32(stockEntries[5]), 5)), p.checks)
    }

    @Test fun theOverlayIsMadeAgainstWhatIsInstalled() {
        val installed = changed()
        val image = changed().also { it[5] = it[5].copyOf().also { e -> e[1500] = 9 } }
        val p = plan(f.hxf(image), installed = f.hxf(installed))
        assertEquals(listOf(RamImage.Changed(5, 2048, 2048, 1)), p.changed)
        assertEquals(listOf(RamImage.Check(RamImage.payload(5), 4, RamImage.crc32(installed[5]), 5)), p.checks)
        assertEquals(RamImage.payload(5) + 2L, RamImage.u32(p.regions[2].bytes, p.table - RamImage.HOOK_BASE + 4))
    }

    @Test fun aLongEntryIsCheckedInPiecesOf2048Sectors() {
        val big = f.pattern(2050 * 512, 5)
        val was = f.entries().also { it[4] = big }
        val image = f.entries().also { it[4] = big.copyOf().also { e -> e[2049 * 512] = 1 } }
        val p = plan(f.hxf(image), stock = f.hxf(was))
        val first = RamImage.payload(4)
        assertEquals(listOf(RamImage.Check(first, 2048, RamImage.crc32(big, 0, 2048 * 512), 4), RamImage.Check(first + 2048, 2, RamImage.crc32(big, 2048 * 512, big.size), 4)), p.checks)
    }

    @Test fun thePoolShrinksToWhatIsLeft() {
        assertEquals(RamImage.POOL_MAX, RamImage.poolFit(0x29000300))
        val tight = RamImage.STAGE_BASE - 2000L * 516
        val p = RamImage.poolFit(tight)
        assertTrue(p in RamImage.POOL_MIN until 2000 && p % 64 == 0)
        assertTrue(((tight + 4 * p + 511) and 511L.inv()) + 512L * p <= RamImage.STAGE_BASE)
        assertTrue(RamImage.poolFit(RamImage.STAGE_BASE - 1000L) < RamImage.POOL_MIN)
        assertEquals(64, plan(stock, pool = 64).poolSectors)
    }

    @Test fun whatCannotRunIsRefused() {
        refused("not an .hxf") { plan("not a firmware file at all".toByteArray()) }
        refused("neither the HX Stomp's nor") { plan(f.hxf(f.entries(), product = 0x0001)) }      // another Line 6 unit's file
        refused("is for the HX Stomp XL") { plan(f.hxf(f.entries(), product = RamImage.HX_STOMP_XL)) }
        refused("installed firmware is for") { plan(stock, installed = f.hxf(f.entries(), product = RamImage.HX_STOMP_XL)) }
        refused("entries") { plan(f.hxf(f.entries().dropLast(1))) }
        refused("not where it should be") { plan(f.hxf(f.entries(), marker = 0x03700000)) }
        refused("ends too soon") { plan(stock.copyOf(stock.size / 2)) }
        refused("not a 3.80") { plan(stock, apps = emptyMap()) }
        refused("CRC") { plan(f.hxf(f.entries(f.application(breakCrc = true)))) }
        refused("flag") { plan(f.hxf(f.entries(f.application(flags = 1)))) }
        refused("outside what the bootloader loads") { plan(f.hxf(f.entries(f.application(lastSegment = 0x30000000)))) }
        refused("not built from") { plan(f.hxf(f.entries(f.application(lastSegment = 0x28000400)))) }
        refused("bootloader") { plan(f.hxf(f.entries().also { it[1] = it[1].copyOf().also { e -> e[0] = 1 } })) }
        refused("version 1 hook") { plan(stock, hook = f.le(0x48425852, 2, 0, 0) + ByteArray(0x30)) }
        refused("partition") { plan(f.hxf(f.entries().also { it[10] = ByteArray(0x20000) })) }       // entry 10's partition is 160 sectors
        // an application whose function is not the one the hook was written for
        val moved = f.application().also { it[0x34 + 12 + 0x40 + 12 + (f.READ - 0x28000000)] = 0x7F }.also { RamImage.put32(it, 8, RamImage.crc32(it, 0x34, it.size)) }
        refused("not the one this knows") { plan(f.hxf(f.entries(moved))) }
    }

    @Test fun tooMuchChangedDoesNotFit() {
        refused("does not fit") { plan(f.hxf(f.entries().also { it[14] = ByteArray(15 shl 20) { 1 } })) }
    }

    @Test fun theProductIsReadFromTheHead() {
        assertEquals(RamImage.HX_STOMP_XL, RamImage.product({ f.hxf(f.entries(), product = RamImage.HX_STOMP_XL).inputStream() }))
        refused("neither") { RamImage.product({ f.hxf(f.entries(), product = 0x0007).inputStream() }) }
    }
}
