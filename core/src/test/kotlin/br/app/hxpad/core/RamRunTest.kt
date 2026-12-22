package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** The three USB stages of a run from RAM against stand-ins for the unit's three devices. */
class RamRunTest {
    private val f = RamFixtures

    private fun refused(why: String, block: () -> Any?) {
        try { block() } catch (e: RamRunException) { assertTrue("${e.message} should say: $why", e.message!!.contains(why)); return }
        fail("not refused: $why")
    }

    private val plan = RamImage.Plan(
        listOf(RamImage.Region(RamImage.STAGE_BASE, f.pattern(0x3494, 1), "staged"), RamImage.Region(0x28D8FA80, f.pattern(3 * 4096 + 100, 2), "application"),
            RamImage.Region(RamImage.HOOK_BASE, f.pattern(9000, 3), "hook"), RamImage.Region(RamImage.DESC, f.pattern(40, 4), "descriptor")),
        listOf(RamImage.Check(0x8803, 3, 0x11111111, 2), RamImage.Check(0x1A14DB, 0x12345, 0xFEDCBA98, 13)),
        "HX Stomp", RamImage.HX_STOMP, 0, emptyList(), emptyList(), 0, 0, 0, 0, 0, 0, 0,
    )

    // ---- 1. update mode

    /**
     * Every transfer HXtra's tools/hxf_ram.py `dfu` sends to a stock application's update service (the stand-in of
     * tools/ramrun_trace.py, which answers as this one does), taken from it on 2026-12-22.
     */
    private val updateModeTransfers = listOf(
        "0c0000280110ef03000000020001002100100000",                          // SYN, heartbeats wanted, mtu 512
        "110000180110ef030002000400100000000003000100000003000000",          // select service 3
        "120000180110ef030003000400100000010000000200000000000000",          // the version handshake
        "080000180110ef03000400080a100000",                                  // window: the hello was read
        "0c0000180110ef03000500040a100000aa000001",                          // QueryUpdateProtocolInfo
        "080000180110ef03000600080e100000",
        "0c0000180110ef03000700040e100000aa000003",                          // QueryDeviceInfo
        "080000180110ef030008000832100000",
        "0c0000180110ef030009000432100000aa000002",                          // EnterUpdateMode
    )

    @Test fun updateModeIsAskedAsHxtraAsksIt() {
        val unit = RamFixtures.Stomp()
        RamRun.enterUpdateMode(unit) { unit.clock }
        assertEquals(updateModeTransfers, unit.sent)
        assertTrue(unit.entered)
        assertFalse("the stream is left as it is: the unit resets", unit.closed)
    }

    @Test fun aUnitThatRefusesUpdateModeIsTold() {
        val unit = RamFixtures.Stomp(result = -3)
        refused("refused update mode (-3)") { RamRun.enterUpdateMode(unit) { unit.clock } }
        val other = RamFixtures.Stomp(protocol = byteArrayOf(2, 4, 4, 4))
        refused("unexpected update protocol") { RamRun.enterUpdateMode(other) { other.clock } }
        assertEquals("nothing is asked after an answer that is not the stock one", 5, other.sent.size)
    }

    // ---- 2. the DFU loader

    @Test fun theLoaderGoesInBlocksOfTheDescriptorsSize() {
        val dfu = RamFixtures.Dfu()
        val image = f.pattern(4112, 9)
        val steps = ArrayList<Float>()
        RamRun.dfuDownload(dfu, image, sleep = {}, progress = { steps += it })
        assertEquals(listOf(2048, 2048, 16), dfu.blocks.map { it.size })
        assertArrayEquals(image, dfu.blocks.reduce { a, b -> a + b })
        assertTrue(dfu.started)
        assertEquals(1f, steps.last())
        // as HXtra's web/ramrun.js sends it (tools/ramrun_trace.py dfu): status, the descriptor, then each block and its two statuses
        val status = "in 161 3 0 0 6"
        assertEquals(listOf(status, "in 128 6 512 0 512",
            "out 33 1 0 0 2048", status, status, "out 33 1 1 0 2048", status, status, "out 33 1 2 0 16", status, status, "out 33 1 3 0 0", status),
            dfu.trace.map { if (it.startsWith("out")) it.substringBeforeLast(' ') else it })
    }

    @Test fun aDfuErrorStopsTheDownload() {
        val dfu = RamFixtures.Dfu(status = 7)
        refused("DFU status 7") { RamRun.dfuDownload(dfu, f.pattern(4112, 9), sleep = {}) }
        assertEquals(1, dfu.blocks.size)
        assertFalse(dfu.started)
    }

    // ---- 3. the RAM loader

    @Test fun everyRegionIsWrittenCheckedAndThenStarted() {
        val loader = RamFixtures.Loader(plan.checks)
        val stages = ArrayList<RamRun.Stage>()
        RamRun.loaderRun(loader, plan, object : RamRun.Listener { override fun stage(stage: RamRun.Stage) { stages += stage } })
        assertEquals(listOf(RamRun.Stage.Check, RamRun.Stage.Upload, RamRun.Stage.Start), stages)
        assertTrue(loader.started)
        for (r in plan.regions) assertArrayEquals(r.label, r.bytes, loader.memory[r.addr]!!.toByteArray())
        val t = loader.trace.map { if (it.startsWith("out")) it.substringBeforeLast(' ') else it }
        // the loader's word of itself, then each stretch of the internal memory: its length, then its first sector in value and index
        assertEquals(listOf("in 192 32 0 0 64", "out 64 35 3 0 0", "in 192 37 34819 0 8", "out 64 35 9029 1 0", "in 192 37 5339 26 8"), t.take(5))
        // a region: where, its 4096-byte pieces, where again, how long, its CRC
        assertEquals(listOf("out 64 33 0 10720 0", "out 64 34 0 0 4096", "out 64 34 0 0 4096", "out 64 34 0 0 4096", "out 64 34 0 0 1172",
            "out 64 33 0 10720 0", "out 64 35 13460 0 0", "in 192 36 0 0 4"), t.subList(5, 13))
        assertEquals("out 64 38 24752 0 0", t.last())
        assertEquals("nothing but the start follows the last CRC", "in 192 36 0 0 4", t[t.size - 2])
        assertEquals(1, t.count { it.startsWith("out 64 38") })
    }

    @Test fun anInternalMemoryThatIsNotTheOneGivenStopsBeforeAnyWrite() {
        val loader = RamFixtures.Loader(plan.checks.take(1))
        refused("entry 13 in the unit") { RamRun.loaderRun(loader, plan) }
        assertTrue(loader.memory.isEmpty())
        assertFalse(loader.started)
    }

    @Test fun aRegionThatArrivedWrongIsNotStarted() {
        val loader = RamFixtures.Loader(plan.checks, spoil = 2)
        refused("application: the CRC in SDRAM") { RamRun.loaderRun(loader, plan) }
        assertFalse(loader.started)
        assertEquals(2, loader.memory.size)
    }

    @Test fun aLoaderThatIsNotOursOrFailedItsMemoryTestIsRefused() {
        refused("SDRAM failed at 0x28000040") { RamRun.loaderRun(RamFixtures.Loader(plan.checks, flags = 2), plan) }
        refused("another version") { RamRun.loaderRun(RamFixtures.Loader(plan.checks, version = 2), plan) }
        val other = object : RamFixtures.Port() {
            override fun answer(request: Int, value: Int, index: Int, length: Int) = ByteArray(64)
            override fun take(request: Int, value: Int, index: Int, data: ByteArray) {}
        }
        refused("not HXtra's RAM loader") { RamRun.loaderRun(other, plan) }
        assertEquals(1, other.trace.size)
    }

    @Test fun whenTheLoaderCouldNotStartTheInternalMemoryTheRunGoesOnUnchecked() {
        val loader = RamFixtures.Loader(emptyList(), flags = 1)
        val said = ArrayList<String>()
        RamRun.loaderRun(loader, plan, object : RamRun.Listener { override fun log(text: String) { said += text } })
        assertTrue(loader.started)
        assertTrue(said.any { it.contains("was not checked") })
        assertTrue(loader.trace.none { it.startsWith("in 192 37") })
    }

    // ---- the whole run

    /** The unit as its three devices, one at a time: each stage's end brings the next. */
    private inner class Bench(start: RamRun.UsbId?, val unitId: RamRun.UsbId = RamRun.UNIT, val starts: Boolean = true, val comesBack: Boolean = true) : RamRun.Host {
        var present: RamRun.UsbId? = start
        var clock = 0L
        val opened = ArrayList<RamRun.UsbId>()
        val stomp = RamFixtures.Stomp()
        val dfu = RamFixtures.Dfu()
        val loader = RamFixtures.Loader(plan.checks)
        var loaderSilentFor = 2
        private var back = false

        override fun now() = clock + stomp.clock
        override fun sleep(ms: Long) { clock += ms; step() }

        private fun step() {
            when {
                back -> {}
                present == unitId && stomp.entered && stomp.closed -> present = RamRun.DFU
                present == RamRun.DFU && dfu.started && dfu.closed -> present = RamRun.LOADER
                present == RamRun.LOADER && loader.started && loader.closed && starts -> { back = true; present = if (comesBack) unitId else null }
            }
        }

        override fun present(id: RamRun.UsbId): Boolean { step(); return present == id }
        override fun unit(id: RamRun.UsbId): Link { opened += id; return stomp }
        override fun control(id: RamRun.UsbId): ControlPort {
            opened += id
            if (id == RamRun.DFU) return dfu
            return object : ControlPort by loader {
                override fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int): ByteArray {
                    if (loaderSilentFor-- > 0) throw IOException("not yet")
                    return loader.into(requestType, request, value, index, length, timeoutMs)
                }
            }
        }
    }

    private val loaderImage = byteArrayOf(0xDA.toByte(), 0xFF.toByte(), 8, 0) + ByteArray(12) { -1 } + f.pattern(4096, 9)

    @Test fun aFileThatIsNotTheLoaderIsNotSent() {
        assertTrue(RamRun.isLoaderImage(loaderImage))
        assertFalse(RamRun.isLoaderImage(loaderImage.copyOf(4100)))
        assertFalse(RamRun.isLoaderImage(f.pattern(4112, 9)))
        val bench = Bench(RamRun.DFU)
        refused("not HXtra's firmware-ramboot.dfu") { RamRun.run(bench, plan, f.hook) }
        assertTrue(bench.opened.isEmpty())
    }

    @Test fun aRunningUnitGoesThroughAllThreeStages() {
        val bench = Bench(RamRun.UNIT)
        val stages = ArrayList<RamRun.Stage>()
        assertTrue(RamRun.run(bench, plan, loaderImage, object : RamRun.Listener { override fun stage(stage: RamRun.Stage) { stages += stage } }))
        assertEquals(listOf(RamRun.UNIT, RamRun.DFU, RamRun.LOADER), bench.opened)
        assertEquals(RamRun.Stage.entries.toList(), stages)
        assertEquals(9, bench.stomp.sent.size)
        assertArrayEquals(loaderImage, bench.dfu.blocks.reduce { a, b -> a + b })
        assertTrue(bench.loader.started)
        for (r in plan.regions) assertArrayEquals(r.bytes, bench.loader.memory[r.addr]!!.toByteArray())
    }

    @Test fun aUnitStartedInUpdateModeSkipsTheFirstStage() {
        val bench = Bench(RamRun.DFU)
        assertTrue(RamRun.run(bench, plan, loaderImage))
        assertEquals(listOf(RamRun.DFU, RamRun.LOADER), bench.opened)
        assertTrue(bench.stomp.sent.isEmpty())
    }

    @Test fun aFirmwareForTheOtherUnitIsRefusedBeforeAnyTransfer() {
        val bench = Bench(RamRun.UNIT_XL, unitId = RamRun.UNIT_XL)
        refused("this firmware is for the HX Stomp, and the unit on USB is the HX Stomp XL") { RamRun.run(bench, plan, loaderImage) }
        assertTrue(bench.opened.isEmpty())
        refused("no HX Stomp on USB") { RamRun.run(Bench(null), plan, loaderImage) }
    }

    @Test fun aLoaderThatStaysOnUsbDidNotStartTheFirmware() {
        refused("still on USB") { RamRun.run(Bench(RamRun.LOADER, starts = false), plan, loaderImage) }
    }

    @Test fun aFirmwareThatDoesNotComeBackIsToldApart() {
        assertFalse(RamRun.run(Bench(RamRun.LOADER, comesBack = false), plan, loaderImage))
    }
}
