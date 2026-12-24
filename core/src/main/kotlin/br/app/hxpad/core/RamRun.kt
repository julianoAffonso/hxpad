package br.app.hxpad.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The control pipe (endpoint 0) of an opened USB device, whatever carries it. A transfer that fails throws an IOException. */
interface ControlPort {
    /** A control transfer to the device; data may be empty. */
    fun out(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray = ByteArray(0), timeoutMs: Int = 5000)

    /** A control transfer from the device: what it sent, at most length bytes. */
    fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int = 5000): ByteArray

    fun close()
}

/**
 * A firmware run from the unit's RAM, in the three USB stages HXtra's tools do it in (tools/hxf_ram.py for the first and the
 * third, web/ramrun.js for the second, which does what dfu-util does). The unit is a different USB device in each:
 *
 *  1. the running unit (0e41:4246, the XL 0e41:4253) is asked to restart in update mode, as Line 6 Updater asks: a stream to
 *     its update service and the command EnterUpdateMode. A unit started with Page Right held is there already;
 *  2. update mode is the processor's own DFU loader (1fc9:000c): it takes HXtra's RAM loader, a 4 KB program, into RAM;
 *  3. the RAM loader (1209:0001) checks that the internal memory holds what the plan was made against, takes the plan's
 *     regions into SDRAM, checks each one's CRC there and starts the firmware.
 *
 * None of the three writes the internal memory: turning the unit off and on brings back what is installed.
 */
object RamRun {
    data class UsbId(val vendor: Int, val product: Int) {
        override fun toString() = "%04x:%04x".format(vendor, product)
    }

    val UNIT = UsbId(0x0E41, 0x4246)
    val UNIT_XL = UsbId(0x0E41, 0x4253)
    val DFU = UsbId(0x1FC9, 0x000C)
    val LOADER = UsbId(0x1209, 0x0001)

    private fun fail(message: String): Nothing = throw RamRunException(message)

    // ---------------------------------------------------------------- 1. restart in update mode

    private const val LOCAL = 0x1001
    private const val REMOTE = 0x03EF

    private fun message(a: Int, service: Int, length: Int, vararg body: Int): ByteArray =
        ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN).putShort(a.toShort()).putShort(service.toShort()).putInt(length)
            .also { b -> body.forEach { b.put(it.toByte()) } }.array()

    /**
     * The update service's stream, opened as Line 6 Updater opens it, up to the service's hello: the running application's and,
     * with the same handshake, the updater app's. What a caller says of a stream that did not open, and of a service that is
     * not the one known, is its own.
     */
    internal fun updateStream(link: Link, now: () -> Long, silent: (ProtocolException) -> Nothing = { throw it }, unknown: () -> Nothing): Streams.Stream {
        var end = now() + 1000                      // Line 6 Updater drops what is waiting for about a second first
        while (now() < end) link.read(100)
        val streams = Streams(link, now)            // it owns the heartbeat
        val st = try { streams.stream(LOCAL, REMOTE, 3000) } catch (e: ProtocolException) { silent(e) }
        st.write(message(0, 3, 1, 3), 3000)         // select service 3: no answer
        end = now() + 425
        while (now() < end) streams.poll(50)
        st.write(message(1, 0, 2, 0, 0), 3000)      // the version handshake
        val hello = st.read(8, 3000)
        if (RamImage.u32(hello, 4) != 2L) unknown()
        st.read(2, 3000)
        st.windowUpdate()
        return st
    }

    /**
     * Asks a running unit to restart in update mode. The unit answers, leaves a mark in RAM and resets about a second later;
     * the link is the caller's to close. Nothing of the app's own session may be open on the unit meanwhile.
     */
    fun enterUpdateMode(link: Link, now: () -> Long = { System.nanoTime() / 1_000_000 }) {
        val st = updateStream(link, now) { fail("the unit's update service is not the stock one") }
        st.write(byteArrayOf(0xAA.toByte(), 0, 0, 1), 3000)     // QueryUpdateProtocolInfo
        val info = st.read(4, 3000).map { it.toInt() and 0xFF }
        if (info[0] >= 2 || info.drop(1).any { it < 1 || it > 4 }) fail("unexpected update protocol: " + info.joinToString(" "))
        st.windowUpdate()
        st.write(byteArrayOf(0xAA.toByte(), 0, 0, 3), 3000)     // QueryDeviceInfo
        st.read(36, 3000)
        st.windowUpdate()
        st.write(byteArrayOf(0xAA.toByte(), 0, 0, 2), 3000)     // EnterUpdateMode
        val result = RamImage.u32(st.read(4, 3000), 0).toInt()
        if (result < 0) fail("the unit refused update mode ($result)")
    }

    // ---------------------------------------------------------------- 2. the RAM loader into the DFU loader (DFU 1.1)

    private const val DFU_OUT = 0x21        // class request to interface 0
    private const val DFU_IN = 0xA1
    private const val DNLOAD = 1
    private const val GETSTATUS = 3
    private const val CLRSTATUS = 4
    private const val DNLOAD_IDLE = 5
    private const val DFU_ERROR = 10

    private class DfuStatus(val status: Int, val pollMs: Int, val state: Int)

    private fun dfuStatus(port: ControlPort, timeoutMs: Int = 5000): DfuStatus {
        val d = port.into(DFU_IN, GETSTATUS, 0, 0, 6, timeoutMs)
        if (d.size < 5) throw IOException("a short DFU status")
        return DfuStatus(d[0].toInt() and 0xFF, (d[1].toInt() and 0xFF) or ((d[2].toInt() and 0xFF) shl 8) or ((d[3].toInt() and 0xFF) shl 16), d[4].toInt() and 0xFF)
    }

    /** wTransferSize of the DFU functional descriptor, or 2048 (the processor's loader wants a full 2048 bytes first). */
    private fun dfuTransferSize(port: ControlPort): Int {
        try {
            val b = port.into(0x80, 6, 0x0200, 0, 512)
            var i = 0
            while (i + 1 < b.size && b[i].toInt() != 0) {
                val length = b[i].toInt() and 0xFF
                if (b[i + 1].toInt() == 0x21 && length >= 7 && i + 6 < b.size) return ((b[i + 5].toInt() and 0xFF) or ((b[i + 6].toInt() and 0xFF) shl 8)).takeIf { it > 0 } ?: 2048
                i += length
            }
        } catch (e: IOException) {
            // the default
        }
        return 2048
    }

    /**
     * Whether a file is a program in the form the processor's DFU loader runs from RAM, as HXtra's src/ramboot/mkbootimg.py
     * wraps its RAM loader: DA FF, the count of 512-byte blocks, twelve FF, the blocks (four at least).
     */
    fun isLoaderImage(file: ByteArray): Boolean {
        if (file.size < 16 + 2048 || file[0] != 0xDA.toByte() || file[1] != 0xFF.toByte()) return false
        val blocks = (file[2].toInt() and 0xFF) or ((file[3].toInt() and 0xFF) shl 8)
        return file.size == 16 + 512 * blocks && (4 until 16).all { file[it] == 0xFF.toByte() }
    }

    /** Sends a program for the DFU loader to run from RAM. It starts it at the end and leaves USB, so the last answers may not come. */
    fun dfuDownload(port: ControlPort, image: ByteArray, sleep: (Long) -> Unit = { Thread.sleep(it) }, progress: (Float) -> Unit = {}) {
        var s = dfuStatus(port)
        if (s.state == DFU_ERROR) { port.out(DFU_OUT, CLRSTATUS, 0, 0); dfuStatus(port) }
        val size = dfuTransferSize(port)
        var block = 0
        var off = 0
        while (off < image.size) {
            port.out(DFU_OUT, DNLOAD, block, 0, image.copyOfRange(off, minOf(off + size, image.size)))
            var waited = 0L
            while (true) {
                s = dfuStatus(port)
                if (s.status != 0) fail("update mode refused the loader: DFU status ${s.status} (state ${s.state}) at block $block")
                if (s.state == DNLOAD_IDLE) break
                if (waited > 10_000) fail("update mode did not take block $block of the loader (state ${s.state})")
                val wait = maxOf(s.pollMs, 1).toLong()
                sleep(wait)
                waited += wait
            }
            off += size
            block++
            progress(minOf(1f, off.toFloat() / image.size))
        }
        try {
            port.out(DFU_OUT, DNLOAD, block, 0)
            dfuStatus(port, 1000)                   // the loader starts here and update mode leaves USB
        } catch (e: IOException) {
            // expected
        }
    }

    // ---------------------------------------------------------------- 3. the firmware into SDRAM, through the RAM loader

    private const val VENDOR_OUT = 0x40
    private const val VENDOR_IN = 0xC0
    private const val REQ_INFO = 0x20
    private const val REQ_ADDR = 0x21
    private const val REQ_DATA = 0x22
    private const val REQ_LEN = 0x23
    private const val REQ_CRC = 0x24
    private const val REQ_EMMC_CRC = 0x25
    private const val REQ_GO = 0x26
    private const val GO_KEY = 0x60B0

    /** What the RAM loader says of itself. */
    class LoaderInfo(val version: Int, val flags: Int, val coreMhz: Int, val emcMhz: Int, val emmcStatus: Long, val emmcSectors: Long, val sdramBadAt: Long) {
        val sdramOk get() = flags and 1 != 0
        val emmcStarted get() = flags and 2 != 0
    }

    fun loaderInfo(port: ControlPort): LoaderInfo {
        val info = port.into(VENDOR_IN, REQ_INFO, 0, 0, 64, 2000)
        if (info.size < 52 || String(info, 0, 4, Charsets.ISO_8859_1) != "RAMB") fail("the device on USB is not HXtra's RAM loader")
        val f = LongArray(12) { RamImage.u32(info, 4 + 4 * it) }
        if (f[0] != RamImage.VERSION.toLong() || f[7] != RamImage.HOOK_BASE.toLong() || f[8] != RamImage.STAGE_BASE.toLong() || f[9] != RamImage.DESC.toLong() ||
            f[10] != RamImage.FREE_END.toLong() || f[11] != RamImage.CHUNK.toLong()) fail("the RAM loader is another version than this app knows")
        return LoaderInfo(f[0].toInt(), f[1].toInt(), f[2].toInt(), f[3].toInt(), f[4], f[5], f[6])
    }

    private fun arg(port: ControlPort, request: Int, value: Long, data: ByteArray = ByteArray(0)) =
        port.out(VENDOR_OUT, request, (value and 0xFFFF).toInt(), ((value shr 16) and 0xFFFF).toInt(), data)

    interface Listener {
        fun stage(stage: Stage) {}
        /** how far the stage is, 0..1 */
        fun progress(fraction: Float) {}
        fun log(text: String) {}
    }

    enum class Stage { Reboot, Dfu, Loader, Check, Upload, Start, Back }

    /**
     * The third stage: the checks of the internal memory, every region written and checked in SDRAM, and the start. The start
     * is asked only after every region's CRC came back right; a wrong one stops before it.
     */
    fun loaderRun(port: ControlPort, plan: RamImage.Plan, listener: Listener = object : Listener {}): LoaderInfo {
        val info = loaderInfo(port)
        if (!info.sdramOk) fail("the RAM loader's test of the SDRAM failed at 0x%x".format(info.sdramBadAt))
        listener.log("RAM loader v${info.version}: core ${info.coreMhz} MHz, EMC ${info.emcMhz} MHz")
        if (plan.checks.isNotEmpty()) {
            if (!info.emmcStarted) listener.log("the RAM loader could not start the internal memory (status 0x%x): what is installed was not checked".format(info.emmcStatus))
            else {
                listener.stage(Stage.Check)
                plan.checks.forEachIndexed { i, c ->
                    arg(port, REQ_LEN, c.count.toLong())
                    val r = port.into(VENDOR_IN, REQ_EMMC_CRC, c.first and 0xFFFF, (c.first shr 16) and 0xFFFF, 8, 120_000)
                    if (r.size < 8) throw IOException("a short answer from the RAM loader")
                    val status = RamImage.u32(r, 4)
                    if (status != 0L) fail("the internal memory could not be read at sectors 0x%x+0x%x (status 0x%x)".format(c.first, c.count, status))
                    if (RamImage.u32(r, 0) != c.crc) fail("entry ${c.entry} in the unit (sectors 0x%x+0x%x) is not the installed firmware given: the run would read the wrong data".format(c.first, c.count))
                    listener.progress((i + 1f) / plan.checks.size)
                }
            }
        }
        listener.stage(Stage.Upload)
        val total = plan.bytes.toFloat()
        var done = 0L
        for (region in plan.regions) {
            val data = region.bytes
            arg(port, REQ_ADDR, region.addr.toLong())
            var k = 0
            while (k < data.size) {
                val end = minOf(k + RamImage.CHUNK, data.size)
                arg(port, REQ_DATA, 0, data.copyOfRange(k, end))
                done += end - k
                if ((k / RamImage.CHUNK) % 16 == 0 || end == data.size) listener.progress(done / total)
                k = end
            }
            arg(port, REQ_ADDR, region.addr.toLong())
            arg(port, REQ_LEN, data.size.toLong())
            val answer = port.into(VENDOR_IN, REQ_CRC, 0, 0, 4, 30_000)
            val sent = RamImage.crc32(data)
            if (answer.size < 4 || RamImage.u32(answer, 0) != sent) fail("${region.label}: the CRC in SDRAM is not that of what was sent (0x%08x)".format(sent))
            listener.log("${region.label} at 0x%08x: ${data.size / 1024} KiB, CRC right".format(region.addr))
        }
        listener.stage(Stage.Start)
        try {
            arg(port, REQ_GO, GO_KEY.toLong())
        } catch (e: IOException) {
            // the loader may leave USB before the transfer's last step; whether it started shows in its leaving
        }
        return info
    }

    // ---------------------------------------------------------------- the whole run

    /** What a platform gives the run: Android's USB host, libusb on a computer. */
    interface Host {
        fun present(id: UsbId): Boolean

        /** The running unit's message interface, opened; asks the user first where the platform wants that. */
        fun unit(id: UsbId): Link

        /** The device's control pipe, opened; asks the user first where the platform wants that. */
        fun control(id: UsbId): ControlPort

        fun sleep(ms: Long) = Thread.sleep(ms)
        fun now(): Long = System.nanoTime() / 1_000_000

        /** true once the user gave up: the run stops at its next wait */
        fun cancelled(): Boolean = false
    }

    /** Waits for [what] to be so, looking five times a second; false when it was not in time. [giveUp] throws when the user gave up. */
    internal fun await(host: Host, seconds: Int, giveUp: () -> Unit, what: () -> Boolean): Boolean {
        val end = host.now() + seconds * 1000L
        while (!what()) {
            giveUp()
            if (host.now() > end) return false
            host.sleep(200)
        }
        return true
    }

    /** The product of the .hxf a running unit takes. */
    fun productOf(id: UsbId) = if (id == UNIT_XL) RamImage.HX_STOMP_XL else RamImage.HX_STOMP

    /**
     * All three stages, from whichever the unit is in. Returns true when the unit came back on USB running the firmware, false
     * when the firmware was started and the unit did not show within half a minute. Before the first transfer it refuses a plan
     * made for another unit than the one running.
     */
    fun run(host: Host, plan: RamImage.Plan, loader: ByteArray, listener: Listener = object : Listener {}): Boolean {
        if (!isLoaderImage(loader)) fail("the loader file is not HXtra's firmware-ramboot.dfu")
        val units = listOf(UNIT, UNIT_XL)
        val running = units.firstOrNull { host.present(it) }
        val giveUp = { if (host.cancelled()) fail("cancelled") }
        val start = when {
            host.present(LOADER) -> 3
            host.present(DFU) -> 2
            running != null -> 1
            else -> fail("no HX Stomp on USB: is it on and connected?")
        }
        if (start == 1) {
            if (productOf(running!!) != plan.product) fail("this firmware is for the ${RamImage.PRODUCTS[plan.product]}, and the unit on USB is the ${RamImage.PRODUCTS[productOf(running)]}")
            listener.stage(Stage.Reboot)
            val link = host.unit(running)
            try { enterUpdateMode(link, host::now) } catch (e: ProtocolException) { fail("the unit did not go to update mode: ${e.message}") } finally { runCatching { link.close() } }
            listener.log("the unit restarts in update mode")
            if (!await(host, 60, giveUp) { host.present(DFU) }) fail("the unit accepted, but update mode ($DFU) did not appear on USB within a minute")
        }
        if (start <= 2) {
            listener.stage(Stage.Dfu)
            val port = host.control(DFU)
            try { dfuDownload(port, loader, host::sleep, listener::progress) } finally { runCatching { port.close() } }
            listener.log("the RAM loader was sent")
            if (!await(host, 60, giveUp) { host.present(LOADER) }) fail("the RAM loader ($LOADER) did not appear on USB within a minute")
        }
        listener.stage(Stage.Loader)
        val port = host.control(LOADER)
        try {
            for (attempt in 1..12) {                // it is on USB a moment before it answers
                try { loaderInfo(port); break } catch (e: IOException) { if (attempt == 12) throw e }
                giveUp()
                host.sleep(1000)
            }
            loaderRun(port, plan, listener)
        } finally { runCatching { port.close() } }
        if (!await(host, 5, giveUp) { !host.present(LOADER) }) fail("the RAM loader is still on USB: it refused to start the firmware")
        listener.log("started: the firmware runs from RAM. Turning the unit off and on returns to what is installed.")
        listener.stage(Stage.Back)
        return await(host, 30, giveUp) { units.any { host.present(it) } }
    }
}
