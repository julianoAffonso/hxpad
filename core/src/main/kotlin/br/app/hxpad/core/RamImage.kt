package br.app.hxpad.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream

/** Why a firmware cannot be run from RAM, or where a run stopped. */
class RamRunException(message: String) : Exception(message)

/**
 * What it takes to run a firmware image from the unit's RAM for one session, with nothing installed: the work of the HXtra
 * project's tools/hxf_ram.py `plan`, which this follows step by step (how it works: HXtra's RAM_RUN.md).
 *
 * The image's application (entry 0) is loaded whole, checked the way the unit's bootloader checks it. Every other entry is
 * compared, 512 bytes at a time, with what the unit holds installed; the sectors that differ become an overlay in SDRAM, and two
 * jumps put into the application send its reads and writes of the internal memory through HXtra's hook, which serves those
 * sectors from SDRAM and keeps every write in SDRAM too. Nothing here, and nothing the plan sends, writes the internal memory.
 *
 * The files are read front to back and never held whole: two entries at a time, the largest about 54 MB each.
 */
object RamImage {
    const val SECTOR = 512

    // HXtra's src/ramboot/ramboot.h: the SDRAM the stock application never names
    const val VERSION = 1
    const val HOOK_BASE = 0x29000000
    const val STAGE_BASE = 0x29E00000
    const val DESC = 0x29EFF000
    const val FREE_END = 0x29F00000
    const val CHUNK = 4096
    private const val DESC_MAGIC = 0x47425852L
    private const val MAX_COPIES = 16

    // HXtra's src/ramboot/ramboot_hook.c: its header, format version 1
    private const val HOOK_MAGIC = 0x48425852L
    private const val H_READ = 0x08
    private const val H_WRITE = 0x0C
    private const val H_CARD = 0x10
    private const val H_RCONT = 0x14
    private const val H_WCONT = 0x18
    private const val H_TABLE = 0x1C
    private const val H_MODE = 0x20
    private const val H_PSLOTS = 0x24
    private const val HOOK_HEADER = 0x30

    /** The product an .hxf is for, the word at 0x0A of its HEAD. */
    const val HX_STOMP = 0x0006
    const val HX_STOMP_XL = 0x000B
    val PRODUCTS = mapOf(HX_STOMP to "HX Stomp", HX_STOMP_XL to "HX Stomp XL")

    /**
     * A stock application this knows: its two functions that reach the internal memory (where each starts, and where it keeps
     * the address of the card), the card, and the CRC-32 of the ten bytes each function starts with.
     */
    class App(val unit: String, val read: Pair<Int, Int>, val write: Pair<Int, Int>, val card: Long, val prologueCrc: Long)

    /** The stock 3.80 applications, by the CRC-32 of entry 0's body. */
    val APPS = mapOf(
        0x2B81E740L to App("HX Stomp", 0x28da5354 to 0x28da555c, 0x28da5708 to 0x28da5910, 0x281d0eacL, 0x666DB112L),
        0xF8CD14D3L to App("HX Stomp XL", 0x28da82d4 to 0x28da84dc, 0x28da8688 to 0x28da8890, 0x281d211cL, 0x666DB112L),
    )
    const val PROLOGUE = 10

    // the bootloader's check of entry 0
    private const val APP_MAGIC = 0x230B0C5EL
    private const val APP_MAX = 0x400000L
    private val ALLOWED = listOf(0x10000000L to 0x10020000L, 0x10080000L to 0x10092000L, 0x20000000L to 0x20010000L, 0x28000000L to 0x29F00000L)

    /** Where each entry's partition starts in the internal memory; its payload starts one sector on. */
    private val PART_START = intArrayOf(0x0, 0x8001, 0x8802, 0x8c03, 0x940c, 0x11005, 0x11406, 0x19407, 0x19c08,
        0x11f753, 0x120956, 0x1209f7, 0x120a98, 0x1a14da, 0x222856)
    const val ENTRIES = 15
    internal fun payload(entry: Int) = PART_START[entry] + 1
    private fun partEnd(entry: Int): Int? = PART_START.getOrNull(entry + 1)

    /** sectors of SDRAM for what the application writes; when they are full, further writes are dropped */
    const val POOL_MAX = 4096
    const val POOL_MIN = 1024

    class Region(val addr: Int, val bytes: ByteArray, val label: String)

    /** A stretch of the internal memory that the run reads and the overlay does not cover: it must hold what the plan was made against. */
    data class Check(val first: Int, val count: Int, val crc: Long, val entry: Int)

    data class Changed(val entry: Int, val before: Int, val after: Int, val sectors: Int)

    class Plan(
        val regions: List<Region>, val checks: List<Check>,
        val unit: String, val product: Int, val entry: Long, val segments: List<Pair<Long, Int>>, val changed: List<Changed>,
        val overlaySectors: Int, val runs: Int, val table: Int, val poolSlots: Int, val poolData: Int, val poolSectors: Int, val end: Int,
    ) {
        val bytes get() = regions.sumOf { it.bytes.size }
    }

    private fun fail(message: String): Nothing = throw RamRunException(message)

    internal fun u32(b: ByteArray, at: Int): Long {
        if (at < 0 || at + 4 > b.size) fail("a firmware file ends too soon")
        return (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)
    }

    internal fun put32(b: ByteArray, at: Int, v: Long) {
        b[at] = v.toByte(); b[at + 1] = (v shr 8).toByte(); b[at + 2] = (v shr 16).toByte(); b[at + 3] = (v shr 24).toByte()
    }

    private fun be32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    fun crc32(b: ByteArray, from: Int = 0, to: Int = b.size): Long = CRC32().also { it.update(b, from, to - from) }.value

    /**
     * One .hxf, read front to back: an IFF file (FORM, L6FF) whose HEAD names the product and whose data chunk is a zlib stream
     * of the image archive (L6IA): fifteen entries, each a header, a one-sector sub-header and a payload of big-endian words.
     */
    internal class Hxf(input: InputStream, private val name: String) : Closeable {
        private val file = BufferedInputStream(input, 1 shl 16)
        private val data: InputStream
        val product: Int
        private var next = 0

        init {
            val form = exactly(file, 12)
            if (String(form, 0, 4, Charsets.ISO_8859_1) != "FORM" || String(form, 8, 4, Charsets.ISO_8859_1) != "L6FF") fail("$name: not an .hxf firmware file")
            var head: ByteArray? = null
            while (true) {
                val h = exactly(file, 8)
                val size = be32(h, 4)
                val id = String(h, 0, 4, Charsets.ISO_8859_1)
                if (id == "data") break
                if (size > 1 shl 20) fail("$name: not an .hxf firmware file")
                val body = exactly(file, size.toInt() + (size.toInt() and 1))
                if (id == "HEAD") head = body
            }
            if (head == null || head.size < 0x0C) fail("$name: its header does not name a product")
            product = ((head[0x0A].toInt() and 0xFF) shl 8) or (head[0x0B].toInt() and 0xFF)
            if (product !in PRODUCTS) fail("$name: product 0x%04x is neither the HX Stomp's nor the HX Stomp XL's".format(product))
            data = InflaterInputStream(file, java.util.zip.Inflater(), 1 shl 16)
            val root = exactly(data, 0x18)
            if (String(root, 0, 4, Charsets.ISO_8859_1) != "L6IA") fail("$name: no image archive inside")
            val count = be32(root, 0x14)
            if (count != ENTRIES.toLong()) fail("$name: $count entries, the unit has $ENTRIES")
        }

        private fun exactly(from: InputStream, n: Int): ByteArray {
            val b = ByteArray(n)
            if (fill(from, b) != n) fail("$name: the file ends too soon")
            return b
        }

        private fun fill(from: InputStream, b: ByteArray): Int {
            var at = 0
            try {
                while (at < b.size) {
                    val n = from.read(b, at, b.size - at)
                    if (n < 0) break
                    at += n
                }
            } catch (e: java.io.EOFException) {
                // the compressed stream stops short: told by the caller as a file that ends too soon
            } catch (e: java.util.zip.ZipException) {
                fail("$name: damaged (${e.message})")
            }
            return at
        }

        /** The next entry's payload in the form the internal memory holds it (little-endian words), or null when it is passed over. */
        fun entry(keep: Boolean): ByteArray? {
            val h = exactly(data, 0x24)
            if (be32(h, 4) != 0x03800000L) fail("$name: entry $next is not where it should be")
            val words = be32(h, 0x10)
            val sub = exactly(data, SECTOR)
            val length = words * 4 - SECTOR
            if (length < 0 || length > Int.MAX_VALUE / 2 || be32(sub, 0x0C) != length) fail("$name: entry $next has two lengths")
            next++
            if (!keep) {
                val scratch = ByteArray(1 shl 16)
                var left = length
                while (left > 0) {
                    val n = try { data.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt()) }
                        catch (e: java.io.EOFException) { -1 } catch (e: java.util.zip.ZipException) { fail("$name: damaged (${e.message})") }
                    if (n < 0) fail("$name: the file ends too soon")
                    left -= n
                }
                return null
            }
            val b = exactly(data, length.toInt())
            var i = 0
            while (i + 4 <= b.size) {
                val a = b[i]; val c = b[i + 1]
                b[i] = b[i + 3]; b[i + 1] = b[i + 2]; b[i + 2] = c; b[i + 3] = a
                i += 4
            }
            return b
        }

        override fun close() = runCatching { data.close() }.let { }
    }

    /** The product an .hxf is for, read from its first bytes; fails when it is no firmware of an HX Stomp or an HX Stomp XL. */
    fun product(file: () -> InputStream, name: String = "the firmware"): Int = file().use { Hxf(it, name).use { h -> h.product } }

    private class Segment(val addr: Long, var bytes: ByteArray)

    /** Entry 0's segments and entry point, with every check the bootloader makes. */
    private fun appSegments(e0: ByteArray, what: String): Pair<MutableList<Segment>, Long> {
        if (e0.size < 0x34) fail("$what: its application is too short")
        val magic = u32(e0, 0); val size = u32(e0, 4); val crc = u32(e0, 8); val kind = u32(e0, 12); val count = u32(e0, 16); val entry = u32(e0, 20)
        if (magic != APP_MAGIC || kind != 2L) fail("$what: entry 0 is not an application image")
        if (size > APP_MAX || size > e0.size || size < 0x34) fail("$what: its application's size is 0x%x".format(size))
        if (crc == 0L || crc32(e0, 0x34, size.toInt()) != crc) fail("$what: its application's CRC does not match its header (the bootloader would stop here)")
        if (u32(e0, 32) and 1L != 0L) fail("$what: its application has a flag the bootloader refuses")
        val segments = ArrayList<Segment>()
        var off = 0x34L
        for (i in 0 until count) {
            if (off + 12 > e0.size) fail("$what: its application's segments run past its end")
            val n = u32(e0, off.toInt()); val addr = u32(e0, off.toInt() + 4)
            if (off + 12 + n > e0.size || ALLOWED.none { (lo, hi) -> lo <= addr && addr + n <= hi })
                fail("$what: a segment of its application (0x%x+0x%x) is outside what the bootloader loads".format(addr, n))
            segments += Segment(addr, e0.copyOfRange((off + 12).toInt(), (off + 12 + n).toInt()))
            off += 12 + n
        }
        if (segments.none { it.addr <= (entry and 1L.inv()) && (entry and 1L.inv()) < it.addr + it.bytes.size }) fail("$what: its application starts outside itself")
        return segments to entry
    }

    private fun segment(segments: List<Segment>, addr: Long, n: Int): Segment =
        segments.firstOrNull { it.addr <= addr && addr + n <= it.addr + it.bytes.size } ?: fail("0x%x is not in the application".format(addr))

    /** The largest pool up to POOL_MAX that ends by STAGE_BASE after an overlay ending at poolSlots. */
    internal fun poolFit(poolSlots: Long): Int {
        var p = POOL_MAX
        while (p >= POOL_MIN && ((poolSlots + 4 * p + SECTOR - 1) and (SECTOR - 1L).inv()) + SECTOR.toLong() * p > STAGE_BASE) p -= 64
        return p
    }

    /** Whether sector k of b (zeros past its end) is what a holds there; false when a has no whole sector there. */
    private fun sameSector(a: ByteArray, b: ByteArray, k: Int): Boolean {
        if (k + SECTOR > a.size) return false
        val end = minOf(k + SECTOR, b.size)
        for (i in k until end) if (a[i] != b[i]) return false
        for (i in end until k + SECTOR) if (a[i] != 0.toByte()) return false
        return true
    }

    /**
     * Everything to load for one run.
     *
     * image: the firmware to try. stock: the stock firmware of the unit, which names the unit and the addresses the hook needs.
     * installed: what the unit holds installed when that is not the stock firmware (the sectors the overlay leaves to the
     * internal memory are then that firmware's). hook: HXtra's tools/ramboot/ramboot-hook.bin. poolSectors: null for as many as
     * fit, POOL_MAX at most.
     *
     * Stricter than hxf_ram.py in two things: the files must be .hxf and for the same product, and the application's writes
     * always stay in SDRAM (its --writes pass is not offered).
     */
    fun plan(
        image: () -> InputStream, stock: () -> InputStream, installed: (() -> InputStream)?, hook: ByteArray,
        poolSectors: Int? = null, apps: Map<Long, App> = APPS,
    ): Plan {
        val files = ArrayList<Hxf>()
        fun open(file: () -> InputStream, name: String): Hxf {
            val stream = file()
            return try { Hxf(stream, name).also { files += it } } catch (e: Exception) { runCatching { stream.close() }; throw e }
        }
        try {
            val s = open(stock, "the stock firmware")
            val n = open(image, "the firmware to try")
            val c = installed?.let { open(it, "the installed firmware") }
            if (n.product != s.product) fail("the firmware to try is for the ${PRODUCTS[n.product]}, the stock firmware for the ${PRODUCTS[s.product]}")
            if (c != null && c.product != s.product) fail("the installed firmware is for the ${PRODUCTS[c.product]}, the stock firmware for the ${PRODUCTS[s.product]}")

            // the application: checked, then its two functions that reach the internal memory made to jump to the hook
            val stock0 = s.entry(true)!!
            val new0 = n.entry(true)!!
            c?.entry(false)
            val stockSize = u32(stock0, 4)
            val app = (if (stockSize >= 0x34 && stockSize <= stock0.size) apps[crc32(stock0, 0x34, stockSize.toInt())] else null)
                ?: fail("the stock firmware is not a 3.80 this knows (the hook's addresses are 3.80's)")
            val (segments, entry) = appSegments(new0, "the firmware to try")
            if (appSegments(stock0, "the stock firmware").first.last().addr != segments.last().addr) fail("the firmware to try is not built from the ${app.unit}'s stock firmware")
            if (hook.size < HOOK_HEADER || u32(hook, 0) != HOOK_MAGIC || u32(hook, 4) != 1L) fail("the hook file is not a version 1 hook (HXtra's ramboot-hook.bin)")
            val hooked = hook.copyOf()
            for ((name, at, header) in listOf(Triple("read", app.read, H_READ), Triple("write", app.write, H_WRITE))) {
                val (fn, literal) = at
                val body = segment(segments, fn.toLong(), PROLOGUE)
                val start = (fn - body.addr).toInt()
                val lit = segment(segments, literal.toLong(), 4)
                if (crc32(body.bytes, start, start + PROLOGUE) != app.prologueCrc || u32(lit.bytes, (literal - lit.addr).toInt()) != app.card)
                    fail("the application's $name of the internal memory at 0x%x is not the one this knows".format(fn))
                // ldr.w pc, [pc, #0] and the hook's address
                body.bytes[start] = 0xDF.toByte(); body.bytes[start + 1] = 0xF8.toByte(); body.bytes[start + 2] = 0x00; body.bytes[start + 3] = 0xF0.toByte()
                put32(body.bytes, start + 4, u32(hook, header))
            }

            // the overlay: every sector of entries 1.. that differs from what the unit holds, in runs of neighbours
            val runs = ArrayList<Pair<Int, ByteArrayOutputStream>>()
            val changed = ArrayList<Changed>()
            val checks = ArrayList<Check>()
            var sectors = 0
            for (i in 1 until ENTRIES) {
                val b = n.entry(true)!!
                val a = if (c != null) { s.entry(false); c.entry(true)!! } else s.entry(true)!!
                if (a.contentEquals(b)) continue
                if (i == 1) fail("entry 1 (the bootloader) differs: not something to run from RAM")
                val room = partEnd(i)?.let { (it - payload(i)).toLong() * SECTOR }
                if (room != null && b.size > room) fail("entry $i: 0x%x bytes, its partition holds 0x%x".format(b.size, room))
                var count = 0
                var k = 0
                while (k < b.size) {
                    if (!sameSector(a, b, k)) {       // past the installed entry's end the internal memory holds nothing known
                        val sector = payload(i) + k / SECTOR
                        val last = runs.lastOrNull()
                        val out = if (last != null && last.first + last.second.size() / SECTOR == sector) last.second else ByteArrayOutputStream().also { runs += sector to it }
                        val end = minOf(k + SECTOR, b.size)
                        out.write(b, k, end - k)
                        repeat(k + SECTOR - end) { out.write(0) }
                        count++
                        sectors++
                        if (sectors.toLong() * SECTOR > STAGE_BASE - HOOK_BASE) fail("too much differs from what the unit holds: the overlay does not fit the free SDRAM")
                    }
                    k += SECTOR
                }
                changed += Changed(i, a.size, b.size, count)
                val full = a.size / SECTOR          // the sectors the overlay leaves to the internal memory must be these
                var first = 0
                while (first < full) {
                    val m = minOf(2048, full - first)
                    checks += Check(payload(i) + first, m, crc32(a, first * SECTOR, (first + m) * SECTOR), i)
                    first += 2048
                }
            }

            val table = HOOK_BASE + ((hook.size + 15) and 15.inv())
            val data = (table + 4 + 12 * runs.size + 15) and 15.inv()
            var at = data
            for ((_, d) in runs) at += d.size()
            val poolSlots = (at + 15) and 15.inv()
            val pool = poolSectors ?: poolFit(poolSlots.toLong()).also {
                if (it < POOL_MIN) fail("the overlay ends at 0x%x: no room for the application's writes before 0x%x, too much differs".format(poolSlots, STAGE_BASE))
            }
            val poolData = (poolSlots.toLong() + 4L * pool + SECTOR - 1) and (SECTOR - 1L).inv()
            val end = poolData + SECTOR.toLong() * pool
            if (pool < 0 || end > STAGE_BASE) fail("overlay and pool end at 0x%x, past 0x%x: too much differs".format(end, STAGE_BASE))
            put32(hooked, H_CARD, app.card)
            put32(hooked, H_RCONT, app.read.first + 10L + 1)
            put32(hooked, H_WCONT, app.write.first + 10L + 1)
            put32(hooked, H_TABLE, table.toLong())
            put32(hooked, H_MODE, 0)              // every write of the application stays in SDRAM
            put32(hooked, H_PSLOTS, poolSlots.toLong()); put32(hooked, H_PSLOTS + 4, poolData); put32(hooked, H_PSLOTS + 8, pool.toLong())
            // the hook, the table of runs, their sectors, and the pool's keys at zero (the pool's own sectors need not be sent)
            val hookRegion = ByteArray((poolData - HOOK_BASE).toInt())
            hooked.copyInto(hookRegion)
            var p = table - HOOK_BASE
            put32(hookRegion, p, runs.size.toLong())
            var place = data
            for ((sector, d) in runs) {
                p += 12
                put32(hookRegion, p - 8, sector.toLong()); put32(hookRegion, p - 4, (d.size() / SECTOR).toLong()); put32(hookRegion, p, place.toLong())
                d.toByteArray().copyInto(hookRegion, place - HOOK_BASE)
                place += d.size()
            }

            // SDRAM segments go straight to their place; SRAM ones are staged in SDRAM and copied at the jump
            val regions = ArrayList<Region>()
            val copies = ArrayList<Triple<Long, Int, Int>>()
            var stage = STAGE_BASE.toLong()
            for (seg in segments) {
                val b = seg.bytes.copyOf((seg.bytes.size + 3) and 3.inv())
                if (seg.addr >= 0x28000000L) {
                    if (seg.addr < FREE_END && seg.addr + b.size > HOOK_BASE) fail("a segment of the application (0x%x+0x%x) overlaps the free SDRAM the run uses".format(seg.addr, b.size))
                    regions += Region(seg.addr.toInt(), b, "segment 0x%08x".format(seg.addr))
                } else {
                    if (stage + b.size > FREE_END) fail("the application's SRAM segments do not fit the staging area")
                    regions += Region(stage.toInt(), b, "segment 0x%08x (staged)".format(seg.addr))
                    copies += Triple(seg.addr, stage.toInt(), b.size)
                    stage = (stage + b.size + 15) and 15L.inv()
                }
            }
            if (stage > DESC || copies.size > MAX_COPIES) fail("the application's SRAM segments do not fit the staging area")
            val desc = ByteArray(16 + 12 * copies.size)
            put32(desc, 0, DESC_MAGIC); put32(desc, 4, entry); put32(desc, 8, copies.size.toLong()); put32(desc, 12, u32(new0, 0x18))
            copies.forEachIndexed { i, (to, from, length) -> put32(desc, 16 + 12 * i, to); put32(desc, 20 + 12 * i, from.toLong()); put32(desc, 24 + 12 * i, length.toLong()) }
            regions += Region(HOOK_BASE, hookRegion, "hook, overlay table and sectors")
            regions += Region(DESC, desc, "boot descriptor")

            return Plan(regions, checks, app.unit, s.product, entry, segments.map { it.addr to it.bytes.size }, changed,
                sectors, runs.size, table, poolSlots, poolData.toInt(), pool, end.toInt())
        } finally {
            files.forEach { it.close() }
        }
    }
}
