package br.app.hxpad.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException

/*
 * The protocol of Line 6's updater app, as the HX Effects project reimplemented it for its unit: tools/flash.py in
 * github.com/scottlynn73/hx-effects-nam-lite (GPL-3.0-or-later, by its author; HXpad is GPL-3.0 and keeps that notice here).
 * What differs for the HX Stomp, and what each command does on it, was read from the disassembly of the updater app inside
 * Line 6's own 3.80.0 file (never run on a unit): see the notes in the project's installer study. Nothing here has yet been
 * run against a real HX Stomp.
 */

/**
 * Installing a firmware file (.hxf) in the unit, through Line 6's updater app that every .hxf carries.
 *
 * The unit's update mode (Page Right held at power-on, or [RamRun.enterUpdateMode]) is the processor's own DFU loader. It takes
 * a program into RAM: the updater app, the .hxf's kind-5 region. That program writes the storage when the host speaks its
 * commands (1..0x0A) over the same message stream as the running application's update service.
 *
 * THE HARD RULE: image 1, the bootloader, is never sent. It is the one image whose failure may not be recoverable with Page
 * Right (the updater app copies it into the unit's SPI flash, which the unit boots from). A [Plan] cannot hold it ([Sendable]
 * refuses it), and [Updater.begin] refuses it again. Leaving it out is safe: the updater app touches the SPI flash only at the
 * end of a type-1 image, and nothing asks for that image to come. (Line 6 Updater, by the same reading, does send it.)
 *
 * What the updater app checks, by its code: a chunk's index and its checksum pair; at the end, the checksum pair of the whole
 * image read back from the storage. Only then it writes the image's first 16 bytes (the partition's header), which it
 * zeroed when the image began: an image cut short is left with no valid header, never half valid.
 */
object Installer {
    const val IMAGES = 15
    const val BOOT_INDEX = 1
    const val BOOT_TYPE = 1
    const val APP_TYPE = 2
    const val DATA_TYPE = 6
    const val SECTOR = 512
    /** The words of one chunk: the updater app's buffer holds no more (it does not check a bigger one). */
    const val CHUNK_WORDS = 4096

    private const val MARKER = 0x03800000L
    private const val SUB_MAGIC = 0x56112603L
    private const val MAX_UPDATER = 1 shl 20

    /** The payload of an HX Stomp's updater app answers the product it was built for. */
    private val UPDATER_NAME = "P33Updater".toByteArray()

    /** Where each image's partition starts in the unit's storage (a sector for the header, its payload after), and where the last ends. */
    private val PART_START = intArrayOf(0x0, 0x8001, 0x8802, 0x8c03, 0x940c, 0x11005, 0x11406, 0x19407, 0x19c08,
        0x11f753, 0x120956, 0x1209f7, 0x120a98, 0x1a14da, 0x222856)
    private const val LAST_PARTITION_SECTORS = 0x113a00 + 1

    private fun partitionSectors(i: Int) = if (i + 1 < PART_START.size) PART_START[i + 1] - PART_START[i] else LAST_PARTITION_SECTORS

    // ---------------------------------------------------------------- what went wrong

    enum class Step { FILE, PROTOCOL, DEVICE_INFO, ENTER, IMAGE_INFO, HANDSHAKE, BEGIN, CHUNK, END, EXIT, STOPPED }

    enum class Kind {
        /** not an .hxf, or it does not hold what an HX Stomp's firmware holds */
        BAD_FILE,
        /** the file is another product's (or an HX Stomp XL's, which this does not install yet) */
        WRONG_PRODUCT,
        /** the archive does not hold the fifteen images of an HX Stomp, or the unit reports another count */
        WRONG_IMAGE_COUNT,
        /** the file is for an HX Stomp but a checksum of it, or the layout of its images, is not right */
        DAMAGED_FILE,
        /** something asked to send the bootloader */
        BOOTLOADER_REFUSED,
        /** the unit answers in a way this does not know: the protocol, its device info, or a reply of the wrong size or shape */
        UNEXPECTED_REPLY,
        /** the unit said no (a refused begin, a chunk or an end that did not check out) */
        REFUSED,
        /** the unit stopped answering, or the stream closed */
        DROPPED,
        /** the user gave up */
        CANCELLED,
        /** a command was asked after one had failed: nothing is sent again */
        STOPPED,
    }

    /**
     * Why an install stopped, and where. [wrote]: whether something was already sent that changes the unit's storage. After any
     * failure nothing more is sent: [advice] says what to do.
     */
    class InstallException(val kind: Kind, val step: Step, message: String, val image: Int? = null, val code: Int? = null, val wrote: Boolean = false, cause: Throwable? = null) :
        Exception(message, cause) {
        val advice: String
            get() = when (kind) {
                Kind.BAD_FILE, Kind.WRONG_PRODUCT, Kind.WRONG_IMAGE_COUNT, Kind.DAMAGED_FILE, Kind.BOOTLOADER_REFUSED ->
                    "Nothing was sent to the unit. Use the .hxf file for an HX Stomp from Line 6."
                else -> if (wrote) "Nothing more was sent. The unit is in update mode, and an image may be half written: turn the unit off, hold Page Right while turning it on, and install again."
                else "Nothing was written. Turn the unit off, hold Page Right while turning it on, and try again."
            }
    }

    private fun fail(kind: Kind, step: Step, message: String, image: Int? = null, code: Int? = null, wrote: Boolean = false, cause: Throwable? = null): Nothing =
        throw InstallException(kind, step, message, image, code, wrote, cause)

    // ---------------------------------------------------------------- the file

    /** What an archive entry says of itself: its header, and the version its sub-header carries (what the unit reports back once it is written). */
    data class ImageHeader(val index: Int, val type: Int, val words: Int, val h1: Long, val h2: Long, val version: Long) {
        /** the bytes the unit gets: the sub-header's sector and the payload */
        val bytes get() = words.toLong() * 4
        val chunks get() = (words + CHUNK_WORDS - 1) / CHUNK_WORDS
        override fun toString() = "image $index: type $type, ${bytes / 1024} KiB, version 0x%08x".format(version)
    }

    /** An image that may be sent. The bootloader cannot be one. */
    class Sendable internal constructor(val header: ImageHeader) {
        init { require(header.type != BOOT_TYPE && header.index != BOOT_INDEX) { "the bootloader is never sent" } }
        val index get() = header.index
    }

    /**
     * A firmware file, read through and checked: the container's size and MD5, every image's checksum pair and header CRC, the
     * updater app. [images] are the fourteen that can be sent, in the file's order; the bootloader is only [bootloader].
     * [unchanged]: the images that are the same as in the baseline file given (what the unit is known to hold), if one was.
     */
    class Plan internal constructor(
        val name: String, val product: Int, val md5: String,
        val headers: List<ImageHeader>, val images: List<Sendable>, val bootloader: ImageHeader,
        /** the .hxf's kind-5 region: the updater app, in the form the DFU loader takes */
        val updater: ByteArray,
        val unchanged: Set<Int>,
        internal val source: () -> InputStream,
    ) {
        val bytes get() = images.sumOf { it.header.bytes }

        fun describe(): List<String> = buildList {
            add("$name: ${RamImage.PRODUCTS[product]}, container MD5 $md5")
            add("updater app: ${updater.size} bytes (DFU image, ${(updater.size - 16) / SECTOR} blocks)")
            for (h in headers) add("  " + h + if (h.index == BOOT_INDEX) "  NEVER SENT" else if (h.index in unchanged) "  same as the baseline" else "")
            add("to send: ${images.size} images, ${bytes / (1 shl 20)} MiB in ${images.sumOf { it.header.chunks }} chunks of $CHUNK_WORDS words")
        }
    }

    private fun be32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    private fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    /** The pair of sums the unit checks: the words' sum, and the sum of the running sums. Both mod 2^32. */
    class Fletcher {
        var a = 0L
            private set
        var b = 0L
            private set

        fun add(w: Long) { a = (a + w) and 0xFFFFFFFFL; b = (b + a) and 0xFFFFFFFFL }

        /** big-endian words of buf[from, to) */
        fun addBe(buf: ByteArray, from: Int = 0, to: Int = buf.size) {
            var i = from
            while (i + 4 <= to) { add(be32(buf, i)); i += 4 }
        }
    }

    /** Words of the file's form (big-endian) as the unit takes them (little-endian). */
    internal fun swap(buf: ByteArray, len: Int = buf.size): ByteArray {
        val out = ByteArray(len)
        var i = 0
        while (i + 4 <= len) { out[i] = buf[i + 3]; out[i + 1] = buf[i + 2]; out[i + 2] = buf[i + 1]; out[i + 3] = buf[i]; i += 4 }
        return out
    }

    private class Container(input: InputStream, val name: String, val step: Step = Step.FILE) {
        val data: InputStream
        val head: ByteArray
        val dinf = ArrayList<LongArray>()

        init {
            val raw = input.buffered(1 shl 16)
            val form = need(raw, 12)
            if (String(form, 0, 4, Charsets.ISO_8859_1) != "FORM" || String(form, 8, 4, Charsets.ISO_8859_1) != "L6FF") fail(Kind.BAD_FILE, step, "$name: not an .hxf firmware file")
            var h: ByteArray? = null
            var found: InputStream? = null
            while (found == null) {
                val c = need(raw, 8)
                val id = String(c, 0, 4, Charsets.ISO_8859_1)
                val size = be32(c, 4)
                if (id == "data") {
                    found = InflaterInputStream(Limited(raw, size))
                    break
                }
                if (size > 1 shl 16) fail(Kind.BAD_FILE, step, "$name: not an .hxf firmware file")
                val body = need(raw, size.toInt() + (size.toInt() and 1))
                if (id == "HEAD") h = body.copyOf(size.toInt())
                if (id == "dinf" && size >= 16) dinf += longArrayOf(be32(body, 0), be32(body, 4), be32(body, 8), be32(body, 12))
            }
            head = h?.takeIf { it.size >= 0x24 } ?: fail(Kind.BAD_FILE, step, "$name: its header does not name a product")
            data = found!!
        }

        val product get() = ((head[0x0A].toInt() and 0xFF) shl 8) or (head[0x0B].toInt() and 0xFF)

        private fun need(from: InputStream, n: Int): ByteArray = read(from, n, name, step)

        class Limited(private val from: InputStream, private var left: Long) : InputStream() {
            override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = from.read(b, off, minOf(len.toLong(), left).toInt())
                if (n > 0) left -= n
                return n
            }
        }
    }

    private fun read(from: InputStream, n: Int, name: String, step: Step): ByteArray {
        val b = ByteArray(n)
        var at = 0
        try {
            while (at < n) {
                val k = from.read(b, at, n - at)
                if (k < 0) break
                at += k
            }
        } catch (e: EOFException) {
            // the compressed stream stops short
        } catch (e: ZipException) {
            fail(Kind.DAMAGED_FILE, step, "$name: damaged (${e.message})", cause = e)
        } catch (e: DataFormatException) {
            fail(Kind.DAMAGED_FILE, step, "$name: damaged (${e.message})", cause = e)
        }
        if (at != n) fail(Kind.DAMAGED_FILE, step, "$name: the file ends too soon")
        return b
    }

    private class Scanned(val product: Int, val md5: String, val headers: List<ImageHeader>, val updater: ByteArray)

    /** The whole file once, front to back, with every check. Memory: a few buffers, never an image. */
    private fun scan(file: () -> InputStream, name: String): Scanned = try { scanInner(file, name) } catch (e: EOFException) {
        fail(Kind.DAMAGED_FILE, Step.FILE, "$name: the file ends too soon", cause = e)
    }

    private fun scanInner(file: () -> InputStream, name: String): Scanned = file().use { input ->
        val c = Container(input, name)
        if (c.product != RamImage.HX_STOMP) {
            fail(Kind.WRONG_PRODUCT, Step.FILE, "$name is for the ${RamImage.PRODUCTS[c.product] ?: "product 0x%04x".format(c.product)}, not the HX Stomp" +
                if (c.product == RamImage.HX_STOMP_XL) " (the HX Stomp XL is not installed by this yet)" else "")
        }
        val total = be32(c.head, 16)
        val md5 = MessageDigest.getInstance("MD5")
        val data = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int = c.data.read(b, off, len).also { if (it > 0) md5.update(b, off, it) }
        }
        var consumed = 0L
        fun take(n: Int): ByteArray = read(data, n, name, Step.FILE).also { consumed += n }

        val root = take(0x18)
        if (String(root, 0, 4, Charsets.ISO_8859_1) != "L6IA") fail(Kind.BAD_FILE, Step.FILE, "$name: no image archive inside")
        val count = be32(root, 0x14)
        if (count != IMAGES.toLong()) fail(Kind.WRONG_IMAGE_COUNT, Step.FILE, "$name: $count images, an HX Stomp has $IMAGES")
        val headers = ArrayList<ImageHeader>()
        val buf = ByteArray(1 shl 16)
        for (i in 0 until IMAGES) {
            val h = take(0x24)
            val type = be32(h, 8).toInt()
            val words = be32(h, 0x10)
            val h1 = be32(h, 0x14)
            val h2 = be32(h, 0x18)
            if (be32(h, 0) != i.toLong() || be32(h, 4) != MARKER) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i is not where it should be", i)
            val wantType = when (i) { 0 -> APP_TYPE; BOOT_INDEX -> BOOT_TYPE; else -> DATA_TYPE }
            if (type != wantType) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i is of type $type, this knows type $wantType there", i)
            if (words <= SECTOR / 4 || words > Int.MAX_VALUE / 8) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i has $words words", i)
            if (words * 4 / SECTOR > partitionSectors(i)) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i is bigger than its place in the unit", i)
            val sub = take(SECTOR)
            val length = words * 4 - SECTOR
            if (be32(sub, 0) != SUB_MAGIC) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i has no header sector", i)
            if (be32(sub, 0x0C) != length) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i has two lengths", i)
            val fl = Fletcher().also { it.addBe(sub) }
            val crc = CRC32()
            var left = length
            while (left > 0) {
                val n = minOf(left, buf.size.toLong()).toInt()
                val part = read(data, n, name, Step.FILE)
                consumed += n
                fl.addBe(part)
                crc.update(swap(part))
                left -= n
            }
            if (fl.a != h1 || fl.b != h2) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i fails its checksum", i)
            if (crc.value != be32(sub, 8)) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: image $i fails the CRC in its header sector", i)
            headers += ImageHeader(i, type, words.toInt(), h1, h2, be32(sub, 4))
        }
        // what follows the archive: the updater app
        val archiveEnd = consumed
        val rest = ByteArrayOutputStream()
        while (true) {
            val n = try { data.read(buf, 0, buf.size) } catch (e: ZipException) { fail(Kind.DAMAGED_FILE, Step.FILE, "$name: damaged (${e.message})", cause = e) }
            if (n < 0) break
            rest.write(buf, 0, n)
            if (rest.size() > MAX_UPDATER) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: more after the images than an updater app")
        }
        val updater = rest.toByteArray()
        consumed += updater.size
        if (consumed != total) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: its size is not the one its header says")
        val sum = md5.digest()
        if (!sum.contentEquals(c.head.copyOfRange(20, 36))) fail(Kind.DAMAGED_FILE, Step.FILE, "$name: its MD5 is not the one its header says")
        val regions = c.dinf.associateBy { it[0] }
        val r0 = regions[0L]; val r5 = regions[5L]
        if (r0 == null || r5 == null || r0[2] != 0L || r0[3] != archiveEnd || r5[2] != archiveEnd || r5[3] != updater.size.toLong())
            fail(Kind.DAMAGED_FILE, Step.FILE, "$name: its regions are not an archive and an updater app")
        checkUpdater(updater, name)
        Scanned(c.product, sum.joinToString("") { "%02x".format(it) }, headers, updater)
    }

    /** The updater app as the DFU loader takes it: a header word 0x00C6001A-style with its block count, the blocks, the name of the product. */
    private fun checkUpdater(u: ByteArray, name: String) {
        val blocks = (u.getOrElse(2) { 0 }.toInt() and 0xFF) or ((u.getOrElse(3) { 0 }.toInt() and 0xFF) shl 8)
        if (u.size < 16 + 4 * SECTOR || u[0] != 0x1A.toByte() || u[1] != 0.toByte() || u.size != 16 + SECTOR * blocks)
            fail(Kind.BAD_FILE, Step.FILE, "$name: its second region is not an updater app in the DFU loader's form")
        if (indexOf(u, UPDATER_NAME) < 0) fail(Kind.WRONG_PRODUCT, Step.FILE, "$name: its updater app is not the HX Stomp's")
    }

    private fun indexOf(b: ByteArray, what: ByteArray): Int {
        outer@ for (i in 0..b.size - what.size) { for (k in what.indices) if (b[i + k] != what[k]) continue@outer; return i }
        return -1
    }

    /**
     * A file read through, and every check of it made: the product, the container's size and MD5, the fifteen images (their
     * layout, their checksum pairs, their header CRCs), the updater app. Touches no device. [baseline]: what the unit is known to
     * hold; the images the same in it are marked [Plan.unchanged].
     */
    fun plan(file: () -> InputStream, name: String = "the firmware", baseline: (() -> InputStream)? = null): Plan {
        val s = scan(file, name)
        val old = baseline?.let { scan(it, "the baseline") }
        if (old != null && old.product != s.product) fail(Kind.WRONG_PRODUCT, Step.FILE, "the baseline is for another product than $name")
        val same = if (old == null) emptySet() else s.headers.filter { h -> old.headers[h.index].let { it.type == h.type && it.words == h.words && it.h1 == h.h1 && it.h2 == h.h2 && it.version == h.version } }.map { it.index }.toSet()
        val sendable = s.headers.filter { it.type != BOOT_TYPE && it.index != BOOT_INDEX }.map { Sendable(it) }
        return Plan(name, s.product, s.md5, s.headers, sendable, s.headers[BOOT_INDEX], s.updater, same - BOOT_INDEX, file)
    }

    /** One image's data as the unit takes it, a chunk of at most [CHUNK_WORDS] words at a time. */
    class Chunk(val index: Int, val words: Int, val a: Long, val b: Long, /** little-endian, as the unit takes it */ val data: ByteArray)

    /** Reads the chunks of one sendable image out of the file again (the plan keeps no image in memory). */
    fun chunks(plan: Plan, image: Sendable, each: (Chunk) -> Unit) {
        val h = image.header
        plan.source().use { input ->
            val c = Container(input, plan.name)
            val skip = ByteArray(1 shl 16)
            fun skipBytes(n: Long) {
                var rest = n
                while (rest > 0) { val k = c.data.read(skip, 0, minOf(rest, skip.size.toLong()).toInt()); if (k < 0) fail(Kind.DAMAGED_FILE, Step.FILE, "${plan.name}: the file ends too soon"); rest -= k }
            }
            skipBytes(0x18)                                                     // the archive's header
            for (i in 0 until h.index) skipBytes(0x24L + plan.headers[i].words.toLong() * 4)     // the images before, each with its header
            skipBytes(0x24)
            var k = 0
            var wordsLeft = h.words
            while (wordsLeft > 0) {
                val n = minOf(wordsLeft, CHUNK_WORDS)
                val be = read(c.data, n * 4, plan.name, Step.FILE)
                val f = Fletcher().also { it.addBe(be) }
                each(Chunk(k++, n, f.a, f.b, swap(be)))
                wordsLeft -= n
            }
        }
    }

    // ---------------------------------------------------------------- the updater app's message stream

    /** The bytes of the updater app's command stream, in both directions. [recv] throws [ChannelLost] when the unit says nothing for [timeoutMs] or the stream closes. */
    interface UpdaterChannel {
        fun send(data: ByteArray)
        fun recv(n: Int, timeoutMs: Long): ByteArray
    }

    class ChannelLost(message: String) : IOException(message)

    /** The command stream over a unit's reliable stream (host 0x1001 to the unit's 0x03EF), in pieces the link's packets hold. */
    class StreamChannel(private val stream: Streams.Stream, private val piece: Int = 496) : UpdaterChannel {
        override fun send(data: ByteArray) {
            try {
                var at = 0
                while (at < data.size) { val end = minOf(at + piece, data.size); stream.write(data.copyOfRange(at, end), 10_000); at = end }
            } catch (e: ProtocolException) { throw ChannelLost(e.message ?: "the stream failed") }
        }

        override fun recv(n: Int, timeoutMs: Long): ByteArray = try {
            stream.read(n, timeoutMs).also { stream.windowUpdate() }
        } catch (e: ProtocolException) { throw ChannelLost(e.message ?: "the stream failed") }
    }

    private fun message(a: Int, service: Int, length: Int, vararg body: Int): ByteArray {
        val out = ByteArray(8 + body.size)
        out[0] = a.toByte(); out[2] = service.toByte(); out[4] = length.toByte()
        body.forEachIndexed { i, v -> out[8 + i] = v.toByte() }
        return out
    }

    /**
     * Opens the updater app's command stream on its link, as the running application's update service is opened (the same
     * select-service and version handshake), and says hello. The link is the caller's to close. [Streams] owns the heartbeat.
     */
    fun open(link: Link, now: () -> Long = { System.nanoTime() / 1_000_000 }): StreamChannel {
        var end = now() + 1000
        while (now() < end) link.read(100)          // what is left waiting, as Line 6 Updater drops it
        val streams = Streams(link, now)
        val st = try { streams.stream(0x1001, 0x03EF, 3000) } catch (e: ProtocolException) { fail(Kind.DROPPED, Step.PROTOCOL, "the updater app did not open its stream: ${e.message}", cause = e) }
        try {
            st.write(message(0, 3, 1, 3), 3000)         // select service 3: no answer
            end = now() + 425
            while (now() < end) streams.poll(50)
            st.write(message(1, 0, 2, 0, 0), 3000)      // the version handshake
            val hello = st.read(8, 3000)
            if (RamImage.u32(hello, 4) != 2L) fail(Kind.UNEXPECTED_REPLY, Step.PROTOCOL, "the updater app's service is not the one this knows")
            st.read(2, 3000)
            st.windowUpdate()
        } catch (e: ProtocolException) { fail(Kind.DROPPED, Step.PROTOCOL, "the updater app did not answer its handshake: ${e.message}", cause = e) }
        return StreamChannel(st)
    }

    // ---------------------------------------------------------------- the commands

    /** The updater app's commands, each with its argument and reply size as the disassembly shows them. */
    enum class Command(val code: Int, val reply: Int, val readOnly: Boolean) {
        /** QueryUpdateProtocolInfo: no argument; four bytes, 01 04 04 04 */
        PROTOCOL(1, 4, true),
        /** EnterUpdateMode: no argument; four zero bytes; the updater app does nothing else (the running application restarts) */
        ENTER(2, 4, false),
        /** QueryDeviceInfo: no argument; 36 bytes, the image count then eight fixed words */
        DEVICE_INFO(3, 36, true),
        /** QueryImageInfo: the image id; 28 bytes (status, version, type, 4, 0, 0, 0). Reads the storage, never writes it */
        IMAGE_INFO(4, 28, true),
        /** UpdateHandshake: {id, 0, words, fletcher a, fletcher b, 0, 0}; 60 bytes. Only stored in RAM */
        HANDSHAKE(5, 60, false),
        /** BeginUpdate: no argument; four zero bytes. Opens the image's partition and writes 16 zero bytes at its start: the image is no longer valid */
        BEGIN(6, 4, false),
        /** WriteUpdateChunk: {chunk, fletcher a, fletcher b, words} and the words; eight bytes, {0, 0} */
        CHUNK(7, 8, false),
        /** EndUpdate: no argument; four bytes, 0 or -5. Reads the whole image back, then writes its header */
        END(9, 4, false),
        /** ExitUpdateMode: {1, 0}; twelve zero bytes; the unit restarts a second later */
        EXIT(0xA, 12, false),
    }

    /** What QueryImageInfo says: the status (1 fine, 4 no valid header, 5 its length is over the partition's declared size), the version in the header, the type. */
    data class DeviceImage(val index: Int, val status: Int, val version: Long, val type: Int) {
        val ok get() = status == 1
        fun statusText() = when (status) { 0 -> "not asked"; 1 -> "ok"; 4 -> "no valid image"; 5 -> "longer than its declared partition (normal for image 4, stock too)"; else -> "status $status" }
    }

    private val DEVICE_TAIL = byteArrayOf(3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0)
    private const val SHORT_MS = 30_000L
    private const val LONG_MS = 120_000L

    /**
     * The commands, typed. One failure stops it for good ([Kind.STOPPED] after): a refused command is never sent again, by this or
     * by anything above. [wrote] says whether a command that changes the storage has gone out.
     */
    class Updater(private val channel: UpdaterChannel) {
        var failure: InstallException? = null
            private set
        var wrote = false
            private set
        val log = ArrayList<Int>()          // the command codes sent, in order

        private fun stopped(step: Step, image: Int?) {
            val f = failure ?: return
            throw InstallException(Kind.STOPPED, step, "the install had stopped: ${f.message}", image, wrote = wrote)
        }

        private fun <T> guard(step: Step, image: Int?, block: () -> T): T {
            stopped(step, image)
            try { return block() } catch (e: InstallException) {
                // whatever refused, the advice must know if anything was written before
                val told = if (wrote && !e.wrote) InstallException(e.kind, e.step, e.message ?: "", e.image, e.code, true, e.cause) else e
                failure = told; throw told
            }
        }

        private fun call(step: Step, image: Int?, c: Command, args: ByteArray = ByteArray(0), data: ByteArray = ByteArray(0), timeoutMs: Long = SHORT_MS, reply: Int = c.reply): ByteArray {
            stopped(step, image)
            if (!c.readOnly) wrote = wrote || c == Command.BEGIN || c == Command.CHUNK || c == Command.END
            log += c.code
            val r = try {
                channel.send(byteArrayOf(0xAA.toByte(), 0, 0, c.code.toByte()) + args + data)
                channel.recv(reply, timeoutMs)
            } catch (e: ChannelLost) {
                fail(Kind.DROPPED, step, "no answer from the unit to ${c.name.lowercase()}: ${e.message}", image, wrote = wrote, cause = e)
            }
            return r
        }

        private fun word(b: ByteArray, i: Int) = RamImage.u32(b, 4 * i)
        private fun signed(b: ByteArray, i: Int) = word(b, i).toInt()

        fun protocolInfo(): List<Int> = guard(Step.PROTOCOL, null) {
            val r = call(Step.PROTOCOL, null, Command.PROTOCOL).map { it.toInt() and 0xFF }
            if (r[0] >= 2 || r.drop(1).any { it < 1 || it > 4 }) fail(Kind.UNEXPECTED_REPLY, Step.PROTOCOL, "unexpected update protocol: " + r.joinToString(" "))
            r
        }

        /** How many images the unit has; refuses a device info that is not what the HX Stomp's updater app says. */
        fun deviceInfo(): Int = guard(Step.DEVICE_INFO, null) {
            val r = call(Step.DEVICE_INFO, null, Command.DEVICE_INFO)
            val n = word(r, 0).toInt()
            if (!r.copyOfRange(4, 36).contentEquals(DEVICE_TAIL)) fail(Kind.UNEXPECTED_REPLY, Step.DEVICE_INFO, "the unit's device info is not the HX Stomp updater app's: " + r.joinToString("") { "%02x".format(it) })
            if (n != IMAGES) fail(Kind.WRONG_IMAGE_COUNT, Step.DEVICE_INFO, "the unit says it has $n images, an HX Stomp has $IMAGES")
            n
        }

        fun enterUpdateMode() = guard(Step.ENTER, null) {
            val r = call(Step.ENTER, null, Command.ENTER)
            if (signed(r, 0) != 0) fail(Kind.REFUSED, Step.ENTER, "the updater app refused update mode (${signed(r, 0)})", code = signed(r, 0))
        }

        fun imageInfo(index: Int): DeviceImage = guard(Step.IMAGE_INFO, index) {
            val r = call(Step.IMAGE_INFO, index, Command.IMAGE_INFO, le32(index.toLong()), timeoutMs = LONG_MS)
            val d = DeviceImage(index, signed(r, 0), word(r, 1), signed(r, 2))
            if (d.status !in 1..5) fail(Kind.UNEXPECTED_REPLY, Step.IMAGE_INFO, "image $index: the unit reports status ${d.status}", index)
            d
        }

        /**
         * Starts one image: the handshake with its size and checksum pair, then the begin. Refuses the bootloader, whatever called
         * it: by index and by type.
         */
        fun begin(h: ImageHeader) = guard(Step.BEGIN, h.index) {
            if (h.type == BOOT_TYPE || h.index == BOOT_INDEX) fail(Kind.BOOTLOADER_REFUSED, Step.BEGIN, "image ${h.index} is the bootloader: it is never sent", h.index)
            val r = call(Step.HANDSHAKE, h.index, Command.HANDSHAKE, le32(h.index.toLong()) + le32(0) + le32(h.words.toLong()) + le32(h.h1) + le32(h.h2) + le32(0) + le32(0))
            if (word(r, 0) != 1L || word(r, 1) < CHUNK_WORDS) fail(Kind.REFUSED, Step.HANDSHAKE, "image ${h.index}: the unit refused the begin command (${r.joinToString("") { "%02x".format(it) }})", h.index, signed(r, 0))
            val s = call(Step.BEGIN, h.index, Command.BEGIN)
            if (signed(s, 0) != 0) fail(Kind.REFUSED, Step.BEGIN, "image ${h.index}: the unit refused to start it (${signed(s, 0)})", h.index, signed(s, 0))
        }

        /** What the unit said to a chunk: 0 is taken; -2 a chunk out of order, -3 a wrong checksum pair, -4 a failed write. */
        fun chunk(image: Int, c: Chunk) = guard(Step.CHUNK, image) {
            if (c.words !in 1..CHUNK_WORDS || c.data.size != c.words * 4) fail(Kind.BAD_FILE, Step.CHUNK, "a chunk of ${c.words} words: the unit's buffer holds $CHUNK_WORDS", image)
            val r = call(Step.CHUNK, image, Command.CHUNK, le32(c.index.toLong()) + le32(c.a) + le32(c.b) + le32(c.words.toLong()), c.data)
            val code = signed(r, 0)
            if (code != 0 || signed(r, 1) != 0) fail(Kind.REFUSED, Step.CHUNK, "image $image, chunk ${c.index}: " + when (code) {
                -2 -> "the unit says the chunk is out of order"
                -3 -> "the unit says the chunk arrived with a wrong checksum"
                -4 -> "the unit could not write it"
                else -> "the unit answered $code"
            }, image, code, wrote)
        }

        fun end(image: Int) = guard(Step.END, image) {
            val r = call(Step.END, image, Command.END, timeoutMs = LONG_MS)
            val code = signed(r, 0)
            if (code != 0) fail(Kind.REFUSED, Step.END, "image $image: " + (if (code == -5) "the unit read it back and it is not what was sent" else "the unit answered $code"), image, code, wrote)
        }

        /** Asks the unit to restart. The reply is twelve zero bytes; the unit goes about a second later. */
        fun exit() = guard(Step.EXIT, null) {
            val r = call(Step.EXIT, null, Command.EXIT, le32(1) + le32(0))
            if (r.any { it != 0.toByte() }) fail(Kind.REFUSED, Step.EXIT, "the unit refused to restart (${r.joinToString("") { "%02x".format(it) }})", code = signed(r, 0))
        }
    }

    // ---------------------------------------------------------------- probing and installing

    /** What the read-only commands found. */
    class Probe(val protocol: List<Int>, val imageCount: Int, val images: List<DeviceImage>) {
        fun describe(): List<String> = buildList {
            add("protocol ${protocol.joinToString(" ")}, $imageCount images")
            for (d in images) add("  image ${d.index}: ${d.statusText()}, version 0x%08x, type ${d.type}".format(d.version))
        }
    }

    /**
     * Only the read-only commands (1, 3, and 4 for every image). Writes nothing and changes nothing: the unit stays in update mode
     * until it is turned off and on. With a plan, also says where the unit's images differ from the file's.
     */
    fun probe(channel: UpdaterChannel): Probe {
        val u = Updater(channel)
        val protocol = u.protocolInfo()
        val n = u.deviceInfo()
        return Probe(protocol, n, (0 until n).map { u.imageInfo(it) })
    }

    enum class Why { UNIT_NOT_OK, NO_BASELINE, DIFFERS, VERSION_DIFFERS, NOT_IN_THE_UNIT }

    class Decision(val image: Sendable, val why: Why?) {
        val send get() = why != null
    }

    class Options(
        /** sends only the read-only commands and says what it would send */
        val dryRun: Boolean = false,
        /** images to send even when the unit and the baseline agree */
        val force: Boolean = false,
        /**
         * true once the user gave up. Obeyed up to the first image's begin and never after it: an image left half way is an image
         * the unit has no longer, and only the end of the install puts it right.
         */
        val cancelled: () -> Boolean = { false },
    )

    /** How far it is. [image] is the one being written; [bytes] counts the images' bytes sent so far. */
    class Progress(val step: Step, val image: Int?, val imagesDone: Int, val imagesTotal: Int, val bytesDone: Long, val bytesTotal: Long)

    class Report(val probe: Probe, val decisions: List<Decision>, val sent: List<Int>, val restarted: Boolean) {
        val wouldSend get() = decisions.filter { it.send }.map { it.image.index }
    }

    /**
     * Which of the plan's images to send, from what the unit reports: those it does not hold fine (damaged, absent) come first, as
     * Line 6 Updater's capture on the HX Effects does, then those that differ from the baseline (all of them without one) or whose
     * version differs from the unit's. [Options.force] sends them all. The bootloader is not among the candidates.
     */
    fun decide(plan: Plan, probe: Probe, options: Options = Options()): List<Decision> {
        val picked = plan.images.map { s ->
            val d = probe.images[s.index]
            val why = when {
                // image 4 is always told as too long for its declared partition, stock's too: that alone says nothing is wrong with it
                !d.ok && !(s.index == 4 && d.status == 5) -> Why.UNIT_NOT_OK
                options.force -> Why.DIFFERS
                plan.unchanged.isEmpty() -> Why.NO_BASELINE
                s.index !in plan.unchanged -> Why.DIFFERS
                d.version != s.header.version -> Why.VERSION_DIFFERS
                else -> null
            }
            Decision(s, why)
        }
        return picked.filter { it.why == Why.UNIT_NOT_OK } + picked.filter { it.why != Why.UNIT_NOT_OK }
    }

    /**
     * The install through an open updater app: hello, device info, enter, image info, then each image that differs or is needed
     * (handshake, begin, chunks, end), then exit. No command is sent again after a refusal: the first failure ends the run and says
     * what to do ([InstallException.advice]). With [Options.dryRun] only the read-only commands are sent. [Options.cancelled] is
     * looked at until the first begin; from there the install goes to its end.
     */
    fun write(channel: UpdaterChannel, plan: Plan, options: Options = Options(), progress: (Progress) -> Unit = {}): Report {
        val u = Updater(channel)
        val protocol = u.protocolInfo()
        val n = u.deviceInfo()
        if (n != plan.headers.size) fail(Kind.WRONG_IMAGE_COUNT, Step.DEVICE_INFO, "the unit has $n images, the file ${plan.headers.size}")
        fun giveUp(image: Int? = null) { if (!u.wrote && options.cancelled()) fail(Kind.CANCELLED, Step.STOPPED, "stopped by the user", image) }
        giveUp()
        if (!options.dryRun) u.enterUpdateMode()
        val infos = plan.images.map { giveUp(); u.imageInfo(it.index) }
        val byIndex = arrayOfNulls<DeviceImage>(IMAGES)
        infos.forEach { byIndex[it.index] = it }
        // the bootloader is not asked about: nothing here touches it
        val probe = Probe(protocol, n, (0 until IMAGES).map { byIndex[it] ?: DeviceImage(it, 0, 0, BOOT_TYPE) })
        val decisions = decide(plan, probe, options)
        if (options.dryRun) return Report(probe, decisions, emptyList(), false)
        val todo = decisions.filter { it.send }.map { it.image }
        val total = todo.sumOf { it.header.bytes }
        var done = 0L
        val sent = ArrayList<Int>()
        for ((k, image) in todo.withIndex()) {
            giveUp(image.index)
            val h = image.header
            progress(Progress(Step.BEGIN, h.index, k, todo.size, done, total))
            u.begin(h)
            chunks(plan, image) { c ->
                u.chunk(h.index, c)
                done += c.words * 4L
                progress(Progress(Step.CHUNK, h.index, k, todo.size, done, total))
            }
            progress(Progress(Step.END, h.index, k, todo.size, done, total))
            u.end(h.index)
            sent += h.index
        }
        progress(Progress(Step.EXIT, null, todo.size, todo.size, done, total))
        u.exit()
        return Report(probe, decisions, sent, true)
    }

    // ---------------------------------------------------------------- the whole run, from the unit's own side

    /** What a platform gives the run, over [RamRun.Host]: the updater app is the same USB id as the running application (0e41:4246) with device class 0. */
    interface Host : RamRun.Host {
        /** the updater app (0e41:4246, device class 0) is on USB; the running application is not it */
        fun updaterPresent(): Boolean

        /** the updater app's message interface, opened */
        fun updater(): Link
    }

    enum class Stage { Reboot, Dfu, Updater, Write, Back }

    private fun await(host: Host, seconds: Int, giveUp: () -> Unit = {}, what: () -> Boolean): Boolean {
        val end = host.now() + seconds * 1000L
        while (!what()) {
            giveUp()
            if (host.now() > end) return false
            host.sleep(200)
        }
        return true
    }

    /**
     * Everything from wherever the unit is (running, in update mode, or already in the updater app): the restart in update mode,
     * the updater app into RAM, the write. Returns true when the unit came back on USB running its application. Before any transfer
     * it refuses a file for another unit than the one on USB. The first failure ends it: see [InstallException.advice].
     *
     * A user who gives up, through [options] or through the host, is obeyed at every step and wait before the first image is begun,
     * and not after it: not between images, not inside one, and not while the unit restarts.
     */
    fun install(host: Host, plan: Plan, options: Options = Options(), stage: (Stage) -> Unit = {}, progress: (Progress) -> Unit = {}, log: (String) -> Unit = {}): Boolean {
        val running = listOf(RamRun.UNIT, RamRun.UNIT_XL).firstOrNull { host.present(it) }
        val start = when {
            host.updaterPresent() -> 3
            host.present(RamRun.DFU) -> 2
            running != null -> 1
            else -> fail(Kind.DROPPED, Step.ENTER, "no HX Stomp on USB: is it on and connected?")
        }
        val cancelled = { host.cancelled() || options.cancelled() }
        val giveUp = { if (cancelled()) fail(Kind.CANCELLED, Step.STOPPED, "cancelled") }
        if (start == 1) {
            if (RamRun.productOf(running!!) != plan.product) fail(Kind.WRONG_PRODUCT, Step.ENTER, "this firmware is for the ${RamImage.PRODUCTS[plan.product]}, and the unit on USB is the ${RamImage.PRODUCTS[RamRun.productOf(running)]}")
            stage(Stage.Reboot)
            giveUp()
            val link = host.unit(running)
            try { RamRun.enterUpdateMode(link, host::now) } catch (e: ProtocolException) { fail(Kind.REFUSED, Step.ENTER, "the unit did not go to update mode: ${e.message}", cause = e) } finally { runCatching { link.close() } }
            log("the unit restarts in update mode")
            if (!await(host, 60, giveUp) { host.present(RamRun.DFU) }) fail(Kind.DROPPED, Step.ENTER, "the unit accepted, but update mode (${RamRun.DFU}) did not appear on USB within a minute")
        }
        if (start <= 2) {
            stage(Stage.Dfu)
            giveUp()
            val port = host.control(RamRun.DFU)
            try { RamRun.dfuDownload(port, plan.updater, host::sleep) } catch (e: RamRunException) { fail(Kind.REFUSED, Step.ENTER, e.message ?: "update mode refused the updater app", cause = e) } finally { runCatching { port.close() } }
            log("the updater app was sent")
            if (!await(host, 60, giveUp) { host.updaterPresent() }) fail(Kind.DROPPED, Step.ENTER, "the updater app did not appear on USB within a minute")
        }
        stage(Stage.Updater)
        giveUp()
        val link = host.updater()
        try {
            stage(Stage.Write)
            val report = write(open(link, host::now), plan, Options(options.dryRun, options.force, cancelled), progress)
            val (send, leave) = report.decisions.partition { it.send }
            log((if (options.dryRun) "would write: " else "wrote: ") + send.joinToString { "image ${it.image.index} (${it.image.header.bytes / 1024} KiB, ${it.why})" }.ifEmpty { "nothing" })
            log("left as they are: " + leave.joinToString { "${it.image.index}" }.ifEmpty { "none" })
        } finally { runCatching { link.close() } }
        if (options.dryRun) return false
        stage(Stage.Back)
        return await(host, 120) { !host.updaterPresent() && listOf(RamRun.UNIT, RamRun.UNIT_XL).any { host.present(it) } }
    }
}
