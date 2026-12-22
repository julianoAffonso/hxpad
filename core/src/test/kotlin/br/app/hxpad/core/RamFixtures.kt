package br.app.hxpad.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Deflater

/** Made-up firmware files in the real ones' form, and stand-ins for the three USB devices of a run from RAM. No real firmware is here. */
object RamFixtures {
    fun le(vararg words: Long): ByteArray = ByteBuffer.allocate(4 * words.size).order(ByteOrder.LITTLE_ENDIAN).also { b -> words.forEach { b.putInt(it.toInt()) } }.array()
    private fun be(vararg words: Long): ByteArray = ByteBuffer.allocate(4 * words.size).also { b -> words.forEach { b.putInt(it.toInt()) } }.array()
    fun pattern(n: Int, seed: Int) = ByteArray(n) { (it * 31 + seed).toByte() }
    fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    const val READ = 0x28000100
    const val READ_LITERAL = 0x28000200
    const val WRITE = 0x28000300
    const val WRITE_LITERAL = 0x28000380
    const val CARD = 0x28001234L
    const val HOOK_READ = 0x290001F9L
    const val HOOK_WRITE = 0x29000151L
    val prologue = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
    val testApp = RamImage.App("Test Stomp", READ to READ_LITERAL, WRITE to WRITE_LITERAL, CARD, RamImage.crc32(prologue))

    /** A hook file's header: magic, version 1, where its read and its write start; the fields the plan fills, at zero. */
    val hook: ByteArray = le(0x48425852, 1, HOOK_READ, HOOK_WRITE) + ByteArray(0x30)

    /** An application image as the bootloader wants it: an SRAM segment and an SDRAM one with the two functions the hook takes. */
    fun application(seed: Int = 0, flags: Long = 0, lastSegment: Long = 0x28000000L, breakCrc: Boolean = false, odd: Int = 0): ByteArray {
        val sram = pattern(0x40 + odd, 7)
        val sdram = pattern(0x400, seed)
        prologue.copyInto(sdram, READ - 0x28000000)
        prologue.copyInto(sdram, WRITE - 0x28000000)
        le(CARD).copyInto(sdram, READ_LITERAL - 0x28000000)
        le(CARD).copyInto(sdram, WRITE_LITERAL - 0x28000000)
        val body = le(sram.size.toLong(), 0x10000000, 0) + sram + le(sdram.size.toLong(), lastSegment, 0) + sdram
        val size = 0x34L + body.size
        val crc = RamImage.crc32(body) xor (if (breakCrc) 1L else 0L)
        //            magic       size  crc  kind segments entry         param                 flags
        return le(0x230B0C5E, size, crc, 2, 2, lastSegment + 0x11, 0xCAFE0001, 0, flags, 0, 0, 0, 0) + body + ByteArray(-(size.toInt()) and 3)
    }

    private fun swap(b: ByteArray) = ByteArray(b.size) { b[(it and 3.inv()) + 3 - (it and 3)] }

    /** The fifteen entries a unit has, small: a bootloader and thirteen pieces of data. */
    fun entries(app: ByteArray = application()): MutableList<ByteArray> =
        (0 until RamImage.ENTRIES).map { i -> if (i == 0) app else pattern(4 * RamImage.SECTOR, 20 + i) }.toMutableList()

    /** An .hxf: FORM L6FF with a HEAD naming the product and a data chunk, the zlib stream of the image archive. */
    fun hxf(entries: List<ByteArray>, product: Int = RamImage.HX_STOMP, marker: Long = 0x03800000): ByteArray {
        val archive = ByteArrayOutputStream()
        archive.write("L6IA".toByteArray() + be(2, 1, 1, 0x40, entries.size.toLong()))
        entries.forEachIndexed { i, e ->
            require(e.size % 4 == 0)
            archive.write(be(i.toLong(), marker, if (i == 0) 2L else 6L, 4, ((RamImage.SECTOR + e.size) / 4).toLong(), 0, 0, 0, 0))
            archive.write(be(0x56112603, 1, RamImage.crc32(e), e.size.toLong()) + ByteArray(RamImage.SECTOR - 16))
            archive.write(swap(e))
        }
        val raw = archive.toByteArray()
        val deflater = Deflater(1).apply { setInput(raw); finish() }
        val packed = ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        while (!deflater.finished()) packed.write(buf, 0, deflater.deflate(buf))
        val head = ByteArray(0x34).also { it[0x0A] = (product shr 8).toByte(); it[0x0B] = product.toByte() }
        val body = "L6FF".toByteArray() + "HEAD".toByteArray() + be(head.size.toLong()) + head + "dinf".toByteArray() + be(16) + ByteArray(16) +
            "data".toByteArray() + be(packed.size().toLong()) + packed.toByteArray()
        return "FORM".toByteArray() + be(body.size.toLong()) + body
    }

    /** A running unit's update service, as HXtra's tools/hx_dfu_reboot.py's DryLink plays the stock application. Time passes only in a read that waits. */
    class Stomp(private val result: Int = 0, private val protocol: ByteArray = byteArrayOf(1, 4, 4, 4)) : Link {
        override val mtu = 512
        val sent = ArrayList<String>()
        var clock = 0L
        var closed = false
        var entered = false
        private val queue = ArrayDeque<ByteArray>()
        private var seq = 0
        private var rx = ByteArray(0)
        private var stage = 0

        private fun queue(flags: Int, data: ByteArray = ByteArray(0), syn: Boolean = false) {
            seq = (seq + 1) and 0xFF
            val body = (if (syn) le(0x200L shl 16) else ByteArray(0)) + le((flags.toLong() shl 24) or (seq.toLong() shl 8), 0x200) + data
            queue += Wire.pad4(le(((if (syn) 2L else 1L) shl 28) or (2L shl 26) or body.size.toLong(), 0x03EFL or (0x1001L shl 16)) + body)
        }

        override fun read(timeoutMs: Int): ByteArray = queue.removeFirstOrNull() ?: ByteArray(0).also { clock += timeoutMs }

        override fun write(data: ByteArray) {
            sent += data.joinToString("") { "%02x".format(it) }
            val w0 = RamImage.u32(data, 0)
            val p = if (w0 shr 28 == 2L) 12 else 8
            val flags = (RamImage.u32(data, p) shr 24).toInt()
            if (flags and 0x01 != 0) { seq = 0; return queue(0x01, syn = true) }
            if (flags and 0x04 == 0) return
            rx += data.copyOfRange(p + 8, 8 + (w0 and 0xFFFF).toInt())
            while (true) {
                if (stage == 0 && rx.size >= 9) { rx = rx.copyOfRange(9, rx.size); stage = 1 }       // service select: no answer
                else if (stage == 1 && rx.size >= 10) {                                               // version -> hello
                    val payload = rx.copyOfRange(8, 10)
                    rx = rx.copyOfRange(10, rx.size); stage = 2
                    queue(0x04, byteArrayOf(0, 0, 3, 0, 2, 0, 0, 0) + payload)
                } else if (stage == 2 && rx.size >= 4) {
                    val cmd = rx[3].toInt()
                    rx = rx.copyOfRange(4, rx.size)
                    when (cmd) {
                        1 -> queue(0x04, protocol)
                        3 -> queue(0x04, ByteArray(36))
                        2 -> { queue(0x04, le(result.toLong())); entered = result >= 0 }
                    }
                } else break
            }
        }

        override fun close() { closed = true }
    }

    /** A control pipe that writes down every transfer: "in type request value index length" or "out type request value index length sha256". */
    abstract class Port : ControlPort {
        val trace = ArrayList<String>()
        var closed = false
        var gone = false
        protected abstract fun answer(request: Int, value: Int, index: Int, length: Int): ByteArray
        protected abstract fun take(request: Int, value: Int, index: Int, data: ByteArray)

        override fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int): ByteArray {
            if (gone) throw IOException("gone")
            trace += "in $requestType $request $value $index $length"
            return answer(request, value, index, length)
        }

        override fun out(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int) {
            if (gone) throw IOException("gone")
            trace += "out $requestType $request $value $index ${data.size} ${sha(data)}"
            take(request, value, index, data)
        }

        override fun close() { closed = true }
    }

    /** The processor's DFU loader, as HXtra's tests/ramrun_fake.js plays it: 2048-byte blocks, busy once after each. */
    class Dfu(private val status: Int = 0) : Port() {
        val blocks = ArrayList<ByteArray>()
        var started = false
        private var state = 2

        override fun answer(request: Int, value: Int, index: Int, length: Int): ByteArray {
            if (request == 6) return byteArrayOf(9, 2, 27, 0, 1, 1, 0, 0x80.toByte(), 50, 9, 4, 0, 0, 0, 0xFE.toByte(), 1, 2, 0, 9, 0x21, 0x0B, 0xFF.toByte(), 0, 0x00, 0x08, 0x10, 0x01)
            val now = state
            if (state == 4) state = 5
            return byteArrayOf(status.toByte(), 5, 0, 0, now.toByte(), 0)
        }

        override fun take(request: Int, value: Int, index: Int, data: ByteArray) {
            if (data.isEmpty()) started = true else { blocks += data; state = 4 }
        }
    }

    /** HXtra's RAM loader (src/ramboot/ramboot.c's requests): SDRAM as what was written, the internal memory as the checks expect it. */
    class Loader(checks: List<RamImage.Check>, private val flags: Int = 3, private val spoil: Int = -1, private val version: Int = 1) : Port() {
        private val card = checks.associate { (it.first to it.count) to it.crc }
        val memory = HashMap<Int, ByteArrayOutputStream>()
        var started = false
        private var pointer = 0
        private var length = 0

        override fun answer(request: Int, value: Int, index: Int, length: Int): ByteArray = when (request) {
            0x20 -> "RAMB".toByteArray() + le(version.toLong(), flags.toLong(), 204, 102, 0, 0x1D5A000, 0x28000040, RamImage.HOOK_BASE.toLong(),
                RamImage.STAGE_BASE.toLong(), RamImage.DESC.toLong(), RamImage.FREE_END.toLong(), RamImage.CHUNK.toLong()) + ByteArray(12)
            0x24 -> le(RamImage.crc32(memory[pointer]!!.toByteArray().copyOf(this.length)) xor (if (memory.size == spoil) 1L else 0L))
            0x25 -> le(card[(value or (index shl 16)) to this.length] ?: 0xBAD, 0)
            else -> throw IOException("unknown request $request")
        }

        override fun take(request: Int, value: Int, index: Int, data: ByteArray) {
            val arg = value or (index shl 16)
            when (request) {
                0x21 -> pointer = arg
                0x23 -> length = arg
                0x22 -> memory.getOrPut(pointer) { ByteArrayOutputStream() }.write(data)
                0x26 -> { started = value == 0x60B0; gone = started }
                else -> throw IOException("unknown request $request")
            }
        }
    }
}
